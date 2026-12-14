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
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import timber.log.Timber
import java.math.BigInteger
import java.net.URLEncoder
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.random.Random

/**
 * NetEase Cloud Music client (fallback source): weapi cloudsearch (song/artist/
 * album/playlist), highquality recommended playlists, playlist/album detail.
 * weapi encryption (double AES-CBC + RSA encSecKey) follows the public
 * NeteaseCloudMusicApi / musicdl WeapiCryptoUtils algorithm.
 */
class NetEaseClient(
    private val http: OkHttpClient = OkHttpClient()
) : SongSource {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

    override val source: Source = Source.NETEASE
    override val capabilities: Set<Capability> = setOf(
        Capability.SONGS, Capability.ARTISTS, Capability.PLAYLISTS, Capability.ALBUMS,
        Capability.PLAY_URL, Capability.RECOMMENDED, Capability.LYRICS
    )

    // SongSource delegations to the NetEase-specific primitives below.
    override suspend fun searchSongs(query: String, page: Int, continuation: String?): Pair<List<SongItem>, String?> =
        search(query, page) to null

    override suspend fun artistSongs(id: String?, name: String, page: Int): List<SongItem> =
        getArtistSongs(id ?: "", name, page)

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
                val root = weapiPost("/v1/song/lyric", payload)
                val lrc = root.path("data", "lrc", "lyric")?.str()
                    ?.takeIf { it.isNotBlank() }
                if (lrc != null) {
                    val lines = LyricsClient(http).parseLrc(lrc)
                    if (lines.isNotEmpty()) return ParsedLyrics("netease", lines, lrc)
                }
            } catch (e: Exception) {
                Timber.w(e, "netease lyric failed id=%s", item.id)
            }
        }
        return null
    }

    override suspend fun playUrl(id: String, quality: String?): String? =
        getPlayUrl(id, quality?.lowercase()?.takeIf { it in setOf("standard", "exhigh", "lossless", "hires") } ?: "exhigh")

    override suspend fun recommendedPlaylists(page: Int, order: String): List<PlaylistInfo> {
        val p = page.coerceAtLeast(1)
        return getRecommendedPlaylists(limit = 30 * p).drop((p - 1) * 30).take(30)
    }

    companion object {
        const val UA_WEB = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/96.0.4664.110 Safari/537.36"
        private const val PRESET_KEY = "0CoJUm6Qyw8W8jud"
        private const val IV = "0102030405060708"
        private const val PUB_KEY = "010001"
        private const val MODULUS =
            "00e0b509f6259df8642dbc35662901477df22677ec152b5ff68ace615bb7b725152b3ab17a876aea8a5aa76d2e417629ec4ee341f56135fccf695280104e0312ecbda92557c93870114af6c9d05c4f7f0c3685b7a46bee255932575cce10b424d813cfe4875d3e82047b97ddef52741d546b8e289dc6935b3ece0462db0a22b8e7"
        private const val ALNUM = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"

        internal fun aesCbcBase64(data: ByteArray, key: ByteArray): String {
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(IV.toByteArray(Charsets.UTF_8)))
            return KuwoCrypto.base64Encode(cipher.doFinal(data))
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
            .header("Cookie", "os=ios; appVersion=9.0.66; osVersion=16.0")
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
            Timber.w(e, "netease cloudsearch type=%d failed", type)
            null
        }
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
            Timber.w(e, "netease highquality failed")
            return emptyList()
        }
        val arr = root.path("playlists")?.arr() ?: root.path("data", "playlists")?.arr() ?: return emptyList()
        return arr.mapNotNull { it.obj()?.let { o -> parseNetEasePlaylist(o) } }
    }

    suspend fun getArtistSongs(artistId: String, artistName: String, page: Int = 0): List<SongItem> {
        val songs = search(artistName, page)
        val byId = songs.filter { s -> s.artists.any { it.id == artistId } }
        return byId.ifEmpty { songs }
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
            Timber.w(e, "netease playlist detail failed id=%s", id)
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
                Timber.w(e, "netease song detail chunk failed")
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
            Timber.w(e, "netease album failed id=%s", id)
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
            Timber.w(e, "netease play url failed id=%s", id)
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
            java.util.Calendar.getInstance().apply {
                timeInMillis = if (ms < 100000000000L) ms * 1000 else ms
            }.get(java.util.Calendar.YEAR)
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
            songCountText = musicSize?.let { "${it}首歌曲" }
        )
    }

    internal fun parseNetEaseAlbum(o: JsonObject): AlbumInfo? {
        val id = o.l("id")?.toString() ?: o.s("id") ?: return null
        val title = o.s("name", "title") ?: return null
        val year = o.l("publishTime")?.let { ms ->
            java.util.Calendar.getInstance().apply { timeInMillis = ms }
                .get(java.util.Calendar.YEAR)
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
            thumbnailUrl = o.s("coverImgUrl", "pic", "img"),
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
