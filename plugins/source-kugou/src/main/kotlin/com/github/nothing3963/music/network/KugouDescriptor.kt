package com.github.nothing3963.music.network

import com.github.nothing3963.music.models.Source
import okhttp3.OkHttpClient

/** KugouDescriptor plugin descriptor (source: KUGOU). */
object KugouDescriptor : SongSourceDescriptor {
    override val source: Source = Source.KUGOU
    override val identity: SourceIdentity = SourceIdentity(
        sourceId = "KUGOU",
        mediaIdPrefix = "KG",
        badge = SourceBadge("K", 0xFF00A1FF, 0xFFFFFFFF),
    )

    private val displayNames = mapOf(
        "zh-Hans" to "酷狗",
        "zh-Hant" to "酷狗",
        "en" to "Kugou"
    )

    override fun localizedName(languageTag: String?): String =
        SourceIdentity.nameFor(displayNames, "酷狗", languageTag)
    override val sessionPrefName: String = "kugouCookie"
    override val loginUrl: String = "https://www.kugou.com/"
    override val cookieHosts: List<String> = listOf("https://www.kugou.com", "https://m.kugou.com", "https://login-user.kugou.com")

    override fun create(http: OkHttpClient, previous: SongSource?, session: SourceSession?, hooks: HostHooks): SongSource =
        KugouClient(http, session).apply {
            use7aApi = hooks.kugouUse7aApi
            ignoreWhenLoggedOut = hooks.kugouIgnoreWhenLoggedOut
        }

    override fun qrLogin(client: SongSource): QrLoginProvider? = client as? QrLoginProvider

    override fun playlistIdExtractor(url: String): String? {
        val trimmed = url.trim()
        if (!trimmed.lowercase().contains("kugou.com")) return null
        return Regex("""songlist/(gcid_[A-Za-z0-9]+)""").find(trimmed)?.groupValues?.get(1)
            ?: Regex("""[?&](?:gcid|global_collection_id)=([A-Za-z0-9_]+)""").find(trimmed)?.groupValues?.get(1)
    }
}
