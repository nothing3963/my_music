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

    /**
     * Embedded lyrics of a local audio file: the ID3v2 USLT frame or a
     * same-name .lrc sidecar next to the file. [uriOrPath] may be a file
     * path, a content:// Uri string, or a bare MediaStore id. Returns the
     * raw LRC text, or null when neither source has lyrics. Blocking file
     * IO — call from a background dispatcher.
     */
    fun readEmbeddedLyrics(uriOrPath: String): String? {
        val path = resolvePath(uriOrPath) ?: return null
        val f = File(path)
        if (!f.isFile) return null
        embeddedRawLyrics(f)?.let { return it }
        // Same-name .lrc sidecar ("title.lrc" next to the audio file).
        return runCatching {
            val base = f.name.substringBeforeLast('.', f.name)
            val sidecar = File(f.parentFile, "$base.lrc")
            if (sidecar.isFile) sidecar.readText(Charsets.UTF_8).takeIf { it.isNotBlank() } else null
        }.getOrNull()
    }

    private fun resolvePath(input: String): String? {
        val s = input.trim()
        if (s.isBlank()) return null
        val looksLikePath = s.contains('/') || s.contains('\\')
        if ((looksLikePath && !s.contains("://")) || s.startsWith("file://")) {
            val p = when {
                s.startsWith("file://") -> runCatching { Uri.parse(s).path }.getOrNull()
                else -> s
            }
            return p?.replace("%20", " ")?.takeIf { it.isNotBlank() }
        }
        // content:// (or a bare MediaStore id): ask the resolver for DATA.
        val uri = runCatching {
            if (s.contains("://")) Uri.parse(s) else Uri.withAppendedPath(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, s)
        }.getOrNull() ?: return null
        return runCatching {
            context.contentResolver.query(uri, arrayOf(MediaStore.Audio.Media.DATA), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull()
    }

    /** Minimal ID3v2 (v2.3/v2.4) reader for the USLT frame only. */
    private fun embeddedRawLyrics(f: File): String? = runCatching {
        f.inputStream().use { raw ->
            val head = ByteArray(10)
            if (raw.read(head) < 10 || head[0].toInt() != 0x49 || head[1].toInt() != 0x33) return@runCatching null
            val major = head[3].toInt() and 0xFF
            val size = synchsafe(head, 6)
            var remaining = size
            val flags = head[5].toInt() and 0xFF
            if (flags and 0x40 != 0) {
                // Extended header: v2.3 uses a fixed 6-byte size field,
                // v2.4 a synchsafe size. USLT is rarely behind one, but
                // skipping keeps the frame walk aligned.
                val ext = ByteArray(6)
                if (raw.read(ext) < 6) return@runCatching null
                if (major >= 4) {
                    val skip = synchsafe(ext, 0) - 6
                    if (skip > 0) raw.skip(skip.toLong())
                }
                remaining -= 6
            }
            while (remaining > 10) {
                val fh = ByteArray(10)
                val n = raw.read(fh)
                if (n < 10) break
                val id = String(fh, 0, 4, Charsets.US_ASCII)
                if (id.isBlank() || id[0] == '\u0000') break
                val fsize = if (major >= 4) synchsafe(fh, 4) else be32(fh, 4)
                if (fsize < 0 || fsize > 16 * 1024 * 1024) break
                val body = ByteArray(fsize)
                var got = 0
                while (got < fsize) {
                    val r = raw.read(body, got, fsize - got)
                    if (r < 0) break
                    got += r
                }
                if (id == "USLT") {
                    return@runCatching decodeUslt(body)
                }
                remaining -= 10 + fsize
            }
            null
        }
    }.getOrNull()

    private fun decodeUslt(body: ByteArray): String? {
        if (body.isEmpty()) return null
        val enc = body[0].toInt() and 0xFF
        val charset = when (enc) {
            0 -> Charsets.ISO_8859_1
            1 -> Charsets.UTF_16
            2 -> Charsets.UTF_16BE
            else -> Charsets.UTF_8
        }
        // Language (3 bytes) then descriptor (null-terminated), then text.
        var i = 4
        val doubleTerminator = enc == 1 || enc == 2
        while (i < body.size) {
            if (doubleTerminator) {
                if (i + 1 < body.size && body[i] == 0.toByte() && body[i + 1] == 0.toByte()) { i += 2; break }
                i += 2
            } else {
                if (body[i] == 0.toByte()) { i += 1; break }
                i += 1
            }
        }
        if (i >= body.size) return null
        return String(body, i, body.size - i, charset).trim().takeIf { it.isNotBlank() }
    }

    private fun synchsafe(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0x7F) shl 21) or ((b[off + 1].toInt() and 0x7F) shl 14) or
            ((b[off + 2].toInt() and 0x7F) shl 7) or (b[off + 3].toInt() and 0x7F)

    private fun be32(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0xFF) shl 24) or ((b[off + 1].toInt() and 0xFF) shl 16) or
            ((b[off + 2].toInt() and 0xFF) shl 8) or (b[off + 3].toInt() and 0xFF)
}
