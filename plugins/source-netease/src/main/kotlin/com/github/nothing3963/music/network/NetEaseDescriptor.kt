package com.github.nothing3963.music.network

import com.github.nothing3963.music.models.Source
import okhttp3.OkHttpClient

/** NetEaseDescriptor plugin descriptor (source: NETEASE). */
object NetEaseDescriptor : SongSourceDescriptor {
    override val source: Source = Source.NETEASE
    override val identity: SourceIdentity = SourceIdentity(
        sourceId = "NETEASE",
        mediaIdPrefix = "NE",
        badge = SourceBadge("N", 0xFFE60023, 0xFFFFFFFF),
    )

    private val displayNames = mapOf(
        "zh-Hans" to "网易",
        "zh-Hant" to "網易",
        "en" to "NetEase"
    )

    override fun localizedName(languageTag: String?): String =
        SourceIdentity.nameFor(displayNames, "网易", languageTag)
    override val sessionPrefName: String? = "neteaseCookie"
    override val loginUrl: String? = "https://music.163.com/login"
    override val cookieHosts: List<String> = listOf("https://music.163.com")

    override fun create(http: OkHttpClient, previous: SongSource?, session: SourceSession?, hooks: HostHooks): SongSource =
        NetEaseClient(http, session)

    override fun qrLogin(client: SongSource): QrLoginProvider? = client as? QrLoginProvider

    override fun playlistIdExtractor(url: String): String? {
        val lower = url.lowercase()
        if (!lower.contains("163.com") && !lower.contains("163cn.tv")) return null
        if (!lower.contains("playlist")) return null
        return Regex("""playlist[/?#]*\?id=(\d+)|playlist/(\d+)|[?&]id=(\d+)""").find(url)?.let { m ->
            listOfNotNull(m.groupValues.getOrNull(1), m.groupValues.getOrNull(2), m.groupValues.getOrNull(3))
                .firstOrNull { it.isNotEmpty() }
        }
    }
}
