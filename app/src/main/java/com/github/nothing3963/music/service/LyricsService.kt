package com.github.nothing3963.music.service

import android.content.Context
import com.github.nothing3963.music.constants.Settings
import com.github.nothing3963.music.models.SongItem
import com.github.nothing3963.music.models.Source
import com.github.nothing3963.music.network.Capability
import com.github.nothing3963.music.network.LyricsClient
import com.github.nothing3963.music.network.ParsedLyrics
import com.github.nothing3963.music.network.PublicLyricsSource
import com.github.nothing3963.music.network.SourceLog
import com.github.nothing3963.music.network.formatPublicLyrics
import com.github.nothing3963.music.network.formatPublicLyricsEnabled
import com.github.nothing3963.music.network.parsePublicLyricsEnabled
import com.github.nothing3963.music.network.parsePublicLyricsOrder
import com.github.nothing3963.music.network.streamSourceOrder
import com.github.nothing3963.music.playback.SourceClients
import com.github.nothing3963.music.playback.StreamResolver
import com.github.nothing3963.music.utils.Prefs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * Lyrics resolution (AUTO chain):
 *  - online song: own source (when enabled for it) -> public lyric libraries
 *    (LastWave/Karalyr/LrcLib/Lrcmux/AMLL in the user order) -> candidate
 *    sources in candidate order, own source skipped (already tried first);
 *  - local song: embedded lyrics in the file -> public lyric libraries ->
 *    candidate sources
 *    in candidate order.
 * Public libraries only run when the master switch and their own enable
 * switch are on; candidate sources only run when their per-source lyrics
 * switch is on.
 *
 * A per-song [sourceOverride] (chosen from the lyrics view's source switch)
 * bypasses that chain and fetches from exactly one provider.
 */
class LyricsService(
    private val context: Context,
    private val sources: SourceService
) {

    /**
     * Shared in-flight + result cache keyed by mediaId + override +
     * duration-known flag, so the
     * full player and the mini player bar resolve the SAME [ParsedLyrics]
     * timeline for a track instead of racing two independent fetches that
     * can land on different versions (different providers / durations) and
     * roll out of sync with each other — most visible right after an
     * auto-resume on cold start, when both fetch at once. Successful
     * results are kept for the process lifetime (bounded by eviction
     * below); a null result is NOT kept, so a transient network failure
     * can still be retried by a later composition.
     */
    private val lyricsInFlight = ConcurrentHashMap<String, CompletableDeferred<ParsedLyrics?>>()
    // Access-order LinkedHashMap used as a tiny LRU (cap below); all
    // access is synchronized on the map itself. Eviction is manual on
    // insert because Kotlin does not expose Java's removeEldestEntry hook.
    private val lyricsDone = LinkedHashMap<String, ParsedLyrics>(16, 0.75f, true)
    private val lyricsDoneCap = 24

    /**
     * Cache key for [loadLyrics]: the track mediaId + normalized override +
     * whether the fetch knew the track duration. Providers pick a lyric
     * version by duration, so a timeline fetched while the duration was
     * still unknown (cold-start auto-resume, before the player reports it)
     * must not satisfy a later duration-aware caller — see [loadLyrics].
     */
    internal fun lyricsKey(mediaId: String, sourceOverride: String?, knownDuration: Boolean = true): String {
        val ov = sourceOverride?.trim()?.uppercase()?.takeIf { it.isNotEmpty() && it != "AUTO" } ?: ""
        return "$mediaId|$ov|${if (knownDuration) "k" else "u"}"
    }

    /**
     * Cached/deduped [fetchLyrics] for the player + mini-bar surfaces:
     * concurrent callers for the same track share one fetch and receive
     * the identical [ParsedLyrics] instance. The first caller's [item]
     * drives the fetch (both callers build equivalent items for the same
     * mediaId); later callers reuse the in-flight/result entry.
     */
    suspend fun loadLyrics(item: SongItem, sourceOverride: String? = null): ParsedLyrics? {
        val mediaId = item.mediaId()
        val known = item.duration > 0
        val key = lyricsKey(mediaId, sourceOverride, known)
        synchronized(lyricsDone) {
            lyricsDone[key]?.let { return it }
            // An unknown-duration caller may reuse a timeline fetched with a
            // known duration (it is at least as trustworthy); a known-duration
            // caller must NOT reuse an unknown-duration entry — that fetch
            // picked its version without the duration and can be a different
            // recording's lyrics, which then sticks for the whole process.
            if (!known) lyricsDone[lyricsKey(mediaId, sourceOverride, true)]?.let { return it }
        }
        val mine = CompletableDeferred<ParsedLyrics?>()
        val existing = lyricsInFlight.putIfAbsent(key, mine)
        if (existing != null) return existing.await()
        try {
            val result = fetchLyrics(item, sourceOverride)
            if (result != null) synchronized(lyricsDone) {
                lyricsDone[key] = result
                while (lyricsDone.size > lyricsDoneCap) {
                    val eldest = lyricsDone.entries.firstOrNull()?.key ?: break
                    lyricsDone.remove(eldest)
                }
            }
            mine.complete(result)
            return result
        } catch (e: Throwable) {
            mine.completeExceptionally(e)
            throw e
        } finally {
            lyricsInFlight.remove(key, mine)
        }
    }

    /**
     * Drops every cached/in-flight timeline for [mediaId] (all overrides
     * and both duration flags). Called when the user explicitly picks
     * AUTO for a song: re-picking "automatic" must re-run the automatic
     * chain instead of reusing whatever timeline a previous pick (or an
     * earlier automatic fetch with an unknown duration) left in cache.
     */
    fun invalidateLyrics(mediaId: String) {
        synchronized(lyricsDone) {
            val it = lyricsDone.entries.iterator()
            while (it.hasNext()) {
                if (it.next().key.substringBefore("|") == mediaId) it.remove()
            }
        }
        for (k in lyricsInFlight.keys.toList()) {
            if (k.substringBefore("|") == mediaId) lyricsInFlight.remove(k)
        }
    }

    suspend fun fetchLyrics(item: SongItem, sourceOverride: String? = null): ParsedLyrics? {
        val override = sourceOverride?.trim()?.uppercase()?.takeIf { it.isNotEmpty() && it != "AUTO" }
        if (override != null) return fetchLyricsFromOverride(item, override)
        val cfg = sources.sourceConfig()
        val publicMasterOn = Prefs.readAsync(context, Settings.PublicLyricsMasterEnabled, true)
        val publicEnabled = if (publicMasterOn) {
            parsePublicLyricsEnabled(Prefs.readNullableAsync(context, Settings.PublicLyricsEnabled))
        } else {
            emptySet()
        }
        val publicOrder = parsePublicLyricsOrder(Prefs.readAsync(context, Settings.PublicLyricsOrder, formatPublicLyrics(PublicLyricsSource.DEFAULT_ORDER)))
        val artist = item.artists.joinToString(", ") { it.name }.ifBlank { item.artistText ?: "" }
        val dur = if (item.duration > 0) item.duration else -1L
        return withContext(Dispatchers.IO) {
            val fetchClient = LyricsClient(StreamResolver.http)
            // 1) Own source (online) or embedded file lyrics (local).
            if (item.source == Source.LOCAL) {
                embeddedLyrics(item)?.let { return@withContext it }
            } else {
                ownSourceLyrics(item, cfg.lyricsEnabled)?.let { return@withContext it }
            }
            // 1.5) Public lyric libraries in the user order (each gated by its
            // own switch). Time-boxed with the candidate walk below so a hung
            // library can't stall the load.
            withTimeoutOrNull(30_000L) {
                for (lib in publicOrder) {
                    if (lib !in publicEnabled) continue
                    fetchClient.publicLyrics(lib, item.title, artist, dur)?.let { return@withTimeoutOrNull it }
                }
                null
            }?.let { return@withContext it }
            // 2) Candidate sources in candidate order, own source skipped:
            // it was already tried first (online) or has no client (local).
            // The whole walk is time-boxed so one hung source can't stall
            // the lyric load forever.
            withTimeoutOrNull(30_000L) {
                for (cand in streamSourceOrder(item.source, cfg.candidateOrder, cfg.candidatesEnabled)) {
                    candidateLyrics(cand, item, artist, dur, cfg.lyricsEnabled)?.let { return@withTimeoutOrNull it }
                }
                null
            }?.let { return@withContext it }
            null
        }
    }

    /** Online songs only: the song's own source when loaded, lyrics-enabled
     *  and LYRICS-capable. Kuwo/QQ resolve through the shared fetch client
     *  (their descriptors set lyricsViaFetchClient); their own lyrics()
     *  still runs first so QQ's timestamp-aligned official lyric wins. */
    private suspend fun ownSourceLyrics(item: SongItem, lyricsEnabled: Set<Source>): ParsedLyrics? {
        val client = sources.songSourceOrNull(item.source) ?: return null
        if (item.source !in lyricsEnabled || Capability.LYRICS !in client.capabilities) return null
        if (SourceClients.descriptorInfoOf(item.source, null)?.lyricsViaFetchClient == true) {
            client.lyrics(item)?.let { return it }
            return LyricsClient(StreamResolver.http).fetch(item.title, artistOf(item), durationOf(item), true, false)
        }
        return client.lyrics(item)
    }

    /** Candidate-source lyrics by title/artist search, then that source's
     *  own lyrics endpoint where it has one. Kugou/Kuwo go through the
     *  shared fetch client (kugou by title/artist/duration, Kuwo via fetch);
     *  QQ/NetEase resolve the song in their own catalogue first. */
    private suspend fun candidateLyrics(
        cand: Source, item: SongItem, artist: String, dur: Long, lyricsEnabled: Set<Source>
    ): ParsedLyrics? {
        if (cand == item.source || cand !in lyricsEnabled) return null
        return try {
            val fetchClient = LyricsClient(StreamResolver.http)
            when (cand) {
                Source.KUGOU -> fetchClient.kugou(item.title, artist, dur)
                Source.KUWO -> fetchClient.fetch(item.title, artist, dur, true, false)
                Source.QQ, Source.NETEASE -> {
                    val client = sources.songSourceOrNull(cand) ?: return null
                    if (Capability.LYRICS !in client.capabilities) return null
                    val target = client.searchBest(item.title, artist) ?: return null
                    client.lyrics(target)
                }
                else -> null
            }
        } catch (e: Exception) {
            SourceLog.w(e, "candidate lyrics %s failed", cand)
            null
        }
    }

    /** Local songs only: ID3 USLT (or a same-name .lrc sidecar) embedded in
     *  the audio file, parsed with the shared LRC parser. */
    private suspend fun embeddedLyrics(item: SongItem): ParsedLyrics? {
        val id = item.id.trim()
        if (id.isBlank()) return null
        val uri = if (id.contains('/') || id.contains('\\')) {
            try { java.io.File(id).toURI().toURL().toExternalForm() } catch (e: Exception) { null }
        } else {
            android.net.Uri.withAppendedPath(
                android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id
            ).toString()
        } ?: return null
        val raw = try {
            LocalTagReader(context).readEmbeddedLyrics(uri)
        } catch (e: Exception) {
            SourceLog.w(e, "embedded lyrics read failed")
            null
        } ?: return null
        val lines = LyricsClient(StreamResolver.http).parseLrc(raw)
        if (lines.isEmpty()) return null
        return ParsedLyrics("EMBEDDED", lines, raw)
    }

    private fun artistOf(item: SongItem): String =
        item.artists.joinToString(", ") { it.name }.ifBlank { item.artistText ?: "" }

    private fun durationOf(item: SongItem): Long = if (item.duration > 0) item.duration else -1L

    /**
     * One explicit provider chosen in the lyrics view ("KUGOU" /
     * "KUWO" / "QQ" / "NETEASE" or a public library). A manual pick
     * overrides the per-source lyrics config and there is no fallback to
     * another provider — null shows the empty state and the user can pick
     * another source or AUTO. Public libraries ("AMLL"/"KARALYR"/
     * "LASTWAVE"/"LRCMUX"/"LRCLIB") stay gated by their own switch.
     * QQ/NetEase ids are source-specific, so a cross-source pick
     * first resolves the song in that source by title/artist, then asks it
     * for lyrics.
     */
    private suspend fun fetchLyricsFromOverride(item: SongItem, override: String): ParsedLyrics? {
        // Public libraries keep their own enable switches even for an
        // explicit pick (the UI only offers enabled ones, but a stored pick
        // can outlive a later switch-off).
        val publicLib = PublicLyricsSource.fromId(override)
        if (publicLib != null) {
            if (!Prefs.readAsync(context, Settings.PublicLyricsMasterEnabled, true)) return null
            val enabled = parsePublicLyricsEnabled(Prefs.readNullableAsync(context, Settings.PublicLyricsEnabled))
            if (publicLib !in enabled) return null
        }
        val artist = item.artists.joinToString(", ") { it.name }.ifBlank { item.artistText ?: "" }
        val dur = if (item.duration > 0) item.duration else -1L
        val fetchClient = LyricsClient(StreamResolver.http)
        return withContext(Dispatchers.IO) {
            try {
                when (override) {
                    "KUGOU" -> fetchClient.kugou(item.title, artist, dur)
                    "KUWO" -> fetchClient.fetch(item.title, artist, dur, true, true)
                    publicLib?.name -> publicLib?.let { fetchClient.publicLyrics(it, item.title, artist, dur) }
                    "QQ", "NETEASE" -> {
                        val src = Source.fromStoredId(override) ?: return@withContext null
                        val client = sources.songSourceOrNull(src) ?: return@withContext null
                        if (Capability.LYRICS !in client.capabilities) return@withContext null
                        val target = if (src == item.source) item
                            else client.searchBest(item.title, artist) ?: return@withContext null
                        client.lyrics(target)
                    }
                    else -> null
                }
            } catch (e: Exception) {
                SourceLog.w(e, "explicit lyrics source %s failed", override)
                null
            }
        }
    }
}

/** Parses the per-song lyrics-source overrides pref ("mediaId=SOURCE;..."). */
fun parseLyricsSourceOverrides(raw: String): Map<String, String> {
    val overrides = LinkedHashMap<String, String>()
    for (part in raw.split(";")) {
        val entry = part.trim()
        if (entry.isEmpty()) continue
        val sep = entry.indexOf('=')
        if (sep <= 0) continue
        val mediaId = entry.substring(0, sep).trim()
        val source = entry.substring(sep + 1).trim().uppercase()
        if (mediaId.isNotEmpty() && source.isNotEmpty()) overrides[mediaId] = source
    }
    return overrides
}

/** Serializes per-song lyrics-source overrides for [Settings.LyricsSourceOverrides]. */
fun formatLyricsSourceOverrides(overrides: Map<String, String>): String =
    overrides.entries.joinToString(";") { "${it.key}=${it.value.uppercase()}" }
