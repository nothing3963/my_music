package com.github.nothing3963.music.playback

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.github.nothing3963.music.models.SongItem
import com.github.nothing3963.music.models.Source
import com.github.nothing3963.music.playback.StreamPrefetcher.MAX_CONCURRENT
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.ConcurrentHashMap

/**
 * In-memory cache of resolved stream URLs. Never persisted: play URLs are
 * signed and expire, so only the stable per-source ids live in the database
 * (see `Song.sourceIds` / `source_song`). Keyed by source raw id + quality so
 * a URL prefetched for one source/quality is reused by playback of the same
 * source/quality.
 */
object StreamCache {
    private data class Entry(val url: String, val expiresAt: Long)

    /** Conservative lifetime: the shortest-lived source URL (NetEase weapi) lasts ~20 min. */
    private const val TTL_MS = 10 * 60_000L
    private const val MAX_ENTRIES = 256

    private val entries = object : LinkedHashMap<String, Entry>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>): Boolean =
            size > MAX_ENTRIES
    }

    private fun key(source: Source, rawId: String, quality: String?): String =
        "${source.name}:$rawId|${quality.orEmpty()}"

    @Synchronized
    fun get(source: Source, rawId: String, quality: String?): String? {
        val k = key(source, rawId, quality)
        val e = entries[k] ?: return null
        if (e.expiresAt <= System.currentTimeMillis()) {
            entries.remove(k)
            return null
        }
        return e.url
    }

    @Synchronized
    fun put(source: Source, rawId: String, quality: String?, url: String) {
        if (url.isBlank()) return
        entries[key(source, rawId, quality)] = Entry(url, System.currentTimeMillis() + TTL_MS)
    }

    /**
     * Drops every cached URL belonging to one source (its client was
     * unloaded); other sources keep their warmed URLs.
     */
    @Synchronized
    fun clearSource(source: Source) {
        val prefix = "${source.name}:"
        val it = entries.keys.iterator()
        while (it.hasNext()) {
            if (it.next().startsWith(prefix)) it.remove()
        }
    }

    @Synchronized
    fun clear() = entries.clear()
}

/**
 * Background stream prefetch: warms [StreamCache] for the songs about to play
 * (queue set, playlist save, next-item transition). Bounded to
 * [MAX_CONCURRENT] parallel resolves and deduplicated per media id, so
 * overlapping calls never duplicate work.
 */
object StreamPrefetcher {
    private const val MAX_CONCURRENT = 2
    private const val DEFAULT_DEPTH = 4

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gate = Semaphore(MAX_CONCURRENT)
    private val inFlight = ConcurrentHashMap.newKeySet<String>()

    /** Prefetches up to [limit] playable network songs of [items] starting at [fromIndex]. */
    fun prefetchSongs(items: List<SongItem>, fromIndex: Int = 0, limit: Int = DEFAULT_DEPTH) {
        items.drop(fromIndex).asSequence()
            .filter { it.source != Source.LOCAL }
            .filterNot { StreamResolver.isBlacklisted(it) }
            .take(limit)
            .forEach { item ->
                enqueue(
                    item.mediaId(),
                    item.title,
                    item.artists.joinToString(", ") { it.name }.ifBlank { item.artistText },
                    item.album?.title
                )
            }
    }

    /** Prefetches up to [limit] queue items starting at index [fromIndex]. */
    fun prefetchMedia(items: List<MediaItem>, fromIndex: Int = 0, limit: Int = DEFAULT_DEPTH) {
        items.drop(fromIndex).take(limit).forEach { item ->
            enqueue(
                item.mediaId,
                item.mediaMetadata.title?.toString(),
                item.mediaMetadata.artist?.toString(),
                item.mediaMetadata.albumTitle?.toString()
            )
        }
    }

    /** Prefetches the next playable queue items after the current one, skipping parked (source-off) songs. */
    fun prefetchNext(player: Player, depth: Int = DEFAULT_DEPTH) {
        // Random mode follows the invisible snapshot's order (not raw
        // playlist indices); off it, walk the timeline skipping parked songs.
        if (StreamResolver.randomMode.value) {
            val view = StreamResolver.queueView.value
            val pos = view.positionOf(player.currentMediaItemIndex)
            val picked = mutableListOf<MediaItem>()
            var p = pos + 1
            while (p < view.visibleIndices.size && picked.size < depth) {
                player.getMediaItemAt(view.visibleIndices[p])?.let { picked.add(it) }
                p++
            }
            if (picked.isNotEmpty()) prefetchMedia(picked)
            return
        }
        val picked = mutableListOf<MediaItem>()
        var idx = (player.currentMediaItemIndex + 1).coerceAtLeast(0)
        while (idx < player.mediaItemCount && picked.size < depth) {
            player.getMediaItemAt(idx)?.let { mi ->
                if (QueueView.isPlayable(mi.mediaId, StreamResolver.globalEnabled)) picked.add(mi)
            }
            idx++
        }
        if (picked.isNotEmpty()) prefetchMedia(picked)
    }

    private fun enqueue(mediaId: String, title: String?, artist: String?, album: String?) {
        if (mediaId.isBlank() || !inFlight.add(mediaId)) return
        scope.launch {
            try {
                gate.withPermit { StreamResolver.resolve(mediaId, title, artist, album) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Prefetch is best-effort; playback retries the full chain on demand.
            } finally {
                inFlight.remove(mediaId)
            }
        }
    }
}
