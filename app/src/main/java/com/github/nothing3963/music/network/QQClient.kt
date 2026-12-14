package com.github.nothing3963.music.network

import com.github.nothing3963.music.models.AlbumInfo
import com.github.nothing3963.music.models.AlbumRef
import com.github.nothing3963.music.models.ArtistInfo
import com.github.nothing3963.music.models.ArtistRef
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
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import timber.log.Timber
import java.security.MessageDigest
import kotlin.random.Random

/**
 * QQ Music client (fallback source): musicu.fcg search (song/singer/album/playlist)
 * + GetVkey play-url. Request signing follows the public zzc-sign algorithm
 * (SHA-1 scramble, musicdl qqutils). Search params mirror musicdl's default_rule
 * exactly (field order matters for the signature).
 */
class QQClient(
    private val http: OkHttpClient = OkHttpClient()
) : SongSource {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

    override val source: Source = Source.QQ
    override val capabilities: Set<Capability> = setOf(
        Capability.SONGS, Capability.ARTISTS, Capability.PLAYLISTS, Capability.ALBUMS,
        Capability.PLAY_URL, Capability.LYRICS
    )

    // SongSource delegations to the QQ-specific primitives below.
    override suspend fun searchSongs(query: String, page: Int, continuation: String?): Pair<List<SongItem>, String?> =
        search(query, page) to null

    override suspend fun artistSongs(id: String?, name: String, page: Int): List<SongItem> =
        getArtistSongs(id ?: "", name, page)

    override suspend fun playlistDetail(id: String, name: String): Pair<PlaylistInfo?, List<SongItem>> =
        null to getPlaylistSongs(id, name)

    override suspend fun albumDetail(id: String, name: String): Pair<AlbumInfo?, List<SongItem>> =
        null to getAlbumSongs(id, name, 0)


    companion object {
        const val UA_WEB = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/96.0.4664.110 Safari/537.36"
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
            val b64 = KuwoCrypto.base64Encode(part3).filter { it != '/' && it != '\\' && it != '+' && it != '=' }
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
            .post(bodyText.toRequestBody("application/x-www-form-urlencoded".toMediaType()))
            .build()
        http.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
            json.parseToJsonElement(body.trim()).obj() ?: JsonObject(emptyMap())
        }
    }

    private suspend fun searchBody(query: String, searchType: Int, pageNum: Int): JsonObject {
        val payload = buildJsonObject {
            put("comm", comm())
            put("req_1", buildJsonObject {
                put("module", "music.search.SearchCgiService")
                put("method", "DoSearchForQQMusicMobile")
                // Field order matters for the sign computation.
                put("param", buildJsonObject {
                    put("searchid", randomSearchId())
                    put("query", query)
                    put("search_type", searchType)
                    put("num_per_page", 20)
                    put("page_num", pageNum)
                    put("highlight", 1)
                    put("grp", 1)
                })
            })
        }
        val root = post(payload)
        val bodyObj = root.path("req_1", "data", "body")?.obj()
            ?: JsonObject(emptyMap())
        val code = root.path("req_1", "code")?.str()
        NetLog.log("qq search type=$searchType q=$query code=$code item_song=${bodyObj.jj("item_song")?.arr()?.size} singer=${bodyObj.jj("singer")?.arr()?.size} item_album=${bodyObj.jj("item_album")?.arr()?.size} item_songlist=${bodyObj.jj("item_songlist")?.arr()?.size}")
        return bodyObj
    }

    suspend fun search(query: String, page: Int = 0): List<SongItem> {
        val body = searchBody(query, 0, page + 1)
        val arr = body.jj("item_song")?.arr() ?: return emptyList()
        return arr.mapNotNull { it.obj()?.let { o -> parseQqSong(o) } }
    }

    override suspend fun searchArtists(query: String, page: Int): List<ArtistInfo> {
        val body = searchBody(query, 1, page + 1)
        val arr = body.jj("singer")?.arr() ?: return emptyList()
        return arr.mapNotNull { it.obj()?.let { o -> parseQqArtist(o) } }
    }

    override suspend fun searchAlbums(query: String, page: Int): List<AlbumInfo> {
        val body = searchBody(query, 2, page + 1)
        val arr = body.jj("item_album")?.arr() ?: return emptyList()
        return arr.mapNotNull { it.obj()?.let { o -> parseQqAlbum(o) } }
    }

    override suspend fun searchPlaylists(query: String, page: Int): List<PlaylistInfo> {
        val body = searchBody(query, 3, page + 1)
        val arr = body.jj("item_songlist")?.arr() ?: return emptyList()
        return arr.mapNotNull { it.obj()?.let { o -> parseQqPlaylist(o) } }
    }

    suspend fun getArtistSongs(mid: String, name: String, page: Int = 0): List<SongItem> {
        val songs = search(name, page)
        val byMid = songs.filter { s -> s.artists.any { it.id == mid } }
        return byMid.ifEmpty { songs }
    }

    suspend fun getAlbumSongs(albumMid: String, name: String, page: Int = 0): List<SongItem> {
        val songs = search(name, page)
        val byMid = songs.filter { it.album?.id == albumMid }
        return byMid.ifEmpty { songs }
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
            Timber.w(e, "qq playlist detail failed dissid=%s", dissid)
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
            Timber.w(e, "qq playlist old api failed dissid=%s", dissid)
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
        return ArtistInfo(
            id = mid,
            name = name,
            thumbnailUrl = o.s("singerPic", "pic", "img"),
            songCountText = o.l("songNum")?.let { "${it}首歌曲" }
        )
    }

    internal fun parseQqAlbum(o: JsonObject): AlbumInfo? {
        val mid = o.s("albummid", "mid", "id") ?: return null
        val title = o.s("name", "title")?.let { stripEm(it) } ?: return null
        val year = o.s("publish_date")?.take(4)?.toIntOrNull()
        return AlbumInfo(id = mid, title = title, year = year, thumbnailUrl = o.s("pic", "img"))
    }

    internal fun parseQqPlaylist(o: JsonObject): PlaylistInfo? {
        val id = o.s("dissid", "id") ?: return null
        val title = o.s("dissname", "name", "title")?.let { stripEm(it) } ?: return null
        return PlaylistInfo(
            id = id,
            title = title,
            author = o.s("nickname")?.let { stripEm(it) },
            thumbnailUrl = o.s("logo", "pic", "img"),
            songCount = o.l("songnum", "songNum")?.toInt() ?: 0,
            playCount = o.l("listennum", "playcount") ?: 0L,
            source = Source.QQ
        )
    }

    suspend fun getPlayUrl(mid: String): String? = getPlayUrlInternal(mid, listOf("M800", "M500", "F000"))

    override suspend fun lyrics(item: SongItem): ParsedLyrics? {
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
                Timber.w(e, "qq vkey failed prefix=%s mid=%s", prefix, mid)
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
