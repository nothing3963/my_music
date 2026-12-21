package com.github.nothing3963.music.network

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import com.github.nothing3963.music.models.Source

class KugouParseTest {
    private val json = Json { ignoreUnknownKeys = true }
    private fun obj(s: String) = json.parseToJsonElement(s) as JsonObject

    @Test fun kugouParseSong() {
        val client = KugouClient()
        val item = obj("""{"FileHash":"8909E1809908CD8E3BF6CF85D98B93F0","HQFileHash":"HQHASH123","SQFileHash":"SQHASH456","AlbumID":"960399","SongName":"稻香","SingerName":"周杰伦","AlbumName":"魔杰座","Duration":223,"imgurl":"http://imge.kugou.com/stdmusic/240/{size}/20227015.jpg","Singers":[{"name":"周杰伦","id":3520}]}""")
        val song = client.parseKugouSong(item)
        assertEquals("8909E1809908CD8E3BF6CF85D98B93F0|960399|HQHASH123|SQHASH456", song?.id)
        assertEquals("稻香", song?.title)
        assertEquals("周杰伦", song?.artists?.firstOrNull()?.name)
        assertEquals(223L, song?.duration)
        assertEquals(Source.KUGOU, song?.source)
        assertTrue(song?.thumbnailUrl?.contains("{size}") == false)
    }

    @Test fun kugouParseSonglistSong() {
        val client = KugouClient()
        val item = obj("""{"hash":"ABC","album_id":"123","name":"毛不易 - 像我这样的人 (3D环绕版)","timelen":167105,"cover":"http://x/{size}/a.jpg","singerinfo":[{"id":722869,"name":"毛不易"}],"albuminfo":{"id":456,"name":"专辑"},"trans_param":{"union_cover":"http://y/{size}/b.jpg"}}""")
        val song = client.parseSonglistSong(item)
        assertEquals("ABC|123||", song?.id)
        assertEquals("像我这样的人 (3D环绕版)", song?.title)
        assertEquals("毛不易", song?.artists?.firstOrNull()?.name)
        assertEquals("专辑", song?.album?.title)
        assertEquals(167L, song?.duration)
        assertEquals("http://x/240/a.jpg", song?.thumbnailUrl)
    }

    @Test fun kugouMergeCookies() {
        assertEquals(
            "a=1; token=new; userid=9",
            SourceSession.mergeCookies("a=1; token=old", "token=new; userid=9")
        )
    }

    @Test fun kugouParseAllFileSong() {
        val client = KugouClient()
        val item = obj("""{"hash":"D75701B47E7DB4754D42FB5144684276","name":"韩宝仪 - 无奈的思绪.mp3","singerinfo":[{"name":"韩宝仪","id":4774}],"albuminfo":{"name":"粉红色的回忆","id":2556235},"album_id":"2556235","timelen":224000,"cover":"http://x/{size}/a.jpg","sort":186,"publish_date":"1987-01-01","extname":"mp3"}""")
        val song = client.parseAllFileSong(item)
        assertEquals("D75701B47E7DB4754D42FB5144684276|2556235||", song?.id)
        assertEquals("无奈的思绪", song?.title)
        assertEquals("韩宝仪", song?.artists?.firstOrNull()?.name)
        assertEquals("粉红色的回忆", song?.album?.title)
        assertEquals(224L, song?.duration)
        assertEquals("http://x/240/a.jpg", song?.thumbnailUrl)
        assertEquals(186, song?.trackNumber)
        assertEquals(1987, song?.releaseYear)
    }

    @Test fun kugouWebSignature() {
        // MD5(web salt + sorted key=value params + body + web salt)
        assertEquals(
            "70ccbef64fdcc9271fe883d1d7f07395",
            KugouClient().webSignature(mapOf("b" to "2", "a" to "1"))
        )
    }

    @Test fun kugouAndroidSignature() {
        // MD5(salt + sorted key=value params + body + salt)
        assertEquals(
            "b97698f1a4fbf02b349ca851b5dce224",
            KugouClient().androidSignature(mapOf("b" to "2", "a" to "1"))
        )
    }

    @Test fun kugouParsePlayUrl() {
        val client = KugouClient()
        assertEquals(
            "https://fs.kugou.com/abc.mp3",
            client.parsePlayUrlText("""{"status":1,"url":"https://fs.kugou.com/abc.mp3"}""")
        )
        assertEquals(
            "https://fs.kugou.com/bak.mp3",
            client.parsePlayUrlText("""{"status":1,"data":{"backup_url":"https://fs.kugou.com/bak.mp3"}}""")
        )
        assertEquals(null, client.parsePlayUrlText("""{"status":2}"""))
    }
}
