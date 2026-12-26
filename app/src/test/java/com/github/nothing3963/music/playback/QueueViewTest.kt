package com.github.nothing3963.music.playback

import com.github.nothing3963.music.models.Source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class QueueViewTest {
    private fun id(source: Source, raw: String): String = when (source) {
        Source.YOUTUBE -> "YT:$raw"
        Source.NETEASE -> "NE:$raw"
        Source.QQ -> "QQ:$raw"
        Source.KUWO -> "KUWO:$raw"
        Source.KUGOU -> "KG:$raw"
        Source.LOCAL -> "LOCAL:$raw"
    }

    private val queue = listOf(
        id(Source.YOUTUBE, "yt1"),
        id(Source.NETEASE, "ne1"),
        id(Source.LOCAL, "/music/local.mp3"),
        id(Source.QQ, "qq1"),
        id(Source.KUWO, "kw1"),
    )

    private val allEnabled = setOf(Source.YOUTUBE, Source.NETEASE, Source.QQ, Source.KUWO, Source.KUGOU, Source.LOCAL)

    @Test fun allSourcesEnabledShowsEverything() {
        val view = QueueView.build(queue, allEnabled, currentIndex = 0)
        assertEquals(listOf(0, 1, 2, 3, 4), view.visibleIndices)
    }

    @Test fun disabledSourceSongsAreParked() {
        val view = QueueView.build(queue, allEnabled - Source.NETEASE - Source.KUWO, currentIndex = 0)
        assertEquals(listOf(0, 2, 3), view.visibleIndices)
    }

    @Test fun currentItemStaysVisibleWhenItsSourceCloses() {
        val view = QueueView.build(queue, allEnabled - Source.NETEASE, currentIndex = 1)
        assertTrue(view.contains(1))
        assertFalse(QueueView.isPlayable(queue[1], allEnabled - Source.NETEASE))
    }

    @Test fun currentItemStaysVisibleEvenWithNoSourcesEnabled() {
        val view = QueueView.build(queue, emptySet(), currentIndex = 3)
        assertEquals(listOf(2, 3), view.visibleIndices)
    }

    @Test fun localAlwaysPlayable() {
        assertTrue(QueueView.isPlayable(queue[2], emptySet()))
        assertTrue(QueueView.isPlayable(queue[2], allEnabled))
    }

    @Test fun nextAfterSkipsParkedSongs() {
        val view = QueueView.build(queue, allEnabled - Source.NETEASE - Source.KUWO, currentIndex = 0)
        assertEquals(2, view.nextAfter(0))
        assertEquals(3, view.nextAfter(2))
        assertEquals(-1, view.nextAfter(3))
        assertEquals(-1, view.nextAfter(4))
    }

    @Test fun nextOrLastFallsBackToLastVisible() {
        // Visible: [0, 2, 3]; index 4 is parked (KUWO off).
        val view = QueueView.build(queue, allEnabled - Source.NETEASE - Source.KUWO, currentIndex = 0)
        assertEquals(2, view.nextOrLast(0))
        assertEquals(3, view.nextOrLast(2))
        // Nothing after 3/4 is visible: fall back to the last visible item.
        val noNext = QueueView.build(queue, allEnabled - Source.NETEASE - Source.KUWO, currentIndex = 4)
        assertEquals(3, noNext.nextOrLast(4))
    }

    @Test fun nextOrLastNeverReturnsSelf() {
        // Only the current item is visible (all other sources off) -> -1.
        val view = QueueView.build(queue, emptySet(), currentIndex = 1)
        // Index 2 is LOCAL and therefore always visible: [1, 2].
        assertEquals(listOf(1, 2), view.visibleIndices)
        assertEquals(2, view.nextOrLast(1))
        // Only visible entry is someone else -> that entry.
        val other = QueueView.build(queue, emptySet(), currentIndex = 2)
        // Visible [2]; asking after a parked tail falls back to it.
        assertEquals(listOf(2), other.visibleIndices)
        assertEquals(2, other.nextOrLast(4))
        assertEquals(-1, other.nextOrLast(2))
    }

    @Test fun positionOfMapsViewPositions() {
        val view = QueueView.build(queue, allEnabled - Source.NETEASE - Source.KUWO, currentIndex = 0)
        assertEquals(0, view.positionOf(0))
        assertEquals(1, view.positionOf(2))
        assertEquals(-1, view.positionOf(1))
    }

    // --- Random-mode snapshot navigation (position-based) ---

    @Test fun permutedViewNavigatesByPositionNotRawIndex() {
        val view = QueueView.View(listOf(3, 0, 4, 1))
        assertEquals(0, view.nextPositionAfter(3))
        assertEquals(4, view.nextPositionAfter(0))
        assertEquals(1, view.nextPositionAfter(4))
        assertEquals(-1, view.nextPositionAfter(1))
        assertEquals(3, view.prevPositionBefore(0))
        assertEquals(0, view.prevPositionBefore(4))
        assertEquals(4, view.prevPositionBefore(1))
        assertEquals(-1, view.prevPositionBefore(3))
        assertEquals(3, view.nextPositionAfter(2))
        assertEquals(3, view.nextAfterPosition(-1))
    }

    @Test fun randomBatchKeepsOnlyMinimaAndCurrentFirst() {
        val counts = mapOf("0" to 2, "1" to 0, "2" to 0, "3" to 5, "4" to 1)
        val order = QueueView.randomBatchOrder(
            size = 5,
            minima = counts,
            qualifies = { true },
            currentIndex = 2,
            random = Random(42)
        )!!
        assertEquals(2, order.first())
        assertEquals(setOf(1, 2), order.toSet())
        assertEquals(2, order.size)
    }

    @Test fun randomBatchIsDeterministicUnderSeed() {
        val counts = mapOf("0" to 0, "1" to 0, "2" to 0, "3" to 0, "4" to 0)
        val a = QueueView.randomBatchOrder(5, counts, { true }, 0, Random(7))
        val b = QueueView.randomBatchOrder(5, counts, { true }, 0, Random(7))
        assertEquals(a, b)
        assertEquals(0, a!!.first())
        assertEquals(setOf(0, 1, 2, 3, 4), a.toSet())
    }

    @Test fun randomBatchNullWhenNothingEligibleOrCurrentMissing() {
        assertEquals(null, QueueView.randomBatchOrder(0, emptyMap(), { true }, 0, Random(1)))
        assertEquals(null, QueueView.randomBatchOrder(3, emptyMap(), { false }, 1, Random(1)))
        assertEquals(null, QueueView.randomBatchOrder(3, emptyMap(), { it != 2 }, 2, Random(1)))
    }
}
