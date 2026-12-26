package com.github.nothing3963.music.service

import com.github.nothing3963.music.db.albumKey
import com.github.nothing3963.music.db.artistKey
import com.github.nothing3963.music.db.entities.Album
import com.github.nothing3963.music.db.entities.AlbumArtistMap
import com.github.nothing3963.music.db.entities.Artist
import com.github.nothing3963.music.db.entities.Song
import com.github.nothing3963.music.db.entities.SongAlbumMap
import com.github.nothing3963.music.db.entities.SongArtistMap
import com.github.nothing3963.music.db.entities.SourceSong
import com.github.nothing3963.music.db.firstAlbumArtist
import com.github.nothing3963.music.db.isMissingAlbum
import com.github.nothing3963.music.db.mergeSourceIds
import com.github.nothing3963.music.db.parseSourceIds
import com.github.nothing3963.music.models.Source
import com.github.nothing3963.music.network.DEFAULT_CANDIDATE_ORDER
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Result shown after a library repair: final row counts plus what had to be fixed. */
data class LibraryRepairSummary(
    val songs: Int = 0,
    val artists: Int = 0,
    val albums: Int = 0,
    val songArtistLinks: Int = 0,
    val songAlbumLinks: Int = 0,
    val albumArtistLinks: Int = 0,
    val artistsAdded: Int = 0,
    val artistsRemoved: Int = 0,
    val albumsAdded: Int = 0,
    val albumsRemoved: Int = 0,
    val songsUpdated: Int = 0,
    val albumsUpdated: Int = 0,
    val orphanSourceSongs: Int = 0,
)

/**
 * The complete new content of the library identity tables. Songs keep their
 * ids; only fields derived from the artist/album relations are filled in or
 * normalised. Playlists, favourites, history, downloads and the audio files
 * are untouched.
 */
data class LibraryRepairPlan(
    val artists: List<Artist>,
    val albums: List<Album>,
    val songs: List<Song>,
    val songArtistMaps: List<SongArtistMap>,
    val songAlbumMaps: List<SongAlbumMap>,
    val albumArtistMaps: List<AlbumArtistMap>,
    val updatedSourceSongs: List<SourceSong>,
    val removedArtistIds: List<String>,
    val removedAlbumIds: List<String>,
    val summary: LibraryRepairSummary,
)

private fun isMissingText(value: String?): Boolean =
    value.isNullOrBlank() || value.trim().equals("<unknown>", ignoreCase = true)

/** Stored artist names are flattened with `，`; split with the shared multi-artist rule. */
internal fun splitStoredArtistNames(raw: String?): List<String> =
    com.github.nothing3963.music.db.splitArtistNames(raw)

private fun mergeArtistSourceIds(primary: String?, other: String?): String {
    val merged = parseSourceIds(primary).toMutableMap()
    parseSourceIds(other).forEach { (source, id) -> if (merged[source].isNullOrBlank()) merged[source] = id }
    return buildJsonObject { merged.toSortedMap().forEach { (source, id) -> put(source, id) } }.toString()
}

private fun mergeArtists(primary: Artist, other: Artist): Artist = primary.copy(
    sourceIds = mergeArtistSourceIds(primary.sourceIds, other.sourceIds),
    thumbnailUrl = primary.thumbnailUrl?.takeIf { it.isNotBlank() } ?: other.thumbnailUrl,
    bannerUrl = primary.bannerUrl?.takeIf { it.isNotBlank() } ?: other.bannerUrl,
    description = primary.description?.takeIf { it.isNotBlank() } ?: other.description,
    createDate = minOf(primary.createDate, other.createDate),
    lastUpdateTime = maxOf(primary.lastUpdateTime, other.lastUpdateTime),
    blacklisted = primary.blacklisted || other.blacklisted,
)

/**
 * Pure planner for "刷新重建曲库" (see [LibraryRepairService]). No Android or
 * database access here so the repair rules can be unit-tested directly.
 *
 * Repair rules:
 *  - one artist row per [artistKey]; a legacy row whose name holds several
 *    artists joined by `&`/`,` is split into one canonical row per artist;
 *    existing rows with a legacy non-normalised id are merged into the
 *    canonical key row;
 *  - `song_artist_map` is rebuilt from (in order) a valid existing map, the
 *    per-source [SourceSong.artists] text, the artist segment of the song key,
 *    and finally `song.albumArtist`;
 *  - every song gets at most one album: its `albumId` (creating a missing album
 *    from `albumName`), else its valid mapped album, else a title/artist match
 *    among existing albums, else a deterministic derived album id;
 *  - missing song fields (album name/id, album artist, year, cover, duration,
 *    track number) are filled from the album / source rows;
 *  - per-song lyrics provider picks (song.lyricsSource) are cleared, so every
 *    song falls back to the automatic lyrics chain after a rebuild;
 *  - albums get their title/artist/year/cover filled, and their `songCount`,
 *    `duration`, `lastUpdateTime` recalculated from their linked songs;
 *  - `album_artist_map` is rebuilt (album artist when it resolves to an artist
 *    known from the songs, otherwise all of the album's song artists);
 *  - rows that nothing references any more are removed.
 */
fun planLibraryRepair(
    songs: List<Song>,
    artists: List<Artist>,
    albums: List<Album>,
    sourceSongs: List<SourceSong>,
    songArtistMaps: List<SongArtistMap>,
    songAlbumMaps: List<SongAlbumMap>,
    now: Long = System.currentTimeMillis(),
): LibraryRepairPlan {
    val songIds = songs.mapTo(HashSet()) { it.id }
    val originalArtistIds = artists.mapTo(HashSet()) { it.id }
    val originalAlbumIds = albums.mapTo(HashSet()) { it.id }
    // Map an old artist id to the individual names it stands for. A legacy row
    // named "周杰伦&林俊杰" stands for two artists, so maps pointing at it are
    // expanded rather than kept as a single (non-existent) combined artist.
    val artistNamesById = artists.associate { it.id to splitStoredArtistNames(it.name) }
    val songTitleById = songs.associate { it.id to it.title }

    // ---- artists: collapse to one row per normalised name key ----
    val finalArtists = LinkedHashMap<String, Artist>()
    val sortedArtists = artists.sortedWith(
        compareBy<Artist>({ it.id != artistKey(it.name) }, { it.createDate }, { it.id })
    )
    for (row in sortedArtists) {
        val names = splitStoredArtistNames(row.name)
        if (names.isEmpty()) continue
        for (name in names) {
            val key = artistKey(name)
            if (key.isEmpty()) continue
            // A combined row's per-source id addresses a single (combined)
            // artist page and cannot be assigned to either split artist, so
            // split copies start with no source ids.
            val standalone = row.copy(
                id = key, name = name,
                sourceIds = if (names.size > 1) "{}" else row.sourceIds,
            )
            val previous = finalArtists[key]
            finalArtists[key] = if (previous == null) standalone else mergeArtists(previous, standalone)
        }
    }
    fun ensureArtist(name: String?): String? {
        val trimmed = name?.trim().orEmpty()
        if (isMissingText(trimmed)) return null
        val key = artistKey(trimmed)
        if (key.isEmpty()) return null
        if (finalArtists[key] == null) {
            finalArtists[key] = Artist(
                id = key, name = trimmed, sourceIds = "{}",
                createDate = now, lastUpdateTime = now
            )
        }
        return key
    }

    // ---- per-song lookup tables ----
    val sourceOrder = (DEFAULT_CANDIDATE_ORDER + Source.LOCAL).map { it.name }
    val sourceBySong = sourceSongs.filter { it.songId in songIds }.groupBy { it.songId }
    val artistMapsBySong = songArtistMaps
        .filter { it.songId in songIds && it.artistId in artistNamesById }
        .groupBy { it.songId }
        .mapValues { (_, rows) -> rows.sortedWith(compareBy({ it.position }, { it.artistId })) }
    val albumMapsBySong = songAlbumMaps
        .filter { it.songId in songIds && it.albumId in originalAlbumIds }
        .groupBy { it.songId }

    // ---- album pool: normalize every album to "albumArtist|title" (see AlbumIdentity) ----
    val albumPool = LinkedHashMap<String, Album>()
    val originalAlbumById = albums.associateBy { it.id }

    fun ensureAlbum(title: String, artist: String?): String {
        // The album row stores a single artist, never a combined "&" name.
        val firstArtist = firstAlbumArtist(artist)
        val key = albumKey(firstArtist, title)
        val prev = albumPool[key]
        if (prev == null) {
            albumPool[key] = Album(
                id = key, title = title, artist = firstArtist?.takeIf { it.isNotBlank() },
                createDate = now, lastUpdateTime = now
            )
        } else {
            albumPool[key] = prev.copy(
                title = prev.title.takeIf { !isMissingAlbum(it) } ?: title,
                artist = prev.artist?.takeIf { it.isNotBlank() }
                    ?: firstArtist?.takeIf { it.isNotBlank() },
            )
        }
        return key
    }

    fun addAlbumSourceIds(key: String, source: String, rawId: String?) {
        val cur = albumPool[key] ?: return
        albumPool[key] = cur.copy(sourceIds = mergeSourceIds(cur.sourceIds, source, rawId))
    }

    val keyByOldAlbumId = HashMap<String, String>()
    for (album in albums) {
        val title = album.title.takeIf { !isMissingAlbum(it) }?.trim() ?: continue
        val key = ensureAlbum(title, album.artist)
        keyByOldAlbumId[album.id] = key
        // Keep metadata that the old album row carried (year, cover, creation time);
        // ensureAlbum only knows about the title/artist pair.
        val merged = albumPool[key]!!
        albumPool[key] = merged.copy(
            year = merged.year?.takeIf { it > 0 } ?: album.year?.takeIf { it > 0 },
            thumbnailUrl = merged.thumbnailUrl?.takeIf { it.isNotBlank() }
                ?: album.thumbnailUrl?.takeIf { it.isNotBlank() },
            createDate = minOf(merged.createDate, album.createDate),
        )
        parseSourceIds(album.sourceIds).forEach { (s, id) -> addAlbumSourceIds(key, s, id) }
    }

    // ---- song -> artists ----
    val artistIdsBySong = LinkedHashMap<String, List<String>>()
    val namesBySong = LinkedHashMap<String, List<String>>()
    for (song in songs) {
        val fromMap = artistMapsBySong[song.id].orEmpty()
            .flatMap { artistNamesById[it.artistId].orEmpty() }
            .filter { it.isNotEmpty() }
        var names: List<String> = fromMap
        if (names.isEmpty()) {
            val rows = sourceBySong[song.id].orEmpty().sortedBy { row ->
                sourceOrder.indexOf(row.source).let { if (it < 0) sourceOrder.size else it }
            }
            for (row in rows) {
                val parsed = splitStoredArtistNames(row.artists)
                if (parsed.isNotEmpty()) { names = parsed; break }
            }
        }
        if (names.isEmpty()) {
            val keyArtist = song.id.split('|').getOrNull(1)
            if (!keyArtist.isNullOrBlank() && !isMissingText(keyArtist)) {
                val parsed = splitStoredArtistNames(keyArtist)
                names = if (parsed.isNotEmpty()) parsed else listOf(keyArtist.trim())
            }
        }
        if (names.isEmpty()) names = splitStoredArtistNames(song.albumArtist)
        val keys = names.mapNotNull { ensureArtist(it) }.distinct()
        artistIdsBySong[song.id] = keys
        namesBySong[song.id] = keys.mapNotNull { finalArtists[it]?.name }
    }

    // ---- song -> one album (canonical artist|title key) ----
    val albumIdBySong = HashMap<String, String>()
    for (song in songs) {
        val sources = sourceBySong[song.id].orEmpty().sortedBy { row ->
            sourceOrder.indexOf(row.source).let { if (it < 0) sourceOrder.size else it }
        }
        val albumName = song.albumName?.trim()?.takeIf { !isMissingAlbum(it) }
            ?: sources.firstNotNullOfOrNull { it.albumName?.trim()?.takeIf { v -> !isMissingAlbum(v) } }
            ?: albumMapsBySong[song.id].orEmpty().firstNotNullOfOrNull { m ->
                keyByOldAlbumId[m.albumId]?.let { albumPool[it]?.title }
            }
        if (albumName == null) continue
        val albumArtist = firstAlbumArtist(song.albumArtist)
            ?: namesBySong[song.id]?.firstOrNull()
            ?: sources.firstNotNullOfOrNull { row ->
                row.albumId?.let { keyByOldAlbumId[it] }?.let { albumPool[it]?.artist }
                    ?.takeIf { a -> !a.isNullOrBlank() }
            }
        val key = ensureAlbum(albumName, albumArtist)
        // Merge every per-source raw album id that points at this album.
        val linkedOldIds = LinkedHashSet<String>()
        song.albumId?.takeIf { it.isNotBlank() }?.let { linkedOldIds.add(it) }
        albumMapsBySong[song.id].orEmpty().forEach { linkedOldIds.add(it.albumId) }
        sources.forEach { row -> row.albumId?.takeIf { it.isNotBlank() }?.let { linkedOldIds.add(it) } }
        for (oldId in linkedOldIds) {
            originalAlbumById[oldId]?.let { oldAlbum ->
                parseSourceIds(oldAlbum.sourceIds).forEach { (s, id) -> addAlbumSourceIds(key, s, id) }
            }
        }
        sources.forEach { row ->
            row.albumId?.takeIf { it.isNotBlank() }?.let { addAlbumSourceIds(key, row.source, it) }
        }
        val chosen = albumPool[key]!!
        albumPool[key] = chosen.copy(
            year = chosen.year ?: song.releaseYear.takeIf { it > 0 },
            thumbnailUrl = chosen.thumbnailUrl?.takeIf { it.isNotBlank() }
                ?: song.thumbnailUrl?.takeIf { it.isNotBlank() },
            createDate = chosen.createDate.takeIf { it > 0 } ?: song.createDate.takeIf { it > 0 } ?: now,
            lastUpdateTime = now,
        )
        albumIdBySong[song.id] = key
    }

    // ---- fix every song's fields from its album and source rows ----
    val finalSongs = ArrayList<Song>(songs.size)
    var songsUpdated = 0
    for (song in songs) {
        var updated = song
        val albumId = albumIdBySong[song.id]
        val album = albumId?.let { albumPool[it] }
        if (albumId == null) {
            if (!song.albumId.isNullOrBlank()) updated = updated.copy(albumId = null)
        } else if (album != null) {
            if (updated.albumId != albumId) updated = updated.copy(albumId = albumId)
            val title = album.title.trim().takeIf { it.isNotEmpty() }
                ?: song.albumName?.trim()?.takeIf { !isMissingAlbum(it) }
            if (title != null) {
                if (album.title.trim().isEmpty()) albumPool[album.id] = album.copy(title = title)
                if (updated.albumName != title) updated = updated.copy(albumName = title)
            }
            val albumArtist = album.artist?.trim()?.takeIf { !isMissingText(it) }
            // Never leave a combined "&" album artist on the song row either.
            val storedAlbumArtist = firstAlbumArtist(updated.albumArtist)
            if (storedAlbumArtist != null && storedAlbumArtist != updated.albumArtist) {
                updated = updated.copy(albumArtist = storedAlbumArtist)
            } else if (updated.albumArtist.isNullOrBlank() && albumArtist != null) {
                updated = updated.copy(albumArtist = albumArtist)
            }
            val year = album.year
            if (updated.releaseYear <= 0 && year != null && year > 0) updated = updated.copy(releaseYear = year)
            if (updated.thumbnailUrl.isNullOrBlank() && !album.thumbnailUrl.isNullOrBlank()) updated = updated.copy(thumbnailUrl = album.thumbnailUrl)
        }
        val sources = sourceBySong[song.id].orEmpty()
        if (updated.duration <= 0) {
            sources.map { it.duration }.filter { it > 0 }.maxOrNull()?.let { updated = updated.copy(duration = it) }
        }
        if (updated.trackNumber <= 0) {
            sources.map { it.trackNumber }.firstOrNull { it > 0 }?.let { updated = updated.copy(trackNumber = it) }
        }
        if (updated.releaseYear <= 0) {
            sources.map { it.releaseYear }.filter { it > 0 }.maxOrNull()?.let { updated = updated.copy(releaseYear = it) }
        }
        if (updated.thumbnailUrl.isNullOrBlank()) {
            sources.mapNotNull { it.thumbnailUrl }.firstOrNull { it.isNotBlank() }?.let { updated = updated.copy(thumbnailUrl = it) }
        }
        // A rebuild resets every song to the automatic lyrics chain: drop the
        // per-song provider pick recorded on the row.
        updated = updated.copy(lyricsSource = null)
        if (updated != song) songsUpdated++
        finalSongs.add(updated)
    }

    // ---- albums: aggregates + album_artist_map ----
    val songsByAlbum = finalSongs.groupBy { albumIdBySong[it.id] }
    val finalAlbums = ArrayList<Album>()
    for ((id, original) in albumPool) {
        val members = songsByAlbum[id].orEmpty()
        if (members.isEmpty()) continue
        val title = original.title.trim().takeIf { it.isNotEmpty() }
            ?: members.firstNotNullOfOrNull { s -> s.albumName?.trim()?.takeIf { !isMissingAlbum(it) } }
            ?: original.title
        val artist = firstAlbumArtist(original.artist)?.takeIf { !isMissingText(it) }
            ?: members.firstNotNullOfOrNull { firstAlbumArtist(it.albumArtist)?.takeIf { n -> !isMissingText(n) } }
        val year = original.year?.takeIf { it > 0 }
            ?: members.map { it.releaseYear }.filter { it > 0 }.maxOrNull()
        val thumbnail = original.thumbnailUrl?.takeIf { it.isNotBlank() }
            ?: members.firstNotNullOfOrNull { it.thumbnailUrl?.takeIf { u -> u.isNotBlank() } }
        val duration = members.sumOf { it.duration.coerceAtLeast(0L) }
        val count = members.size
        val changed = original.title != title || original.artist != artist || original.year != year ||
            original.thumbnailUrl != thumbnail || original.songCount != count || original.duration != duration
        finalAlbums.add(
            original.copy(
                title = title, artist = artist, year = year, thumbnailUrl = thumbnail,
                songCount = count, duration = duration,
                lastUpdateTime = if (changed) now else original.lastUpdateTime,
            )
        )
    }
    val finalAlbumById = finalAlbums.associateBy { it.id }

    val albumArtistMaps = ArrayList<AlbumArtistMap>()
    for (album in finalAlbums) {
        val fromAlbum = splitStoredArtistNames(album.artist)
            .mapNotNull { finalArtists[artistKey(it)]?.id }
            .distinct()
        val keys = if (fromAlbum.isNotEmpty()) fromAlbum
            else songsByAlbum[album.id].orEmpty().flatMap { artistIdsBySong[it.id].orEmpty() }.distinct()
        keys.forEachIndexed { index, artistId -> albumArtistMaps.add(AlbumArtistMap(album.id, artistId, index)) }
    }

    // ---- relation rows ----
    val songArtistMapsOut = ArrayList<SongArtistMap>(songs.size)
    val referencedArtistIds = HashSet<String>()
    for (song in songs) {
        artistIdsBySong[song.id].orEmpty().forEachIndexed { index, artistId ->
            songArtistMapsOut.add(SongArtistMap(song.id, artistId, index))
            referencedArtistIds.add(artistId)
        }
    }
    albumArtistMaps.forEach { referencedArtistIds.add(it.artistId) }
    val keptArtists = finalArtists.values.filter { it.id in referencedArtistIds || it.blacklisted }
    val keptArtistIds = keptArtists.mapTo(HashSet()) { it.id }

    val songAlbumMapsOut = ArrayList<SongAlbumMap>(songs.size)
    for (song in finalSongs) {
        val albumId = albumIdBySong[song.id] ?: continue
        if (!finalAlbumById.containsKey(albumId)) continue
        songAlbumMapsOut.add(SongAlbumMap(song.id, albumId, song.trackNumber.takeIf { it > 0 }))
    }

    val updatedSourceSongs = ArrayList<SourceSong>()
    for (row in sourceSongs) {
        if (row.songId !in songIds) continue
        var updated = row
        val names = namesBySong[row.songId].orEmpty()
        if (updated.artists.isBlank() && names.isNotEmpty()) updated = updated.copy(artists = names.joinToString(", "))
        if (updated.title.isBlank()) songTitleById[row.songId]?.let { updated = updated.copy(title = it) }
        if (updated != row) updatedSourceSongs.add(updated)
    }

    val removedArtistIds = artists.filter { it.id !in keptArtistIds }.map { it.id }.distinct()
    val removedAlbumIds = albums.filter { it.id !in finalAlbumById }.map { it.id }.distinct()
    val summary = LibraryRepairSummary(
        songs = songs.size,
        artists = keptArtists.size,
        albums = finalAlbums.size,
        songArtistLinks = songArtistMapsOut.size,
        songAlbumLinks = songAlbumMapsOut.size,
        albumArtistLinks = albumArtistMaps.size,
        artistsAdded = keptArtists.count { it.id !in originalArtistIds },
        artistsRemoved = removedArtistIds.size,
        albumsAdded = finalAlbums.count { it.id !in originalAlbumIds },
        albumsRemoved = removedAlbumIds.size,
        songsUpdated = songsUpdated,
        albumsUpdated = albums.count { original -> finalAlbumById[original.id]?.let { it != original } == true },
        orphanSourceSongs = sourceSongs.count { it.songId !in songIds },
    )
    return LibraryRepairPlan(
        artists = keptArtists,
        albums = finalAlbums,
        songs = finalSongs,
        songArtistMaps = songArtistMapsOut,
        songAlbumMaps = songAlbumMapsOut,
        albumArtistMaps = albumArtistMaps,
        updatedSourceSongs = updatedSourceSongs,
        removedArtistIds = removedArtistIds,
        removedAlbumIds = removedAlbumIds,
        summary = summary,
    )
}
