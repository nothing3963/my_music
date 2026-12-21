package com.github.nothing3963.music.network

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QqParseTest {
    private val json = Json { ignoreUnknownKeys = true }
    private fun obj(s: String) = json.parseToJsonElement(s) as JsonObject

    @Test fun qqSignFormatAndVector() {
        val payload = buildJsonObject {
            put("comm", buildJsonObject { put("ct", "11") })
            put("req_1", buildJsonObject { put("module", "music.search.SearchCgiService") })
        }
        val sign = QQClient.sign(payload)
        assertTrue("sign=$sign", sign.startsWith("zzc"))
        assertTrue("sign=$sign", sign == sign.lowercase())
        assertTrue("sign=$sign", sign.length in 40..50)
    }

    @Test fun qqParseSongAndVkey() {
        val client = QQClient()
        val song = client.parseQqSong(
            obj("""{"mid":"003OUlho2HcRwn","songname":"稻香","singer":[{"mid":"002J4UUt251SAY","name":"周杰伦"}],"albumname":"魔杰座","albummid":"000MkMni19ClKG","interval":223}""")
        )
        assertEquals("003OUlho2HcRwn", song?.id)
        assertEquals("稻香", song?.title)
        assertEquals("周杰伦", song?.artists?.firstOrNull()?.name)
        assertEquals(223L, song?.duration)
        assertTrue(song?.thumbnailUrl?.contains("000MkMni19ClKG") == true)

        val root = obj("""{"music.vkey.GetVkey.UrlGetVkey":{"data":{"midurlinfo":[{"purl":"M800003OUlho2HcRwn.mp3?vkey=ABC"}]}}}""")
        assertEquals("M800003OUlho2HcRwn.mp3?vkey=ABC", client.parseVkeyPurl(root))
    }

    @Test fun qqParseArtistAlbumPlaylist() {
        val qq = QQClient()
        val artist = qq.parseQqArtist(
            obj("""{"singerMID":"0025NhlN2yWrP4","singerName":"周杰伦","singerPic":"http://y.gtimg.cn/music/photo_new/T001R150x150M0000025NhlN2yWrP4_11.jpg","songNum":1012}""")
        )
        assertEquals("0025NhlN2yWrP4", artist?.id)
        assertEquals("周杰伦", artist?.name)
        assertEquals("1012首歌曲", artist?.songCountText)

        val album = qq.parseQqAlbum(
            obj("""{"albummid":"0041WVfh2vtlJE","name":"太阳之子","pic":"http://y.gtimg.cn/music/photo_new/T002R180x180M0000041WVfh2vtlJE_1.jpg","publish_date":"2026-03-25","singer":"<em>周杰伦</em>"}""")
        )
        assertEquals("0041WVfh2vtlJE", album?.id)
        assertEquals("太阳之子", album?.title)
        assertEquals(2026, album?.year)

        val playlist = qq.parseQqPlaylist(
            obj("""{"dissid":"7039749142","dissname":"百听不厌的<em>周杰伦</em>","nickname":"今晚月色很美","logo":"http://qpic.y.qq.com/music_cover/abc/300","songnum":99,"listennum":421680179}""")
        )
        assertEquals("7039749142", playlist?.id)
        assertEquals("百听不厌的周杰伦", playlist?.title)
        assertEquals(99, playlist?.songCount)
        assertEquals(421680179L, playlist?.playCount)
    }
}
