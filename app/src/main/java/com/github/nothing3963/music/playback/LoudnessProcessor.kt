package com.github.nothing3963.music.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * BS.1770 loudness processor in the playback pipeline:
 * - K-weighting filters (shelf + high-pass; exact spec coefficients at
 *   48 kHz, RBJ biquads at other rates) feeding 100 ms energy blocks;
 * - momentary (400 ms), short-term (3 s) and gated integrated loudness;
 * - dynamic gain (short-term -> smoothed, clamped) applied per sample
 *   inside the processor, or a fixed static gain, or bypassed.
 *
 * Used for audio normalization when a track has no loudness metadata:
 * in DYNAMIC mode the gain converges toward the target while playing,
 * and the service caches the measured integrated correction so later
 * plays of the track start at the right static gain.
 */
@OptIn(UnstableApi::class)
internal class LoudnessProcessor : AudioProcessor {

    enum class Mode { DISABLED, STATIC, DYNAMIC }

    data class Snapshot(
        val integratedLufs: Double?,
        val shortTermLufs: Double?,
        val momentaryLufs: Double?,
        val frames: Long,
        val sampleRate: Int
    )

    internal data class Biquad(val b0: Double, val b1: Double, val b2: Double, val a1: Double, val a2: Double)

    @Volatile
    var mode: Mode = Mode.DISABLED
        private set

    @Volatile
    private var staticGainDb: Double = 0.0

    fun setMode(newMode: Mode, staticGainDb: Double = 0.0) {
        mode = newMode
        this.staticGainDb = staticGainDb
        if (newMode == Mode.STATIC) {
            blockStartGainDb = clampedGain(staticGainDb)
            blockEndGainDb = blockStartGainDb
        }
    }

    // Audio-thread state.
    private var inputFormat: AudioProcessor.AudioFormat? = null
    private var outputBuffer: ByteBuffer = AudioProcessor.EMPTY_BUFFER
    private var ended = false
    private var encoding = C.ENCODING_PCM_16BIT
    private var channels = 0
    private var sampleRate = 0
    private var bytesPerSample = 2
    private var blockFrames = 1

    private var shelf = Biquad(1.0, 0.0, 0.0, 0.0, 0.0)
    private var highPass = Biquad(1.0, 0.0, 0.0, 0.0, 0.0)
    private var shelfX1 = DoubleArray(0)
    private var shelfX2 = DoubleArray(0)
    private var shelfY1 = DoubleArray(0)
    private var shelfY2 = DoubleArray(0)
    private var hpX1 = DoubleArray(0)
    private var hpX2 = DoubleArray(0)
    private var hpY1 = DoubleArray(0)
    private var hpY2 = DoubleArray(0)

    private var blockSumSq = DoubleArray(0)
    private var framesInBlock = 0
    private var blockStartGainDb = 0.0
    private var blockEndGainDb = 0.0
    private var sampleScratch = FloatArray(0)

    private val lock = Any()
    private val blocks = mutableListOf<DoubleArray>()

    @Volatile
    private var totalFrames = 0L

    override fun configure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val enc = inputAudioFormat.encoding
        val supported = (enc == C.ENCODING_PCM_16BIT || enc == C.ENCODING_PCM_FLOAT) &&
            inputAudioFormat.channelCount > 0 && inputAudioFormat.sampleRate > 0
        inputFormat = if (supported) inputAudioFormat else null
        if (supported) {
            encoding = enc
            channels = inputAudioFormat.channelCount
            sampleRate = inputAudioFormat.sampleRate
            bytesPerSample = if (enc == C.ENCODING_PCM_FLOAT) 4 else 2
            blockFrames = maxOf(1, sampleRate / 10)
            shelf = shelfCoefficients(sampleRate)
            highPass = highPassCoefficients(sampleRate)
            shelfX1 = DoubleArray(channels); shelfX2 = DoubleArray(channels)
            shelfY1 = DoubleArray(channels); shelfY2 = DoubleArray(channels)
            hpX1 = DoubleArray(channels); hpX2 = DoubleArray(channels)
            hpY1 = DoubleArray(channels); hpY2 = DoubleArray(channels)
            blockSumSq = DoubleArray(channels)
            sampleScratch = FloatArray(channels)
            framesInBlock = 0
            totalFrames = 0L
            synchronized(lock) { blocks.clear() }
            resetGains()
        }
        return if (supported) inputAudioFormat else AudioProcessor.AudioFormat.NOT_SET
    }

    override fun isActive(): Boolean = inputFormat != null

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!isActive) {
            outputBuffer = inputBuffer
            return
        }
        val remaining = inputBuffer.remaining()
        if (remaining == 0) {
            outputBuffer = AudioProcessor.EMPTY_BUFFER
            return
        }
        if (outputBuffer.capacity() < remaining) {
            outputBuffer = ByteBuffer.allocateDirect(remaining).order(ByteOrder.nativeOrder())
        }
        outputBuffer.clear()
        val dup = inputBuffer.duplicate()
        // duplicate() does not preserve byte order; read samples as written.
        dup.order(inputBuffer.order())
        var index = dup.position()
        val limit = dup.limit()
        val frameSize = bytesPerSample * channels
        while (index + frameSize <= limit) {
            for (ch in 0 until channels) {
                val sampleIndex = index + ch * bytesPerSample
                val sample = if (encoding == C.ENCODING_PCM_FLOAT) {
                    dup.getFloat(sampleIndex)
                } else {
                    dup.getShort(sampleIndex) / 32768f
                }
                sampleScratch[ch] = sample
                val weighted = kWeight(ch, sample.toDouble())
                blockSumSq[ch] += weighted * weighted
            }
            val frac = framesInBlock.toFloat() / blockFrames
            val gainDb = blockStartGainDb + (blockEndGainDb - blockStartGainDb) * frac
            val gain = gainLinearForDb(gainDb)
            for (ch in 0 until channels) {
                val gained = sampleScratch[ch] * gain
                if (encoding == C.ENCODING_PCM_FLOAT) {
                    outputBuffer.putFloat(gained)
                } else {
                    val clamped = (gained * 32767f).roundToIntClamped()
                    outputBuffer.putShort(clamped)
                }
            }
            index += frameSize
            framesInBlock++
            totalFrames++
            if (framesInBlock >= blockFrames) finishBlock()
        }
        // Ignore a trailing partial frame (should not happen from the sink).
        inputBuffer.position(limit)
        outputBuffer.flip()
        ended = false
    }

    override fun queueEndOfStream() {
        ended = true
    }

    override fun getOutput(): ByteBuffer {
        val out = outputBuffer
        outputBuffer = AudioProcessor.EMPTY_BUFFER
        return out
    }

    override fun isEnded(): Boolean = ended && outputBuffer.remaining() == 0

    override fun flush(streamMetadata: AudioProcessor.StreamMetadata) {
        outputBuffer = AudioProcessor.EMPTY_BUFFER
        ended = false
        framesInBlock = 0
        totalFrames = 0L
        blockSumSq.fill(0.0)
        shelfX1.fill(0.0); shelfX2.fill(0.0); shelfY1.fill(0.0); shelfY2.fill(0.0)
        hpX1.fill(0.0); hpX2.fill(0.0); hpY1.fill(0.0); hpY2.fill(0.0)
        synchronized(lock) { blocks.clear() }
        resetGains()
    }

    @Deprecated("Use flush(StreamMetadata)")
    override fun flush() {
        flush(AudioProcessor.StreamMetadata.DEFAULT)
    }

    override fun reset() {
        inputFormat = null
        outputBuffer = AudioProcessor.EMPTY_BUFFER
        ended = false
        synchronized(lock) { blocks.clear() }
        totalFrames = 0L
    }

    fun snapshot(): Snapshot? {
        if (sampleRate <= 0) return null
        val copied: List<DoubleArray>
        synchronized(lock) { copied = blocks.toList() }
        val frames = totalFrames
        if (copied.isEmpty()) return Snapshot(null, null, null, frames, sampleRate)
        return Snapshot(
            integratedLufs = integratedLoudness(copied),
            shortTermLufs = windowLoudness(copied, 30),
            momentaryLufs = windowLoudness(copied, 4),
            frames = frames,
            sampleRate = sampleRate
        )
    }

    /** Current smoothed gain in dB (test/diagnostics). */
    internal val currentGainDbForTest: Double get() = blockEndGainDb

    // ---------- internals ----------

    private fun resetGains() {
        val initial = if (mode == Mode.STATIC) clampedGain(staticGainDb) else 0.0
        blockStartGainDb = initial
        blockEndGainDb = initial
    }

    private fun finishBlock() {
        val energies = DoubleArray(channels) { blockSumSq[it] / blockFrames }
        blockSumSq.fill(0.0)
        framesInBlock = 0
        synchronized(lock) { blocks.add(energies) }
        blockStartGainDb = blockEndGainDb
        val desired = when (mode) {
            Mode.DISABLED -> 0.0
            Mode.STATIC -> clampedGain(staticGainDb)
            Mode.DYNAMIC -> {
                // LUFS measurement (K-weighted block energies) driving a
                // cumulative adjustment: short-term loudness reacts early
                // in the track, the gated integrated loudness accumulated
                // since track start takes over as it converges (~30 s).
                val copied = synchronized(lock) { blocks.toList() }
                val shortTerm = windowLoudness(copied, 30) ?: windowLoudness(copied, 4)
                val integrated = integratedLoudness(copied)
                val elapsedSec = if (sampleRate > 0) totalFrames.toDouble() / sampleRate else 0.0
                val w = (elapsedSec / 30.0).coerceIn(0.0, 1.0)
                val reference = when {
                    integrated != null && shortTerm != null -> integrated * w + shortTerm * (1.0 - w)
                    integrated != null -> integrated
                    else -> shortTerm
                }
                if (reference == null) blockEndGainDb else clampedGain(TARGET_LUFS - reference)
            }
        }
        val tau = if (desired < blockEndGainDb) ATTACK_SECONDS else RELEASE_SECONDS
        val k = 1.0 - exp(-0.1 / tau)
        blockEndGainDb += (desired - blockEndGainDb) * k
    }

    private fun kWeight(ch: Int, x: Double): Double {
        val y = shelf.b0 * x + shelf.b1 * shelfX1[ch] + shelf.b2 * shelfX2[ch] - shelf.a1 * shelfY1[ch] - shelf.a2 * shelfY2[ch]
        shelfX2[ch] = shelfX1[ch]; shelfX1[ch] = x
        shelfY2[ch] = shelfY1[ch]; shelfY1[ch] = y
        val z = highPass.b0 * y + highPass.b1 * hpX1[ch] + highPass.b2 * hpX2[ch] - highPass.a1 * hpY1[ch] - highPass.a2 * hpY2[ch]
        hpX2[ch] = hpX1[ch]; hpX1[ch] = y
        hpY2[ch] = hpY1[ch]; hpY1[ch] = z
        return z
    }

    companion object {
        internal const val TARGET_LUFS = -14.0
        internal const val MIN_GAIN_DB = -12.0
        internal const val MAX_GAIN_DB = 6.0
        private const val ATTACK_SECONDS = 0.25
        private const val RELEASE_SECONDS = 1.2

        internal fun clampedGain(db: Double): Double {
            if (db.isNaN() || db.isInfinite()) return 0.0
            return db.coerceIn(MIN_GAIN_DB, MAX_GAIN_DB)
        }

        internal fun gainLinearForDb(db: Double): Float {
            if (db.isNaN() || db.isInfinite()) return 1f
            return Math.pow(10.0, db / 20.0).toFloat()
        }

        internal fun loudnessFromEnergies(energies: DoubleArray): Double? {
            var z = 0.0
            for (e in energies) z += e
            if (z <= 0.0) return null
            val l = -0.691 + 10.0 * log10(z)
            return if (l <= -70.0) null else l
        }

        internal fun meanEnergies(blocks: List<DoubleArray>): DoubleArray {
            if (blocks.isEmpty()) return DoubleArray(0)
            val out = DoubleArray(blocks[0].size)
            for (b in blocks) for (i in out.indices) out[i] += b[i]
            for (i in out.indices) out[i] /= blocks.size
            return out
        }

        internal fun windowLoudness(blocks: List<DoubleArray>, blockCount: Int): Double? {
            if (blocks.isEmpty()) return null
            return loudnessFromEnergies(meanEnergies(blocks.takeLast(blockCount)))
        }

        internal fun integratedLoudness(blocks: List<DoubleArray>): Double? {
            if (blocks.isEmpty()) return null
            val absGated = blocks.mapNotNull { b -> loudnessFromEnergies(b)?.let { b to it } }
            if (absGated.isEmpty()) return null
            val ungated = loudnessFromEnergies(meanEnergies(absGated.map { it.first })) ?: return null
            val relativeThreshold = ungated - 10.0
            val gated = absGated.filter { it.second > relativeThreshold }
            if (gated.isEmpty()) return null
            return loudnessFromEnergies(meanEnergies(gated.map { it.first }))
        }

        // BS.1770 K-weighting. Exact spec coefficients at 48 kHz; RBJ
        // biquads (f0/Q from the spec) at other sample rates.
        internal fun shelfCoefficients(sampleRate: Int): Biquad =
            if (sampleRate == 48000) {
                Biquad(1.53512485958697, -2.69169618940638, 1.19839281085285, -1.69065929318241, 0.73248077421585)
            } else {
                rbjHighShelf(1681.9748635372, 3.999843853973347, 0.70717523675546, sampleRate.toDouble())
            }

        internal fun highPassCoefficients(sampleRate: Int): Biquad =
            if (sampleRate == 48000) {
                Biquad(1.0, -2.0, 1.0, -1.99004745483398, 0.99007225036621)
            } else {
                rbjHighPass(38.13547087602444, 0.5003270373238773, sampleRate.toDouble())
            }

        private fun rbjHighShelf(f0: Double, gainDb: Double, q: Double, fs: Double): Biquad {
            val a = Math.pow(10.0, gainDb / 40.0)
            val w = 2.0 * PI * f0 / fs
            val cosW = cos(w)
            val alpha = sin(w) / (2.0 * q)
            val sq = 2.0 * sqrt(a) * alpha
            val b0 = a * ((a + 1.0) + (a - 1.0) * cosW + sq)
            val b1 = -2.0 * a * ((a - 1.0) + (a + 1.0) * cosW)
            val b2 = a * ((a + 1.0) + (a - 1.0) * cosW - sq)
            val a0 = (a + 1.0) - (a - 1.0) * cosW + sq
            val a1 = 2.0 * ((a - 1.0) - (a + 1.0) * cosW)
            val a2 = (a + 1.0) - (a - 1.0) * cosW - sq
            return Biquad(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0)
        }

        private fun rbjHighPass(f0: Double, q: Double, fs: Double): Biquad {
            val w = 2.0 * PI * f0 / fs
            val cosW = cos(w)
            val alpha = sin(w) / (2.0 * q)
            val b0 = (1.0 + cosW) / 2.0
            val b1 = -(1.0 + cosW)
            val b2 = (1.0 + cosW) / 2.0
            val a0 = 1.0 + alpha
            val a1 = -2.0 * cosW
            val a2 = 1.0 - alpha
            return Biquad(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0)
        }
    }
}

private fun Float.roundToIntClamped(): Short {
    val v = this.roundToInt()
    return v.coerceIn(-32768, 32767).toShort()
}
