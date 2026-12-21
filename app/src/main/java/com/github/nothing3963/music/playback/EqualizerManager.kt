package com.github.nothing3963.music.playback

import android.content.Context
import android.media.audiofx.Equalizer
import com.github.nothing3963.music.constants.Settings
import com.github.nothing3963.music.utils.Prefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Built-in equalizer backed by the platform [Equalizer] audio effect,
 * attached to the player's audio session. The service (re)applies the
 * persisted state whenever the player audio session becomes available
 * (first READY / track transitions); the player UI drives [state]
 * through the setters here.
 */
object EqualizerManager {

    data class State(
        val enabled: Boolean = true,
        val preset: String = PRESET_FLAT,
        /** Band gains in millibels; sized to the device band count once known. */
        val bandsMb: List<Int> = emptyList()
    )

    data class BandInfo(val count: Int, val minMb: Int, val maxMb: Int, val centerFreqsHz: List<Float>)

    const val PRESET_FLAT = "FLAT"
    const val PRESET_POP = "POP"
    const val PRESET_ROCK = "ROCK"
    const val PRESET_JAZZ = "JAZZ"
    const val PRESET_CLASSICAL = "CLASSICAL"
    const val PRESET_CUSTOM = "CUSTOM"
    const val PRESET_SYSTEM = "SYSTEM"

    /** 5-band reference presets, gains in dB. */
    val PRESETS: Map<String, List<Int>> = linkedMapOf(
        PRESET_FLAT to listOf(0, 0, 0, 0, 0),
        PRESET_POP to listOf(-2, 3, 5, 2, -2),
        PRESET_ROCK to listOf(5, 3, -1, 3, 5),
        PRESET_JAZZ to listOf(4, 2, 1, -2, -3),
        PRESET_CLASSICAL to listOf(3, 2, -2, 2, 4)
    )

    val presetIds: List<String> = listOf(PRESET_FLAT, PRESET_POP, PRESET_ROCK, PRESET_JAZZ, PRESET_CLASSICAL, PRESET_SYSTEM)

    val state = MutableStateFlow(State())
    val bandInfo = MutableStateFlow<BandInfo?>(null)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var appContext: Context? = null
    private var equalizer: Equalizer? = null
    private var appliedSessionId = 0
    private var lastSessionId = 0

    /** Band levels actually applied to the effect (ramps move these smoothly). */
    private var appliedBands: List<Int> = emptyList()
    private var transitionJob: Job? = null

    suspend fun load(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        val enabled = Prefs.readAsync(ctx, Settings.EqualizerEnabled, true)
        val preset = Prefs.readAsync(ctx, Settings.EqualizerPreset, PRESET_FLAT)
        val bandsRaw = Prefs.readAsync(ctx, Settings.EqualizerBands, "")
        val bands = bandsRaw.split(',').mapNotNull { it.trim().toIntOrNull() }
        state.value = State(enabled = enabled, preset = preset, bandsMb = bands)
    }

    /**
     * Applies the current state to the effect on [sessionId]. No-op for
     * the unspecified session (0, player not started yet) and on devices
     * without an equalizer effect.
     */
    @Synchronized
    fun applyTo(sessionId: Int) {
        if (sessionId == 0) return
        lastSessionId = sessionId
        if (state.value.preset == PRESET_SYSTEM) {
            // System panel owns the session effect; keep band info for the
            // UI (creating once if needed) but do not hold our own instance.
            if (bandInfo.value == null) ensureEffect(sessionId)
            synchronized(this) {
                transitionJob?.cancel()
                transitionJob = null
                try {
                    equalizer?.release()
                } catch (e: Exception) {
                }
                equalizer = null
                appliedSessionId = 0
                appliedBands = emptyList()
            }
            return
        }
        val eq = ensureEffect(sessionId) ?: return
        val info = bandInfo.value ?: return
        if (state.value.bandsMb.size != info.count) {
            val source = state.value.bandsMb.ifEmpty { presetBandsMb(state.value.preset, info) }
            state.value = state.value.copy(bandsMb = remapBands(source, info.count, info.minMb, info.maxMb))
        }
        // Smooth transitions to avoid clicks/pops from abrupt gain jumps.
        // The effect itself stays enabled once created: toggling it off
        // reconfigures the audio path and clicks on many devices even at
        // flat gains, so "disabled" is simply flat (0 dB, transparent).
        if (state.value.enabled) {
            if (!eq.enabled) {
                applyLevelsImmediate(List(info.count) { 0 })
                try {
                    eq.enabled = true
                } catch (e: Exception) {
                    return
                }
            }
            scheduleTransitionTo(state.value.bandsMb)
        } else {
            scheduleTransitionTo(List(info.count) { 0 }, stepMb = 50)
        }
    }

    /** Immediately writes [bands] to the effect and records them as applied. */
    @Synchronized
    private fun applyLevelsImmediate(bands: List<Int>) {
        val eq = equalizer ?: return
        val info = bandInfo.value ?: return
        try {
            bands.forEachIndexed { band, mb ->
                eq.setBandLevel(band.toShort(), mb.coerceIn(info.minMb, info.maxMb).toShort())
            }
            appliedBands = bands
        } catch (e: Exception) {
            // Effect died with the output device; the service reapplies on READY.
        }
    }

    /**
     * Moves the applied band levels toward [target] at a limited slew
     * rate (1 dB per 20 ms), cancelling any previous transition.
     * [onDone] runs on the manager scope after the target is reached.
     */
    private fun scheduleTransitionTo(target: List<Int>, stepMb: Int = 100, onDone: (() -> Unit)? = null) {
        transitionJob?.cancel()
        transitionJob = scope.launch {
            try {
                while (true) {
                    val current = synchronized(this@EqualizerManager) { appliedBands }
                    if (current.size != target.size || current == target) break
                    val next = current.mapIndexed { i, cur ->
                        cur + (target[i] - cur).coerceIn(-stepMb, stepMb)
                    }
                    applyLevelsImmediate(next)
                    if (next == target) break
                    delay(20)
                }
                onDone?.invoke()
            } catch (e: CancellationException) {
                throw e
            }
        }
    }

    fun setEnabled(enabled: Boolean) {
        state.value = state.value.copy(enabled = enabled)
        applyTo(lastSessionId)
        persist()
    }

    fun selectPreset(preset: String) {
        val info = bandInfo.value
        // SYSTEM keeps the stored bands untouched; the system panel owns the session effect.
        val bands = if (preset == PRESET_SYSTEM || info == null) state.value.bandsMb else presetBandsMb(preset, info)
        state.value = state.value.copy(preset = preset, bandsMb = bands)
        applyTo(lastSessionId)
        persist()
    }

    fun setBand(band: Int, mb: Int) {
        val info = bandInfo.value ?: return
        val bands = state.value.bandsMb.toMutableList()
        if (band !in bands.indices) return
        bands[band] = mb.coerceIn(info.minMb, info.maxMb)
        state.value = state.value.copy(bandsMb = bands, preset = PRESET_CUSTOM)
        applyTo(lastSessionId)
    }

    fun persist() {
        val ctx = appContext ?: return
        val s = state.value
        scope.launch {
            Prefs.write(ctx, Settings.EqualizerEnabled, s.enabled)
            Prefs.write(ctx, Settings.EqualizerPreset, s.preset)
            Prefs.write(ctx, Settings.EqualizerBands, s.bandsMb.joinToString(","))
        }
    }

    @Synchronized
    private fun ensureEffect(sessionId: Int): Equalizer? {
        val existing = equalizer
        if (existing != null && appliedSessionId == sessionId) return existing
        try {
            existing?.release()
            val eq = Equalizer(0, sessionId)
            val count = eq.numberOfBands.toInt()
            if (count <= 0) {
                eq.release()
                return null
            }
            val range = eq.bandLevelRange
            val freqs = (0 until count).map { eq.getCenterFreq(it.toShort()) / 1000f }
            equalizer = eq
            appliedSessionId = sessionId
            appliedBands = List(count) { 0 }
            bandInfo.value = BandInfo(count, range[0].toInt(), range[1].toInt(), freqs)
            return eq
        } catch (e: Exception) {
            equalizer = null
            appliedSessionId = 0
            bandInfo.value = null
            return null
        }
    }

    internal fun presetBandsMb(preset: String, info: BandInfo): List<Int> {
        val sourceDb = PRESETS[preset] ?: PRESETS.getValue(PRESET_FLAT)
        return remapBands(sourceDb.map { it * 100 }, info.count, info.minMb, info.maxMb)
    }

    /** Linearly resamples [source] gains onto [count] bands, clamped to [minMb]..[maxMb]. */
    internal fun remapBands(source: List<Int>, count: Int, minMb: Int, maxMb: Int): List<Int> {
        if (count <= 0) return emptyList()
        if (source.isEmpty()) return List(count) { 0.coerceIn(minMb, maxMb) }
        if (source.size == count) return source.map { it.coerceIn(minMb, maxMb) }
        return (0 until count).map { i ->
            val pos = if (count == 1) 0f else i.toFloat() / (count - 1) * (source.size - 1)
            val lo = floor(pos).toInt()
            val hi = min(lo + 1, source.size - 1)
            val frac = pos - lo
            (source[lo] * (1f - frac) + source[hi] * frac).roundToInt().coerceIn(minMb, maxMb)
        }
    }
}
