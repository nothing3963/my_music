package com.github.nothing3963.music.db

import android.content.ContentValues
import android.content.Context
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import android.net.Uri
import android.provider.MediaStore
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * v1 -> v2: artist identity becomes the normalized artist name.
 * Old per-source artist rows (and the `name:` placeholder rows recorded
 * from playback metadata) merge by name; their source artist ids are
 * preserved in the new `sourceIds` JSON column for routing. Song/album
 * artist maps are remapped to the merged keys. All data is read into
 * memory first, then the three tables are rebuilt.
 */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        data class OldArtist(
            val id: String, val name: String, val thumbnailUrl: String?,
            val bannerUrl: String?, val description: String?,
            val createDate: Long, val lastUpdateTime: Long
        )

        val oldArtists = mutableListOf<OldArtist>()
        db.query("SELECT id, name, thumbnailUrl, bannerUrl, description, createDate, lastUpdateTime FROM artist").use { c ->
            while (c.moveToNext()) {
                oldArtists.add(
                    OldArtist(
                        id = c.getString(0), name = c.getString(1),
                        thumbnailUrl = c.getString(2), bannerUrl = c.getString(3), description = c.getString(4),
                        createDate = c.getLong(5), lastUpdateTime = c.getLong(6)
                    )
                )
            }
        }
        val songMaps = mutableListOf<Triple<String, String, Int>>()
        db.query("SELECT songId, artistId, position FROM song_artist_map ORDER BY position").use { c ->
            while (c.moveToNext()) songMaps.add(Triple(c.getString(0), c.getString(1), c.getInt(2)))
        }
        val albumMaps = mutableListOf<Triple<String, String, Int>>()
        db.query("SELECT albumId, artistId, \"order\" FROM album_artist_map ORDER BY \"order\"").use { c ->
            while (c.moveToNext()) albumMaps.add(Triple(c.getString(0), c.getString(1), c.getInt(2)))
        }

        class Acc(
            var name: String, var thumbnailUrl: String?, var bannerUrl: String?,
            var description: String?, var createDate: Long, var lastUpdateTime: Long,
            val sourceIds: MutableMap<String, String> = mutableMapOf()
        )

        fun sourceOf(oldId: String): String = when {
            oldId.startsWith("UC") -> "YOUTUBE"
            oldId.startsWith("name:") -> "LOCAL"
            else -> "KUWO"
        }

        val merged = LinkedHashMap<String, Acc>()
        for (o in oldArtists) {
            val key = artistKey(o.name)
            if (key.isEmpty()) continue
            val acc = merged.getOrPut(key) {
                Acc(o.name.trim(), o.thumbnailUrl, o.bannerUrl, o.description, o.createDate, o.lastUpdateTime)
            }
            if (acc.thumbnailUrl.isNullOrBlank()) acc.thumbnailUrl = o.thumbnailUrl
            if (acc.bannerUrl.isNullOrBlank()) acc.bannerUrl = o.bannerUrl
            if (acc.description.isNullOrBlank()) acc.description = o.description
            acc.createDate = minOf(acc.createDate, o.createDate)
            acc.lastUpdateTime = maxOf(acc.lastUpdateTime, o.lastUpdateTime)
            val src = sourceOf(o.id)
            if (src != "LOCAL") acc.sourceIds[src] = o.id
        }
        val keyByOldId = oldArtists.associate { it.id to artistKey(it.name) }

        // Rebuild artist + both map tables (maps are already in memory).
        db.execSQL("DROP TABLE IF EXISTS song_artist_map")
        db.execSQL("DROP TABLE IF EXISTS album_artist_map")
        db.execSQL("DROP TABLE IF EXISTS artist")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `artist` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                "`sourceIds` TEXT NOT NULL DEFAULT '{}', `thumbnailUrl` TEXT, `bannerUrl` TEXT, " +
                "`description` TEXT, `createDate` INTEGER NOT NULL, `lastUpdateTime` INTEGER NOT NULL, PRIMARY KEY(`id`))"
        )
        for ((key, acc) in merged) {
            val values = ContentValues().apply {
                put("id", key)
                put("name", acc.name)
                put("sourceIds", buildJsonObject { acc.sourceIds.toSortedMap()?.forEach { (k, v) -> put(k, v) } }.toString())
                put("thumbnailUrl", acc.thumbnailUrl)
                put("bannerUrl", acc.bannerUrl)
                put("description", acc.description)
                put("createDate", acc.createDate)
                put("lastUpdateTime", acc.lastUpdateTime)
            }
            db.insert("artist", 0, values)
        }
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `song_artist_map` (`songId` TEXT NOT NULL, `artistId` TEXT NOT NULL, " +
                "`position` INTEGER NOT NULL, PRIMARY KEY(`songId`, `artistId`), " +
                "FOREIGN KEY(`songId`) REFERENCES `song`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , " +
                "FOREIGN KEY(`artistId`) REFERENCES `artist`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_song_artist_map_artistId` ON `song_artist_map` (`artistId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_song_artist_map_songId` ON `song_artist_map` (`songId`)")
        val seenSongMaps = mutableSetOf<Pair<String, String>>()
        for ((songId, oldArtistId, position) in songMaps) {
            val key = keyByOldId[oldArtistId] ?: continue
            if (!seenSongMaps.add(songId to key)) continue
            val values = ContentValues().apply {
                put("songId", songId); put("artistId", key); put("position", position)
            }
            db.insert("song_artist_map", 0, values)
        }
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `album_artist_map` (`albumId` TEXT NOT NULL, `artistId` TEXT NOT NULL, " +
                "`order` INTEGER NOT NULL, PRIMARY KEY(`albumId`, `artistId`), " +
                "FOREIGN KEY(`albumId`) REFERENCES `album`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , " +
                "FOREIGN KEY(`artistId`) REFERENCES `artist`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_album_artist_map_albumId` ON `album_artist_map` (`albumId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_album_artist_map_artistId` ON `album_artist_map` (`artistId`)")
        val seenAlbumMaps = mutableSetOf<Pair<String, String>>()
        for ((albumId, oldArtistId, order) in albumMaps) {
            val key = keyByOldId[oldArtistId] ?: continue
            if (!seenAlbumMaps.add(albumId to key)) continue
            // "order" is a SQL keyword: db.insert would emit it unquoted.
            db.execSQL(
                "INSERT INTO album_artist_map (albumId, artistId, \"order\") VALUES (?, ?, ?)",
                arrayOf<Any?>(albumId, key, order)
            )
        }
    }
}

/**
 * v2 -> v3: song identity becomes songKey(title, primary artist, album).
 * Duplicate rows (same key across sources/albums-copies) merge: play
 * time sums, liked if any, earliest create / latest modify, representative
 * fields from the highest-ranked available source. Per-source raw ids are
 * preserved in the new `sourceIds` JSON. All child tables are read first,
 * then song + children are rebuilt with remapped keys.
 */
fun migration2to3(context: Context): Migration = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        val appCtx = context.applicationContext
        data class OldSong(
            val id: String, val title: String, val duration: Long, val thumbnailUrl: String?,
            val albumId: String?, val albumName: String?, val liked: Boolean,
            val totalPlayTime: Long, val isTrash: Boolean, val downloadState: Int,
            val createDate: Long, val modifyDate: Long
        )

        val oldSongs = mutableListOf<OldSong>()
        db.query("SELECT id, title, duration, thumbnailUrl, albumId, albumName, liked, totalPlayTime, isTrash, downloadState, createDate, modifyDate FROM song").use { c ->
            while (c.moveToNext()) {
                oldSongs.add(
                    OldSong(
                        id = c.getString(0), title = c.getString(1), duration = c.getLong(2),
                        thumbnailUrl = c.getString(3), albumId = c.getString(4), albumName = c.getString(5),
                        liked = c.getInt(6) != 0, totalPlayTime = c.getLong(7), isTrash = c.getInt(8) != 0,
                        downloadState = c.getInt(9), createDate = c.getLong(10), modifyDate = c.getLong(11)
                    )
                )
            }
        }
        // Primary artist (position 0) and linked-artist sourceIds per song.
        val primaryArtist = mutableMapOf<String, String>()
        val artistSourcesBySong = mutableMapOf<String, MutableSet<String>>()
        db.query("SELECT m.songId, a.name, a.sourceIds FROM song_artist_map m JOIN artist a ON a.id = m.artistId ORDER BY m.position").use { c ->
            while (c.moveToNext()) {
                val songId = c.getString(0)
                if (songId !in primaryArtist) primaryArtist[songId] = c.getString(1)
                artistSourcesBySong.getOrPut(songId) { mutableSetOf() }.addAll(parseSourceIds(c.getString(2)).keys)
            }
        }
        val albumTitleBySong = mutableMapOf<String, String>()
        db.query("SELECT m.songId, al.title FROM song_album_map m JOIN album al ON al.id = m.albumId").use { c ->
            while (c.moveToNext()) {
                val songId = c.getString(0)
                if (songId !in albumTitleBySong) albumTitleBySong[songId] = c.getString(1)
            }
        }
        data class SongArtistRow(val songId: String, val artistId: String, val position: Int)
        data class SongAlbumRow(val songId: String, val albumId: String, val index: Int?)
        val songArtistMaps = mutableListOf<SongArtistRow>()
        db.query("SELECT songId, artistId, position FROM song_artist_map ORDER BY position").use { c ->
            while (c.moveToNext()) songArtistMaps.add(SongArtistRow(c.getString(0), c.getString(1), c.getInt(2)))
        }
        val songAlbumMaps = mutableListOf<SongAlbumRow>()
        db.query("SELECT songId, albumId, `index` FROM song_album_map").use { c ->
            while (c.moveToNext()) songAlbumMaps.add(SongAlbumRow(c.getString(0), c.getString(1), if (c.isNull(2)) null else c.getInt(2)))
        }
        data class PlaylistRow(val playlistId: String, val songId: String, val position: Int)
        val playlistMaps = mutableListOf<PlaylistRow>()
        db.query("SELECT playlistId, songId, position FROM playlist_song_map ORDER BY position").use { c ->
            while (c.moveToNext()) playlistMaps.add(PlaylistRow(c.getString(0), c.getString(1), c.getInt(2)))
        }
        data class EventRow(val songId: String, val timestamp: Long, val playTime: Long)
        val events = mutableListOf<EventRow>()
        db.query("SELECT songId, timestamp, playTime FROM event").use { c ->
            while (c.moveToNext()) events.add(EventRow(c.getString(0), c.getLong(1), c.getLong(2)))
        }
        data class DownloadRow(val id: Int, val songId: String)
        val downloads = mutableListOf<DownloadRow>()
        db.query("SELECT id, songId FROM download").use { c ->
            while (c.moveToNext()) downloads.add(DownloadRow(c.getInt(0), c.getString(1)))
        }
        data class RelatedRow(val songId: String, val relatedSongId: String)
        val related = mutableListOf<RelatedRow>()
        db.query("SELECT songId, relatedSongId FROM related_song_map").use { c ->
            while (c.moveToNext()) related.add(RelatedRow(c.getString(0), c.getString(1)))
        }

        val rankOrder = listOf("KUWO", "KUGOU", "QQ", "NETEASE", "YOUTUBE", "LOCAL")
        fun mediaStoreExists(id: String): Boolean {
            if (!id.all { it.isDigit() }) return false
            return try {
                val uri = Uri.withAppendedPath(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
                appCtx.contentResolver.query(uri, arrayOf(MediaStore.Audio.Media._ID), null, null, null)?.use { it.count > 0 } ?: false
            } catch (e: Exception) {
                false
            }
        }
        fun inferSource(old: OldSong): String {
            val fromArtists = artistSourcesBySong[old.id].orEmpty()
            if (fromArtists.size == 1) return fromArtists.first()
            if (fromArtists.isNotEmpty()) {
                return rankOrder.firstOrNull { it in fromArtists } ?: fromArtists.first()
            }
            val id = old.id
            if (id.all { it.isDigit() }) return if (mediaStoreExists(id)) "LOCAL" else "KUWO"
            if (Regex("^[0-9a-fA-F]{32}$").matches(id)) return "KUGOU"
            return "YOUTUBE"
        }

        class Acc(
            var title: String, var duration: Long, var thumbnailUrl: String?,
            var albumId: String?, var albumName: String?, var liked: Boolean,
            var totalPlayTime: Long, var isTrash: Boolean, var downloadState: Int,
            var createDate: Long, var modifyDate: Long,
            val sourceIds: MutableMap<String, String> = mutableMapOf()
        )

        val keyByOldId = mutableMapOf<String, String>()
        val merged = LinkedHashMap<String, Acc>()
        val sortedOld = oldSongs.sortedWith(
            compareBy<OldSong> { rankOrder.indexOf(inferSource(it)).let { r -> if (r < 0) rankOrder.size else r } }
                .thenByDescending { it.totalPlayTime }
        )
        for (o in sortedOld) {
            val album = o.albumName?.takeIf { it.isNotBlank() } ?: albumTitleBySong[o.id]
            val key = songKey(o.title, primaryArtist[o.id], album)
            keyByOldId[o.id] = key
            val acc = merged.getOrPut(key) {
                Acc(o.title, o.duration, o.thumbnailUrl, o.albumId, album, o.liked, 0L, o.isTrash, o.downloadState, o.createDate, o.modifyDate)
            }
            if (acc.duration <= 0 && o.duration > 0) acc.duration = o.duration
            if (acc.thumbnailUrl.isNullOrBlank()) acc.thumbnailUrl = o.thumbnailUrl
            if (acc.albumId.isNullOrBlank()) acc.albumId = o.albumId
            if (acc.albumName.isNullOrBlank()) acc.albumName = album
            acc.liked = acc.liked || o.liked
            acc.totalPlayTime += o.totalPlayTime
            acc.isTrash = acc.isTrash && o.isTrash
            acc.downloadState = maxOf(acc.downloadState, o.downloadState)
            acc.createDate = minOf(acc.createDate, o.createDate)
            acc.modifyDate = maxOf(acc.modifyDate, o.modifyDate)
            val src = inferSource(o)
            if (src !in acc.sourceIds) acc.sourceIds[src] = o.id
        }

        // Rebuild song + child tables (all data already in memory).
        db.execSQL("DROP TABLE IF EXISTS song_artist_map")
        db.execSQL("DROP TABLE IF EXISTS song_album_map")
        db.execSQL("DROP TABLE IF EXISTS playlist_song_map")
        db.execSQL("DROP TABLE IF EXISTS event")
        db.execSQL("DROP TABLE IF EXISTS download")
        db.execSQL("DROP TABLE IF EXISTS related_song_map")
        db.execSQL("DROP TABLE IF EXISTS song")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `song` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, `duration` INTEGER NOT NULL, " +
                "`thumbnailUrl` TEXT, `albumId` TEXT, `albumName` TEXT, `liked` INTEGER NOT NULL, " +
                "`totalPlayTime` INTEGER NOT NULL, `isTrash` INTEGER NOT NULL, `downloadState` INTEGER NOT NULL, " +
                "`createDate` INTEGER NOT NULL, `modifyDate` INTEGER NOT NULL, `sourceIds` TEXT NOT NULL DEFAULT '{}', PRIMARY KEY(`id`))"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_song_albumId` ON `song` (`albumId`)")
        for ((key, acc) in merged) {
            val values = ContentValues().apply {
                put("id", key); put("title", acc.title); put("duration", acc.duration)
                put("thumbnailUrl", acc.thumbnailUrl); put("albumId", acc.albumId); put("albumName", acc.albumName)
                put("liked", if (acc.liked) 1 else 0); put("totalPlayTime", acc.totalPlayTime)
                put("isTrash", if (acc.isTrash) 1 else 0); put("downloadState", acc.downloadState)
                put("createDate", acc.createDate); put("modifyDate", acc.modifyDate)
                put("sourceIds", buildJsonObject { acc.sourceIds.toSortedMap().forEach { (k, v) -> put(k, v) } }.toString())
            }
            db.insert("song", 0, values)
        }
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `song_artist_map` (`songId` TEXT NOT NULL, `artistId` TEXT NOT NULL, " +
                "`position` INTEGER NOT NULL, PRIMARY KEY(`songId`, `artistId`), " +
                "FOREIGN KEY(`songId`) REFERENCES `song`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , " +
                "FOREIGN KEY(`artistId`) REFERENCES `artist`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_song_artist_map_artistId` ON `song_artist_map` (`artistId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_song_artist_map_songId` ON `song_artist_map` (`songId`)")
        val seenSongArtist = mutableSetOf<Pair<String, String>>()
        for (row in songArtistMaps) {
            val key = keyByOldId[row.songId] ?: continue
            if (!seenSongArtist.add(key to row.artistId)) continue
            val values = ContentValues().apply {
                put("songId", key); put("artistId", row.artistId); put("position", row.position)
            }
            db.insert("song_artist_map", 0, values)
        }
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `song_album_map` (`songId` TEXT NOT NULL, `albumId` TEXT NOT NULL, " +
                "`index` INTEGER, PRIMARY KEY(`songId`, `albumId`), " +
                "FOREIGN KEY(`songId`) REFERENCES `song`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , " +
                "FOREIGN KEY(`albumId`) REFERENCES `album`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_song_album_map_albumId` ON `song_album_map` (`albumId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_song_album_map_songId` ON `song_album_map` (`songId`)")
        val seenSongAlbum = mutableSetOf<Pair<String, String>>()
        for (row in songAlbumMaps) {
            val key = keyByOldId[row.songId] ?: continue
            if (!seenSongAlbum.add(key to row.albumId)) continue
            // "index" is a SQL keyword: db.insert would emit it unquoted.
            db.execSQL(
                "INSERT INTO song_album_map (songId, albumId, \"index\") VALUES (?, ?, ?)",
                arrayOf<Any?>(key, row.albumId, row.index)
            )
        }
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `playlist_song_map` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`playlistId` TEXT NOT NULL, `songId` TEXT NOT NULL, `position` INTEGER NOT NULL, " +
                "FOREIGN KEY(`playlistId`) REFERENCES `playlist`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , " +
                "FOREIGN KEY(`songId`) REFERENCES `song`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_playlist_song_map_playlistId` ON `playlist_song_map` (`playlistId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_playlist_song_map_songId` ON `playlist_song_map` (`songId`)")
        val seenPlaylist = mutableSetOf<Triple<String, String, Int>>()
        for (row in playlistMaps) {
            val key = keyByOldId[row.songId] ?: continue
            if (!seenPlaylist.add(Triple(row.playlistId, key, row.position))) continue
            val values = ContentValues().apply {
                put("playlistId", row.playlistId); put("songId", key); put("position", row.position)
            }
            db.insert("playlist_song_map", 0, values)
        }
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `event` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`songId` TEXT NOT NULL, `timestamp` INTEGER NOT NULL, `playTime` INTEGER NOT NULL, " +
                "FOREIGN KEY(`songId`) REFERENCES `song`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_event_songId` ON `event` (`songId`)")
        for (row in events) {
            val key = keyByOldId[row.songId] ?: continue
            val values = ContentValues().apply {
                put("songId", key); put("timestamp", row.timestamp); put("playTime", row.playTime)
            }
            db.insert("event", 0, values)
        }
        db.execSQL("CREATE TABLE IF NOT EXISTS `download` (`id` INTEGER NOT NULL, `songId` TEXT NOT NULL, PRIMARY KEY(`id`))")
        for (row in downloads) {
            val key = keyByOldId[row.songId] ?: continue
            val values = ContentValues().apply {
                put("id", row.id); put("songId", key)
            }
            db.insert("download", 0, values)
        }
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `related_song_map` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`songId` TEXT NOT NULL, `relatedSongId` TEXT NOT NULL, " +
                "FOREIGN KEY(`songId`) REFERENCES `song`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , " +
                "FOREIGN KEY(`relatedSongId`) REFERENCES `song`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_related_song_map_songId` ON `related_song_map` (`songId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_related_song_map_relatedSongId` ON `related_song_map` (`relatedSongId`)")
        val seenRelated = mutableSetOf<Pair<String, String>>()
        for (row in related) {
            val k1 = keyByOldId[row.songId] ?: continue
            val k2 = keyByOldId[row.relatedSongId] ?: continue
            if (!seenRelated.add(k1 to k2)) continue
            val values = ContentValues().apply {
                put("songId", k1); put("relatedSongId", k2)
            }
            db.insert("related_song_map", 0, values)
        }
    }
}

/** v3 -> v4: artist blacklist becomes a column on the artist row. */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE artist ADD COLUMN blacklisted INTEGER NOT NULL DEFAULT 0")
    }
}

/** v5 -> v6: per-source song metadata table. */
val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `source_song` (" +
                "`songId` TEXT NOT NULL, `source` TEXT NOT NULL, `rawId` TEXT NOT NULL DEFAULT '', " +
                "`title` TEXT NOT NULL DEFAULT '', `artists` TEXT NOT NULL DEFAULT '', " +
                "`albumId` TEXT, `albumName` TEXT, `duration` INTEGER NOT NULL DEFAULT -1, " +
                "`thumbnailUrl` TEXT, `trackNumber` INTEGER NOT NULL DEFAULT 0, " +
                "`releaseYear` INTEGER NOT NULL DEFAULT 0, `filePath` TEXT, `fileSize` INTEGER NOT NULL DEFAULT 0, " +
                "`updateTime` INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(`songId`, `source`))"
        )
    }
}

/** v4 -> v5: song track/album-artist/year and album artist columns. */
val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE song ADD COLUMN trackNumber INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE song ADD COLUMN albumArtist TEXT")
        db.execSQL("ALTER TABLE song ADD COLUMN releaseYear INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE album ADD COLUMN artist TEXT")
    }
}

/** v6 -> v7: local playlists remember the network playlist they were saved from. */
val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE playlist ADD COLUMN originSource TEXT")
        db.execSQL("ALTER TABLE playlist ADD COLUMN originId TEXT")
    }
}

