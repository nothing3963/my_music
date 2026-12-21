package com.github.nothing3963.music.playback

import com.github.nothing3963.music.models.SongItem
import com.github.nothing3963.music.models.Source

/**
 * Playback-visibility view over the (never trimmed) underlying queue.
 *
 * The ExoPlayer timeline keeps every queued song; this view only decides
 * which queue indices are shown in the queue panel and reached by automatic
 * playback progression. It is rebuilt whenever the source configuration
 * changes (source switches), so closing a source parks its songs out of the
 * view and reopening it brings them back at their original positions —
 * the underlying queue order is never touched.
 *
 * An item stays visible when:
 * - it is the currently playing item (never hidden mid-play), or
 * - its source is LOCAL (local files are always playable), or
 * - its source is currently enabled in [StreamResolver.globalEnabled].
 *
 * The builder is a pure function of the queue's media ids, the enabled set,
 * and the current index, so the mapping logic is unit-testable.
 */
object QueueView {

    /** Playable result of one [build]: the visible playlist indices, in order. */
    class View(val visibleIndices: List<Int>) {
        /** True when [playlistIndex] is part of the view. */
        fun contains(playlistIndex: Int): Boolean = playlistIndex in visibleIndices.toSet()

        /**
         * First visible index strictly after [fromIndex] (scan, no wraparound),
         * or -1 when none follows. Automatic progression uses this so songs
         * parked out of the view are skipped instead of started.
         */
        fun nextAfter(fromIndex: Int): Int =
            visibleIndices.firstOrNull { it > fromIndex } ?: -1

        /**
         * Target for automatic progression after the item at [fromIndex]
         * finishes: the next visible index after it, or — when no visible
         * item follows — the last visible index instead of stopping on a
         * parked (source-off) song. Never returns [fromIndex] itself (the
         * view exempts the current index, so it may be the only visible
         * entry); -1 when no other visible item exists.
         */
        fun nextOrLast(fromIndex: Int): Int =
            visibleIndices.firstOrNull { it > fromIndex }
                ?: visibleIndices.lastOrNull { it != fromIndex }
                ?: -1

        /** View position of [playlistIndex], or -1 when it is not visible. */
        fun positionOf(playlistIndex: Int): Int = visibleIndices.indexOf(playlistIndex)
    }

    /** Whether queue entry [mediaId] is playable under [enabledSources]. */
    fun isPlayable(mediaId: String, enabledSources: Set<Source>): Boolean {
        val (source, _) = SongItem.fromMediaId(mediaId)
        if (source == Source.LOCAL) return true
        return source in enabledSources
    }

    /**
     * Builds the view for a queue described by its media ids (in playlist
     * order). [currentIndex] is always kept visible, even when its source
     * was just switched off; [enabledSources] decides for all other entries.
     */
    fun build(mediaIds: List<String>, enabledSources: Set<Source>, currentIndex: Int): View {
        val visible = mediaIds.indices.filter { index ->
            index == currentIndex || isPlayable(mediaIds[index], enabledSources)
        }
        return View(visible)
    }
}
