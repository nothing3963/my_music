package com.github.nothing3963.music.network

import org.junit.Assert.assertEquals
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
}
