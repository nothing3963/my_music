package com.github.nothing3963.music.db

import android.content.ContentValues
import android.database.Cursor
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Rebuilds the three keyed tables by re-applying [normalizeKeyPart] to every
 * existing library key and remapping all child tables. [normalizeKeyPart] is
 * idempotent, so the same routine serves both
 *  - v8 -> v9 (legacy normalization -> current rules) and
 *  - v9 -> v10 (drop whitespace from keys; display text is untouched).
 *
 * Several old keys may collapse into one new key (e.g. 周傑倫 and 周杰伦, or
 * "JAY CHOU" and "JAYCHOU"). Each such group is merged into a single row and
 * all child-table ids are remapped (and de-duplicated where they form a
 * composite primary key). Everything is read into memory first; child tables
 * and the three keyed tables are then dropped and rebuilt, which avoids
 * foreign-key ordering problems entirely (no PRAGMA needed).
 */
private fun rekeyAllTables(db: SupportSQLiteDatabase) {
        fun text(c: Cursor, i: Int): String? = if (c.isNull(i)) null else c.getString(i)

        data class OldArtist(
            val id: String, val name: String, val sourceIds: String?,
            val thumbnailUrl: String?, val bannerUrl: String?, val description: String?,
            val createDate: Long, val lastUpdateTime: Long, val blacklisted: Boolean
        )
        data class OldAlbum(
            val id: String, val sourceIds: String?, val title: String,
            val year: Int?, val artist: String?, val thumbnailUrl: String?,
            val songCount: Int, val duration: Long, val createDate: Long, val lastUpdateTime: Long
        )
        data class OldSong(
            val id: String, val title: String, val duration: Long,
            val thumbnailUrl: String?, val albumId: String?, val albumName: String?,
            val trackNumber: Int, val albumArtist: String?, val releaseYear: Int,
            val liked: Boolean, val totalPlayTime: Long, val isTrash: Boolean,
            val downloadState: Int, val createDate: Long, val modifyDate: Long,
            val sourceIds: String?
        )
        data class SourceSongRow(
            val songId: String, val source: String, val rawId: String, val title: String,
            val artists: String, val albumId: String?, val albumName: String?,
            val duration: Long, val thumbnailUrl: String?, val trackNumber: Int,
            val releaseYear: Int, val filePath: String?, val fileSize: Long, val updateTime: Long
        )
        data class SongArtistRow(val songId: String, val artistId: String, val position: Int)
        data class SongAlbumRow(val songId: String, val albumId: String, val index: Int?)
        data class AlbumArtistRow(val albumId: String, val artistId: String, val order: Int)
        data class PlaylistSongRow(val id: Int, val playlistId: String, val songId: String, val position: Int)
        data class EventRow(val id: Int, val songId: String, val timestamp: Long, val playTime: Long)
        data class DownloadRow(val id: Int, val songId: String)
        data class RelatedRow(val id: Int, val songId: String, val relatedSongId: String)

        // ---- read every affected table before dropping anything --------------------

        val oldArtists = mutableListOf<OldArtist>()
        db.query(
            "SELECT id, name, sourceIds, thumbnailUrl, bannerUrl, description, createDate, lastUpdateTime, blacklisted FROM artist ORDER BY id"
        ).use { c ->
            while (c.moveToNext()) {
                oldArtists.add(
                    OldArtist(
                        id = c.getString(0), name = c.getString(1), sourceIds = text(c, 2),
                        thumbnailUrl = text(c, 3), bannerUrl = text(c, 4), description = text(c, 5),
                        createDate = c.getLong(6), lastUpdateTime = c.getLong(7), blacklisted = c.getInt(8) != 0
                    )
                )
            }
        }

        val oldAlbums = mutableListOf<OldAlbum>()
        db.query(
            "SELECT id, sourceIds, title, year, artist, thumbnailUrl, songCount, duration, createDate, lastUpdateTime FROM album ORDER BY id"
        ).use { c ->
            while (c.moveToNext()) {
                oldAlbums.add(
                    OldAlbum(
                        id = c.getString(0), sourceIds = text(c, 1), title = c.getString(2),
                        year = if (c.isNull(3)) null else c.getInt(3), artist = text(c, 4), thumbnailUrl = text(c, 5),
                        songCount = c.getInt(6), duration = c.getLong(7), createDate = c.getLong(8), lastUpdateTime = c.getLong(9)
                    )
                )
            }
        }

        val oldSongs = mutableListOf<OldSong>()
        // v8 song table also has trackNumber / albumArtist / releaseYear (added in MIGRATION_4_5).
        db.query(
            "SELECT id, title, duration, thumbnailUrl, albumId, albumName, trackNumber, albumArtist, " +
                "releaseYear, liked, totalPlayTime, isTrash, downloadState, createDate, modifyDate, sourceIds " +
                "FROM song ORDER BY id"
        ).use { c ->
            while (c.moveToNext()) {
                oldSongs.add(
                    OldSong(
                        id = c.getString(0), title = c.getString(1), duration = c.getLong(2),
                        thumbnailUrl = text(c, 3), albumId = text(c, 4), albumName = text(c, 5),
                        trackNumber = c.getInt(6), albumArtist = text(c, 7), releaseYear = c.getInt(8),
                        liked = c.getInt(9) != 0, totalPlayTime = c.getLong(10), isTrash = c.getInt(11) != 0,
                        downloadState = c.getInt(12), createDate = c.getLong(13), modifyDate = c.getLong(14),
                        sourceIds = text(c, 15)
                    )
                )
            }
        }

        val sourceSongs = mutableListOf<SourceSongRow>()
        db.query(
            "SELECT songId, source, rawId, title, artists, albumId, albumName, duration, thumbnailUrl, " +
                "trackNumber, releaseYear, filePath, fileSize, updateTime FROM source_song ORDER BY songId, source"
        ).use { c ->
            while (c.moveToNext()) {
                sourceSongs.add(
                    SourceSongRow(
                        songId = c.getString(0), source = c.getString(1), rawId = c.getString(2),
                        title = c.getString(3), artists = c.getString(4), albumId = text(c, 5), albumName = text(c, 6),
                        duration = c.getLong(7), thumbnailUrl = text(c, 8), trackNumber = c.getInt(9),
                        releaseYear = c.getInt(10), filePath = text(c, 11), fileSize = c.getLong(12), updateTime = c.getLong(13)
                    )
                )
            }
        }

        val songArtistMaps = mutableListOf<SongArtistRow>()
        db.query("SELECT songId, artistId, position FROM song_artist_map ORDER BY songId, artistId, position").use { c ->
            while (c.moveToNext()) {
                songArtistMaps.add(SongArtistRow(c.getString(0), c.getString(1), c.getInt(2)))
            }
        }
        val songAlbumMaps = mutableListOf<SongAlbumRow>()
        db.query("SELECT songId, albumId, `index` FROM song_album_map ORDER BY songId, albumId").use { c ->
            while (c.moveToNext()) {
                songAlbumMaps.add(
                    SongAlbumRow(c.getString(0), c.getString(1), if (c.isNull(2)) null else c.getInt(2))
                )
            }
        }
        val albumArtistMaps = mutableListOf<AlbumArtistRow>()
        db.query("SELECT albumId, artistId, `order` FROM album_artist_map ORDER BY albumId, artistId").use { c ->
            while (c.moveToNext()) {
                albumArtistMaps.add(AlbumArtistRow(c.getString(0), c.getString(1), c.getInt(2)))
            }
        }
        val playlistMaps = mutableListOf<PlaylistSongRow>()
        db.query("SELECT id, playlistId, songId, position FROM playlist_song_map ORDER BY id").use { c ->
            while (c.moveToNext()) {
                playlistMaps.add(PlaylistSongRow(c.getInt(0), c.getString(1), c.getString(2), c.getInt(3)))
            }
        }
        val events = mutableListOf<EventRow>()
        db.query("SELECT id, songId, timestamp, playTime FROM event ORDER BY id").use { c ->
            while (c.moveToNext()) {
                events.add(EventRow(c.getInt(0), c.getString(1), c.getLong(2), c.getLong(3)))
            }
        }
        val downloads = mutableListOf<DownloadRow>()
        db.query("SELECT id, songId FROM download ORDER BY id").use { c ->
            while (c.moveToNext()) downloads.add(DownloadRow(c.getInt(0), c.getString(1)))
        }
        val related = mutableListOf<RelatedRow>()
        db.query("SELECT id, songId, relatedSongId FROM related_song_map ORDER BY id").use { c ->
            while (c.moveToNext()) {
                related.add(RelatedRow(c.getInt(0), c.getString(1), c.getString(2)))
            }
        }

        // ---- helpers ---------------------------------------------------------------

        /** Adds every (source, id) from [other] that is not already present in [existing]. */
        fun mergeSources(existing: String, other: String?): String {
            var result = existing
            val seen = parseSourceIds(result).keys.toMutableSet()
            for ((source, id) in parseSourceIds(other)) {
                if (seen.add(source)) result = mergeSourceIds(result, source, id)
            }
            return result
        }

        class ArtistAcc(
            var name: String, var sourceIds: String, var thumbnailUrl: String?,
            var bannerUrl: String?, var description: String?,
            var createDate: Long, var lastUpdateTime: Long, var blacklisted: Boolean
        )
        class AlbumAcc(
            var sourceIds: String, var title: String, var year: Int?, var artist: String?,
            var thumbnailUrl: String?, var songCount: Int, var duration: Long,
            var createDate: Long, var lastUpdateTime: Long
        )
        class SongAcc(
            var title: String, var duration: Long, var thumbnailUrl: String?,
            var albumId: String?, var albumName: String?, var trackNumber: Int,
            var albumArtist: String?, var releaseYear: Int, var liked: Boolean,
            var totalPlayTime: Long, var isTrash: Boolean, var downloadState: Int,
            var createDate: Long, var modifyDate: Long, var sourceIds: String
        )

        // ---- compute new keys, merge collisions, build old->new maps ----------------

        val artistMap = LinkedHashMap<String, String>()
        val mergedArtists = LinkedHashMap<String, ArtistAcc>()
        for (a in oldArtists) {
            val newId = normalizeKeyPart(a.id)
            artistMap[a.id] = newId
            val acc = mergedArtists[newId]
            if (acc == null) {
                mergedArtists[newId] = ArtistAcc(
                    a.name, a.sourceIds ?: "{}", a.thumbnailUrl, a.bannerUrl, a.description,
                    a.createDate, a.lastUpdateTime, a.blacklisted
                )
            } else {
                if (acc.name.isBlank()) acc.name = a.name
                if (acc.thumbnailUrl.isNullOrBlank()) acc.thumbnailUrl = a.thumbnailUrl
                if (acc.bannerUrl.isNullOrBlank()) acc.bannerUrl = a.bannerUrl
                if (acc.description.isNullOrBlank()) acc.description = a.description
                acc.blacklisted = acc.blacklisted || a.blacklisted
                acc.createDate = minOf(acc.createDate, a.createDate)
                acc.lastUpdateTime = maxOf(acc.lastUpdateTime, a.lastUpdateTime)
                acc.sourceIds = mergeSources(acc.sourceIds, a.sourceIds)
            }
        }

        val albumMap = LinkedHashMap<String, String>()
        val mergedAlbums = LinkedHashMap<String, AlbumAcc>()
        for (a in oldAlbums) {
            val newId = normalizeKeyPart(a.id)
            albumMap[a.id] = newId
            val acc = mergedAlbums[newId]
            if (acc == null) {
                mergedAlbums[newId] = AlbumAcc(
                    a.sourceIds ?: "{}", a.title, a.year, a.artist, a.thumbnailUrl,
                    a.songCount, a.duration, a.createDate, a.lastUpdateTime
                )
            } else {
                if (acc.title.isBlank()) acc.title = a.title
                if (a.year != null && (acc.year == null || a.year!! > acc.year!!)) acc.year = a.year
                if (acc.artist.isNullOrBlank()) acc.artist = a.artist
                if (acc.thumbnailUrl.isNullOrBlank()) acc.thumbnailUrl = a.thumbnailUrl
                acc.songCount = maxOf(acc.songCount, a.songCount)
                acc.duration = maxOf(acc.duration, a.duration)
                acc.createDate = minOf(acc.createDate, a.createDate)
                acc.lastUpdateTime = maxOf(acc.lastUpdateTime, a.lastUpdateTime)
                acc.sourceIds = mergeSources(acc.sourceIds, a.sourceIds)
            }
        }

        val songMap = LinkedHashMap<String, String>()
        val mergedSongs = LinkedHashMap<String, SongAcc>()
        for (s in oldSongs) {
            val newId = normalizeKeyPart(s.id)
            songMap[s.id] = newId
            // Remap the album reference now; an id outside albumMap is kept verbatim (or null).
            val newAlbumId = s.albumId?.let { albumMap[it] ?: it }
            val acc = mergedSongs[newId]
            if (acc == null) {
                mergedSongs[newId] = SongAcc(
                    s.title, s.duration, s.thumbnailUrl, newAlbumId, s.albumName, s.trackNumber,
                    s.albumArtist, s.releaseYear, s.liked, s.totalPlayTime, s.isTrash,
                    s.downloadState, s.createDate, s.modifyDate, s.sourceIds ?: "{}"
                )
            } else {
                if (acc.duration <= 0 && s.duration > 0) acc.duration = s.duration
                if (acc.thumbnailUrl.isNullOrBlank()) acc.thumbnailUrl = s.thumbnailUrl
                if (acc.albumId.isNullOrBlank()) acc.albumId = newAlbumId
                if (acc.albumName.isNullOrBlank()) acc.albumName = s.albumName
                if (acc.trackNumber <= 0 && s.trackNumber > 0) acc.trackNumber = s.trackNumber
                if (acc.albumArtist.isNullOrBlank()) acc.albumArtist = s.albumArtist
                if (acc.releaseYear <= 0 && s.releaseYear > 0) acc.releaseYear = s.releaseYear
                acc.liked = acc.liked || s.liked
                acc.totalPlayTime += s.totalPlayTime
                acc.isTrash = acc.isTrash && s.isTrash
                acc.downloadState = maxOf(acc.downloadState, s.downloadState)
                acc.createDate = minOf(acc.createDate, s.createDate)
                acc.modifyDate = maxOf(acc.modifyDate, s.modifyDate)
                acc.sourceIds = mergeSources(acc.sourceIds, s.sourceIds)
            }
        }

        // ---- drop children first, then the three keyed tables ------------------------

        db.execSQL("DROP TABLE IF EXISTS source_song")
        db.execSQL("DROP TABLE IF EXISTS song_artist_map")
        db.execSQL("DROP TABLE IF EXISTS song_album_map")
        db.execSQL("DROP TABLE IF EXISTS album_artist_map")
        db.execSQL("DROP TABLE IF EXISTS playlist_song_map")
        db.execSQL("DROP TABLE IF EXISTS event")
        db.execSQL("DROP TABLE IF EXISTS download")
        db.execSQL("DROP TABLE IF EXISTS related_song_map")
        db.execSQL("DROP TABLE IF EXISTS song")
        db.execSQL("DROP TABLE IF EXISTS album")
        db.execSQL("DROP TABLE IF EXISTS artist")

        // ---- recreate with the same schema (CREATE statements copied from Migrations.kt) ----

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `artist` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                "`sourceIds` TEXT NOT NULL DEFAULT '{}', `thumbnailUrl` TEXT, `bannerUrl` TEXT, " +
                "`description` TEXT, `createDate` INTEGER NOT NULL, `lastUpdateTime` INTEGER NOT NULL, " +
                "`blacklisted` INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(`id`))"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `album` (`id` TEXT NOT NULL, `sourceIds` TEXT NOT NULL, " +
                "`title` TEXT NOT NULL, `year` INTEGER, `artist` TEXT, `thumbnailUrl` TEXT, " +
                "`songCount` INTEGER NOT NULL, `duration` INTEGER NOT NULL, " +
                "`createDate` INTEGER NOT NULL, `lastUpdateTime` INTEGER NOT NULL, " +
                "PRIMARY KEY(`id`))"
        )
        // trackNumber / albumArtist / releaseYear are part of the real v8 schema
        // (MIGRATION_4_5 + the Room Song entity) and are preserved here.
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `song` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, `duration` INTEGER NOT NULL, " +
                "`thumbnailUrl` TEXT, `albumId` TEXT, `albumName` TEXT, " +
                "`trackNumber` INTEGER NOT NULL DEFAULT 0, `albumArtist` TEXT, `releaseYear` INTEGER NOT NULL DEFAULT 0, " +
                "`liked` INTEGER NOT NULL, `totalPlayTime` INTEGER NOT NULL, `isTrash` INTEGER NOT NULL, " +
                "`downloadState` INTEGER NOT NULL, `createDate` INTEGER NOT NULL, `modifyDate` INTEGER NOT NULL, " +
                "`sourceIds` TEXT NOT NULL DEFAULT '{}', PRIMARY KEY(`id`))"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_song_albumId` ON `song` (`albumId`)")

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `source_song` (" +
                "`songId` TEXT NOT NULL, `source` TEXT NOT NULL, `rawId` TEXT NOT NULL DEFAULT '', " +
                "`title` TEXT NOT NULL DEFAULT '', `artists` TEXT NOT NULL DEFAULT '', " +
                "`albumId` TEXT, `albumName` TEXT, `duration` INTEGER NOT NULL DEFAULT -1, " +
                "`thumbnailUrl` TEXT, `trackNumber` INTEGER NOT NULL DEFAULT 0, " +
                "`releaseYear` INTEGER NOT NULL DEFAULT 0, `filePath` TEXT, `fileSize` INTEGER NOT NULL DEFAULT 0, " +
                "`updateTime` INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(`songId`, `source`))"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `song_artist_map` (`songId` TEXT NOT NULL, `artistId` TEXT NOT NULL, " +
                "`position` INTEGER NOT NULL, PRIMARY KEY(`songId`, `artistId`), " +
                "FOREIGN KEY(`songId`) REFERENCES `song`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , " +
                "FOREIGN KEY(`artistId`) REFERENCES `artist`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_song_artist_map_artistId` ON `song_artist_map` (`artistId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_song_artist_map_songId` ON `song_artist_map` (`songId`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `song_album_map` (`songId` TEXT NOT NULL, `albumId` TEXT NOT NULL, " +
                "`index` INTEGER, PRIMARY KEY(`songId`, `albumId`), " +
                "FOREIGN KEY(`songId`) REFERENCES `song`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , " +
                "FOREIGN KEY(`albumId`) REFERENCES `album`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_song_album_map_albumId` ON `song_album_map` (`albumId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_song_album_map_songId` ON `song_album_map` (`songId`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `album_artist_map` (`albumId` TEXT NOT NULL, `artistId` TEXT NOT NULL, " +
                "`order` INTEGER NOT NULL, PRIMARY KEY(`albumId`, `artistId`), " +
                "FOREIGN KEY(`albumId`) REFERENCES `album`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , " +
                "FOREIGN KEY(`artistId`) REFERENCES `artist`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_album_artist_map_albumId` ON `album_artist_map` (`albumId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_album_artist_map_artistId` ON `album_artist_map` (`artistId`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `playlist_song_map` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`playlistId` TEXT NOT NULL, `songId` TEXT NOT NULL, `position` INTEGER NOT NULL, " +
                "FOREIGN KEY(`playlistId`) REFERENCES `playlist`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , " +
                "FOREIGN KEY(`songId`) REFERENCES `song`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_playlist_song_map_playlistId` ON `playlist_song_map` (`playlistId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_playlist_song_map_songId` ON `playlist_song_map` (`songId`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `event` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`songId` TEXT NOT NULL, `timestamp` INTEGER NOT NULL, `playTime` INTEGER NOT NULL, " +
                "FOREIGN KEY(`songId`) REFERENCES `song`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_event_songId` ON `event` (`songId`)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `download` (`id` INTEGER NOT NULL, `songId` TEXT NOT NULL, PRIMARY KEY(`id`))")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `related_song_map` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`songId` TEXT NOT NULL, `relatedSongId` TEXT NOT NULL, " +
                "FOREIGN KEY(`songId`) REFERENCES `song`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , " +
                "FOREIGN KEY(`relatedSongId`) REFERENCES `song`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_related_song_map_songId` ON `related_song_map` (`songId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_related_song_map_relatedSongId` ON `related_song_map` (`relatedSongId`)")

        // ---- insert parents first: artist, album, song --------------------------------

        for ((newId, a) in mergedArtists) {
            val values = ContentValues().apply {
                put("id", newId); put("name", a.name); put("sourceIds", a.sourceIds)
                put("thumbnailUrl", a.thumbnailUrl); put("bannerUrl", a.bannerUrl); put("description", a.description)
                put("createDate", a.createDate); put("lastUpdateTime", a.lastUpdateTime)
                put("blacklisted", if (a.blacklisted) 1 else 0)
            }
            db.insert("artist", 0, values)
        }
        for ((newId, a) in mergedAlbums) {
            val values = ContentValues().apply {
                put("id", newId); put("sourceIds", a.sourceIds); put("title", a.title)
                put("year", a.year); put("artist", a.artist); put("thumbnailUrl", a.thumbnailUrl)
                put("songCount", a.songCount); put("duration", a.duration)
                put("createDate", a.createDate); put("lastUpdateTime", a.lastUpdateTime)
            }
            db.insert("album", 0, values)
        }
        for ((newId, s) in mergedSongs) {
            val values = ContentValues().apply {
                put("id", newId); put("title", s.title); put("duration", s.duration)
                put("thumbnailUrl", s.thumbnailUrl); put("albumId", s.albumId); put("albumName", s.albumName)
                put("trackNumber", s.trackNumber); put("albumArtist", s.albumArtist); put("releaseYear", s.releaseYear)
                put("liked", if (s.liked) 1 else 0); put("totalPlayTime", s.totalPlayTime)
                put("isTrash", if (s.isTrash) 1 else 0); put("downloadState", s.downloadState)
                put("createDate", s.createDate); put("modifyDate", s.modifyDate); put("sourceIds", s.sourceIds)
            }
            db.insert("song", 0, values)
        }

        // ---- insert remapped child rows ---------------------------------------------

        // source_song: only songId is a library key; albumId stays the raw source id.
        val seenSourceSong = LinkedHashSet<Pair<String, String>>()
        for (row in sourceSongs) {
            val newSongId = songMap[row.songId] ?: continue
            if (!seenSourceSong.add(newSongId to row.source)) continue
            val values = ContentValues().apply {
                put("songId", newSongId); put("source", row.source); put("rawId", row.rawId)
                put("title", row.title); put("artists", row.artists); put("albumId", row.albumId)
                put("albumName", row.albumName); put("duration", row.duration); put("thumbnailUrl", row.thumbnailUrl)
                put("trackNumber", row.trackNumber); put("releaseYear", row.releaseYear); put("filePath", row.filePath)
                put("fileSize", row.fileSize); put("updateTime", row.updateTime)
            }
            db.insert("source_song", 0, values)
        }

        val seenSongArtist = LinkedHashSet<Pair<String, String>>()
        for (row in songArtistMaps) {
            val newSongId = songMap[row.songId] ?: continue
            val newArtistId = artistMap[row.artistId] ?: continue
            if (!seenSongArtist.add(newSongId to newArtistId)) continue
            val values = ContentValues().apply {
                put("songId", newSongId); put("artistId", newArtistId); put("position", row.position)
            }
            db.insert("song_artist_map", 0, values)
        }

        val seenSongAlbum = LinkedHashSet<Pair<String, String>>()
        for (row in songAlbumMaps) {
            val newSongId = songMap[row.songId] ?: continue
            val newAlbumId = albumMap[row.albumId] ?: continue
            if (!seenSongAlbum.add(newSongId to newAlbumId)) continue
            // "index" is a SQL keyword: db.insert would emit it unquoted.
            db.execSQL(
                "INSERT INTO song_album_map (songId, albumId, \"index\") VALUES (?, ?, ?)",
                arrayOf<Any?>(newSongId, newAlbumId, row.index)
            )
        }

        val seenAlbumArtist = LinkedHashSet<Pair<String, String>>()
        for (row in albumArtistMaps) {
            val newAlbumId = albumMap[row.albumId] ?: continue
            val newArtistId = artistMap[row.artistId] ?: continue
            if (!seenAlbumArtist.add(newAlbumId to newArtistId)) continue
            // "order" is a SQL keyword: use execSQL with a quoted identifier too.
            db.execSQL(
                "INSERT INTO album_artist_map (albumId, artistId, \"order\") VALUES (?, ?, ?)",
                arrayOf<Any?>(newAlbumId, newArtistId, row.order)
            )
        }

        for (row in playlistMaps) {
            val newSongId = songMap[row.songId] ?: continue
            val values = ContentValues().apply {
                put("id", row.id); put("playlistId", row.playlistId); put("songId", newSongId); put("position", row.position)
            }
            db.insert("playlist_song_map", 0, values)
        }
        for (row in events) {
            val newSongId = songMap[row.songId] ?: continue
            val values = ContentValues().apply {
                put("id", row.id); put("songId", newSongId); put("timestamp", row.timestamp); put("playTime", row.playTime)
            }
            db.insert("event", 0, values)
        }
        for (row in downloads) {
            val newSongId = songMap[row.songId] ?: continue
            val values = ContentValues().apply {
                put("id", row.id); put("songId", newSongId)
            }
            db.insert("download", 0, values)
        }

        val seenRelated = LinkedHashSet<Pair<String, String>>()
        for (row in related) {
            val newSongId = songMap[row.songId] ?: continue
            val newRelatedId = songMap[row.relatedSongId] ?: continue
            if (!seenRelated.add(newSongId to newRelatedId)) continue
            val values = ContentValues().apply {
                put("id", row.id); put("songId", newSongId); put("relatedSongId", newRelatedId)
            }
            db.insert("related_song_map", 0, values)
        }
}

/** v8 -> v9: legacy keys -> [normalizeKeyPart] (uppercase, 繁->简, whitespace-free). */
val MIGRATION_8_9 = object : Migration(8, 9) {
    override fun migrate(db: SupportSQLiteDatabase) = rekeyAllTables(db)
}

/**
 * v9 -> v10: [normalizeKeyPart] now removes all whitespace from keys instead
 * of collapsing it to one space; existing library keys must be rekeyed so
 * lookups with the new rules still find their rows. Display text is untouched.
 */
val MIGRATION_9_10 = object : Migration(9, 10) {
    override fun migrate(db: SupportSQLiteDatabase) = rekeyAllTables(db)
}

/** v10 -> v11: nullable per-song default playback source (Source.name). */
val MIGRATION_10_11 = object : Migration(10, 11) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE song ADD COLUMN defaultSource TEXT")
    }
}

/** v11 -> v12: per-song lyrics provider and lyrics offset (moved out of global prefs). */
val MIGRATION_11_12 = object : Migration(11, 12) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE song ADD COLUMN lyricsSource TEXT")
        db.execSQL("ALTER TABLE song ADD COLUMN lyricsOffsetMs INTEGER NOT NULL DEFAULT 0")
    }
}
