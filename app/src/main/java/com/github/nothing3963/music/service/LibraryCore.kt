package com.github.nothing3963.music.service

import com.github.nothing3963.music.db.MusicDatabase
import com.github.nothing3963.music.db.albumArtistName
import com.github.nothing3963.music.db.albumKey
import com.github.nothing3963.music.db.artistKey
import com.github.nothing3963.music.db.artistRefsFrom
import com.github.nothing3963.music.db.dbKeyOf
import com.github.nothing3963.music.db.entities.Album
import com.github.nothing3963.music.db.entities.Artist
import com.github.nothing3963.music.db.entities.Song
import com.github.nothing3963.music.db.entities.SongAlbumMap
import com.github.nothing3963.music.db.entities.SongArtistMap
import com.github.nothing3963.music.db.entities.SourceSong
import com.github.nothing3963.music.db.firstAlbumArtist
import com.github.nothing3963.music.db.isMissingAlbum
import com.github.nothing3963.music.db.mergeSourceIds
import com.github.nothing3963.music.db.parseSourceIds
import com.github.nothing3963.music.db.primaryArtistName
import com.github.nothing3963.music.db.resolveExistingSong
import com.github.nothing3963.music.db.songKey
import com.github.nothing3963.music.db.splitArtistNames
import com.github.nothing3963.music.db.toSong
import com.github.nothing3963.music.db.withNormalizedArtists
import com.github.nothing3963.music.models.AlbumRef
import com.github.nothing3963.music.models.SongItem
import com.github.nothing3963.music.models.Source
import com.github.nothing3963.music.playback.StreamResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Library persistence core: save/merge of songs, per-source rows, local-tag
 * mirroring, blacklist, and library-row resolution. Constructed with the
 * [MusicDatabase] and the local tag reader; touches no view and no playback.
 * Sinks below orchestration: [SongInfoRefresher] and [LocalFilesService] sit
 * on top of it. The ViewModel facade delegates here per-method.
 */
class LibraryCore(
    private val db: MusicDatabase,
    private val tagReader: LocalTagReader
) {

    /** Saves/merges [item] into the library; returns the resolved library key, or null when skipped (blacklisted). */
    suspend fun saveSong(item: SongItem): String? = withContext(Dispatchers.IO) {
        if (StreamResolver.isBlacklisted(item)) return@withContext null
        val item = item.withNormalizedArtists()
        val dao = db.songDao()
        val incomingPrimary = primaryArtistName(item)
        val incomingAlbumTitle = item.album?.title?.takeIf { !isMissingAlbum(it) }
        val incomingAlbumId = if (incomingAlbumTitle == null) null else item.album?.id?.takeIf { it.isNotBlank() }
        val resolvedAlbumKey = if (incomingAlbumTitle == null) null
            else albumKey(albumArtistName(item), incomingAlbumTitle)
        val existing = item.dbKey?.let { dao.getById(it) }
            ?: resolveExistingSong(dao, item.title, incomingPrimary, item.album?.title, item.source.name)
        val resolvedKey = existing?.id ?: item.dbKey
            ?: songKey(item.title, incomingPrimary, incomingAlbumTitle)
        val song = item.toSong(liked = existing?.liked ?: false).copy(
            id = resolvedKey,
            totalPlayTime = existing?.totalPlayTime ?: 0L,
            createDate = existing?.createDate ?: System.currentTimeMillis(),
            sourceIds = mergeSourceIds(existing?.sourceIds, item.source.name, item.id),
            thumbnailUrl = item.thumbnailUrl ?: existing?.thumbnailUrl,
            albumId = resolvedAlbumKey ?: existing?.albumId,
            albumName = incomingAlbumTitle ?: existing?.albumName,
            trackNumber = if (item.trackNumber > 0) item.trackNumber else existing?.trackNumber ?: 0,
            albumArtist = firstAlbumArtist(item.albumArtist)
                ?: existing?.albumArtist?.let { firstAlbumArtist(it) },
            releaseYear = if (item.releaseYear > 0) item.releaseYear else existing?.releaseYear ?: 0,
            duration = if (item.duration > 0) item.duration else existing?.duration ?: item.duration,
            // Per-song lyrics settings live on the library row; re-saving the
            // song (playing it again) must not wipe them back to defaults.
            lyricsSource = existing?.lyricsSource,
            lyricsOffsetMs = existing?.lyricsOffsetMs ?: 0
        )
        dao.insert(song)
        val keptArtists = item.artists.filter { it.name.isNotBlank() }
        if (keptArtists.isNotEmpty()) {
            val now = System.currentTimeMillis()
            val keys = keptArtists.map { a ->
                val key = artistKey(a.name)
                val existingRow = db.artistDao().getById(key)
                db.artistDao().insert(
                    Artist(
                        id = key,
                        name = existingRow?.name ?: a.name.trim(),
                        sourceIds = mergeSourceIds(existingRow?.sourceIds, item.source.name, a.id),
                        thumbnailUrl = existingRow?.thumbnailUrl,
                        bannerUrl = existingRow?.bannerUrl,
                        description = existingRow?.description,
                        createDate = existingRow?.createDate ?: now,
                        lastUpdateTime = now
                    )
                )
                key
            }
            db.mapDao().insertSongArtists(
                keys.mapIndexed { idx, k -> SongArtistMap(resolvedKey, k, idx) }
            )
        }
        resolvedAlbumKey?.let { key ->
            // REPLACE would wipe previously fetched album fields when this import has none.
            val existingAlbum = db.albumDao().getById(key)
            db.albumDao().insert(
                Album(
                    id = key,
                    sourceIds = mergeSourceIds(existingAlbum?.sourceIds, item.source.name, incomingAlbumId),
                    title = incomingAlbumTitle ?: existingAlbum?.title ?: "",
                    year = item.releaseYear.takeIf { it > 0 } ?: existingAlbum?.year,
                    artist = firstAlbumArtist(item.albumArtist)
                        ?: existingAlbum?.artist?.let { firstAlbumArtist(it) }
                        ?: firstAlbumArtist(incomingPrimary),
                    // Persist the song's cover so the library album list has an
                    // image; keep a previously fetched cover when this item has none.
                    thumbnailUrl = item.thumbnailUrl?.takeIf { it.isNotBlank() }
                        ?: existingAlbum?.thumbnailUrl,
                    songCount = existingAlbum?.songCount ?: 0,
                    duration = existingAlbum?.duration ?: 0L,
                    createDate = existingAlbum?.createDate ?: System.currentTimeMillis(),
                    lastUpdateTime = System.currentTimeMillis()
                )
            )
            db.mapDao().insertSongAlbums(listOf(SongAlbumMap(resolvedKey, key, null)))
        }
        storeSourceInfo(resolvedKey, item)
        resolvedKey
    }

    suspend fun saveSongs(items: List<SongItem>): List<String> = items.mapNotNull { saveSong(it) }

    /** Persists one source's view of a song into source_song (used by song-details source tabs). */
    suspend fun storeSourceInfo(
        songId: String,
        item: SongItem,
        filePath: String? = null,
        fileSize: Long = 0L
    ) {
        if (item.source == Source.LOCAL && item.id.isBlank()) return
        var data = item
        var path = filePath
        var size = fileSize
        // Local rows must reflect the file's own MP3TAG even when the item came from a merged library row.
        if (item.source == Source.LOCAL) {
            val tag = tagReader.read(item.id)
            if (tag != null) {
                data = item.copy(
                    title = tag.title ?: item.title,
                    duration = if (tag.duration > 0) tag.duration else item.duration,
                    artists = if (tag.artist.isNullOrBlank()) item.artists else artistRefsFrom(tag.artist),
                    artistText = if (tag.artist.isNullOrBlank()) item.artistText
                        else com.github.nothing3963.music.db.normalizeArtistText(tag.artist),
                    album = tag.album?.let { AlbumRef(null, it) } ?: item.album,
                    trackNumber = tag.track,
                    releaseYear = tag.year
                )
                // Fall back to the display name so the tab can still show a file name when DATA is unavailable.
                path = tag.path ?: tag.fileName
                size = if (tag.size > 0) tag.size else try {
                    File(tag.path ?: "").takeIf { it.isFile }?.length() ?: 0L
                } catch (e: Exception) { 0L }
                syncLocalTagsToLibrary(songId, tag)
            }
        }
        db.sourceSongDao().insert(
            SourceSong(
                songId = songId,
                source = data.source.name,
                rawId = data.id,
                title = data.title,
                artists = data.artists.joinToString(", ") { it.name }.ifBlank { data.artistText ?: "" },
                albumId = data.album?.id,
                albumName = data.album?.title,
                duration = data.duration,
                thumbnailUrl = data.thumbnailUrl,
                trackNumber = data.trackNumber,
                releaseYear = data.releaseYear,
                filePath = path,
                fileSize = size
            )
        )
    }

    /**
     * Rows carrying only the LOCAL source take their merged identity from the file:
     * mirror MP3TAG fields into the song row and its artist map. Rows merged with a
     * network source keep the network metadata.
     */
    suspend fun syncLocalTagsToLibrary(songId: String, tag: LocalTagInfo) {
        val row = db.songDao().getById(songId) ?: return
        val ids = parseSourceIds(row.sourceIds)
        if (ids.keys.any { it != Source.LOCAL.name }) return
        val artistNames = splitArtistNames(tag.artist)
        val title = tag.title?.takeIf { it.isNotBlank() } ?: row.title
        val duration = tag.duration.takeIf { it > 0 } ?: row.duration
        val album = tag.album?.takeIf { !isMissingAlbum(it) } ?: row.albumName
        val track = tag.track.takeIf { it > 0 } ?: row.trackNumber
        val year = tag.year.takeIf { it > 0 } ?: row.releaseYear
        val albumArtist = firstAlbumArtist(tag.albumArtist) ?: row.albumArtist?.let { firstAlbumArtist(it) }
        val currentArtists = try {
            db.mapDao().artistsOfSong(songId).map { it.name }
        } catch (e: Exception) { emptyList() }
        val artistsChanged = artistNames.isNotEmpty() && artistNames != currentArtists
        if (title != row.title || duration != row.duration || album != row.albumName ||
            track != row.trackNumber || year != row.releaseYear ||
            albumArtist != row.albumArtist || artistsChanged
        ) {
            val newAlbumKey = album.takeIf { !isMissingAlbum(it) }
                ?.let { albumKey(albumArtist ?: artistNames.firstOrNull(), it) }
            if (newAlbumKey != null && album != null) {
                val existingAlbum = db.albumDao().getById(newAlbumKey)
                db.albumDao().insert(
                    Album(
                        id = newAlbumKey,
                        sourceIds = existingAlbum?.sourceIds ?: "{}",
                        title = album,
                        artist = albumArtist ?: existingAlbum?.artist?.let { firstAlbumArtist(it) },
                        thumbnailUrl = existingAlbum?.thumbnailUrl,
                        songCount = existingAlbum?.songCount ?: 0,
                        duration = existingAlbum?.duration ?: 0L,
                        createDate = existingAlbum?.createDate ?: System.currentTimeMillis(),
                        lastUpdateTime = System.currentTimeMillis()
                    )
                )
                db.mapDao().insertSongAlbums(listOf(SongAlbumMap(songId, newAlbumKey, null)))
            }
            db.songDao().insert(
                row.copy(
                    title = title,
                    duration = duration,
                    albumName = album,
                    albumId = newAlbumKey ?: row.albumId,
                    trackNumber = track,
                    releaseYear = year,
                    albumArtist = albumArtist,
                    modifyDate = System.currentTimeMillis()
                )
            )
        }
        if (artistsChanged) {
            db.mapDao().deleteSongArtists(songId)
            artistNames.forEachIndexed { idx, name ->
                val aid = artistKey(name)
                val existing = db.artistDao().getById(aid)
                db.artistDao().insert(
                    Artist(
                        id = aid,
                        name = existing?.name ?: name,
                        sourceIds = mergeSourceIds(existing?.sourceIds, Source.LOCAL.name, null),
                        thumbnailUrl = existing?.thumbnailUrl,
                        bannerUrl = existing?.bannerUrl,
                        description = existing?.description,
                        createDate = existing?.createDate ?: System.currentTimeMillis(),
                        lastUpdateTime = System.currentTimeMillis()
                    )
                )
                db.mapDao().insertSongArtists(listOf(SongArtistMap(songId, aid, idx)))
            }
        }
    }

    /** Stored per-source metadata for a library song (for the song-details tabs). */
    suspend fun sourceInfoFor(songId: String, source: Source) = db.sourceSongDao().get(songId, source.name)

    suspend fun allSourceInfo(songId: String) = db.sourceSongDao().forSong(songId)

    suspend fun toggleLike(item: SongItem): Boolean {
        val key = saveSong(item) ?: return false
        val newLiked = !(db.songDao().getById(key)?.liked ?: false)
        db.songDao().setLiked(key, newLiked, System.currentTimeMillis())
        return newLiked
    }

    /** Existing library row for [item] (merged-row aware), or null when not in the library. */
    suspend fun resolveLibraryRow(item: SongItem): Song? {
        val dao = db.songDao()
        return item.dbKey?.let { dao.getById(it) }
            ?: resolveExistingSong(
                dao, item.title,
                primaryArtistName(item),
                item.album?.title, item.source.name
            )
    }

    /** Whether this song already has a local file (merged LOCAL source) that still exists. */
    suspend fun hasValidLocalFile(item: SongItem): Boolean = withContext(Dispatchers.IO) {
        if (item.source == Source.LOCAL) return@withContext StreamResolver.localFileExists(item.id)
        val row = resolveLibraryRow(item)
        val localId = row?.let { parseSourceIds(it.sourceIds)["LOCAL"] }
            ?: return@withContext false
        StreamResolver.localFileExists(localId)
    }

    /** Whether this song was already downloaded through the app (merged row aware). */
    suspend fun isDownloaded(item: SongItem): Boolean = withContext(Dispatchers.IO) {
        val row = resolveLibraryRow(item) ?: return@withContext false
        row.downloadState == 2 || db.miscDao().getDownload(row.id) != null
    }

    suspend fun isLiked(id: String): Boolean = db.songDao().getById(id)?.liked ?: false

    /** Sets the default playback source for a song row (null = automatic). Returns updated rows. */
    suspend fun setDefaultSource(songId: String, source: Source?): Int = withContext(Dispatchers.IO) {
        db.songDao().setDefaultSource(songId, source?.name)
        1
    }

    /** Saved lyrics-vs-audio offset (ms) for a library song, 0 when unset / not in library. */
    suspend fun lyricsOffsetFor(songId: String): Int = withContext(Dispatchers.IO) {
        db.songDao().getById(songId)?.lyricsOffsetMs ?: 0
    }

    /** Saves the user-picked lyrics provider for a song row (null/AUTO = automatic chain). */
    suspend fun setLyricsSource(songId: String, provider: String?): Int = withContext(Dispatchers.IO) {
        val stored = provider?.trim()?.uppercase()?.takeIf { it.isNotEmpty() && it != "AUTO" }
        db.songDao().setLyricsSource(songId, stored)
        1
    }

    /** Saves this song's lyrics-vs-audio offset (ms) onto its library row. */
    suspend fun setLyricsOffset(songId: String, offsetMs: Int): Int = withContext(Dispatchers.IO) {
        db.songDao().setLyricsOffsetMs(songId, offsetMs)
        1
    }

    /** Sets the default source for every song in [ids] whose sourceIds contain [source]. */
    suspend fun setPlaylistDefaultSource(playlistId: String, source: Source): Int = withContext(Dispatchers.IO) {
        val songs = db.playlistDao().observeSongs(playlistId).first()
        var ok = 0
        for (song in songs) {
            if (parseSourceIds(song.sourceIds).containsKey(source.name)) {
                db.songDao().setDefaultSource(song.id, source.name)
                ok++
            }
        }
        ok
    }

    /** Deletes all play-history events for a song (the song stays in the library). */
    suspend fun removeHistory(songKey: String) = withContext(Dispatchers.IO) {
        try { db.eventDao().deleteBySong(songKey) } catch (e: Exception) { }
    }

    /** Deletes play-history events for every song by the named artist. */
    suspend fun removeArtistHistory(artistName: String) = withContext(Dispatchers.IO) {
        val artist = db.artistDao().getByName(artistName) ?: return@withContext
        val songs = try { db.mapDao().songsByArtist(artist.id).first() } catch (e: Exception) { emptyList() }
        for (song in songs) {
            try { db.eventDao().deleteBySong(song.id) } catch (e: Exception) { }
        }
    }

    /**
     * Removes a song from the library DB (cascades to playlist/history/
     * artist maps); its download record is deleted explicitly.
     */
    suspend fun removeFromLibrary(item: SongItem) = withContext(Dispatchers.IO) {
        val key = dbKeyOf(item)
        val song = db.songDao().getById(key) ?: return@withContext
        try { db.miscDao().deleteDownload(key) } catch (e: Exception) { }
        db.songDao().delete(song)
    }

    suspend fun refreshBlacklistCache() {
        StreamResolver.blacklistKeys = try {
            db.artistDao().blacklistedNames().map { artistKey(it) }.toSet()
        } catch (e: Exception) {
            emptySet()
        }
    }

    /**
     * Blacklists an artist (an attribute of their library row, created
     * if absent): their songs stay in the DB but are filtered out of
     * library lists, and future saves/plays are kept out by the
     * entry-point checks.
     */
    suspend fun addArtistToBlacklist(artistName: String) = withContext(Dispatchers.IO) {
        val trimmed = artistName.trim()
        if (trimmed.isEmpty()) return@withContext
        val key = artistKey(trimmed)
        if (db.artistDao().getById(key) == null) {
            val now = System.currentTimeMillis()
            db.artistDao().insert(
                Artist(
                    id = key, name = trimmed, sourceIds = "{}",
                    createDate = now, lastUpdateTime = now
                )
            )
        }
        db.artistDao().setBlacklisted(key, true)
        refreshBlacklistCache()
    }

    /** Clears an artist's blacklist flag. Does not affect the play queue or saved local playlists. */
    suspend fun removeArtistFromBlacklist(artistName: String) = withContext(Dispatchers.IO) {
        val key = artistKey(artistName)
        db.artistDao().setBlacklisted(key, false)
        refreshBlacklistCache()
    }

    /** Fills artist names from song_artist_map for DB-derived items that lost them in toItem conversion. */
    suspend fun withArtistNames(items: List<SongItem>): List<SongItem> = withContext(Dispatchers.IO) {
        if (items.isEmpty()) return@withContext items
        val needed = items.filter { it.artists.isEmpty() && it.artistText.isNullOrBlank() }
        if (needed.isEmpty()) return@withContext items
        val ids = needed.map { dbKeyOf(it) }.toSet()
        val bySong = try {
            db.mapDao().allSongArtists().filter { it.songId in ids }.groupBy { it.songId }
        } catch (e: Exception) {
            emptyMap()
        }
        if (bySong.isEmpty()) return@withContext items
        items.map { item ->
            if (item.artists.isNotEmpty() || !item.artistText.isNullOrBlank()) {
                item
            } else {
                val names = bySong[dbKeyOf(item)]?.joinToString(", ") { it.artistName }.orEmpty()
                if (names.isBlank()) {
                    item
                } else {
                    item.copy(
                        artists = artistRefsFrom(names),
                        artistText = com.github.nothing3963.music.db.normalizeArtistText(names)
                    )
                }
            }
        }
    }
}
