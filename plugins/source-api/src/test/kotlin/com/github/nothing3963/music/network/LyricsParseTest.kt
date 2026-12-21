package com.github.nothing3963.music.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsParseTest {
    private val client = LyricsClient()

    @Test fun parseLrcTimestamps() {
        val lines = client.parseLrc("[00:12.34]hello\n[01:05.50]world\nnot a lyric line")
        assertEquals(2, lines.size)
        assertEquals(12340L, lines[0].timeMs)
        assertEquals("hello", lines[0].text)
        assertEquals(65500L, lines[1].timeMs)
        assertEquals(0, lines.let { client.parseLrc("").size })
    }

    @Test fun currentLineIndex() {
        val parsed = ParsedLyrics(
            "test",
            listOf(LyricLine(0, "a"), LyricLine(10000, "b"), LyricLine(20000, "c")),
            ""
        )
        assertEquals(-1, parsed.lineIndexAt(-1))
        assertEquals(0, parsed.lineIndexAt(0))
        assertEquals(1, parsed.lineIndexAt(15000))
        assertEquals(2, parsed.lineIndexAt(25000))
    }

    @Test fun withTranslationsMergesByTimestamp() {
        val parsed = ParsedLyrics(
            "test",
            listOf(
                LyricLine(0, "hello"),
                LyricLine(10000, "world"),
                LyricLine(20000, "same")
            ),
            ""
        )
        val merged = parsed.withTranslations(
            listOf(
                LyricLine(0, "你好"),
                LyricLine(10200, "世界"),          // 200ms off: within tolerance
                LyricLine(20000, "same"),          // identical to original: dropped
                LyricLine(99999, "orphan")         // no matching original line
            )
        )
        assertEquals("你好", merged.lines[0].translation)
        assertEquals("世界", merged.lines[1].translation)
        assertNull(merged.lines[2].translation)
        assertTrue(merged.hasTranslations())
        // Original is untouched (copy-on-merge).
        assertNull(parsed.lines[0].translation)
    }

    @Test fun withTranslationsEmptyIsNoOp() {
        val parsed = ParsedLyrics("test", listOf(LyricLine(0, "a")), "")
        val merged = parsed.withTranslations(emptyList())
        assertEquals(parsed, merged)
        assertTrue(!merged.hasTranslations())
    }
}
