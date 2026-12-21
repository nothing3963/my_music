package com.github.nothing3963.music.vm

import com.github.nothing3963.music.models.AlbumInfo
import com.github.nothing3963.music.models.ArtistInfo
import com.github.nothing3963.music.models.ArtistSongsPage
import com.github.nothing3963.music.models.PlaylistInfo
import com.github.nothing3963.music.models.SongItem
import com.github.nothing3963.music.models.Source
import com.github.nothing3963.music.network.SongSource
import com.github.nothing3963.music.network.SourceConfig

// Thin forwards to SourceService (service/); signatures unchanged for the UI.

suspend fun AppViewModel.homeSongs(): List<SongItem> = sources.homeSongs()

internal suspend fun AppViewModel.homeFillFor(source: Source): List<SongItem> = sources.homeFillFor(source)

internal suspend fun AppViewModel.youtubeHomeFill(): List<SongItem> = sources.youtubeHomeFill()

internal suspend fun AppViewModel.genericHomeFill(source: Source): List<SongItem> = sources.genericHomeFill(source)

internal suspend fun AppViewModel.kuwoHomeFill(): List<SongItem> = sources.kuwoHomeFill()

fun AppViewModel.songSource(source: Source): SongSource = sources.songSource(source)

/** Loaded client or null when the source is unloaded (disabled). */
fun AppViewModel.songSourceOrNull(source: Source): SongSource? = sources.songSourceOrNull(source)

fun AppViewModel.isSourceLoaded(source: Source): Boolean = sources.isSourceLoaded(source)

fun AppViewModel.sourceCapabilities(source: Source) = sources.sourceCapabilities(source)

/** Current user source configuration (search/rankings/candidates + candidate order). */
suspend fun AppViewModel.sourceConfig(): SourceConfig = sources.sourceConfig()

/** Push the persisted candidate configuration into the playback resolver. */
suspend fun AppViewModel.refreshSourceConfig(): SourceConfig = sources.refreshSourceConfig()

/** Sources that support playlist import: declaring the PLAYLISTS capability (regardless of enable toggles). */
suspend fun AppViewModel.importableSources(): List<Source> = sources.importableSources()

/** Hides explicit-flagged songs for sources with that per-source switch on (only YouTube flags them). */
internal suspend fun AppViewModel.filterExplicit(items: List<SongItem>): List<SongItem> = sources.filterExplicit(items)

suspend fun AppViewModel.searchSongs(source: Source, query: String, page: Int = 0, continuation: String? = null): Pair<List<SongItem>, String?> =
    sources.searchSongs(source, query, page, continuation)

suspend fun AppViewModel.searchArtists(source: Source, query: String, page: Int = 0): List<ArtistInfo> =
    sources.searchArtists(source, query, page)

suspend fun AppViewModel.searchPlaylists(source: Source, query: String, page: Int = 0): List<PlaylistInfo> =
    sources.searchPlaylists(source, query, page)

suspend fun AppViewModel.searchAlbums(source: Source, query: String, page: Int = 0): List<AlbumInfo> =
    sources.searchAlbums(source, query, page)

suspend fun AppViewModel.artistSongs(source: Source, id: String?, name: String, page: Int = 0): List<SongItem> =
    sources.artistSongs(source, id, name, page)

suspend fun AppViewModel.artistSongsPage(source: Source, id: String?, name: String, page: Int = 0, continuation: String? = null, nameHint: String? = null): ArtistSongsPage =
    sources.artistSongsPage(source, id, name, page, continuation, nameHint)

suspend fun AppViewModel.artistDetail(source: Source, id: String?, name: String): Pair<ArtistInfo?, List<SongItem>> =
    sources.artistDetail(source, id, name)

suspend fun AppViewModel.albumDetail(source: Source, id: String, name: String): Pair<AlbumInfo?, List<SongItem>> =
    sources.albumDetail(source, id, name)

/** Album info for the song-details popup: library row first, then remote detail to fill missing fields. */
suspend fun AppViewModel.albumInfoFor(item: SongItem): AlbumInfo? = sources.albumInfoFor(item)

suspend fun AppViewModel.playlistDetail(source: Source, id: String, name: String): Pair<PlaylistInfo?, List<SongItem>> =
    sources.playlistDetail(source, id, name)

suspend fun AppViewModel.suggestionsFor(source: Source, query: String): List<String> = sources.suggestionsFor(source, query)

suspend fun AppViewModel.hotWords(): List<String> = sources.hotWords()

suspend fun AppViewModel.recommendedPlaylists(source: Source, page: Int = 1, order: String = "new"): List<PlaylistInfo> =
    sources.recommendedPlaylists(source, page, order)

suspend fun AppViewModel.homeRecommendedPlaylists(page: Int = 1, order: String = "new"): List<PlaylistInfo> =
    sources.homeRecommendedPlaylists(page, order)

suspend fun AppViewModel.rankingList(source: Source): List<PlaylistInfo> = sources.rankingList(source)

suspend fun AppViewModel.rankingSongs(source: Source, id: String): List<SongItem> = sources.rankingSongs(source, id)

suspend fun AppViewModel.tagGroups(source: Source) = sources.tagGroups(source)

suspend fun AppViewModel.categoryPlaylists(source: Source, tagId: String, page: Int = 1, size: Int = 30): List<PlaylistInfo> =
    sources.categoryPlaylists(source, tagId, page, size)

// YouTube-specific (no generic equivalent; looked up from the source registry).
suspend fun AppViewModel.nextQueue(videoId: String, playlistId: String? = null): List<SongItem> =
    sources.nextQueue(videoId, playlistId)
