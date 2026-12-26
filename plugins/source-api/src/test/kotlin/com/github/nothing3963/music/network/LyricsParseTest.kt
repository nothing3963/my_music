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

    @Test fun parsePublicLyricsEnabledDefaultsAndExplicitOff() {
        // Never configured (null) → per-library defaults.
        assertEquals(
            setOf(PublicLyricsSource.LASTWAVE, PublicLyricsSource.KARALYR, PublicLyricsSource.LRCLIB, PublicLyricsSource.LRCMUX, PublicLyricsSource.AMLL),
            parsePublicLyricsEnabled(null)
        )
        // Explicitly all-off ("") must stay empty, NOT fall back to defaults.
        // This is the bug that kept re-enabling libraries the user turned off.
        assertEquals(emptySet<PublicLyricsSource>(), parsePublicLyricsEnabled(""))
        assertEquals(setOf(PublicLyricsSource.KARALYR), parsePublicLyricsEnabled("KARALYR"))
        // Case-insensitive by id or enum name; unknown ids dropped.
        assertEquals(setOf(PublicLyricsSource.AMLL), parsePublicLyricsEnabled("amll,NOPE"))
    }

    @Test fun formatPublicLyricsEnabledRoundTrip() {
        assertEquals("", formatPublicLyricsEnabled(emptySet()))
        assertEquals(
            "LRCMUX,AMLL",
            formatPublicLyricsEnabled(setOf(PublicLyricsSource.LRCMUX, PublicLyricsSource.AMLL))
        )
        val set = setOf(PublicLyricsSource.KARALYR, PublicLyricsSource.LASTWAVE)
        assertEquals(set, parsePublicLyricsEnabled(formatPublicLyricsEnabled(set)))
    }

    @Test fun parsePublicLyricsOrderAppendsMissingLibrary() {
        assertEquals(PublicLyricsSource.DEFAULT_ORDER, parsePublicLyricsOrder(null))
        assertEquals(
            listOf(PublicLyricsSource.LRCMUX, PublicLyricsSource.AMLL, PublicLyricsSource.LASTWAVE, PublicLyricsSource.KARALYR, PublicLyricsSource.LRCLIB),
            parsePublicLyricsOrder("LRCMUX,AMLL")
        )
        // Duplicates in the stored value collapse.
        assertEquals(5, parsePublicLyricsOrder("AMLL,AMLL").size)
    }

    @Test fun parseTtmlLinesAndTranslation() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml"><body><div>
            <p begin="00:12.340" end="00:15.000"><span begin="00:12.340" end="00:13.000">Hello </span><span begin="00:13.000" end="00:15.000">world</span><span ttm:role="x-translation" begin="00:12.340" end="00:15.000">你好世界</span></p>
            <p begin="01:05.5" end="01:08.000"><span begin="01:05.5" end="01:08.000">Second &amp; line</span></p>
            <p begin="00:20.000"><span>   </span></p>
            </div></body></tt>
        """.trimIndent()
        val parsed = client.parseTtml(ttml)!!
        assertEquals("AMLL", parsed.provider)
        assertEquals(2, parsed.lines.size)
        assertEquals(12340L, parsed.lines[0].timeMs)
        assertEquals("Hello world", parsed.lines[0].text)
        assertEquals("你好世界", parsed.lines[0].translation)
        assertEquals(65500L, parsed.lines[1].timeMs)
        assertEquals("Second & line", parsed.lines[1].text)
        assertNull(parsed.lines[1].translation)
    }

    @Test fun withTranslationsEmptyIsNoOp() {
        val parsed = ParsedLyrics("test", listOf(LyricLine(0, "a")), "")
        val merged = parsed.withTranslations(emptyList())
        assertEquals(parsed, merged)
        assertTrue(!merged.hasTranslations())
    }
}
