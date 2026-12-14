package com.github.nothing3963.music.vm

import com.github.nothing3963.music.service.extractKugouPlaylistId
import com.github.nothing3963.music.service.extractKuwoPlaylistId
import com.github.nothing3963.music.service.extractNetEasePlaylistId
import com.github.nothing3963.music.service.extractQqPlaylistId
import com.github.nothing3963.music.service.extractYtPlaylistId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ImportUrlParseTest {

    @Test fun extractsFromCommonKuwoShareForms() {
        assertEquals("489927", extractKuwoPlaylistId("https://www.kuwo.cn/playlist/489927"))
        assertEquals("489927", extractKuwoPlaylistId("https://www.kuwo.cn/playlists/489927?x=1"))
        assertEquals("489927", extractKuwoPlaylistId("http://www.kuwo.cn/playlist/489927?from=share"))
        assertEquals("489927", extractKuwoPlaylistId("https://h5.kuwo.cn/playlist/detail?playlistId=489927"))
        assertEquals("489927", extractKuwoPlaylistId("https://www.kuwo.cn/playlist/detail?pid=489927"))
        assertEquals("489927", extractKuwoPlaylistId("https://www.kuwo.cn/x?ID=489927"))
        assertEquals("489927", extractKuwoPlaylistId("分享歌单《热歌》 https://www.kuwo.cn/playlist/489927 好听"))
        assertEquals("489927", extractKuwoPlaylistId("489927"))
        assertEquals("489927", extractKuwoPlaylistId("  489927  "))
    }

    @Test fun extractsFromNetEaseShareForms() {
        assertEquals("123456", extractNetEasePlaylistId("https://music.163.com/playlist?id=123456"))
        assertEquals("123456", extractNetEasePlaylistId("https://music.163.com/#/playlist?id=123456"))
        assertEquals("123456", extractNetEasePlaylistId("https://music.163.com/playlist/123456"))
        assertEquals("123456", extractNetEasePlaylistId("http://music.163.com/playlist?userid=9&id=123456"))
        assertNull(extractNetEasePlaylistId("https://music.163.com/song?id=123456"))
        assertNull(extractNetEasePlaylistId("https://www.kuwo.cn/playlist/489927"))
    }

    @Test fun extractsFromQqShareForms() {
        assertEquals("7654321", extractQqPlaylistId("https://y.qq.com/n/ryqq/playlist/7654321"))
        assertEquals("7654321", extractQqPlaylistId("https://y.qq.com/n/mypage/playlist?id=7654321"))
        assertEquals(
            "4175001353",
            extractQqPlaylistId("https://i2.y.qq.com/n3/other/pages/details/playlist.html?platform=11&appshare=android_qq&appversion=21000608&hosteuin=oK6kowEAoK4z7eci7KEP7wEA7n**&id=4175001353&ADTAG=wxfshare")
        )
        assertNull(extractQqPlaylistId("https://y.qq.com/n/ryqq/album/7654321"))
        assertNull(extractQqPlaylistId("https://music.163.com/playlist?id=123456"))
    }

    @Test fun extractsFromKugouShareForms() {
        val shared = "https://m.kugou.com/songlist/gcid_3zuadodaz2z0ec/?src_cid=3zuadodaz2z0ec&uid=1591249740&chl=wechat&iszlist=1"
        assertEquals("gcid_3zuadodaz2z0ec", extractKugouPlaylistId(shared))
        assertEquals("gcid_abc123", extractKugouPlaylistId("https://m.kugou.com/songlist/gcid_abc123/"))
        assertNull(extractKugouPlaylistId("https://www.kuwo.cn/playlist/489927"))
    }

    @Test fun kugouLinkIsNotMistakenForKuwo() {
        val shared = "https://m.kugou.com/songlist/gcid_3zuadodaz2z0ec/?src_cid=3zuadodaz2z0ec&uid=1591249740&chl=wechat&iszlist=1"
        assertNull(extractKuwoPlaylistId(shared))
    }

    @Test fun extractsFromYouTubeShareForms() {
        assertEquals("PL1234567890abc", extractYtPlaylistId("https://www.youtube.com/playlist?list=PL1234567890abc"))
        assertEquals("PL1234567890abc", extractYtPlaylistId("https://www.youtube.com/watch?v=abc123&list=PL1234567890abc"))
        assertEquals("RD1234567890ab", extractYtPlaylistId("https://music.youtube.com/playlist?list=RD1234567890ab"))
        assertNull(extractYtPlaylistId("https://www.youtube.com/watch?v=abc123"))
        assertNull(extractYtPlaylistId("https://example.com/playlist?list=PL1234567890abc"))
    }

    @Test fun rejectsEmptyAndDigitless() {
        assertNull(extractKuwoPlaylistId(""))
        assertNull(extractKuwoPlaylistId("   "))
        assertNull(extractKuwoPlaylistId("no digits here"))
        assertNull(extractKuwoPlaylistId("https://example.com/playlist/abc"))
    }
}
