package com.github.nothing3963.music.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import java.util.Locale

/** Tests for display-only Simplified/Traditional conversion at runtime. */
class ChineseLocaleTextTest {

    @Test
    fun traditionalLocaleConvertsChineseToTraditional() {
        val simplified = "这是一个测试，音乐播放列表和专辑歌手推荐榜单"
        val traditional = ChineseLocaleText.convert(simplified, Locale.TRADITIONAL_CHINESE)
        assertEquals("這是一個測試，音樂播放列表和專輯歌手推薦榜單", traditional)
    }

    @Test
    fun simplifiedLocaleConvertsTraditionalSourceToSimplified() {
        val traditional = "這是一個測試，音樂播放列表和專輯歌手推薦榜單"
        val simplified = ChineseLocaleText.convert(traditional, Locale.SIMPLIFIED_CHINESE)
        assertEquals("这是一个测试，音乐播放列表和专辑歌手推荐榜单", simplified)
    }

    @Test
    fun conversionIsIdempotent() {
        val once = ChineseLocaleText.convert("这是一个测试", Locale.TRADITIONAL_CHINESE)
        val twice = ChineseLocaleText.convert(once, Locale.TRADITIONAL_CHINESE)
        assertEquals(once, twice)
    }

    @Test
    fun englishLocaleLeavesTextUntouched() {
        val text = "这是一个测试 Simon & Garfunkel"
        assertSame(text, ChineseLocaleText.convert(text, Locale.ENGLISH))
    }
}
