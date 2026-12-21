package com.github.nothing3963.music.network

import com.github.nothing3963.music.models.Source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SevenAInkClientTest {
    private val client = SevenAInkClient()

    @Test fun parseOkEnvelope() {
        val body = """{"result":"ok","sheetname":"我的歌单","songs":[{"id":"12345","name":"稻香","artist":"周杰伦","album":"魔杰座","isrg":"0","formats":"mp3"}]}"""
        val parsed = client.parseBody(body, "test")
        assertEquals("我的歌单", parsed?.title)
        assertEquals(1, parsed?.songs?.size)
        val song = parsed?.songs?.firstOrNull()
        assertEquals("12345", song?.id)
        assertEquals("稻香", song?.title)
        assertEquals("周杰伦", song?.artistText)
        assertEquals("魔杰座", song?.albumName)
    }

    @Test fun parseRejectsNonOk() {
        val body = """{"result":"error","code":"1001","message":"bad url","songs":[]}"""
        assertNull(client.parseBody(body, "test"))
    }

    @Test fun parseRejectsEmptySongs() {
        val body = """{"result":"ok","sheetname":"x","songs":[]}"""
        assertNull(client.parseBody(body, "test"))
    }

    @Test fun parseRejectsMalformedJson() {
        assertNull(client.parseBody("not-json", "test"))
    }

    @Test fun parseSongStripsEmAndFallsBackToTitleId() {
        val parsed = client.parseBody(
            """{"result":"ok","title":"T","songs":[{"name":"<em>稻香</em>","artist":"周杰伦/方文山","album":"魔杰座"}]}""",
            "test"
        )
        val song = parsed?.songs?.firstOrNull()
        assertEquals("稻香", song?.title)
        assertEquals("稻香", song?.id)
    }

    @Test fun toPlaylistPairMapsSourceAndSplitsArtists() {
        val parsed = client.parseBody(
            """{"result":"ok","sheetname":"S","songs":[{"id":"1","name":"A","artist":"周杰伦/五月天","album":"专辑"}]}""",
            "test"
        )!!
        val (info, songs) = parsed.toPlaylistPair("hint", Source.QQ)
        assertEquals(Source.QQ, info?.source)
        assertEquals("S", info?.title)
        assertEquals(1, info?.songCount)
        assertEquals(Source.QQ, songs.first().source)
        assertEquals(listOf("周杰伦", "五月天"), songs.first().artists.map { it.name })
        assertEquals("专辑", songs.first().album?.title)
    }

    @Test fun toPlaylistPairTitleFallbackChain() {
        val noTitle = client.parseBody(
            """{"result":"ok","songs":[{"id":"1","name":"A","artist":"B"}]}""",
            "test"
        )!!
        assertEquals("hint", noTitle.toPlaylistPair("hint", Source.KUGOU).first?.title)
        assertEquals("未知歌单", noTitle.toPlaylistPair("", Source.KUGOU).first?.title)
    }

    @Test fun kugouArtistSplitUsesSharedHeuristic() {
        // Kugou historically went through splitArtistNames: an all-Latin
        // "Simon & Garfunkel" keeps its literal ampersand.
        val names = split7aArtistText("Simon & Garfunkel", Source.KUGOU)
        assertEquals(listOf("Simon & Garfunkel"), names)
        assertTrue(names.size == 1)
    }

    @Test fun qqArtistSplitIsUnconditional() {
        // QQ historically split on / & , 、 unconditionally.
        assertEquals(listOf("Simon", "Garfunkel"), split7aArtistText("Simon & Garfunkel", Source.QQ))
    }
}
