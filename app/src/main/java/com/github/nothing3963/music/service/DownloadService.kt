package com.github.nothing3963.music.service

import android.content.Context
import android.net.Uri
import android.util.Log
import com.github.nothing3963.music.constants.Settings
import com.github.nothing3963.music.db.MusicDatabase
import com.github.nothing3963.music.db.dbKeyOf
import com.github.nothing3963.music.db.entities.DownloadedSong
import com.github.nothing3963.music.models.SongItem
import com.github.nothing3963.music.playback.Mp3TagWriter
import com.github.nothing3963.music.playback.StreamResolver
import com.github.nothing3963.music.utils.Prefs
import com.github.nothing3963.music.vm.AppViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream

/** Outcome of one download attempt (mirrors the ViewModel-facing enum). */
typealias DownloadOutcome = AppViewModel.DownloadOutcome

/**
 * Song file download: resolve the stream, name it by the user's pattern,
 * handle filename conflicts through the caller-supplied prompt, write the
 * file and its ID3 tags, and record it in the library. The conflict prompt
 * itself stays with the ViewModel/UI side (it needs a dialog); everything
 * else lives here.
 */
class DownloadService(
    private val context: Context,
    private val db: MusicDatabase,
    private val library: LibraryCore,
    private val paths: StoragePaths
) {

    /** Downloads one song; [confirmConflict] receives the generated filename and returns the user's choice. */
    suspend fun downloadOne(
        item: SongItem,
        confirmConflict: suspend (String) -> AppViewModel.DownloadConflictAction
    ): DownloadOutcome {
        return try {
            if (library.hasValidLocalFile(item) || library.isDownloaded(item)) return DownloadOutcome.DONE
            val savedKey = library.saveSong(item) ?: dbKeyOf(item)
            // DB-derived items carry no artist/album fields; fall back to the library row.
            var artistsStr = item.artists.joinToString(", ") { it.name }.ifBlank { item.artistText ?: "" }
            if (artistsStr.isBlank()) {
                artistsStr = try {
                    db.mapDao().artistsOfSong(savedKey).joinToString(", ") { it.name }
                } catch (e: Exception) {
                    ""
                }
            }
            val albumStr = item.album?.title?.takeIf { it.isNotBlank() && it != "<unknown>" }
                ?: runCatching { db.songDao().getById(savedKey)?.albumName }.getOrNull()
                    ?.takeIf { it.isNotBlank() && it != "<unknown>" }
                ?: ""
            val url = StreamResolver.resolveForDownload(
                item.mediaId(),
                title = item.title,
                artist = artistsStr.takeIf { it.isNotBlank() }
            ) ?: throw IllegalStateException("resolve")
            val dir = paths.downloadDir()
            dir.mkdirs()
            val ext = when {
                url.contains(".flac", true) -> "flac"
                url.contains(".m4a", true) -> "m4a"
                else -> "mp3"
            }
            val pattern = Prefs.readAsync(context, Settings.DownloadFileNamePattern, "\$artists - \$song.\$format")
            var fileName = pattern
                .replace("\$artists", artistsStr)
                .replace("\$song", item.title)
                .replace("\$album", albumStr)
                .replace("\$format", ext)
                .replace(Regex("[\\\\/:*?\"<>|]"), "_")
                .trim().trimEnd('.')
            if (fileName.isBlank()) fileName = item.title.replace(Regex("[\\\\/:*?\"<>|]"), "_")
            if (!fileName.endsWith(".$ext", ignoreCase = true)) fileName += ".$ext"
            var targetFile = File(dir, fileName)
            var overwrite = false
            if (targetFile.exists() && targetFile.length() > 0L) {
                when (val action = confirmConflict(fileName)) {
                    AppViewModel.DownloadConflictAction.Overwrite -> overwrite = true
                    AppViewModel.DownloadConflictAction.Cancel -> return DownloadOutcome.CANCELLED
                    is AppViewModel.DownloadConflictAction.Rename -> {
                        val desired = action.newFileName?.let { sanitizeDownloadName(it, ext) }
                            ?.takeIf { it.isNotBlank() } ?: fileName
                        targetFile = uniqueDownloadFile(dir, desired)
                    }
                }
            }
            if (!targetFile.exists() || targetFile.length() == 0L || overwrite) {
                val req = Request.Builder().url(url).build()
                StreamResolver.http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                    targetFile.outputStream().use { out -> resp.body?.byteStream()?.copyTo(out) }
                }
            }
            try {
                val coverBytes = fetchCoverBytes(item.thumbnailUrl)
                Mp3TagWriter.fillMissingTags(
                    targetFile, item.title, artistsStr,
                    albumStr.takeIf { it.isNotBlank() },
                    coverBytes
                )
            } catch (e: Exception) {
                Log.w("MyMusic", "tag fill failed", e)
            }
            db.miscDao().insertDownloaded(DownloadedSong(id = item.mediaId().hashCode(), songId = savedKey))
            db.songDao().getById(savedKey)?.let { db.songDao().update(it.copy(downloadState = 2, modifyDate = System.currentTimeMillis())) }
            DownloadOutcome.DONE
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("MyMusic", "download failed", e)
            DownloadOutcome.FAILED
        }
    }

    /** Cover bytes for ID3 APIC embedding (http or MediaStore content uri), capped at 2 MB. */
    fun fetchCoverBytes(url: String?): ByteArray? {
        if (url.isNullOrBlank()) return null
        fun readLimited(input: InputStream?): ByteArray? {
            if (input == null) return null
            return input.use { ins ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0
                while (true) {
                    val n = ins.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > 2_000_000) return@use null
                    out.write(buf, 0, n)
                }
                out.toByteArray().takeIf { it.isNotEmpty() }
            }
        }
        return try {
            when {
                url.startsWith("http") -> StreamResolver.http.newCall(Request.Builder().url(url).build()).execute().use { resp ->
                    if (!resp.isSuccessful) null else readLimited(resp.body?.byteStream())
                }
                url.startsWith("content://") -> readLimited(
                    context.contentResolver.openInputStream(Uri.parse(url))
                )
                else -> null
            }
        } catch (e: Exception) {
            null
        }
    }

    /** Total bytes of downloaded files on disk. */
    suspend fun downloadedSizeBytes(): Long = withContext(Dispatchers.IO) {
        try { paths.downloadDir().walkTopDown().filter { it.isFile }.sumOf { it.length() } } catch (e: Exception) { 0L }
    }

    /** Total bytes of the listen cache on disk. */
    suspend fun cacheSizeBytes(): Long = withContext(Dispatchers.IO) {
        try {
            val d = paths.cacheDir()
            if (!d.exists()) 0L else d.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        } catch (e: Exception) { 0L }
    }

    /** Deletes downloaded files and their records. */
    suspend fun clearDownloads() = withContext(Dispatchers.IO) {
        try { paths.downloadDir().walkTopDown().filter { it.isFile }.forEach { it.delete() } } catch (e: Exception) { }
        try {
            val ids = db.miscDao().observeDownloads().first().map { it.songId }
            db.miscDao().deleteAllDownloads()
            for (id in ids) db.songDao().getById(id)?.let { db.songDao().update(it.copy(downloadState = 0)) }
        } catch (e: Exception) { }
    }
}
