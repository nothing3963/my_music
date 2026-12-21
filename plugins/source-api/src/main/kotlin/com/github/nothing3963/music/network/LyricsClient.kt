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
