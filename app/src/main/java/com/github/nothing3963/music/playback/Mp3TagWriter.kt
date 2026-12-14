package com.github.nothing3963.music.playback

import java.io.File

/**
 * Fills missing ID3v2.3 frames (title/artist/album/cover) on downloaded MP3s
 * from library song info. Existing frames are preserved verbatim and never
 * overwritten; files with v2.4/extended-header/unsynchronised tags, non-MP3
 * payloads, or any parse problem are left untouched. Returns true only when
 * the file was rewritten with at least one added frame.
 */
internal object Mp3TagWriter {
    private const val MAX_FILE_BYTES = 100L * 1024 * 1024

    fun fillMissingTags(file: File, title: String, artist: String, album: String?, cover: ByteArray?): Boolean {
        return try {
            if (!file.isFile || file.length() > MAX_FILE_BYTES) return false
            val bytes = file.readBytes()
            if (bytes.size <= 10) return false
            val hasId3 = bytes[0] == 'I'.code.toByte() && bytes[1] == 'D'.code.toByte() && bytes[2] == '3'.code.toByte()
            val looksMp3 = hasId3 ||
                (bytes[0] == 0xFF.toByte() && (bytes[1].toInt() and 0xE0) == 0xE0)
            if (!looksMp3) return false

            val preserved = mutableListOf<ByteArray>()
            val present = mutableSetOf<String>()
            var audioOffset = 0
            if (hasId3) {
                val major = bytes[3].toInt()
                if (major != 3) return false
                val flags = bytes[5].toInt()
                // Extended header / unsynchronisation: bail out rather than corrupt frames.
                if (flags and 0x40 != 0 || flags and 0x80 != 0) return false
                val tagSize = synchsafe(bytes, 6)
                if (tagSize < 0) return false
                val tagEnd = 10 + tagSize
                if (tagEnd > bytes.size) return false
                audioOffset = tagEnd + if (flags and 0x10 != 0) 10 else 0
                if (audioOffset > bytes.size) return false
                var pos = 10
                while (pos + 10 <= tagEnd) {
                    val id = String(bytes, pos, 4, Charsets.US_ASCII)
                    if (id[0] == '\u0000' || !id.all { it.isLetterOrDigit() }) break
                    val frameSize = u32be(bytes, pos + 4)
                    if (frameSize < 0) return false
                    val payloadStart = pos + 10
                    if (payloadStart + frameSize > tagEnd) return false
                    preserved += bytes.copyOfRange(pos, payloadStart + frameSize)
                    present += id
                    if (frameSize == 0) break
                    pos = payloadStart + frameSize
                }
            }

            val added = mutableListOf<ByteArray>()
            if ("TIT2" !in present && title.isNotBlank()) added += textFrame("TIT2", title)
            if ("TPE1" !in present && artist.isNotBlank()) added += textFrame("TPE1", artist)
            if ("TALB" !in present && !album.isNullOrBlank()) added += textFrame("TALB", album)
            if ("APIC" !in present && cover != null && cover.isNotEmpty()) added += apicFrame(cover)
            if (added.isEmpty()) return false

            val body = (preserved + added).fold(ByteArray(0)) { acc, f -> acc + f }
            val header = ByteArray(10)
            header[0] = 'I'.code.toByte(); header[1] = 'D'.code.toByte(); header[2] = '3'.code.toByte()
            header[3] = 3
            putSynchsafe(header, 6, body.size)

            val tmp = File(file.parentFile, file.name + ".tagtmp")
            tmp.delete()
            tmp.outputStream().use { out ->
                out.write(header)
                out.write(body)
                out.write(bytes, audioOffset, bytes.size - audioOffset)
            }
            val expected = 10L + body.size + (bytes.size - audioOffset)
            if (tmp.length() != expected) {
                tmp.delete()
                return false
            }
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
            true
        } catch (e: Exception) {
            false
        }
    }

    private fun textFrame(id: String, value: String): ByteArray {
        val textBytes = value.toByteArray(Charsets.UTF_16LE)
        val payload = ByteArray(3 + textBytes.size)
        payload[0] = 1 // UTF-16 with BOM
        payload[1] = 0xFF.toByte(); payload[2] = 0xFE.toByte()
        textBytes.copyInto(payload, 3)
        return frame(id, payload)
    }

    private fun apicFrame(image: ByteArray): ByteArray {
        val mime = when {
            image.size >= 2 && image[0] == 0xFF.toByte() && image[1] == 0xD8.toByte() -> "image/jpeg"
            image.size >= 4 && image[0] == 0x89.toByte() && image[1] == 0x50.toByte() -> "image/png"
            else -> "image/jpeg"
        }
        val mimeBytes = mime.toByteArray(Charsets.US_ASCII)
        val payload = ByteArray(1 + mimeBytes.size + 1 + 1 + 1 + image.size)
        var p = 0
        payload[p++] = 0 // ISO-8859-1 for mime/description
        mimeBytes.copyInto(payload, p); p += mimeBytes.size
        payload[p++] = 0
        payload[p++] = 3 // cover (front)
        payload[p++] = 0 // empty description terminator
        image.copyInto(payload, p)
        return frame("APIC", payload)
    }

    private fun frame(id: String, payload: ByteArray): ByteArray {
        val out = ByteArray(10 + payload.size)
        id.toByteArray(Charsets.US_ASCII).copyInto(out, 0)
        out[4] = (payload.size ushr 24).toByte()
        out[5] = (payload.size ushr 16).toByte()
        out[6] = (payload.size ushr 8).toByte()
        out[7] = payload.size.toByte()
        payload.copyInto(out, 10)
        return out
    }

    private fun synchsafe(d: ByteArray, off: Int): Int {
        if (off + 4 > d.size) return -1
        var v = 0
        for (i in 0 until 4) {
            val b = d[off + i].toInt() and 0xFF
            if (b and 0x80 != 0) return -1
            v = (v shl 7) or b
        }
        return v
    }

    private fun putSynchsafe(d: ByteArray, off: Int, value: Int) {
        d[off] = ((value ushr 21) and 0x7F).toByte()
        d[off + 1] = ((value ushr 14) and 0x7F).toByte()
        d[off + 2] = ((value ushr 7) and 0x7F).toByte()
        d[off + 3] = (value and 0x7F).toByte()
    }

    private fun u32be(d: ByteArray, off: Int): Int {
        if (off + 4 > d.size) return -1
        return ((d[off].toInt() and 0xFF) shl 24) or
            ((d[off + 1].toInt() and 0xFF) shl 16) or
            ((d[off + 2].toInt() and 0xFF) shl 8) or
            (d[off + 3].toInt() and 0xFF)
    }
}
