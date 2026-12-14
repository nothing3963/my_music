package com.github.nothing3963.music.db

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtistNamesTest {

    @Test fun ampSplitsWhenAnyNameIsChinese() {
        assertEquals(listOf("周杰伦", "林俊杰"), splitArtistNames("周杰伦&林俊杰"))
        assertEquals(listOf("周杰伦", "林俊杰"), splitArtistNames("周杰伦＆林俊杰"))
        assertEquals(listOf("周杰伦", "林俊杰", "五月天"), splitArtistNames("周杰伦&林俊杰、五月天"))
        // Latin name keeps its literal ampersand.
        assertEquals(listOf("Simon & Garfunkel"), splitArtistNames("Simon & Garfunkel"))
        assertEquals(listOf("周杰伦", "Simon & Garfunkel"), splitArtistNames("周杰伦,Simon & Garfunkel"))
        // Mixed Chinese/Latin on either side of & is split as well.
        assertEquals(listOf("周杰伦", "Jay"), splitArtistNames("周杰伦&Jay"))
        assertEquals(listOf("Jay", "周杰伦"), splitArtistNames("Jay&周杰伦"))
        assertEquals(listOf("周杰伦", "Jay Chou"), splitArtistNames("周杰伦 & Jay Chou"))
    }

    @Test fun normalizesDisplayTextToFullwidthComma() {
        assertEquals("周杰伦，林俊杰", normalizeArtistText("周杰伦&林俊杰"))
        assertEquals("周杰伦，林俊杰", normalizeArtistText("周杰伦, 林俊杰"))
        assertEquals("周杰伦，林俊杰", normalizeArtistText("周杰伦、林俊杰"))
        assertEquals("周杰伦，Jay", normalizeArtistText("周杰伦&Jay"))
        assertEquals("Jay，周杰伦", normalizeArtistText("Jay&周杰伦"))
        assertEquals("Simon & Garfunkel", normalizeArtistText("Simon & Garfunkel"))
        assertEquals("", normalizeArtistText(null))
    }

    @Test fun chineseNameDetection() {
        assertTrue(isChineseArtistName("周杰伦"))
        assertTrue(isChineseArtistName("五月天"))
        assertTrue(isChineseArtistName("周杰伦 "))
        assertFalse(isChineseArtistName("Jay Chou"))
        assertFalse(isChineseArtistName("周杰伦&Jay"))
        assertFalse(isChineseArtistName("<unknown>"))
    }

    @Test fun artistRefsFromSplitsIds() {
        val refs = artistRefsFrom("周杰伦&林俊杰")
        assertEquals(listOf("周杰伦", "林俊杰"), refs.map { it.name })
        assertTrue(refs.all { it.id == null })
        assertEquals(1, artistRefsFrom("Simon & Garfunkel").size)
    }
}
