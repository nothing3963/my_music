package com.github.nothing3963.music.service

import com.github.nothing3963.music.R
import com.github.nothing3963.music.db.MusicDatabase
import com.github.nothing3963.music.db.dbKeyOf
import com.github.nothing3963.music.db.entities.Playlist
import com.github.nothing3963.music.db.entities.PlaylistSongMap
import com.github.nothing3963.music.models.SongItem
import com.github.nothing3963.music.models.Source
import com.github.nothing3963.music.network.NetLog
import com.github.nothing3963.music.playback.StreamResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * Local playlist persistence (create/save/sync/membership). Reads network
 * detail through [SourceService]; no view, no playback queue.
 */
class PlaylistService(
    private val db: MusicDatabase,
    private val library: LibraryCore,
    private val sources: SourceService,
    private val localizedString: suspend (Int, Array<out Any>) -> String
) {

    /**
     * Saves [items] as a local playlist. When [origin] is given and a playlist from that
     * source/id already exists, it is synced (songs only added) instead of duplicated.
     * [coverUrl] is the network playlist's cover; when null the first song's
     * thumbnail is used for a fresh save.
     */
    suspend fun saveAsPlaylist(
        title: String,
        items: List<SongItem>,
        origin: Pair<Source, String>? = null,
        coverUrl: String? = null
    ): Playlist {
        if (origin != null) {
            db.playlistDao().getByOrigin(origin.first.name, origin.second)?.let { existing ->
                val cover = coverUrl?.takeIf { it.isNotBlank() }
                if (cover != null && cover != existing.thumbnailUrl) {
                    try { db.playlistDao().setThumbnail(existing.id, cover) } catch (e: Exception) { }
                }
                addToPlaylist(existing.id, items)
                return existing
            }
        }
        var pl = createPlaylist(
            title.ifBlank { localizedString(R.string.untitled_playlist, emptyArray()) },
            origin?.first?.name,
            origin?.second
        )
        val thumb = coverUrl?.takeIf { it.isNotBlank() } ?: items.firstOrNull()?.thumbnailUrl
        if (thumb != null) {
            pl = pl.copy(thumbnailUrl = thumb)
            try { db.playlistDao().update(pl) } catch (e: Exception) { }
        }
        if (items.isNotEmpty()) addToPlaylist(pl.id, items)
        return pl
    }

    /**
     * Adds songs that newly appeared on the network playlist this local one came from.
     * Never removes local entries. Returns the number of added songs, or -1 when the
     * playlist has no syncable origin.
     */
    suspend fun syncPlaylist(playlistId: String): Int = withContext(Dispatchers.IO) {
        // No network playlist reads when all sources are off.
        if (!sources.sourcesMasterOn()) return@withContext -1
        val pl = db.playlistDao().getById(playlistId) ?: return@withContext -1
        val src = pl.originSource?.let { runCatching { Source.valueOf(it) }.getOrNull() }
            ?: return@withContext -1
        val originId = pl.originId?.takeIf { it.isNotBlank() } ?: return@withContext -1
        // A disabled (unloaded) origin source blocks syncing entirely: its
        // plugin is gone, so the playlist can no longer be refreshed from
        // the network. The local songs stay; playback of a disabled-source
        // song falls back to enabled candidates via StreamResolver.
        if (!sources.isSourceLoaded(src)) return@withContext -1
        val before = try { db.playlistDao().observeSongs(playlistId).first().size } catch (e: Exception) { 0 }
        val detail = try { sources.playlistDetail(src, originId, pl.name) } catch (e: Exception) {
            NetLog.log("sync playlist EXC ${e.javaClass.simpleName}: ${e.message}")
            return@withContext -1
        }
        val cover = detail.first?.thumbnailUrl?.takeIf { it.isNotBlank() }
        if (cover != null && cover != pl.thumbnailUrl) {
            try { db.playlistDao().setThumbnail(playlistId, cover) } catch (e: Exception) { }
        }
        val songs = detail.second
        if (songs.isEmpty()) return@withContext 0
        addToPlaylist(playlistId, songs)
        val after = try { db.playlistDao().observeSongs(playlistId).first().size } catch (e: Exception) { before }
        (after - before).coerceAtLeast(0)
    }

    suspend fun renamePlaylist(playlistId: String, newName: String) = withContext(Dispatchers.IO) {
        if (newName.isNotBlank()) db.playlistDao().rename(playlistId, newName.trim())
    }

    /**
     * Converts a saved online playlist into a fully local one by clearing
     * its remote origin. The songs and membership stay untouched; syncing
     * afterwards is impossible because [syncPlaylist] requires an origin.
     * Already-local playlists are left alone.
     */
    suspend fun detachPlaylistOrigin(playlistId: String) = withContext(Dispatchers.IO) {
        val pl = db.playlistDao().getById(playlistId) ?: return@withContext
        if (pl.originSource == null && pl.originId == null) return@withContext
        db.playlistDao().detachOrigin(playlistId)
    }

    suspend fun removeSongFromPlaylist(playlistId: String, item: SongItem) = withContext(Dispatchers.IO) {
        db.playlistDao().removeSong(playlistId, dbKeyOf(item))
    }

    /**
     * Rewrites membership positions from the full ordered song-key list
     * (0..n-1). One entry per unified song, so keys are unique here.
     */
    suspend fun reorderPlaylist(playlistId: String, orderedSongIds: List<String>) = withContext(Dispatchers.IO) {
        orderedSongIds.forEachIndexed { index, songId ->
            db.playlistDao().updatePosition(playlistId, songId, index)
        }
    }

    suspend fun createPlaylist(
        name: String,
        originSource: String? = null,
        originId: String? = null
    ): Playlist {
        val p = Playlist(
            id = UUID.randomUUID().toString(),
            name = name,
            originSource = originSource,
            originId = originId
        )
        db.playlistDao().insert(p)
        return p
    }

    suspend fun addToPlaylist(playlistId: String, items: List<SongItem>) {
        val kept = items.filterNot { StreamResolver.isBlacklisted(it) }
        val savedKeys = library.saveSongs(kept)
        val songs = try { db.playlistDao().observeSongs(playlistId).first() } catch (_: Exception) { emptyList() }
        // One entry per unified song in a local playlist: the same song added
        // from another source (same songKey) is skipped, keeping the first
        // entry's position and the merged row's cover.
        val seen = songs.map { it.id }.toMutableSet()
        var position = (try { db.playlistDao().maxPosition(playlistId) } catch (_: Exception) { null } ?: -1) + 1
        val newMaps = mutableListOf<PlaylistSongMap>()
        for (key in savedKeys) {
            if (!seen.add(key)) continue
            newMaps += PlaylistSongMap(playlistId = playlistId, songId = key, position = position++)
        }
        if (newMaps.isNotEmpty()) db.playlistDao().addSongs(newMaps)
    }
}
