package com.github.nothing3963.music.service

import android.content.Context
import com.github.nothing3963.music.R
import com.github.nothing3963.music.constants.Settings
import com.github.nothing3963.music.db.MusicDatabase
import com.github.nothing3963.music.db.isMissingAlbum
import com.github.nothing3963.music.db.parseSourceIds
import com.github.nothing3963.music.models.AlbumInfo
import com.github.nothing3963.music.models.ArtistInfo
import com.github.nothing3963.music.models.ArtistRef
import com.github.nothing3963.music.models.ArtistSongsPage
import com.github.nothing3963.music.models.PlaylistInfo
import com.github.nothing3963.music.models.SongItem
import com.github.nothing3963.music.models.Source
import com.github.nothing3963.music.network.ALL_SOURCES
import com.github.nothing3963.music.network.Capability
import com.github.nothing3963.music.network.NetLog
import com.github.nothing3963.music.network.SongSource
import com.github.nothing3963.music.network.SourceConfig
import com.github.nothing3963.music.network.orderedRecommendationSources
import com.github.nothing3963.music.playback.StreamResolver
import com.github.nothing3963.music.utils.Prefs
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

    /** False when the app-wide master switch has disabled all network sources. */
    suspend fun sourcesMasterOn(): Boolean = Prefs.readAsync(context, Settings.SourcesMasterEnabled, true)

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
            val yt = StreamResolver.sourceOrNull(Source.YOUTUBE) ?: return emptyList()
            StreamResolver.descriptorOf(Source.YOUTUBE)
                .homeFill(yt) ?: emptyList()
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
            searchSongs(source, localizedString(R.string.home_hot_search_query, emptyArray()), 0).first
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
            searchSongs(Source.KUWO, localizedString(R.string.home_hot_search_query, emptyArray()), 0).first
        } catch (e: Exception) {
            NetLog.log("home fill search EXC ${e.javaClass.simpleName}: ${e.message}")
            emptyList()
        }
    }

    fun songSource(source: Source): SongSource = StreamResolver.sourceOf(source)
    /** Loaded client or null when the source is unloaded (disabled). */
    fun songSourceOrNull(source: Source): SongSource? = StreamResolver.sourceOrNull(source)
    fun isSourceLoaded(source: Source): Boolean = StreamResolver.isSourceLoaded(source)
    fun sourceCapabilities(source: Source): Set<Capability> =
        StreamResolver.sourceOrNull(source)?.capabilities ?: emptySet()

    /** Current user source configuration (search/rankings/candidates + candidate order). */
    suspend fun sourceConfig(): SourceConfig =
        withContext(Dispatchers.IO) { StreamResolver.buildSourceConfig(context) }

    /** Push the persisted candidate configuration into the playback resolver. */
    suspend fun refreshSourceConfig(): SourceConfig {
        val c = sourceConfig()
        StreamResolver.updateSourceConfig(c)
        return c
    }

    /** Sources that support playlist import; empty when all network sources are off or unloaded. */
    suspend fun importableSources(): List<Source> =
        if (!sourcesMasterOn()) emptyList()
        else ALL_SOURCES.filter { StreamResolver.isSourceLoaded(it) && Capability.PLAYLISTS in sourceCapabilities(it) }

    /** Hides explicit-flagged songs for sources with that per-source switch on (only YouTube flags them). */
    internal suspend fun filterExplicit(items: List<SongItem>): List<SongItem> {
        if (items.isEmpty()) return items
        val hidden = StreamResolver.explicitHiddenSources
        if (hidden.isEmpty()) return items
        return items.filter { !(it.explicit && it.source in hidden) }
    }

    suspend fun searchSongs(source: Source, query: String, page: Int = 0, continuation: String? = null): Pair<List<SongItem>, String?> =
        withContext(Dispatchers.IO) {
            val client = songSourceOrNull(source)
            if (client == null || source !in sourceConfig().searchEnabled) emptyList<SongItem>() to null
            else {
                val r = client.searchSongs(query, page, continuation)
                filterExplicit(r.first) to r.second
            }
        }

    suspend fun searchArtists(source: Source, query: String, page: Int = 0): List<ArtistInfo> =
        withContext(Dispatchers.IO) {
            val client = songSourceOrNull(source)
            if (client == null || source !in sourceConfig().searchEnabled) emptyList()
            else client.searchArtists(query, page)
        }

    suspend fun searchPlaylists(source: Source, query: String, page: Int = 0): List<PlaylistInfo> =
        withContext(Dispatchers.IO) {
            val client = songSourceOrNull(source)
            if (client == null || source !in sourceConfig().searchEnabled) emptyList()
            else client.searchPlaylists(query, page)
        }

    suspend fun searchAlbums(source: Source, query: String, page: Int = 0): List<AlbumInfo> =
        withContext(Dispatchers.IO) {
            val client = songSourceOrNull(source)
            if (client == null || source !in sourceConfig().searchEnabled) emptyList()
            else client.searchAlbums(query, page)
        }

    suspend fun artistSongs(source: Source, id: String?, name: String, page: Int = 0): List<SongItem> =
        withContext(Dispatchers.IO) {
            val client = songSourceOrNull(source) ?: return@withContext emptyList()
            filterExplicit(client.artistSongs(id, name, page))
        }

    suspend fun artistSongsPage(source: Source, id: String?, name: String, page: Int = 0, continuation: String? = null, nameHint: String? = null): ArtistSongsPage =
        withContext(Dispatchers.IO) {
            val client = songSourceOrNull(source) ?: return@withContext ArtistSongsPage(emptyList(), null)
            val p = client.artistSongsPage(id, name, page, continuation, nameHint)
            p.copy(songs = filterExplicit(p.songs))
        }

    suspend fun artistDetail(source: Source, id: String?, name: String): Pair<ArtistInfo?, List<SongItem>> =
        withContext(Dispatchers.IO) {
            val client = songSourceOrNull(source) ?: return@withContext (null to emptyList())
            client.artistDetail(id, name).let { it.first to filterExplicit(it.second) }
        }

    suspend fun albumDetail(source: Source, id: String, name: String): Pair<AlbumInfo?, List<SongItem>> =
        withContext(Dispatchers.IO) {
            val client = songSourceOrNull(source) ?: return@withContext (null to emptyList())
            client.albumDetail(id, name).let { it.first to filterExplicit(it.second) }
        }

    /** Album info for the song-details popup: library row first, then remote detail to fill missing fields. */
    suspend fun albumInfoFor(item: SongItem): AlbumInfo? = withContext(Dispatchers.IO) {
        val row = library.resolveLibraryRow(item)
        // song.albumId is a normalized library key now; the raw per-source album
        // id lives in the album row's sourceIds (or on a live network item).
        val albumKey = row?.albumId?.takeIf { it.isNotBlank() }
        val cached = albumKey?.let { try { db.albumDao().getById(it) } catch (e: Exception) { null } }
        val ids: Map<String, String> = row?.let { parseSourceIds(it.sourceIds) } ?: emptyMap()
        val candidateSources = linkedMapOf(item.source.name to Unit)
        ids.keys.filter { runCatching { Source.valueOf(it) }.isSuccess && it != "LOCAL" }
            .forEach { candidateSources[it] = Unit }
        val remoteSourceName = candidateSources.keys.firstOrNull { src ->
            parseSourceIds(cached?.sourceIds)[src]?.isNotBlank() == true
        }
        val rawAlbumId = remoteSourceName?.let { parseSourceIds(cached?.sourceIds)[it] }
            ?: item.album?.id?.takeIf { it.isNotBlank() }
        val albumId = rawAlbumId ?: albumKey
        val title = row?.albumName?.takeIf { !isMissingAlbum(it) }
            ?: item.album?.title?.takeIf { it.isNotBlank() }
        val stored = try { row?.id?.let { db.sourceSongDao().forSong(it) } } catch (e: Exception) { null } ?: emptyList()
        val storedYear = stored.mapNotNull { it.releaseYear.takeIf { y -> y > 0 } }.maxOrNull()
        val cachedArtist = cached?.artist?.takeIf { it.isNotBlank() }
        val rowArtist = row?.albumArtist?.takeIf { it.isNotBlank() }
        val needRemote = albumId != null && (
            cached == null || cached.year == null || cachedArtist == null ||
                cached.thumbnailUrl.isNullOrBlank() || cached.songCount <= 0 || cached.duration <= 0L
            )
        var remote: AlbumInfo? = null
        if (needRemote && rawAlbumId != null) {
            val srcName = remoteSourceName ?: item.source.name
            val src = runCatching { Source.valueOf(srcName) }.getOrDefault(item.source)
            remote = try { songSourceOrNull(src)?.albumDetail(rawAlbumId, title.orEmpty())?.first } catch (e: Exception) { null }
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
        withContext(Dispatchers.IO) {
            val client = songSourceOrNull(source)
            if (client == null || !sourcesMasterOn()) null to emptyList()
            else client.playlistDetail(id, name).let { it.first to filterExplicit(it.second) }
        }

    suspend fun suggestionsFor(source: Source, query: String): List<String> = try {
        withContext(Dispatchers.IO) {
            val client = songSourceOrNull(source)
            if (client == null || source !in sourceConfig().searchEnabled) emptyList()
            else client.suggestions(query)
        }
    } catch (e: Exception) { emptyList() }

    suspend fun hotWords(): List<String> =
        withContext(Dispatchers.IO) {
            val client = songSourceOrNull(Source.KUWO)
            if (client == null || Source.KUWO !in sourceConfig().searchEnabled) emptyList()
            else client.hotWords()
        }

    suspend fun recommendedPlaylists(source: Source, page: Int = 1, order: String = "new"): List<PlaylistInfo> =
        withContext(Dispatchers.IO) {
            val client = songSourceOrNull(source) ?: return@withContext emptyList()
            client.recommendedPlaylists(page, order)
        }

    /**
     * Home recommended playlists from the first recommendation-enabled
     * source (candidate order) that actually returns playlists.
     */
    suspend fun homeRecommendedPlaylists(page: Int = 1, order: String = "new"): List<PlaylistInfo> =
        withContext(Dispatchers.IO) {
            for (src in orderedRecommendationSources(sourceConfig())) {
                if (!isSourceLoaded(src) || Capability.RECOMMENDED !in sourceCapabilities(src)) continue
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
            val client = songSourceOrNull(source)
            if (client == null || source !in sourceConfig().rankingsEnabled) emptyList()
            else client.rankingList()
        }

    suspend fun rankingSongs(source: Source, id: String): List<SongItem> =
        withContext(Dispatchers.IO) {
            val client = songSourceOrNull(source)
            if (client == null || source !in sourceConfig().rankingsEnabled) emptyList()
            else filterExplicit(client.rankingSongs(id))
        }

    suspend fun tagGroups(source: Source) =
        withContext(Dispatchers.IO) {
            val client = songSourceOrNull(source)
            if (client == null || source !in sourceConfig().categoriesEnabled) emptyList()
            else client.tagGroups()
        }

    suspend fun categoryPlaylists(source: Source, tagId: String, page: Int = 1, size: Int = 30): List<PlaylistInfo> =
        withContext(Dispatchers.IO) {
            val client = songSourceOrNull(source)
            if (client == null || source !in sourceConfig().categoriesEnabled) emptyList()
            else client.categoryPlaylists(tagId, page, size)
        }

    // YouTube-specific (no generic equivalent; looked up from the source registry).
    suspend fun nextQueue(videoId: String, playlistId: String? = null): List<SongItem> =
        withContext(Dispatchers.IO) {
            StreamResolver.ensureVisitorData()
            val yt = StreamResolver.sourceOrNull(Source.YOUTUBE) ?: return@withContext emptyList()
            StreamResolver.descriptorOf(Source.YOUTUBE)
                .nextQueue(yt, videoId, playlistId) ?: emptyList()
        }
}
