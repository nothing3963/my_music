package com.github.nothing3963.music.network

import com.github.nothing3963.music.models.AlbumInfo
import com.github.nothing3963.music.models.ArtistInfo
import com.github.nothing3963.music.models.ArtistSongsPage
import com.github.nothing3963.music.models.KuwoTagGroup
import com.github.nothing3963.music.models.PlaylistInfo
import com.github.nothing3963.music.models.SongItem
import com.github.nothing3963.music.models.Source

/** A playable stream URL plus an optional loudness correction reported by the source. */
data class ResolvedStream(val url: String, val loudnessDb: Double? = null)

/** Semantic capabilities a song source may support. UI tabs are driven by these. */
enum class Capability {
    SONGS, ARTISTS, PLAYLISTS, ALBUMS, PLAY_URL, LYRICS,
    SUGGESTIONS, HOT_WORDS, RECOMMENDED, RANKINGS, CATEGORIES, EXPLICIT
}

/**
 * Unified semantic layer over the platform clients. Each client
 * (KuwoClient, InnertubeClient, KugouClient, QQClient, NetEaseClient)
 * implements this interface directly and declares its [capabilities]
 * next to the implementations, so the declaration cannot drift from
 * what is actually implemented.
 *
 * Request signing/encryption and transport stay inside each client.
 * All operations are network IO, hence `suspend`. Paging is unified as
 * `(page, continuation)`: page-based sources ignore [continuation],
 * YouTube ignores [page].
 */
interface SongSource {
    val source: Source
    val capabilities: Set<Capability>

    /** Login session support, when this source can use a user account cookie. */
    val session: SourceSession? get() = null

    suspend fun searchSongs(query: String, page: Int = 0, continuation: String? = null): Pair<List<SongItem>, String?>
    suspend fun searchArtists(query: String, page: Int = 0): List<ArtistInfo> = emptyList()
    suspend fun searchPlaylists(query: String, page: Int = 0): List<PlaylistInfo> = emptyList()
    suspend fun searchAlbums(query: String, page: Int = 0): List<AlbumInfo> = emptyList()

    suspend fun artistSongs(id: String?, name: String, page: Int = 0): List<SongItem> = emptyList()
    /** Paged artist songs: page-based sources use [page], YouTube passes [continuation]. */
    suspend fun artistSongsPage(id: String?, name: String, page: Int = 0, continuation: String? = null, nameHint: String? = null): ArtistSongsPage =
        ArtistSongsPage(artistSongs(id, nameHint ?: name, page))
    suspend fun artistDetail(id: String?, name: String): Pair<ArtistInfo?, List<SongItem>> =
        null to artistSongs(id, name, 0)

    suspend fun playlistDetail(id: String, name: String): Pair<PlaylistInfo?, List<SongItem>> =
        null to emptyList()

    suspend fun albumDetail(id: String, name: String): Pair<AlbumInfo?, List<SongItem>> =
        null to emptyList()

    suspend fun playUrl(id: String, quality: String? = null): String? = null

    /** Resolves a playable stream; sources that also report loudness (YouTube) override this. */
    suspend fun resolveStream(id: String, quality: String? = null): ResolvedStream? =
        playUrl(id, quality)?.let { ResolvedStream(it) }

    /**
     * Best search result for a known song identity (title + optional artist/album).
     * Defaults to scoring the first results page; sources with better native
     * ranking can override.
     */
    suspend fun searchBest(title: String, artist: String? = null, album: String? = null): SongItem? {
        val query = listOfNotNull(artist?.takeIf { it.isNotBlank() }, title.takeIf { it.isNotBlank() })
            .joinToString(" ").trim()
        if (query.isBlank()) return null
        return bestSongMatch(searchSongs(query, 0).first, title, artist, album)
    }

    /** Lyrics provided by this source (null = none/unavailable). */
    suspend fun lyrics(item: SongItem): ParsedLyrics? = null
    suspend fun suggestions(query: String): List<String> = emptyList()
    suspend fun hotWords(): List<String> = emptyList()
    suspend fun recommendedPlaylists(page: Int = 1, order: String = "new"): List<PlaylistInfo> = emptyList()
    suspend fun rankingList(): List<PlaylistInfo> = emptyList()
    suspend fun rankingSongs(id: String): List<SongItem> = emptyList()
    suspend fun tagGroups(): List<KuwoTagGroup> = emptyList()
    suspend fun categoryPlaylists(tagId: String, page: Int = 1, size: Int = 30): List<PlaylistInfo> = emptyList()
}

/**
 * Picks the best result for a known identity. The title must match after
 * normalization; artist and album agreement only rank the candidates. Returns
 * null when no candidate shares the title - playing a different song is worse
 * than playing nothing.
 */
fun bestSongMatch(
    results: List<SongItem>,
    title: String,
    artist: String? = null,
    album: String? = null
): SongItem? {
    val wantedTitle = normalizeKeyPart(title)
    if (wantedTitle.isEmpty()) return null
    val wantedArtists = splitArtistNames(artist).map { normalizeKeyPart(it) }
        .filter { it.isNotEmpty() }.toSet()
    val wantedAlbum = normalizeKeyPart(album.orEmpty())
    var best: SongItem? = null
    var bestScore = -1
    for (r in results) {
        if (normalizeKeyPart(r.title) != wantedTitle) continue
        var score = 1
        val resultArtists = (r.artists.map { it.name } + splitArtistNames(r.artistText))
            .map { normalizeKeyPart(it) }.filter { it.isNotEmpty() }
        if (wantedArtists.isNotEmpty() && resultArtists.any { it in wantedArtists }) score += 2
        if (wantedAlbum.isNotEmpty() && normalizeKeyPart(r.album?.title.orEmpty()) == wantedAlbum) score += 1
        // Strict comparison keeps the source's own ranking on ties.
        if (score > bestScore) {
            best = r
            bestScore = score
        }
    }
    return best
}

/** Sources able to provide lyrics through their own ecosystem. */
val LYRICS_CAPABLE_SOURCES: Set<Source> = setOf(Source.KUWO, Source.KUGOU, Source.QQ, Source.NETEASE)

/** Sources able to provide home recommendations (Kuwo/NetEase playlists, YouTube home browse). */
val RECOMMENDATION_CAPABLE_SOURCES: Set<Source> = setOf(Source.KUWO, Source.NETEASE, Source.YOUTUBE)

/** Sources that flag explicit content on their songs (currently only YouTube). */
val EXPLICIT_CAPABLE_SOURCES: Set<Source> = setOf(Source.YOUTUBE)

/** Sources whose charts are on by default (Kuwo bangs, NetEase toplists). */
val DEFAULT_RANKINGS_ENABLED_SOURCES: Set<Source> = setOf(Source.KUWO, Source.NETEASE)

/** Sources whose category browsing is on by default (Kuwo tags, NetEase catalogue). */
val DEFAULT_CATEGORIES_ENABLED_SOURCES: Set<Source> = setOf(Source.KUWO, Source.NETEASE)

/** All network sources that participate in source configuration (LOCAL excluded). */
val ALL_SOURCES: List<Source> = listOf(Source.KUWO, Source.YOUTUBE, Source.KUGOU, Source.QQ, Source.NETEASE)

/** Default cross-source playback fallback order (Kuwo first: reachable on CN networks; NetEase second). */
val DEFAULT_CANDIDATE_ORDER: List<Source> = listOf(
    Source.KUWO, Source.NETEASE, Source.KUGOU, Source.QQ, Source.YOUTUBE
)

/** User-configurable per-source toggles: search visibility, rankings,
 *  categories, playback fallback candidates, and the fallback priority order. */
data class SourceConfig(
    val searchEnabled: Set<Source>,
    val rankingsEnabled: Set<Source>,
    val categoriesEnabled: Set<Source> = DEFAULT_CATEGORIES_ENABLED_SOURCES,
    val candidatesEnabled: Set<Source>,
    val candidateOrder: List<Source>,
    val globalEnabled: Set<Source> = ALL_SOURCES.toSet(),
    val lyricsEnabled: Set<Source> = LYRICS_CAPABLE_SOURCES,
    val recommendationsEnabled: Set<Source> = RECOMMENDATION_CAPABLE_SOURCES,
    val explicitHiddenSources: Set<Source> = emptySet(),
    val listenQualities: Map<Source, String> = emptyMap(),
    val downloadQualities: Map<Source, String> = emptyMap(),
    /** Kuwo only: allow the Bodian signed-audioUrl fallback in its play-url chain. */
    val kuwoUseBodian: Boolean = true,
    /** Kugou only: import playlists via the third-party 7A API (no login needed). */
    val kugouUse7aApi: Boolean = false,
    /** QQ only: import playlists via the third-party 7A API (no login needed). */
    val qqUse7aApi: Boolean = false,
    /** Kugou only: when logged out, skip this source for imports entirely. */
    val kugouIgnoreWhenLoggedOut: Boolean = false,
    /** QQ only: when logged out, skip this source entirely. */
    val qqIgnoreWhenLoggedOut: Boolean = false,
    /** Sources allowed to retry a failed play-url request at a lower quality. */
    val qualityRetryEnabled: Set<Source> = ALL_SOURCES.toSet()
)

/**
 * Recommendation sources in priority order for the home screen:
 * candidate order, restricted to globally enabled + recommendation-enabled sources.
 */
fun orderedRecommendationSources(config: SourceConfig): List<Source> =
    (config.candidateOrder + DEFAULT_CANDIDATE_ORDER).distinct()
        .filter { it in config.globalEnabled && it in config.recommendationsEnabled }

fun formatSources(sources: Collection<Source>): String = sources.joinToString(",") { it.storedId }

/** Parse a comma-separated source set. Null (unset) yields [default]; "" yields empty. */
fun parseSourceSet(raw: String?, default: Set<Source>): Set<Source> {
    if (raw == null) return default
    return raw.split(",").mapNotNull { part ->
        Source.fromStoredId(part)
    }.filter { it in ALL_SOURCES }.toSet()
}

/** Parse a comma-separated priority order; missing sources are appended in default order. */
fun parseSourceOrder(raw: String?): List<Source> {
    val parsed = raw?.split(",")?.mapNotNull { part ->
        Source.fromStoredId(part)
    }?.filter { it in ALL_SOURCES } ?: emptyList()
    return (parsed + DEFAULT_CANDIDATE_ORDER).distinct()
}

/** Per-source quality choices (value -> display label). Values are source-specific
 *  vocabularies mapped inside each client (Kuwo enum names, NetEase levels,
 *  QQ tiers, YouTube bitrate caps, Kugou stored-only). */
val SOURCE_QUALITY_OPTIONS: Map<Source, List<Pair<String, String>>> = mapOf(
    Source.KUWO to listOf(
        "STANDARD" to "128kbps MP3",
        "HIGH" to "320kbps MP3",
        "SUPER" to "FLAC"
    ),
    Source.YOUTUBE to listOf(
        "LOW" to "64kbps 以下",
        "MEDIUM" to "128kbps 以下",
        "HIGH" to "170kbps 以下",
        "ULTRA" to "不限"
    ),
    Source.KUGOU to listOf(
        "STANDARD" to "128kbps MP3",
        "HIGH" to "320kbps MP3",
        "LOSSLESS" to "FLAC"
    ),
    Source.QQ to listOf(
        "STANDARD" to "128kbps",
        "HIGH" to "320kbps",
        "LOSSLESS" to "FLAC"
    ),
    Source.NETEASE to listOf(
        "standard" to "128kbps MP3",
        "exhigh" to "320kbps MP3",
        "lossless" to "FLAC",
        "hires" to "Hi-Res FLAC"
    )
)

/** Default quality for a source derived from the global listen/download default. */
fun defaultQualityFor(source: Source, global: String?): String {
    val g = global?.uppercase()
    return when (source) {
        Source.KUWO -> when (g) {
            "LOW", "MEDIUM" -> "STANDARD"
            "ULTRA", "SUPER" -> "SUPER"
            else -> "HIGH"
        }
        Source.NETEASE -> when (g) {
            "ULTRA" -> "lossless"
            "LOW", "MEDIUM" -> "standard"
            else -> "exhigh"
        }
        Source.QQ -> when (g) {
            "ULTRA", "LOSSLESS" -> "LOSSLESS"
            "LOW", "MEDIUM", "STANDARD" -> "STANDARD"
            else -> "HIGH"
        }
        Source.KUGOU -> when (g) {
            "ULTRA", "LOSSLESS" -> "LOSSLESS"
            "LOW", "MEDIUM", "STANDARD" -> "STANDARD"
            else -> "HIGH"
        }
        else -> g?.takeIf { v ->
            SOURCE_QUALITY_OPTIONS[source]?.any { it.first.equals(v, ignoreCase = true) } == true
        } ?: "HIGH"
    }
}

/** Parse "KUWO=HIGH;QQ=320" quality maps. Unknown sources are ignored. */
fun parseQualityMap(raw: String?): Map<Source, String> {
    if (raw.isNullOrBlank()) return emptyMap()
    return raw.split(";").mapNotNull { part ->
        val kv = part.split("=", limit = 2)
        if (kv.size != 2) return@mapNotNull null
        val src = Source.fromStoredId(kv[0]) ?: return@mapNotNull null
        if (src !in ALL_SOURCES) return@mapNotNull null
        val v = kv[1].trim()
        if (v.isBlank()) null else src to v
    }.toMap()
}

fun formatQualityMap(map: Map<Source, String>): String =
    ALL_SOURCES.mapNotNull { s -> map[s]?.let { v -> "${s.storedId}=$v" } }.joinToString(";")

/** Fill every source's effective quality: stored override, else global-derived default. */
fun effectiveQualities(stored: Map<Source, String>, global: String?): Map<Source, String> =
    ALL_SOURCES.associateWith { stored[it] ?: defaultQualityFor(it, global) }

/** Lower quality tiers of [source] below [quality], best first (e.g. NetEase exhigh -> standard). */
fun qualityDegradationChain(source: Source, quality: String?): List<String> {
    val options = SOURCE_QUALITY_OPTIONS[source]?.map { it.first } ?: return emptyList()
    val idx = options.indexOfFirst { it.equals(quality, ignoreCase = true) }
    if (idx <= 0) return emptyList()
    return options.subList(0, idx).reversed()
}

/**
 * Cross-source fallback order: the configured candidate order from the top,
 * skipping [own] because the song's own source was already tried first.
 */
fun streamSourceOrder(own: Source, candidateOrder: List<Source>, enabled: Set<Source>): List<Source> =
    candidateOrder.distinct().filter { it != own && it in enabled }
