package com.example.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin

/**
 * Real-time Polyphase Blackman-Windowed Sinc PCM Resampler for arbitrary sample-rate upsampling
 * (e.g. 44.1 kHz -> 96 kHz / 192 kHz) and anti-aliased downsampling (e.g. 192/384 kHz -> 48/44.1 kHz).
 *
 * Operates on interleaved multi-channel IEEE-754 float samples, maintains fractional phase and
 * per-channel rolling lookback history across chunks with zero boundary clicks, and uses
 * precomputed polyphase filter banks for low CPU overhead.
 */
class PcmResampler(
    val sourceSampleRateHz: Int,
    val targetSampleRateHz: Int,
    val channelCount: Int
) {
    private val safeSrcRate = sourceSampleRateHz.coerceAtLeast(8000)
    private val safeDstRate = targetSampleRateHz.coerceAtLeast(8000)
    private val channels = channelCount.coerceIn(1, 8)

    val isBypass: Boolean = safeSrcRate == safeDstRate
    private val ratioSrcPerDst: Double = safeSrcRate.toDouble() / safeDstRate.toDouble()

    // Scale number of taps inversely with downsampling ratio so steep downsamples (e.g. 384k -> 44.1k)
    // still have sharp anti-aliasing cutoff before target Nyquist.
    private val downscaleFactor: Double = min(1.0, safeDstRate.toDouble() / safeSrcRate.toDouble())
    private val halfTaps: Int = ((4.0 / downscaleFactor).toInt()).coerceIn(4, 16)
    private val totalTaps: Int = halfTaps * 2

    private val phaseBins = 256
    private val coeffBank: Array<FloatArray> = buildPolyphaseFilterBank()

    // Rolling tail buffer containing the previous (totalTaps - 1) input frames
    private val historyFrames: Int = totalTaps
    private var history: FloatArray = FloatArray(historyFrames * channels)
    private var workBuffer: FloatArray = FloatArray(0)
    private var outputBuffer: FloatArray = FloatArray(0)

    // Continuous fractional read cursor expressed relative to the start of the NEXT incoming input chunk
    // Once seeded after history warmup, srcCursor advances strictly by ratioSrcPerDst per output frame.
    private var srcCursor: Double = 0.0
    private var initialized: Boolean = false

    val lastOutputBuffer: FloatArray
        get() = outputBuffer

    fun reset() {
        history.fill(0f)
        srcCursor = 0.0
        initialized = false
    }

    /**
     * Resamples [inputFrames] interleaved float frames from [input] (length >= inputFrames * channels).
     * Returns the number of output frames written into [lastOutputBuffer].
     */
    fun process(input: FloatArray, inputFrames: Int): Int {
        if (inputFrames <= 0) return 0
        if (isBypass) {
            val needed = inputFrames * channels
            if (outputBuffer.size < needed) {
                outputBuffer = FloatArray(needed)
            }
            System.arraycopy(input, 0, outputBuffer, 0, needed)
            return inputFrames
        }

        val combinedFrames = historyFrames + inputFrames
        val combinedFloats = combinedFrames * channels
        if (workBuffer.size < combinedFloats) {
            workBuffer = FloatArray(combinedFloats)
        }
        // Prepend rolling history frames followed by new input frames
        System.arraycopy(history, 0, workBuffer, 0, historyFrames * channels)
        System.arraycopy(input, 0, workBuffer, historyFrames * channels, inputFrames * channels)

        if (!initialized) {
            // Start cleanly at the start of actual input data while keeping zero-padded left history available
            srcCursor = historyFrames.toDouble()
            initialized = true
        }

        val maxSafeCenter = (combinedFrames - halfTaps - 1).toDouble()
        if (srcCursor > maxSafeCenter) {
            // Slide history window forward without dropping continuity
            shiftHistory(input, inputFrames)
            srcCursor -= inputFrames.toDouble()
            return 0
        }

        val estimatedOutFrames = (((maxSafeCenter - srcCursor) / ratioSrcPerDst).toInt() + 4).coerceAtLeast(16)
        val neededOutFloats = estimatedOutFrames * channels
        if (outputBuffer.size < neededOutFloats) {
            outputBuffer = FloatArray(neededOutFloats)
        }

        var outFrame = 0
        var cursor = srcCursor
        while (cursor <= maxSafeCenter) {
            val intPos = floor(cursor).toInt()
            val frac = cursor - intPos
            val bin = ((frac * phaseBins).toInt()).coerceIn(0, phaseBins - 1)
            val coeffs = coeffBank[bin]

            val firstFrameIdx = intPos - (halfTaps - 1)
            if (firstFrameIdx >= 0 && firstFrameIdx + totalTaps <= combinedFrames) {
                val outBase = outFrame * channels
                for (ch in 0 until channels) {
                    var acc = 0f
                    var srcIdx = firstFrameIdx * channels + ch
                    for (t in 0 until totalTaps) {
                        acc += workBuffer[srcIdx] * coeffs[t]
                        srcIdx += channels
                    }
                    outputBuffer[outBase + ch] = acc.coerceIn(-1.0f, 1.0f)
                }
                outFrame++
            }
            cursor += ratioSrcPerDst
        }

        // Preserve trailing frames in history and express cursor relative to start of history + next chunk
        shiftHistory(input, inputFrames)
        srcCursor = cursor - inputFrames.toDouble()
        return outFrame
    }

    private fun shiftHistory(input: FloatArray, inputFrames: Int) {
        val histFloats = historyFrames * channels
        if (inputFrames >= historyFrames) {
            val copyOffset = (inputFrames - historyFrames) * channels
            System.arraycopy(input, copyOffset, history, 0, histFloats)
        } else {
            val keepFrames = historyFrames - inputFrames
            System.arraycopy(history, inputFrames * channels, history, 0, keepFrames * channels)
            System.arraycopy(input, 0, history, keepFrames * channels, inputFrames * channels)
        }
    }

    private fun buildPolyphaseFilterBank(): Array<FloatArray> {
        val cutoff = (0.90 * downscaleFactor).coerceIn(0.05, 0.96)
        return Array(phaseBins) { bin ->
            val frac = bin.toDouble() / phaseBins.toDouble()
            val taps = FloatArray(totalTaps)
            var sum = 0.0
            for (t in 0 until totalTaps) {
                val tapOffset = t - (halfTaps - 1)
                val d = frac - tapOffset
                val normalized = d / halfTaps.toDouble() // in [-1, 1]
                // 3-term Blackman window (-74 dB stopband sidelobe suppression)
                val windowPos = 0.5 * (normalized + 1.0) // in [0, 1]
                val blackman = if (abs(normalized) >= 1.0) {
                    0.0
                } else {
                    0.42 - 0.5 * cos(2.0 * PI * windowPos) + 0.08 * cos(4.0 * PI * windowPos)
                }
                val x = PI * d * cutoff
                val sinc = if (abs(x) < 1e-6) cutoff else sin(x) / (PI * d)
                val w = sinc * blackman
                taps[t] = w.toFloat()
                sum += w
            }
            if (sum != 0.0) {
                val invSum = (1.0 / sum).toFloat()
                for (t in 0 until totalTaps) {
                    taps[t] *= invSum
                }
            }
            taps
        }
    }
}
