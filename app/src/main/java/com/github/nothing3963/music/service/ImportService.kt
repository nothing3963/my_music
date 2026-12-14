package com.github.nothing3963.music.service

import com.github.nothing3963.music.models.Source
import com.github.nothing3963.music.network.KuwoClient
import com.github.nothing3963.music.network.NetLog
import com.github.nothing3963.music.playback.SourceClients
import com.github.nothing3963.music.playback.StreamResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request

/**
 * Playlist import from share URLs: id extraction delegates to [PureUtils],
 * Kuwo goes through the shared client directly, other sources through
 * [SourceService], and saving goes through [PlaylistService].
 */
class ImportService(
    private val sources: SourceService,
    private val playlists: PlaylistService,
    private val localizedString: suspend (Int, Array<out Any>) -> String
) {

    /** Import a Kuwo playlist by share URL/id into a local DB playlist. Returns new playlist id. */
    suspend fun importKuwoPlaylist(url: String): String? = withContext(Dispatchers.IO) {
        if (!sources.sourcesMasterOn()) return@withContext null
        val pid = extractKuwoPlaylistId(url) ?: return@withContext null
        try {
            val (info, songs) = SourceClients.find<KuwoClient>(StreamResolver.sources).getPlaylistDetail(pid)
            if (songs.isEmpty()) return@withContext null
            playlists.saveAsPlaylist(
                info.title.ifBlank {
                    localizedString(com.github.nothing3963.music.R.string.imported_playlist_id_fmt, arrayOf<Any>(pid))
                },
                songs,
                Source.KUWO to pid,
                coverUrl = info.thumbnailUrl
            ).id
        } catch (e: Exception) {
            NetLog.log("import kuwo EXC ${e.javaClass.simpleName}: ${e.message}")
            null
        }
    }

    /** Imports a playlist from a share link of any supported source (Kuwo/NetEase/QQ/YouTube). Returns new playlist id. */
    suspend fun importPlaylistByUrl(url: String): String? = withContext(Dispatchers.IO) {
        if (!sources.sourcesMasterOn()) return@withContext null
        val trimmed = url.trim()
        try {
            val resolved = if (trimmed.contains("163cn.tv")) resolveRedirectedUrl(trimmed) else trimmed
            val importable = sources.importableSources()
            val detectOrder = listOf(Source.YOUTUBE, Source.NETEASE, Source.QQ, Source.KUWO, Source.KUGOU)
                .filter { it in importable }
            val target = detectOrder.firstNotNullOfOrNull { src ->
                val pid = when (src) {
                    Source.YOUTUBE -> extractYtPlaylistId(resolved)
                    Source.NETEASE -> extractNetEasePlaylistId(resolved)
                    Source.QQ -> extractQqPlaylistId(resolved)
                    Source.KUWO -> extractKuwoPlaylistId(resolved)
                    Source.KUGOU -> extractKugouPlaylistId(resolved)
                    else -> null
                }
                pid?.let { src to it }
            } ?: return@withContext null
            if (target.first == Source.KUWO) return@withContext importKuwoPlaylist(trimmed)
            val (info, songs) = sources.playlistDetail(target.first, target.second, "")
            if (songs.isEmpty()) return@withContext null
            playlists.saveAsPlaylist(
                info?.title?.takeIf { it.isNotBlank() }
                    ?: localizedString(com.github.nothing3963.music.R.string.imported_playlist, emptyArray()),
                songs,
                target.first to target.second,
                coverUrl = info?.thumbnailUrl
            ).id
        } catch (e: Exception) {
            NetLog.log("import playlist EXC ${e.javaClass.simpleName}: ${e.message}")
            null
        }
    }

    fun resolveRedirectedUrl(url: String): String = try {
        StreamResolver.http.newCall(Request.Builder().url(url).build()).execute().use { it.request.url.toString() }
    } catch (e: Exception) {
        url
    }
}
