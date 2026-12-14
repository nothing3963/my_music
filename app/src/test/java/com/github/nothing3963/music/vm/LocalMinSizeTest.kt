package com.github.nothing3963.music.vm

import com.github.nothing3963.music.service.passesLocalMinDuration
import com.github.nothing3963.music.service.passesLocalMinSize
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalMinSizeTest {

    @Test fun defaultOneMegabyteThreshold() {
        assertFalse(passesLocalMinSize(512L * 1024, 1))
        assertFalse(passesLocalMinSize(1024L * 1024 - 1, 1))
        assertTrue(passesLocalMinSize(1024L * 1024, 1))
        assertTrue(passesLocalMinSize(5L * 1024 * 1024, 1))
    }

    @Test fun defaultThirtySecondThreshold() {
        assertFalse(passesLocalMinDuration(29_999L, 30))
        assertTrue(passesLocalMinDuration(30_000L, 30))
        assertTrue(passesLocalMinDuration(240_000L, 30))
    }

    @Test fun zeroDurationDisablesFilterAndUnknownKept() {
        assertTrue(passesLocalMinDuration(1L, 0))
        assertTrue(passesLocalMinDuration(0L, 30))
        assertFalse(passesLocalMinDuration(59_000L, 60))
        assertTrue(passesLocalMinDuration(60_000L, 60))
    }

    @Test fun zeroDisablesFilterAndUnknownSizeKept() {
        assertTrue(passesLocalMinSize(1L, 0))
        assertTrue(passesLocalMinSize(0L, 5))
        assertFalse(passesLocalMinSize(4L * 1024 * 1024, 5))
        assertTrue(passesLocalMinSize(5L * 1024 * 1024, 5))
    }
}
