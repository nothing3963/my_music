package com.github.nothing3963.music.network

import com.github.nothing3963.music.models.Source
import okhttp3.OkHttpClient

/** QqDescriptor plugin descriptor (source: QQ). */
object QqDescriptor : SongSourceDescriptor {
    override val source: Source = Source.QQ
    override val identity: SourceIdentity = SourceIdentity(
        sourceId = "QQ",
        mediaIdPrefix = "QQ",
        badge = SourceBadge("Q", 0xFF31C27C, 0xFFFFFFFF),
    )

    private val displayNames = mapOf(
        "zh-Hans" to "QQ",
        "zh-Hant" to "QQ",
        "en" to "QQ"
    )

    override fun localizedName(languageTag: String?): String =
        SourceIdentity.nameFor(displayNames, "QQ", languageTag)
    override val sessionPrefName: String? = "qqCookie"
    override val loginUrl: String? = "https://y.qq.com/"
    override val cookieHosts: List<String> = listOf("https://y.qq.com", "https://graph.qq.com")
    override val lyricsViaFetchClient: Boolean = true

    override fun create(http: OkHttpClient, previous: SongSource?, session: SourceSession?, hooks: HostHooks): SongSource =
        QQClient(http, session).apply {
            use7aApi = hooks.qqUse7aApi
            ignoreWhenLoggedOut = hooks.qqIgnoreWhenLoggedOut
        }

    override fun qrLogin(client: SongSource): QrLoginProvider? = client as? QrLoginProvider

    override fun playlistIdExtractor(url: String): String? {
        val lower = url.lowercase()
        if (!lower.contains("qq.com")) return null
        if (!lower.contains("playlist")) return null
        return Regex("""playlist/(\d+)|[?&]id=(\d+)""").find(url)?.let { m ->
            listOfNotNull(m.groupValues.getOrNull(1), m.groupValues.getOrNull(2))
                .firstOrNull { it.isNotEmpty() }
        }
    }
}
