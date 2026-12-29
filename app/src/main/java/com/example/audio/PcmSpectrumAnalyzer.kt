package com.example.audio

import android.os.SystemClock
import com.example.model.AudioTrackItem
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

enum class VisualizerSignalSource(val displayLabel: String) {
    IDLE("STANDBY"),
    LIVE_PCM_FFT("LIVE SONG FFT"),
    HARDWARE_FFT("HW AUDIO FFT"),
    STREAM_APPROXIMATION("STREAM APPROX")
}

data class PcmAnalysisSnapshot(
    val bands20: FloatArray = FloatArray(PcmSpectrumAnalyzer.NUM_SPECTRUM_BANDS),
    val bands10: FloatArray = FloatArray(PcmSpectrumAnalyzer.NUM_EQ_BANDS),
    val rmsLevel: Float = 0f,
    val peakLevel: Float = 0f,
    val timestampMs: Long = 0L
) {
    fun isFresh(nowMs: Long, maxAgeMs: Long = 450L): Boolean {
        return timestampMs > 0L && (nowMs - timestampMs) in 0L..maxAgeMs
    }
}

/**
 * Real-time 1024-point Hann-windowed Cooley-Tukey Radix-2 FFT spectrum & dynamics analyzer.
 *
 * Consumes live decoded PCM buffers directly from WAV/AIFF/FLAC/MediaCodec playback threads
 * (no microphone / RECORD_AUDIO permission required) and extracts:
 * - 20 logarithmic frequency bands (32 Hz .. 18 kHz) mapped in dBFS for song-accurate visualizers
 * - 10 ISO equalizer bands (31 Hz .. 16 kHz) for the 10-band EQ visualizer
 * - RMS loudness and true peak dynamics so quiet intros, vocals, bass drops, and cymbals differ on every song.
 */
class PcmSpectrumAnalyzer(
    private val clockProvider: () -> Long = { SystemClock.elapsedRealtime() }
) {

    companion object {
        const val FFT_SIZE = 1024
        const val NUM_SPECTRUM_BANDS = 20
        const val NUM_EQ_BANDS = 10

        // Exact lower/upper Hz bounds for the 20 log-spaced spectrum bars
        private val BAND20_EDGES_HZ: FloatArray = FloatArray(NUM_SPECTRUM_BANDS + 1) { i ->
            (32.0 * (18000.0 / 32.0).pow(i.toDouble() / NUM_SPECTRUM_BANDS)).toFloat()
        }

        // Exact octave Hz bounds aligned with the 10 Graphic EQ bands (31Hz .. 16kHz)
        private val BAND10_LOW_HZ = floatArrayOf(22f, 44f, 88f, 177f, 355f, 710f, 1420f, 2840f, 5680f, 11360f)
        private val BAND10_HIGH_HZ = floatArrayOf(44f, 88f, 177f, 355f, 710f, 1420f, 2840f, 5680f, 11360f, 20000f)

        private const val DB_FLOOR = -56f
        private const val DB_CEIL = -2f
    }

    private val lock = Any()

    // Rolling circular mono sample history so short MediaCodec/FLAC chunks still yield full 1024-pt resolution
    private val ringBuffer = FloatArray(FFT_SIZE)
    private var ringWritePos = 0

    // Precomputed LUTs (zero allocations during streaming playback)
    private val hannWindow = FloatArray(FFT_SIZE) { i ->
        (0.5 * (1.0 - cos(2.0 * PI * i / (FFT_SIZE - 1)))).toFloat()
    }
    private val bitRev = IntArray(FFT_SIZE).also { table ->
        val bits = 10 // log2(1024)
        for (i in 0 until FFT_SIZE) {
            var rev = 0
            var x = i
            for (b in 0 until bits) {
                rev = (rev shl 1) or (x and 1)
                x = x ushr 1
            }
            table[i] = rev
        }
    }
    private val cosTable = FloatArray(FFT_SIZE / 2) { k -> cos(-2.0 * PI * k / FFT_SIZE).toFloat() }
    private val sinTable = FloatArray(FFT_SIZE / 2) { k -> sin(-2.0 * PI * k / FFT_SIZE).toFloat() }

    private val fftRe = FloatArray(FFT_SIZE)
    private val fftIm = FloatArray(FFT_SIZE)
    private val binMag = FloatArray(FFT_SIZE / 2)

    private val monoScratch = FloatArray(FFT_SIZE * 2)

    @Volatile
    private var latestSnapshot = PcmAnalysisSnapshot()

    fun currentSnapshot(): PcmAnalysisSnapshot = latestSnapshot

    fun reset() {
        synchronized(lock) {
            ringBuffer.fill(0f)
            ringWritePos = 0
            latestSnapshot = PcmAnalysisSnapshot()
        }
    }

    /**
     * Ingests a chunk of raw decoded PCM bytes at the source sample rate and depth.
     */
    fun analyzePcmBytes(
        bytes: ByteArray,
        length: Int,
        sampleRateHz: Int,
        channelCount: Int,
        bitsPerSample: Int,
        isFloat: Boolean,
        isBigEndian: Boolean
    ): PcmAnalysisSnapshot {
        if (length <= 0 || channelCount <= 0 || sampleRateHz <= 0) return latestSnapshot
        val bps = (bitsPerSample / 8).coerceIn(1, 4)
        val frameBytes = bps * channelCount
        val totalFrames = length / frameBytes
        if (totalFrames <= 0) return latestSnapshot

        // Downsample hi-res rates (> 64 kHz, e.g. 96/192 kHz) by integer stride so FFT bins retain ~44-48 Hz bass precision
        val stride = (sampleRateHz / 48000).coerceAtLeast(1)
        val effectiveSampleRate = sampleRateHz / stride
        val maxSamplesOut = monoScratch.size
        var outCount = 0

        // Advance near the tail if chunk is much larger than our FFT window so analysis matches freshest audio
        val maxInputFramesToScan = maxSamplesOut * stride
        val startFrame = (totalFrames - maxInputFramesToScan).coerceAtLeast(0)

        var frame = startFrame
        while (frame < totalFrames && outCount < maxSamplesOut) {
            var monoSum = 0f
            val baseOffset = frame * frameBytes
            for (ch in 0 until channelCount) {
                monoSum += readSampleNormalized(
                    buf = bytes,
                    offset = baseOffset + ch * bps,
                    bitsPerSample = bitsPerSample,
                    isFloat = isFloat,
                    isBigEndian = isBigEndian
                )
            }
            monoScratch[outCount++] = monoSum / channelCount
            frame += stride
        }

        return processMonoSamplesLocked(monoScratch, outCount, effectiveSampleRate)
    }

    /**
     * Ingests interleaved normalized float samples in [-1.0f, 1.0f].
     */
    fun analyzeFloatSamples(
        samples: FloatArray,
        frameCount: Int,
        sampleRateHz: Int,
        channelCount: Int
    ): PcmAnalysisSnapshot {
        if (frameCount <= 0 || channelCount <= 0 || sampleRateHz <= 0) return latestSnapshot
        val stride = (sampleRateHz / 48000).coerceAtLeast(1)
        val effectiveSampleRate = sampleRateHz / stride
        val maxSamplesOut = monoScratch.size
        var outCount = 0
        val startFrame = (frameCount - maxSamplesOut * stride).coerceAtLeast(0)

        var frame = startFrame
        while (frame < frameCount && outCount < maxSamplesOut) {
            var monoSum = 0f
            val base = frame * channelCount
            for (ch in 0 until channelCount) {
                val idx = base + ch
                if (idx < samples.size) {
                    val v = samples[idx]
                    monoSum += if (v.isFinite()) v.coerceIn(-1f, 1f) else 0f
                }
            }
            monoScratch[outCount++] = monoSum / channelCount
            frame += stride
        }

        return processMonoSamplesLocked(monoScratch, outCount, effectiveSampleRate)
    }

    private fun processMonoSamplesLocked(
        monoSamples: FloatArray,
        sampleCount: Int,
        effectiveSampleRateHz: Int
    ): PcmAnalysisSnapshot {
        if (sampleCount <= 0) return latestSnapshot
        synchronized(lock) {
            var chunkPeak = 0f
            var sumSq = 0.0
            for (i in 0 until sampleCount) {
                val s = monoSamples[i]
                val a = abs(s)
                if (a > chunkPeak) chunkPeak = a
                sumSq += (s * s).toDouble()
                ringBuffer[ringWritePos] = s
                ringWritePos = (ringWritePos + 1) and (FFT_SIZE - 1)
            }
            val chunkRms = sqrt(sumSq / sampleCount).toFloat().coerceIn(0f, 1f)

            // Check full ring window RMS too so fading out audio smoothly decays while true digital silence reads 0
            var winSq = 0.0
            var readIdx = ringWritePos
            for (i in 0 until FFT_SIZE) {
                val s = ringBuffer[readIdx]
                winSq += (s * s).toDouble()
                val reIdx = bitRev[i]
                fftRe[reIdx] = s * hannWindow[i]
                fftIm[reIdx] = 0f
                readIdx = (readIdx + 1) and (FFT_SIZE - 1)
            }
            val winRms = sqrt(winSq / FFT_SIZE).toFloat().coerceIn(0f, 1f)

            val out20 = FloatArray(NUM_SPECTRUM_BANDS)
            val out10 = FloatArray(NUM_EQ_BANDS)

            if (winRms < 1e-4f && chunkPeak < 2e-4f) {
                val quietSnap = PcmAnalysisSnapshot(
                    bands20 = out20,
                    bands10 = out10,
                    rmsLevel = 0f,
                    peakLevel = 0f,
                    timestampMs = clockProvider()
                )
                latestSnapshot = quietSnap
                return quietSnap
            }

            // In-place Radix-2 Cooley-Tukey FFT
            var size = 2
            while (size <= FFT_SIZE) {
                val halfSize = size ushr 1
                val step = FFT_SIZE / size
                var i = 0
                while (i < FFT_SIZE) {
                    var tableIdx = 0
                    for (j in 0 until halfSize) {
                        val k = i + j
                        val l = k + halfSize
                        val c = cosTable[tableIdx]
                        val s = sinTable[tableIdx]
                        val lRe = fftRe[l]
                        val lIm = fftIm[l]
                        val tRe = lRe * c - lIm * s
                        val tIm = lRe * s + lIm * c
                        fftRe[l] = fftRe[k] - tRe
                        fftIm[l] = fftIm[k] - tIm
                        fftRe[k] += tRe
                        fftIm[k] += tIm
                        tableIdx += step
                    }
                    i += size
                }
                size = size shl 1
            }

            // Single-sided normalized magnitude spectrum (compensated 2x for single-sided + ~2x for Hann coherent gain)
            val magScale = 3.8f / FFT_SIZE
            val nyquistBins = FFT_SIZE / 2
            binMag[0] = 0f // Exclude DC bin
            for (k in 1 until nyquistBins) {
                binMag[k] = hypot(fftRe[k], fftIm[k]) * magScale
            }

            val hzPerBin = effectiveSampleRateHz.toFloat() / FFT_SIZE.toFloat()

            // Map FFT bins -> 20 log-spaced spectrum visualizer bars (dBFS scaled)
            for (b in 0 until NUM_SPECTRUM_BANDS) {
                val lowHz = BAND20_EDGES_HZ[b]
                val highHz = BAND20_EDGES_HZ[b + 1]
                val centerHz = sqrt((lowHz * highHz).toDouble()).toFloat()
                val level = computeBandLevelNormalized(lowHz, highHz, centerHz, hzPerBin, nyquistBins)
                out20[b] = level
            }

            // Map FFT bins -> 10 ISO EQ bands (31Hz .. 16kHz)
            for (b in 0 until NUM_EQ_BANDS) {
                val lowHz = BAND10_LOW_HZ[b]
                val highHz = BAND10_HIGH_HZ[b]
                val centerHz = sqrt((lowHz * highHz).toDouble()).toFloat()
                out10[b] = computeBandLevelNormalized(lowHz, highHz, centerHz, hzPerBin, nyquistBins)
            }

            val snap = PcmAnalysisSnapshot(
                bands20 = out20,
                bands10 = out10,
                rmsLevel = chunkRms,
                peakLevel = chunkPeak,
                timestampMs = clockProvider()
            )
            latestSnapshot = snap
            return snap
        }
    }

    private fun computeBandLevelNormalized(
        lowHz: Float,
        highHz: Float,
        centerHz: Float,
        hzPerBin: Float,
        nyquistBins: Int
    ): Float {
        if (hzPerBin <= 0f) return 0f
        val rawStartBin = (lowHz / hzPerBin).toInt()
        val rawEndBin = kotlin.math.ceil((highHz / hzPerBin).toDouble()).toInt()
        val startBin = rawStartBin.coerceIn(1, nyquistBins - 1)
        val endBin = rawEndBin.coerceIn(startBin, nyquistBins - 1)

        var maxMag = 0f
        var sumSq = 0.0
        var count = 0
        for (bin in startBin..endBin) {
            val m = binMag[bin]
            if (m > maxMag) maxMag = m
            sumSq += (m * m).toDouble()
            count++
        }
        val rmsMag = if (count > 0) sqrt(sumSq / count).toFloat() else 0f
        val mag = (maxMag * 0.65f + rmsMag * 0.35f)
        if (mag <= 1e-6f) return 0f

        // Perceptual pink-noise tilt compensation (+1.8 dB/octave above 250 Hz) so mids/highs stay vivid
        val octavesAboveBass = if (centerHz > 250f) (log10(centerHz / 250f) / log10(2.0f)) else 0f
        val db = 20f * log10(mag) + octavesAboveBass * 1.8f
        return ((db - DB_FLOOR) / (DB_CEIL - DB_FLOOR)).coerceIn(0f, 1f)
    }

    private fun readSampleNormalized(
        buf: ByteArray,
        offset: Int,
        bitsPerSample: Int,
        isFloat: Boolean,
        isBigEndian: Boolean
    ): Float {
        if (offset < 0) return 0f
        if (isFloat && bitsPerSample == 32 && offset + 3 < buf.size) {
            val bits = if (isBigEndian) {
                ((buf[offset].toInt() and 0xFF) shl 24) or
                    ((buf[offset + 1].toInt() and 0xFF) shl 16) or
                    ((buf[offset + 2].toInt() and 0xFF) shl 8) or
                    (buf[offset + 3].toInt() and 0xFF)
            } else {
                (buf[offset].toInt() and 0xFF) or
                    ((buf[offset + 1].toInt() and 0xFF) shl 8) or
                    ((buf[offset + 2].toInt() and 0xFF) shl 16) or
                    ((buf[offset + 3].toInt() and 0xFF) shl 24)
            }
            val f = Float.fromBits(bits)
            return if (f.isFinite()) f.coerceIn(-1f, 1f) else 0f
        }
        return when (bitsPerSample) {
            8 -> if (offset < buf.size) ((buf[offset].toInt() and 0xFF) - 128) / 128f else 0f
            16 -> if (offset + 1 < buf.size) {
                val s = if (isBigEndian) {
                    (buf[offset].toInt() shl 8) or (buf[offset + 1].toInt() and 0xFF)
                } else {
                    (buf[offset + 1].toInt() shl 8) or (buf[offset].toInt() and 0xFF)
                }
                s / 32768f
            } else 0f
            24 -> if (offset + 2 < buf.size) {
                val s24 = if (isBigEndian) {
                    (buf[offset].toInt() shl 16) or
                        ((buf[offset + 1].toInt() and 0xFF) shl 8) or
                        (buf[offset + 2].toInt() and 0xFF)
                } else {
                    (buf[offset + 2].toInt() shl 16) or
                        ((buf[offset + 1].toInt() and 0xFF) shl 8) or
                        (buf[offset].toInt() and 0xFF)
                }
                s24 / 8388608f
            } else 0f
            32 -> if (offset + 3 < buf.size) {
                val s32 = if (isBigEndian) {
                    ((buf[offset].toInt() and 0xFF) shl 24) or
                        ((buf[offset + 1].toInt() and 0xFF) shl 16) or
                        ((buf[offset + 2].toInt() and 0xFF) shl 8) or
                        (buf[offset + 3].toInt() and 0xFF)
                } else {
                    (buf[offset].toInt() and 0xFF) or
                        ((buf[offset + 1].toInt() and 0xFF) shl 8) or
                        ((buf[offset + 2].toInt() and 0xFF) shl 16) or
                        ((buf[offset + 3].toInt() and 0xFF) shl 24)
                }
                (s32 / 2147483648.0).toFloat()
            } else 0f
            else -> 0f
        }
    }
}

/**
 * Spectral and rhythmic approximation profile derived from an Internet Radio stream's genre,
 * Shoutcast/Icecast station title, live ICY song title, and stream bitrate.
 */
data class RadioStreamProfile(
    val bpm: Float,
    val subBassWeight: Float,
    val lowMidWeight: Float,
    val midWeight: Float,
    val presenceWeight: Float,
    val airWeight: Float,
    val transientSharpness: Float,
    val seedPhase: Float
)

data class RadioApproximationSample(
    val bands20: FloatArray,
    val bands10: FloatArray
)

/**
 * Generates non-repetitive, genre- and song-seeded dynamic spectrum & ballistic approximations
 * for Shoutcast/Icecast radio streams where Android MediaPlayer does not expose decoded PCM bytes.
 */
object RadioStreamApproximator {

    fun buildProfile(track: AudioTrackItem?, icyTitle: String?): RadioStreamProfile {
        val descriptor = buildString {
            append(track?.streamGenre.orEmpty())
            append(' ')
            append(track?.title.orEmpty())
            append(' ')
            append(icyTitle.orEmpty())
        }.lowercase()

        val songHash = ((icyTitle ?: track?.title ?: "AudioNexus").hashCode().toLong() and 0xFFFFL)
        val hashNorm = (songHash % 1000L) / 1000f // 0.0 .. 0.999
        val bitrate = track?.bitrateBps ?: 128_000
        val airCap = when {
            bitrate in 1..64_000 -> 0.62f
            bitrate in 64_001..112_000 -> 0.80f
            else -> 1.0f
        }

        val base = when {
            descriptor.contains("techno") || descriptor.contains("edm") ||
                descriptor.contains("dance") || descriptor.contains("trance") ||
                descriptor.contains("house") || descriptor.contains("synth") ||
                descriptor.contains("club") -> RadioStreamProfile(
                bpm = 124f + hashNorm * 12f,
                subBassWeight = 1.08f,
                lowMidWeight = 0.82f,
                midWeight = 0.72f,
                presenceWeight = 0.96f,
                airWeight = 0.92f * airCap,
                transientSharpness = 1.0f,
                seedPhase = hashNorm * 6.283f
            )
            descriptor.contains("hip") || descriptor.contains("rap") ||
                descriptor.contains("trap") || descriptor.contains("bass") ||
                descriptor.contains("dub") -> RadioStreamProfile(
                bpm = 88f + hashNorm * 14f,
                subBassWeight = 1.15f,
                lowMidWeight = 0.88f,
                midWeight = 0.68f,
                presenceWeight = 0.92f,
                airWeight = 0.78f * airCap,
                transientSharpness = 0.96f,
                seedPhase = hashNorm * 6.283f
            )
            descriptor.contains("rock") || descriptor.contains("metal") ||
                descriptor.contains("punk") || descriptor.contains("indie") ||
                descriptor.contains("alt") -> RadioStreamProfile(
                bpm = 112f + hashNorm * 22f,
                subBassWeight = 0.88f,
                lowMidWeight = 0.98f,
                midWeight = 0.96f,
                presenceWeight = 1.04f,
                airWeight = 0.86f * airCap,
                transientSharpness = 0.92f,
                seedPhase = hashNorm * 6.283f
            )
            descriptor.contains("chill") || descriptor.contains("lounge") ||
                descriptor.contains("ambient") || descriptor.contains("jazz") ||
                descriptor.contains("classical") || descriptor.contains("acoustic") -> RadioStreamProfile(
                bpm = 74f + hashNorm * 18f,
                subBassWeight = 0.68f,
                lowMidWeight = 0.86f,
                midWeight = 0.92f,
                presenceWeight = 0.72f,
                airWeight = 0.68f * airCap,
                transientSharpness = 0.55f,
                seedPhase = hashNorm * 6.283f
            )
            else -> RadioStreamProfile(
                bpm = 104f + hashNorm * 20f,
                subBassWeight = 0.94f,
                lowMidWeight = 0.88f,
                midWeight = 0.84f,
                presenceWeight = 0.90f,
                airWeight = 0.82f * airCap,
                transientSharpness = 0.84f,
                seedPhase = hashNorm * 6.283f
            )
        }
        return base
    }

    /**
     * Evaluates instantaneous approximated 20-band + 5-band spectrum levels at [animClockSec].
     * Combines multi-bar musical phrasing swells (quiet breakdown vs full drop) with beat transients.
     */
    fun sampleRawSpectrumTargets(
        profile: RadioStreamProfile,
        animClockSec: Double
    ): RadioApproximationSample {
        val beatsPerSec = profile.bpm / 60.0
        val beatPos = animClockSec * beatsPerSec + profile.seedPhase
        val beatFrac = (beatPos - kotlin.math.floor(beatPos)).toFloat()
        val eighthFrac = ((beatPos * 2.0) - kotlin.math.floor(beatPos * 2.0)).toFloat()

        // Macro phrasing over ~8-16 bars so streams breathe naturally between quiet breaks and choruses
        val macroSwell = (
            0.64 +
                0.24 * sin(beatPos * 0.19 + profile.seedPhase) +
                0.12 * cos(beatPos * 0.071 - profile.seedPhase * 0.5)
            ).toFloat().coerceIn(0.28f, 1.0f)

        // Shaped percussive transient pulses (kick on 1/2/3/4, snare/clap accents on beats 2 & 4)
        val kickGate = ((1f - beatFrac).coerceIn(0f, 1f)).pow(2.4f + profile.transientSharpness * 2.0f)
        val beatInBar = (kotlin.math.floor(beatPos).toInt() and 3)
        val isBackbeat = beatInBar == 1 || beatInBar == 3
        val snareGate = if (isBackbeat) {
            ((1f - beatFrac).coerceIn(0f, 1f)).pow(3.2f)
        } else {
            ((1f - eighthFrac).coerceIn(0f, 1f)).pow(5.0f) * 0.35f
        }
        val hatGate = ((1f - eighthFrac).coerceIn(0f, 1f)).pow(2.8f)

        val bands20 = FloatArray(PcmSpectrumAnalyzer.NUM_SPECTRUM_BANDS)
        for (i in 0 until PcmSpectrumAnalyzer.NUM_SPECTRUM_BANDS) {
            val harmonicRipple = (
                0.5f + 0.5f * sin(beatPos * (0.85 + i * 0.27) + profile.seedPhase * (i + 1))
                ).toFloat()
            val bandEnergy = when {
                i < 3 -> { // Sub-bass ~40-100Hz
                    (kickGate * 0.72f + harmonicRipple * 0.28f) * profile.subBassWeight * macroSwell
                }
                i < 7 -> { // Low-mid ~120-500Hz
                    (kickGate * 0.38f + harmonicRipple * 0.54f + 0.12f) * profile.lowMidWeight * macroSwell
                }
                i < 12 -> { // Mid ~500Hz-2kHz
                    (snareGate * 0.36f + harmonicRipple * 0.56f + 0.14f) * profile.midWeight * (0.45f + 0.55f * macroSwell)
                }
                i < 17 -> { // High-Presence ~2-8kHz
                    (snareGate * 0.62f + hatGate * 0.28f + harmonicRipple * 0.20f) * profile.presenceWeight * macroSwell
                }
                else -> { // Air ~8-16kHz
                    (hatGate * 0.66f + snareGate * 0.22f + harmonicRipple * 0.18f) * profile.airWeight * macroSwell
                }
            }
            bands20[i] = bandEnergy.coerceIn(0.05f, 0.98f)
        }

        val bands10 = FloatArray(PcmSpectrumAnalyzer.NUM_EQ_BANDS)
        for (i in 0 until PcmSpectrumAnalyzer.NUM_EQ_BANDS) {
            val a = bands20[i * 2]
            val b = bands20[i * 2 + 1]
            bands10[i] = ((a + b) * 0.5f).coerceIn(0f, 1f)
        }

        return RadioApproximationSample(bands20 = bands20, bands10 = bands10)
    }
}
