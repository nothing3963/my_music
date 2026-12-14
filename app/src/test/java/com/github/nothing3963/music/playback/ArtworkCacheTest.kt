package com.github.nothing3963.music.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtworkCacheTest {

    @Test fun scaledDimensionsDownscalesLongestSide() {
        // AVRCP Imaging Thumbnail Format cap: max 200px on the longest side.
        assertEquals(200 to 200, ArtworkCache.scaledDimensions(1024, 1024))
        assertEquals(200 to 100, ArtworkCache.scaledDimensions(800, 400))
        assertEquals(100 to 200, ArtworkCache.scaledDimensions(400, 800))
    }

    @Test fun scaledDimensionsKeepsSmallImages() {
        assertEquals(200 to 150, ArtworkCache.scaledDimensions(200, 150))
        assertEquals(160 to 120, ArtworkCache.scaledDimensions(160, 120))
    }

    @Test fun scaledDimensionsHandlesDegenerateSizes() {
        assertEquals(0 to 100, ArtworkCache.scaledDimensions(0, 100))
        assertEquals(100 to 0, ArtworkCache.scaledDimensions(100, 0))
    }

    @Test fun capForDimensionTiers() {
        assertEquals(64 * 1024, ArtworkCache.capForDimension(160))
        assertEquals(64 * 1024, ArtworkCache.capForDimension(200))
        assertEquals(128 * 1024, ArtworkCache.capForDimension(256))
        assertEquals(256 * 1024, ArtworkCache.capForDimension(512))
    }

    @Test fun cacheNameIsStableSha256Jpg() {
        val name = ArtworkCache.cacheName("https://example.com/a.jpg")
        assertEquals(name, ArtworkCache.cacheName("https://example.com/a.jpg"))
        assertTrue(name.endsWith(".v2_200.jpg"))
        assertEquals(75, name.length)
        assertNotEquals(name, ArtworkCache.cacheName("https://example.com/b.jpg"))
    }
}
