package com.github.nothing3963.music.service

import com.github.nothing3963.music.db.MusicDatabase
import com.github.nothing3963.music.db.entities.Artist
import com.github.nothing3963.music.models.SongItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first

/**
 * Play history and listening statistics. Reads through [LibraryCore] for
 * artist-name enrichment; touches no view and no playback.
 */
class HistoryService(
    private val db: MusicDatabase,
    private val library: LibraryCore
) {

    /** Distinct songs by latest play (timestamp), with the total play count per song. */
    suspend fun historyWithTime(limit: Int = 200): List<Triple<SongItem, Long, Int>> = withContext(Dispatchers.IO) {
        val events = try { db.eventDao().recent(limit) } catch (e: Exception) { emptyList() }
        val counts = try { db.eventDao().statsSince(0L, 100000).associate { it.songId to it.playCount } } catch (e: Exception) { emptyMap() }
        val seen = mutableSetOf<String>()
        val out = mutableListOf<Triple<SongItem, Long, Int>>()
        for (ev in events) {
            if (!seen.add(ev.songId)) continue
            val s = db.songDao().getById(ev.songId) ?: continue
            out.add(Triple(s.toItemLocal(), ev.timestamp, counts[ev.songId] ?: 1))
        }
        val enriched = library.withArtistNames(out.map { it.first })
        out.mapIndexed { idx, t -> Triple(enriched[idx], t.second, t.third) }
    }

    suspend fun statsSongs(days: Int): List<SongItem> = withContext(Dispatchers.IO) {
        val since = System.currentTimeMillis() - days * 24L * 3600L * 1000L
        val stats = try { db.eventDao().statsSince(since, 50) } catch (e: Exception) { emptyList() }
        if (stats.isNotEmpty()) {
            return@withContext library.withArtistNames(
                stats.mapNotNull { st ->
                    try { db.songDao().getById(st.songId)?.toItemLocal() } catch (e: Exception) { null }
                }
            )
        }
        val fallback = try {
            db.songDao().observeAll().first()
                .filter { it.totalPlayTime > 0 }
                .sortedByDescending { it.totalPlayTime }
                .take(50).map { it.toItemLocal() }
        } catch (e: Exception) { emptyList() }
        library.withArtistNames(fallback)
    }

    suspend fun statsArtists(days: Int): List<Pair<Artist, Long>> =
        withContext(Dispatchers.IO) {
            val since = System.currentTimeMillis() - days * 24L * 3600L * 1000L
            val events = try { db.eventDao().recent(1000).filter { it.timestamp >= since } } catch (e: Exception) { emptyList() }
            val totals = mutableMapOf<String, Pair<Artist, Long>>()
            for (ev in events) {
                val arts = try { db.mapDao().artistsOfSong(ev.songId) } catch (e: Exception) { emptyList() }
                for (a in arts) {
                    val cur = totals[a.id]
                    totals[a.id] = a to ((cur?.second ?: 0L) + ev.playTime)
                }
            }
            if (totals.isEmpty()) {
                val songs = try {
                    db.songDao().observeAll().first().sortedByDescending { it.totalPlayTime }.take(20)
                } catch (e: Exception) { emptyList() }
                for (s in songs) {
                    val arts = try { db.mapDao().artistsOfSong(s.id) } catch (e: Exception) { emptyList() }
                    for (a in arts) {
                        val cur = totals[a.id]
                        totals[a.id] = a to ((cur?.second ?: 0L) + 1L)
                    }
                }
            }
            totals.values.sortedByDescending { it.second }
        }

    /** Clears all listening history events. */
    suspend fun clearListenHistory() = withContext(Dispatchers.IO) {
        try { db.eventDao().deleteAll() } catch (e: Exception) { }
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
}
