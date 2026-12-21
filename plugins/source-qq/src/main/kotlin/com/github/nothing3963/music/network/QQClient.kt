package com.github.nothing3963.music.network

import com.github.nothing3963.music.models.AlbumInfo
import com.github.nothing3963.music.models.AlbumRef
import com.github.nothing3963.music.models.ArtistInfo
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import com.github.nothing3963.music.network.SevenAInkClient
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.security.MessageDigest
import kotlin.random.Random

/**
 * QQ Music client (fallback source): musicu.fcg search (song/singer/album/playlist)
 * + GetVkey play-url. Request signing follows the public zzc-sign algorithm
 * (SHA-1 scramble, musicdl qqutils). Search params mirror musicdl's default_rule
 * exactly (field order matters for the signature).
 */
class QQClient(
    private val http: OkHttpClient = OkHttpClient(),
    injectedSession: SourceSession? = null
) : SongSource, QrLoginProvider {
    /** Live 7A-import toggle injected by [QqDescriptor] from HostHooks. */
    var use7aApi: () -> Boolean = { false }

    /** Live ignore-when-logged-out toggle injected by [QqDescriptor] from HostHooks. */
    var ignoreWhenLoggedOut: () -> Boolean = { false }

    override val session: SourceSession =
        injectedSession ?: SourceSession(
            Source.QQ, "qqCookie", "https://y.qq.com/",
            listOf("https://y.qq.com", "https://graph.qq.com")
        )

    /** Logged in when the session cookie carries both a uin and a skey/p_skey. */
    fun isLoggedIn(): Boolean {
        val raw = session.current() ?: return false
        val map = raw.split(';').mapNotNull { part ->
            val i = part.indexOf('=')
            if (i <= 0) null else part.substring(0, i).trim().lowercase() to
                part.substring(i + 1).trim()
        }.toMap()
        val uin = map["uin"] ?: map["p_uin"] ?: return false
        val secret = map["skey"] ?: map["p_skey"] ?: return false
        return uin.trimStart('o').isNotEmpty() && secret.isNotEmpty()
    }

    private fun ignoredWhileLoggedOut(): Boolean = !isLoggedIn() && ignoreWhenLoggedOut()

    private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

    override val source: Source = Source.QQ
    override val capabilities: Set<Capability> = setOf(
        Capability.SONGS, Capability.ARTISTS, Capability.PLAYLISTS, Capability.ALBUMS,
        Capability.PLAY_URL, Capability.LYRICS
    )

    // SongSource delegations to the QQ-specific primitives below.
    override suspend fun searchSongs(query: String, page: Int, continuation: String?): Pair<List<SongItem>, String?> =
        if (ignoredWhileLoggedOut()) {
            NetLog.log("qq search skipped: not logged in (ignore toggle on)")
            emptyList<SongItem>() to null
        } else search(query, page) to null

    override suspend fun artistSongs(id: String?, name: String, page: Int): List<SongItem> =
        if (ignoredWhileLoggedOut()) emptyList() else getArtistSongs(id ?: "", name, page).songs

    override suspend fun artistSongsPage(id: String?, name: String, page: Int, continuation: String?, nameHint: String?): ArtistSongsPage {
        val aid = id ?: return ArtistSongsPage()
        if (ignoredWhileLoggedOut()) return ArtistSongsPage(emptyList(), null)
        return getArtistSongs(aid, nameHint ?: name, page)
    }

    /**
     * Playlist from a QQ share id. With the 7A toggle on, the list is
     * fetched from the third-party 7A API first (no login); any failure
     * falls back to the official path (GetPlaylistInfo -> legacy API -> search).
     */
    override suspend fun playlistDetail(id: String, name: String): Pair<PlaylistInfo?, List<SongItem>> {
        if (ignoredWhileLoggedOut()) {
            NetLog.log("qq playlist id=$id skipped: not logged in (ignore toggle on)")
            return null to emptyList()
        }
        if (use7aApi()) {
            val via7a = try {
                importVia7aApi("https://y.qq.com/n/ryqq/playlist/$id", name)
            } catch (e: Exception) {
                NetLog.log("qq songlist 7a EXC ${e.javaClass.simpleName}: ${e.message}")
                null
            }
            if (via7a != null && via7a.second.isNotEmpty()) {
                NetLog.log("qq songlist id=$id via7a n=${via7a.second.size}")
                return via7a
            }
        }
        return null to getPlaylistSongs(id, name)
    }

    /**
     * Fetches a playlist through the third-party 7A API
     * (`api.7a.ink/ppmusic/kg_qq_aComComposerKtoserKti.php?url=<encoded share url>`), which
     * needs no login cookie. Returns null on any failure so the caller can
     * fall back to the official path. The 7A payload only carries
     * name/artist/album text (no QQ mid), so imported songs cannot play
     * through QQ directly and resolve later by title/artist matching.
     */
    internal suspend fun importVia7aApi(shareUrl: String, nameHint: String): Pair<PlaylistInfo?, List<SongItem>>? =
        SevenAInkClient(http).fetchPlaylist(shareUrl, nameHint, Source.QQ, "qq")

    override suspend fun albumDetail(id: String, name: String): Pair<AlbumInfo?, List<SongItem>> {
        val legacy = getAlbumDetailByOldApi(id)
        if (legacy != null && legacy.second.isNotEmpty()) return legacy
        return (legacy?.first) to getAlbumSongs(id, name, 0)
    }


    companion object {
        const val UA_WEB = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/96.0.4664.110 Safari/537.36"
        private const val ARTIST_PAGE_SIZE = 100
        private const val SEARCH_PAGE_SIZE = 20
        private const val SEARCH_MODULE = "music.search.SearchCgiService"
        private val PART1 = listOf(23, 14, 6, 36, 16, 7, 19)
        private val PART2 = listOf(16, 1, 32, 12, 19, 27, 8, 5)
        private val SCRAMBLE = listOf(89, 39, 179, 150, 218, 82, 58, 252, 177, 52, 186, 123, 120, 64, 242, 133, 143, 161, 121, 179)

        internal fun sign(payload: JsonObject): String {
            val text = Json.encodeToString(JsonObject.serializer(), payload)
            val hash = MessageDigest.getInstance("SHA-1")
                .digest(text.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }.uppercase()
            val part1 = PART1.joinToString("") { hash[it].toString() }
            val part2 = PART2.joinToString("") { hash[it].toString() }
            val part3 = ByteArray(20) { i ->
                (SCRAMBLE[i] xor hash.substring(i * 2, i * 2 + 2).toInt(16)).toByte()
            }
            val b64 = Base64Util.encode(part3).filter { it != '/' && it != '\\' && it != '+' && it != '=' }
            return "zzc$part1$b64$part2".lowercase()
        }

        internal fun randomSearchId(): String {
            val t = Random.nextLong(1, 21) * 18014398509481984L
            val n = Random.nextLong(0, 4194305) * 4294967296L
            val r = System.currentTimeMillis() % (24L * 60 * 60 * 1000)
            return (t + n + r).toString()
        }
    }

    private fun comm(ct: String = "11"): JsonObject = buildJsonObject {
        put("cv", "14090508")
        put("v", "14090508")
        put("QIMEI36", "6c9d3cd110abca9b16311cee10001e717614")
        put("ct", ct)
        put("tmeAppID", "qqmusic")
        put("format", "json")
        put("inCharset", "utf-8")
        put("outCharset", "utf-8")
        put("uid", "3931641530")
    }

    private suspend fun post(payload: JsonObject): JsonObject = withContext(Dispatchers.IO) {
        val bodyText = Json.encodeToString(JsonObject.serializer(), payload)
        val url = "https://u.y.qq.com/cgi-bin/musicu.fcg?sign=" + sign(payload)
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", UA_WEB)
            .header("Referer", "https://y.qq.com/")
            .header("Origin", "https://y.qq.com")
            .header("Content-Type", "application/x-www-form-urlencoded")
            .apply {
                session.current()?.takeIf { it.isNotBlank() }?.let { header("Cookie", it) }
            }
            .post(bodyText.toRequestBody("application/x-www-form-urlencoded".toMediaType()))
            .build()
        http.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
            json.parseToJsonElement(body.trim()).obj() ?: JsonObject(emptyMap())
        }
    }

    /** Anonymous web comm: the newer modules (song_list_server) reject the Android-app comm above. */
    private fun webComm(): JsonObject = buildJsonObject {
        put("ct", 24)
        put("cv", 4747474)
        put("format", "json")
        put("inCharset", "utf-8")
        put("outCharset", "utf-8")
        put("notice", 0)
        put("need_new_code", 1)
        put("platform", "yqq.json")
        put("uin", "0")
        put("g_tk", 5381)
        put("g_tk_new_20200303", 5381)
    }

    /** Unsigned JSON POST (musichall.song_list_server works without the sign query parameter). */
    private suspend fun postWeb(payload: JsonObject): JsonObject = withContext(Dispatchers.IO) {
        val bodyText = Json.encodeToString(JsonObject.serializer(), payload)
        val req = Request.Builder()
            .url("https://u.y.qq.com/cgi-bin/musicu.fcg")
            .header("User-Agent", UA_WEB)
            .header("Referer", "https://y.qq.com/")
            .header("Origin", "https://y.qq.com")
            .header("Content-Type", "application/json")
            .apply {
                session.current()?.takeIf { it.isNotBlank() }?.let { header("Cookie", it) }
            }
            .post(bodyText.toRequestBody("application/json".toMediaType()))
            .build()
        http.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
            json.parseToJsonElement(body.trim()).obj() ?: JsonObject(emptyMap())
        }
    }

    private suspend fun searchBody(query: String, searchType: Int, pageNum: Int): JsonObject {
        // The signed Android request with DoSearchForQQMusicMobile now gets code 2001 (login required).
        // The anonymous web search (DoSearchForQQMusicDesktop) works with ct=19 comm and the module name
        // as the envelope key.
        fun payload(): JsonObject = buildJsonObject {
            put("comm", searchComm())
            put(SEARCH_MODULE, buildJsonObject {
                put("module", SEARCH_MODULE)
                put("method", "DoSearchForQQMusicDesktop")
                put("param", buildJsonObject {
                    put("grp", 1)
                    put("num_per_page", SEARCH_PAGE_SIZE)
                    put("page_num", pageNum)
                    put("query", query)
                    put("search_type", searchType)
                })
            })
        }
        var code: String? = null
        var block: JsonObject? = null
        suspend fun attempt(): Boolean {
            val root = postWeb(payload())
            block = root.jj(SEARCH_MODULE)?.obj()
            code = block?.jj("code")?.str()
            return code == "0"
        }
        var ok = false
        // QQ intermittently answers 2001 (login required) to anonymous searches; retry briefly as
        // documented for the web endpoint. If it keeps failing, surface the error so the UI can
        // offer a retry instead of silently showing an empty result list.
        for (i in 0 until 5) {
            if (i > 0) delay(300)
            if (attempt()) { ok = true; break }
            if (code != "2001") break
        }
        if (!ok) {
            NetLog.log("qq search type=$searchType q=$query failed code=$code")
            throw IllegalStateException("QQ 搜索暂时不可用（$code），请稍后重试")
        }
        val bodyObj = block?.jj("data")?.obj()?.jj("body")?.obj()
            ?: JsonObject(emptyMap())
        NetLog.log("qq search type=$searchType q=$query code=$code song=${bodyObj.jj("song")?.obj()?.jj("list")?.arr()?.size} singer=${bodyObj.jj("singer")?.obj()?.jj("list")?.arr()?.size} album=${bodyObj.jj("album")?.obj()?.jj("list")?.arr()?.size} songlist=${bodyObj.jj("songlist")?.obj()?.jj("list")?.arr()?.size}")
        return bodyObj
    }

    private fun searchComm(): JsonObject = buildJsonObject {
        put("ct", "19")
        put("cv", "1859")
        put("uin", if (isLoggedIn()) qqUin() ?: "0" else "0")
    }

    private fun qqCookieMap(): Map<String, String> {
        val raw = session.current() ?: return emptyMap()
        return raw.split(';').mapNotNull { part ->
            val i = part.indexOf('=')
            if (i <= 0) null else part.substring(0, i).trim().lowercase() to
                part.substring(i + 1).trim()
        }.toMap()
    }

    private fun qqUin(): String? =
        (qqCookieMap()["uin"] ?: qqCookieMap()["p_uin"])?.trimStart('o')?.takeIf { it.isNotEmpty() }

    // ---------- QR login (ssl.ptlogin2.qq.com ptqrshow/ptqrlogin) ----------

    /** Cookie captured from the login_jump redirect on a successful scan, merged by [qrLoginCookie]. */
    @Volatile private var qrCookie: String? = null

    private fun ptQrToken(qrsig: String): Long {
        var e = 0L
        for (c in qrsig) {
            e += (e shl 5) + c.code
        }
        return 2147483647L and e
    }

    /**
     * Fetches the login QR image from ptqrshow. The returned key is the
     * qrsig cookie value; the image is handed to the host as a base64
     * data URI (the host's decoder accepts "data:image/png;base64,...").
     */
    override suspend fun qrLoginCreate(): QrLogin? = withContext(Dispatchers.IO) {
        try {
            val t = (Random.nextDouble()).toString()
            val url = "https://ssl.ptlogin2.qq.com/ptqrshow?appid=716027609&e=2&l=M&s=3&d=72&v=4" +
                "&t=$t&daid=383&pt_3rd_aid=100497308"
            val req = Request.Builder().url(url)
                .header("User-Agent", UA_WEB)
                .header("Referer", "https://xui.ptlogin2.qq.com/")
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val bytes = resp.body?.bytes() ?: return@withContext null
                val qrsig = resp.headers.values("Set-Cookie")
                    .firstNotNullOfOrNull { h ->
                        Regex("""qrsig=([^;]+)""").find(h)?.groupValues?.getOrNull(1)
                    } ?: return@withContext null
                val image = "data:image/png;base64," + Base64Util.encode(bytes)
                QrLogin(qrsig, image)
            }
        } catch (e: Exception) {
            SourceLog.w(e, "qq qr create failed")
            null
        }
    }

    /**
     * Polls ptqrlogin. ptuiCB codes: 66 waiting, 67 scanned, 68 expired,
     * 0 success (third argument is the login_jump redirect URL, which we
     * then GET to collect the p_skey/uin cookies).
     */
    override suspend fun qrLoginCheck(key: String): QrStatus? = withContext(Dispatchers.IO) {
        try {
            val token = ptQrToken(key)
            val action = "0-0-" + System.currentTimeMillis()
            val url = "https://ssl.ptlogin2.qq.com/ptqrlogin" +
                "?u1=https%3A%2F%2Fgraph.qq.com%2Foauth2.0%2Flogin_jump" +
                "&ptqrtoken=$token&ptredirect=0&h=1&t=1&g=1&from_ui=1&ptlang=2052" +
                "&action=$action&js_ver=20102616&js_type=1&login_sig=&pt_uistyle=40" +
                "&aid=716027609&daid=383&pt_3rd_aid=100497308"
            val req = Request.Builder().url(url)
                .header("User-Agent", UA_WEB)
                .header("Referer", "https://xui.ptlogin2.qq.com/")
                .header("Cookie", "qrsig=$key")
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val body = resp.body?.string().orEmpty()
                val m = Regex("""ptuiCB\('([^']*)'""").find(body) ?: return@withContext QrStatus(-1)
                when (m.groupValues[1]) {
                    "66" -> QrStatus(1)
                    "67" -> QrStatus(2)
                    "68" -> QrStatus(0)
                    "0" -> {
                        val redirect = Regex("""ptuiCB\('0','[^']*','([^']+)'""").find(body)
                            ?.groupValues?.getOrNull(1)
                        qrCookie = redirect?.let { collectLoginCookies(it, key) }
                        QrStatus(4, token = qrCookie, userid = qqUin())
                    }
                    else -> QrStatus(-1)
                }
            }
        } catch (e: Exception) {
            SourceLog.w(e, "qq qr check failed")
            null
        }
    }

    /** Follows the login_jump redirect and harvests session cookies (p_skey/uin/...). */
    private fun collectLoginCookies(redirectUrl: String, qrsig: String): String? {
        val req = Request.Builder().url(redirectUrl)
            .header("User-Agent", UA_WEB)
            .header("Referer", "https://xui.ptlogin2.qq.com/")
            .header("Cookie", "qrsig=$qrsig")
            .build()
        return http.newCall(req).execute().use { resp ->
            resp.body?.close()
            val pairs = resp.headers.values("Set-Cookie")
                .mapNotNull { it.substringBefore(';').trim().takeIf { p -> p.contains('=') } }
            pairs.takeIf { it.isNotEmpty() }?.joinToString("; ")
                ?: "pt_uins=$qrsig"
        }
    }

    /** Cookie to persist into the session after a successful QR scan; null otherwise. */
    override fun qrLoginCookie(status: QrStatus): String? {
        if (status.status != 4) return null
        val fresh = qrCookie?.takeIf { it.isNotBlank() } ?: status.token?.takeIf { it.isNotBlank() }
            ?: return null
        return SourceSession.mergeCookies(session.current(), fresh)
    }

    suspend fun search(query: String, page: Int = 0): List<SongItem> {
        val body = searchBody(query, 0, page + 1)
        val arr = body.jj("song")?.obj()?.jj("list")?.arr() ?: return emptyList()
        return arr.mapNotNull { it.obj()?.let { o -> parseQqSong(o) } }
    }

    override suspend fun searchArtists(query: String, page: Int): List<ArtistInfo> {
        val body = searchBody(query, 1, page + 1)
        val arr = body.jj("singer")?.obj()?.jj("list")?.arr() ?: return emptyList()
        return arr.mapNotNull { it.obj()?.let { o -> parseQqArtist(o) } }
    }

    override suspend fun searchAlbums(query: String, page: Int): List<AlbumInfo> {
        val body = searchBody(query, 2, page + 1)
        val arr = body.jj("album")?.obj()?.jj("list")?.arr() ?: return emptyList()
        return arr.mapNotNull { it.obj()?.let { o -> parseQqAlbum(o) } }
    }

    override suspend fun searchPlaylists(query: String, page: Int): List<PlaylistInfo> {
        val body = searchBody(query, 3, page + 1)
        val arr = body.jj("songlist")?.obj()?.jj("list")?.arr() ?: return emptyList()
        return arr.mapNotNull { it.obj()?.let { o -> parseQqPlaylist(o) } }
    }

    /** QQ `GetSingerSongList`: native singer song list with a total count.
     *  Falls back to filtered search when the endpoint returns nothing. */
    suspend fun getArtistSongs(mid: String, name: String, page: Int = 0): ArtistSongsPage {
        val native = runCatching {
            val payload = buildJsonObject {
                put("comm", webComm())
                put("req_1", buildJsonObject {
                    put("module", "musichall.song_list_server")
                    put("method", "GetSingerSongList")
                    put("param", buildJsonObject {
                        put("singerMid", mid)
                        put("order", 0)
                        put("begin", page * ARTIST_PAGE_SIZE)
                        put("num", ARTIST_PAGE_SIZE)
                    })
                })
            }
            val root = postWeb(payload)
            val data = root.path("req_1", "data")?.obj() ?: return@runCatching null
            val arr = data.jj("songList")?.arr() ?: return@runCatching null
            val songs = arr.mapNotNull { el ->
                val o = el.obj() ?: return@mapNotNull null
                val song = o.jj("songInfo")?.obj() ?: o
                parseQqSong(song)
            }
            val total = (data.l("totalNum", "total") ?: 0L).toInt()
            if (songs.isEmpty()) null else ArtistSongsPage(
                songs = songs,
                continuation = if (total > (page + 1) * ARTIST_PAGE_SIZE || songs.size >= ARTIST_PAGE_SIZE) "more" else null,
                total = total.takeIf { it > 0 }
            )
        }.onFailure { e -> SourceLog.w(e, "qq artist songs failed mid=%s", mid) }.getOrNull()
        if (native != null) return native
        // Fallback: the search endpoint is paged independently of the artist filter. A full search page
        // implies another search page exists, even when this page happened to contain few of the artist's songs.
        val raw = search(name, page)
        val byMid = raw.filter { s -> s.artists.any { it.id == mid } }
        val songs = byMid.ifEmpty { raw }
        return ArtistSongsPage(
            songs = songs,
            continuation = if (raw.size >= SEARCH_PAGE_SIZE && songs.isNotEmpty()) "more" else null,
            total = null
        )
    }

    suspend fun getAlbumSongs(albumMid: String, name: String, page: Int = 0): List<SongItem> {
        val songs = search(name, page)
        val byMid = songs.filter { it.album?.id == albumMid }
        return byMid.ifEmpty { songs }
    }

    /** Legacy album-info endpoint (needs a y.qq.com Referer): real album metadata + full track list. */
    private suspend fun getAlbumDetailByOldApi(albumMid: String): Pair<AlbumInfo?, List<SongItem>>? = withContext(Dispatchers.IO) {
        try {
            val url = "https://c.y.qq.com/v8/fcg-bin/fcg_v8_album_info_cp.fcg?albummid=$albumMid" +
                "&g_tk=5381&format=json&inCharset=utf8&outCharset=utf-8&notice=0&platform=yqq&newsong=0"
            val req = Request.Builder().url(url)
                .header("Referer", "https://y.qq.com/")
                .header("User-Agent", UA_WEB)
                .build()
            val text = http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) null else resp.body?.string()
            } ?: return@withContext null
            val root = json.parseToJsonElement(text).obj() ?: return@withContext null
            if (root.jj("code")?.str() != "0") return@withContext null
            val data = root.jj("data")?.obj() ?: return@withContext null
            val songs = data.jj("list")?.arr()?.mapNotNull { it.obj()?.let { o -> parseQqSong(o) } } ?: emptyList()
            val singerText = stripEm(data.s("singername") ?: "")
            val artists = singerText.split('/', '&', ',').map { it.trim() }.filter { it.isNotBlank() }
                .map { ArtistRef(null, it) }
            val year = data.s("aDate", "publish_date")?.take(4)?.toIntOrNull()?.takeIf { it in 1900..2100 }
            val desc = data.s("desc")?.let { stripEm(it) }?.ifBlank { null }
            val mid = data.s("mid", "albummid") ?: albumMid
            val info = AlbumInfo(
                id = mid,
                title = data.s("name", "albumname")?.let { stripEm(it) } ?: albumMid,
                artists = artists,
                year = year,
                thumbnailUrl = "https://y.gtimg.cn/music/photo_new/T002R300x300M000$mid.jpg",
                description = desc,
                songCount = (data.l("total_song_num", "total") ?: songs.size.toLong()).toInt(),
                duration = songs.sumOf { it.duration.coerceAtLeast(0L) }
            )
            info to songs
        } catch (e: Exception) {
            SourceLog.w(e, "qq album old api failed albummid=%s", albumMid)
            null
        }
    }

    /** Playlist detail via GetPlaylistInfo; falls back to song search by playlist name. */
    suspend fun getPlaylistSongs(dissid: String, name: String): List<SongItem> {
        try {
            val idNum = dissid.toLongOrNull()
            val payload = buildJsonObject {
                put("comm", comm("19"))
                put("playlistInfo", buildJsonObject {
                    put("module", "music.playlist.PlayListInfoServer")
                    put("method", "GetPlaylistInfo")
                    put("param", buildJsonObject {
                        if (idNum != null) put("id", idNum) else put("id", dissid)
                        put("songNum", 1000)
                        put("songOffset", 0)
                    })
                })
            }
            val root = post(payload)
            val arr = root.path("playlistInfo", "data", "cdlist")?.arr()?.firstOrNull()?.obj()
                ?.jj("songlist")?.arr()
            val songs = arr?.mapNotNull { it.obj()?.let { o -> parseQqSong(o) } } ?: emptyList()
            if (songs.isNotEmpty()) return songs
        } catch (e: Exception) {
            SourceLog.w(e, "qq playlist detail failed dissid=%s", dissid)
        }
        val byOldApi = getPlaylistSongsByOldApi(dissid)
        if (byOldApi.isNotEmpty()) return byOldApi
        return search(name, 0)
    }

    /** Legacy GetCDInfo endpoint (needs a y.qq.com Referer); reliable fallback when GetPlaylistInfo returns nothing. */
    private suspend fun getPlaylistSongsByOldApi(dissid: String): List<SongItem> = withContext(Dispatchers.IO) {
        try {
            val url = "https://c.y.qq.com/qzone/fcg-bin/fcg_ucc_getcdinfo_byids_cp.fcg?type=1&json=1&utf8=1&onlysong=0" +
                "&disstid=$dissid&loginUin=0&hostUin=0&format=json&inCharset=utf8&outCharset=utf-8&notice=0&platform=yqq&jsonpCallback="
            val req = Request.Builder().url(url)
                .header("Referer", "https://y.qq.com/")
                .header("User-Agent", UA_WEB)
                .build()
            val text = http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) null else resp.body?.string()
            } ?: return@withContext emptyList()
            val arr = json.parseToJsonElement(text).obj()?.path("cdlist")?.arr()?.firstOrNull()?.obj()
                ?.jj("songlist")?.arr()
            arr?.mapNotNull { it.obj()?.let { o -> parseQqSong(o) } } ?: emptyList()
        } catch (e: Exception) {
            SourceLog.w(e, "qq playlist old api failed dissid=%s", dissid)
            emptyList()
        }
    }

    internal fun parseQqSong(o: JsonObject): SongItem? {
        val mid = o.s("mid", "songmid") ?: return null
        val title = o.s("songname", "title", "name") ?: return null
        val singers = o.jj("singer")?.arr()?.mapNotNull { s ->
            val so = s.obj() ?: return@mapNotNull null
            val name = so.s("name", "title") ?: return@mapNotNull null
            ArtistRef(so.s("mid", "id"), stripEm(name))
        }?.filter { it.name.isNotBlank() } ?: emptyList()
        val artistText = singers.joinToString(", ") { it.name }
            .ifBlank { o.s("singername", "artist")?.let { stripEm(it) } ?: "" }
        val albumObj = o.jj("album")?.obj()
        val albumName = o.jj("albumname")?.str()?.let { stripEm(it) } ?: albumObj?.s("name", "title")?.let { stripEm(it) }
        val albumMid = albumObj?.s("mid", "id") ?: o.s("albummid")
        val thumb = albumMid?.let { "https://y.gtimg.cn/music/photo_new/T002R300x300M000$it.jpg" }
        val interval = o.l("interval", "duration") ?: -1L
        val releaseYear = o.s("publish_date", "pubdate", "year")?.take(4)?.toIntOrNull()
            ?.takeIf { it in 1900..2100 } ?: 0
        val albumArtist = o.s("album_artist", "albumartist")?.takeIf { it.isNotBlank() }
        val track = (o.l("track", "tracknum", "cdIdx") ?: 0L).toInt()
        return SongItem(
            id = mid,
            title = stripEm(title),
            duration = interval,
            artists = singers,
            album = albumMid?.let { AlbumRef(it, albumName) } ?: albumName?.let { AlbumRef(null, it) },
            thumbnailUrl = thumb,
            source = Source.QQ,
            artistText = artistText.ifBlank { null },
            trackNumber = track,
            albumArtist = albumArtist,
            releaseYear = releaseYear
        )
    }

    internal fun parseQqArtist(o: JsonObject): ArtistInfo? {
        val mid = o.s("singerMID", "singerMid", "mid") ?: return null
        val name = o.s("singerName", "name")?.let { stripEm(it) } ?: return null
        val songNum = o.l("songNum")?.toInt()
        return ArtistInfo(
            id = mid,
            name = name,
            thumbnailUrl = o.s("singerPic", "pic", "img"),
            songCountText = songNum?.let { "${it}首歌曲" },
            songCount = songNum
        )
    }

    internal fun parseQqAlbum(o: JsonObject): AlbumInfo? {
        val mid = o.s("albummid", "albumMID", "mid", "id") ?: return null
        val title = o.s("name", "title", "albumName")?.let { stripEm(it) } ?: return null
        val year = o.s("publish_date", "publicTime")?.take(4)?.toIntOrNull()
        return AlbumInfo(id = mid, title = title, year = year, thumbnailUrl = o.s("pic", "img", "albumPic"))
    }

    internal fun parseQqPlaylist(o: JsonObject): PlaylistInfo? {
        val id = o.s("dissid", "id") ?: return null
        val title = o.s("dissname", "name", "title")?.let { stripEm(it) } ?: return null
        return PlaylistInfo(
            id = id,
            title = title,
            author = o.s("nickname")?.let { stripEm(it) } ?: o.jj("creator")?.obj()?.s("name")?.let { stripEm(it) },
            thumbnailUrl = o.s("logo", "pic", "img", "imgurl"),
            songCount = o.l("songnum", "songNum", "song_count")?.toInt() ?: 0,
            playCount = o.l("listennum", "playcount") ?: 0L,
            source = Source.QQ
        )
    }

    suspend fun getPlayUrl(mid: String): String? = getPlayUrlInternal(mid, listOf("M800", "M500", "F000"))

    override suspend fun lyrics(item: SongItem): ParsedLyrics? {
        // Official QQ lyric/trans first: music.musichallSong.PlayLyricInfo
        // returns timestamp-aligned `lyric` + `trans` (the translation the
        // "translate lyrics" setting shows). Falls back to the shared
        // Kugou/LrcLib fetch when the official endpoint has nothing.
        val mid = item.id.takeIf { it.isNotBlank() }
        if (mid != null) {
            try {
                val payload = buildJsonObject {
                    put("comm", comm("19"))
                    put("music.musichallSong.PlayLyricInfo", buildJsonObject {
                        put("module", "music.musichallSong.PlayLyricInfo")
                        put("method", "GetLyricInfo")
                        put("param", buildJsonObject {
                            put("songMID", mid)
                        })
                    })
                }
                val root = post(payload)
                val block = root.path("music.musichallSong.PlayLyricInfo", "data").obj()
                val lyric = block?.s("lyric")?.takeIf { it.isNotBlank() }
                if (lyric != null) {
                    val client = LyricsClient(http)
                    val lines = client.parseLrc(lyric)
                    if (lines.isNotEmpty()) {
                        val parsed = ParsedLyrics("qq", lines, lyric)
                        val trans = block?.s("trans")?.takeIf { it.isNotBlank() }
                        return if (trans != null) {
                            parsed.withTranslations(client.parseLrc(trans))
                        } else parsed
                    }
                }
            } catch (e: Exception) {
                SourceLog.w(e, "qq official lyric failed mid=%s", mid)
            }
        }
        val artist = item.artists.joinToString(", ") { it.name }.ifBlank { item.artistText ?: "" }
        return LyricsClient(http).fetch(item.title, artist, if (item.duration > 0) item.duration else -1L, true, true)
    }

    override suspend fun playUrl(id: String, quality: String?): String? {
        val prefixes = when (quality?.uppercase()) {
            "STANDARD" -> listOf("M500")
            "LOSSLESS" -> listOf("F000", "M800", "M500")
            else -> listOf("M800", "M500", "F000")
        }
        return getPlayUrlInternal(id, prefixes)
    }

    private suspend fun getPlayUrlInternal(mid: String, prefixes: List<String>): String? {
        for (prefix in prefixes) {
            try {
                val payload = buildJsonObject {
                    put("comm", comm("19"))
                    put("music.vkey.GetVkey.UrlGetVkey", buildJsonObject {
                        put("module", "music.vkey.GetVkey")
                        put("method", "UrlGetVkey")
                        put("param", buildJsonObject {
                            put("filename", JsonArray(listOf(JsonPrimitive("$prefix$mid.mp3"))))
                            put("guid", randomGuid())
                            put("songmid", JsonArray(listOf(JsonPrimitive(mid))))
                            put("songtype", JsonArray(listOf(JsonPrimitive(0))))
                        })
                    })
                }
                val purl = parseVkeyPurl(post(payload))
                if (purl.isNotBlank()) {
                    return if (purl.startsWith("http")) purl else "https://isure.stream.qqmusic.qq.com/$purl"
                }
            } catch (e: Exception) {
                SourceLog.w(e, "qq vkey failed prefix=%s mid=%s", prefix, mid)
            }
        }
        return null
    }

    internal fun parseVkeyPurl(root: JsonObject): String {
        val arr = root.path("music.vkey.GetVkey.UrlGetVkey", "data", "midurlinfo")?.arr() ?: return ""
        val first = arr.firstOrNull()?.obj() ?: return ""
        for (key in listOf("purl", "wifiurl")) {
            val v = first.jj(key)?.str()
            if (!v.isNullOrBlank()) return v
        }
        return ""
    }

    private fun randomGuid(): String {
        val chars = "abcdef1234567890"
        return (1..32).map { chars[Random.nextInt(16)] }.joinToString("")
    }

    private fun stripEm(s: String): String = s.replace(Regex("<[^>]+>"), "")

    private fun JsonObject.s(vararg keys: String): String? {
        for (k in keys) {
            val v = jj(k)?.str()
            if (!v.isNullOrBlank()) return v
        }
        return null
    }

    private fun JsonObject.l(vararg keys: String): Long? =
        keys.firstNotNullOfOrNull { jj(it)?.lng() ?: jj(it)?.str()?.toLongOrNull() }
}
