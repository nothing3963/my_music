package com.github.nothing3963.music.network

import com.github.nothing3963.music.models.AlbumRef
import com.github.nothing3963.music.models.ArtistRef
import com.github.nothing3963.music.models.ArtistSongsPage
import com.github.nothing3963.music.models.PlaylistInfo
import com.github.nothing3963.music.models.SongItem
import com.github.nothing3963.music.models.Source
import com.github.nothing3963.music.network.JsonX.arr
import com.github.nothing3963.music.network.JsonX.jj
import com.github.nothing3963.music.network.JsonX.lng
import com.github.nothing3963.music.network.JsonX.obj
import com.github.nothing3963.music.network.JsonX.path
import com.github.nothing3963.music.network.JsonX.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Headers.Companion.toHeaders
import timber.log.Timber
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Kuwo client: search, ranking, playlist and play-url endpoints of the
 * Kuwo web/mobi APIs. Play-url parameters are DES-encrypted
 * (see [KuwoCrypto]).
 */
class KuwoClient(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()
) : SongSource {
    /** Whether the Bodian signed-audioUrl fallback may run in the play-url
     *  chain. Defaults to on ([StreamResolver.kuwoUseBodian]); injected by
     *  SourceClients wiring so the client itself stays Android-free. */
    @Volatile var useBodian: () -> Boolean = { true }

    // Dedicated OkHttp client for the legacy mobi gateway: trust-all SSLContext("SSL")
    // socket factory + accept-all hostname verifier. Restricted to HTTP/1.1 + TLS 1.2,
    // matching the legacy mobi gateway expectations.
    private val mobiHttp: OkHttpClient by lazy {
        val trustManager = object : javax.net.ssl.X509TrustManager {
            override fun checkClientTrusted(chain: Array<out java.security.cert.X509Certificate>?, authType: String?) {}
            override fun checkServerTrusted(chain: Array<out java.security.cert.X509Certificate>?, authType: String?) {}
            override fun getAcceptedIssuers(): Array<java.security.cert.X509Certificate> = arrayOf()
        }
        val sslContext = javax.net.ssl.SSLContext.getInstance("SSL")
        sslContext.init(null, arrayOf(trustManager), java.security.SecureRandom())
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .sslSocketFactory(sslContext.socketFactory, trustManager)
            .hostnameVerifier { _, _ -> true }
            .connectionSpecs(
                listOf(
                    okhttp3.ConnectionSpec.Builder(okhttp3.ConnectionSpec.MODERN_TLS)
                        .tlsVersions(okhttp3.TlsVersion.TLS_1_2)
                        .build()
                )
            )
            .protocols(listOf(okhttp3.Protocol.HTTP_1_1))
            .build()
    }
    enum class AudioQuality(val br: String, val format: String, val display: String) {
        STANDARD("48", "mp3", "128kbps MP3"),
        HIGH("320", "mp3", "320kbps MP3"),
        SUPER("2000", "flac", "FLAC");

        companion object {
            fun fromName(name: String?): AudioQuality =
                entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: HIGH
        }
    }

    private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

    override val source: Source = Source.KUWO
    override val capabilities: Set<Capability> = setOf(
        Capability.SONGS, Capability.ARTISTS, Capability.PLAYLISTS, Capability.PLAY_URL,
        Capability.SUGGESTIONS, Capability.HOT_WORDS, Capability.RECOMMENDED,
        Capability.RANKINGS, Capability.CATEGORIES, Capability.LYRICS
    )

    override val session: SourceSession get() = kuwoSession

    // SongSource delegations to the Kuwo-specific primitives below.
    override suspend fun searchSongs(query: String, page: Int, continuation: String?): Pair<List<SongItem>, String?> =
        search(query, page) to null

    override suspend fun artistSongs(id: String?, name: String, page: Int): List<SongItem> =
        getArtistSongs(id ?: "", name, page).songs

    override suspend fun artistSongsPage(id: String?, name: String, page: Int, continuation: String?, nameHint: String?): ArtistSongsPage {
        val aid = id ?: return ArtistSongsPage()
        return getArtistSongs(aid, nameHint ?: name, page)
    }

    override suspend fun playlistDetail(id: String, name: String): Pair<PlaylistInfo?, List<SongItem>> {
        val (info, songs) = getPlaylistDetail(id)
        return info to songs
    }

    override suspend fun playUrl(id: String, quality: String?): String? =
        getSongPlayUrl(id, AudioQuality.fromName(quality))
    override suspend fun lyrics(item: SongItem): ParsedLyrics? {
        val artist = item.artists.joinToString(", ") { it.name }.ifBlank { item.artistText ?: "" }
        return LyricsClient(http).fetch(item.title, artist, if (item.duration > 0) item.duration else -1L, true, true)
    }

    override suspend fun suggestions(query: String): List<String> = getSearchKeyWords(query)
    override suspend fun hotWords(): List<String> = getHotSearchWords()
    override suspend fun recommendedPlaylists(page: Int, order: String): List<PlaylistInfo> =
        getRecommendedPlaylists(page, 99, order)
    override suspend fun rankingList(): List<PlaylistInfo> = getRankingList()
    override suspend fun rankingSongs(id: String): List<SongItem> = getRankingSongs(id)
    override suspend fun tagGroups(): List<com.github.nothing3963.music.models.KuwoTagGroup> = getTagGroups()
    override suspend fun categoryPlaylists(tagId: String, page: Int, size: Int): List<PlaylistInfo> =
        getCategoryPlaylists(tagId, page, size)

    // wapi/mobilist/kbang requests send only this UA (no Referer/Cookie).
    private val webHeaders = mapOf(
        "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/91.0.4472.124 Safari/537.36",
        "Referer" to ""
    )

    private suspend fun getText(url: String, headers: Map<String, String> = emptyMap(), client: OkHttpClient = http): String =
        withContext(Dispatchers.IO) {
            val rb = Request.Builder().url(url)
            if (!headers.containsKey("User-Agent")) rb.header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/96.0.4664.110 Safari/537.36")
            if (!headers.containsKey("Referer")) rb.header("Referer", "https://www.kuwo.cn/")
            val userCookie = session.current()
            if (userCookie != null && !headers.containsKey("Cookie") && url.contains("kuwo.cn")) {
                rb.header("Cookie", userCookie)
            }
            headers.forEach { (k, v) -> if (v.isNotEmpty()) rb.header(k, v) }
            try {
                client.newCall(rb.build()).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        Timber.w("kuwo GET %s -> HTTP %s: %s", url, resp.code, body.take(200))
                        throw IllegalStateException("HTTP ${resp.code}: $url")
                    }
                    body
                }
            } catch (e: Exception) {
                Timber.w(e, "kuwo GET failed: %s", url)
                throw e
            }
        }

    private fun parseJson(text: String): JsonElement = json.parseToJsonElement(text.trim())

    // ---------- generic song parsing (abslist / musiclist / ranking items) ----------

    private fun JsonObject.s(vararg keys: String): String? {
        for (k in keys) {
            val v = jj(k)?.str()
            if (!v.isNullOrBlank()) return v
        }
        return null
    }

    private fun JsonObject.l(vararg keys: String): Long? =
        keys.firstNotNullOfOrNull { jj(it)?.lng() ?: jj(it)?.str()?.toLongOrNull() }

    internal fun parseKuwoSong(o: JsonObject): SongItem? {
        val rid = o.s("rid", "DC_TARGETID", "musicRid", "MUSICRID", "musicrid", "id")?.removePrefix("MUSIC_") ?: return null
        if (rid.isBlank()) return null
        val title = o.s("name", "NAME", "FSONGNAME", "SONGNAME", "songName", "title") ?: return null
        val artist = o.s("artist", "ARTIST", "AARTIST", "singer")
        val artistId = o.s("artistid", "ARTISTID", "artistId")
        val album = o.s("album", "ALBUM", "albumName")
        val albumId = o.s("albumid", "ALBUMID", "albumId")
        var duration = o.l("duration", "DURATION", "songTimeMinutes", "timeLength")
        // songTimeMinutes may be "mm:ss"
        val durText = o.s("songTimeMinutes", "durationText")
        if (duration == null && durText != null) duration = parseDurationText(durText).takeIf { it > 0 }
        if (duration != null && durText != null && durText.contains(':')) {
            parseDurationText(durText).takeIf { it > 0 }?.let { duration = it }
        }
        val imgRaw = o.s("hts_MVPIC", "MVPIC", "img", "pic", "albumPic", "cover", "web_albumpic_short")
        val thumb = when {
            imgRaw.isNullOrBlank() -> null
            imgRaw.startsWith("http") -> imgRaw
            imgRaw.contains('/') -> "https://img2.kuwo.cn/star/albumcover/" + imgRaw.replaceFirst(Regex("^\\d+/"), "500/")
            else -> null
        }
        val releaseYear = (o.l("year", "YEAR") ?: o.s("year", "YEAR")?.toLongOrNull())
            ?.toInt()?.takeIf { it in 1900..2100 } ?: 0
        val albumArtist = o.s("AARTIST", "albumArtist")?.takeIf { it.isNotBlank() && it != "<unknown>" }
        val track = (o.l("TRACK", "track", "trackNo") ?: 0L).toInt()
        return SongItem(
            id = rid,
            title = title,
            duration = duration ?: -1L,
            artists = com.github.nothing3963.music.db.splitArtistNames(artist).let { names ->
                names.map { ArtistRef(if (names.size == 1) artistId else null, it) }
            },
            album = albumId?.let { AlbumRef(it, album) } ?: album?.let { AlbumRef(null, it) },
            thumbnailUrl = thumb,
            source = Source.KUWO,
            artistText = com.github.nothing3963.music.db.normalizeArtistText(artist),
            trackNumber = track,
            albumArtist = albumArtist,
            releaseYear = releaseYear
        )
    }

    internal fun findSongArray(root: JsonElement?): JsonArray? {
        var found: JsonArray? = null
        fun walk(e: JsonElement?) {
            if (found != null) return
            when (e) {
                is JsonObject -> {
                    for (key in listOf("abslist", "musiclist", "musicList", "list", "data", "songs")) {
                        val v = e.jj(key) ?: continue
                        if (v is JsonArray && v.firstOrNull()?.obj()?.let { parseKuwoSong(it) != null } == true) {
                            found = v; return
                        }
                    }
                    for (v in e.values) walk(v)
                }
                is JsonArray -> e.forEach { walk(it) }
                else -> {}
            }
        }
        walk(root)
        return found
    }

    internal fun songsFrom(root: JsonElement?): List<SongItem> {
        val arr = findSongArray(root) ?: return emptyList()
        return arr.mapNotNull { it.obj()?.let { o -> parseKuwoSong(o) } }
    }

    // ---------- search ----------

    suspend fun search(query: String, page: Int = 0): List<SongItem> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val headers = searchHeaders()
        val url1 = "https://www.kuwo.cn/search/searchMusicBykeyWord?vipver=1&client=kt&ft=music&cluster=0&strategy=2012&encoding=utf8&rformat=json&mobi=1&issubtitle=1&show_copyright_off=1&pn=$page&rn=20&all=$encoded"
        val url2 = "https://www.kuwo.cn/api/www/search/searchMusicBykeyWord?key=$encoded&pn=${page + 1}&rn=20&httpsStatus=1"
        for (url in listOf(url1, url2)) {
            try {
                val songs = songsFrom(parseJson(getText(url, headers)))
                if (songs.isNotEmpty()) return songs
            } catch (e: Exception) {
                Timber.w(e, "Kuwo search failed for $url")
            }
        }
        return emptyList()
    }


    private fun searchHeaders() = mapOf(
        "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/96.0.4664.110 Safari/537.36",
        "Referer" to "https://www.kuwo.cn/",
        "Cookie" to "kw_token=RWQBXNPIE1K",
        "csrf" to "RWQBXNPIE1K"
    )

    private suspend fun legacySearchText(ft: String, query: String, page: Int): String {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = "https://www.kuwo.cn/search/searchMusicBykeyWord?vipver=1&client=kt&ft=$ft&cluster=0&strategy=2012&encoding=utf8&rformat=json&mobi=1&issubtitle=1&show_copyright_off=1&pn=$page&rn=20&all=$encoded"
        return getText(url, searchHeaders())
    }

    override suspend fun searchArtists(query: String, page: Int): List<com.github.nothing3963.music.models.ArtistInfo> {
        val root = parseJson(legacySearchText("artist", query, page)).obj() ?: return emptyList()
        val arr = root.jj("abslist")?.arr() ?: return emptyList()
        return arr.mapNotNull { it.obj() }.mapNotNull { o ->
            val id = o.s("ARTISTID", "DC_TARGETID", "artistid") ?: return@mapNotNull null
            val name = o.s("ARTIST", "name") ?: return@mapNotNull null
            val pic = o.s("PICPATH", "pic", "img")
            val thumb = when {
                pic.isNullOrBlank() -> null
                pic.startsWith("http") -> pic
                // Legacy r.s returns a relative PICPATH like "240/s4s56/58/291211030.jpg".
                // The old img2.kwcdn.kuwo.cn/star/artistpic host is dead; the live CDN is
                // star.kuwo.cn/star/starheads (the same path the signed artist search returns).
                pic.contains('/') -> "https://star.kuwo.cn/star/starheads/" + pic.replaceFirst(Regex("^\\d+/"), "120/")
                else -> null
            }
            val songNum = o.s("SONGNUM")?.toIntOrNull() ?: o.l("SONGNUM")?.toInt()
            com.github.nothing3963.music.models.ArtistInfo(
                id = id, name = name, thumbnailUrl = thumb,
                description = o.s("desc"),
                songCountText = songNum?.let { "${it}首歌曲" },
                songCount = songNum
            )
        }
    }

    override suspend fun searchPlaylists(query: String, page: Int): List<PlaylistInfo> {
        val root = parseJson(legacySearchText("playlist", query, page)).obj() ?: return emptyList()
        val arr = root.jj("abslist")?.arr() ?: return emptyList()
        return arr.mapNotNull { it.obj() }.mapNotNull { o ->
            val id = o.s("playlistid", "DC_TARGETID", "id") ?: return@mapNotNull null
            val name = o.s("name", "title") ?: return@mapNotNull null
            PlaylistInfo(
                id = id, title = name, author = o.s("nickname"),
                thumbnailUrl = o.s("hts_pic", "pic", "img"),
                playCount = o.l("playcnt", "listencnt") ?: 0L
            )
        }
    }

    /**
     * Kuwo artist songs. The native `/api/www/artist/artistMusic` endpoint needs a fresh
     * homepage `Hm_Iuvt*` cookie and the derived `Secret` header (same signing as the web
     * player). It returns the artist's real total and a 20-song page per `pn`.
     * Falls back to the legacy `r.s` search API when the signed call fails; that one's
     * `TOTAL` counts keyword hits rather than the artist's songs, so the total is unknown.
     */
    suspend fun getArtistSongs(artistId: String, artistName: String, page: Int = 0): ArtistSongsPage {
        signedArtistSongs(artistId, page)?.let { return it }
        val enc = URLEncoder.encode(artistName, "UTF-8")
        val url = "https://search.kuwo.cn/r.s?all=$enc&ft=music&pn=$page&rn=$ARTIST_PAGE_SIZE&vipver=1" +
            "&encoding=utf8&rformat=json&mobi=1&show_copyright_off=1&newver=1"
        val raw = try {
            songsFrom(parseJson(getText(url, searchHeaders())))
        } catch (e: Exception) {
            Timber.w(e, "kuwo artist songs search failed name=%s", artistName)
            emptyList()
        }
        val byId = raw.filter { s -> s.artists.any { it.id == artistId } }
        val songs = byId.ifEmpty { raw }
        return ArtistSongsPage(
            songs = songs,
            continuation = if (raw.size >= ARTIST_PAGE_SIZE && songs.isNotEmpty()) "more" else null,
            total = null
        )
    }

    /** Signed native artist song list; returns null on any failure so the caller can fall back. */
    private suspend fun signedArtistSongs(artistId: String, page: Int): ArtistSongsPage? {
        return try {
            val cred = cachedArtistSecret() ?: return null
            val reqId = java.util.UUID.randomUUID().toString()
            val url = "https://www.kuwo.cn/api/www/artist/artistMusic?artistid=$artistId" +
                "&pn=${page + 1}&rn=$ARTIST_PAGE_SIZE&httpsStatus=1&reqId=$reqId&plat=web_www&from="
            val text = getText(
                url,
                mapOf(
                    "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; WOW64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/91.0.4472.77 Safari/537.36",
                    "Referer" to "https://www.kuwo.cn/",
                    "Accept" to "application/json, text/plain, */*",
                    "Cookie" to cred.first,
                    "Secret" to cred.second,
                    "csrf" to cred.first.substringAfter('=', ""),
                    "reqId" to reqId
                )
            )
            val root = parseJson(text).obj() ?: return null
            val data = root.jj("data")?.obj() ?: return null
            val arr = data.jj("list")?.arr() ?: return null
            val songs = arr.mapNotNull { it.obj()?.let { o -> parseKuwoSong(o) } }
            if ((root.l("code") ?: 0L) != 200L || songs.isEmpty()) {
                NetLog.log("kuwo artistSongs signed bad response artist=$artistId page=$page code=${root.l("code")} songs=${songs.size} head=${text.take(160)}")
                return null
            }
            val total = data.l("total")?.toInt()?.takeIf { it > 0 }
            val more = if (total != null) total > (page + 1) * ARTIST_PAGE_SIZE else songs.size >= ARTIST_PAGE_SIZE
            NetLog.log("kuwo artistSongs signed artist=$artistId page=$page songs=${songs.size} total=$total")
            ArtistSongsPage(
                songs = songs,
                continuation = if (more && songs.isNotEmpty()) "more" else null,
                total = total
            )
        } catch (e: Exception) {
            NetLog.log("kuwo artistSongs signed EXC artist=$artistId page=$page ${e.javaClass.simpleName}: ${e.message}")
            Timber.w(e, "kuwo signed artist songs failed")
            null
        }
    }

    @Volatile
    private var artistSecretCache: Triple<String, String, Long>? = null

    /**
     * The homepage `Hm_Iuvt` cookie + derived `Secret` are short-lived (tens of minutes), so
     * keep them for a few minutes to avoid a homepage round-trip on every page of a paged fetch.
     */
    private suspend fun cachedArtistSecret(): Pair<String, String>? {
        val now = System.currentTimeMillis()
        artistSecretCache?.let { (cookie, secret, at) ->
            if (now - at < 10 * 60_000L) return cookie to secret
        }
        val cred = freshKuwoSecret() ?: return null
        artistSecretCache = Triple(cred.first, cred.second, now)
        return cred
    }

    suspend fun getHotSearchWords(): List<String> {
        return try {
            val text = getText(
                "https://www.kuwo.cn/openapi/v1/www/search/searchKey?key=&httpsStatus=1",
                searchHeaders()
            )
            val root = parseJson(text).obj() ?: return emptyList()
            root.jj("data")?.arr()?.mapNotNull { it.str() }?.filter { it.isNotBlank() } ?: emptyList()
        } catch (e: Exception) {
            Timber.w(e, "kuwo hot words failed")
            emptyList()
        }
    }

    suspend fun getSearchKeyWords(query: String): List<String> {
        return try {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val text = getText(
                "https://www.kuwo.cn/openapi/v1/www/search/searchKey?key=$encoded&httpsStatus=1",
                searchHeaders()
            )
            val root = parseJson(text).obj() ?: return emptyList()
            root.jj("data")?.arr()?.mapNotNull { it.str() }
                ?.mapNotNull { s -> s.substringAfter("RELWORD=", "").substringBefore("\r").substringBefore("\n").trim().takeIf { it.isNotBlank() } }
                ?: emptyList()
        } catch (e: Exception) {
            Timber.w(e, "kuwo searchKey failed")
            emptyList()
        }
    }

    suspend fun getTagGroups(): List<com.github.nothing3963.music.models.KuwoTagGroup> {
        val text = getText("https://wapi.kuwo.cn/api/pc/classify/playlist/getTagList", webHeaders)
        val root = parseJson(text).obj() ?: return emptyList()
        val arr = root.jj("data")?.arr() ?: return emptyList()
        return arr.mapNotNull { it.obj() }.mapNotNull { g ->
            val tagArr = g.jj("data")?.arr() ?: g.jj("child")?.arr() ?: return@mapNotNull null
            val tags = tagArr.mapNotNull { it.obj() }.mapNotNull { t ->
                val id = t.s("id") ?: return@mapNotNull null
                val name = t.s("name", "title") ?: return@mapNotNull null
                PlaylistInfo(id = id, title = name, thumbnailUrl = t.s("img", "pic"))
            }
            if (tags.isEmpty()) null
            else com.github.nothing3963.music.models.KuwoTagGroup(
                id = g.s("id") ?: "", name = g.s("name", "title") ?: "主题", tags = tags
            )
        }
    }

    // ---------- rankings / recommended playlists ----------

    private fun findNamedArray(root: JsonElement?, keys: List<String>): JsonArray? {
        var found: JsonArray? = null
        fun walk(e: JsonElement?) {
            if (found != null) return
            when (e) {
                is JsonObject -> {
                    for (k in keys) {
                        val v = e.jj(k)
                        if (v is JsonArray) { found = v; return }
                    }
                    for (v in e.values) walk(v)
                }
                is JsonArray -> e.forEach { walk(it) }
                else -> {}
            }
        }
        walk(root)
        return found
    }

    suspend fun getRankingList(): List<PlaylistInfo> {
        val text = try { getText("http://wapi.kuwo.cn/api/pc/bang/list", webHeaders) } catch (e: Exception) { getText("https://wapi.kuwo.cn/api/pc/bang/list", webHeaders) }
        val root = parseJson(text)
        val result = parseRankingList(root)
        Timber.w("kuwo bang/list rawLen=%d head=%s parsed=%d", text.length, text.take(250), result.size)
        return result
    }

    /**
     * Parses bang/list leaves. The usable chart id is `sourceid` (16, 93, ...):
     * ksong.s and bang musicList key on it, while the leaf `id` (489927, ...)
     * yields empty responses there (only some double as playlist ids).
     */
    internal fun parseRankingList(root: JsonElement?): List<PlaylistInfo> {
        val out = mutableListOf<PlaylistInfo>()
        fun collect(e: JsonElement?) {
            when (e) {
                is JsonObject -> {
                    val childArr = e.jj("child")?.arr()
                    val id = e.s("sourceid", "bangId", "id", "rid")
                    val name = e.s("name", "title", "bangName", "disname")
                    if (id != null && name != null && (childArr == null || childArr.isEmpty())) {
                        out.add(PlaylistInfo(id, name, thumbnailUrl = e.s("img", "pic", "pic2", "cover"), playCount = e.l("listen", "listencnt") ?: 0L))
                        return
                    }
                    e.values.forEach { collect(it) }
                }
                is JsonArray -> e.forEach { collect(it) }
                else -> {}
            }
        }
        collect(root)
        return out.distinctBy { it.id }
    }

    suspend fun getRankingSongs(bangId: String, page: Int = 0, size: Int = 100): List<SongItem> {
        // Ranking detail uses kbangserver ksong.s.
        val ranked = try {
            val text = getText("http://kbangserver.kuwo.cn/ksong.s?from=pc&type=bang&id=$bangId&pn=0&rn=1000", webHeaders)
            songsFrom(parseJson(text))
        } catch (e: Exception) {
            Timber.w(e, "ksong failed, fallback bang musicList")
            emptyList()
        }
        if (ranked.isNotEmpty()) {
            // ksong.s items carry no artwork field; backfill the missing
            // covers from bang musicList (same ranking, per-song pic) by id.
            val missingIds = ranked.filter { it.thumbnailUrl.isNullOrBlank() }.map { it.id }.toSet()
            if (missingIds.isEmpty()) return ranked
            val thumbs = rankingThumbsById(bangId, missingIds)
            if (thumbs.isEmpty()) return ranked
            return withThumbnails(ranked, thumbs)
        }
        try {
            val text = getText("http://wapi.kuwo.cn/api/www/bang/bang/musicList?bangId=$bangId&pn=${page.coerceAtLeast(1)}&rn=${size.coerceIn(1, 30)}", webHeaders)
            val songs = songsFrom(parseJson(text))
            if (songs.isNotEmpty()) return songs
        } catch (e: Exception) {
            Timber.w(e, "bang musicList failed, fallback mobilist")
        }
        return getPlaylistSongs(bangId)
    }

    /** Applies artwork URLs keyed by song id to the songs that lack one. */
    internal fun withThumbnails(songs: List<SongItem>, thumbsById: Map<String, String>): List<SongItem> =
        songs.map { s ->
            val thumb = thumbsById[s.id]
            if (!thumb.isNullOrBlank() && s.thumbnailUrl.isNullOrBlank()) s.copy(thumbnailUrl = thumb) else s
        }

    /** Pages through bang musicList (max 30 per page) collecting artwork URLs for [neededIds]. */
    private suspend fun rankingThumbsById(bangId: String, neededIds: Set<String>): Map<String, String> {
        val result = mutableMapOf<String, String>()
        var pn = 1
        while (result.size < neededIds.size) {
            val songs = try {
                val text = getText("http://wapi.kuwo.cn/api/www/bang/bang/musicList?bangId=$bangId&pn=$pn&rn=30", webHeaders)
                songsFrom(parseJson(text))
            } catch (e: Exception) {
                Timber.w(e, "bang musicList thumbs pn=$pn failed")
                break
            }
            if (songs.isEmpty()) break
            songs.forEach { s ->
                val thumb = s.thumbnailUrl
                if (!thumb.isNullOrBlank() && s.id in neededIds) result[s.id] = thumb
            }
            if (songs.size < 30) break
            pn++
        }
        return result
    }

    suspend fun getRecommendedPlaylists(page: Int = 1, size: Int = 99, order: String = "new"): List<PlaylistInfo> {
        val text = try { getText("http://wapi.kuwo.cn/api/pc/classify/playlist/getRcmPlayList?pn=$page&rn=$size&order=$order", webHeaders) } catch (e: Exception) { getText("https://wapi.kuwo.cn/api/pc/classify/playlist/getRcmPlayList?pn=$page&rn=$size&order=$order", webHeaders) }
        val root = parseJson(text)
        val arr = findNamedArray(root, listOf("data", "playList", "list")) ?: return emptyList()
        Timber.w("kuwo rcm rawLen=%d head=%s arrSize=%d", text.length, text.take(250), arr.size)
        return arr.mapNotNull { item ->
            val o = item.obj() ?: return@mapNotNull null
            val id = o.s("id", "pid") ?: return@mapNotNull null
            val name = o.s("name", "title") ?: return@mapNotNull null
            PlaylistInfo(id, name, o.s("uname", "author"), null, o.s("img", "pic", "cover"),
                (o.l("total", "songCount", "cnt") ?: 0L).toInt(), o.l("listencnt", "playcnt") ?: 0L)
        }
    }

    suspend fun getPlaylistDetail(pid: String): Pair<PlaylistInfo, List<SongItem>> {
        // playListInfo for header info, mobilist list.s (rn=1000) for full songs.
        var info: PlaylistInfo? = null
        var songsFromInfo: List<SongItem> = emptyList()
        try {
            val text = getText("http://wapi.kuwo.cn/api/www/playlist/playListInfo?pid=$pid&pn=1&rn=30", webHeaders)
            val root = parseJson(text)
            songsFromInfo = songsFrom(root)
            val data = root.path("data")?.obj()
            if (data != null) {
                info = PlaylistInfo(
                    id = pid,
                    title = data.s("name", "title") ?: "歌单",
                    author = data.s("uname", "userName", "author"),
                    thumbnailUrl = data.s("img", "img500", "pic"),
                    songCount = data.l("total")?.toInt() ?: songsFromInfo.size,
                    playCount = data.l("listencnt", "playcnt") ?: 0L
                )
            }
        } catch (e: Exception) {
            Timber.w(e, "playListInfo failed")
        }
        val songs = try { getPlaylistSongs(pid) } catch (e: Exception) { emptyList() }
        val finalSongs = songs.ifEmpty { songsFromInfo }
        val finalInfo = info ?: PlaylistInfo(
            pid, "歌单", songCount = finalSongs.size,
            thumbnailUrl = finalSongs.firstOrNull()?.thumbnailUrl
        )
        return finalInfo to finalSongs
    }

    suspend fun getPlaylistSongs(pid: String): List<SongItem> {
        val text = getText("https://mobilist.kuwo.cn/list.s?type=songlist&id=$pid&pn=0&rn=1000", webHeaders)
        return songsFrom(parseJson(text))
    }

    suspend fun getCategories(): List<PlaylistInfo> {
        // tag list: returns categories; treat each as playlist-info-like entry (id = tag id)
        return try {
            val text = getText("https://wapi.kuwo.cn/api/pc/classify/playlist/getTagList", webHeaders)
            val root = parseJson(text)
            val arr = findNamedArray(root, listOf("data", "list", "tagList")) ?: return emptyList()
            arr.mapNotNull { item ->
                val o = item.obj() ?: return@mapNotNull null
                val id = o.s("id") ?: return@mapNotNull null
                val name = o.s("name", "title") ?: return@mapNotNull null
                PlaylistInfo(id, name)
            }
        } catch (e: Exception) {
            Timber.w(e, "getCategories failed")
            emptyList()
        }
    }

    suspend fun getCategoryPlaylists(tagId: String, page: Int = 0, size: Int = 30): List<PlaylistInfo> {
        val text = getText("http://wapi.kuwo.cn/api/pc/classify/playlist/getTagPlayList?pn=$page&rn=$size&id=$tagId", webHeaders)
        val root = parseJson(text)
        val arr = findNamedArray(root, listOf("data", "playList", "list")) ?: return emptyList()
        Timber.w("kuwo rcm rawLen=%d head=%s arrSize=%d", text.length, text.take(250), arr.size)
        return arr.mapNotNull { item ->
            val o = item.obj() ?: return@mapNotNull null
            val id = o.s("id", "pid") ?: return@mapNotNull null
            val name = o.s("name", "title") ?: return@mapNotNull null
            PlaylistInfo(id, name, thumbnailUrl = o.s("img", "pic"))
        }
    }

    // ---------- play url (DES-encrypted mobi request) ----------

    private fun buildPlayUrl(rid: String, quality: AudioQuality): String {
        val q = "user=0&android_id=0&prod=kwplayerhd_ar_4.3.0.8&corp=kuwo&vipver=4.3.0.8" +
            "&source=kwplayerhd_ar_4.3.0.8_tianbao_T1A_qirui.apk&notrace=0&type=convert_url2" +
            "&br=${quality.br}&format=${quality.format}&sig=0&rid=$rid" +
            "&priority=bitrate&loginUid=0&network=WIFI&loginSid=0&mode=down"
        val enc = URLEncoder.encode(KuwoCrypto.encryptParams(q), "UTF-8")
        return "https://nmobi.kuwo.cn/mobi.s?f=kuwo&q=$enc"
    }

    internal fun parseKv(text: String): Map<String, String> {
        val m = LinkedHashMap<String, String>()
        text.lines().forEach { line ->
            val t = line.trim()
            if (t.isEmpty()) return@forEach
            val i = t.indexOf('=')
            if (i > 0) m[t.substring(0, i).trim()] = t.substring(i + 1).trim()
        }
        return m
    }

    suspend fun getSongPlayUrl(rid: String, quality: AudioQuality = AudioQuality.HIGH): String? {
        val chain = when (quality) {
            AudioQuality.SUPER -> listOf(AudioQuality.SUPER, AudioQuality.HIGH, AudioQuality.STANDARD)
            AudioQuality.HIGH -> listOf(AudioQuality.HIGH, AudioQuality.STANDARD)
            AudioQuality.STANDARD -> listOf(AudioQuality.STANDARD)
        }
        for (q in chain) {
            for (attempt in 0..1) {
            try {
                val url = buildPlayUrl(rid, q)
                val text = getText(url, mapOf(
                    "User-Agent" to "kwplayerhd_ar_4.3.0.8_tianbao_T1A_qirui",
                    "Accept" to "*/*",
                    "Accept-Language" to "zh-CN,zh;q=0.9",
                    "Referer" to ""
                ), client = mobiHttp)
                val map = parseKv(text)
                NetLog.log("kuwo play q=$q rid=$rid httpOk len=${text.length} head=${text.take(220)} parsedUrl=${map["url"]}")
                var play = map["url"]?.takeIf { it.isNotBlank() }
                if (play != null) {
                    if (play.endsWith(".mgg") && q != AudioQuality.SUPER) {
                        play = play.removeSuffix(".mgg") + ".mp3"
                    }
                    return play
                }
                NetLog.log("kuwo play q=$q rid=$rid attempt=$attempt noUrlInResponse")
            } catch (e: Exception) {
                NetLog.log("kuwo play q=$q rid=$rid attempt=$attempt EXC ${e.javaClass.simpleName}: ${e.message}")
                Timber.w(e, "Kuwo play url failed q=$q")
                if (attempt == 0 && e.message?.contains("404") == true) {
                    kotlinx.coroutines.delay(400)
                    continue
                }
            }
            break
            }
        }
        // Fallbacks if the nmobi DES endpoint fails for a given rid/quality:
        secretPlayUrl(rid, quality)?.let { return it }
        modernPlayUrl(rid)?.let { return it }
        // Bodian (Kuwo's own app API) signed audioUrl: last resort when the
        // legacy mobi gateways refuse this rid/quality. Skipped when the user
        // has disabled Bodian for Kuwo (Settings.KuwoUseBodian, default on).
        if (!useBodian()) return null
        return bodianPlayUrl(rid, quality)
    }

    /**
     * Fetch a fresh homepage `Hm_Iuvt*` cookie and derive the `Secret` header value used by
     * Kuwo's signed web APIs. Returns the full cookie pair ("name=value") to that secret.
     */
    private suspend fun freshKuwoSecret(): Pair<String, String>? {
        val ua = "Mozilla/5.0 (Windows NT 10.0; WOW64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/91.0.4472.77 Safari/537.36"
        val homeResp = withContext(Dispatchers.IO) {
            http.newCall(
                Request.Builder().url("https://www.kuwo.cn/")
                    .header("User-Agent", ua)
                    .header("Referer", "https://www.kuwo.cn/")
                    .build()
            ).execute()
        }
        val setCookies = homeResp.headers.values("Set-Cookie")
        homeResp.body?.close()
        var cookieName: String? = null
        var cookieValue: String? = null
        for (sc in setCookies) {
            val first = sc.split(";").firstOrNull()?.trim() ?: continue
            val eq = first.indexOf('=')
            if (eq > 0 && first.substring(0, eq).startsWith("Hm_Iuvt")) {
                cookieName = first.substring(0, eq)
                cookieValue = first.substring(eq + 1)
            }
        }
        if (cookieName == null || cookieValue == null) {
            NetLog.log("kuwo freshSecret noHmCookie setCookies=$setCookies")
            return null
        }
        val secret = KuwoSecret.compute(cookieValue, cookieName) ?: run {
            NetLog.log("kuwo freshSecret secretComputeNull")
            return null
        }
        return "$cookieName=$cookieValue" to secret
    }

    /** qyhqiu-style playUrl: fresh Hm_Iuvt cookie from homepage + computed Secret header. */
    private suspend fun secretPlayUrl(rid: String, quality: AudioQuality): String? {
        return try {
            val clean = rid.removePrefix("MUSIC_")
            val ua = "Mozilla/5.0 (Windows NT 10.0; WOW64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/91.0.4472.77 Safari/537.36"
            val (cookie, secret) = freshKuwoSecret() ?: return null
            val br = when (quality) {
                AudioQuality.STANDARD -> "128kmp3"
                AudioQuality.HIGH -> "320kmp3"
                AudioQuality.SUPER -> "2000kflac"
            }
            val reqId = java.util.UUID.randomUUID().toString()
            val url = "https://www.kuwo.cn/api/v1/www/music/playUrl?mid=$clean&type=music&httpsStatus=1&plat=web_www&from=&br=$br&reqId=$reqId"
            val text = getText(
                url,
                mapOf(
                    "User-Agent" to ua,
                    "Referer" to "http://www.kuwo.cn/",
                    "Cookie" to cookie,
                    "Secret" to secret
                )
            )
            NetLog.log("kuwo secretPlayUrl rid=$rid len=${text.length} head=${text.take(250)}")
            val root = parseJson(text)
            val data = root.path("data")?.obj()
            data?.s("url", "playUrl") ?: root.path("url")?.str()
        } catch (e: Exception) {
            NetLog.log("kuwo secretPlayUrl rid=$rid EXC ${e.javaClass.simpleName}: ${e.message}")
            Timber.w(e, "secretPlayUrl failed")
            null
        }
    }

    private suspend fun modernPlayUrl(rid: String): String? {
        return try {
            val clean = rid.removePrefix("MUSIC_")
            val url = "https://www.kuwo.cn/api/v1/www/music/playUrl?mid=$clean&type=music&httpsStatus=1"
            val text = getText(url, mapOf(
                "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/96.0.4664.110 Safari/537.36",
                "Referer" to "https://www.kuwo.cn/",
                "Cookie" to "kw_token=RWQBXNPIE1K",
                "csrf" to "RWQBXNPIE1K"
            ))
            val root = parseJson(text)
            NetLog.log("kuwo modernPlayUrl rid=$rid len=${text.length} head=${text.take(220)}")
            val data = root.path("data")?.obj()
            data?.s("url", "playUrl") ?: root.path("url")?.str()
        } catch (e: Exception) {
            Timber.w(e, "modern playUrl failed")
            null
        }
    }

    // ---------- Bodian (bd-api.kuwo.cn) signed audioUrl fallback ----------

    private val bodianDeviceId: String by lazy { (0..99_999_999_999L).random().toString() }

    /**
     * Bodian URL signing (SPlayer `generateSign`): append `&timestamp=<now>`,
     * take the query part, keep [0-9A-Za-z], sort, and MD5
     * `kuwotest<sorted><pathname>`. [nowMs] is injectable for tests.
     */
    internal fun bodianSign(url: String, nowMs: Long = System.currentTimeMillis()): String {
        val signed = "$url&timestamp=$nowMs"
        val qIndex = signed.indexOf('?')
        val query = if (qIndex >= 0) signed.substring(qIndex + 1) else signed
        val sorted = query.filter { it in '0'..'9' || it in 'a'..'z' || it in 'A'..'Z' }
            .toCharArray().also { it.sort() }.concatToString()
        val pathname = runCatching { java.net.URI(url).path ?: "" }.getOrDefault("")
        val md5 = MessageDigest.getInstance("MD5")
            .digest("kuwotest$sorted$pathname".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return "$signed&sign=$md5"
    }

    internal fun parseBodianAudioUrl(text: String): String? {
        return try {
            val root = parseJson(text)
            root.path("data", "data", "audioUrl")?.str()?.takeIf { it.isNotBlank() }
                ?: root.path("data", "audioUrl")?.str()?.takeIf { it.isNotBlank() }
        } catch (e: Exception) {
            Timber.w(e, "bodian audioUrl parse failed")
            null
        }
    }

    private fun bodianHeaders(withQimei: Boolean): Map<String, String> = buildMap {
        put("User-Agent", UA_BODIAN)
        put("plat", "ar")
        put("channel", "aliopen")
        put("devid", bodianDeviceId)
        put("ver", "3.9.0")
        put("host", "bd-api.kuwo.cn")
        if (withQimei) put("qimei36", BODIAN_QIMEI36)
    }

    private suspend fun bodianAdFree(): Unit = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url(BODIAN_AD_URL)
                .headers((bodianHeaders(withQimei = true) + ("Content-Type" to "application/json; charset=utf-8")).toHeaders())
                .post("""{"type":5,"subType":5,"musicId":0,"adToken":""}""".toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            http.newCall(req).execute().use { resp -> resp.body?.string() }
        } catch (e: Exception) {
            Timber.w(e, "bodian ad-free request failed")
        }
    }

    private suspend fun bodianPlayUrl(rid: String, quality: AudioQuality): String? {
        return try {
            val clean = rid.removePrefix("MUSIC_")
            val br = when (quality) {
                AudioQuality.STANDARD -> "128kmp3"
                AudioQuality.HIGH -> "320kmp3"
                AudioQuality.SUPER -> "2000kflac"
            }
            val audioUrl = bodianSign("http://bd-api.kuwo.cn/api/play/music/v2/audioUrl?&br=$br&musicId=$clean")
            bodianAdFree()
            val text = withContext(Dispatchers.IO) {
                val req = Request.Builder()
                    .url(audioUrl)
                    .headers((bodianHeaders(withQimei = false) + ("X-Forwarded-For" to "1.0.1.114")).toHeaders())
                    .build()
                http.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        Timber.w("bodian audioUrl HTTP %s: %s", resp.code, body.take(200))
                        throw IllegalStateException("HTTP ${resp.code}")
                    }
                    body
                }
            }
            val url = parseBodianAudioUrl(text)
            NetLog.log("kuwo bodianPlayUrl rid=$rid br=$br hasUrl=${url != null} head=${text.take(200)}")
            url
        } catch (e: Exception) {
            NetLog.log("kuwo bodianPlayUrl EXC ${e.javaClass.simpleName}: ${e.message}")
            Timber.w(e, "bodian playUrl failed")
            null
        }
    }

    companion object {
        private const val ARTIST_PAGE_SIZE = 20

        /** Login session shared by all instances (survives proxy/client rebuilds). */
        private val kuwoSession = SourceSession(
            Source.KUWO,
            com.github.nothing3963.music.constants.Settings.KuwoCookie,
            "https://www.kuwo.cn/",
            listOf("https://www.kuwo.cn", "https://m.kuwo.cn"),
            showInSettings = false
        )

        internal const val UA_BODIAN = "Dart/2.19 (dart:io)"
        internal const val BODIAN_QIMEI36 = "1e9970cbcdc20a031dee9f37100017e1840e"
        internal const val BODIAN_AD_URL =
            "http://bd-api.kuwo.cn/api/service/advert/watch?uid=-1&token=&timestamp=1724306124436&sign=15a676d66285117ad714e8c8371691da"
    }
}
