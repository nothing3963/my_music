package com.github.nothing3963.music.db

import com.github.nothing3963.music.models.Source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ArtistIdentityTest {

    @Test fun keyNormalizesName() {
        assertEquals("周杰伦", artistKey(" 周杰伦 "))
        // Keys ignore all whitespace (display text is untouched).
        assertEquals("JAYCHOU", artistKey("Jay Chou"))
        assertEquals("JAYCHOU", artistKey("JAY CHOU"))
        // Traditional Chinese -> Simplified; fullwidth -> halfwidth.
        assertEquals(artistKey("周杰伦"), artistKey("周傑倫"))
        assertEquals("JAYCHOU", artistKey("Ｊａｙ　Ｃｈｏｕ"))
        assertEquals("周杰伦", artistKey("周 杰 伦"))
    }

    @Test fun mergePreservesOtherSources() {
        val merged = mergeSourceIds("""{"KUWO":"336"}""", "YOUTUBE", "UC123")
        assertEquals("336", parseSourceIds(merged)["KUWO"])
        assertEquals("UC123", parseSourceIds(merged)["YOUTUBE"])
        // Overwriting same source.
        val overwritten = mergeSourceIds(merged, "KUWO", "999")
        assertEquals("999", parseSourceIds(overwritten)["KUWO"])
        // Blank id adds nothing.
        assertEquals(merged, mergeSourceIds(merged, "QQ", null))
        assertEquals(merged, mergeSourceIds(merged, "QQ", "  "))
    }

    @Test fun parseInvalidJsonIsEmpty() {
        assertEquals(emptyMap<String, String>(), parseSourceIds(null))
        assertEquals(emptyMap<String, String>(), parseSourceIds(""))
        assertEquals(emptyMap<String, String>(), parseSourceIds("not json"))
        assertEquals(emptyMap<String, String>(), parseSourceIds("{}"))
    }

    @Test fun pickFollowsOrderAndSkipsBlank() {
        val json = """{"YOUTUBE":"UC1","KUWO":"336"}"""
        assertEquals(
            Source.KUWO to "336",
            pickSourceArtistId(json, listOf(Source.KUWO, Source.YOUTUBE))
        )
        assertEquals(
            Source.YOUTUBE to "UC1",
            pickSourceArtistId(json, listOf(Source.YOUTUBE, Source.KUWO))
        )
        assertNull(pickSourceArtistId(json, listOf(Source.QQ, Source.NETEASE)))
        assertNull(pickSourceArtistId(null, listOf(Source.KUWO)))
    }
}
