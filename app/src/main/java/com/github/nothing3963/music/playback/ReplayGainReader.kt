package com.github.nothing3963.music.playback

import android.content.ContentResolver
import android.net.Uri

/**
 * Reads the ReplayGain track gain (dB correction) stored in file tags:
 * ID3v2 `TXXX:REPLAYGAIN_TRACK_GAIN` (MP3), Vorbis comments (FLAC/Ogg)
 * and OpusTags. Platform metadata APIs do not surface custom text
 * frames, so the start of the file is parsed directly. Returns null
 * when the file carries no usable gain tag.
 */
internal object ReplayGainReader {
    private const val MAX_TAG_BYTES = 1024 * 1024
    private const val GAIN_KEY = "REPLAYGAIN_TRACK_GAIN"

    fun probe(resolver: ContentResolver, uri: Uri): Double? {
        val data = try {
            resolver.openInputStream(uri)?.use { input ->
                val buf = ByteArray(MAX_TAG_BYTES)
                var total = 0
                while (total < buf.size) {
                    val n = input.read(buf, total, buf.size - total)
                    if (n < 0) break
                    total += n
                }
                if (total == 0) null else buf.copyOf(total)
            }
        } catch (e: Exception) {
            null
        } ?: return null
        return gainDbFromTags(data)
    }

    internal fun gainDbFromTags(data: ByteArray): Double? =
        parseId3v2(data) ?: parseFlac(data) ?: parseEmbeddedVorbis(data)

    internal fun parseGainValue(raw: String): Double? {
        var s = raw.trim()
        if (s.endsWith("db", ignoreCase = true)) s = s.dropLast(2).trim()
        return s.toDoubleOrNull()?.takeIf { it.isFinite() }
    }

    // ---------- ID3v2 (MP3) ----------

    private fun parseId3v2(d: ByteArray): Double? {
        if (d.size < 10 || d[0] != 'I'.code.toByte() || d[1] != 'D'.code.toByte() || d[2] != '3'.code.toByte()) return null
        val major = d[3].toInt()
        if (major != 3 && major != 4) return null
        // Extended headers are rare in tagged audio; bail out rather than misparse frames.
        if (d[5].toInt() and 0x40 != 0) return null
        val tagSize = synchsafe(d, 6)
        if (tagSize < 0) return null
        val limit = minOf(d.size, 10 + tagSize)
        var pos = 10
        while (pos + 10 <= limit) {
            val id = String(d, pos, 4, Charsets.US_ASCII)
            if (id[0] == '\u0000' || !id.all { it.isLetterOrDigit() }) break
            val frameSize = if (major == 4) synchsafe(d, pos + 4) else u32be(d, pos + 4)
            if (frameSize < 0) return null
            val payloadStart = pos + 10
            if (payloadStart + frameSize > limit) return null
            if (id == "TXXX") {
                parseTxxx(d, payloadStart, frameSize)?.let { return it }
            }
            if (frameSize == 0) break
            pos = payloadStart + frameSize
        }
        return null
    }

    private fun parseTxxx(d: ByteArray, start: Int, len: Int): Double? {
        if (len < 1) return null
        val (charset, termLen) = when (d[start].toInt() and 0xFF) {
            0 -> Charsets.ISO_8859_1 to 1
            1 -> Charsets.UTF_16 to 2
            2 -> Charsets.UTF_16BE to 2
            3 -> Charsets.UTF_8 to 1
            else -> return null
        }
        var sep = -1
        var i = start + 1
        while (i + termLen - 1 < start + len) {
            val terminated = if (termLen == 1) d[i] == 0.toByte()
                else d[i] == 0.toByte() && d[i + 1] == 0.toByte()
            if (terminated) {
                sep = i
                break
            }
            i += termLen
        }
        if (sep < 0) return null
        val description = String(d, start + 1, sep - (start + 1), charset)
        if (!description.equals(GAIN_KEY, ignoreCase = true)) return null
        val valueStart = sep + termLen
        val value = String(d, valueStart, start + len - valueStart, charset).trim().trimEnd('\u0000')
        return parseGainValue(value)
    }

    // ---------- FLAC ----------

    private fun parseFlac(d: ByteArray): Double? {
        if (d.size < 8 || d[0] != 'f'.code.toByte() || d[1] != 'L'.code.toByte() || d[2] != 'a'.code.toByte() || d[3] != 'C'.code.toByte()) return null
        var pos = 4
        while (pos + 4 <= d.size) {
            val last = d[pos].toInt() and 0x80 != 0
            val type = d[pos].toInt() and 0x7F
            val len = ((d[pos + 1].toInt() and 0xFF) shl 16) or ((d[pos + 2].toInt() and 0xFF) shl 8) or (d[pos + 3].toInt() and 0xFF)
            val start = pos + 4
            if (start + len > d.size) return null
            if (type == 4) return parseVorbisAt(d, start, start + len)
            if (last) break
            pos = start + len
        }
        return null
    }

    // ---------- Ogg Vorbis / Opus ----------

    private fun parseEmbeddedVorbis(d: ByteArray): Double? {
        val vorbisSig = byteArrayOf(0x03) + "vorbis".toByteArray(Charsets.US_ASCII)
        findSequence(d, vorbisSig)?.let { idx ->
            parseVorbisAt(d, idx + vorbisSig.size, d.size)?.let { return it }
        }
        findSequence(d, "OpusTags".toByteArray(Charsets.US_ASCII))?.let { idx ->
            parseVorbisAt(d, idx + "OpusTags".length, d.size)?.let { return it }
        }
        return null
    }

    private fun parseVorbisAt(d: ByteArray, start: Int, end: Int): Double? {
        fun u32le(p: Int): Int? {
            if (p + 4 > end || p + 4 > d.size) return null
            return (d[p].toInt() and 0xFF) or ((d[p + 1].toInt() and 0xFF) shl 8) or
                ((d[p + 2].toInt() and 0xFF) shl 16) or ((d[p + 3].toInt() and 0xFF) shl 24)
        }
        val vendorLen = u32le(start) ?: return null
        if (vendorLen < 0) return null
        var pos = start + 4 + vendorLen
        if (pos + 4 > end) return null
        val count = u32le(pos) ?: return null
        pos += 4
        if (count < 0 || count > 10000) return null
        repeat(count) {
            val len = u32le(pos) ?: return null
            pos += 4
            if (len < 0 || pos + len > end) return null
            val entry = String(d, pos, len, Charsets.UTF_8)
            pos += len
            val eq = entry.indexOf('=')
            if (eq > 0 && entry.substring(0, eq).equals(GAIN_KEY, ignoreCase = true)) {
                return parseGainValue(entry.substring(eq + 1))
            }
        }
        return null
    }

    // ---------- helpers ----------

    private fun findSequence(d: ByteArray, needle: ByteArray): Int? {
        if (needle.isEmpty() || d.size < needle.size) return null
        outer@ for (i in 0..d.size - needle.size) {
            for (j in needle.indices) {
                if (d[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return null
    }

    private fun synchsafe(d: ByteArray, off: Int): Int {
        if (off + 4 > d.size) return -1
        var v = 0
        for (i in 0..3) v = (v shl 7) or (d[off + i].toInt() and 0x7F)
        return v
    }

    private fun u32be(d: ByteArray, off: Int): Int {
        if (off + 4 > d.size) return -1
        return ((d[off].toInt() and 0xFF) shl 24) or ((d[off + 1].toInt() and 0xFF) shl 16) or
            ((d[off + 2].toInt() and 0xFF) shl 8) or (d[off + 3].toInt() and 0xFF)
    }
}
