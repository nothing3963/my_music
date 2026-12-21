package com.github.nothing3963.music.network

import com.github.nothing3963.music.models.Source
import okhttp3.OkHttpClient
import com.github.nothing3963.music.models.SongItem

/** YoutubeDescriptor plugin descriptor (source: YOUTUBE). */
object YoutubeDescriptor : SongSourceDescriptor {
    override val source: Source = Source.YOUTUBE
    override val identity: SourceIdentity = SourceIdentity(
        sourceId = "YOUTUBE",
        mediaIdPrefix = "YT",
        badge = SourceBadge("Y", 0xFFFF0000, 0xFFFFFFFF),
    )

    private val displayNames = mapOf(
        "zh-Hans" to "YouTube",
        "zh-Hant" to "YouTube",
        "en" to "YouTube"
    )

    override fun localizedName(languageTag: String?): String =
        SourceIdentity.nameFor(displayNames, "YouTube", languageTag)
    override val sessionPrefName: String? = null
    override val loginUrl: String? = null
    override val cookieHosts: List<String> = emptyList()

    override fun create(http: OkHttpClient, previous: SongSource?, session: SourceSession?, hooks: HostHooks): SongSource {
        val prev = previous as? InnertubeClient
        return InnertubeClient(
            visitorData = prev?.visitorData,
            cookie = prev?.cookie,
            accountName = prev?.accountName,
            okHttpClient = http,
            ensureReady = hooks.ensureReady
        )
    }

    override fun playlistIdExtractor(url: String): String? {
        val lower = url.lowercase()
        if (!lower.contains("youtube.com") && !lower.contains("youtu.be")) return null
        return Regex("""[?&]list=([A-Za-z0-9_-]+)""").find(url)?.groupValues?.get(1)
            ?.takeIf { it.length >= 8 }
    }

    override fun close(client: SongSource) {
        (client as? InnertubeClient)?.http?.close()
    }

    override fun applyCredentials(client: SongSource, visitorData: String?, cookie: String?, accountName: String?) {
        val c = client as? InnertubeClient ?: return
        c.visitorData = visitorData
        c.cookie = cookie
        c.accountName = accountName
    }

    override suspend fun fetchSessionToken(client: SongSource): String? =
        (client as? InnertubeClient)?.fetchVisitorData()

    override fun sessionToken(client: SongSource): String? =
        (client as? InnertubeClient)?.visitorData

    override fun applySessionToken(client: SongSource, token: String?) {
        (client as? InnertubeClient)?.visitorData = token
    }

    override suspend fun homeFill(client: SongSource): List<SongItem>? {
        val innertube = client as InnertubeClient
        val page = innertube.parseBrowsePage(innertube.browse(browseId = null))
        if (page.songs.isNotEmpty()) return page.songs
        // Home shelves now carry playlist/album cards instead of songs;
        // open the first card and use its songs as the fallback fill.
        val first = page.playlists.firstOrNull() ?: return emptyList()
        val detail = innertube.browse(browseId = first.id)
        return innertube.parseBrowsePage(detail).songs
            .ifEmpty { innertube.parsePlaylistPage(detail, first.id).songs }
    }

    override suspend fun nextQueue(client: SongSource, videoId: String, playlistId: String?): List<SongItem>? {
        val innertube = client as InnertubeClient
        return innertube.parseNextQueue(innertube.next(videoId, playlistId))
    }
}
