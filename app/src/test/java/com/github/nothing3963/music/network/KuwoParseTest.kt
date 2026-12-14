package com.github.nothing3963.music.network

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KuwoParseTest {
    private val client = KuwoClient()
    private val json = Json { ignoreUnknownKeys = true }

    @Test fun parseMobilistItem() {
        val item = json.parseToJsonElement(
            """{"rid":"675496","name":"爱只是个传说","artist":"雨宗林","artistid":"3226","album":"心灵驾驭","albumid":"205359","duration":"251","img":"http://img1.kuwo.cn/star/albumcover/300/s4s50/76/2561092240.jpg"}"""
        ) as kotlinx.serialization.json.JsonObject
        val song = client.parseKuwoSong(item)
        assertEquals("675496", song?.id)
        assertEquals("爱只是个传说", song?.title)
        assertEquals("雨宗林", song?.artists?.firstOrNull()?.name)
        assertEquals(251L, song?.duration)
        assertTrue(song?.thumbnailUrl?.startsWith("http") == true)
        assertEquals(com.github.nothing3963.music.models.Source.KUWO, song?.source)
    }

    @Test fun parseSearchAbslistItemUppercase() {
        val item = json.parseToJsonElement(
            """{"NAME":"稻香","ARTIST":"周杰伦","ALBUM":"魔杰座","ALBUMID":"29218","ARTISTID":"336","DC_TARGETID":"440613","MUSICRID":"MUSIC_440613","DURATION":"223","web_albumpic_short":"120/s4s0/93/1794217775.jpg"}"""
        ) as kotlinx.serialization.json.JsonObject
        val song = client.parseKuwoSong(item)
        assertEquals("440613", song?.id)
        assertEquals("稻香", song?.title)
        assertEquals("周杰伦", song?.artists?.firstOrNull()?.name)
        assertEquals(223L, song?.duration)
        assertEquals("https://img2.kuwo.cn/star/albumcover/500/s4s0/93/1794217775.jpg", song?.thumbnailUrl)
    }

    @Test fun songsFromNestedMusiclist() {
        val root = json.parseToJsonElement(
            """{"code":"0","data":{"musiclist":[{"rid":"1","name":"A","artist":"B","duration":"10"},{"rid":"2","name":"C","artist":"D","duration":"20"}]}}"""
        )
        val songs = client.songsFrom(root)
        assertEquals(2, songs.size)
        assertEquals("1", songs[0].id)
        assertEquals("C", songs[1].title)
    }

    @Test fun parseKvKeepsEqualsInValue() {
        val m = client.parseKv("url=http://x.example/a?b=c&d=e\nbitrate=320")
        assertEquals("http://x.example/a?b=c&d=e", m["url"])
        assertEquals("320", m["bitrate"])
    }

    @Test fun fmtPlayCountWan() {
        assertEquals("♪ 343.8万", com.github.nothing3963.music.ui.fmtPlayCountNet(3437626L))
        assertEquals("♪ 9999", com.github.nothing3963.music.ui.fmtPlayCountNet(9999L))
        assertEquals("", com.github.nothing3963.music.ui.fmtPlayCountNet(0L))
    }

    @Test fun parseMusicListItemHasPic() {
        // bang musicList item shape (numeric rid/albumid, per-song pic URL).
        val item = json.parseToJsonElement(
            """{"musicrid":"MUSIC_668801544","rid":668801544,"name":"慌啥子嘛(赵本山版)","artist":"赵本山","artistid":4065,"album":"慌啥子嘛 (赵本山版)","albumid":107468365,"duration":189,"pic":"http://img2.kuwo.cn/star/albumcover/500/s4s55/27/258803629.jpg","albumpic":"http://img2.kuwo.cn/star/albumcover/500/s4s55/27/258803629.jpg"}"""
        ) as kotlinx.serialization.json.JsonObject
        val song = client.parseKuwoSong(item)
        assertEquals("668801544", song?.id)
        assertEquals(189L, song?.duration)
        assertEquals("http://img2.kuwo.cn/star/albumcover/500/s4s55/27/258803629.jpg", song?.thumbnailUrl)
    }

    @Test fun parseKsongItemHasNoPicField() {
        // ksong.s ranking items carry no artwork field at all.
        val item = json.parseToJsonElement(
            """{"id":"668801544","name":"慌啥子嘛 (赵本山版)","artist":"赵本山","artistid":"4065","album":"慌啥子嘛 (赵本山版)","albumid":"107468365","duration":"28","song_duration":"189"}"""
        ) as kotlinx.serialization.json.JsonObject
        val song = client.parseKuwoSong(item)
        assertEquals("668801544", song?.id)
        assertEquals(null, song?.thumbnailUrl)
    }

    @Test fun withThumbnailsBackfillsById() {
        val songs = listOf(
            com.github.nothing3963.music.models.SongItem(id = "1", title = "A", source = com.github.nothing3963.music.models.Source.KUWO),
            com.github.nothing3963.music.models.SongItem(id = "2", title = "B", thumbnailUrl = "http://x/existing.jpg", source = com.github.nothing3963.music.models.Source.KUWO)
        )
        val filled = client.withThumbnails(songs, mapOf("1" to "http://x/1.jpg", "2" to "http://x/override.jpg"))
        assertEquals("http://x/1.jpg", filled[0].thumbnailUrl)
        assertEquals("http://x/existing.jpg", filled[1].thumbnailUrl)
    }

    @Test fun parseRankingListUsesSourceidAsBangId() {
        // bang/list leaf shape: sourceid is the ksong/musicList chart id,
        // the plain id is a different (playlist-like) identifier.
        val root = json.parseToJsonElement(
            """{"child":[{"name":"官方榜","id":"489922","child":[
                {"sourceid":"16","name":"酷我热歌榜","id":"489927","pic":"http://img.example/16.png","listen":"329","child":[]},
                {"sourceid":"145","name":"会员畅听榜","id":"507077","pic":"http://img.example/145.png","child":[]}
            ]}]}"""
        )
        val list = client.parseRankingList(root)
        assertEquals(listOf("16", "145"), list.map { it.id })
        assertEquals(listOf("酷我热歌榜", "会员畅听榜"), list.map { it.title })
        assertEquals("http://img.example/16.png", list[0].thumbnailUrl)
    }

    @Test fun parseNetEaseSongUsesAlAlbumField() {
        // cloudsearch/playlist tracks carry album under "al" (not "album").
        val item = json.parseToJsonElement(
            """{"id":12345,"name":"Test Song","ar":[{"id":1,"name":"Singer"}],"al":{"id":99,"name":"Test Album","picUrl":"http://p1.music.126.net/x/123.jpg"},"dt":240000}"""
        ) as kotlinx.serialization.json.JsonObject
        val song = NetEaseClient().parseNetEaseSong(item)
        assertEquals("12345", song?.id)
        assertEquals("http://p1.music.126.net/x/123.jpg", song?.thumbnailUrl)
        assertEquals("Test Album", song?.album?.title)
        assertEquals(240L, song?.duration)
        assertEquals(com.github.nothing3963.music.models.Source.NETEASE, song?.source)
    }

    @Test fun localMediaIdRoundTrip() {
        val item = com.github.nothing3963.music.models.SongItem(
            id = "12345", title = "Local",
            source = com.github.nothing3963.music.models.Source.LOCAL
        )
        assertEquals("LOCAL:12345", item.mediaId())
        assertEquals(
            com.github.nothing3963.music.models.Source.LOCAL to "12345",
            com.github.nothing3963.music.models.SongItem.fromMediaId("LOCAL:12345")
        )
    }
}
