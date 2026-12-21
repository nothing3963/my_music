package com.github.nothing3963.music.service

import android.content.Context
import com.github.nothing3963.music.constants.Settings
import com.github.nothing3963.music.models.SongItem
import com.github.nothing3963.music.network.Capability
import com.github.nothing3963.music.network.LyricsClient
import com.github.nothing3963.music.network.ParsedLyrics
import com.github.nothing3963.music.playback.SourceClients
import com.github.nothing3963.music.playback.StreamResolver
import com.github.nothing3963.music.utils.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Lyrics resolution: the song's own source when enabled for it, with LrcLib
 * as a universal fallback provider (its own switch in Player settings), so a
 * source with lyrics off can still get words via LrcLib alone.
 */
class LyricsService(
    private val context: Context,
    private val sources: SourceService
) {

    suspend fun fetchLyrics(item: SongItem): ParsedLyrics? {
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
}
