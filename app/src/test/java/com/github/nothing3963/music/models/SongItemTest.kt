package com.github.nothing3963.music.models

import org.junit.Assert.assertEquals
import org.junit.Test

class SongItemTest {
    @Test fun mediaIdRoundTrip() {
        val yt = SongItem(id = "dQw4w9WgXcQ", title = "t", source = Source.YOUTUBE)
        assertEquals("YT:dQw4w9WgXcQ", yt.mediaId())
        assertEquals(Source.YOUTUBE to "dQw4w9WgXcQ", SongItem.fromMediaId(yt.mediaId()))

        val kw = SongItem(id = "440613", title = "稻香", source = Source.KUWO)
        assertEquals("KUWO:440613", kw.mediaId())
        assertEquals(Source.KUWO to "440613", SongItem.fromMediaId(kw.mediaId()))
    }

    @Test fun bareIdDefaultsToYouTube() {
        assertEquals(Source.YOUTUBE to "abc", SongItem.fromMediaId("abc"))
    }
}
