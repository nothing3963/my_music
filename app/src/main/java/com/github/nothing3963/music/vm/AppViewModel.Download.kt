package com.github.nothing3963.music.vm

import androidx.datastore.preferences.core.Preferences
import androidx.lifecycle.viewModelScope
import com.github.nothing3963.music.db.entities.Playlist
import com.github.nothing3963.music.models.SongItem
import com.github.nothing3963.music.models.Source
import com.github.nothing3963.music.network.ParsedLyrics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

// Thin forwards to PlaylistService / DownloadService / LyricsService (service/);
// signatures unchanged for the UI. download/downloadAll stay here as the
// scope-owning wrappers (they need viewModelScope + Main dispatch).

/**
 * Saves [items] as a local playlist. When [origin] is given and a playlist from that
 * source/id already exists, it is synced (songs only added) instead of duplicated.
 * [coverUrl] is the network playlist's cover; when null the first song's
 * thumbnail is used for a fresh save.
 */
suspend fun AppViewModel.saveAsPlaylist(
    title: String,
    items: List<SongItem>,
    origin: Pair<Source, String>? = null,
    coverUrl: String? = null
): Playlist = playlists.saveAsPlaylist(title, items, origin, coverUrl)

/**
 * Adds songs that newly appeared on the network playlist this local one came from.
 * Never removes local entries. Returns the number of added songs, or -1 when the
 * playlist has no syncable origin.
 */
suspend fun AppViewModel.syncPlaylist(playlistId: String): Int = playlists.syncPlaylist(playlistId)

suspend fun AppViewModel.fetchLyrics(item: SongItem, sourceOverride: String? = null): ParsedLyrics? = lyricsSvc.fetchLyrics(item, sourceOverride)

/** Shared/deduped lyrics load for the full player + mini bar (see [LyricsService.loadLyrics]). */
suspend fun AppViewModel.loadLyrics(item: SongItem, sourceOverride: String? = null): ParsedLyrics? = lyricsSvc.loadLyrics(item, sourceOverride)

/** Drops cached lyric timelines for [mediaId] (explicit AUTO re-pick re-resolves from scratch). */
fun AppViewModel.invalidateLyrics(mediaId: String) = lyricsSvc.invalidateLyrics(mediaId)

fun AppViewModel.download(
    item: SongItem,
    confirmConflict: suspend (String) -> AppViewModel.DownloadConflictAction = { AppViewModel.DownloadConflictAction.Rename() },
    onDone: (Boolean?) -> Unit
) {
    viewModelScope.launch(Dispatchers.IO) {
        val outcome = downloads.downloadOne(item, confirmConflict)
        withContext(Dispatchers.Main) {
            onDone(
                when (outcome) {
                    AppViewModel.DownloadOutcome.DONE -> true
                    AppViewModel.DownloadOutcome.CANCELLED -> null
                    AppViewModel.DownloadOutcome.FAILED -> false
                }
            )
        }
    }
}

/** Download every song in [items] sequentially; [onDone] receives (succeeded, total) on Main. */
fun AppViewModel.downloadAll(items: List<SongItem>, onDone: (Int, Int) -> Unit) {
    viewModelScope.launch(Dispatchers.IO) {
        var okCount = 0
        for (it in items) {
            val outcome = downloads.downloadOne(it) { AppViewModel.DownloadConflictAction.Rename() }
            if (outcome == AppViewModel.DownloadOutcome.DONE) okCount++
        }
        withContext(Dispatchers.Main) { onDone(okCount, items.size) }
    }
}

internal suspend fun AppViewModel.downloadOne(
    item: SongItem,
    confirmConflict: suspend (String) -> AppViewModel.DownloadConflictAction
): AppViewModel.DownloadOutcome = downloads.downloadOne(item, confirmConflict)

internal fun AppViewModel.sanitizeDownloadName(raw: String, ext: String): String =
    com.github.nothing3963.music.service.sanitizeDownloadName(raw, ext)

internal fun AppViewModel.uniqueDownloadFile(dir: File, desiredName: String): File =
    com.github.nothing3963.music.service.uniqueDownloadFile(dir, desiredName)

internal fun AppViewModel.fetchCoverBytes(url: String?): ByteArray? = downloads.fetchCoverBytes(url)

internal fun AppViewModel.downloadDir(): File = paths.downloadDir()

internal fun <T> AppViewModel.runBlockingPref(key: Preferences.Key<T>, default: T): T =
    paths.runBlockingPref(key, default)

suspend fun AppViewModel.renamePlaylist(playlistId: String, newName: String) = playlists.renamePlaylist(playlistId, newName)

/** Detaches a saved online playlist from its remote origin, making it fully local. */
suspend fun AppViewModel.detachPlaylistOrigin(playlistId: String) = playlists.detachPlaylistOrigin(playlistId)

suspend fun AppViewModel.removeSongFromPlaylist(playlistId: String, item: SongItem) = playlists.removeSongFromPlaylist(playlistId, item)

suspend fun AppViewModel.reorderPlaylist(playlistId: String, orderedSongIds: List<String>) = playlists.reorderPlaylist(playlistId, orderedSongIds)

suspend fun AppViewModel.createPlaylist(
    name: String,
    originSource: String? = null,
    originId: String? = null
): Playlist = playlists.createPlaylist(name, originSource, originId)

suspend fun AppViewModel.addToPlaylist(playlistId: String, items: List<SongItem>) = playlists.addToPlaylist(playlistId, items)
