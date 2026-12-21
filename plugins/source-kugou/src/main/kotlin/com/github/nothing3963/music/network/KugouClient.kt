package com.github.nothing3963.music.network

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
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import com.github.nothing3963.music.network.SevenAInkClient
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.UUID

/**
 * Kugou client (fallback source): songsearch search + trackercdn/getdata play-url.
 * Search endpoint/fields and tracker key formula follow public musicdl behaviour.
 */
class KugouClient(
    private val http: OkHttpClient = OkHttpClient(),
    injectedSession: SourceSession? = null
) : SongSource, QrLoginProvider {

    override val session: SourceSession =
        injectedSession ?: SourceSession(Source.KUGOU, "kugouCookie", "https://www.kugou.com/", listOf("https://www.kugou.com", "https://m.kugou.com", "https://login-user.kugou.com"))
    private data class KugouAuth(
        val token: String,
        val userid: String,
        val cookie: String,
        val dfid: String,
        val mid: String
    )
    /** Live 7A-import toggle injected by [KugouDescriptor] from HostHooks. */
    var use7aApi: () -> Boolean = { false }

    /** Live ignore-when-logged-out toggle injected by [KugouDescriptor] from HostHooks. */
    var ignoreWhenLoggedOut: () -> Boolean = { false }

    private fun ignoredWhileLoggedOut(): Boolean = !isLoggedIn() && ignoreWhenLoggedOut()

    private fun isLoggedIn(): Boolean = kugouAuth() != null

    private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

    override val source: Source = Source.KUGOU
    override val capabilities: Set<Capability> = setOf(
        Capability.SONGS, Capability.ARTISTS, Capability.PLAYLISTS, Capability.PLAY_URL, Capability.LYRICS
    )


    // SongSource delegations to the Kugou-specific primitives below.
    override suspend fun searchSongs(query: String, page: Int, continuation: String?): Pair<List<SongItem>, String?> =
        if (ignoredWhileLoggedOut()) {
            NetLog.log("kugou search skipped: not logged in (ignore toggle on)")
            emptyList<SongItem>() to null
        } else search(query, page) to null

    override suspend fun artistSongs(id: String?, name: String, page: Int): List<SongItem> =
        if (ignoredWhileLoggedOut()) emptyList() else getArtistSongs(id, name, page).songs

    override suspend fun artistSongsPage(id: String?, name: String, page: Int, continuation: String?, nameHint: String?): ArtistSongsPage =
        if (ignoredWhileLoggedOut()) ArtistSongsPage(emptyList(), null)
        else getArtistSongs(id, nameHint ?: name, page)

    /**
     * Playlist from a Kugou share link (`m.kugou.com/songlist/gcid_.../`). The public
     * page embeds only a preview of the list; the rest requires a logged-in client.
     *
     * With the 7A toggle on, the whole list is fetched from the third-party
     * 7A API first (no login); any failure falls back to the official path.
     * With the ignore-when-logged-out toggle on, a logged-out import is
     * skipped without any request.
     */
    override suspend fun playlistDetail(id: String, name: String): Pair<PlaylistInfo?, List<SongItem>> {
        val gcid = id.takeIf { it.startsWith("gcid_") } ?: "gcid_$id"
        if (ignoredWhileLoggedOut()) {
            NetLog.log("kugou songlist gcid=$gcid skipped: not logged in (ignore toggle on)")
            return null to emptyList()
        }
        if (use7aApi()) {
            val via7a = try {
                importVia7aApi("https://m.kugou.com/songlist/$gcid", name)
            } catch (e: Exception) {
                NetLog.log("kugou songlist 7a EXC ${e.javaClass.simpleName}: ${e.message}")
                null
            }
            if (via7a != null && via7a.second.isNotEmpty()) {
                NetLog.log("kugou songlist gcid=$gcid via7a n=${via7a.second.size}")
                return via7a
            }
        }
        val html = try {
            // Desktop UA redirects this page to a shell without the embedded song data.
            getText("https://m.kugou.com/songlist/$gcid/", mapOf("User-Agent" to H5_UA))
        } catch (e: Exception) {
            SourceLog.w(e, "kugou songlist failed gcid=%s", gcid)
            return null to emptyList()
        }
        val output = extractWindowOutput(html) ?: return null to emptyList()
        val root = runCatching { parseJson(output) }.getOrNull()?.obj() ?: return null to emptyList()
        val info = root.jj("info")?.obj() ?: return null to emptyList()
        val listInfo = info.jj("listinfo")?.obj()
        val songs = info.jj("songs")?.arr()
            ?.mapNotNull { it.obj()?.let { o -> parseSonglistSong(o) } }.orEmpty()
        val playlist = PlaylistInfo(
            id = gcid,
            title = listInfo?.s("name")?.ifBlank { name } ?: name,
            thumbnailUrl = listInfo?.s("pic")?.replace("{size}", "240"),
            songCount = songs.size,
            source = Source.KUGOU
        )
        val total = listInfo?.s("count")?.toIntOrNull() ?: 0
        val ownerUid = listInfo?.s("list_create_userid")?.toLongOrNull() ?: 0L
        val pageIsDef = listInfo?.s("is_def")?.toIntOrNull() ?: 0
        val auth = kugouAuth()
        NetLog.log("kugou songlist gcid=$gcid total=$total public=${songs.size} auth=${if (auth != null) 1 else 0}")
        if (auth != null) {
            val full = try {
                authenticatedSongs(auth, gcid, playlist.title, total, ownerUid, pageIsDef)
            } catch (e: Exception) {
                NetLog.log("kugou songlist auth EXC ${e.javaClass.simpleName}: ${e.message}")
                emptyList()
            }
            NetLog.log("kugou songlist full=${full.size}")
            if (full.size > songs.size) return playlist.copy(songCount = full.size) to full
        }
        return playlist to songs
    }

    /**
     * Fetches a playlist through the third-party 7A API
     * (`api.7a.ink/ppmusic/kg_qq_aComComposerKtoserKti.php?url=<encoded share url>`), which
     * needs no login cookie. Returns null on any failure so the caller can
     * fall back to the official path. The 7A payload only carries
     * name/artist/album text (no hash), so imported songs cannot play
     * through Kugou directly and resolve later by title/artist matching.
     */
    internal suspend fun importVia7aApi(shareUrl: String, nameHint: String): Pair<PlaylistInfo?, List<SongItem>>? =
        SevenAInkClient(http).fetchPlaylist(shareUrl, nameHint, Source.KUGOU, "kugou")

    /** One song from the songlist page's `window.$output` JSON. */
    internal fun parseSonglistSong(o: JsonObject): SongItem? {
        val hash = o.s("hash") ?: return null
        val albumId = o.s("album_id").orEmpty()
        val singers = o.jj("singerinfo")?.arr()?.mapNotNull { el ->
            val so = el.obj() ?: return@mapNotNull null
            val n = so.s("name") ?: return@mapNotNull null
            ArtistRef(so.l("id")?.toString(), n)
        }.orEmpty()
        val rawName = o.s("name") ?: return null
        val title = rawName.indexOf(" - ").takeIf { it > 0 }?.let { i ->
            val prefix = rawName.substring(0, i)
            if (singers.any { prefix.contains(it.name) }) rawName.substring(i + 3) else null
        } ?: rawName
        val albumInfo = o.jj("albuminfo")?.obj()
        val albumName = albumInfo?.s("name")
        val album = albumInfo?.s("id")?.takeIf { it.isNotBlank() && it != "0" }?.let { AlbumRef(it, albumName) }
            ?: albumName?.let { AlbumRef(null, it) }
        val cover = (o.s("cover") ?: o.jj("trans_param")?.obj()?.s("union_cover"))
            ?.replace("{size}", "240")
        return SongItem(
            id = "$hash|$albumId||",
            title = title,
            duration = (o.l("timelen") ?: 0L) / 1000,
            artists = singers,
            album = album,
            thumbnailUrl = cover,
            source = Source.KUGOU,
            artistText = singers.joinToString(", ") { it.name }.ifBlank { null }
        )
    }

    /** One song from the cloud-list `get_list_all_file_v3` response. */
    internal fun parseAllFileSong(o: JsonObject): SongItem? {
        val hash = o.s("hash") ?: return null
        val rawName = o.s("name") ?: o.s("filename") ?: o.s("songname") ?: return null
        var title = rawName
        val ext = o.s("extname") ?: rawName.substringAfterLast('.', "")
        if (ext.isNotEmpty() && title.endsWith(".$ext", ignoreCase = true)) {
            title = title.dropLast(ext.length + 1)
        }
        val singers = o.jj("singerinfo")?.arr()?.mapNotNull { el ->
            val so = el.obj() ?: return@mapNotNull null
            val n = so.s("name") ?: return@mapNotNull null
            ArtistRef(so.l("id")?.toString(), n)
        }.orEmpty()
        title.indexOf(" - ").takeIf { it > 0 }?.let { i ->
            val prefix = title.substring(0, i)
            if (singers.any { prefix.contains(it.name) }) title = title.substring(i + 3)
        }
        val albumInfo = o.jj("albuminfo")?.obj()
        val albumId = o.s("album_id") ?: albumInfo?.s("id")
        val albumName = albumInfo?.s("name")
        val cover = (o.s("cover") ?: o.jj("trans_param")?.obj()?.s("union_cover"))
            ?.replace("{size}", "240")
        return SongItem(
            id = "$hash|${albumId.orEmpty()}||",
            title = title,
            duration = (o.l("timelen") ?: 0L) / 1000,
            artists = singers,
            album = albumId?.let { AlbumRef(it, albumName) } ?: albumName?.let { AlbumRef(null, it) },
            thumbnailUrl = cover,
            source = Source.KUGOU,
            artistText = singers.joinToString(", ") { it.name }.ifBlank { null },
            trackNumber = (o.l("sort") ?: 0L).toInt(),
            releaseYear = o.s("publish_date")?.take(4)?.toIntOrNull() ?: 0
        )
    }

    /** Extracts the balanced `window.$output = {...}` JSON object embedded in the page. */
    private fun extractWindowOutput(html: String): String? {
        val marker = html.indexOf("window.\$output")
        if (marker < 0) return null
        val eq = html.indexOf('=', marker)
        if (eq < 0) return null
        val start = html.indexOf('{', eq)
        if (start < 0) return null
        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until html.length) {
            val c = html[i]
            if (inString) {
                when {
                    escaped -> escaped = false
                    c == '\\' -> escaped = true
                    c == '"' -> inString = false
                }
            } else when (c) {
                '"' -> inString = true
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return html.substring(start, i + 1)
                }
            }
        }
        return null
    }

    override suspend fun lyrics(item: SongItem): ParsedLyrics? {
        val artist = item.artists.joinToString(", ") { it.name }.ifBlank { item.artistText ?: "" }
        return LyricsClient(http).kugou(item.title, artist, if (item.duration > 0) item.duration else -1L)
    }

    override suspend fun playUrl(id: String, quality: String?): String? {
        val parts = id.split("|")
        val hash = when (quality?.uppercase()) {
            "HIGH" -> parts.getOrNull(2)?.takeIf { it.isNotBlank() }
            "LOSSLESS" -> parts.getOrNull(3)?.takeIf { it.isNotBlank() } ?: parts.getOrNull(2)?.takeIf { it.isNotBlank() }
            else -> null
        } ?: parts.getOrNull(0) ?: return null
        return getPlayUrlInternal(hash, parts.getOrNull(1) ?: "")
    }

    private suspend fun getText(url: String, headers: Map<String, String> = emptyMap()): String =
        withContext(Dispatchers.IO) {
            val rb = Request.Builder().url(url)
            if (!headers.containsKey("Referer")) rb.header("Referer", "https://www.kugou.com/")
            val cookie = rawCookie()
            if (cookie != null && !headers.containsKey("Cookie") && url.contains("kugou.com")) rb.header("Cookie", cookie)
            headers.forEach { (k, v) -> if (v.isNotEmpty()) rb.header(k, v) }
            http.newCall(rb.build()).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}: $url")
                body
            }
        }

    private fun parseJson(text: String) = json.parseToJsonElement(text.trim())

    suspend fun search(query: String, page: Int = 0): List<SongItem> {
        val enc = URLEncoder.encode(query, "UTF-8")
        val url = "https://songsearch.kugou.com/song_search_v2?callback=&keyword=$enc&page=${page + 1}&pagesize=20&userid=-1&clientver=&platform=WebFilter&filter=2&iscorrection=1&privilege_filter=0&album_img_width=240&album_img_height=240"
        val root = parseJson(getText(url, mapOf("User-Agent" to UA_WEB))).obj() ?: return emptyList()
        val arr = root.path("data", "lists")?.arr() ?: root.path("data", "info")?.arr() ?: return emptyList()
        return arr.mapNotNull { it.obj()?.let { o -> parseKugouSong(o) } }
    }

    internal fun parseKugouSong(o: JsonObject): SongItem? {
        val hash = o.s("FileHash", "hash") ?: return null
        val albumId = o.s("AlbumID", "album_id") ?: ""
        val title = o.s("SongName", "songname") ?: o.s("FileName", "filename")?.substringAfter(" - ") ?: return null
        val singers = o.jj("Singers")?.arr()?.mapNotNull { s ->
            val so = s.obj() ?: return@mapNotNull null
            val name = so.s("name") ?: return@mapNotNull null
            ArtistRef(so.l("id")?.toString(), name)
        }?.filter { it.name.isNotBlank() }
        val artists = if (!singers.isNullOrEmpty()) singers else {
            val fileArtist = o.s("FileName", "filename")
                ?.takeIf { it.contains(" - ") }
                ?.substringBefore(" - ")
                ?.trim()
                ?.takeIf { it.isNotBlank() }
            val single = o.s("SingerName", "singername") ?: fileArtist
            val sid = o.jj("SingerId")?.arr()?.firstOrNull()?.lng()?.toString()
            splitArtistNames(single).let { names ->
                names.map { ArtistRef(if (names.size == 1) sid else null, it) }
            }
        }
        val album = o.s("AlbumName", "album_name")
        val dur = o.l("Duration", "duration") ?: -1L
        // Singer-song payloads carry no top-level Image/AlbumImage; the cover lives under
        // trans_param.union_cover (still a `{size}` placeholder URL).
        val cover = o.s("Image", "AlbumImage", "imgurl", "ImgUrl", "pic")
            ?: o.jj("trans_param")?.obj()?.s("union_cover")
        val img = cover
            ?.replace("{size}", "240")
            ?.replaceFirst("http://imge.kugou.com", "https://imge.kugou.com")
        val releaseYear = (o.s("Year", "year", "PublishDate", "publishdate")?.take(4)?.toIntOrNull()
            ?: o.l("Year", "year")?.toInt())
            ?.takeIf { it in 1900..2100 } ?: 0
        val track = (o.l("Track", "track", "TrackNo") ?: 0L).toInt()
        return SongItem(
            id = "$hash|$albumId|${o.s("HQFileHash") ?: ""}|${o.s("SQFileHash") ?: ""}",
            title = title,
            duration = dur,
            artists = artists,
            album = albumId.takeIf { it.isNotBlank() }?.let { AlbumRef(it, album) } ?: album?.let { AlbumRef(null, it) },
            thumbnailUrl = img,
            source = Source.KUGOU,
            artistText = artists.joinToString(", ") { it.name }.ifBlank { o.s("SingerName") },
            trackNumber = track,
            releaseYear = releaseYear
        )
    }

    suspend fun getPlayUrl(id: String): String? {
        val parts = id.split("|")
        val hash = parts.getOrNull(0) ?: return null
        return getPlayUrlInternal(hash, parts.getOrNull(1) ?: "")
    }

    private suspend fun getPlayUrlInternal(hash: String, albumId: String): String? {
        val mid = UUID.randomUUID().toString().replace("-", "")
        try {
            val key = md5Hex(hash + "kgcloudv2")
            val text = getText(
                "https://trackercdn.kugou.com/i/v2/?cdnBackup=1&behavior=download&pid=1&cmd=21&appid=1001&hash=$hash&key=$key&mid=$mid",
                mapOf("User-Agent" to UA_WEB)
            )
            val url = parsePlayUrlText(text)
            NetLog.log("kugou tracker hash=$hash url=${url?.take(80)} body=${text.take(200)}")
            if (url != null) return url
        } catch (e: Exception) {
            NetLog.log("kugou tracker EXC ${e.javaClass.simpleName}: ${e.message}")
            SourceLog.w(e, "kugou tracker failed hash=%s", hash)
        }
        try {
            val text = getText(
                "https://wwwapi.kugou.com/yy/index.php?r=play/getdata&hash=$hash&album_id=$albumId&mid=$mid",
                mapOf("User-Agent" to UA_WEB, "Referer" to "https://www.kugou.com/")
            )
            val url = parsePlayUrlText(text)
            NetLog.log("kugou getdata hash=$hash url=${url?.take(80)} body=${text.take(200)}")
            if (url != null) return url
        } catch (e: Exception) {
            NetLog.log("kugou getdata EXC ${e.javaClass.simpleName}: ${e.message}")
            SourceLog.w(e, "kugou getdata failed hash=%s", hash)
        }
        return null
    }

    internal fun parsePlayUrlText(text: String): String? {
        val root = runCatching { parseJson(text) }.getOrNull() ?: return null
        val candidates = listOf(
            root.path("data", "url"),
            root.path("data", "backup_url"),
            root.path("data", "backupUrl"),
            root.path("data", "play_url"),
            root.path("data", "play_backup_url"),
            root.path("data", "backupMp3Url"),
            root.path("url"),
            root.path("backup_url")
        )
        for (c in candidates) {
            val s = when (c) {
                is JsonArray -> c.firstOrNull()?.str()
                else -> c?.str()
            }
            if (!s.isNullOrBlank() && s.startsWith("http")) return s
        }
        return null
    }

    /**
     * Kugou's singer search only returns id+name, so each hit is enriched through `/api/v3/singer/info`
     * for the portrait + song count shown on the artist card. Falls back to deriving artists from
     * song search when the singer endpoints are unavailable.
     */
    override suspend fun searchArtists(query: String, page: Int): List<ArtistInfo> {
        if (ignoredWhileLoggedOut()) {
            NetLog.log("kugou artist search skipped: not logged in (ignore toggle on)")
            return emptyList()
        }
        val native = runCatching { kugouSingerSearch(query, page) }
            .onFailure { e -> SourceLog.w(e, "kugou singer search failed q=%s", query) }
            .getOrNull()
        if (!native.isNullOrEmpty()) return native
        val songs = search(query, page)
        val seen = LinkedHashMap<String, ArtistInfo>()
        for (song in songs) {
            for (a in song.artists) {
                val key = a.id ?: a.name
                if (!seen.containsKey(key)) {
                    seen[key] = ArtistInfo(id = key, name = a.name)
                }
            }
        }
        return seen.values.toList()
    }

    private suspend fun kugouSingerSearch(query: String, page: Int): List<ArtistInfo> {
        val enc = URLEncoder.encode(query, "UTF-8")
        val url = "https://mobiles.kugou.com/api/v3/search/singer" +
            "?format=json&keyword=$enc&page=${page + 1}&pagesize=$SEARCH_PAGE_SIZE&showtype=1"
        val root = parseJson(getText(url, mapOf("User-Agent" to UA_WEB))).obj() ?: return emptyList()
        val arr = root.path("data")?.arr() ?: root.path("data", "info")?.arr() ?: return emptyList()
        val hits = arr.mapNotNull { el ->
            val o = el.obj() ?: return@mapNotNull null
            val id = o.l("singerid", "id")?.toString()?.takeIf { it.isNotBlank() && it != "0" }
            val name = o.s("singername", "name")?.takeIf { it.isNotBlank() }
            if (id != null && name != null) id to name else null
        }
        if (hits.isEmpty()) return emptyList()
        return coroutineScope {
            hits.map { (id, name) ->
                async {
                    runCatching { kugouSingerInfo(id, name) }.getOrElse { ArtistInfo(id = id, name = name) }
                }
            }.awaitAll()
        }
    }

    /** `/api/v3/singer/info` carries the portrait (with a `{size}` placeholder) and songcount. */
    private suspend fun kugouSingerInfo(id: String, name: String): ArtistInfo {
        val url = "https://mobiles.kugou.com/api/v3/singer/info?singerid=$id"
        val data = parseJson(getText(url, mapOf("User-Agent" to UA_WEB))).obj()?.path("data")?.obj()
            ?: return ArtistInfo(id = id, name = name)
        val image = data.s("imgurl", "image", "pic")
            ?.replace("{size}", "400")
            ?.let { if (it.startsWith("http://")) "https://" + it.removePrefix("http://") else it }
            ?.takeIf { it.startsWith("https://") }
        val count = data.l("songcount", "song_count")?.toInt()?.takeIf { it > 0 }
        return ArtistInfo(
            id = id,
            name = data.s("singername") ?: name,
            thumbnailUrl = image,
            songCount = count,
            songCountText = count?.let { "${it}首歌曲" }
        )
    }

    /**
     * Kugou mobile `/api/v3/singer/song`: resolves a singer id by name search, then fetches
     * native singer songs with a total count. Falls back to filtered song search when
     * either step fails or the native list is empty.
     */
    suspend fun getArtistSongs(artistId: String?, artistName: String, page: Int = 0): ArtistSongsPage {
        val mid = artistId?.takeIf { it.isNotBlank() } ?: resolveSingerId(artistName)
        val native = if (mid != null) runCatching {
            val url = "https://mobiles.kugou.com/api/v3/singer/song" +
                "?singerid=$mid&page=${page + 1}&pagesize=$ARTIST_PAGE_SIZE&plat=0&version=8000"
            val root = parseJson(getText(url, mapOf("User-Agent" to UA_WEB))).obj()
                ?: return@runCatching null
            val data = root.path("data")?.obj() ?: root
            val arr = data.jj("info")?.arr() ?: return@runCatching null
            val songs = arr.mapNotNull { el -> el.obj()?.let { o -> parseKugouSong(o) } }
            if (songs.isEmpty()) return@runCatching null
            val total = (data.l("total", "songcount", "song_count") ?: 0L).toInt()
            ArtistSongsPage(
                songs = songs,
                continuation = if (total > (page + 1) * ARTIST_PAGE_SIZE || songs.size >= ARTIST_PAGE_SIZE) "more" else null,
                total = total.takeIf { it > 0 }
            )
        }.onFailure { e -> SourceLog.w(e, "kugou artist songs failed mid=%s", mid) }.getOrNull() else null
        if (native != null) return native
        val raw = search(artistName, page)
        val byName = raw.filter { s ->
            s.artists.any { it.name.equals(artistName, ignoreCase = true) } ||
                (s.artistText?.contains(artistName, ignoreCase = true) == true)
        }
        val songs = byName.ifEmpty { raw }
        return ArtistSongsPage(
            songs = songs,
            continuation = if (raw.size >= SEARCH_PAGE_SIZE && songs.isNotEmpty()) "more" else null,
            total = null
        )
    }

    /** Resolve a Kugou singer id from a name via the suggest/search API; null when unavailable. */
    private suspend fun resolveSingerId(name: String): String? = try {
        val enc = URLEncoder.encode(name, "UTF-8")
        val url = "https://songsearch.kugou.com/song_search_v2?keyword=$enc&page=1&pagesize=10&platform=WebFilter"
        val root = parseJson(getText(url, mapOf("User-Agent" to UA_WEB))).obj() ?: return null
        val arr = root.path("data", "lists")?.arr() ?: root.path("data", "info")?.arr() ?: return null
        arr.firstNotNullOfOrNull { el ->
            val o = el.obj() ?: return@firstNotNullOfOrNull null
            val singers = o.jj("Singers")?.arr()
            val exact = singers?.firstNotNullOfOrNull { s ->
                val so = s.obj() ?: return@firstNotNullOfOrNull null
                val n = so.s("name") ?: return@firstNotNullOfOrNull null
                if (n.equals(name, ignoreCase = true)) so.l("id")?.toString() else null
            }
            exact
        }
    } catch (e: Exception) {
        SourceLog.w(e, "kugou singer lookup failed name=%s", name)
        null
    }

    /** Current login cookie (null until the user signs in or pastes one). */
    private fun rawCookie(): String? = session.current()

    /** Parsed Kugou credentials from the pasted cookie. */
    private fun kugouAuth(): KugouAuth? {
        val raw = rawCookie() ?: return null
        val map = raw.split(';').mapNotNull { part ->
            val i = part.indexOf('=')
            if (i <= 0) null else part.substring(0, i).trim().lowercase() to part.substring(i + 1).trim()
        }.toMap()
        // The web login stores its credentials in kugoo/kugooid/t rather than token/userid.
        val nested = nestedCookie(map["kugoo"])
        val tokenKey = when {
            !map["token"].isNullOrEmpty() -> "token"
            !nested["token"].isNullOrEmpty() -> "kugoo.token"
            !map["t"].isNullOrEmpty() -> "t"
            else -> null
        }
        val token = tokenKey?.let {
            when (it) {
                "token" -> map["token"]
                "kugoo.token" -> nested["token"]
                else -> map["t"]
            }
        }
        val useridKey = when {
            !map["userid"].isNullOrEmpty() -> "userid"
            !map["user_id"].isNullOrEmpty() -> "user_id"
            !nested["userid"].isNullOrEmpty() -> "kugoo.userid"
            !map["kugooid"].isNullOrEmpty() -> "kugooid"
            else -> null
        }
        val userid = when (useridKey) {
            "userid" -> map["userid"]
            "user_id" -> map["user_id"]
            "kugoo.userid" -> nested["userid"]
            "kugooid" -> map["kugooid"]
            else -> "0"
        }
        NetLog.log(
            "kugou auth cookieNames=${map.keys.sorted()} tokenKey=${tokenKey ?: "-"} " +
                "useridKey=${useridKey ?: "-"}"
        )
        if (token.isNullOrEmpty()) return null
        return KugouAuth(
            token = token,
            userid = userid ?: "0",
            cookie = raw,
            dfid = map["dfid"] ?: "-",
            mid = map["mid"] ?: map["kg_mid"] ?: DEFAULT_MID
        )
    }

    // ---------- QR login (login-user.kugou.com web API) ----------


    /** Requests a login QR code (status 1 = waiting, 2 = scanned, 4 = success, 0 = expired). */
    override suspend fun qrLoginCreate(): QrLogin? {
        val root = webGet(
            "https://login-user.kugou.com/v2/qrcode",
            mapOf(
                "appid" to "1001", "type" to "1", "plat" to "4",
                "qrcode_txt" to "https://h5.kugou.com/apps/loginQRCode/html/index.html?appid=1005&",
                "srcappid" to "2919"
            )
        ) ?: return null
        val data = root.jj("data")?.obj() ?: return null
        val key = data.s("qrcode") ?: return null
        return QrLogin(key, data.s("qrcode_img"))
    }

    override suspend fun qrLoginCheck(key: String): QrStatus? {
        val root = webGet(
            "https://login-user.kugou.com/v2/get_userinfo_qrcode",
            mapOf("plat" to "4", "appid" to "1005", "srcappid" to "2919", "qrcode" to key)
        ) ?: return null
        val data = root.jj("data")?.obj() ?: return null
        return QrStatus(
            status = data.s("status")?.toIntOrNull() ?: -1,
            token = data.s("token"),
            userid = data.s("userid")
        )
    }

    /** Cookie to persist into the session after a successful QR scan (status 4); null otherwise. */
    override fun qrLoginCookie(status: QrStatus): String? {
        if (status.status != 4 || status.token.isNullOrBlank()) return null
        return SourceSession.mergeCookies(
            session.current(),
            "token=${status.token}; userid=${status.userid ?: "0"}"
        )
    }

    /** Web-API signature: MD5(salt + sorted key=value params + body + salt). */
    internal fun webSignature(params: Map<String, String>, body: String = ""): String =
        md5Hex(
            WEB_SIGN_SALT + params.entries.sortedBy { it.key }
                .joinToString("") { "${it.key}=${it.value}" } + body + WEB_SIGN_SALT
        )

    private suspend fun webGet(baseUrl: String, extra: Map<String, String>): JsonObject? =
        withContext(Dispatchers.IO) {
            val params = linkedMapOf(
                "dfid" to "-", "mid" to DEFAULT_MID, "uuid" to "-",
                "appid" to "1005", "clientver" to "20489",
                "clienttime" to (System.currentTimeMillis() / 1000).toString()
            )
            params.putAll(extra)
            params["signature"] = webSignature(params)
            val url = baseUrl + "?" + params.entries.joinToString("&") {
                "${it.key}=${URLEncoder.encode(it.value, "UTF-8")}"
            }
            val rb = Request.Builder().url(url)
                .header("User-Agent", GATEWAY_UA)
                .header("dfid", "-")
                .header("mid", DEFAULT_MID)
                .header("clienttime", params["clienttime"].orEmpty())
            try {
                http.newCall(rb.build()).execute().use { resp ->
                    val text = resp.body?.string().orEmpty()
                    NetLog.log("kugou web $baseUrl HTTP ${resp.code} len=${text.length} head=${text.take(200)}")
                    if (resp.isSuccessful) parseJson(text).obj() else null
                }
            } catch (e: Exception) {
                SourceLog.w(e, "kugou web %s failed", baseUrl)
                null
            }
        }

    /** Parses key=value pairs packed inside another cookie value (e.g. kugoo=...&token=...). */
    private fun nestedCookie(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank() || !raw.contains('=')) return emptyMap()
        val decoded = try { URLDecoder.decode(raw, "UTF-8") } catch (e: Exception) { raw }
        return decoded.split('&', ';').mapNotNull { part ->
            val i = part.indexOf('=')
            if (i <= 0) null else part.substring(0, i).trim().lowercase() to part.substring(i + 1).trim()
        }.toMap()
    }

    private fun gatewayParams(
        auth: KugouAuth,
        extra: Map<String, String> = emptyMap()
    ): MutableMap<String, String> {
        val params = linkedMapOf(
            "dfid" to auth.dfid,
            "mid" to auth.mid,
            "uuid" to "-",
            "appid" to "1005",
            "clientver" to "20489",
            "clienttime" to (System.currentTimeMillis() / 1000).toString()
        )
        params.putAll(extra)
        return params
    }

    /** Kugou Android signature: MD5(salt + sorted key=value params + body + salt). */
    internal fun androidSignature(params: Map<String, String>, body: String = ""): String =
        md5Hex(SIGN_SALT + params.toSortedMap().entries.joinToString("") { "${it.key}=${it.value}" } + body + SIGN_SALT)

    private suspend fun gateway(
        path: String,
        params: Map<String, String>,
        body: String?,
        router: String?,
        auth: KugouAuth
    ): JsonObject? = withContext(Dispatchers.IO) {
        val url = "https://gateway.kugou.com$path?" + params.entries.joinToString("&") {
            "${it.key}=${URLEncoder.encode(it.value, "UTF-8")}"
        }
        val rb = Request.Builder().url(url)
            .header("User-Agent", GATEWAY_UA)
            .header("dfid", auth.dfid)
            .header("mid", auth.mid)
            .header("clienttime", params["clienttime"].orEmpty())
            .header("kg-rc", "1").header("kg-thash", "5d816a0")
            .header("kg-rec", "1").header("kg-rf", "B9EDA08A64250DEFFBCADDEE00F8F25F")
            .header("Cookie", auth.cookie)
        if (router != null) rb.header("x-router", router)
        if (body != null) {
            rb.header("Content-Type", "application/json;charset=utf-8")
            rb.post(body.toRequestBody("application/json;charset=utf-8".toMediaType()))
        }
        try {
            http.newCall(rb.build()).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                NetLog.log("kugou gateway $path HTTP ${resp.code} len=${text.length} head=${text.take(240)}")
                if (resp.isSuccessful) parseJson(text).obj() else null
            }
        } catch (e: Exception) {
            SourceLog.w(e, "kugou gateway %s failed", path)
            null
        }
    }

    /** Full list via the logged-in cloud-list APIs; empty when the cookie is not accepted. */
    private suspend fun authenticatedSongs(
        auth: KugouAuth,
        gcid: String,
        wantedName: String,
        wantedCount: Int,
        ownerUid: Long,
        pageIsDef: Int
    ): List<SongItem> {
        val body = buildJsonObject {
            put("data", buildJsonArray { add(buildJsonObject { put("global_collection_id", gcid) }) })
            put("userid", auth.userid.toLongOrNull() ?: 0L)
            put("token", auth.token)
        }.toString()
        val infoParams = gatewayParams(auth)
        infoParams["signature"] = androidSignature(infoParams, body)
        val info = gateway("/v3/get_list_info", infoParams, body, "pubsongs.kugou.com", auth)
        val collectionIds = mutableListOf<String>()
        val listIds = mutableListOf<String>()
        if (info != null) collectListIds(info, collectionIds)
        // The share gcid is not always the API's global_collection_id; the user's own list index can resolve it.
        val allBody = buildJsonObject {
            put("userid", auth.userid)
            put("token", auth.token)
            put("total_ver", 979)
            put("type", 2)
            put("page", 1)
            put("pagesize", 100)
        }.toString()
        val allParams = gatewayParams(
            auth, mapOf("plat" to "1", "userid" to auth.userid, "token" to auth.token)
        )
        allParams["signature"] = androidSignature(allParams, allBody)
        val allLists = gateway("/v7/get_all_list", allParams, allBody, "cloudlist.service.kugou.com", auth)
        if (allLists != null) {
            collectPlaylistCandidates(
                allLists, wantedName, wantedCount, ownerUid, pageIsDef, collectionIds, listIds
            )
        }
        logCandidates(collectionIds, listIds)
        for (cid in (listOf(gcid) + collectionIds).distinct()) {
            val songs = fetchCollectionSongs(auth, cid)
            if (songs.isNotEmpty()) return songs
        }
        for (lid in listIds.distinct()) {
            val songs = fetchListAllFile(auth, lid)
            if (songs.isNotEmpty()) return songs
        }
        return emptyList()
    }

    private fun logCandidates(collectionIds: List<String>, listIds: List<String>) {
        NetLog.log("kugou candidates collections=${collectionIds.distinct()} lists=${listIds.distinct()}")
    }

    private suspend fun fetchListAllFile(auth: KugouAuth, listId: String): List<SongItem> {
        val body = buildJsonObject {
            val numeric = listId.toLongOrNull()
            if (numeric != null) put("listid", numeric) else put("listid", listId)
            put("userid", auth.userid)
            put("type", 0)
            put("page", 1)
            put("pagesize", 300)
            put("area_code", 1)
            put("allplatform", 1)
            put("show_cover", 1)
            put("token", auth.token)
        }.toString()
        val params = gatewayParams(auth)
        params["signature"] = androidSignature(params, body)
        val root = gateway(
            "/v4/get_list_all_file_v3", params, body, "cloudlist.service.kugou.com", auth
        ) ?: return emptyList()
        val out = mutableListOf<SongItem>()
        collectSongs(root, out)
        return out
    }

    /**
     * Collects playlist entries from get_all_list matching the known name/count, or the
     * owner's "liked" list (is_def + list_create_userid; its API name is "我喜欢").
     */
    private fun collectPlaylistCandidates(
        el: JsonElement,
        wantedName: String,
        wantedCount: Int,
        ownerUid: Long,
        pageIsDef: Int,
        collectionIds: MutableList<String>,
        listIds: MutableList<String>
    ) {
        when (el) {
            is JsonObject -> {
                fun str(vararg keys: String): String? =
                    keys.firstNotNullOfOrNull { (el[it] as? JsonPrimitive)?.contentOrNull }
                val name = str("name", "listname", "list_name", "title")
                val count = str("count", "songcount", "song_count", "total")?.toIntOrNull()
                val isDef = str("is_def")?.toIntOrNull() ?: 0
                val createUid = str("list_create_userid")?.toLongOrNull() ?: 0L
                val nameMatches = wantedName.isNotBlank() &&
                    name?.trim()?.equals(wantedName.trim(), ignoreCase = true) == true
                val countMatches = wantedCount > 0 && count == wantedCount
                val likedMatches = pageIsDef > 0 && isDef == pageIsDef &&
                    (ownerUid == 0L || createUid == ownerUid)
                if (nameMatches || countMatches || likedMatches) {
                    str("global_collection_id", "encode_gic")?.let { collectionIds += it }
                    str("listid", "list_id", "id")?.let { listIds += it }
                    NetLog.log("kugou playlist match name=$name count=$count isDef=$isDef uid=$createUid byLiked=$likedMatches")
                }
                el.values.forEach {
                    collectPlaylistCandidates(it, wantedName, wantedCount, ownerUid, pageIsDef, collectionIds, listIds)
                }
            }
            is JsonArray -> el.forEach {
                collectPlaylistCandidates(it, wantedName, wantedCount, ownerUid, pageIsDef, collectionIds, listIds)
            }
            else -> {}
        }
    }

    /** Recursively pulls song objects out of an arbitrary gateway response. */
    private fun collectSongs(el: JsonElement, out: MutableList<SongItem>) {
        when (el) {
            is JsonObject -> {
                val parsed = if (el.s("hash") != null) parseAllFileSong(el) else null
                if (parsed != null) out += parsed else el.values.forEach { collectSongs(it, out) }
            }
            is JsonArray -> el.forEach { collectSongs(it, out) }
            else -> {}
        }
    }

    private suspend fun fetchCollectionSongs(auth: KugouAuth, collectionId: String): List<SongItem> {
        val params = gatewayParams(
            auth,
            mapOf(
                "area_code" to "1", "begin_idx" to "0", "plat" to "1", "type" to "1",
                "mode" to "1", "personal_switch" to "1",
                "extend_fields" to "abtags,hot_cmt,popularization",
                "pagesize" to "300", "global_collection_id" to collectionId
            )
        )
        params["signature"] = androidSignature(params)
        // No x-router here: the pubsongs gateway rejects that header for this endpoint.
        val root = gateway(
            "/pubsongs/v2/get_other_list_file_nofilt", params, null,
            null, auth
        ) ?: return emptyList()
        val arr = root.path("data", "info")?.arr()
            ?: root.path("data", "songs")?.arr()
            ?: return emptyList()
        return arr.mapNotNull { it.obj()?.let { o -> parseKugouSong(o) } }
    }

    /** Recursively collects candidate collection/list ids from a gateway response. */
    private fun collectListIds(el: JsonElement, out: MutableList<String>) {
        when (el) {
            is JsonObject -> el.forEach { (k, v) ->
                if (k in LIST_ID_KEYS) {
                    (v as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }?.let { out += it }
                }
                collectListIds(v, out)
            }
            is JsonArray -> el.forEach { collectListIds(it, out) }
            else -> {}
        }
    }

    private fun md5Hex(s: String): String =
        MessageDigest.getInstance("MD5").digest(s.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun JsonObject.s(vararg keys: String): String? {
        for (k in keys) {
            val v = jj(k)?.str()
            if (!v.isNullOrBlank()) return v
        }
        return null
    }

    private fun JsonObject.l(vararg keys: String): Long? =
        keys.firstNotNullOfOrNull { jj(it)?.lng() ?: jj(it)?.str()?.toLongOrNull() }

    companion object {
        private const val ARTIST_PAGE_SIZE = 30
        private const val SEARCH_PAGE_SIZE = 20
        const val UA_WEB = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/96.0.4664.110 Safari/537.36"
        private const val H5_UA = "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"
        private const val SIGN_SALT = "OIlwieks28dk2k092lksi2UIkp"
        private const val WEB_SIGN_SALT = "NVPh5oo715z5DIWAeQlhMDsWXXQV4hwt"
        private const val DEFAULT_MID = "239526275778893399526700786998289824956"
        private const val GATEWAY_UA = "Android15-1070-11083-46-0-DiscoveryDRADProtocol-wifi"
        private val LIST_ID_KEYS = setOf("global_collection_id", "listid", "list_id", "encode_gic", "gcid")

        /** Login session shared by all instances (survives proxy/client rebuilds). */
            }
}
