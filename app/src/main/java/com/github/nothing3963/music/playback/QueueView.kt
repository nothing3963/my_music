package com.github.nothing3963.music.playback

import com.github.nothing3963.music.models.SongItem
import com.github.nothing3963.music.models.Source
import kotlin.random.Random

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
 * Random mode keeps the same machinery but the view is an invisible,
 * permuted snapshot of the playlist: [View.visibleIndices] holds only the
 * smallest-today-count batch (shuffled, current song first), and
 * progression follows view *positions*, not raw playlist indices. The
 * queue panel keeps rendering the underlying playlist order and never
 * shows this snapshot.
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

        /**
         * Visible index at view position [pos] + 1, or -1 at the batch tail.
         * A negative [pos] (current song not in this view) yields the first
         * visible index, so manual next still advances somewhere sensible.
         */
        fun nextAfterPosition(pos: Int): Int = when {
            pos < 0 -> visibleIndices.firstOrNull() ?: -1
            else -> visibleIndices.getOrNull(pos + 1) ?: -1
        }

        /** Visible index at view position [pos] - 1, or -1 at the head. */
        fun prevBeforePosition(pos: Int): Int =
            if (pos <= 0) -1 else visibleIndices.getOrNull(pos - 1) ?: -1

        /** Next item in view order after [fromIndex]'s position (-1 at batch tail / prev edge). */
        fun nextPositionAfter(fromIndex: Int): Int = nextAfterPosition(positionOf(fromIndex))

        /** Previous item in view order before [fromIndex]'s position (-1 at batch head). */
        fun prevPositionBefore(fromIndex: Int): Int = prevBeforePosition(positionOf(fromIndex))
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

    /**
     * Random-mode snapshot order for a queue of [size] entries: the eligible
     * indices ([qualifies] true, i.e. playable + current-exempt) whose today
     * play count ([minima], missing = 0) is minimal, shuffled, with
     * [currentIndex] fixed at the front. Returns null when no eligible
     * entry exists or the current index is not eligible (queue empty,
     * current missing, or its source closed and not exempted by the caller
     * — callers exempt the current index in [qualifies]).
     */
    fun randomBatchOrder(
        size: Int,
        minima: Map<String, Int>,
        qualifies: (Int) -> Boolean,
        currentIndex: Int,
        random: Random = Random.Default
    ): List<Int>? {
        if (size <= 0) return null
        val eligible = (0 until size).filter(qualifies)
        if (eligible.isEmpty() || currentIndex !in eligible) return null
        val minCount = eligible.minOfOrNull { minima[it.toString()] ?: 0 } ?: return null
        val batch = eligible.filter { (minima[it.toString()] ?: 0) == minCount }.toMutableList()
        for (i in batch.lastIndex downTo 1) {
            val j = random.nextInt(i + 1)
            val tmp = batch[i]; batch[i] = batch[j]; batch[j] = tmp
        }
        batch.remove(currentIndex)
        return listOf(currentIndex) + batch
    }
}
