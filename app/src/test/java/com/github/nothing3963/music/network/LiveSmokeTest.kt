package com.github.nothing3963.music.network

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder

/**
 * Live smoke tests against real Kuwo / YouTube Music interfaces.
 * These intentionally perform network calls; run on a host JVM with internet access:
 *   ./gradlew :app:testDebugUnitTest --tests "*LiveSmokeTest*"
 * They are part of the normal unit test run but only assert coarse invariants
 * (non-empty results / parseable formats). kuwoPlayUrlLive asserts the nmobi
 * DES endpoint (UTF-8 variant) returns a playable URL.
 */
class LiveSmokeTest {

    private val kuwo = KuwoClient()
    private val innertube = InnertubeClient()

    @Test(timeout = 120_000)
    fun kuwoSearchLive() = runBlocking {
        val songs = kuwo.search("稻香", 0)
        println("kuwo search live: ${songs.size} songs, first=${songs.firstOrNull()?.title}")
        assertTrue("expected non-empty kuwo search results", songs.isNotEmpty())
        assertTrue(songs.all { it.id.isNotBlank() && it.title.isNotBlank() })
    }

    @Test(timeout = 120_000)
    fun kuwoRankingsLive() = runBlocking {
        val rankings = kuwo.getRankingList()
        println("kuwo rankings live: ${rankings.size}, first=${rankings.firstOrNull()?.title}")
        assertTrue("expected non-empty ranking list", rankings.isNotEmpty())
        val songs = kuwo.getRankingSongs(rankings.first().id)
        println("kuwo ranking songs live: ${songs.size}, first=${songs.firstOrNull()?.title}")
        assertTrue("expected non-empty ranking songs (ksong.s)", songs.isNotEmpty())
    }

    @Test(timeout = 120_000)
    fun kuwoRecommendedLive() = runBlocking {
        val playlists = kuwo.getRecommendedPlaylists()
        println("kuwo recommended live: ${playlists.size}, first=${playlists.firstOrNull()?.title}")
        assertTrue("expected non-empty recommended playlists", playlists.isNotEmpty())
    }

    @Test(timeout = 120_000)
    fun kuwoPlaylistSongsLive() = runBlocking {
        val songs = kuwo.getPlaylistSongs("489927")
        println("kuwo playlist songs live: ${songs.size}, first=${songs.firstOrNull()?.title}")
        assertTrue("expected non-empty playlist songs", songs.isNotEmpty())
    }

    @Test(timeout = 180_000)
    fun ytSearchLive() = runBlocking {
        innertube.locale = "US" to "en-US"
        innertube.visitorData = innertube.fetchVisitorData()?.let { URLDecoder.decode(it, "UTF-8") }
        println("CTX: " + innertube.context(InnertubeClient.WEB_REMIX).toString().take(500))
        println("VD: len=${innertube.visitorData?.length} head=${innertube.visitorData?.take(60)}")
        val resp = innertube.search("never gonna give you up", client = InnertubeClient.WEB_REMIX)
        println("yt search raw head: " + resp.toString().take(400))
        val results = innertube.parseSearch(resp)
        println("yt search live: ${results.songs.size} songs, first=${results.songs.firstOrNull()?.title}")
        assertTrue("expected non-empty yt search results", results.songs.isNotEmpty())
    }

    @Test(timeout = 180_000)
    fun ytBrowseHomeLive() = runBlocking {
        innertube.locale = "US" to "en-US"
        innertube.visitorData = innertube.fetchVisitorData()?.let { URLDecoder.decode(it, "UTF-8") }
        val resp = innertube.browse(browseId = null, client = InnertubeClient.WEB_REMIX)
        println("yt browse raw head: " + resp.toString().take(400))
        val page = innertube.parseBrowsePage(resp)
        println("yt browse home live: ${page.songs.size} songs, ${page.playlists.size} playlists, firstPlaylist=${page.playlists.firstOrNull()?.id}")
        // Home shelves carry playlist/album cards (no direct songs) on traces
        // from some regions; the app fallback opens the first card's songs.
        assertTrue("expected yt home songs or playlist cards", page.songs.isNotEmpty() || page.playlists.isNotEmpty())
        if (page.songs.isEmpty()) {
            val first = page.playlists.first()
            val detail = innertube.browse(browseId = first.id, client = InnertubeClient.WEB_REMIX)
            val songs = innertube.parseBrowsePage(detail).songs
                .ifEmpty { innertube.parsePlaylistPage(detail, first.id).songs }
            println("yt browse first playlist songs: ${songs.size}, first=${songs.firstOrNull()?.title}")
            assertTrue("expected songs from first home playlist", songs.isNotEmpty())
        }
    }

    @Test(timeout = 180_000)
    fun ytPlayerLive() = runBlocking {
        innertube.visitorData = innertube.fetchVisitorData()?.let { URLDecoder.decode(it, "UTF-8") }
        val resp = innertube.player("dQw4w9WgXcQ", client = InnertubeClient.ANDROID)
        val formats = innertube.parsePlayer(resp)
        println("yt player live (ANDROID): ${formats.size} audio formats, best bitrate=${formats.firstOrNull()?.bitrate}")
        assertTrue("expected audio formats from player", formats.isNotEmpty())
        assertTrue(formats.all { it.url.isNotBlank() })
    }

    @Test(timeout = 180_000)
    fun kuwoPlayUrlLive() = runBlocking {
        // nmobi DES endpoint is alive when the request is encrypted with the
        // UTF-8 variant (see KuwoCryptoTest).
        val url = kuwo.getSongPlayUrl("161633", KuwoClient.AudioQuality.HIGH)
        println("kuwo playUrl live result: $url")
        assertNotNull("expected playable kuwo url from nmobi", url)
        assertTrue(url!!.startsWith("http"))
    }

    @Test(timeout = 120_000)
    fun kugouSearchLive() = runBlocking {
        val songs = KugouClient().search("周杰伦 稻香", 0)
        println("kugou search live: ${songs.size} songs, first=${songs.firstOrNull()?.title}")
        assertTrue("expected non-empty kugou search results", songs.isNotEmpty())
    }

    @Test(timeout = 120_000)
    fun kugouPlayLiveTolerant() = runBlocking {
        // Tracker endpoint may refuse datacenter/overseas IPs; on CN devices it returns a URL.
        val kg = KugouClient()
        val first = kg.search("周杰伦 稻香", 0).firstOrNull()
        val url = first?.let { kg.getPlayUrl(it.id) }
        println("kugou play live result: $url")
        assertTrue(url == null || url.startsWith("http"))
    }

    @Test(timeout = 120_000)
    fun qqLiveTolerant() = runBlocking {
        // QQ search endpoints may all return code 2001 (login-gated) from
        // non-CN IPs; searchBody now throws in that case, so tolerate the
        // throw but assert the response path (empty results or valid data)
        // instead of silently passing on any response.
        val qq = QQClient()
        val songs = runCatching { qq.search("周杰伦 稻香", 0) }
            .onFailure { println("qq search live unavailable: ${it.message}") }
            .getOrNull()
        println("qq search live: ${songs?.size ?: 0} songs, first=${songs?.firstOrNull()?.title}")
        // songs==null means QQ gated this IP (2001): tolerated, smoke only prints.
        val artists = runCatching { qq.searchArtists("赵本山", 0) }.getOrNull()
        val playlists = runCatching { qq.searchPlaylists("赵本山", 0) }.getOrNull()
        println("qq artists live: ${artists?.size ?: 0}, first=${artists?.firstOrNull()?.name}; playlists: ${playlists?.size ?: 0}, first=${playlists?.firstOrNull()?.title}")
        // Guard the response path only when QQ answered at least one endpoint;
        // all-null means the IP is login-gated everywhere (tolerated smoke).
        if (songs != null || artists != null || playlists != null) {
            assertTrue("expected QQ artists or playlists", (artists?.isNotEmpty() == true) || (playlists?.isNotEmpty() == true))
        }
        if (!songs.isNullOrEmpty()) {
            val url = qq.getPlayUrl(songs.first().id)
            println("qq play live result: $url")
            assertTrue(url == null || url.startsWith("http"))
        }
    }

    @Test(timeout = 120_000)
    fun neteaseLiveTolerant() = runBlocking {
        // NetEase returns empty bodies from some overseas/datacenter IPs; CN devices expected to work.
        val ne = NetEaseClient()
        val songs = ne.search("周杰伦 稻香", 0)
        println("netease search live: ${songs.size} songs, first=${songs.firstOrNull()?.title}")
        assertNotNull(songs)
        if (songs.isNotEmpty()) {
            val url = ne.getPlayUrl(songs.first().id)
            println("netease play live result: $url")
            assertTrue(url == null || url.startsWith("http"))
        }
    }
}
