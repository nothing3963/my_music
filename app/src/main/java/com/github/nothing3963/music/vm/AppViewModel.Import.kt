package com.github.nothing3963.music.vm

import com.github.nothing3963.music.db.entities.Song
import com.github.nothing3963.music.models.SongItem
import com.github.nothing3963.music.models.Source
import com.github.nothing3963.music.service.toItemLocal

// Thin forwards to ImportService / LibraryCore / SongInfoRefresher (service/);
// signatures unchanged for the UI.

/** Import a Kuwo playlist by share URL/id into a local DB playlist. Returns new playlist id. */
suspend fun AppViewModel.importKuwoPlaylist(url: String): String? = imports.importKuwoPlaylist(url)

/** Imports a playlist from a share link of any supported source (Kuwo/NetEase/QQ/YouTube). Returns new playlist id. */
suspend fun AppViewModel.importPlaylistByUrl(url: String): String? = imports.importPlaylistByUrl(url)

internal fun AppViewModel.resolveRedirectedUrl(url: String): String = imports.resolveRedirectedUrl(url)

internal fun Song.toItemLocal(): SongItem = toItemLocal()

/** Fills artist names from song_artist_map for DB-derived items that lost them in toItem conversion. */
suspend fun AppViewModel.withArtistNames(items: List<SongItem>): List<SongItem> = library.withArtistNames(items)

/** Re-fetches this song's metadata from its merged sources (candidate order) and updates the library row. */
suspend fun AppViewModel.refreshSongInfo(item: SongItem): Boolean = refresher.refreshSongInfo(item)

/** Fetches this song's metadata as seen by one source (for the per-source tabs in song details). */
suspend fun AppViewModel.fetchSourceSongInfo(item: SongItem, source: Source, rawId: String): SongItem? =
    refresher.fetchSourceSongInfo(item, source, rawId)
