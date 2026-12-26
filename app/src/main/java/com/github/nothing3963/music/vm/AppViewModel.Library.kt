package com.github.nothing3963.music.vm

import com.github.nothing3963.music.db.entities.Song
import com.github.nothing3963.music.models.SongItem
import com.github.nothing3963.music.models.Source
import com.github.nothing3963.music.service.LibraryRepairSummary
import com.github.nothing3963.music.service.LocalTagInfo

// Thin forwards to LibraryCore / SongInfoRefresher / HistoryService (service/);
// signatures unchanged for the UI.

/** Saves/merges [item] into the library; returns the resolved library key, or null when skipped (blacklisted). */
suspend fun AppViewModel.saveSong(item: SongItem): String? = library.saveSong(item)

/** Persists one source's view of a song into source_song (used by song-details source tabs). */
internal suspend fun AppViewModel.storeSourceInfo(
    songId: String,
    item: SongItem,
    filePath: String? = null,
    fileSize: Long = 0L
) = library.storeSourceInfo(songId, item, filePath, fileSize)

internal suspend fun AppViewModel.syncLocalTagsToLibrary(songId: String, tag: LocalTagInfo) =
    library.syncLocalTagsToLibrary(songId, tag)

/** Stored per-source metadata for a library song (for the song-details tabs). */
suspend fun AppViewModel.sourceInfoFor(songId: String, source: Source) = library.sourceInfoFor(songId, source)

suspend fun AppViewModel.allSourceInfo(songId: String) = library.allSourceInfo(songId)

/**
 * Ensures each merged source has a stored row, fetching missing ones from their own source/file.
 * Local rows are re-read on every call; [localMediaId] covers detected-but-unmerged local files.
 */
suspend fun AppViewModel.ensureSourceInfo(item: SongItem, localMediaId: String? = null): Int =
    refresher.ensureSourceInfo(item, localMediaId)

suspend fun AppViewModel.saveSongs(items: List<SongItem>): List<String> = library.saveSongs(items)

suspend fun AppViewModel.toggleLike(item: SongItem): Boolean = library.toggleLike(item)

/** Library row for [item] with merged-row resolution (for detail dialogs). */
suspend fun AppViewModel.libraryRowFor(item: SongItem) = library.resolveLibraryRow(item)

/** Existing library row for [item] (merged-row aware), or null when not in the library. */
internal suspend fun AppViewModel.resolveLibraryRow(item: SongItem): Song? =
    library.resolveLibraryRow(item)

/** Whether this song already has a local file (merged LOCAL source) that still exists. */
suspend fun AppViewModel.hasValidLocalFile(item: SongItem): Boolean = library.hasValidLocalFile(item)

/** Whether this song was already downloaded through the app (merged row aware). */
suspend fun AppViewModel.isDownloaded(item: SongItem): Boolean = library.isDownloaded(item)

suspend fun AppViewModel.isLiked(id: String): Boolean = library.isLiked(id)

/** Sets the default playback source for a library song (null = automatic order). */
suspend fun AppViewModel.setSongDefaultSource(songId: String, source: Source?): Int =
    library.setDefaultSource(songId, source)

/** Sets the default playback source for every song in a playlist that has that source. */
suspend fun AppViewModel.setPlaylistDefaultSource(playlistId: String, source: Source): Int =
    library.setPlaylistDefaultSource(playlistId, source)

/** Saves the per-song lyrics provider onto the library row (null/AUTO = automatic chain). */
suspend fun AppViewModel.setLyricsSource(songId: String, provider: String?): Int =
    library.setLyricsSource(songId, provider)

/** Saves this song's lyrics-vs-audio offset (ms) onto its library row. */
suspend fun AppViewModel.setLyricsOffset(songId: String, offsetMs: Int): Int =
    library.setLyricsOffset(songId, offsetMs)

/** Deletes all play-history events for a song (the song stays in the library). */
suspend fun AppViewModel.removeHistory(songKey: String) = history.removeHistory(songKey)

/** Deletes play-history events for every song by the named artist. */
suspend fun AppViewModel.removeArtistHistory(artistName: String) = history.removeArtistHistory(artistName)

/**
 * Removes a song from the library DB (cascades to playlist/history/
 * artist maps); its download record is deleted explicitly.
 */
suspend fun AppViewModel.removeFromLibrary(item: SongItem) = library.removeFromLibrary(item)

internal suspend fun AppViewModel.refreshBlacklistCache() = library.refreshBlacklistCache()

/**
 * Blacklists an artist (an attribute of their library row, created
 * if absent): their songs stay in the DB but are filtered out of
 * library lists, and future saves/plays are kept out by the
 * entry-point checks.
 */
suspend fun AppViewModel.addArtistToBlacklist(artistName: String) = library.addArtistToBlacklist(artistName)

/** Clears an artist's blacklist flag. Does not affect the play queue or saved local playlists. */
suspend fun AppViewModel.removeArtistFromBlacklist(artistName: String) = library.removeArtistFromBlacklist(artistName)

/**
 * 刷新重建曲库：修正歌曲/歌手/专辑信息，重建歌手与专辑的关联，并重新统计专辑歌曲数与时长。
 * 歌单、收藏、播放记录与下载记录不受影响。
 */
suspend fun AppViewModel.rebuildLibraryDatabase(): LibraryRepairSummary = libraryRepair.rebuild()
