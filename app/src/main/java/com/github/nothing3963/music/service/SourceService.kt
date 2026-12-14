package com.github.nothing3963.music.service

import android.content.Context
import com.github.nothing3963.music.db.MusicDatabase
import com.github.nothing3963.music.db.isMissingAlbum
import com.github.nothing3963.music.db.parseSourceIds
import com.github.nothing3963.music.models.AlbumInfo
import com.github.nothing3963.music.models.ArtistInfo
import com.github.nothing3963.music.models.ArtistRef
import com.github.nothing3963.music.models.PlaylistInfo
import com.github.nothing3963.music.models.SongItem
import com.github.nothing3963.music.models.Source
import com.github.nothing3963.music.network.ALL_SOURCES
import com.github.nothing3963.music.network.Capability
import com.github.nothing3963.music.network.InnertubeClient
import com.github.nothing3963.music.network.NetLog
import com.github.nothing3963.music.network.SongSource
import com.github.nothing3963.music.network.SourceConfig
import com.github.nothing3963.music.network.orderedRecommendationSources
import com.github.nothing3963.music.playback.SourceClients
import com.github.nothing3963.music.playback.StreamResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Unified source layer: semantic dispatch through the [SongSource] registry,
 * source configuration, home fills, and album-detail assembly. Depends on
 * [LibraryCore] for the library row only (no upward calls into orchestration).
 */
class SourceService(
    private val context: Context,
    private val db: MusicDatabase,
    private val library: LibraryCore,
    private val localizedString: suspend (Int, Array<out Any>) -> String
) {

    // Recommendation-enabled sources in candidate order (see SourceConfig);
    // default order keeps Kuwo first, YouTube last.
    suspend fun homeSongs(): List<SongItem> = withContext(Dispatchers.IO) {
        val ordered = orderedRecommendationSources(sourceConfig())
        for (src in ordered) {
            val songs = filterExplicit(homeFillFor(src))
            if (songs.isNotEmpty()) return@withContext songs
        }
        emptyList()
    }

    internal suspend fun homeFillFor(source: Source): List<SongItem> = when (source) {
        Source.KUWO -> kuwoHomeFill()
        Source.YOUTUBE -> youtubeHomeFill()
        else -> genericHomeFill(source)
    }

    internal suspend fun youtubeHomeFill(): List<SongItem> {
        return try {
            StreamResolver.ensureVisitorData()
            val innertube = SourceClients.find<InnertubeClient>(StreamResolver.sources)
            val page = innertube.parseBrowsePage(innertube.browse(browseId = null))
            if (page.songs.isNotEmpty()) {
                page.songs
            } else {
                // Home shelves now carry playlist/album cards instead of songs;
                // open the first card and use its songs as the fallback fill.
                val first = page.playlists.firstOrNull()
                if (first == null) {
                    emptyList()
                } else {
                    val detail = innertube.browse(browseId = first.id)
                    innertube.parseBrowsePage(detail).songs
                        .ifEmpty { innertube.parsePlaylistPage(detail, first.id).songs }
                }
            }
        } catch (e: Exception) {
            NetLog.log("home yt browse EXC ${e.javaClass.simpleName}: ${e.message}")
            emptyList()
        }
    }

    /** Generic home fill for sources without a dedicated one: first ranking, else hot search. */
    internal suspend fun genericHomeFill(source: Source): List<SongItem> {
        try {
            val first = rankingList(source).firstOrNull()
            if (first != null) {
                val songs = rankingSongs(source, first.id)
                if (songs.isNotEmpty()) return songs
            }
        } catch (e: Exception) {
            NetLog.log("home fill ${source.name} ranking EXC ${e.javaClass.simpleName}: ${e.message}")
        }
        return try {
            searchSongs(source, localizedString(com.github.nothing3963.music.R.string.home_hot_search_query, emptyArray()), 0).first
        } catch (e: Exception) {
            NetLog.log("home fill ${source.name} search EXC ${e.javaClass.simpleName}: ${e.message}")
            emptyList()
        }
    }

    /** Kuwo-filled home recommendations: hot ranking via ksong.s (id=16);
     *  falls back to the first Kuwo ranking, then Kuwo search. */
    internal suspend fun kuwoHomeFill(): List<SongItem> {
        try {
            val songs = rankingSongs(Source.KUWO, "16")
            if (songs.isNotEmpty()) {
                NetLog.log("home fill kuwo ksong16 n=${songs.size} first=${songs.firstOrNull()?.title}")
                return songs
            }
        } catch (e: Exception) {
            NetLog.log("home fill ksong EXC ${e.javaClass.simpleName}: ${e.message}")
        }
        try {
            val first = rankingList(Source.KUWO).firstOrNull()
            if (first != null) {
                val songs = rankingSongs(Source.KUWO, first.id)
                if (songs.isNotEmpty()) return songs
            }
        } catch (e: Exception) {
            NetLog.log("home fill ranking EXC ${e.javaClass.simpleName}: ${e.message}")
        }
        return try {
            searchSongs(Source.KUWO, localizedString(com.github.nothing3963.music.R.string.home_hot_search_query, emptyArray()), 0).first
        } catch (e: Exception) {
            NetLog.log("home fill search EXC ${e.javaClass.simpleName}: ${e.message}")
            emptyList()
        }
    }

    fun songSource(source: Source): SongSource = StreamResolver.sourceOf(source)
    fun sourceCapabilities(source: Source) = songSource(source).capabilities

    /** Current user source configuration (search/rankings/candidates + candidate order). */
    suspend fun sourceConfig(): SourceConfig =
        withContext(Dispatchers.IO) { StreamResolver.buildSourceConfig(context) }

    /** Push the persisted candidate configuration into the playback resolver. */
    suspend fun refreshSourceConfig(): SourceConfig {
        val c = sourceConfig()
        StreamResolver.updateSourceConfig(c)
        return c
    }

    /** Sources that support playlist import: declaring the PLAYLISTS capability (regardless of enable toggles). */
    suspend fun importableSources(): List<Source> =
        ALL_SOURCES.filter { Capability.PLAYLISTS in songSource(it).capabilities }

    /** Hides explicit-flagged songs for sources with that per-source switch on (only YouTube flags them). */
    internal suspend fun filterExplicit(items: List<SongItem>): List<SongItem> {
        if (items.isEmpty()) return items
        val hidden = StreamResolver.explicitHiddenSources
        if (hidden.isEmpty()) return items
        return items.filter { !(it.explicit && it.source in hidden) }
    }

    suspend fun searchSongs(source: Source, query: String, page: Int = 0, continuation: String? = null): Pair<List<SongItem>, String?> =
        withContext(Dispatchers.IO) {
            if (source !in sourceConfig().searchEnabled) emptyList<SongItem>() to null
            else {
                val r = songSource(source).searchSongs(query, page, continuation)
                filterExplicit(r.first) to r.second
            }
        }

    suspend fun searchArtists(source: Source, query: String, page: Int = 0): List<ArtistInfo> =
        withContext(Dispatchers.IO) {
            if (source !in sourceConfig().searchEnabled) emptyList()
            else songSource(source).searchArtists(query, page)
        }

    suspend fun searchPlaylists(source: Source, query: String, page: Int = 0): List<PlaylistInfo> =
        withContext(Dispatchers.IO) {
            if (source !in sourceConfig().searchEnabled) emptyList()
            else songSource(source).searchPlaylists(query, page)
        }

    suspend fun searchAlbums(source: Source, query: String, page: Int = 0): List<AlbumInfo> =
        withContext(Dispatchers.IO) {
            if (source !in sourceConfig().searchEnabled) emptyList()
            else songSource(source).searchAlbums(query, page)
        }

    suspend fun artistSongs(source: Source, id: String?, name: String, page: Int = 0): List<SongItem> =
        withContext(Dispatchers.IO) { filterExplicit(songSource(source).artistSongs(id, name, page)) }

    suspend fun artistDetail(source: Source, id: String?, name: String): Pair<ArtistInfo?, List<SongItem>> =
        withContext(Dispatchers.IO) { songSource(source).artistDetail(id, name).let { it.first to filterExplicit(it.second) } }

    suspend fun albumDetail(source: Source, id: String, name: String): Pair<AlbumInfo?, List<SongItem>> =
        withContext(Dispatchers.IO) { songSource(source).albumDetail(id, name).let { it.first to filterExplicit(it.second) } }

    /** Album info for the song-details popup: library row first, then remote detail to fill missing fields. */
    suspend fun albumInfoFor(item: SongItem): AlbumInfo? = withContext(Dispatchers.IO) {
        val row = library.resolveLibraryRow(item)
        val albumId = row?.albumId?.takeIf { it.isNotBlank() } ?: item.album?.id?.takeIf { it.isNotBlank() }
        val title = row?.albumName?.takeIf { !isMissingAlbum(it) }
            ?: item.album?.title?.takeIf { it.isNotBlank() }
        val stored = try { row?.id?.let { db.sourceSongDao().forSong(it) } } catch (e: Exception) { null } ?: emptyList()
        val storedYear = stored.mapNotNull { it.releaseYear.takeIf { y -> y > 0 } }.maxOrNull()
        val cached = albumId?.let { try { db.albumDao().getById(it) } catch (e: Exception) { null } }
        val cachedArtist = cached?.artist?.takeIf { it.isNotBlank() }
        val rowArtist = row?.albumArtist?.takeIf { it.isNotBlank() }
        val needRemote = albumId != null && (
            cached == null || cached.year == null || cachedArtist == null ||
                cached.thumbnailUrl.isNullOrBlank() || cached.songCount <= 0 || cached.duration <= 0L
            )
        var remote: AlbumInfo? = null
        if (needRemote) {
            val ids: Map<String, String> = row?.let { parseSourceIds(it.sourceIds) } ?: emptyMap()
            val srcName = ids.keys.firstOrNull { key -> runCatching { Source.valueOf(key) }.isSuccess && key != "LOCAL" }
                ?: item.source.name
            val src = runCatching { Source.valueOf(srcName) }.getOrDefault(item.source)
            remote = try { songSource(src).albumDetail(albumId.orEmpty(), title.orEmpty()).first } catch (e: Exception) { null }
        }
        val year = row?.releaseYear?.takeIf { it > 0 } ?: cached?.year ?: remote?.year ?: storedYear
        val artists = rowArtist?.let { listOf(ArtistRef(null, it)) }
            ?: cachedArtist?.let { listOf(ArtistRef(null, it)) }
            ?: remote?.artists ?: emptyList()
        if (cached == null && remote == null) {
            return@withContext if (title.isNullOrBlank()) null
            else AlbumInfo(id = albumId.orEmpty(), title = title ?: "", year = year, artists = artists)
        }
        AlbumInfo(
            id = albumId.orEmpty(),
            title = cached?.title?.takeIf { it.isNotBlank() } ?: remote?.title ?: title.orEmpty(),
            artists = artists,
            year = year,
            thumbnailUrl = cached?.thumbnailUrl?.takeIf { it.isNotBlank() } ?: remote?.thumbnailUrl,
            description = remote?.description,
            songCount = cached?.songCount?.takeIf { it > 0 } ?: remote?.songCount ?: 0,
            duration = cached?.duration?.takeIf { it > 0 } ?: remote?.duration ?: 0L
        )
    }

    suspend fun playlistDetail(source: Source, id: String, name: String): Pair<PlaylistInfo?, List<SongItem>> =
        withContext(Dispatchers.IO) { songSource(source).playlistDetail(id, name).let { it.first to filterExplicit(it.second) } }

    suspend fun suggestionsFor(source: Source, query: String): List<String> = try {
        withContext(Dispatchers.IO) {
            if (source !in sourceConfig().searchEnabled) emptyList()
            else songSource(source).suggestions(query)
        }
    } catch (e: Exception) { emptyList() }

    suspend fun hotWords(): List<String> =
        withContext(Dispatchers.IO) {
            if (Source.KUWO !in sourceConfig().searchEnabled) emptyList()
            else songSource(Source.KUWO).hotWords()
        }

    suspend fun recommendedPlaylists(source: Source, page: Int = 1, order: String = "new"): List<PlaylistInfo> =
        withContext(Dispatchers.IO) { songSource(source).recommendedPlaylists(page, order) }

    /**
     * Home recommended playlists from the first recommendation-enabled
     * source (candidate order) that actually returns playlists.
     */
    suspend fun homeRecommendedPlaylists(page: Int = 1, order: String = "new"): List<PlaylistInfo> =
        withContext(Dispatchers.IO) {
            for (src in orderedRecommendationSources(sourceConfig())) {
                if (Capability.RECOMMENDED !in songSource(src).capabilities) continue
                val list = recommendedPlaylists(src, page, order)
                // "hot" is strictly by play count (the figure shown on cards);
                // "new" keeps server order (responses carry no timestamp to sort by).
                val orderedList = if (order == "hot") list.sortedByDescending { it.playCount } else list
                if (orderedList.isNotEmpty()) return@withContext orderedList
            }
            emptyList()
        }

    suspend fun rankingList(source: Source): List<PlaylistInfo> =
        withContext(Dispatchers.IO) {
            if (source !in sourceConfig().rankingsEnabled) emptyList()
            else songSource(source).rankingList()
        }

    suspend fun rankingSongs(source: Source, id: String): List<SongItem> =
        withContext(Dispatchers.IO) {
            if (source !in sourceConfig().rankingsEnabled) emptyList()
            else filterExplicit(songSource(source).rankingSongs(id))
        }

    suspend fun tagGroups(source: Source) =
        withContext(Dispatchers.IO) { songSource(source).tagGroups() }

    suspend fun categoryPlaylists(source: Source, tagId: String, page: Int = 1, size: Int = 30): List<PlaylistInfo> =
        withContext(Dispatchers.IO) { songSource(source).categoryPlaylists(tagId, page, size) }

    // YouTube-specific (no generic equivalent; looked up from the source registry).
    suspend fun nextQueue(videoId: String, playlistId: String? = null): List<SongItem> =
        withContext(Dispatchers.IO) {
            StreamResolver.ensureVisitorData()
            val innertube = SourceClients.find<InnertubeClient>(StreamResolver.sources)
            innertube.parseNextQueue(innertube.next(videoId, playlistId))
        }
}
