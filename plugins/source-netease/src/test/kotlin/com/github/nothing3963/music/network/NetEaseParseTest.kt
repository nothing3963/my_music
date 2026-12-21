package com.github.nothing3963.music.network

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import com.github.nothing3963.music.models.Source

class NetEaseParseTest {
    private val json = Json { ignoreUnknownKeys = true }
    private fun obj(s: String) = json.parseToJsonElement(s) as JsonObject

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
        assertEquals(Source.NETEASE, song?.source)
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
        assertTrue(groups[1].tags.all { it.source == Source.NETEASE })
    }

    @Test fun parseNetEaseSongUsesAlAlbumField() {
        // cloudsearch/playlist tracks carry album under "al" (not "album").
        val item = json.parseToJsonElement(
            """{"id":12345,"name":"Test Song","ar":[{"id":1,"name":"Singer"}],"al":{"id":99,"name":"Test Album","picUrl":"http://p1.music.126.net/x/123.jpg"},"dt":240000}"""
        ) as JsonObject
        val song = NetEaseClient().parseNetEaseSong(item)
        assertEquals("12345", song?.id)
        assertEquals("http://p1.music.126.net/x/123.jpg", song?.thumbnailUrl)
        assertEquals("Test Album", song?.album?.title)
        assertEquals(240L, song?.duration)
        assertEquals(Source.NETEASE, song?.source)
    }
}
