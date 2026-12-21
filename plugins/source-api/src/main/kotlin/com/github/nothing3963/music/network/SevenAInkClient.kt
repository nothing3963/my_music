package com.github.nothing3963.music.network

import com.github.nothing3963.music.models.AlbumRef
import com.github.nothing3963.music.models.ArtistRef
import com.github.nothing3963.music.models.PlaylistInfo
import com.github.nothing3963.music.models.SongItem
import com.github.nothing3963.music.models.Source
import com.github.nothing3963.music.network.JsonX.arr
import com.github.nothing3963.music.network.JsonX.jj
import com.github.nothing3963.music.network.JsonX.obj
import com.github.nothing3963.music.network.JsonX.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder

/** One song from the 7A payload (`id`/`name`/`artist`/`album`/`isrg`/`formats`). */
data class SevenAInkSong(
    val id: String,
    val title: String,
    val artistText: String,
    val albumName: String?
)

/** Parsed 7A playlist: envelope title plus text-only songs (no mid/hash). */
data class SevenAInkPlaylist(
    val title: String,
    val songs: List<SevenAInkSong>
)

private fun stripEm(s: String): String = s.replace(Regex("<[^>]+>"), "")

/** First non-blank string among [keys] in this object. */
private fun JsonObject.s(vararg keys: String): String? {
    for (k in keys) {
        val v = jj(k)?.str()
        if (!v.isNullOrBlank()) return v
    }
    return null
}

/**
 * Splits a 7A artist string into individual names. The 7A payload uses
 * `/`/`&`/`,`/`、` as separators; the QQ plugin historically split
 * unconditionally on those, while Kugou went through [splitArtistNames]
 * (which keeps a literal `&` for all-Latin names). Preserve each
 * caller's pre-extraction behavior by [source].
 */
internal fun split7aArtistText(raw: String, source: Source): List<String> {
    val cleaned = stripEm(raw)
    return if (source == Source.QQ) {
        cleaned.split('/', '&', ',', '、').map { stripEm(it.trim()) }.filter { it.isNotBlank() }
    } else {
        splitArtistNames(cleaned)
    }
}

/** Maps a parsed 7A playlist onto the caller's [source] model pair. */
internal fun SevenAInkPlaylist.toPlaylistPair(
    nameHint: String,
    source: Source
): Pair<PlaylistInfo?, List<SongItem>> {
    val songs = songs.map { song ->
        val artists = split7aArtistText(song.artistText, source).map { ArtistRef(null, it) }
        SongItem(
            id = song.id,
            title = song.title,
            artists = artists,
            album = song.albumName?.let { AlbumRef(null, it) },
            source = source,
            artistText = song.artistText.takeIf { it.isNotBlank() }
        )
    }
    val title = this.title.takeIf { it.isNotBlank() }
        ?: nameHint.takeIf { it.isNotBlank() }
        ?: "未知歌单"
    return PlaylistInfo(id = "", title = title, songCount = songs.size, source = source) to songs
}

/**
 * Client for the third-party 7A import API
 * (`api.7a.ink/ppmusic/kg_qq_aComComposerKtoserKti.php?url=<encoded share url>`),
 * which resolves QQ/Kugou share links into a plain-text playlist without a
 * login cookie. Shared by the QQ and Kugou plugins; each caller maps the
 * returned pair onto its own [Source] (the payload carries no QQ mid /
 * Kugou hash, so imported songs resolve later by title/artist matching).
 */
class SevenAInkClient(
    private val http: OkHttpClient = OkHttpClient()
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

    /**
     * Fetches a playlist through the 7A API. Returns null on any failure so
     * the caller can fall back to the official path.
     *
     * @param shareUrl the encoded share url (QQ/Kugou playlist page).
     * @param nameHint title fallback when the envelope has no sheetname/title.
     * @param source the source stamped onto the mapped [PlaylistInfo]/[SongItem]s.
     * @param tag log prefix identifying the caller in [NetLog] messages.
     */
    suspend fun fetchPlaylist(
        shareUrl: String,
        nameHint: String,
        source: Source,
        tag: String
    ): Pair<PlaylistInfo?, List<SongItem>>? = withContext(Dispatchers.IO) {
        val parsed = fetchParsed(shareUrl, tag) ?: return@withContext null
        parsed.toPlaylistPair(nameHint, source)
    }

    /** Raw fetch + parse, kept separate so tests can cover the envelope directly. */
    internal suspend fun fetchParsed(shareUrl: String, tag: String): SevenAInkPlaylist? =
        withContext(Dispatchers.IO) {
            val url = API_URL + URLEncoder.encode(shareUrl, "UTF-8")
            val body = try {
                http.newCall(
                    Request.Builder().url(url)
                        .header("User-Agent", UA_7A)
                        .header("Referer", "https://api.7a.ink/")
                        .build()
                ).execute().use { resp ->
                    val text = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        NetLog.log("$tag 7a HTTP ${resp.code}")
                        null
                    } else text
                }
            } catch (e: Exception) {
                NetLog.log("$tag 7a EXC ${e.javaClass.simpleName}: ${e.message}")
                null
            } ?: return@withContext null
            parseBody(body, tag)
        }

    /** Parses the 7A envelope (`result` == "ok" gates success); null on any mismatch. */
    internal fun parseBody(body: String, tag: String = "7a"): SevenAInkPlaylist? {
        val root = runCatching { json.parseToJsonElement(body) }.getOrNull()?.obj() ?: return null
        val result = root.s("result")
        if (result != "ok") {
            NetLog.log("$tag 7a rejected result=$result code=${root.s("code")} message=${root.s("message")}")
            return null
        }
        val songs = root.jj("songs")?.arr()?.mapNotNull { it.obj()?.let { o -> parseSong(o) } }.orEmpty()
        if (songs.isEmpty()) return null
        val title = root.s("sheetname")?.takeIf { it.isNotBlank() }
            ?: root.s("title")?.takeIf { it.isNotBlank() }
            ?: ""
        return SevenAInkPlaylist(title = title, songs = songs)
    }

    /** One 7A song: text-only, no mid/hash. */
    internal fun parseSong(o: JsonObject): SevenAInkSong? {
        val title = stripEm(o.s("name")?.takeIf { it.isNotBlank() } ?: return null)
        val artistText = o.s("artist").orEmpty()
        val albumName = o.s("album")?.takeIf { it.isNotBlank() }
        // The 7A payload has no mid/hash; keep the numeric id so the row
        // still carries a stable identity, and let playback fall through
        // to title/artist matching.
        val id = o.s("id")?.takeIf { it.isNotBlank() } ?: title
        return SevenAInkSong(id = id, title = title, artistText = artistText, albumName = albumName)
    }

    companion object {
        private const val UA_7A = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/86.0.4240.111 Safari/537.36"
        const val API_URL = "https://api.7a.ink/ppmusic/kg_qq_aComComposerKtoserKti.php?url="
    }
}
