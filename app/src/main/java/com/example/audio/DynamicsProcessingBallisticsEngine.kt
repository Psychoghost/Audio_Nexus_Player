package com.example.audio

import android.media.audiofx.DynamicsProcessing
import android.util.Log
import com.example.model.EqualizerState

/**
 * Configuration definition for each of the 10 Graphic EQ & DynamicsProcessing Post-EQ bands
 * (31 Hz .. 16 kHz).
 */
data class EqBandSpec(
    val index: Int,
    val label: String,
    val shortLabel: String,
    val centerFreqHz: Int,
    val cutoffFreqHz: Float
)

/**
 * Live per-band telemetry for the 10-band EQ & live song spectrum visualizer.
 */
data class DynamicEqBandTelemetry(
    val index: Int,
    val label: String,
    val shortLabel: String,
    val centerFreqHz: Int,
    val cutoffFreqHz: Float,
    val eqGainDb: Float,
    val liveEnergy: Float,
    val peakEnergy: Float
)

/**
 * Full 10-band EQ visualizer & audioSessionId lifecycle snapshot.
 */
data class DynamicEqVisualizerSnapshot(
    val bands: List<DynamicEqBandTelemetry>,
    val isHardwareAttached: Boolean = false,
    val attachedAudioSessionId: Int = 0,
    val isProcessingActive: Boolean = false,
    val signalSource: VisualizerSignalSource = VisualizerSignalSource.IDLE
) {
    val signalSourceLabel: String
        get() = signalSource.displayLabel
}

/**
 * Per-band smoothing state for the 10-band EQ spectrum visualizer (Version 1 ballistics:
 * instant upward attack + 2.6f/sec linear decay + 0.5f/sec floating peak decay).
 */
class DynamicBallisticsState {
    val smoothedEnergy = FloatArray(BAND_COUNT)
    val peakEnergy = FloatArray(BAND_COUNT)

    fun reset() {
        smoothedEnergy.fill(0f)
        peakEnergy.fill(0f)
    }

    companion object {
        const val BAND_COUNT = 10
    }
}

/**
 * Pure DSP band layout & 10-band visualizer stepper aligned with [EqualizerState.CENTER_FREQUENCIES_HZ].
 */
object DynamicsProcessingBallisticsEngine {

    const val BAND_COUNT = 10

    val BAND_SPECS: List<EqBandSpec> = listOf(
        EqBandSpec(0, "31 Hz", "31", 31, 44f),
        EqBandSpec(1, "62 Hz", "62", 62, 88f),
        EqBandSpec(2, "125 Hz", "125", 125, 177f),
        EqBandSpec(3, "250 Hz", "250", 250, 355f),
        EqBandSpec(4, "500 Hz", "500", 500, 710f),
        EqBandSpec(5, "1 kHz", "1k", 1000, 1420f),
        EqBandSpec(6, "2 kHz", "2k", 2000, 2840f),
        EqBandSpec(7, "4 kHz", "4k", 4000, 5680f),
        EqBandSpec(8, "8 kHz", "8k", 8000, 11360f),
        EqBandSpec(9, "16 kHz", "16k", 16000, 20000f)
    )

    fun computeBandTotalGainDb(bandSpec: EqBandSpec, eqState: EqualizerState): Float {
        val rawGain = eqState.bands.getOrElse(bandSpec.index) { 0f }
        val bassBoostBonusDb = when (bandSpec.index) {
            0 -> (eqState.bassBoostStrength.coerceIn(0, 100) / 100f) * 3.5f
            1 -> (eqState.bassBoostStrength.coerceIn(0, 100) / 100f) * 2.5f
            else -> 0f
        }
        return (rawGain + eqState.preampDb + bassBoostBonusDb).coerceIn(-12f, 12f)
    }

    /**
     * Collapses 20 spectrum bars into the 10 ISO EQ bands (31 Hz .. 16 kHz).
     */
    fun aggregate20BandsTo10(visualizerBands: List<Float>): FloatArray {
        val result = FloatArray(BAND_COUNT)
        if (visualizerBands.isEmpty()) return result
        for (bandIdx in 0 until BAND_COUNT) {
            val a = visualizerBands.getOrElse(bandIdx * 2) { 0f }.coerceIn(0f, 1f)
            val b = visualizerBands.getOrElse(bandIdx * 2 + 1) { a }.coerceIn(0f, 1f)
            result[bandIdx] = ((maxOf(a, b) * 0.65f) + ((a + b) * 0.5f * 0.35f)).coerceIn(0f, 1f)
        }
        return result
    }

    fun idleSnapshot(
        eqState: EqualizerState,
        isHardwareAttached: Boolean = false,
        attachedAudioSessionId: Int = 0,
        isBitPerfect: Boolean = false,
        signalSource: VisualizerSignalSource = VisualizerSignalSource.IDLE
    ): DynamicEqVisualizerSnapshot {
        val bands = BAND_SPECS.map { spec ->
            DynamicEqBandTelemetry(
                index = spec.index,
                label = spec.label,
                shortLabel = spec.shortLabel,
                centerFreqHz = spec.centerFreqHz,
                cutoffFreqHz = spec.cutoffFreqHz,
                eqGainDb = computeBandTotalGainDb(spec, eqState),
                liveEnergy = 0f,
                peakEnergy = 0f
            )
        }
        return DynamicEqVisualizerSnapshot(
            bands = bands,
            isHardwareAttached = isHardwareAttached,
            attachedAudioSessionId = attachedAudioSessionId,
            isProcessingActive = eqState.isEnabled && !isBitPerfect,
            signalSource = signalSource
        )
    }

    /**
     * Advances the 10-band EQ live spectrum visualizer by one frame ([dtSec]).
     */
    fun stepVisualizerFrame(
        state: DynamicBallisticsState,
        bandEnergies10: FloatArray,
        eqState: EqualizerState,
        dtSec: Float,
        isPlaying: Boolean,
        isHardwareAttached: Boolean = false,
        attachedAudioSessionId: Int = 0,
        isBitPerfect: Boolean = false,
        signalSource: VisualizerSignalSource = VisualizerSignalSource.IDLE
    ): DynamicEqVisualizerSnapshot {
        val dt = dtSec.coerceIn(0.004f, 0.05f)
        val processingActive = isPlaying && eqState.isEnabled && !isBitPerfect
        val telemetryList = ArrayList<DynamicEqBandTelemetry>(BAND_COUNT)

        for (i in 0 until BAND_COUNT) {
            val spec = BAND_SPECS[i]
            val targetEnergy = if (isPlaying) bandEnergies10.getOrElse(i) { 0f }.coerceIn(0f, 1f) else 0f
            val prev = state.smoothedEnergy[i]
            val next = if (targetEnergy > prev) {
                targetEnergy
            } else {
                (prev - (2.6f * dt)).coerceAtLeast(0f)
            }
            state.smoothedEnergy[i] = next

            val prevPeak = state.peakEnergy[i]
            val nextPeak = if (next >= prevPeak) next else (prevPeak - (0.5f * dt)).coerceAtLeast(next)
            state.peakEnergy[i] = nextPeak

            telemetryList.add(
                DynamicEqBandTelemetry(
                    index = spec.index,
                    label = spec.label,
                    shortLabel = spec.shortLabel,
                    centerFreqHz = spec.centerFreqHz,
                    cutoffFreqHz = spec.cutoffFreqHz,
                    eqGainDb = computeBandTotalGainDb(spec, eqState),
                    liveEnergy = next,
                    peakEnergy = nextPeak
                )
            )
        }

        return DynamicEqVisualizerSnapshot(
            bands = telemetryList,
            isHardwareAttached = isHardwareAttached,
            attachedAudioSessionId = attachedAudioSessionId,
            isProcessingActive = processingActive,
            signalSource = if (isPlaying) signalSource else VisualizerSignalSource.IDLE
        )
    }
}

/**
 * Safe lifecycle manager binding Android's hardware [DynamicsProcessing] 10-band Post-EQ
 * effect directly to an AudioTrack / MediaPlayer [audioSessionId], giving real 10-band hardware
 * equalization aligned with [EqualizerState.CENTER_FREQUENCIES_HZ].
 */
class DynamicsProcessingController {

    companion object {
        private const val TAG = "DynamicsProcessingCtrl"
        private const val PRIORITY = 1000
    }

    private val lock = Any()
    private var effect: DynamicsProcessing? = null
    private var attachedSessionId: Int = 0
    private var attachedChannelCount: Int = 2

    val isAttached: Boolean
        get() = synchronized(lock) { effect != null && attachedSessionId > 0 }

    val currentSessionId: Int
        get() = synchronized(lock) { attachedSessionId }

    fun attachToSession(
        audioSessionId: Int,
        channelCount: Int,
        eqState: EqualizerState,
        isBitPerfect: Boolean
    ): Boolean {
        synchronized(lock) {
            if (audioSessionId <= 0) {
                releaseInternalLocked()
                return false
            }
            val safeChannels = channelCount.coerceIn(1, 2)
            releaseInternalLocked()

            return try {
                val config = buildDynamicsConfig(
                    channelCount = safeChannels,
                    eqState = eqState
                )
                val dp = DynamicsProcessing(PRIORITY, audioSessionId, config)
                dp.enabled = eqState.isEnabled && !isBitPerfect
                effect = dp
                attachedSessionId = audioSessionId
                attachedChannelCount = safeChannels
                Log.d(
                    TAG,
                    "Attached 10-band DynamicsProcessing Post-EQ (session=$audioSessionId, ch=$safeChannels, enabled=${dp.enabled})"
                )
                true
            } catch (t: Throwable) {
                Log.w(TAG, "Hardware 10-band DynamicsProcessing unavailable on session=$audioSessionId: ${t.message}")
                effect = null
                attachedSessionId = 0
                false
            }
        }
    }

    fun applyEqConfig(eqState: EqualizerState, isBitPerfect: Boolean) {
        synchronized(lock) {
            val dp = effect ?: return
            try {
                val shouldEnable = eqState.isEnabled && !isBitPerfect
                if (dp.enabled != shouldEnable) {
                    dp.enabled = shouldEnable
                }
                for (spec in DynamicsProcessingBallisticsEngine.BAND_SPECS) {
                    val gainDb = DynamicsProcessingBallisticsEngine.computeBandTotalGainDb(spec, eqState)
                    dp.setPostEqBandAllChannelsTo(
                        spec.index,
                        DynamicsProcessing.EqBand(true, spec.cutoffFreqHz, gainDb)
                    )
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Failed applying 10-band DynamicsProcessing EQ parameters: ${t.message}")
            }
        }
    }

    fun detachAndRelease() {
        synchronized(lock) {
            releaseInternalLocked()
        }
    }

    private fun releaseInternalLocked() {
        val current = effect
        effect = null
        attachedSessionId = 0
        if (current != null) {
            try {
                current.enabled = false
            } catch (_: Throwable) {}
            try {
                current.release()
            } catch (_: Throwable) {}
        }
    }

    internal fun buildDynamicsConfig(
        channelCount: Int,
        eqState: EqualizerState
    ): DynamicsProcessing.Config {
        val builder = DynamicsProcessing.Config.Builder(
            DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
            channelCount.coerceIn(1, 2),
            false, 0, // Pre-EQ disabled
            false, 0, // Multiband Compressor disabled
            true, DynamicsProcessingBallisticsEngine.BAND_COUNT, // 10-band Post-EQ
            false     // Limiter disabled
        )
        builder.setPreferredFrameDuration(10f)

        val postEq = DynamicsProcessing.Eq(true, true, DynamicsProcessingBallisticsEngine.BAND_COUNT)
        for (spec in DynamicsProcessingBallisticsEngine.BAND_SPECS) {
            val gainDb = DynamicsProcessingBallisticsEngine.computeBandTotalGainDb(spec, eqState)
            postEq.setBand(
                spec.index,
                DynamicsProcessing.EqBand(true, spec.cutoffFreqHz, gainDb)
            )
        }
        builder.setPostEqAllChannelsTo(postEq)
        return builder.build()
    }
}
