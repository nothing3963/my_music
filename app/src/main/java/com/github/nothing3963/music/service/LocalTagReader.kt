package com.github.nothing3963.music.service

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Local file info: file name plus real tag fields (title/artist/album/track/year/duration/path/size). */
data class LocalTagInfo(
    val fileName: String?,
    val title: String?,
    val artist: String?,
    val album: String?,
    val track: Int,
    val year: Int,
    val duration: Long,
    val path: String?,
    val size: Long = 0L,
    val albumArtist: String? = null
)

/**
 * Reads a local song's tags, either from a MediaStore audio id or from a file
 * path. MediaStore columns are used first, then [MediaMetadataRetriever] fills
 * missing MP3TAG fields; the file's own tag wins over stale MediaStore values.
 * Android-framework I/O only (no DB, no view) — exercised on device, not on the JVM.
 */
class LocalTagReader(private val context: Context) {

    suspend fun read(mediaStoreId: String): LocalTagInfo? = withContext(Dispatchers.IO) {
        if (mediaStoreId.isBlank()) return@withContext null
        val looksLikePath = mediaStoreId.contains('/') || mediaStoreId.contains('\\')
        if (looksLikePath) {
            val f = File(mediaStoreId)
            if (!f.isFile) return@withContext null
            val mmr = MediaMetadataRetriever()
            try {
                mmr.setDataSource(f.absolutePath)
                fun meta(key: Int): String? = try {
                    mmr.extractMetadata(key)?.takeIf { it.isNotBlank() && it != "<unknown>" }
                } catch (e: Exception) { null }
                val trackRaw = meta(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)
                LocalTagInfo(
                    fileName = f.name,
                    title = meta(MediaMetadataRetriever.METADATA_KEY_TITLE),
                    artist = meta(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                        ?: meta(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST),
                    album = meta(MediaMetadataRetriever.METADATA_KEY_ALBUM),
                    track = normalizeTrack(trackRaw?.substringBefore('/')?.toIntOrNull() ?: 0),
                    year = meta(MediaMetadataRetriever.METADATA_KEY_YEAR)?.take(4)?.toIntOrNull() ?: 0,
                    duration = meta(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.div(1000) ?: -1L,
                    path = f.absolutePath,
                    size = f.length(),
                    albumArtist = meta(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
                )
            } catch (e: Exception) {
                null
            } finally {
                try { mmr.release() } catch (e: Exception) { }
            }
        } else {
            try {
                val uri = Uri.withAppendedPath(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, mediaStoreId)
                var fileName: String? = null
                var title: String? = null
                var artist: String? = null
                var album: String? = null
                var track = 0
                var year = 0
                var duration = -1L
                var path: String? = null
                var size = 0L
                var albumArtist: String? = null
                context.contentResolver.query(
                    uri,
                    arrayOf(
                        MediaStore.Audio.Media.DISPLAY_NAME,
                        MediaStore.Audio.Media.TITLE,
                        MediaStore.Audio.Media.ARTIST,
                        MediaStore.Audio.Media.ALBUM,
                        MediaStore.Audio.Media.TRACK,
                        MediaStore.Audio.Media.YEAR,
                        MediaStore.Audio.Media.DURATION,
                        MediaStore.Audio.Media.DATA,
                        MediaStore.Audio.Media.SIZE
                    ),
                    null, null, null
                )?.use { c ->
                    if (!c.moveToFirst()) return@withContext null
                    fun str(i: Int): String? = c.getString(i)?.takeIf { it.isNotBlank() && it != "<unknown>" }
                    fileName = str(0)
                    title = str(1)
                    artist = str(2)
                    album = str(3)
                    track = try { c.getInt(4) } catch (e: Exception) { 0 }
                    year = try { c.getInt(5) } catch (e: Exception) { 0 }
                    duration = try { c.getLong(6) / 1000 } catch (e: Exception) { -1L }
                    path = str(7)
                    size = try { c.getLong(8) } catch (e: Exception) { 0L }
                }
                // Fill missing/unknown fields from the file's real tags.
                val mmr = MediaMetadataRetriever()
                try {
                    mmr.setDataSource(context, uri)
                    fun meta(key: Int): String? = try {
                        mmr.extractMetadata(key)?.takeIf { it.isNotBlank() && it != "<unknown>" }
                    } catch (e: Exception) { null }
                    // The file's own MP3TAG wins; MediaStore is only the fallback (it can be stale).
                    title = meta(MediaMetadataRetriever.METADATA_KEY_TITLE) ?: title
                    artist = meta(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                        ?: meta(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST) ?: artist
                    album = meta(MediaMetadataRetriever.METADATA_KEY_ALBUM) ?: album
                    albumArtist = meta(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
                    val mmrTrack = meta(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)
                        ?.substringBefore('/')?.toIntOrNull() ?: 0
                    if (mmrTrack > 0) track = mmrTrack
                    year = meta(MediaMetadataRetriever.METADATA_KEY_YEAR)?.take(4)?.toIntOrNull() ?: year
                    duration = meta(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.div(1000) ?: duration
                } catch (e: Exception) {
                    // MediaStore values are still usable.
                } finally {
                    try { mmr.release() } catch (e: Exception) { }
                }
                LocalTagInfo(
                    fileName = fileName ?: path?.substringAfterLast('/'),
                    title = title,
                    artist = artist,
                    album = album,
                    track = normalizeTrack(track),
                    year = year,
                    duration = duration,
                    path = path,
                    size = size,
                    albumArtist = albumArtist
                )
            } catch (e: Exception) {
                null
            }
        }
    }
}
