package com.github.nothing3963.music.playback

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.github.nothing3963.music.constants.Settings
import com.github.nothing3963.music.utils.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * Local cache of artwork images as downscaled JPEG bytes.
 *
 * Embedded into [androidx.media3.common.MediaMetadata] artwork data so
 * consumers that only read the media-session metadata bitmap (media
 * notification, Bluetooth/AVRCP car displays, Android Auto) receive
 * actual image data instead of just a remote artwork URI. Sizing follows the
 * AVRCP Imaging Thumbnail Format (JPEG, max 200x200) that car head units
 * fetch via GetLinkedThumbnail; oversized artworkData makes some
 * Bluetooth/AVRCP stacks fail the whole track-metadata parcel, losing even
 * the title/artist on car displays, so encoded bytes are capped as well.
 */
object ArtworkCache {
    internal const val MAX_DIMENSION = 200
    internal const val MAX_EMBED_BYTES = 64 * 1024
    private const val MAX_DISK_FILES = 200

    @Volatile private var dir: File? = null
    @Volatile private var contentResolver: ContentResolver? = null
    @Volatile private var appContext: Context? = null
    private val memory = ConcurrentHashMap<String, ByteArray>()

    fun init(context: Context) {
        val app = context.applicationContext
        appContext = app
        contentResolver = app.contentResolver
        dir = File(app.cacheDir, "artwork").apply { mkdirs() }
    }

    /** (enabled, maxDimension, format) from user settings; defaults match the AVRCP thumbnail profile. */
    private suspend fun readConfig(): Triple<Boolean, Int, String> {
        val ctx = appContext ?: return Triple(true, MAX_DIMENSION, "JPEG")
        return try {
            val enabled = Prefs.readAsync(ctx, Settings.BluetoothArtworkEnabled, true)
            val dim = Prefs.readAsync(ctx, Settings.BluetoothArtworkSize, "200").toIntOrNull()
                ?.takeIf { it in 96..1024 } ?: MAX_DIMENSION
            val format = Prefs.readAsync(ctx, Settings.BluetoothArtworkFormat, "JPEG").uppercase()
            Triple(enabled, dim, if (format == "PNG") "PNG" else "JPEG")
        } catch (e: Exception) {
            Triple(true, MAX_DIMENSION, "JPEG")
        }
    }

    /** Byte cap for embedded artwork at [maxDimension] (tighter for smaller sizes / stricter car units). */
    internal fun capForDimension(maxDimension: Int): Int = when {
        maxDimension >= 512 -> 256 * 1024
        maxDimension >= 256 -> 128 * 1024
        else -> MAX_EMBED_BYTES
    }

    /** Returns encoded image bytes (JPEG/PNG per settings) for [url] (http/https/content/file), or null if unavailable/disabled. */
    suspend fun jpegBytesFor(url: String?): ByteArray? {
        val key = url?.trim().takeIf { !it.isNullOrBlank() } ?: return null
        val (enabled, maxDim, format) = readConfig()
        if (!enabled) return null
        val cap = capForDimension(maxDim)
        val memKey = "$key|$maxDim|$format"
        memory[memKey]?.let { return it }
        return withContext(Dispatchers.IO) {
            memory[memKey]?.let { return@withContext it }
            val file = dir?.let { File(it, cacheName(key, maxDim, format)) }
            val bytes = file?.takeIf { it.isFile }?.readBytes()
                ?.takeIf { it.isNotEmpty() && it.size <= cap }
                ?: downloadScaleAndStore(key, file, maxDim, format, cap)
                ?: return@withContext null
            memory[memKey] = bytes
            bytes
        }
    }

    internal fun cacheName(url: String, maxDimension: Int = MAX_DIMENSION, format: String = "JPEG"): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(url.toByteArray(Charsets.UTF_8))
        val ext = if (format.equals("PNG", ignoreCase = true)) "png" else "jpg"
        return digest.joinToString("") { "%02x".format(it) } + ".v2_${maxDimension}.$ext"
    }

    /** Aspect-preserving target size fitting within [maxDimension]. */
    internal fun scaledDimensions(width: Int, height: Int, maxDimension: Int = MAX_DIMENSION): Pair<Int, Int> {
        if (width <= 0 || height <= 0) return width to height
        val maxSide = maxOf(width, height)
        if (maxSide <= maxDimension) return width to height
        val scale = maxDimension.toFloat() / maxSide
        return maxOf(1, (width * scale).toInt()) to maxOf(1, (height * scale).toInt())
    }

    private fun downloadScaleAndStore(url: String, file: File?, maxDim: Int, format: String, cap: Int): ByteArray? {
        val raw = try {
            readAll(url)
        } catch (e: Exception) {
            null
        } ?: return null
        val bitmap = decodeSampled(raw, maxDim) ?: return null
        val bytes = try {
            val (tw, th) = scaledDimensions(bitmap.width, bitmap.height, maxDim)
            val scaled = if (tw == bitmap.width && th == bitmap.height) bitmap
                else Bitmap.createScaledBitmap(bitmap, tw, th, true)
            try {
                encodeUnderCap(scaled, format, cap)
            } finally {
                if (scaled !== bitmap) scaled.recycle()
            }
        } catch (e: Exception) {
            null
        } finally {
            bitmap.recycle()
        } ?: return null
        if (file != null) {
            try {
                val tmp = File(file.parentFile, file.name + ".tmp")
                tmp.writeBytes(bytes)
                if (!tmp.renameTo(file)) {
                    file.writeBytes(bytes)
                    tmp.delete()
                }
                pruneOldFiles(file.parentFile)
            } catch (e: Exception) {
                // Memory cache still serves this session.
            }
        }
        return bytes
    }

    /** Encodes (JPEG quality steps / PNG downscale steps) until under [capBytes]; null when even the smallest attempt is too large. */
    private fun encodeUnderCap(source: Bitmap, format: String, capBytes: Int): ByteArray? {
        var current = source
        var owned = false
        try {
            if (format == "PNG") {
                while (true) {
                    val bytes = ByteArrayOutputStream().use { out ->
                        if (current.compress(Bitmap.CompressFormat.PNG, 100, out)) out.toByteArray() else null
                    }
                    if (bytes != null && bytes.size <= capBytes) return bytes
                    if (current.width <= 64 || current.height <= 64) return null
                    val nw = maxOf(1, (current.width * 0.75).toInt())
                    val nh = maxOf(1, (current.height * 0.75).toInt())
                    val next = Bitmap.createScaledBitmap(current, nw, nh, true)
                    if (owned) current.recycle()
                    current = next
                    owned = true
                }
            }
            for (quality in intArrayOf(72, 55, 40)) {
                val bytes = ByteArrayOutputStream().use { out ->
                    if (current.compress(Bitmap.CompressFormat.JPEG, quality, out)) out.toByteArray() else null
                }
                if (bytes != null && bytes.size <= capBytes) return bytes
                if (quality == 40) return null
                val nw = maxOf(1, (current.width * 0.75).toInt())
                val nh = maxOf(1, (current.height * 0.75).toInt())
                val next = Bitmap.createScaledBitmap(current, nw, nh, true)
                if (owned) current.recycle()
                current = next
                owned = true
            }
            return null
        } finally {
            if (owned && current !== source) current.recycle()
        }
    }

    private fun decodeSampled(raw: ByteArray, maxDim: Int = MAX_DIMENSION): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxDim * 2) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeByteArray(raw, 0, raw.size, options)
    }

    private fun readAll(url: String): ByteArray? = when {
        url.startsWith("http://") || url.startsWith("https://") ->
            StreamResolver.http.newCall(Request.Builder().url(url).build()).execute().use { resp ->
                if (!resp.isSuccessful) null else resp.body?.bytes()
            }
        url.startsWith("content://") ->
            contentResolver?.openInputStream(Uri.parse(url))?.use { it.readBytes() }
        url.startsWith("file://") ->
            Uri.parse(url).path?.let { path ->
                File(path).takeIf { it.isFile }?.inputStream()?.use { it.readBytes() }
            }
        else ->
            contentResolver?.openInputStream(Uri.parse(url))?.use { it.readBytes() }
    }

    private fun pruneOldFiles(directory: File?) {
        val d = directory ?: return
        val files = d.listFiles()?.filter { it.isFile && (it.extension == "jpg" || it.extension == "png") } ?: return
        if (files.size <= MAX_DISK_FILES) return
        files.sortedBy { it.lastModified() }.take(files.size - MAX_DISK_FILES).forEach { it.delete() }
    }
}
