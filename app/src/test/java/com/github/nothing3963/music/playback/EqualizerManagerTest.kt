package com.github.nothing3963.music.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EqualizerManagerTest {

    @Test fun presetIdsIncludeSystem() {
        assertTrue(EqualizerManager.presetIds.contains(EqualizerManager.PRESET_SYSTEM))
        assertTrue(EqualizerManager.presetIds.contains(EqualizerManager.PRESET_FLAT))
    }

    @Test fun remapIdentityAndClamp() {
        assertEquals(listOf(100, -200, 300), EqualizerManager.remapBands(listOf(100, -200, 300), 3, -1500, 1500))
        assertEquals(listOf(1500, -1500), EqualizerManager.remapBands(listOf(9999, -9999), 2, -1500, 1500))
    }

    @Test fun remapUpsamplesByInterpolation() {
        // 5-band rock (dB*100) -> 3 bands picks first/middle/last samples.
        val rock = listOf(500, 300, -100, 300, 500)
        assertEquals(listOf(500, -100, 500), EqualizerManager.remapBands(rock, 3, -1500, 1500))
        // 2 bands -> endpoints.
        assertEquals(listOf(500, 500), EqualizerManager.remapBands(rock, 2, -1500, 1500))
    }

    @Test fun remapEmptySourceIsSilence() {
        assertEquals(listOf(0, 0, 0, 0, 0), EqualizerManager.remapBands(emptyList(), 5, -1500, 1500))
        assertTrue(EqualizerManager.remapBands(listOf(1), 0, -1500, 1500).isEmpty())
    }

    @Test fun presetBandsMbMatchesReferenceOn5Bands() {
        val info = EqualizerManager.BandInfo(5, -1500, 1500, listOf(60f, 230f, 910f, 3600f, 14000f))
        assertEquals(listOf(0, 0, 0, 0, 0), EqualizerManager.presetBandsMb(EqualizerManager.PRESET_FLAT, info))
        assertEquals(listOf(500, 300, -100, 300, 500), EqualizerManager.presetBandsMb(EqualizerManager.PRESET_ROCK, info))
        assertEquals(listOf(-200, 300, 500, 200, -200), EqualizerManager.presetBandsMb(EqualizerManager.PRESET_POP, info))
    }

    @Test fun presetBandsMbClampsToDeviceRange() {
        val info = EqualizerManager.BandInfo(5, -1000, 1000, listOf(60f, 230f, 910f, 3600f, 14000f))
        // Rock +5dB stays within +-10dB; all within range here.
        assertEquals(listOf(500, 300, -100, 300, 500), EqualizerManager.presetBandsMb(EqualizerManager.PRESET_ROCK, info))
    }

    @Test fun presetBandsMbUnknownPresetFallsBackToFlat() {
        val info = EqualizerManager.BandInfo(5, -1500, 1500, listOf(60f, 230f, 910f, 3600f, 14000f))
        assertEquals(listOf(0, 0, 0, 0, 0), EqualizerManager.presetBandsMb("NOPE", info))
    }
}
