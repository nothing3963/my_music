package com.github.nothing3963.music.network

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
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import java.util.Base64

/** Identifiers for the public lyric libraries tried between the own source
 *  (or embedded lyrics) and the candidate sources. The provider label shown
 *  for [ParsedLyrics] is [id] itself ("AMLL"/"Karalyr"/"LastWave"/"Lrcmux"/
 *  "LrcLib"). All five share one enable set and one user order. */
enum class PublicLyricsSource(val id: String, val defaultEnabled: Boolean) {
    LASTWAVE("LastWave", true),
    KARALYR("Karalyr", true),
    LRCLIB("LrcLib", true),
    LRCMUX("Lrcmux", true),
    AMLL("AMLL", true);

    companion object {
        /** Default try order for the public libraries, ranked by the
         *  comparison scores (speed / availability / library size):
         *  LastWave and Karalyr are the aggregators (widest coverage,
         *  fastest cache-hit path; Karalyr's public node is tiny and
         *  answers mostly 404 but costs one cheap GET), LrcLib stays
         *  the baseline large library, Lrcmux is another LRCLIB-shaped
         *  mirror-style endpoint, and AMLL — the most available but
         *  smallest TTML set — goes last so its high hit rate on the
         *  songs it does cover is not paid for a search+download round
         *  trip on every other song. */
        val DEFAULT_ORDER: List<PublicLyricsSource> = entries.toList()
        fun fromId(id: String?): PublicLyricsSource? =
            entries.firstOrNull { it.id.equals(id?.trim(), ignoreCase = true) || it.name.equals(id?.trim(), ignoreCase = true) }
    }
}

/** Parses the comma-separated public-library order pref ("AMLL,KARALYR,..."),
 *  appending any library missing from the stored value in its default slot
 *  so newly added libraries always show up. */
fun parsePublicLyricsOrder(raw: String?): List<PublicLyricsSource> {
    val parsed = raw?.split(",")?.mapNotNull { PublicLyricsSource.fromId(it) }?.distinct().orEmpty()
    return (parsed + PublicLyricsSource.DEFAULT_ORDER).distinct()
}

/** Parses the comma-separated public-library enabled set pref. Null (never
 *  configured) yields the per-library defaults; "" yields an explicitly empty
 *  set (the user turned every library off). Callers therefore read the pref
 *  with a null default. */
fun parsePublicLyricsEnabled(raw: String?): Set<PublicLyricsSource> {
    if (raw == null) return PublicLyricsSource.entries.filter { it.defaultEnabled }.toSet()
    return raw.split(",").mapNotNull { PublicLyricsSource.fromId(it) }.toSet()
}

/** Serializes a public-library enabled set / order for the matching prefs. */
fun formatPublicLyrics(list: Iterable<PublicLyricsSource>): String =
    list.joinToString(",") { it.name }

/** Serializes a public-library enabled set for the enabled pref: the empty
 *  set writes "" (an explicit all-off), which [parsePublicLyricsEnabled]
 *  reads back as empty rather than the defaults for null. */
fun formatPublicLyricsEnabled(enabled: Set<PublicLyricsSource>): String =
    PublicLyricsSource.DEFAULT_ORDER.filter { it in enabled }.joinToString(",") { it.name }

/**
 * One lyric line. [translation] carries the provider's translated line
 * (NetEase `tlyric`, QQ `trans`) timestamp-aligned to this line, or null
 * when the provider has no translation for it / at all. The lyrics UI
 * shows it as a second, smaller line under [text] when the global
 * "translate lyrics" setting is on.
 */
data class LyricLine(val timeMs: Long, val text: String, val translation: String? = null)

data class ParsedLyrics(val provider: String, val lines: List<LyricLine>, val raw: String) {
    fun lineIndexAt(positionMs: Long): Int {
        var idx = -1
        for ((i, l) in lines.withIndex()) {
            if (l.timeMs <= positionMs) idx = i else break
        }
        return idx
    }

    /** True when at least one line carries a translation to show. */
    fun hasTranslations(): Boolean = lines.any { !it.translation.isNullOrBlank() }

    /**
     * Returns a copy with each line's [LyricLine.translation] filled from
     * [translated] (parsed from the provider's translation LRC) by exact
     * timestamp match. Providers align translation lines to the same
     * timestamps as the original (NetEase tlyric / QQ trans), so an exact
     * match covers them; a nearest-within-[toleranceMs] fallback absorbs
     * 1cs rounding differences. Blank translations are dropped, and a
     * translation identical to the original text is dropped too (providers
     * sometimes echo the original for lines already in the target language).
     */
    fun withTranslations(translated: List<LyricLine>, toleranceMs: Long = 300L): ParsedLyrics {
        if (translated.isEmpty()) return this
        val byTime = translated
            .filter { it.text.isNotBlank() }
            .groupBy { it.timeMs }
            .mapValues { (_, v) -> v.first().text }
        if (byTime.isEmpty()) return this
        val sortedTimes = byTime.keys.sorted()
        fun lookup(t: Long): String? {
            byTime[t]?.let { return it }
            // nearest timestamp within tolerance (binary search on sorted keys)
            var lo = 0
            var hi = sortedTimes.size - 1
            var best: Long? = null
            var bestDiff = toleranceMs + 1
            while (lo <= hi) {
                val mid = (lo + hi) / 2
                val k = sortedTimes[mid]
                val d = abs(k - t)
                if (d < bestDiff) { bestDiff = d; best = k }
                if (k < t) lo = mid + 1 else hi = mid - 1
            }
            return best?.let { byTime[it] }
        }
        val merged = lines.map { line ->
            val tr = lookup(line.timeMs)
            if (tr.isNullOrBlank() || tr.trim() == line.text.trim()) line
            else line.copy(translation = tr.trim())
        }
        return copy(lines = merged)
    }
}

/**
 * Lyrics providers:
 * - Kugou: search ver=1&man=yes&client=pc&keyword="{artist} - {title}"&duration={sec*1000},
 *   download fmt=lrc&charset=utf8&client=pc&ver=1&id=&accesskey= (content is Base64).
 * - LrcLib: GET /api/search?track_name=&artist_name= on lrclib.net.
 * - Public libraries (AMLL TTML / Karalyr / LastWave / Lrcmux): LRCLIB-shaped
 *   `/api/get` endpoints where available, LastWave's native word-sync JSON,
 *   Lrcmux's plain-LRC `/get`, and AMLL's native search + TTML download.
 */
class LyricsClient(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true).build()
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

    private suspend fun getText(url: String, headers: Map<String, String> = emptyMap()): String =
        withContext(Dispatchers.IO) {
            val rb = Request.Builder().url(url)
            headers.forEach { (k, v) -> rb.header(k, v) }
            http.newCall(rb.build()).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                body
            }
        }

    private fun enc(v: String): String = URLEncoder.encode(v, "UTF-8")

    private fun uaHeaders(extra: Map<String, String> = emptyMap()): Map<String, String> =
        mapOf("User-Agent" to "MyMusic/1.0.0") + extra

    fun parseLrc(raw: String): List<LyricLine> {
        val lines = mutableListOf<LyricLine>()
        val re = Regex("""\[(\d{1,3}):(\d{2})[.:](\d{2,3})\](.*)""")
        for (line in raw.lines()) {
            val m = re.find(line) ?: continue
            val min = m.groupValues[1].toLong()
            val sec = m.groupValues[2].toLong()
            val fracStr = m.groupValues[3]
            val frac = fracStr.toLong() * if (fracStr.length == 2) 10L else 1L
            lines.add(LyricLine(min * 60000 + sec * 1000 + frac, m.groupValues[4].trim()))
        }
        return lines.sortedBy { it.timeMs }
    }

    private fun wrap(provider: String, raw: String?): ParsedLyrics? {
        if (raw.isNullOrBlank()) return null
        val lines = parseLrc(raw)
        if (lines.isNotEmpty()) return ParsedLyrics(provider, lines, raw)
        // plain lyrics: one line per entry at sequential offsets
        val plain = raw.lines().filter { it.isNotBlank() }.mapIndexed { i, t -> LyricLine(i * 4500L, t.trim()) }
        return if (plain.isNotEmpty()) ParsedLyrics(provider, plain, raw) else null
    }

    /** Parses plain-text LRC: timestamped lines via [parseLrc]; when the
     *  payload carries no timestamps at all, falls back to sequential
     *  offsets (the same plain-text treatment LrcLib plainLyrics gets). */
    fun parsePlainLrc(provider: String, raw: String): ParsedLyrics? = wrap(provider, raw)

    /** Builds [ParsedLyrics] from an already-parsed line list. */
    fun wrapLines(provider: String, lines: List<LyricLine>, raw: String): ParsedLyrics? =
        if (lines.isEmpty()) null else ParsedLyrics(provider, lines.sortedBy { it.timeMs }, raw)

    /** Normalizes a title for fuzzy title/artist matching: lowercase, keep
     *  letters/digits/spaces (drop punctuation such as "!" and quotes), and
     *  collapse whitespace. Used to reject public-library fuzzy hits whose
     *  returned track is a different song. */
    fun normalizeForMatch(s: String): String =
        s.lowercase().map { if (it.isLetterOrDigit() || it == ' ') it else ' ' }.joinToString("") { it.toString() }
            .replace(Regex("\\s+"), " ").trim()

    /** True when [candidate] plausibly is the requested song: normalized
     *  titles are equal or one contains the other (covers "(feat. ...)"
     *  suffixes) and — when [artist] is known — the candidate artists
     *  contain it (checked both ways, since libraries list feat. artists
     *  in either slot). */
    fun matchesRequest(title: String, artist: String, candidateTitle: String?, candidateArtists: List<String>): Boolean {
        val want = normalizeForMatch(title)
        val got = normalizeForMatch(candidateTitle.orEmpty())
        if (want.isBlank() || got.isBlank()) return false
        if (!(got == want || got.contains(want) || want.contains(got))) return false
        val wantArtist = normalizeForMatch(artist)
        if (wantArtist.isBlank()) return true
        val haystacks = candidateArtists.map { normalizeForMatch(it) }
        return haystacks.any { it == wantArtist || it.contains(wantArtist) || wantArtist.contains(it) }
    }

    suspend fun kugou(title: String, artist: String, durationSec: Long): ParsedLyrics? {
        val keyword = URLEncoder.encode("$artist - $title", "UTF-8")
        val durParam = if (durationSec > 0) "&duration=${durationSec * 1000}" else ""
        val searchUrl = "https://lyrics.kugou.com/search?ver=1&man=yes&client=pc&keyword=$keyword$durParam"
        val root = json.parseToJsonElement(getText(searchUrl)).obj() ?: return null
        val candidates = root.jj("candidates")?.arr() ?: return null
        val targetMs = if (durationSec > 0) durationSec * 1000 else -1L
        val best = candidates.mapNotNull { it.obj() }.minByOrNull { cand ->
            val d = cand.jj("duration")?.lng() ?: 0L
            if (targetMs < 0) 0L else abs(d - targetMs)
        } ?: return null
        val id = best.jj("id")?.str() ?: best.jj("id")?.lng()?.toString() ?: return null
        val accesskey = best.jj("accesskey")?.str() ?: ""
        val dlUrl = "https://lyrics.kugou.com/download?fmt=lrc&charset=utf8&client=pc&ver=1&id=$id&accesskey=${URLEncoder.encode(accesskey, "UTF-8")}"
        val dl = json.parseToJsonElement(getText(dlUrl)).obj() ?: return null
        val content = dl.jj("content")?.str() ?: return null
        val decoded = try {
            String(Base64.getDecoder().decode(content), Charsets.UTF_8)
        } catch (e: Exception) {
            content
        }
        return wrap("Kugou", decoded)
    }

    suspend fun lrcLib(title: String, artist: String): ParsedLyrics? {
        val url = "https://lrclib.net/api/search?track_name=${URLEncoder.encode(title, "UTF-8")}&artist_name=${URLEncoder.encode(artist, "UTF-8")}"
        val text = getText(url, mapOf("User-Agent" to "MyMusic/1.0.0"))
        val arr = json.parseToJsonElement(text) as? JsonArray ?: return null
        val tracks = arr.mapNotNull { it.obj() }
        val synced = tracks.firstOrNull { !it.jj("syncedLyrics")?.str().isNullOrBlank() }
        val chosen = synced ?: tracks.firstOrNull { !it.jj("plainLyrics")?.str().isNullOrBlank() } ?: return null
        val raw = chosen.jj("syncedLyrics")?.str() ?: chosen.jj("plainLyrics")?.str()
        return wrap("LrcLib", raw)
    }

    /**
     * Shared LRCLIB-shaped lookup against a public library base URL:
     * `GET {base}/api/get?track_name=&artist_name=&duration=` (seconds).
     * A miss answers 404 (surfaced as an exception by [getText]); the
     * returned track is verified against the request so a fuzzy hit for a
     * different song is rejected instead of showing wrong lyrics.
     */
    private suspend fun lrclibShaped(
        provider: String, baseUrl: String, title: String, artist: String, durationSec: Long
    ): ParsedLyrics? {
        val durParam = if (durationSec > 0) "&duration=${durationSec}" else ""
        val url = "$baseUrl/api/get?track_name=${enc(title)}&artist_name=${enc(artist)}$durParam"
        val root = json.parseToJsonElement(getText(url, uaHeaders())).obj() ?: return null
        val candTitle = root.jj("trackName")?.str() ?: root.jj("name")?.str()
        val candArtists = listOfNotNull(root.jj("artistName")?.str())
        if (!matchesRequest(title, artist, candTitle, candArtists)) return null
        val synced = root.jj("syncedLyrics")?.str()?.takeIf { it.isNotBlank() }
        val plain = root.jj("plainLyrics")?.str()?.takeIf { it.isNotBlank() }
        return wrap(provider, synced ?: plain)
    }

    /** Karalyr (https://www.karalyr.com): LRCLIB-compatible `/api/get`
     *  (exact title/artist/duration match, word-timing extra). The public
     *  deployment is tiny, so this mostly answers 404; self-hosted bases
     *  work unchanged. */
    suspend fun karalyr(title: String, artist: String, durationSec: Long): ParsedLyrics? =
        lrclibShaped("Karalyr", "https://www.karalyr.com", title, artist, durationSec)

    /**
     * LastWave: native `GET /v1/lyrics?title=&artist=` returns word-sync
     * JSON `{lines:[{start,end,text,isBg,words:[{text,start}]}]}`. The
     * LRCLIB-shaped `/api/get` is the fallback when the native endpoint
     * has no entry. Titles are verified before either result is used.
     */
    suspend fun lastWave(title: String, artist: String, durationSec: Long): ParsedLyrics? {
        val url = "https://clashgram.org/v1/lyrics?title=${enc(title)}&artist=${enc(artist)}"
        try {
            val root = json.parseToJsonElement(getText(url, uaHeaders())).obj()
            val linesArr = root?.jj("lines")?.arr()
            if (root != null && linesArr != null) {
                val candTitle = root.jj("title")?.str()
                val candArtists = listOfNotNull(root.jj("artist")?.str())
                if (matchesRequest(title, artist, candTitle, candArtists)) {
                    val lines = linesArr.mapNotNull { el ->
                        val o = el.obj() ?: return@mapNotNull null
                        val start = o.jj("start")?.lng() ?: return@mapNotNull null
                        val text = ((o.jj("text")?.str()).orEmpty()).trim()
                        if (text.isBlank()) null else LyricLine(start, text)
                    }
                    wrapLines("LastWave", lines, lines.joinToString("\n") { it.text })?.let { return it }
                }
            }
        } catch (e: Exception) {
            SourceLog.w(e, "LastWave native lyrics failed")
        }
        return lrclibShaped("LastWave", "https://clashgram.org", title, artist, durationSec)
    }

    /**
     * Lrcmux: `GET /get?artist=&title=&duration=&format=lrc&level=line`
     * answers plain LRC text (no JSON envelope). A miss answers 404.
     * `level=line` is used deliberately: the app's line model has no
     * per-word timing, so word-level payloads would only add noise.
     */
    suspend fun lrcmux(title: String, artist: String, durationSec: Long): ParsedLyrics? {
        val durParam = if (durationSec > 0) "&duration=$durationSec" else ""
        val url = "https://api.lrcmux.dev/get?artist=${enc(artist)}&title=${enc(title)}$durParam&format=lrc&level=line"
        val text = getText(url, uaHeaders())
        if (text.isBlank()) return null
        return parsePlainLrc("Lrcmux", text)
    }

    /**
     * AMLL TTML Database: native search (`/v1/lyrics/search`) then download
     * (`/v1/lyrics/get`) of the TTML payload, parsed by [parseTtml]. The
     * search is fuzzy, so candidates are re-verified with [matchesRequest]
     * (their lrclib-compatible endpoint demonstrably returns wrong songs).
     */
    suspend fun amll(title: String, artist: String, durationSec: Long): ParsedLyrics? {
        val searchUrl = "https://api.amll.dev/v1/lyrics/search?musicName=${enc(title)}&artistName=${enc(artist)}&pageSize=10"
        val root = json.parseToJsonElement(getText(searchUrl, uaHeaders())).obj() ?: return null
        val data = root.jj("data")?.obj() ?: return null
        val items = data.jj("items")?.arr()?.mapNotNull { it.obj() }.orEmpty()
        val match = items.firstOrNull { item ->
            val names = item.jj("musicNames")?.arr()?.mapNotNull { it.str() }.orEmpty()
            val artists = item.jj("artistNames")?.arr()?.mapNotNull { it.str() }.orEmpty()
            names.any { matchesRequest(title, artist, it, artists) }
        } ?: return null
        val filename = match.jj("filename")?.str() ?: return null
        val getUrl = "https://api.amll.dev/v1/lyrics/get?filename=${enc(filename)}"
        val getRoot = json.parseToJsonElement(getText(getUrl, uaHeaders())).obj() ?: return null
        val ttml = getRoot.jj("data")?.obj()?.jj("lyrics")?.str() ?: return null
        return parseTtml(ttml)
    }

    /**
     * Parses an AMLL TTML payload into line lyrics. Each `<p begin=...>`
     * is one line; nested `<span begin=...>` carry word timing (unused —
     * the app renders line-synced lyrics) while `<span ttm:role="x-translation">`
     * carries the line translation and is kept apart from the original
     * text. Times use TTML clock format (`mm:ss.mmm`, optionally `hh:`).
     */
    fun parseTtml(ttml: String): ParsedLyrics? {
        val pRe = Regex("""<p\b[^>]*\bbegin="([^"]+)"[^>]*>(.*?)</p>""", RegexOption.DOT_MATCHES_ALL)
        val transRe = Regex("""<span[^>]*x-translation[^>]*>(.*?)</span>""", RegexOption.DOT_MATCHES_ALL)
        val spanRe = Regex("""<span\b[^>]*>(.*?)</span>""", RegexOption.DOT_MATCHES_ALL)
        fun unescape(s: String): String = s
            .replace("&apos;", "'").replace("&quot;", "\"")
            .replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
            .replace(Regex("<[^>]+>"), "")
        val lines = mutableListOf<LyricLine>()
        for (m in pRe.findAll(ttml)) {
            val start = parseTtmlTime(m.groupValues[1]) ?: continue
            val inner = m.groupValues[2]
            val translation = transRe.find(inner)?.let { unescape(it.groupValues[1]).trim() }
            val withoutTrans = transRe.replace(inner, "")
            val text = spanRe.findAll(withoutTrans).joinToString("") { unescape(it.groupValues[1]) }.trim()
            if (text.isBlank()) continue
            val tr = translation?.takeIf { it.isNotBlank() && it != text }
            lines.add(LyricLine(start, text, tr))
        }
        return wrapLines("AMLL", lines, ttml)
    }

    private fun parseTtmlTime(value: String): Long? {
        val parts = value.trim().split(":")
        return try {
            when (parts.size) {
                2 -> {
                    val secParts = parts[1].split(".")
                    val sec = secParts[0].toLong()
                    val frac = if (secParts.size > 1) {
                        val f = secParts[1].padEnd(3, '0').take(3)
                        f.toLong()
                    } else 0L
                    parts[0].toLong() * 60000 + sec * 1000 + frac
                }
                3 -> {
                    val secParts = parts[2].split(".")
                    val sec = secParts[0].toLong()
                    val frac = if (secParts.size > 1) {
                        val f = secParts[1].padEnd(3, '0').take(3)
                        f.toLong()
                    } else 0L
                    parts[0].toLong() * 3600000 + parts[1].toLong() * 60000 + sec * 1000 + frac
                }
                1 -> {
                    val secParts = parts[0].split(".")
                    val sec = secParts[0].toLong()
                    val frac = if (secParts.size > 1) {
                        val f = secParts[1].padEnd(3, '0').take(3)
                        f.toLong()
                    } else 0L
                    sec * 1000 + frac
                }
                else -> null
            }
        } catch (e: Exception) {
            null
        }
    }

    /** Dispatches one public library by id. Never throws: a failed lookup
     *  (network error, 404, parse failure) returns null so the caller can
     *  move on to the next library in the chain. */
    suspend fun publicLyrics(
        source: PublicLyricsSource, title: String, artist: String, durationSec: Long
    ): ParsedLyrics? = try {
        when (source) {
            PublicLyricsSource.AMLL -> amll(title, artist, durationSec)
            PublicLyricsSource.KARALYR -> karalyr(title, artist, durationSec)
            PublicLyricsSource.LASTWAVE -> lastWave(title, artist, durationSec)
            PublicLyricsSource.LRCMUX -> lrcmux(title, artist, durationSec)
            PublicLyricsSource.LRCLIB -> lrcLib(title, artist)
        }
    } catch (e: Exception) {
        SourceLog.w(e, "public lyrics %s failed", source.id)
        null
    }

    suspend fun fetch(
        title: String,
        artist: String,
        durationSec: Long,
        enableKugou: Boolean = true,
        enableLrcLib: Boolean = true
    ): ParsedLyrics? {
        if (enableKugou) {
            try { kugou(title, artist, durationSec)?.let { return it } }
            catch (e: Exception) { SourceLog.w(e, "Kugou lyrics failed") }
        }
        if (enableLrcLib) {
            try { lrcLib(title, artist)?.let { return it } }
            catch (e: Exception) { SourceLog.w(e, "LrcLib failed") }
        }
        return null
    }
}
