package com.github.nothing3963.music.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayOutputStream

class ReplayGainReaderTest {

    @Test fun parseGainValueVariants() {
        assertEquals(-7.52, ReplayGainReader.parseGainValue("-7.52 dB")!!, 0.0001)
        assertEquals(2.5, ReplayGainReader.parseGainValue("+2.50 dB")!!, 0.0001)
        assertEquals(-3.2, ReplayGainReader.parseGainValue("-3.20")!!, 0.0001)
        assertNull(ReplayGainReader.parseGainValue("loud"))
        assertNull(ReplayGainReader.parseGainValue(""))
    }

    @Test fun id3v23Latin1ReplayGain() {
        val data = id3Tag(major = 3, textEnc = 0, desc = "REPLAYGAIN_TRACK_GAIN", value = "-7.52 dB")
        assertEquals(-7.52, ReplayGainReader.gainDbFromTags(data)!!, 0.0001)
    }

    @Test fun id3v24Utf8ReplayGain() {
        val data = id3Tag(major = 4, textEnc = 3, desc = "REPLAYGAIN_TRACK_GAIN", value = "+2.50 dB")
        assertEquals(2.5, ReplayGainReader.gainDbFromTags(data)!!, 0.0001)
    }

    @Test fun id3WithoutGainTagReturnsNull() {
        val data = id3Tag(major = 3, textEnc = 0, desc = "SOME_OTHER_KEY", value = "-7.52 dB")
        assertNull(ReplayGainReader.gainDbFromTags(data))
    }

    @Test fun flacVorbisCommentReplayGain() {
        val comment = vorbisComment(listOf("REPLAYGAIN_TRACK_GAIN=-3.20 dB"))
        val out = ByteArrayOutputStream()
        out.write("fLaC".toByteArray(Charsets.US_ASCII))
        // STREAMINFO block (type 0, 34 bytes of zeros), not last.
        out.write(0x00)
        out.write(0x00); out.write(0x00); out.write(34)
        out.write(ByteArray(34))
        // Vorbis comment block (type 4, last).
        out.write(0x84)
        out.write((comment.size shr 16) and 0xFF); out.write((comment.size shr 8) and 0xFF); out.write(comment.size and 0xFF)
        out.write(comment)
        assertEquals(-3.2, ReplayGainReader.gainDbFromTags(out.toByteArray())!!, 0.0001)
    }

    @Test fun oggVorbisCommentReplayGainLowercaseKey() {
        val comment = vorbisComment(listOf("replaygain_track_gain=+1.25 dB"))
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x4F, 0x67, 0x67, 0x53, 0x00, 0x02))
        out.write(0x03)
        out.write("vorbis".toByteArray(Charsets.US_ASCII))
        out.write(comment)
        assertEquals(1.25, ReplayGainReader.gainDbFromTags(out.toByteArray())!!, 0.0001)
    }

    @Test fun garbageAndTruncatedReturnNull() {
        assertNull(ReplayGainReader.gainDbFromTags(byteArrayOf()))
        assertNull(ReplayGainReader.gainDbFromTags("not an audio file at all".toByteArray()))
        val truncated = id3Tag(major = 3, textEnc = 0, desc = "REPLAYGAIN_TRACK_GAIN", value = "-7.52 dB").copyOf(20)
        assertNull(ReplayGainReader.gainDbFromTags(truncated))
    }

    // ---------- fixture builders ----------

    private fun synchsafeBytes(value: Int): ByteArray =
        byteArrayOf(
            ((value shr 21) and 0x7F).toByte(),
            ((value shr 14) and 0x7F).toByte(),
            ((value shr 7) and 0x7F).toByte(),
            (value and 0x7F).toByte()
        )

    private fun u32beBytes(value: Int): ByteArray =
        byteArrayOf(
            ((value shr 24) and 0xFF).toByte(),
            ((value shr 16) and 0xFF).toByte(),
            ((value shr 8) and 0xFF).toByte(),
            (value and 0xFF).toByte()
        )

    private fun u32leBytes(value: Int): ByteArray =
        byteArrayOf(
            (value and 0xFF).toByte(),
            ((value shr 8) and 0xFF).toByte(),
            ((value shr 16) and 0xFF).toByte(),
            ((value shr 24) and 0xFF).toByte()
        )

    private fun id3Tag(major: Int, textEnc: Int, desc: String, value: String): ByteArray {
        val charset = if (textEnc == 3) Charsets.UTF_8 else Charsets.ISO_8859_1
        val payload = ByteArrayOutputStream().apply {
            write(textEnc)
            write(desc.toByteArray(charset))
            write(0)
            write(value.toByteArray(charset))
        }.toByteArray()
        val frame = ByteArrayOutputStream().apply {
            write("TXXX".toByteArray(Charsets.US_ASCII))
            write(if (major == 4) synchsafeBytes(payload.size) else u32beBytes(payload.size))
            write(0); write(0) // frame flags
            write(payload)
        }.toByteArray()
        return ByteArrayOutputStream().apply {
            write("ID3".toByteArray(Charsets.US_ASCII))
            write(major)
            write(0) // revision
            write(0) // flags
            write(synchsafeBytes(frame.size))
            write(frame)
        }.toByteArray()
    }

    private fun vorbisComment(entries: List<String>): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(u32leBytes(0)) // vendor length
        out.write(u32leBytes(entries.size))
        for (e in entries) {
            val bytes = e.toByteArray(Charsets.UTF_8)
            out.write(u32leBytes(bytes.size))
            out.write(bytes)
        }
        return out.toByteArray()
    }
}
