package com.github.nothing3963.music.service

import android.content.Context
import com.github.nothing3963.music.constants.Settings
import com.github.nothing3963.music.models.SongItem
import com.github.nothing3963.music.models.Source
import com.github.nothing3963.music.network.Capability
import com.github.nothing3963.music.network.LyricsClient
import com.github.nothing3963.music.network.ParsedLyrics
import com.github.nothing3963.music.network.SourceLog
import com.github.nothing3963.music.playback.SourceClients
import com.github.nothing3963.music.playback.StreamResolver
import com.github.nothing3963.music.utils.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Lyrics resolution: the song's own source when enabled for it, with LrcLib
 * as a universal fallback provider (its own switch in Player settings), so a
 * source with lyrics off can still get words via LrcLib alone.
 *
 * A per-song [sourceOverride] (chosen from the lyrics view's source switch)
 * bypasses that chain and fetches from exactly one provider.
 */
class LyricsService(
    private val context: Context,
    private val sources: SourceService
) {

    suspend fun fetchLyrics(item: SongItem, sourceOverride: String? = null): ParsedLyrics? {
        val override = sourceOverride?.trim()?.uppercase()?.takeIf { it.isNotEmpty() && it != "AUTO" }
        if (override != null) return fetchLyricsFromOverride(item, override)
        val cfg = sources.sourceConfig()
        // Unloaded (disabled) sources have no client: no source lyrics fetch.
        // Session credentials stay in prefs; re-enabling reloads the client.
        val client = sources.songSourceOrNull(item.source)
        val sourceOn = client != null && item.source in cfg.lyricsEnabled &&
            Capability.LYRICS in client.capabilities
        val enableLrc = Prefs.readAsync(context, Settings.EnableLrcLib, true)
        if (!sourceOn && !enableLrc) return null
        val artist = item.artists.joinToString(", ") { it.name }.ifBlank { item.artistText ?: "" }
        val dur = if (item.duration > 0) item.duration else -1L
        return withContext(Dispatchers.IO) {
            if (sourceOn) {
                // Kuwo/QQ resolve lyrics through the shared fetch client (their
                // descriptors set lyricsViaFetchClient); other sources use
                // their own lyrics(), with LrcLib as fallback.
                if (SourceClients.descriptorInfoOf(item.source, null)?.lyricsViaFetchClient == true) {
                    // Prefer the source's own lyrics() when it carries data:
                    // QQ's official endpoint returns timestamp-aligned
                    // lyric+trans, which the shared Kugou/LrcLib fetch cannot
                    // supply. Kuwo's lyrics() delegates to the same fetch, so
                    // behaviour there is unchanged; fetch stays as fallback.
                    client!!.lyrics(item)?.let { return@withContext it }
                    LyricsClient(StreamResolver.http).fetch(item.title, artist, dur, true, enableLrc)
                } else {
                    client!!.lyrics(item)
                        ?: if (enableLrc) LyricsClient(StreamResolver.http).fetch(item.title, artist, dur, false, true) else null
                }
            } else {
                // Source lyrics off: LrcLib only.
                LyricsClient(StreamResolver.http).fetch(item.title, artist, dur, false, true)
            }
        }
    }

    /**
     * One explicit provider chosen in the lyrics view ("KUGOU" / "LRCLIB" /
     * "KUWO" / "QQ" / "NETEASE"). A manual pick overrides the global enable
     * switches and the per-source lyrics config; there is no fallback to
     * another provider — null shows the empty state and the user can pick
     * another source or AUTO. QQ/NetEase ids are source-specific, so a
     * cross-source pick first resolves the song in that source by
     * title/artist, then asks it for lyrics.
     */
    private suspend fun fetchLyricsFromOverride(item: SongItem, override: String): ParsedLyrics? {
        val artist = item.artists.joinToString(", ") { it.name }.ifBlank { item.artistText ?: "" }
        val dur = if (item.duration > 0) item.duration else -1L
        val fetchClient = LyricsClient(StreamResolver.http)
        return withContext(Dispatchers.IO) {
            try {
                when (override) {
                    "KUGOU" -> fetchClient.kugou(item.title, artist, dur)
                    "LRCLIB" -> fetchClient.lrcLib(item.title, artist)
                    "KUWO" -> fetchClient.fetch(item.title, artist, dur, true, true)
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
