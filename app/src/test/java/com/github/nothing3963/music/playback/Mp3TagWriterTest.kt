package com.github.nothing3963.music.playback

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Mp3TagWriterTest {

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

    private fun id3Header(bodySize: Int): ByteArray {
        val h = ByteArray(10)
        h[0] = 'I'.code.toByte(); h[1] = 'D'.code.toByte(); h[2] = '3'.code.toByte()
        h[3] = 3
        h[6] = ((bodySize ushr 21) and 0x7F).toByte()
        h[7] = ((bodySize ushr 14) and 0x7F).toByte()
        h[8] = ((bodySize ushr 7) and 0x7F).toByte()
        h[9] = (bodySize and 0x7F).toByte()
        return h
    }

    private fun utf8TextFrame(id: String, value: String): ByteArray =
        frame(id, byteArrayOf(3) + value.toByteArray(Charsets.UTF_8))

    private fun tempFile(bytes: ByteArray): File {
        val f = File.createTempFile("tagtest", ".mp3")
        f.writeBytes(bytes)
        f.deleteOnExit()
        return f
    }

    private fun containsBytes(haystack: ByteArray, needle: ByteArray): Boolean {
        if (needle.isEmpty() || needle.size > haystack.size) return false
        outer@ for (i in 0..haystack.size - needle.size) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return true
        }
        return false
    }

    private fun frameIds(data: ByteArray): Set<String> {
        val size = ((data[6].toInt() and 0x7F) shl 21) or ((data[7].toInt() and 0x7F) shl 14) or
            ((data[8].toInt() and 0x7F) shl 7) or (data[9].toInt() and 0x7F)
        val ids = mutableSetOf<String>()
        var pos = 10
        val end = 10 + size
        while (pos + 10 <= end) {
            val id = String(data, pos, 4, Charsets.US_ASCII)
            if (id[0] == '\u0000' || !id.all { it.isLetterOrDigit() }) break
            val fs = ((data[pos + 4].toInt() and 0xFF) shl 24) or ((data[pos + 5].toInt() and 0xFF) shl 16) or
                ((data[pos + 6].toInt() and 0xFF) shl 8) or (data[pos + 7].toInt() and 0xFF)
            ids += id
            pos += 10 + fs
        }
        return ids
    }

    private val audio = byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte(), 0x00) + "AUDIO".toByteArray() + ByteArray(64)

    @Test fun noTagAddsTitleArtistAlbum() {
        val f = tempFile(audio)
        val ok = Mp3TagWriter.fillMissingTags(f, "My Song", "My Artist", "My Album", null)
        assertTrue(ok)
        val out = f.readBytes()
        assertTrue(out.copyOfRange(0, 3).contentEquals(byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte())))
        assertEquals(setOf("TIT2", "TPE1", "TALB"), frameIds(out))
        assertTrue(containsBytes(out, "My Song".toByteArray(Charsets.UTF_16LE)))
        assertTrue(containsBytes(out, "My Artist".toByteArray(Charsets.UTF_16LE)))
        assertTrue(out.copyOfRange(out.size - audio.size, out.size).contentEquals(audio))
        f.delete()
    }

    @Test fun existingTagPreservedMissingFilled() {
        val body = utf8TextFrame("TIT2", "Old Title")
        val original = id3Header(body.size) + body + audio
        val f = tempFile(original)
        val ok = Mp3TagWriter.fillMissingTags(f, "New Title", "Singer", "Album", null)
        assertTrue(ok)
        val out = f.readBytes()
        assertEquals(setOf("TIT2", "TPE1", "TALB"), frameIds(out))
        assertTrue(containsBytes(out, "Old Title".toByteArray(Charsets.UTF_8)))
        assertTrue(!containsBytes(out, "New Title".toByteArray(Charsets.UTF_16LE)))
        assertTrue(out.copyOfRange(out.size - audio.size, out.size).contentEquals(audio))
        f.delete()
    }

    @Test fun nonMp3Untouched() {
        val data = "fLaC".toByteArray(Charsets.US_ASCII) + ByteArray(20)
        val f = tempFile(data)
        assertFalse(Mp3TagWriter.fillMissingTags(f, "T", "A", "Al", null))
        assertArrayEquals(data, f.readBytes())
        f.delete()
    }
}
