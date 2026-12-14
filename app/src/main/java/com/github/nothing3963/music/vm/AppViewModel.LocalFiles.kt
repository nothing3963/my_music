package com.github.nothing3963.music.vm

import com.github.nothing3963.music.models.SongItem
import com.github.nothing3963.music.service.LocalTagInfo
import com.github.nothing3963.music.service.normalizeTrack
import com.github.nothing3963.music.service.passesLocalMinDuration
import com.github.nothing3963.music.service.passesLocalMinSize

// Thin forwards to LocalFilesService / DownloadService / HistoryService
// (service/); signatures unchanged for the UI. LocalTagInfo and the pure
// helpers now live in service/ (LocalTagReader.kt / PureUtils.kt).

/** Local audio files from MediaStore (requires audio permission), filtered by minimum file size. */
suspend fun AppViewModel.localSongs(): List<SongItem> = localFiles.localSongs()

/** File path + size of a local MediaStore song, for the info dialog. */
suspend fun AppViewModel.localFileMeta(item: SongItem): Pair<String, Long>? = localFiles.localFileMeta(item)

internal fun AppViewModel.normalizeTrack(track: Int): Int = com.github.nothing3963.music.service.normalizeTrack(track)

suspend fun AppViewModel.localTagInfo(mediaStoreId: String): LocalTagInfo? = tagReader.read(mediaStoreId)

/** Re-reads the local file's MP3TAG/MediaStore metadata and updates the library row. */
suspend fun AppViewModel.refreshLocalSong(item: SongItem): Boolean = localFiles.refreshLocalSong(item)

/** Finds an unmerged local MediaStore file matching title (+artist/album), preferring an album match. */
suspend fun AppViewModel.findLocalMediaId(title: String, artist: String?, album: String?): String? =
    localFiles.findLocalMediaId(title, artist, album)

/** Deletes the local file backing [item] (system consent flow on scoped storage). */
suspend fun AppViewModel.deleteLocalFile(item: SongItem): AppViewModel.LocalDeleteResult = localFiles.deleteLocalFile(item)

suspend fun AppViewModel.downloadedSizeBytes(): Long = downloads.downloadedSizeBytes()

suspend fun AppViewModel.cacheSizeBytes(): Long = downloads.cacheSizeBytes()

suspend fun AppViewModel.clearDownloads() = downloads.clearDownloads()

suspend fun AppViewModel.clearListenHistory() = history.clearListenHistory()

/** Record a search query without duplicates: existing rows for the query are
 *  removed first (so it moves to the front), and any legacy duplicate rows
 *  left by older versions are cleaned up. */
suspend fun AppViewModel.recordSearchHistory(q: String) = localFiles.recordSearchHistory(q)

suspend fun AppViewModel.clearSearchHistory() = localFiles.clearSearchHistory()

/** Whether a local file passes the minimum-size filter (unknown size 0 is kept). */
internal fun passesLocalMinSize(sizeBytes: Long, minMb: Int): Boolean =
    com.github.nothing3963.music.service.passesLocalMinSize(sizeBytes, minMb)

/** Whether a local file passes the minimum-duration filter (unknown duration 0 is kept). */
internal fun passesLocalMinDuration(durationMs: Long, minSec: Int): Boolean =
    com.github.nothing3963.music.service.passesLocalMinDuration(durationMs, minSec)

/** Extracts a NetEase playlist id from a share URL (music.163.com / 163cn.tv short link target). */
internal fun extractNetEasePlaylistId(url: String): String? =
    com.github.nothing3963.music.service.extractNetEasePlaylistId(url)

/** Extracts a QQ Music playlist (diss) id from a share URL. */
internal fun extractQqPlaylistId(url: String): String? =
    com.github.nothing3963.music.service.extractQqPlaylistId(url)

/** Extracts a YouTube playlist id (list= parameter) from a share URL. */
internal fun extractYtPlaylistId(url: String): String? =
    com.github.nothing3963.music.service.extractYtPlaylistId(url)

/** Extracts a Kuwo playlist id from a Kuwo share URL/text, or a bare numeric id. */
internal fun extractKuwoPlaylistId(url: String): String? =
    com.github.nothing3963.music.service.extractKuwoPlaylistId(url)

/** Extracts a Kugou songlist gcid from a share URL (`m.kugou.com/songlist/gcid_...`). */
internal fun extractKugouPlaylistId(url: String): String? =
    com.github.nothing3963.music.service.extractKugouPlaylistId(url)
