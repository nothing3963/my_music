package com.github.nothing3963.music.network

import com.github.nothing3963.music.models.Source
import okhttp3.OkHttpClient

/** KuwoDescriptor plugin descriptor (source: KUWO). */
object KuwoDescriptor : SongSourceDescriptor {
    override val source: Source = Source.KUWO
    override val identity: SourceIdentity = SourceIdentity(
        sourceId = "KUWO",
        mediaIdPrefix = "KUWO",
        badge = SourceBadge("K", 0xFFFFEB3B, 0xFFD32F2F),
    )

    private val displayNames = mapOf(
        "zh-Hans" to "酷我",
        "zh-Hant" to "酷我",
        "en" to "Kuwo"
    )

    override fun localizedName(languageTag: String?): String =
        SourceIdentity.nameFor(displayNames, "酷我", languageTag)
    override val sessionPrefName: String = "kuwoCookie"
    override val loginUrl: String = "https://www.kuwo.cn/"
    override val cookieHosts: List<String> = listOf("https://www.kuwo.cn", "https://m.kuwo.cn")
    override val showSessionInSettings: Boolean = false
    override val lyricsViaFetchClient: Boolean = true

    override fun create(http: OkHttpClient, previous: SongSource?, session: SourceSession?, hooks: HostHooks): SongSource =
        KuwoClient(http, session).apply { useBodian = hooks.kuwoUseBodian }

    override fun playlistIdExtractor(url: String): String? {
        val trimmed = url.trim()
        if (trimmed.isNotEmpty() && trimmed.all { it.isDigit() }) return trimmed
        if (!trimmed.lowercase().contains("kuwo.cn")) return null
        return Regex("(?i)(?:[?&])(?:playlistid|pid|id)=(\\d+)|/playlists?/(\\d+)")
            .find(trimmed)?.let { m ->
                listOfNotNull(m.groupValues.getOrNull(1), m.groupValues.getOrNull(2))
                    .firstOrNull { it.isNotEmpty() }
            }
    }
}
