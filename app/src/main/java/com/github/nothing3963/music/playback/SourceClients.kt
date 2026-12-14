package com.github.nothing3963.music.playback

import com.github.nothing3963.music.network.InnertubeClient
import com.github.nothing3963.music.network.KugouClient
import com.github.nothing3963.music.network.KuwoClient
import com.github.nothing3963.music.network.NetEaseClient
import com.github.nothing3963.music.network.QQClient
import com.github.nothing3963.music.network.SongSource
import okhttp3.OkHttpClient

/**
 * Factory/registry for the platform song-source clients. StreamResolver
 * holds the current list (rebuilt via [create] when the proxy/HTTP client
 * changes); playback code only talks to the [SongSource] interface.
 */
object SourceClients {
    fun create(http: OkHttpClient, previousInnertube: InnertubeClient? = null): List<SongSource> = listOf(
        KuwoClient(http).apply { useBodian = { StreamResolver.kuwoUseBodian } },
        previousInnertube?.let { copyInnertube(it, http) }
            ?: InnertubeClient(okHttpClient = http, ensureReady = { StreamResolver.ensureVisitorData() }),
        KugouClient(http),
        QQClient(http),
        NetEaseClient(http)
    )

    private fun copyInnertube(old: InnertubeClient, http: OkHttpClient): InnertubeClient = InnertubeClient(
        visitorData = old.visitorData,
        cookie = old.cookie,
        accountName = old.accountName,
        okHttpClient = http,
        ensureReady = { StreamResolver.ensureVisitorData() }
    )

    inline fun <reified T : SongSource> find(sources: List<SongSource>): T =
        sources.filterIsInstance<T>().first()
}
