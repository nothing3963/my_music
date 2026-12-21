package com.github.nothing3963.music.service

import com.github.nothing3963.music.db.MusicDatabase
import com.github.nothing3963.music.db.albumKey
import com.github.nothing3963.music.db.artistKey
import com.github.nothing3963.music.db.artistRefsFrom
import com.github.nothing3963.music.db.dbKeyOf
import com.github.nothing3963.music.db.entities.Album
import com.github.nothing3963.music.db.entities.Artist
import com.github.nothing3963.music.db.entities.SongAlbumMap
import com.github.nothing3963.music.db.entities.SongArtistMap
import com.github.nothing3963.music.db.isMissingAlbum
import com.github.nothing3963.music.db.mergeSourceIds
import com.github.nothing3963.music.db.normalizeKeyPart
import com.github.nothing3963.music.db.parseSourceIds
import com.github.nothing3963.music.db.withNormalizedArtists
import com.github.nothing3963.music.models.AlbumRef
import com.github.nothing3963.music.models.SongItem
import com.github.nothing3963.music.models.Source
import com.github.nothing3963.music.network.DEFAULT_CANDIDATE_ORDER
import com.github.nothing3963.music.playback.StreamResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Re-fetches a song's metadata from its merged sources and writes back the
 * per-source rows and the merged library row. Sits on top of [LibraryCore]
 * (row resolution / storing) and uses [SourceService] only for its raw
 * client dispatch; local candidates go through [LocalTagReader].
 */
class SongInfoRefresher(
    private val db: MusicDatabase,
    private val library: LibraryCore,
    private val sources: SourceService,
    private val tagReader: LocalTagReader
) {

    /**
     * Ensures each merged source has a stored row, fetching missing ones from their own source/file.
     * Local rows are re-read on every call; [localMediaId] covers detected-but-unmerged local files.
     */
    suspend fun ensureSourceInfo(item: SongItem, localMediaId: String? = null): Int = withContext(Dispatchers.IO) {
        val row = library.resolveLibraryRow(item)
        val key = row?.id ?: dbKeyOf(item)
        var added = 0
        val ids = mutableMapOf<String, String>()
        row?.let { ids.putAll(parseSourceIds(it.sourceIds)) }
        if (item.source != Source.LOCAL && item.id.isNotBlank()) ids[item.source.name] = item.id
        if (!localMediaId.isNullOrBlank()) ids["LOCAL"] = localMediaId
        else if (item.source == Source.LOCAL && item.id.isNotBlank()) ids["LOCAL"] = item.id
        val sources = ids.keys.mapNotNull { runCatching { Source.valueOf(it) }.getOrNull() }.toSet()
            .ifEmpty { setOf(item.source) }
        for (src in sources) {
            // Local rows are always re-read from the file so the tag fields stay complete/current.
            if (db.sourceSongDao().get(key, src.name) != null && src != Source.LOCAL) continue
            if (src == Source.LOCAL) {
                val localId = ids["LOCAL"]
                if (!localId.isNullOrBlank()) {
                    val tag = tagReader.read(localId)
                    if (tag != null) {
                        library.storeSourceInfo(
                            key,
                            SongItem(
                                id = localId, title = tag.title ?: "", duration = tag.duration,
                                artists = artistRefsFrom(tag.artist),
                                album = tag.album?.let { AlbumRef(null, it) },
                                source = Source.LOCAL, artistText = tag.artist,
                                trackNumber = tag.track, releaseYear = tag.year
                            ),
                            filePath = tag.path, fileSize = tag.size
                        )
                        added++
                    }
                }
            } else {
                val rid = ids[src.name]
                if (rid.isNullOrBlank()) continue
                val result = try { fetchSourceSongInfo(item, src, rid) } catch (e: Exception) { null }
                if (result != null) {
                    library.storeSourceInfo(key, result.copy(id = rid))
                    added++
                }
            }
        }
        added
    }

    /** Re-fetches this song's metadata from its merged sources (candidate order) and updates the library row. */
    suspend fun refreshSongInfo(item: SongItem): Boolean = withContext(Dispatchers.IO) {
        try {
            val dao = db.songDao()
            val row = library.resolveLibraryRow(item)
            val candidates = linkedMapOf<Source, String>()
            row?.let { r ->
                parseSourceIds(r.sourceIds).forEach { (sName, rid) ->
                    runCatching { Source.valueOf(sName) }.getOrNull()?.let { src ->
                        if (rid.isNotBlank()) candidates[src] = rid
                    }
                }
            }
            if (item.id.isNotBlank()) candidates[item.source] = item.id
            val baseTitle = row?.title?.takeIf { it.isNotBlank() } ?: item.title
            val baseArtist = (row?.let { r ->
                try { db.mapDao().artistsOfSong(r.id).joinToString(", ") { it.name } } catch (e: Exception) { "" }
            }.orEmpty()).ifBlank {
                item.artists.joinToString(", ") { it.name }.ifBlank { item.artistText ?: "" }
            }
            val baseAlbum = row?.albumName ?: item.album?.title ?: ""
            if (baseTitle.isBlank()) return@withContext false
            val query = listOfNotNull(baseArtist.takeIf { it.isNotBlank() }, baseTitle).joinToString(" ").trim()
            val order = (StreamResolver.candidateOrder + DEFAULT_CANDIDATE_ORDER + listOf(Source.LOCAL)).distinct()
            var fetched: SongItem? = null
            var anyStored = false
            val key = row?.id ?: dbKeyOf(item)
            for (src in order) {
                val rid = candidates[src] ?: continue
                if (src == Source.LOCAL) {
                    // Refresh the local file's own tag data.
                    val tag = tagReader.read(rid)
                    if (tag != null) {
                        library.storeSourceInfo(
                            key,
                            SongItem(
                                id = rid, title = tag.title ?: "", duration = tag.duration,
                                artists = artistRefsFrom(tag.artist),
                                album = tag.album?.let { AlbumRef(null, it) },
                                source = Source.LOCAL, artistText = tag.artist,
                                trackNumber = tag.track, releaseYear = tag.year
                            ),
                            filePath = tag.path
                        )
                        anyStored = true
                    }
                    continue
                }
                val results = try {
                    listOfNotNull(fetchSourceSongInfo(item, src, rid))
                } catch (e: Exception) {
                    emptyList()
                }
                val match = results.firstOrNull { it.id == rid }
                    ?: results.firstOrNull { r ->
                        normalizeKeyPart(r.title) == normalizeKeyPart(baseTitle) &&
                            (
                                r.artists.any { a ->
                                    baseArtist.split(",").any { bn ->
                                        normalizeKeyPart(a.name) == normalizeKeyPart(bn.trim())
                                    }
                                } ||
                                    normalizeKeyPart(r.album?.title.orEmpty()) == normalizeKeyPart(baseAlbum)
                                )
                    }
                if (match != null) {
                    // Store this source's own view separately so its tab shows only its data.
                    library.storeSourceInfo(key, match.copy(id = rid))
                    anyStored = true
                    if (fetched == null) fetched = match
                }
            }
            if (fetched == null) {
                // Broad fallback (e.g. local-only songs): search every network source by title/artist.
                val baseArtistParts = baseArtist.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                for (src in order) {
                    if (src == Source.LOCAL) continue
                    val results = try {
                        // Unloaded (disabled) sources have no client: skip.
                        sources.songSourceOrNull(src)?.searchSongs(query, 0)?.first ?: continue
                    } catch (e: Exception) {
                        continue
                    }
                    val titled = results.filter {
                        normalizeKeyPart(it.title) == normalizeKeyPart(baseTitle)
                    }
                    val best = titled.maxByOrNull { matchScore(it, baseArtistParts, baseAlbum) }
                    if (best != null && (matchScore(best, baseArtistParts, baseAlbum) > 0 || (baseArtist.isBlank() && baseAlbum.isBlank()))) {
                        fetched = best
                        break
                    }
                }
            }
            val f = fetched
            if (row != null && f != null) {
                val newAlbumTitle = f.album?.title?.takeIf { !isMissingAlbum(it) }
                val rawAlbumId = f.album?.id?.takeIf { it.isNotBlank() }
                val albumArtist = com.github.nothing3963.music.db.firstAlbumArtist(f.albumArtist)
                    ?: f.artists.firstOrNull()?.name?.let { com.github.nothing3963.music.db.firstAlbumArtist(it) }
                    ?: row.albumArtist?.let { com.github.nothing3963.music.db.firstAlbumArtist(it) }
                val newAlbumKey = newAlbumTitle?.let { albumKey(albumArtist, it) }
                if (newAlbumKey != null) {
                    val existingAlbum = db.albumDao().getById(newAlbumKey)
                    db.albumDao().insert(
                        Album(
                            id = newAlbumKey,
                            sourceIds = mergeSourceIds(existingAlbum?.sourceIds, f.source.name, rawAlbumId),
                            title = newAlbumTitle,
                            year = (f.releaseYear.takeIf { it > 0 } ?: existingAlbum?.year),
                            artist = existingAlbum?.artist?.let { com.github.nothing3963.music.db.firstAlbumArtist(it) }
                                ?: albumArtist,
                            thumbnailUrl = f.thumbnailUrl?.takeIf { it.isNotBlank() }
                                ?: existingAlbum?.thumbnailUrl,
                            songCount = existingAlbum?.songCount ?: 0,
                            duration = existingAlbum?.duration ?: 0L,
                            createDate = existingAlbum?.createDate ?: System.currentTimeMillis(),
                            lastUpdateTime = System.currentTimeMillis()
                        )
                    )
                    db.mapDao().insertSongAlbums(listOf(SongAlbumMap(row.id, newAlbumKey, f.trackNumber.takeIf { it > 0 })))
                }
                val updated = row.copy(
                    title = f.title.ifBlank { row.title },
                    duration = if (f.duration > 0) f.duration else row.duration,
                    thumbnailUrl = f.thumbnailUrl ?: row.thumbnailUrl,
                    albumId = newAlbumKey ?: row.albumId,
                    albumName = newAlbumTitle ?: row.albumName,
                    trackNumber = if (f.trackNumber > 0) f.trackNumber else row.trackNumber,
                    albumArtist = albumArtist ?: row.albumArtist,
                    releaseYear = if (f.releaseYear > 0) f.releaseYear else row.releaseYear,
                    modifyDate = System.currentTimeMillis()
                )
                dao.insert(updated)
                f.withNormalizedArtists().artists.filter { it.name.isNotBlank() }.forEachIndexed { idx, a ->
                    val aid = artistKey(a.name)
                    if (db.artistDao().getById(aid) == null) {
                        db.artistDao().insert(
                            Artist(
                                id = aid, name = a.name.trim(),
                                sourceIds = mergeSourceIds(null, f.source.name, a.id)
                            )
                        )
                    }
                    db.mapDao().insertSongArtists(listOf(SongArtistMap(row.id, aid, idx)))
                }
            }
            anyStored || f != null
        } catch (e: Exception) {
            false
        }
    }

    /** Fetches this song's metadata as seen by one source (for the per-source tabs in song details). */
    suspend fun fetchSourceSongInfo(item: SongItem, source: Source, rawId: String): SongItem? = withContext(Dispatchers.IO) {
        if (source == Source.LOCAL || rawId.isBlank()) return@withContext null
        try {
            val row = library.resolveLibraryRow(item)
            val baseTitle = row?.title?.takeIf { it.isNotBlank() } ?: item.title
            val baseArtist = (row?.let { r ->
                try { db.mapDao().artistsOfSong(r.id).joinToString(", ") { it.name } } catch (e: Exception) { "" }
            }.orEmpty()).ifBlank {
                item.artists.joinToString(", ") { it.name }.ifBlank { item.artistText ?: "" }
            }
            val baseAlbum = row?.albumName ?: item.album?.title ?: ""
            val query = listOfNotNull(baseArtist.takeIf { it.isNotBlank() }, baseTitle).joinToString(" ").trim()
            if (query.isBlank()) return@withContext null
            val results = sources.songSourceOrNull(source)?.searchSongs(query, 0)?.first
                ?: return@withContext null
            results.firstOrNull { it.id == rawId }
                ?: results.firstOrNull { r ->
                    normalizeKeyPart(r.title) == normalizeKeyPart(baseTitle) &&
                        (
                            r.artists.any { a ->
                                baseArtist.split(",").any { bn ->
                                    normalizeKeyPart(a.name) == normalizeKeyPart(bn.trim())
                                }
                            } ||
                                normalizeKeyPart(r.album?.title.orEmpty()) == normalizeKeyPart(baseAlbum)
                            )
                }
        } catch (e: Exception) {
            null
        }
    }
}
