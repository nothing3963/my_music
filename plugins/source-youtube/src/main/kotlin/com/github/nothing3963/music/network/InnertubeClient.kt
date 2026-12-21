package com.github.nothing3963.music.network

import com.github.nothing3963.music.models.AlbumInfo
import com.github.nothing3963.music.models.AlbumRef
import com.github.nothing3963.music.models.ArtistInfo
import com.github.nothing3963.music.models.ArtistPage
import com.github.nothing3963.music.models.ArtistSongsPage
import com.github.nothing3963.music.models.ArtistRef
import com.github.nothing3963.music.models.BrowsePage
import com.github.nothing3963.music.models.PlaylistInfo
import com.github.nothing3963.music.models.PlaylistPage
import com.github.nothing3963.music.models.SearchResults
import com.github.nothing3963.music.models.SongItem
import com.github.nothing3963.music.models.Source
import com.github.nothing3963.music.models.StreamFormat
import com.github.nothing3963.music.network.JsonX.arr
import com.github.nothing3963.music.network.JsonX.dbl
import com.github.nothing3963.music.network.JsonX.lng
import com.github.nothing3963.music.network.JsonX.jj
import com.github.nothing3963.music.network.JsonX.isNull
import com.github.nothing3963.music.network.JsonX.obj
import com.github.nothing3963.music.network.JsonX.path
import com.github.nothing3963.music.network.JsonX.str
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.util.Locale
import java.io.ByteArrayOutputStream
import kotlinx.serialization.json.JsonPrimitive

/**
 * YouTube Music innertube client. Protocol constants (client names/versions,
 * api keys, user agents, visitor-data scraping) follow the YouTube Music
 * innertube web client definitions.
 */
private fun percentDecode(s: String): String {
    if (!s.contains('%')) return s
    val out = ByteArrayOutputStream(s.length)
    var i = 0
    while (i < s.length) {
        val c = s[i]
        if (c == '%' && i + 2 < s.length) {
            val hex = s.substring(i + 1, i + 3).toIntOrNull(16)
            if (hex != null) {
                out.write(hex)
                i += 3
                continue
            }
        }
        out.write(c.toString().toByteArray(Charsets.UTF_8))
        i++
    }
    return String(out.toByteArray(), Charsets.UTF_8)
}

class InnertubeClient(
    var visitorData: String? = null,
    var cookie: String? = null,
    var accountName: String? = null,
    private val okHttpClient: okhttp3.OkHttpClient? = null,
    private val ensureReady: suspend () -> Unit = {}
) : SongSource {
    override val source: Source = Source.YOUTUBE
    override val capabilities: Set<Capability> = setOf(
        Capability.SONGS, Capability.ARTISTS, Capability.PLAYLISTS, Capability.ALBUMS,
        Capability.PLAY_URL, Capability.SUGGESTIONS, Capability.EXPLICIT
    )

    // SongSource delegations to the Innertube primitives below.
    override suspend fun searchSongs(query: String, page: Int, continuation: String?): Pair<List<SongItem>, String?> {
        ensureReady()
        val r = parseSearch(search(query, continuation = continuation))
        return r.songs to r.continuation
    }

    override suspend fun artistDetail(id: String?, name: String): Pair<ArtistInfo?, List<SongItem>> {
        if (id.isNullOrBlank()) return null to emptyList()
        ensureReady()
        val page = parseArtistPage(browse(browseId = id), id)
        return page.artist to page.songs
    }

    override suspend fun artistSongsPage(id: String?, name: String, page: Int, continuation: String?, nameHint: String?): ArtistSongsPage {
        if (id.isNullOrBlank()) return ArtistSongsPage()
        ensureReady()
        val resp = if (continuation.isNullOrBlank()) browse(browseId = id) else browse(continuation = continuation)
        val songs = mutableListOf<SongItem>()
        val cont = MutableState<String?>(null)
        collectSongs(resp, songs, cont)
        return ArtistSongsPage(songs, cont.value)
    }

    override suspend fun playlistDetail(id: String, name: String): Pair<PlaylistInfo?, List<SongItem>> {
        ensureReady()
        val page = parsePlaylistPage(browse(browseId = id), id)
        return page.playlist to page.songs
    }

    override suspend fun albumDetail(id: String, name: String): Pair<AlbumInfo?, List<SongItem>> {
        ensureReady()
        val page = parseBrowsePage(browse(browseId = id))
        return page.header to page.songs
    }

    override suspend fun playUrl(id: String, quality: String?): String? = resolvePlay(id, quality).first

    override suspend fun resolveStream(id: String, quality: String?): ResolvedStream? {
        val (url, loudnessDb) = resolvePlay(id, quality)
        return url?.let { ResolvedStream(it, loudnessDb) }
    }

    /**
     * Resolves the play URL together with the track loudness correction
     * (dB, `playerConfig.audioConfig.loudnessDb`, to reach -14 LUFS) for
     * audio normalization. Same value on every format of the track.
     */
    suspend fun resolvePlay(id: String, quality: String?): Pair<String?, Double?> {
        ensureReady()
        val cap = when (quality?.uppercase()) {
            "LOW" -> 64_000
            "MEDIUM" -> 128_000
            "HIGH" -> 170_000
            else -> Int.MAX_VALUE
        }
        // Multi-client rounds: TLS resets on some networks are intermittent, a retry often succeeds.
        val clients = listOf(ANDROID, ANDROID_VR, WEB_REMIX, ANDROID_MUSIC)
        for (round in 0..2) {
            for (client in clients) {
                try {
                    val formats = parsePlayer(player(id, client = client))
                    val chosen = formats.filter { it.bitrate <= cap }.maxByOrNull { it.bitrate } ?: formats.minByOrNull { it.bitrate }
                    if (chosen != null) {
                        NetLog.log("yt player client=${client.name} OK videoId=$id")
                        return chosen.url to chosen.loudnessDb
                    }
                    NetLog.log("yt player client=${client.name} round=$round noFormats videoId=$id")
                } catch (e: Exception) {
                    NetLog.log("yt player client=${client.name} round=$round EXC ${e.javaClass.simpleName}: ${e.message}")
                    SourceLog.w(e, "player failed client=%s", client.name)
                }
            }
            if (round < 2) kotlinx.coroutines.delay(300)
        }
        return null to null
    }

    override suspend fun suggestions(query: String): List<String> {
        ensureReady(); return searchSuggestions(query)
    }

    data class ClientDef(
        val name: String,
        val version: String,
        val apiKey: String,
        val userAgent: String,
        val referer: String? = null,
        val androidSdkVersion: Int? = null,
        val deviceMake: String? = null,
        val deviceModel: String? = null,
        val osName: String? = null,
        val osVersion: String? = null,
        val platform: String = "MOBILE"
    )

    companion object {
        const val USER_AGENT_ANDROID =
            "Mozilla/5.0 (Linux; Android 6.0; Nexus 5 Build/MRA58N) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/65.0.3325.181 Mobile Safari/537.36"
        const val USER_AGENT_WEB =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/74.0.3729.157 Safari/537.36"

        val ANDROID_MUSIC = ClientDef(
            "ANDROID_MUSIC", "5.01",
            "AIzaSyAOghZGza2MQSZkY_zfZ370N-PUdXEo8AI",
            USER_AGENT_ANDROID,
            "https://music.youtube.com/"
        )
        val ANDROID = ClientDef(
            "ANDROID", "20.10.38",
            "AIzaSyA8eiZmM1FaDVjRy-df2KTyQ_vz_yYM39w",
            USER_AGENT_ANDROID,
            androidSdkVersion = 35,
            deviceMake = "Google",
            deviceModel = "Pixel 9",
            osName = "Android",
            osVersion = "15"
        )
        val ANDROID_VR = ClientDef(
            "ANDROID_VR", "1.65.10",
            "AIzaSyA8eiZmM1FaDVjRy-df2KTyQ_vz_yYM39w",
            "com.google.android.play/2025.01.0 (Linux; U; Android 12L; en_US; Quest 3 Build/SQ3A.220705.003.A1)",
            androidSdkVersion = 32,
            deviceMake = "Oculus",
            deviceModel = "Quest 3",
            osName = "Android",
            osVersion = "12L"
        )
        val WEB_REMIX = ClientDef(
            "WEB_REMIX", "1.20220606.03.00",
            "AIzaSyC9XL3ZjWddXya6X74dJoCTL-WEYFDNX30",
            USER_AGENT_WEB,
            "https://music.youtube.com/",
            platform = "DESKTOP"
        )
    }

    val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    val http: HttpClient = HttpClient(OkHttp) {
        okHttpClient?.let { client ->
            engine { preconfigured = client }
        }
        install(HttpTimeout) {
            requestTimeoutMillis = 20000
            connectTimeoutMillis = 20000
            socketTimeoutMillis = 20000
        }
        install(ContentNegotiation) {
            json(json)
        }
        defaultRequest {
            url("https://music.youtube.com/youtubei/v1/")
        }
    }

    var locale: Pair<String, String> = run {
        val country = Locale.getDefault().country.ifBlank { "US" }
        val tag = Locale.getDefault().toLanguageTag()
        country to (tag.takeIf { it.isNotBlank() && it != "und" } ?: "en-US")
    }

    fun context(client: ClientDef, useLogin: Boolean = false): JsonObject = buildJsonObject {
        put("context", buildJsonObject {
            put("client", buildJsonObject {
                put("clientName", client.name)
                put("clientVersion", client.version)
                put("platform", client.platform)
                put("hl", locale.second)
                put("gl", locale.first)
                visitorData?.let { put("visitorData", it) }
                client.androidSdkVersion?.let { put("androidSdkVersion", it) }
                client.deviceMake?.let { put("deviceMake", it) }
                client.deviceModel?.let { put("deviceModel", it) }
                client.osName?.let { put("osName", it) }
                client.osVersion?.let { put("osVersion", it) }
            })
            put("request", buildJsonObject { put("useSsl", true) })
            put("user", buildJsonObject {
                put("lockedSafetyMode", false)
                if (useLogin) {
                    accountName?.let { put("onBehalfOfUser", it) }
                }
            })
        })
    }

    private suspend fun post(
        endpoint: String,
        client: ClientDef,
        body: JsonObject,
        continuation: String? = null,
        useLogin: Boolean = false
    ): JsonObject {
        val text = http.post(endpoint) {
            header("X-Youtube-Client-Name", client.name)
            header("X-Youtube-Client-Version", client.version)
            header("User-Agent", client.userAgent)
            header("Referer", client.referer ?: "https://music.youtube.com/")
            header("X-Goog-Api-Key", client.apiKey)
            if (useLogin) {
                cookie?.takeIf { it.isNotBlank() }?.let { header("Cookie", it) }
            }
            parameter("key", client.apiKey)
            if (continuation != null) {
                parameter("continuation", continuation)
                parameter("ctoken", continuation)
                parameter("type", "next")
            }
            contentType(ContentType.Application.Json)
            setBody(body.toString())
        }.let { resp ->
            val text = resp.bodyAsText()
            NetLog.log("innertube $endpoint client=${client.name} HTTP ${resp.status} len=${text.length} head=${text.take(180)}")
            if (resp.status.value !in 200..299) {
                SourceLog.w("innertube %s HTTP %s: %s", endpoint, resp.status, text.take(300))
            }
            text
        }
        return json.parseToJsonElement(text).obj() ?: JsonObject(emptyMap())
    }

    suspend fun fetchVisitorData(): String? {
        return try {
            // No explicit UA here (Ktor default "Ktor client").
            val text = http.get("https://music.youtube.com/sw.js_data") {
                header("Referer", "https://music.youtube.com/")
            }.bodyAsText()
            val raw = Regex("\"(Cgt[^\"\\s]+)\"").find(text)?.groupValues?.get(1) ?: return null
            try { percentDecode(raw) } catch (e: Exception) { raw }
        } catch (e: Exception) {
            null
        }
    }

    suspend fun browse(
        browseId: String? = null,
        params: String? = null,
        continuation: String? = null,
        client: ClientDef = WEB_REMIX,
        useLogin: Boolean = false
    ): JsonObject {
        val body = context(client, useLogin).toMutableJsonObject()
        browseId?.let { body["browseId"] = JsonPrimitive(it) }
        params?.let { body["params"] = JsonPrimitive(it) }
        continuation?.let { body["continuation"] = JsonPrimitive(it) }
        return post("browse", client, JsonObject(body), continuation, useLogin)
    }

    suspend fun search(
        query: String,
        params: String? = null,
        continuation: String? = null,
        client: ClientDef = WEB_REMIX
    ): JsonObject {
        val body = context(client).toMutableJsonObject()
        body["query"] = JsonPrimitive(query)
        params?.let { body["params"] = JsonPrimitive(it) }
        return post("search", client, JsonObject(body), continuation)
    }

    suspend fun player(
        videoId: String,
        playlistId: String? = null,
        client: ClientDef = WEB_REMIX
    ): JsonObject {
        val body = context(client).toMutableJsonObject()
        body["videoId"] = JsonPrimitive(videoId)
        if (playlistId != null) body["playlistId"] = JsonPrimitive(playlistId)
        body["playbackContext"] = buildJsonObject {
            put("contentPlaybackContext", buildJsonObject {
                put("viscosityDurationSeconds", 30)
            })
        }
        body["racyCheckOk"] = JsonPrimitive(true)
        body["contentCheckOk"] = JsonPrimitive(true)
        return post("player", client, JsonObject(body))
    }

    suspend fun next(
        videoId: String? = null,
        playlistId: String? = null,
        continuation: String? = null,
        client: ClientDef = WEB_REMIX
    ): JsonObject {
        val body = context(client).toMutableJsonObject()
        videoId?.let { body["videoId"] = JsonPrimitive(it) }
        playlistId?.let { body["playlistId"] = JsonPrimitive(it) }
        continuation?.let { body["continuation"] = JsonPrimitive(it) }
        return post("next", client, JsonObject(body), continuation)
    }

    suspend fun searchSuggestions(query: String): List<String> {
        val body = context(ANDROID_MUSIC).toMutableJsonObject()
        body["input"] = JsonPrimitive(query)
        val resp = post("music/get_search_suggestions", ANDROID_MUSIC, JsonObject(body))
        val out = mutableListOf<String>()
        fun walk(e: JsonElement?) {
            when (e) {
                is JsonObject -> {
                    e["suggestion"]?.obj()?.jj("query")?.str()?.let { out.add(it) }
                    e.values.forEach { walk(it) }
                }
                is JsonArray -> e.forEach { walk(it) }
                else -> {}
            }
        }
        walk(resp)
        return out
    }


    // ---------- typed search (artists / playlists / albums via server chips) ----------

    fun searchChips(resp: JsonObject): List<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        fun walk(e: JsonElement?) {
            when (e) {
                is JsonObject -> {
                    e["chipCloudChipRenderer"]?.obj()?.let { c ->
                        val title = c.jj("text")?.obj()?.jj("runs")?.arr()?.firstOrNull()?.obj()?.jj("text")?.str()
                        val params = c.path("navigationEndpoint", "searchEndpoint", "params")?.str()
                        if (!title.isNullOrBlank() && !params.isNullOrBlank()) out.add(title to params)
                    }
                    e.values.forEach { walk(it) }
                }
                is JsonArray -> e.forEach { walk(it) }
                else -> {}
            }
        }
        walk(resp)
        return out
    }

    private fun collectListItems(node: JsonElement?): List<JsonObject> {
        val out = mutableListOf<JsonObject>()
        fun walk(e: JsonElement?) {
            when (e) {
                is JsonObject -> {
                    e["musicResponsiveListItemRenderer"]?.obj()?.let { out.add(it) }
                    e.values.forEach { walk(it) }
                }
                is JsonArray -> e.forEach { walk(it) }
                else -> {}
            }
        }
        walk(node)
        return out
    }

    private fun itemFlexTexts(item: JsonObject): List<String> {
        val cols = item.jj("flexColumns")?.arr() ?: return emptyList()
        return cols.flatMap { col ->
            col.obj()?.jj("musicResponsiveListItemFlexColumnRenderer")?.obj()
                ?.jj("text")?.obj()?.jj("runs")?.arr()
                ?.mapNotNull { it.obj()?.jj("text")?.str() } ?: emptyList()
        }
    }

    private fun itemNavBrowseId(item: JsonObject): String? =
        item.path("navigationEndpoint", "browseEndpoint", "browseId")?.str()

    fun parseArtistItems(resp: JsonObject): List<ArtistInfo> =
        collectListItems(resp).mapNotNull { item ->
            val nav = itemNavBrowseId(item) ?: return@mapNotNull null
            if (!nav.startsWith("UC")) return@mapNotNull null
            val texts = itemFlexTexts(item)
            val name = texts.firstOrNull() ?: return@mapNotNull null
            ArtistInfo(id = nav, name = name, thumbnailUrl = JsonX.thumbnailUrlOf(item), songCountText = texts.getOrNull(3))
        }

    fun parsePlaylistItems(resp: JsonObject): List<PlaylistInfo> =
        collectListItems(resp).mapNotNull { item ->
            val nav = itemNavBrowseId(item) ?: return@mapNotNull null
            if (!nav.startsWith("VL") && !nav.startsWith("PL") && !nav.startsWith("OLAK")) return@mapNotNull null
            val texts = itemFlexTexts(item)
            val title = texts.firstOrNull() ?: return@mapNotNull null
            val count = Regex("\\d+").find(texts.getOrNull(3) ?: "")?.value?.toIntOrNull() ?: 0
            PlaylistInfo(
                id = nav, title = title,
                author = texts.getOrNull(1)?.trim(' ', '•'),
                thumbnailUrl = JsonX.thumbnailUrlOf(item), songCount = count,
                source = Source.YOUTUBE
            )
        }

    fun parseAlbumItems(resp: JsonObject): List<AlbumInfo> =
        collectListItems(resp).mapNotNull { item ->
            val nav = itemNavBrowseId(item) ?: return@mapNotNull null
            if (!nav.startsWith("MPRE") && !nav.startsWith("OLAK")) return@mapNotNull null
            val texts = itemFlexTexts(item)
            val title = texts.firstOrNull() ?: return@mapNotNull null
            val year = Regex("\\b(19|20)\\d{2}\\b").find(texts.joinToString(" "))?.value?.toIntOrNull()
            AlbumInfo(id = nav, title = title, year = year, thumbnailUrl = JsonX.thumbnailUrlOf(item))
        }

    override suspend fun searchArtists(query: String, page: Int): List<ArtistInfo> {
        ensureReady()
        val first = search(query)
        val chip = searchChips(first).firstOrNull { it.first in setOf("Artists", "艺人", "Artist") }
        if (chip != null) {
            val parsed = parseArtistItems(search(query, params = chip.second))
            if (parsed.isNotEmpty()) return parsed
        }
        return parseSearch(first).songs
            .flatMap { it.artists }
            .filter { !it.id.isNullOrBlank() }
            .distinctBy { it.id }
            .map { ArtistInfo(id = it.id!!, name = it.name) }
    }

    override suspend fun searchPlaylists(query: String, page: Int): List<PlaylistInfo> {
        ensureReady()
        val first = search(query)
        val chips = searchChips(first).filter {
            it.first.contains("playlist", ignoreCase = true) || it.first in setOf("歌单", "播放列表")
        }
        val out = mutableListOf<PlaylistInfo>()
        for (chip in chips) out.addAll(parsePlaylistItems(search(query, params = chip.second)))
        if (out.isEmpty()) out.addAll(parsePlaylistItems(first))
        return out.distinctBy { it.id }
    }

    override suspend fun searchAlbums(query: String, page: Int): List<AlbumInfo> {
        ensureReady()
        val first = search(query)
        val chip = searchChips(first).firstOrNull { it.first in setOf("Albums", "专辑", "Album") }
        if (chip != null) {
            val parsed = parseAlbumItems(search(query, params = chip.second))
            if (parsed.isNotEmpty()) return parsed
        }
        return parseAlbumItems(first)
    }

    // ---------- parsing ----------

    private fun runsText(node: JsonElement?): String? =
        node?.path("runs")?.arr()?.mapNotNull { it.obj()?.jj("text")?.str() }?.joinToString("")?.takeIf { it.isNotBlank() }

    private fun flexColumnRenderer(renderer: JsonObject, col: Int): JsonObject? {
        val cols = renderer.jj("flexColumns")?.arr() ?: return null
        val colObj = cols.getOrNull(col)?.obj() ?: return null
        return colObj.jj("musicResponsiveListItemFlexColumnRenderer")?.obj()
    }

    private fun flexRuns(renderer: JsonObject, col: Int): JsonArray? {
        val colRenderer = flexColumnRenderer(renderer, col) ?: return null
        // Real responses nest runs under "text"; older fixtures put them at top level.
        return colRenderer.jj("runs")?.arr() ?: colRenderer.jj("text")?.obj()?.jj("runs")?.arr()
    }

    private fun flexText(renderer: JsonObject, col: Int): String? {
        val runs = flexRuns(renderer, col) ?: return null
        return runs.mapNotNull { it.obj()?.jj("text")?.str() }.joinToString("").takeIf { it.isNotBlank() }
    }

    private fun browseEndpointId(node: JsonElement?): Pair<String?, String?> {
        // returns (browseId, params) from a navigationEndpoint
        val nav = node?.obj()?.jj("navigationEndpoint")?.obj() ?: return null to null
        val browse = nav.jj("browseEndpoint")?.obj() ?: return null to null
        return browse.jj("browseId")?.str() to browse.jj("params")?.str()
    }

    private fun watchVideoId(node: JsonElement?): String? {
        val obj = node?.obj() ?: return null
        obj.jj("navigationEndpoint")?.obj()?.jj("watchEndpoint")?.obj()?.jj("videoId")?.str()?.let { return it }
        // Search result items carry the watch endpoint on the title run (flexColumns[0]).
        val titleRuns = flexRuns(obj, 0)
        titleRuns?.forEach { run ->
            run.obj()?.jj("navigationEndpoint")?.obj()?.jj("watchEndpoint")?.obj()?.jj("videoId")?.str()?.let { return it }
        }
        // Thumbnail overlay play button fallback.
        obj.jj("overlay")?.obj()?.jj("musicItemThumbnailOverlayRenderer")?.obj()
            ?.jj("content")?.obj()?.jj("musicPlayButtonRenderer")?.obj()
            ?.jj("playNavigationEndpoint")?.obj()?.jj("watchEndpoint")?.obj()?.jj("videoId")?.str()?.let { return it }
        return null
    }

    fun parseSongItem(renderer: JsonObject): SongItem? {
        val videoId = watchVideoId(renderer) ?: return null
        val title = flexText(renderer, 0) ?: return null
        val bylineRuns = flexRuns(renderer, 1)
        val artists = mutableListOf<ArtistRef>()
        var albumTitle: String? = null
        var albumId: String? = null
        var releaseYear = 0
        var duration = -1L
        var explicit = false
        bylineRuns?.forEach { run ->
            val text = run.obj()?.jj("text")?.str() ?: return@forEach
            val (browseId, _) = browseEndpointId(run)
            when {
                browseId.isNullOrBlank() -> {
                    if (text.contains('•') || text == " • ") {
                        val parts = text.split('•').map { it.trim() }.filter { it.isNotBlank() }
                        if (parts.size >= 2 && duration < 0) {
                            parseDurationText(parts.lastOrNull())?.takeIf { it > 0 }?.let { duration = it }
                        }
                    } else if (text.matches(Regex("^(19|20)\\d{2}$"))) {
                        releaseYear = text.toInt()
                    } else {
                        albumTitle = text
                    }
                }
                browseId.startsWith("MPRE") || browseId.startsWith("OLAK") -> {
                    albumId = browseId; albumTitle = text
                }
                browseId.startsWith("UC") || browseId.startsWith("UCo") -> artists.add(ArtistRef(browseId, text))
                else -> artists.add(ArtistRef(browseId, text))
            }
        }
        // duration is usually last byline segment like "3:24"
        bylineRuns?.lastOrNull()?.obj()?.jj("text")?.str()?.let {
            parseDurationText(it)?.takeIf { d -> d > 0 }?.let { duration = it }
        }
        val badges = renderer.path("badges")?.arr()
        badges?.forEach { badge ->
            if (badge.path("musicInlineBadgeRenderer", "icon", "iconType")?.str() == "EXPLICIT") explicit = true
        }
        val thumb = JsonX.thumbnailUrlOf(renderer)
        return SongItem(
            id = videoId, title = title, duration = duration,
            artists = artists, album = albumId?.let { AlbumRef(it, albumTitle) }
                ?: albumTitle?.takeIf { it.isNotBlank() }?.let { AlbumRef(null, it) },
            albumArtist = if (albumTitle != null) artists.joinToString(", ") { it.name }.ifBlank { null } else null,
            releaseYear = releaseYear,

            thumbnailUrl = thumb, explicit = explicit
        )
    }

    private fun collectSongs(node: JsonElement?, out: MutableList<SongItem>, cont: MutableState<String?>) {
        when (node) {
            is JsonObject -> {
                node["musicResponsiveListItemRenderer"]?.obj()?.let { r ->
                    parseSongItem(r)?.let { out.add(it) }
                }
                node["playlistPanelVideoRenderer"]?.obj()?.let { r ->
                    val vid = r.jj("videoId")?.str()
                    val title = r.path("title", "runs")?.arr()?.mapNotNull { it.obj()?.jj("text")?.str() }?.joinToString("")
                    val durText = r.path("lengthText", "runs")?.arr()?.mapNotNull { it.obj()?.jj("text")?.str() }?.joinToString("")
                    val length = r.path("lengthText", "simpleText")?.str() ?: durText
                    if (vid != null && title != null) {
                        val artistText = r.path("shortBylineText", "runs")?.arr()?.mapNotNull { it.obj()?.jj("text")?.str() }?.joinToString("")
                        out.add(
                            SongItem(
                                id = vid, title = title,
                                duration = parseDurationText(length),
                                artists = artistRefsFrom(artistText?.trim(' ', '•')),
                                thumbnailUrl = JsonX.thumbnailUrlOf(r)
                            )
                        )
                    }
                }
                node["musicTwoRowItemRenderer"]?.obj()?.let { r ->
                    val vid = watchVideoId(r)
                    val title = runsText(r.jj("title"))
                    val subRuns = r.jj("subtitle")?.obj()?.get("runs")?.arr()
                    val subText = subRuns?.mapNotNull { it.obj()?.jj("text")?.str() }?.joinToString("") ?: ""
                    if (vid != null && title != null) {
                        val parts = subText.split('•').map { it.trim() }.filter { it.isNotBlank() }
                        val dur = parts.lastOrNull()?.let { parseDurationText(it).takeIf { d -> d > 0 } }
                        out.add(
                            SongItem(
                                id = vid, title = title,
                                duration = dur ?: -1L,
                                artists = artistRefsFrom(parts.firstOrNull()),
                                thumbnailUrl = JsonX.thumbnailUrlOf(r)
                            )
                        )
                    }
                }
                node["continuationItemRenderer"]?.obj()?.jj("continuationEndpoint")?.obj()?.jj("continuationCommand")?.obj()?.jj("token")?.str()?.let {
                    cont.value = it
                }
                node.values.forEach { collectSongs(it, out, cont) }
            }
            is JsonArray -> node.forEach { collectSongs(it, out, cont) }
            else -> {}
        }
    }

    private class MutableState<T>(var value: T)

    private fun collectPlaylistCards(node: JsonElement?, out: MutableList<PlaylistInfo>, seen: MutableSet<String>) {
        when (node) {
            is JsonObject -> {
                node["musicTwoRowItemRenderer"]?.obj()?.let { r ->
                    val browseId = r.path("navigationEndpoint", "browseEndpoint", "browseId")?.str()
                    val title = runsText(r.jj("title"))
                    if (browseId != null && title != null && seen.add(browseId) &&
                        (browseId.startsWith("VL") || browseId.startsWith("MPRE") || browseId.startsWith("OLAK"))
                    ) {
                        val subText = r.jj("subtitle")?.obj()?.get("runs")?.arr()
                            ?.mapNotNull { it.obj()?.jj("text")?.str() }?.joinToString("") ?: ""
                        out.add(
                            PlaylistInfo(
                                id = browseId, title = title,
                                author = subText.takeIf { it.isNotBlank() },
                                thumbnailUrl = JsonX.thumbnailUrlOf(r),
                                source = Source.YOUTUBE
                            )
                        )
                    }
                }
                node.values.forEach { collectPlaylistCards(it, out, seen) }
            }
            is JsonArray -> node.forEach { collectPlaylistCards(it, out, seen) }
            else -> {}
        }
    }

    fun parseBrowsePage(resp: JsonObject): BrowsePage {
        val songs = mutableListOf<SongItem>()
        val cont = MutableState<String?>(null)
        collectSongs(resp, songs, cont)
        val playlists = mutableListOf<PlaylistInfo>()
        collectPlaylistCards(resp, playlists, mutableSetOf())
        // album header
        val header = resp.path("header", "musicDetailHeaderRenderer")?.obj()
        val album = header?.let {
            val title = runsText(it.jj("title")) ?: return@let null
            val subtitleRuns = it.path("subtitle", "runs")?.arr()
            val subtitleText = subtitleRuns?.mapNotNull { r -> r.obj()?.jj("text")?.str() }?.joinToString("") ?: ""
            val year = Regex("\\b(19|20)\\d{2}\\b").find(subtitleText)?.value?.toIntOrNull()
            AlbumInfo(
                id = "",
                title = title,
                year = year,
                thumbnailUrl = JsonX.thumbnailUrlOf(it),
                description = runsText(it.jj("description")),
                songCount = songs.size,
                duration = songs.sumOf { s -> if (s.duration > 0) s.duration else 0 }
            )
        }
        return BrowsePage(header = album, songs = songs, playlists = playlists, continuation = cont.value)
    }

    fun parsePlaylistPage(resp: JsonObject, playlistId: String): PlaylistPage {
        val songs = mutableListOf<SongItem>()
        val cont = MutableState<String?>(null)
        collectSongs(resp, songs, cont)
        val header = resp.path("header", "musicResponsiveHeaderRenderer")?.obj()
            ?: resp.path("header")?.obj()
        val title = header?.let { runsText(it.jj("title")) } ?: "Playlist"
        val info = PlaylistInfo(
            id = playlistId,
            title = title,
            thumbnailUrl = header?.let { JsonX.thumbnailUrlOf(it) },
            songCount = songs.size,
            source = Source.YOUTUBE
        )
        return PlaylistPage(info, songs, cont.value)
    }

    fun parseArtistPage(resp: JsonObject, artistId: String): ArtistPage {
        val songs = mutableListOf<SongItem>()
        val cont = MutableState<String?>(null)
        collectSongs(resp, songs, cont)
        val header = resp.path("header", "musicImmersiveHeaderRenderer")?.obj()
            ?: resp.path("header", "musicVisualHeaderRenderer")?.obj()
            ?: resp.path("c4TabbedHeaderRenderer")?.obj()
        val name = header?.let { runsText(it.jj("title")) } ?: "Artist"
        val artist = ArtistInfo(
            id = artistId, name = name,
            thumbnailUrl = header?.let { JsonX.thumbnailUrlOf(it) },
            description = header?.let { runsText(it.jj("description")) }
        )
        return ArtistPage(artist, songs, emptyList(), emptyList(), cont.value)
    }

    fun parseSearch(resp: JsonObject): SearchResults {
        val songs = mutableListOf<SongItem>()
        val cont = MutableState<String?>(null)
        collectSongs(resp, songs, cont)
        return SearchResults(songs = songs, continuation = cont.value)
    }

    fun parsePlayer(resp: JsonObject): List<StreamFormat> {
        val formats = mutableListOf<StreamFormat>()
        val adaptive = resp.path("streamingData", "adaptiveFormats")?.arr() ?: return formats
        val loudness = resp.path("playerConfig", "audioConfig", "loudnessDb")?.dbl()
        for (f in adaptive) {
            val o = f.obj() ?: continue
            val url = o.jj("url")?.str() ?: continue
            val mime = o.jj("mimeType")?.str() ?: continue
            if (!mime.startsWith("audio")) continue
            formats.add(
                StreamFormat(
                    itag = o.jj("itag")?.lng()?.toInt() ?: -1,
                    url = url,
                    mimeType = mime,
                    codecs = o.jj("codecs")?.str() ?: "",
                    bitrate = o.jj("bitrate")?.lng()?.toInt() ?: 0,
                    contentLength = o.jj("contentLength")?.lng() ?: o.jj("contentLength")?.str()?.toLongOrNull() ?: -1,
                    loudnessDb = loudness
                )
            )
        }
        return formats.sortedByDescending { it.bitrate }
    }

    fun parseNextQueue(resp: JsonObject): List<SongItem> {
        val songs = mutableListOf<SongItem>()
        val cont = MutableState<String?>(null)
        collectSongs(resp, songs, cont)
        return songs
    }
}

private fun JsonObject.toMutableJsonObject(): MutableMap<String, JsonElement> =
    this.toMutableMap()
