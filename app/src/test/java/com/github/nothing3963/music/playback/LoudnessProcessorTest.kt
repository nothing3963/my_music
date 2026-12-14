package com.github.nothing3963.music.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class LoudnessProcessorTest {

    @Test fun specCoefficientsAt48k() {
        val shelf = LoudnessProcessor.shelfCoefficients(48000)
        assertEquals(1.53512485958697, shelf.b0, 1e-12)
        assertEquals(-2.69169618940638, shelf.b1, 1e-12)
        assertEquals(1.19839281085285, shelf.b2, 1e-12)
        assertEquals(-1.69065929318241, shelf.a1, 1e-12)
        assertEquals(0.73248077421585, shelf.a2, 1e-12)
        val hp = LoudnessProcessor.highPassCoefficients(48000)
        assertEquals(1.0, hp.b0, 1e-12)
        assertEquals(-2.0, hp.b1, 1e-12)
        assertEquals(1.0, hp.b2, 1e-12)
        assertEquals(-1.99004745483398, hp.a1, 1e-12)
        assertEquals(0.99007225036621, hp.a2, 1e-12)
    }

    @Test fun rbjCoefficientsAt44100HaveUnityDcAndShelfGain() {
        val shelf = LoudnessProcessor.shelfCoefficients(44100)
        val dcGain = (shelf.b0 + shelf.b1 + shelf.b2) / (1.0 + shelf.a1 + shelf.a2)
        assertEquals(1.0, dcGain, 1e-6)
        val nyqGain = (shelf.b0 - shelf.b1 + shelf.b2) / (1.0 - shelf.a1 + shelf.a2)
        assertEquals(Math.pow(10.0, 4.0 / 20.0), nyqGain, 0.01)
        val hp = LoudnessProcessor.highPassCoefficients(44100)
        assertEquals(0.0, hp.b0 + hp.b1 + hp.b2, 1e-9)
    }

    @Test fun integratedLoudnessOfLoudSine() {
        val p = configuredProcessor()
        feed(p, freqHz = 1000.0, amp = 0.5, frames = 48000 * 5)
        val snap = p.snapshot()
        assertNotNull(snap)
        // K-weighted stereo 1 kHz sine at 0.5 amplitude: -6.01 LUFS (spec filters).
        assertEquals(-6.01, snap!!.integratedLufs!!, 0.15)
        assertEquals(-6.01, snap.shortTermLufs!!, 0.15)
        assertEquals(-6.01, snap.momentaryLufs!!, 0.15)
        assertEquals(48000L * 5, snap.frames)
    }

    @Test fun integratedGatingIgnoresSilenceAfterLoudSection() {
        val p = configuredProcessor()
        feed(p, freqHz = 1000.0, amp = 0.9, frames = 48000 * 2)
        feed(p, freqHz = 1000.0, amp = 0.0, frames = 48000 * 8)
        val snap = p.snapshot()!!
        // Gated integrated stays near the loud section (-0.91 LUFS), silence gated out.
        assertTrue("integrated=${snap.integratedLufs}", snap.integratedLufs!! > -3.0)
    }

    @Test fun dynamicModeConvergesToClampedGainOnLoudSine() {
        val p = LoudnessProcessor()
        p.setMode(LoudnessProcessor.Mode.DYNAMIC)
        configure(p)
        val out = feed(p, freqHz = 1000.0, amp = 0.9, frames = 48000 * 20)
        // Desired steady-state gain: clamp(-14 - (-0.91)) = -12 dB.
        assertEquals(-12.0, p.currentGainDbForTest, 0.5)
        // Output is attenuated accordingly (0.9 * 10^(-12/20) ~= 0.226).
        val peak = out.maxOf { abs(it) }
        assertTrue("peak=$peak", peak < 0.3)
    }

    @Test fun staticModeAppliesFixedGain() {
        val p = LoudnessProcessor()
        p.setMode(LoudnessProcessor.Mode.STATIC, -6.0)
        configure(p)
        p.flush(AudioProcessor.StreamMetadata.DEFAULT)
        val out = feed(p, freqHz = 1000.0, amp = 0.5, frames = 4800)
        val peak = out.maxOf { abs(it) }
        assertEquals(0.5 * Math.pow(10.0, -6.0 / 20.0), peak.toDouble(), 0.01)
    }

    @Test fun disabledModePassesAudioThrough() {
        val p = configuredProcessor()
        val out = feed(p, freqHz = 1000.0, amp = 0.5, frames = 4800)
        val peak = out.maxOf { abs(it) }
        assertEquals(0.5, peak.toDouble(), 0.02)
    }

    @Test fun unsupportedEncodingIsInactive() {
        val p = LoudnessProcessor()
        val out = p.configure(AudioProcessor.AudioFormat(48000, 2, -1))
        assertFalse(p.isActive)
        assertEquals(AudioProcessor.AudioFormat.NOT_SET, out)
    }

    // ---------- helpers ----------

    private fun configuredProcessor(): LoudnessProcessor {
        val p = LoudnessProcessor()
        configure(p)
        return p
    }

    private fun configure(p: LoudnessProcessor) {
        val out = p.configure(AudioProcessor.AudioFormat(48000, 2, C.ENCODING_PCM_FLOAT))
        assertTrue(p.isActive)
        assertEquals(AudioProcessor.AudioFormat(48000, 2, C.ENCODING_PCM_FLOAT), out)
    }

    /** Feeds sine audio in 100 ms chunks, draining output each time; returns the last chunk's samples. */
    private fun feed(p: LoudnessProcessor, freqHz: Double, amp: Double, frames: Int): FloatArray {
        var frameIndex = 0
        var lastOut = FloatArray(0)
        while (frameIndex < frames) {
            val chunk = minOf(4800, frames - frameIndex)
            val buf = ByteBuffer.allocate(chunk * 2 * 4).order(ByteOrder.nativeOrder())
            for (i in 0 until chunk) {
                val v = (amp * sin(2.0 * PI * freqHz * (frameIndex + i) / 48000.0)).toFloat()
                buf.putFloat(v)
                buf.putFloat(v)
            }
            buf.flip()
            p.queueInput(buf)
            val out = p.getOutput()
            val copy = out.duplicate()
            copy.order(out.order())
            lastOut = FloatArray(copy.remaining() / 4)
            var s = 0
            while (copy.remaining() >= 4) lastOut[s++] = copy.getFloat()
            frameIndex += chunk
        }
        return lastOut
    }
}
