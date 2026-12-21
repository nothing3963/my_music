package com.github.nothing3963.music.network

import com.github.nothing3963.music.models.AlbumInfo
import com.github.nothing3963.music.models.AlbumRef
import com.github.nothing3963.music.models.ArtistInfo
import com.github.nothing3963.music.models.ArtistRef
import com.github.nothing3963.music.models.ArtistSongsPage
import com.github.nothing3963.music.models.KuwoTagGroup
import com.github.nothing3963.music.models.PlaylistInfo
import com.github.nothing3963.music.models.SongItem
import com.github.nothing3963.music.models.Source
import com.github.nothing3963.music.network.JsonX.arr
import com.github.nothing3963.music.network.JsonX.bool
import com.github.nothing3963.music.network.JsonX.jj
import com.github.nothing3963.music.network.JsonX.lng
import com.github.nothing3963.music.network.JsonX.obj
import com.github.nothing3963.music.network.JsonX.path
import com.github.nothing3963.music.network.JsonX.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.math.BigInteger
import java.net.URLEncoder
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.random.Random
import java.util.Calendar

/**
 * NetEase Cloud Music client (fallback source): weapi cloudsearch (song/artist/
 * album/playlist), personalized/high-quality recommended playlists, playlist
 * catalogue + top playlists by category, toplist charts, playlist/album detail.
 * weapi encryption (double AES-CBC + RSA encSecKey) follows the public
 * NeteaseCloudMusicApi / musicdl WeapiCryptoUtils algorithm.
 *
 * Playlist discovery endpoints mirror the SPlayer surface 1:1, routed to the
 * native weapi paths (ncmapi2 route table):
 *  - personalized      -> POST /personalized/playlist
 *  - high-quality      -> POST /playlist/highquality/list (cat=全部 fallback)
 *  - category catalogue-> POST /playlist/catalogue
 *  - top playlists     -> POST /playlist/list (cat/order/limit/offset)
 *  - toplists          -> POST /toplist/detail
 */
class NetEaseClient(
    private val http: OkHttpClient = OkHttpClient(),
    injectedSession: SourceSession? = null
) : SongSource, QrLoginProvider {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

    override val session: SourceSession =
        injectedSession ?: SourceSession(
            Source.NETEASE, "neteaseCookie", "https://music.163.com/login",
            listOf("https://music.163.com")
        )

    /** Cookie captured from a successful QR check (803), merged by [qrLoginCookie]. */
    @Volatile private var qrCookie: String? = null

    override val source: Source = Source.NETEASE
    override val capabilities: Set<Capability> = setOf(
        Capability.SONGS, Capability.ARTISTS, Capability.PLAYLISTS, Capability.ALBUMS,
        Capability.PLAY_URL, Capability.RECOMMENDED, Capability.LYRICS,
        Capability.RANKINGS, Capability.CATEGORIES
    )

    // SongSource delegations to the NetEase-specific primitives below.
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

    override suspend fun albumDetail(id: String, name: String): Pair<AlbumInfo?, List<SongItem>> {
        val (album, songs) = getAlbumSongs(id)
        return album to songs
    }

    override suspend fun lyrics(item: SongItem): ParsedLyrics? {
        val numId = item.id.toLongOrNull()
        if (numId != null) {
            try {
                val payload = buildJsonObject {
                    put("id", numId)
                    put("lv", -1); put("kv", -1); put("tv", -1); put("rv", -1); put("yrc", -1)
                    put("csrf_token", "")
                }
                // weapi /song/lyric answers at the top level (lrc/tlyric sit
                // next to code, no data wrapper); older payloads wrapped them
                // under data. Accept both so the translation survives either.
                // (/v1/song/lyric 404s on the current endpoint.)
                val root = weapiPost("/song/lyric", payload)
                val client = LyricsClient(http)
                val lrc = (root.path("lrc", "lyric") ?: root.path("data", "lrc", "lyric"))?.str()
                    ?.takeIf { it.isNotBlank() }
                if (lrc != null) {
                    val lines = client.parseLrc(lrc)
                    if (lines.isNotEmpty()) {
                        val parsed = ParsedLyrics("netease", lines, lrc)
                        // tlyric.lyric is the timestamp-aligned translation.
                        val tlyric = (root.path("tlyric", "lyric") ?: root.path("data", "tlyric", "lyric"))?.str()
                            ?.takeIf { it.isNotBlank() }
                        val merged = if (tlyric != null) {
                            parsed.withTranslations(client.parseLrc(tlyric))
                        } else parsed
                        return merged
                    }
                }
            } catch (e: Exception) {
                SourceLog.w(e, "netease lyric failed id=%s", item.id)
            }
        }
        return null
    }

    override suspend fun playUrl(id: String, quality: String?): String? =
        getPlayUrl(id, quality?.lowercase()?.takeIf { it in setOf("standard", "exhigh", "lossless", "hires") } ?: "exhigh")

    override suspend fun recommendedPlaylists(page: Int, order: String): List<PlaylistInfo> {
        val p = page.coerceAtLeast(1)
        // Personalized recommendations first (login-aware server-side); the
        // anonymous high-quality list is the fallback when it comes back empty.
        val personalized = getPersonalizedPlaylists(limit = 30 * p).drop((p - 1) * 30).take(30)
        if (personalized.isNotEmpty()) return personalized
        return getRecommendedPlaylists(limit = 30 * p).drop((p - 1) * 30).take(30)
    }

    override suspend fun rankingList(): List<PlaylistInfo> = getToplist()

    override suspend fun rankingSongs(id: String): List<SongItem> = getPlaylistDetail(id).second

    override suspend fun tagGroups(): List<KuwoTagGroup> = getCategoryGroups()

    override suspend fun categoryPlaylists(tagId: String, page: Int, size: Int): List<PlaylistInfo> =
        getTopPlaylists(cat = tagId.ifBlank { "全部" }, page = page, size = size)

    companion object {
        const val UA_WEB = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/96.0.4664.110 Safari/537.36"
        private const val PRESET_KEY = "0CoJUm6Qyw8W8jud"
        private const val IV = "0102030405060708"
        private const val PUB_KEY = "010001"
        private const val MODULUS =
            "00e0b509f6259df8642dbc35662901477df22677ec152b5ff68ace615bb7b725152b3ab17a876aea8a5aa76d2e417629ec4ee341f56135fccf695280104e0312ecbda92557c93870114af6c9d05c4f7f0c3685b7a46bee255932575cce10b424d813cfe4875d3e82047b97ddef52741d546b8e289dc6935b3ece0462db0a22b8e7"
        private const val ALNUM = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
        private const val ARTIST_PAGE_SIZE = 100
        private const val SEARCH_PAGE_SIZE = 20

        internal fun aesCbcBase64(data: ByteArray, key: ByteArray): String {
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(IV.toByteArray(Charsets.UTF_8)))
            return Base64Util.encode(cipher.doFinal(data))
        }

        internal fun rsaEncrypt(secKey: String): String {
            val reversed = secKey.reversed().toByteArray(Charsets.UTF_8)
            val m = BigInteger(1, reversed)
            val e = BigInteger(PUB_KEY, 16)
            val n = BigInteger(MODULUS, 16)
            return m.modPow(e, n).toString(16).padStart(256, '0')
        }

        /** Returns (params, encSecKey) for a weapi request body. */
        internal fun weapiParams(payloadJson: String): Pair<String, String> {
            val secKey = (1..16).map { ALNUM[Random.nextInt(ALNUM.length)] }.joinToString("")
            val enc1 = aesCbcBase64(payloadJson.toByteArray(Charsets.UTF_8), PRESET_KEY.toByteArray(Charsets.UTF_8))
            val enc2 = aesCbcBase64(enc1.toByteArray(Charsets.UTF_8), secKey.toByteArray(Charsets.UTF_8))
            return enc2 to rsaEncrypt(secKey)
        }
    }

    private suspend fun weapiPost(path: String, payload: JsonObject): JsonObject = withContext(Dispatchers.IO) {
        val payloadText = Json.encodeToString(JsonObject.serializer(), payload)
        val (params, encSecKey) = weapiParams(payloadText)
        val body = "params=${URLEncoder.encode(params, "UTF-8")}&encSecKey=$encSecKey"
        val req = Request.Builder()
            .url("https://music.163.com/weapi$path?csrf_token=")
            .header("User-Agent", UA_WEB)
            .header("Referer", "https://music.163.com/")
            .header("Cookie", loginCookieHeader("os=ios; appVersion=9.0.66; osVersion=16.0"))
            .header("Content-Type", "application/x-www-form-urlencoded")
            .post(body.toRequestBody("application/x-www-form-urlencoded".toMediaType()))
            .build()
        http.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful || text.isBlank()) throw IllegalStateException("HTTP ${resp.code}")
            json.parseToJsonElement(text.trim()).obj() ?: JsonObject(emptyMap())
        }
    }

    private suspend fun cloudSearch(query: String, type: Int, page: Int): JsonObject? {
        val payload = buildJsonObject {
            put("s", query)
            put("type", type)
            put("limit", 20)
            put("offset", page * 20)
            put("total", true)
            put("csrf_token", "")
        }
        return try {
            weapiPost("/cloudsearch/pc", payload)
        } catch (e: Exception) {
            SourceLog.w(e, "netease cloudsearch type=%d failed", type)
            null
        }
    }

    /** Plain unencrypted GET (the v1 api endpoints accept a mobile cookie without weapi encryption). */
    private suspend fun neteaseGet(url: String): JsonObject = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", UA_WEB)
            .header("Referer", "https://music.163.com/")
            .header("Cookie", loginCookieHeader("os=ios; appVersion=9.0.66"))
            .get()
            .build()
        http.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful || text.isBlank()) throw IllegalStateException("HTTP ${resp.code}")
            json.parseToJsonElement(text.trim()).obj() ?: JsonObject(emptyMap())
        }
    }

    /** Base cookie plus the user's login session cookie (e.g. MUSIC_U), when signed in. */
    private fun loginCookieHeader(base: String): String {
        val login = session.current()?.trim()?.takeIf { it.isNotEmpty() } ?: return base
        return SourceSession.mergeCookies(base, login)
    }

    // ---------- QR login (music.163.com/login/qr/*) ----------

    /** Plain GET that also returns Set-Cookie headers (the QR check carries MUSIC_U on 803). */
    private suspend fun neteaseGetWithCookies(url: String): Pair<JsonObject, List<String>> =
        withContext(Dispatchers.IO) {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", UA_WEB)
                .header("Referer", "https://music.163.com/")
                .header("Cookie", loginCookieHeader("os=pc; appVersion=10.0.0"))
                .get()
                .build()
            http.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful || text.isBlank()) throw IllegalStateException("HTTP ${resp.code}")
                (json.parseToJsonElement(text.trim()).obj() ?: JsonObject(emptyMap())) to
                    resp.headers.values("Set-Cookie")
            }
        }

    private fun cookiePairs(headers: List<String>): String =
        headers.mapNotNull { it.substringBefore(';').trim().takeIf { p -> p.contains('=') } }
            .joinToString("; ")

    override suspend fun qrLoginCreate(): QrLogin? {
        val ts = System.currentTimeMillis()
        val (keyRoot, _) = try {
            neteaseGetWithCookies("https://music.163.com/login/qr/key?type=1&timestamp=$ts")
        } catch (e: Exception) {
            SourceLog.w(e, "netease qr key failed")
            return null
        }
        val key = keyRoot.path("data", "unikey")?.str() ?: keyRoot.path("data", "key")?.str()
            ?: return null
        val (createRoot, _) = try {
            neteaseGetWithCookies(
                "https://music.163.com/login/qr/create?key=${URLEncoder.encode(key, "UTF-8")}" +
                    "&qrimg=true&timestamp=$ts"
            )
        } catch (e: Exception) {
            SourceLog.w(e, "netease qr create failed")
            return null
        }
        val qrimg = createRoot.path("data", "qrimg")?.str()
        return QrLogin(key, qrimg)
    }

    override suspend fun qrLoginCheck(key: String): QrStatus? {
        val ts = System.currentTimeMillis()
        val (root, setCookies) = try {
            neteaseGetWithCookies(
                "https://music.163.com/login/qr/check?key=${URLEncoder.encode(key, "UTF-8")}" +
                    "&timestamp=$ts"
            )
        } catch (e: Exception) {
            SourceLog.w(e, "netease qr check failed")
            return null
        }
        val code = (root.jj("code")?.lng() ?: root.path("data", "code")?.lng() ?: -1L).toInt()
        return when (code) {
            800 -> QrStatus(0) // expired
            801 -> QrStatus(1) // waiting for scan
            802 -> QrStatus(2) // scanned, awaiting confirmation
            803 -> {
                qrCookie = cookiePairs(setCookies)
                QrStatus(4, token = qrCookie)
            }
            else -> QrStatus(-1)
        }
    }

    /** Cookie to persist into the session after a successful QR scan (code 803); null otherwise. */
    override fun qrLoginCookie(status: QrStatus): String? {
        if (status.status != 4) return null
        val fresh = qrCookie?.takeIf { it.isNotBlank() } ?: status.token?.takeIf { it.isNotBlank() }
            ?: return null
        return SourceSession.mergeCookies(session.current(), fresh)
    }

    suspend fun search(query: String, page: Int = 0): List<SongItem> {
        val root = cloudSearch(query, 1, page) ?: return emptyList()
        val arr = root.path("result", "songs")?.arr() ?: return emptyList()
        return arr.mapNotNull { it.obj()?.let { o -> parseNetEaseSong(o) } }
    }

    override suspend fun searchArtists(query: String, page: Int): List<ArtistInfo> {
        val root = cloudSearch(query, 100, page) ?: return emptyList()
        val arr = root.path("result", "artists")?.arr() ?: return emptyList()
        return arr.mapNotNull { it.obj()?.let { o -> parseNetEaseArtist(o) } }
    }

    override suspend fun searchAlbums(query: String, page: Int): List<AlbumInfo> {
        val root = cloudSearch(query, 10, page) ?: return emptyList()
        val arr = root.path("result", "albums")?.arr() ?: return emptyList()
        return arr.mapNotNull { it.obj()?.let { o -> parseNetEaseAlbum(o) } }
    }

    override suspend fun searchPlaylists(query: String, page: Int): List<PlaylistInfo> {
        val root = cloudSearch(query, 1000, page) ?: return emptyList()
        val arr = root.path("result", "playlists")?.arr() ?: return emptyList()
        return arr.mapNotNull { it.obj()?.let { o -> parseNetEasePlaylist(o) } }
    }

    /**
     * Personalized recommended playlists (weapi personalized/playlist).
     * Anonymous-safe: without a login cookie the server returns the generic
     * recommendation feed; "私人雷达" entries are dropped, mirroring SPlayer.
     */
    suspend fun getPersonalizedPlaylists(limit: Int = 30): List<PlaylistInfo> {
        val payload = buildJsonObject {
            put("limit", limit.coerceIn(1, 100))
            put("total", true)
            put("csrf_token", "")
        }
        val root = try {
            weapiPost("/personalized/playlist", payload)
        } catch (e: Exception) {
            SourceLog.w(e, "netease personalized failed")
            return emptyList()
        }
        val arr = root.path("result")?.arr() ?: root.path("data", "result")?.arr() ?: return emptyList()
        return arr.mapNotNull { it.obj()?.let { o -> parseNetEasePlaylist(o) } }
            .filter { !it.title.contains("私人雷达") }
    }

    /** Boutique/high-quality recommended playlists (weapi playlist/highquality/list). */
    suspend fun getRecommendedPlaylists(limit: Int = 30): List<PlaylistInfo> {
        val payload = buildJsonObject {
            put("cat", "全部")
            put("limit", limit)
            put("offset", 0)
            put("total", true)
            put("csrf_token", "")
        }
        val root = try {
            weapiPost("/playlist/highquality/list", payload)
        } catch (e: Exception) {
            SourceLog.w(e, "netease highquality failed")
            return emptyList()
        }
        val arr = root.path("playlists")?.arr() ?: root.path("data", "playlists")?.arr() ?: return emptyList()
        return arr.mapNotNull { it.obj()?.let { o -> parseNetEasePlaylist(o) } }
    }

    /**
     * Category catalogue (weapi playlist/catalogue) shaped for the shared
     * tag-group UI: `categories` maps category id -> group label (语种/风格/
     * 场景/情感/主题), each `sub` entry becomes one tag whose id is the
     * category name used by /playlist/list. A synthetic "全部" group is
     * prepended so the default selection is always available.
     */
    suspend fun getCategoryGroups(): List<KuwoTagGroup> {
        val payload = buildJsonObject {
            put("csrf_token", "")
        }
        val root = try {
            weapiPost("/playlist/catalogue", payload)
        } catch (e: Exception) {
            SourceLog.w(e, "netease catalogue failed")
            return emptyList()
        }
        return parseCategoryGroups(root)
    }

    internal fun parseCategoryGroups(root: JsonObject): List<KuwoTagGroup> {
        val categories = root.jj("categories")?.obj() ?: return emptyList()
        val subs = root.jj("sub")?.arr() ?: return emptyList()
        val byCategory = subs.mapNotNull { it.obj() }.groupBy { o ->
            (o.l("category") ?: o.s("category")?.toLongOrNull() ?: -1L).toString()
        }
        val all = PlaylistInfo(id = "全部", title = "全部", source = Source.NETEASE)
        val groups = categories.mapNotNull { (key, labelEl) ->
            val label = labelEl.str()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val tags = byCategory[key].orEmpty().mapNotNull { o ->
                val name = o.s("name") ?: return@mapNotNull null
                PlaylistInfo(
                    id = name,
                    title = name,
                    thumbnailUrl = null,
                    songCount = (o.l("resourceCount") ?: 0L).toInt(),
                    source = Source.NETEASE
                )
            }.sortedByDescending { it.songCount }
            if (tags.isEmpty()) null else KuwoTagGroup(id = key, name = label, tags = tags)
        }
        if (groups.isEmpty()) return emptyList()
        return listOf(KuwoTagGroup(id = "all", name = "全部", tags = listOf(all))) + groups
    }

    /**
     * Top playlists under a category (weapi playlist/list).
     * [page] is 1-based; offset = (page-1)*size. [order] is "hot" or "new".
     */
    suspend fun getTopPlaylists(cat: String = "全部", page: Int = 1, size: Int = 30, order: String = "hot"): List<PlaylistInfo> {
        val p = page.coerceAtLeast(1)
        val payload = buildJsonObject {
            put("cat", cat.ifBlank { "全部" })
            put("order", if (order == "new") "new" else "hot")
            put("limit", size.coerceIn(1, 100))
            put("offset", (p - 1) * size.coerceIn(1, 100))
            put("total", true)
            put("csrf_token", "")
        }
        val root = try {
            weapiPost("/playlist/list", payload)
        } catch (e: Exception) {
            SourceLog.w(e, "netease top playlist failed cat=%s", cat)
            return emptyList()
        }
        val arr = root.path("playlists")?.arr() ?: root.path("data", "playlists")?.arr() ?: return emptyList()
        return arr.mapNotNull { it.obj()?.let { o -> parseNetEasePlaylist(o) } }
    }

    /**
     * Official toplist charts (weapi toplist/detail). Every entry is a
     * playlist id, so the shared playlist detail screen serves chart songs.
     * Official charts (ToplistType present) come first, matching SPlayer's
     * split where official charts are the primary ranking surface.
     */
    suspend fun getToplist(): List<PlaylistInfo> {
        val payload = buildJsonObject {
            put("csrf_token", "")
        }
        val root = try {
            weapiPost("/toplist/detail", payload)
        } catch (e: Exception) {
            SourceLog.w(e, "netease toplist failed")
            return emptyList()
        }
        val arr = root.path("list")?.arr() ?: return emptyList()
        val parsed = arr.mapNotNull { el ->
            val o = el.obj() ?: return@mapNotNull null
            val info = parseNetEasePlaylist(o) ?: return@mapNotNull null
            info to (o.jj("ToplistType")?.str() != null || o.jj("ToplistType")?.bool() == true || o.s("ToplistType") != null || o.l("ToplistType") != null)
        }
        // Official first, then the rest; stable within each partition.
        return (parsed.filter { it.second }.map { it.first } + parsed.filter { !it.second }.map { it.first })
            .distinctBy { it.id }
    }

    /** NetEase `/api/v1/artist/songs`: native artist song list with a total count.
     *  Falls back to filtered cloudsearch when the endpoint returns nothing. */
    suspend fun getArtistSongs(artistId: String, artistName: String, page: Int = 0): ArtistSongsPage {
        val native = runCatching {
            val root = neteaseGet(
                "https://music.163.com/api/v1/artist/songs?id=$artistId&offset=${page * ARTIST_PAGE_SIZE}" +
                    "&limit=$ARTIST_PAGE_SIZE&order=hot"
            )
            val arr = root.path("songs")?.arr() ?: return@runCatching null
            val songs = arr.mapNotNull { it.obj()?.let { o -> parseNetEaseSong(o) } }
            if (songs.isEmpty()) return@runCatching null
            val total = (root.l("total") ?: 0L).toInt()
            val more = root.path("more")?.toString() == "true" || total > (page + 1) * ARTIST_PAGE_SIZE
            ArtistSongsPage(
                songs = songs,
                continuation = if (songs.isNotEmpty() && (more || songs.size >= ARTIST_PAGE_SIZE)) "more" else null,
                total = total.takeIf { it > 0 }
            )
        }.onFailure { e -> SourceLog.w(e, "netease artist songs failed id=%s", artistId) }.getOrNull()
        if (native != null) return native
        val raw = search(artistName, page)
        val byId = raw.filter { s -> s.artists.any { it.id == artistId } }
        val songs = byId.ifEmpty { raw }
        return ArtistSongsPage(
            songs = songs,
            continuation = if (raw.size >= SEARCH_PAGE_SIZE && songs.isNotEmpty()) "more" else null,
            total = null
        )
    }

    suspend fun getPlaylistDetail(id: String): Pair<PlaylistInfo, List<SongItem>> {
        val idNum = id.toLongOrNull()
        val payload = buildJsonObject {
            if (idNum != null) put("id", idNum) else put("id", id)
            put("n", 1000)
            put("s", 0)
            put("csrf_token", "")
        }
        val root = try {
            weapiPost("/v6/playlist/detail", payload)
        } catch (e: Exception) {
            SourceLog.w(e, "netease playlist detail failed id=%s", id)
            return PlaylistInfo(id, "歌单", source = Source.NETEASE) to emptyList()
        }
        val pl = root.jj("playlist")?.obj()
        val info = pl?.let { parseNetEasePlaylist(it) } ?: PlaylistInfo(id, "歌单", source = Source.NETEASE)
        var songs = pl?.jj("tracks")?.arr()?.mapNotNull { it.obj()?.let { o -> parseNetEaseSong(o) } } ?: emptyList()
        val total = pl?.l("trackCount")?.toInt() ?: songs.size
        if (songs.size < total) {
            val trackIds = pl?.jj("trackIds")?.arr()?.mapNotNull { it.obj()?.l("id") } ?: emptyList()
            val have = songs.map { it.id }.toSet()
            val missing = trackIds.filter { it.toString() !in have }
            if (missing.isNotEmpty()) {
                songs = songs + fetchSongsByIds(missing)
            }
        }
        return info.copy(songCount = if (total > 0) total else songs.size) to songs
    }

    private suspend fun fetchSongsByIds(ids: List<Long>): List<SongItem> {
        val out = mutableListOf<SongItem>()
        for (chunk in ids.chunked(500)) {
            val c = chunk.joinToString(prefix = "[", postfix = "]") { "{\"id\":$it}" }
            val payload = buildJsonObject {
                put("id", 0)
                put("c", c)
                put("csrf_token", "")
            }
            try {
                val root = weapiPost("/v1/song/detail", payload)
                val arr = root.jj("songs")?.arr() ?: continue
                arr.mapNotNull { it.obj()?.let { o -> parseNetEaseSong(o) } }.let { out.addAll(it) }
            } catch (e: Exception) {
                SourceLog.w(e, "netease song detail chunk failed")
            }
        }
        return out
    }

    suspend fun getAlbumSongs(id: String): Pair<AlbumInfo, List<SongItem>> {
        val idNum = id.toLongOrNull()
        val payload = buildJsonObject {
            if (idNum != null) put("id", idNum) else put("id", id)
            put("csrf_token", "")
        }
        val root = try {
            weapiPost("/v1/album/$id", payload)
        } catch (e: Exception) {
            SourceLog.w(e, "netease album failed id=%s", id)
            return AlbumInfo(id, "专辑") to emptyList()
        }
        val albumObj = root.jj("album")?.obj()
        val info = albumObj?.let { parseNetEaseAlbumFull(it) } ?: AlbumInfo(id, "专辑")
        val songs = root.jj("songs")?.arr()?.mapNotNull { it.obj()?.let { o -> parseNetEaseSong(o) } } ?: emptyList()
        return info to songs
    }

    suspend fun getPlayUrl(id: String, level: String = "exhigh"): String? {
        val payload = buildJsonObject {
            put("ids", "[$id]")
            put("level", level)
            put("encodeType", "flac")
            put("csrf_token", "")
        }
        val root = try {
            weapiPost("/song/url/v1", payload)
        } catch (e: Exception) {
            SourceLog.w(e, "netease play url failed id=%s", id)
            return null
        }
        val arr = root.jj("data")?.arr() ?: return null
        return arr.firstOrNull()?.obj()?.jj("url")?.str()?.takeIf { it.isNotBlank() }
    }

    internal fun parseNetEaseSong(o: JsonObject): SongItem? {
        val id = o.l("id") ?: o.s("id")?.toLongOrNull() ?: return null
        val title = o.s("name", "title") ?: return null
        val artists = (o.jj("artists")?.arr() ?: o.jj("ar")?.arr())?.mapNotNull { a ->
            val ao = a.obj() ?: return@mapNotNull null
            val name = ao.s("name") ?: return@mapNotNull null
            ArtistRef(ao.l("id")?.toString(), name)
        }?.filter { it.name.isNotBlank() } ?: emptyList()
        val albumObj = (o.jj("album") ?: o.jj("al"))?.obj()
        val albumName = albumObj?.s("name", "title")
        val albumId = albumObj?.l("id")?.toString()
        val thumb = albumObj?.s("picUrl", "blurPicUrl")
        val durMs = o.l("dt") ?: o.l("duration") ?: -1L
        val duration = if (durMs > 1000) durMs / 1000 else durMs
        val trackNumber = (o.l("no") ?: 0L).toInt()
        val albumArtist = (albumObj?.jj("artists")?.arr() ?: albumObj?.jj("ar")?.arr())
            ?.mapNotNull { it.obj()?.s("name") }?.filter { it.isNotBlank() }
            ?.joinToString(", ")?.ifBlank { null }
        val releaseYear = albumObj?.l("publishTime")?.let { ms ->
            Calendar.getInstance().apply {
                timeInMillis = if (ms < 100000000000L) ms * 1000 else ms
            }.get(Calendar.YEAR)
        }?.takeIf { it in 1900..2100 } ?: 0
        return SongItem(
            id = id.toString(),
            title = title,
            duration = duration,
            artists = artists,
            album = albumId?.let { AlbumRef(it, albumName) } ?: albumName?.let { AlbumRef(null, it) },
            thumbnailUrl = thumb,
            source = Source.NETEASE,
            artistText = artists.joinToString(", ") { it.name }.ifBlank { null },
            trackNumber = trackNumber,
            albumArtist = albumArtist,
            releaseYear = releaseYear
        )
    }

    internal fun parseNetEaseArtist(o: JsonObject): ArtistInfo? {
        val id = o.l("id")?.toString() ?: o.s("id") ?: return null
        val name = o.s("name") ?: return null
        val musicSize = o.l("musicSize", "songCount")
        return ArtistInfo(
            id = id,
            name = name,
            thumbnailUrl = o.s("picUrl", "img1v1Url", "pic"),
            songCountText = musicSize?.let { "${it}首歌曲" },
            songCount = musicSize?.toInt()
        )
    }

    internal fun parseNetEaseAlbum(o: JsonObject): AlbumInfo? {
        val id = o.l("id")?.toString() ?: o.s("id") ?: return null
        val title = o.s("name", "title") ?: return null
        val year = o.l("publishTime")?.let { ms ->
            Calendar.getInstance().apply { timeInMillis = ms }
                .get(Calendar.YEAR)
        }
        return AlbumInfo(
            id = id, title = title, year = year,
            thumbnailUrl = o.s("picUrl", "img1v1Url", "pic"),
            songCount = o.l("size")?.toInt() ?: 0
        )
    }

    private fun parseNetEaseAlbumFull(o: JsonObject): AlbumInfo? {
        val base = parseNetEaseAlbum(o) ?: return null
        val desc = o.s("description", "desc", "briefDesc")
        return base.copy(description = desc, songCount = o.l("size")?.toInt() ?: base.songCount)
    }

    internal fun parseNetEasePlaylist(o: JsonObject): PlaylistInfo? {
        val id = o.l("id")?.toString() ?: o.s("id") ?: return null
        val title = o.s("name", "title") ?: return null
        val creator = o.jj("creator")?.obj()?.s("nickname", "userName")
        return PlaylistInfo(
            id = id,
            title = title,
            author = creator,
            thumbnailUrl = o.s("coverImgUrl", "picUrl", "pic", "img"),
            songCount = o.l("trackCount", "songCount")?.toInt() ?: 0,
            playCount = o.l("playCount", "playcount") ?: 0L,
            source = Source.NETEASE
        )
    }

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
