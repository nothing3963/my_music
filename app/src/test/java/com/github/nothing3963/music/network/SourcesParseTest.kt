package com.github.nothing3963.music.network

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SourcesParseTest {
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
        assertEquals(com.github.nothing3963.music.models.Source.KUGOU, song?.source)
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

    @Test fun neteaseWeapiParamsShape() {
        val (params, encSecKey) = NetEaseClient.weapiParams("""{"s":"test","type":1}""")
        assertTrue(params.isNotBlank())
        assertEquals(256, encSecKey.length)
        assertTrue(encSecKey.all { it in '0'..'9' || it in 'a'..'f' })
    }

    @Test fun neteaseParseSong() {
        val client = NetEaseClient()
        val song = client.parseNetEaseSong(
            obj("""{"id":347230,"name":"海阔天空","artists":[{"id":11127,"name":"Beyond"}],"album":{"id":34209,"name":"乐与怒","picUrl":"http://p1.music.126.net/x.jpg"},"duration":326000}""")
        )
        assertEquals("347230", song?.id)
        assertEquals("海阔天空", song?.title)
        assertEquals("Beyond", song?.artists?.firstOrNull()?.name)
        assertEquals(326L, song?.duration)
        assertEquals(com.github.nothing3963.music.models.Source.NETEASE, song?.source)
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

    @Test fun neteaseParseArtistPlaylistAlbum() {
        val ne = NetEaseClient()
        val artist = ne.parseNetEaseArtist(
            obj("""{"id":6452,"name":"周杰伦","picUrl":"http://p1.music.126.net/a.jpg","albumSize":45,"musicSize":1705}""")
        )
        assertEquals("6452", artist?.id)
        assertEquals("1705首歌曲", artist?.songCountText)

        val playlist = ne.parseNetEasePlaylist(
            obj("""{"id":24381616,"name":"热门歌单","coverImgUrl":"http://p1.music.126.net/b.jpg","creator":{"nickname":"网易云"},"trackCount":57,"playCount":123456}""")
        )
        assertEquals("24381616", playlist?.id)
        assertEquals(57, playlist?.songCount)
        assertEquals(123456L, playlist?.playCount)

        val album = ne.parseNetEaseAlbum(
            obj("""{"id":34209,"name":"乐与怒","picUrl":"http://p1.music.126.net/c.jpg","size":10,"publishTime":407020800000}""")
        )
        assertEquals("34209", album?.id)
        assertEquals(1982, album?.year)
    }

    @Test fun neteaseParseCategoryGroups() {
        val ne = NetEaseClient()
        val groups = ne.parseCategoryGroups(
            obj("""{"categories":{"0":"语种","1":"风格"},"sub":[{"name":"欧美","category":0,"resourceCount":12000,"hot":true},{"name":"华语","category":0,"resourceCount":30000},{"name":"摇滚","category":1,"resourceCount":8000}]}""")
        )
        // Synthetic "全部" group first, then catalogue groups in server order.
        assertEquals(3, groups.size)
        assertEquals("全部", groups[0].name)
        assertEquals(listOf("全部"), groups[0].tags.map { it.id })
        assertEquals("语种", groups[1].name)
        // Tags sorted by resourceCount descending.
        assertEquals(listOf("华语", "欧美"), groups[1].tags.map { it.title })
        assertEquals(30000, groups[1].tags[0].songCount)
        assertEquals("风格", groups[2].name)
        assertEquals(listOf("摇滚"), groups[2].tags.map { it.title })
        assertTrue(groups[1].tags.all { it.source == com.github.nothing3963.music.models.Source.NETEASE })
    }

    @Test fun kuwoBodianSignVector() {
        val client = KuwoClient()
        // musicId=12345, ts=1724306124436 -> sorted alnum of query, MD5(kuwotest+sorted+path)
        assertEquals(
            "http://bd-api.kuwo.cn/api/play/music/v2/audioUrl?&br=320kmp3&musicId=12345&timestamp=1724306124436&sign=caec2a32eee4c3aa5d099ce9d308c84f",
            client.bodianSign("http://bd-api.kuwo.cn/api/play/music/v2/audioUrl?&br=320kmp3&musicId=12345", 1724306124436L)
        )
        assertEquals(
            "http://x/y/a.mp3",
            client.parseBodianAudioUrl("""{"data":{"data":{"audioUrl":"http://x/y/a.mp3"}}}""")
        )
        assertEquals(
            "http://x/z/b.mp3",
            client.parseBodianAudioUrl("""{"data":{"audioUrl":"http://x/z/b.mp3"}}""")
        )
        assertEquals(null, client.parseBodianAudioUrl("""{"code":-1}"""))
    }
}
