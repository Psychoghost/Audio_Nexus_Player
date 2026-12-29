package com.example.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioMixerAttributes
import android.media.AudioTrack
import android.os.Build
import android.util.Log
import com.example.util.AudioFileInspector
import com.example.util.DacCapabilityInfo
import com.example.util.NativeBitDepthMode
import com.example.util.SampleRateMode
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class AudioOutputNegotiation(
    val audioTrack: AudioTrack,
    val outputEncoding: Int,
    val outputSampleRateHz: Int,
    val outputChannelCount: Int,
    val outputBitsPerSample: Int,
    val outputIsFloat: Boolean,
    val isBitPerfectMixer: Boolean,
    val outputSummary: String
)

/**
 * Negotiates native 16-bit, 24-bit packed, 32-bit int, and 32-bit float AudioTrack pipelines
 * matching both the source track's resolution/sample rate and the phone/external DAC hardware capabilities.
 */
object AudioTrackOutputHelper {
    private const val TAG = "AudioTrackOutputHelper"

    fun channelOutMaskForCount(channelCount: Int): Int {
        return when (channelCount) {
            1 -> AudioFormat.CHANNEL_OUT_MONO
            2 -> AudioFormat.CHANNEL_OUT_STEREO
            4 -> AudioFormat.CHANNEL_OUT_QUAD
            6 -> AudioFormat.CHANNEL_OUT_5POINT1
            8 -> AudioFormat.CHANNEL_OUT_7POINT1_SURROUND
            else -> AudioFormat.CHANNEL_OUT_STEREO
        }
    }

    /**
     * Resolves an ordered list of preferred AudioFormat encodings to try against the Audio HAL,
     * honoring user's NativeBitDepthMode when supported by the current DAC, or falling back
     * losslessly from highest native precision down to 16-bit without ever truncating unnecessarily.
     */
    fun resolveCandidateEncodings(
        sourceBitsPerSample: Int,
        sourceIsFloat: Boolean,
        nativeMode: NativeBitDepthMode,
        dacInfo: DacCapabilityInfo,
        isBitPerfect: Boolean,
        is32BitFloatPreferred: Boolean
    ): List<Int> {
        val candidates = LinkedHashSet<Int>()

        when (nativeMode) {
            NativeBitDepthMode.PCM_24 -> {
                if (dacInfo.supports24BitNative) {
                    candidates.add(AudioFormat.ENCODING_PCM_24BIT_PACKED)
                    if (dacInfo.supports32BitIntNative) candidates.add(AudioFormat.ENCODING_PCM_32BIT)
                    if (dacInfo.supports32BitFloatNative) candidates.add(AudioFormat.ENCODING_PCM_FLOAT)
                }
            }
            NativeBitDepthMode.PCM_32 -> {
                if (dacInfo.supports32BitNative) {
                    val preferIntOverFloat =
                        isBitPerfect && !sourceIsFloat && sourceBitsPerSample == 32 && dacInfo.supports32BitIntNative
                    if (!preferIntOverFloat && is32BitFloatPreferred && dacInfo.supports32BitFloatNative) {
                        candidates.add(AudioFormat.ENCODING_PCM_FLOAT)
                    }
                    if (dacInfo.supports32BitIntNative) {
                        candidates.add(AudioFormat.ENCODING_PCM_32BIT)
                    }
                    if (dacInfo.supports32BitFloatNative) {
                        candidates.add(AudioFormat.ENCODING_PCM_FLOAT)
                    }
                    if (dacInfo.supports24BitNative) {
                        candidates.add(AudioFormat.ENCODING_PCM_24BIT_PACKED)
                    }
                }
            }
            NativeBitDepthMode.PCM_16 -> {
                if (dacInfo.supports16Bit) {
                    candidates.add(AudioFormat.ENCODING_PCM_16BIT)
                } else {
                    if (dacInfo.supports24BitNative) candidates.add(AudioFormat.ENCODING_PCM_24BIT_PACKED)
                    if (dacInfo.supports32BitIntNative) candidates.add(AudioFormat.ENCODING_PCM_32BIT)
                    if (dacInfo.supports32BitFloatNative) candidates.add(AudioFormat.ENCODING_PCM_FLOAT)
                }
            }
            NativeBitDepthMode.AUTO -> {
                // Match source resolution first, using DAC-supported native paths when available
                when {
                    sourceIsFloat -> {
                        if (dacInfo.supports32BitFloatNative || !isBitPerfect) candidates.add(AudioFormat.ENCODING_PCM_FLOAT)
                        if (dacInfo.supports32BitIntNative) candidates.add(AudioFormat.ENCODING_PCM_32BIT)
                        if (dacInfo.supports24BitNative) candidates.add(AudioFormat.ENCODING_PCM_24BIT_PACKED)
                    }
                    sourceBitsPerSample >= 32 -> {
                        if (dacInfo.supports32BitIntNative) candidates.add(AudioFormat.ENCODING_PCM_32BIT)
                        if (dacInfo.supports32BitFloatNative || !isBitPerfect) candidates.add(AudioFormat.ENCODING_PCM_FLOAT)
                        if (dacInfo.supports24BitNative) candidates.add(AudioFormat.ENCODING_PCM_24BIT_PACKED)
                    }
                    sourceBitsPerSample == 24 -> {
                        if (dacInfo.supports24BitNative) candidates.add(AudioFormat.ENCODING_PCM_24BIT_PACKED)
                        if (dacInfo.supports32BitIntNative) candidates.add(AudioFormat.ENCODING_PCM_32BIT)
                        if (dacInfo.supports32BitFloatNative || !isBitPerfect) candidates.add(AudioFormat.ENCODING_PCM_FLOAT)
                    }
                    else -> {
                        if (!isBitPerfect && is32BitFloatPreferred && dacInfo.supports32BitFloatNative) {
                            candidates.add(AudioFormat.ENCODING_PCM_FLOAT)
                        }
                        candidates.add(AudioFormat.ENCODING_PCM_16BIT)
                    }
                }
            }
        }

        // Lossless widening ladder before final 16-bit safety fallback
        if (sourceBitsPerSample >= 24 && AudioFormat.ENCODING_PCM_16BIT !in candidates) {
            if (dacInfo.supports32BitIntNative) candidates.add(AudioFormat.ENCODING_PCM_32BIT)
            if (dacInfo.supports32BitFloatNative) candidates.add(AudioFormat.ENCODING_PCM_FLOAT)
        }
        candidates.add(AudioFormat.ENCODING_PCM_16BIT)
        return candidates.toList()
    }

    /**
     * Resolves an ordered list of candidate output sample rates (Hz) based on user's
     * SampleRateMode (Auto, Match DAC Max, or explicit Upsample/Downsample target) and DAC rates.
     */
    fun resolveCandidateSampleRates(
        sourceSampleRateHz: Int,
        sampleRateMode: SampleRateMode,
        dacInfo: DacCapabilityInfo
    ): List<Int> {
        val safeSrc = sourceSampleRateHz.takeIf { it > 0 } ?: 44100
        val dacMax = (dacInfo.supportedSampleRates.maxOrNull() ?: dacInfo.nativeSampleRateHz)
            .coerceAtLeast(44100)
        val ordered = LinkedHashSet<Int>()

        when (sampleRateMode) {
            SampleRateMode.AUTO -> {
                ordered.add(safeSrc)
                // If hardware rejects an unsupported rate (e.g. 192/384kHz), fall back to highest supported DAC rate <= source
                val fallbackCandidates = dacInfo.supportedSampleRates
                    .filter { it in 8000..safeSrc }
                    .sortedDescending()
                ordered.addAll(fallbackCandidates)
                if (dacInfo.nativeSampleRateHz > 0) ordered.add(dacInfo.nativeSampleRateHz)
            }
            SampleRateMode.MATCH_DAC_MAX -> {
                ordered.add(dacMax)
                dacInfo.supportedSampleRates.sortedDescending().forEach { ordered.add(it) }
                if (dacInfo.nativeSampleRateHz > 0) ordered.add(dacInfo.nativeSampleRateHz)
                ordered.add(safeSrc)
            }
            else -> {
                if (sampleRateMode.targetHz > 0) {
                    ordered.add(sampleRateMode.targetHz)
                }
                ordered.add(safeSrc)
                if (dacInfo.nativeSampleRateHz > 0) ordered.add(dacInfo.nativeSampleRateHz)
            }
        }

        ordered.add(48000)
        ordered.add(44100)
        return ordered.filter { it > 0 }.distinct()
    }

    /**
     * Builds an AudioTrack tuned to the source/target sample rate & channels and the best matching encoding.
     * Supports automatic or manual upsampling/downsampling and lossless fallback when hardware rejects a rate/depth.
     */
    fun buildNativeAudioTrack(
        context: Context,
        desiredSampleRateHz: Int,
        desiredChannelCount: Int,
        sourceBitsPerSample: Int,
        sourceIsFloat: Boolean,
        nativeMode: NativeBitDepthMode,
        dacInfo: DacCapabilityInfo,
        isBitPerfect: Boolean,
        is32BitFloatPreferred: Boolean,
        sampleRateMode: SampleRateMode = SampleRateMode.AUTO
    ): AudioOutputNegotiation {
        val safeChannels = desiredChannelCount.coerceIn(1, 8)
        val channelMask = channelOutMaskForCount(safeChannels)
        val effectiveChannels = when (channelMask) {
            AudioFormat.CHANNEL_OUT_MONO -> 1
            AudioFormat.CHANNEL_OUT_STEREO -> 2
            AudioFormat.CHANNEL_OUT_QUAD -> 4
            AudioFormat.CHANNEL_OUT_5POINT1 -> 6
            AudioFormat.CHANNEL_OUT_7POINT1_SURROUND -> 8
            else -> 2
        }

        val sampleRateCandidates = resolveCandidateSampleRates(
            sourceSampleRateHz = desiredSampleRateHz,
            sampleRateMode = sampleRateMode,
            dacInfo = dacInfo
        )

        val encodingCandidates = resolveCandidateEncodings(
            sourceBitsPerSample = sourceBitsPerSample,
            sourceIsFloat = sourceIsFloat,
            nativeMode = nativeMode,
            dacInfo = dacInfo,
            isBitPerfect = isBitPerfect,
            is32BitFloatPreferred = is32BitFloatPreferred
        )

        // Standard music playback attributes (do NOT force FLAG_LOW_LATENCY / PERFORMANCE_MODE_LOW_LATENCY
        // because Android FastMixer only allows 16-bit/float at hardware mixer rate and rejects 24/32-bit & 44.1/96/192kHz).
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()

        var bitPerfectMixerConfigured = false
        var lastError: Throwable? = null

        for (rate in sampleRateCandidates) {
            for (enc in encodingCandidates) {
                try {
                    val minBuf = AudioTrack.getMinBufferSize(rate, channelMask, enc)
                    if (minBuf <= 0) continue

                    val frameBytes = effectiveChannels * bytesPerSampleForEncoding(enc)
                    val rawTargetBytes = (minBuf * 3).coerceAtLeast(frameBytes * 2048)
                    val targetBufBytes = ((rawTargetBytes + frameBytes - 1) / frameBytes) * frameBytes

                    val track = AudioTrack.Builder()
                        .setAudioAttributes(audioAttributes)
                        .setAudioFormat(
                            AudioFormat.Builder()
                                .setEncoding(enc)
                                .setSampleRate(rate)
                                .setChannelMask(channelMask)
                                .build()
                        )
                        .setBufferSizeInBytes(targetBufBytes)
                        .setTransferMode(AudioTrack.MODE_STREAM)
                        .build()

                    if (track.state != AudioTrack.STATE_INITIALIZED) {
                        try { track.release() } catch (_: Throwable) {}
                        continue
                    }

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                        isBitPerfect &&
                        rate == desiredSampleRateHz
                    ) {
                        bitPerfectMixerConfigured = tryConfigureBitPerfectMixer(
                            context = context,
                            audioAttributes = audioAttributes,
                            encoding = enc,
                            sampleRateHz = rate
                        )
                    }

                    val (outBits, outFloat) = encodingToBitsAndFloat(enc)
                    val rawDepthStr = AudioFileInspector.formatBitDepth(outBits, outFloat)
                    val depthStr = if (sourceBitsPerSample == 24 && outBits == 32) {
                        "24b→$rawDepthStr"
                    } else {
                        rawDepthStr
                    }
                    val rateStr = AudioFileInspector.formatSampleRate(rate)
                    val rateDisplay = if (desiredSampleRateHz > 0 && desiredSampleRateHz != rate) {
                        val srcStr = AudioFileInspector.formatSampleRate(desiredSampleRateHz)
                        val arrow = if (rate < desiredSampleRateHz) "↓" else "↑"
                        "$srcStr→$rateStr $arrow"
                    } else {
                        rateStr
                    }
                    val modeTag = when {
                        bitPerfectMixerConfigured -> "USB Bit-Perfect"
                        rate < desiredSampleRateHz && desiredSampleRateHz > 0 -> "Downsampled SRC"
                        rate > desiredSampleRateHz && desiredSampleRateHz > 0 -> "Upsampled SRC"
                        isBitPerfect -> "Direct DAC"
                        else -> "DSP Engine"
                    }
                    return AudioOutputNegotiation(
                        audioTrack = track,
                        outputEncoding = enc,
                        outputSampleRateHz = rate,
                        outputChannelCount = effectiveChannels,
                        outputBitsPerSample = outBits,
                        outputIsFloat = outFloat,
                        isBitPerfectMixer = bitPerfectMixerConfigured,
                        outputSummary = "$depthStr • $rateDisplay • $modeTag"
                    )
                } catch (t: Throwable) {
                    lastError = t
                    Log.d(TAG, "AudioTrack candidate rejected (rate=$rate, enc=$enc): ${t.message}")
                }
            }
        }

        throw IllegalStateException("Unable to initialize AudioTrack for rate=$desiredSampleRateHz ch=$safeChannels", lastError)
    }

    private fun tryConfigureBitPerfectMixer(
        context: Context,
        audioAttributes: AudioAttributes,
        encoding: Int,
        sampleRateHz: Int
    ): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return false
        return try {
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
            // AudioMixerAttributes API is exposed strictly on external USB audio devices on Android 14+
            val targetDevices = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).filter {
                it.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                    it.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                    it.type == AudioDeviceInfo.TYPE_USB_ACCESSORY
            }
            for (device in targetDevices) {
                val supported = audioManager.getSupportedMixerAttributes(device)
                val exactBitPerfect = supported.firstOrNull {
                    it.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT &&
                        it.format.encoding == encoding &&
                        it.format.sampleRate == sampleRateHz
                } ?: supported.firstOrNull {
                    it.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT &&
                        it.format.sampleRate == sampleRateHz
                } ?: supported.firstOrNull {
                    it.format.encoding == encoding && it.format.sampleRate == sampleRateHz
                }
                if (exactBitPerfect != null) {
                    val applied = audioManager.setPreferredMixerAttributes(audioAttributes, device, exactBitPerfect)
                    if (applied) {
                        Log.i(TAG, "Bit-perfect mixer locked on ${device.productName}: $exactBitPerfect")
                        return exactBitPerfect.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT
                    }
                }
            }
            false
        } catch (t: Throwable) {
            Log.d(TAG, "Bit-perfect mixer config skipped: ${t.message}")
            false
        }
    }

    fun bytesPerSampleForEncoding(encoding: Int): Int = when (encoding) {
        AudioFormat.ENCODING_PCM_8BIT -> 1
        AudioFormat.ENCODING_PCM_16BIT -> 2
        AudioFormat.ENCODING_PCM_24BIT_PACKED -> 3
        AudioFormat.ENCODING_PCM_32BIT,
        AudioFormat.ENCODING_PCM_FLOAT -> 4
        else -> 2
    }

    fun encodingToBitsAndFloat(encoding: Int): Pair<Int, Boolean> = when (encoding) {
        AudioFormat.ENCODING_PCM_8BIT -> 8 to false
        AudioFormat.ENCODING_PCM_16BIT -> 16 to false
        AudioFormat.ENCODING_PCM_24BIT_PACKED -> 24 to false
        AudioFormat.ENCODING_PCM_32BIT -> 32 to false
        AudioFormat.ENCODING_PCM_FLOAT -> 32 to true
        else -> 16 to false
    }

    enum class FloatPcmValidationResult {
        VALID,
        INSUFFICIENT_SIGNAL,
        INVALID
    }

    /**
     * Thoroughly verifies whether decoded ENCODING_PCM_FLOAT bytes contain valid normalized IEEE-754
     * audio in [-1.0, 1.0] (with minor codec headroom up to 2.0f), rejecting non-finite values,
     * 256x-overdriven 24-bit floats, and mislabeled integer PCM bytes while refusing to lock in
     * validation on silent intros (< 16 meaningful samples).
     */
    fun validateNormalizedFloatPcm(srcBytes: ByteArray, length: Int): FloatPcmValidationResult {
        val floatCount = length / 4
        if (floatCount <= 0) return FloatPcmValidationResult.INSUFFICIENT_SIGNAL
        var nonZero = 0
        var meaningfulSamples = 0
        var subnormalNonZero = 0
        for (i in 0 until floatCount) {
            val off = i * 4
            val bits = (srcBytes[off].toInt() and 0xFF) or
                ((srcBytes[off + 1].toInt() and 0xFF) shl 8) or
                ((srcBytes[off + 2].toInt() and 0xFF) shl 16) or
                ((srcBytes[off + 3].toInt() and 0xFF) shl 24)
            if (bits == 0 || bits == Int.MIN_VALUE) continue
            nonZero++
            val f = Float.fromBits(bits)
            if (!f.isFinite() || kotlin.math.abs(f) > 2.0f) {
                return FloatPcmValidationResult.INVALID
            }
            val absF = kotlin.math.abs(f)
            if (absF < 1e-15f) {
                subnormalNonZero++
            } else if (absF >= 1e-4f) {
                meaningfulSamples++
            }
        }
        if (nonZero >= 8 && subnormalNonZero * 2 > nonZero) {
            return FloatPcmValidationResult.INVALID
        }
        return if (meaningfulSamples >= 16) {
            FloatPcmValidationResult.VALID
        } else {
            FloatPcmValidationResult.INSUFFICIENT_SIGNAL
        }
    }

    /**
     * Fast continuous per-chunk guard against mid-track float overdrive/corruption even after
     * an initial quiet intro passed validation.
     */
    fun hasFloatOverflowOrCorruption(srcBytes: ByteArray, length: Int): Boolean {
        val floatCount = length / 4
        if (floatCount <= 0) return false
        var nonZero = 0
        var subnormalNonZero = 0
        for (i in 0 until floatCount) {
            val off = i * 4
            val bits = (srcBytes[off].toInt() and 0xFF) or
                ((srcBytes[off + 1].toInt() and 0xFF) shl 8) or
                ((srcBytes[off + 2].toInt() and 0xFF) shl 16) or
                ((srcBytes[off + 3].toInt() and 0xFF) shl 24)
            if (bits == 0 || bits == Int.MIN_VALUE) continue
            nonZero++
            val f = Float.fromBits(bits)
            if (!f.isFinite() || kotlin.math.abs(f) > 2.0f) {
                return true
            }
            if (kotlin.math.abs(f) < 1e-15f) {
                subnormalNonZero++
            }
        }
        return nonZero >= 16 && subnormalNonZero * 2 > nonZero
    }

    /**
     * Verifies that decoded ENCODING_PCM_FLOAT bytes do not contain corrupt/unnormalized float values.
     */
    fun isValidNormalizedFloatPcm(srcBytes: ByteArray, length: Int): Boolean {
        return validateNormalizedFloatPcm(srcBytes, length) != FloatPcmValidationResult.INVALID
    }

    /**
     * Writes raw PCM bytes from [srcBitsPerSample]/[srcIsFloat] (either Little-Endian or Big-Endian)
     * into [track] configured at [dstEncoding], also updating an RMS energy metric for the visualizer.
     * Supports fast zero-copy direct writes when src format equals dst format and endianness matches.
     */
    fun writePcmBuffer(
        track: AudioTrack,
        srcBytes: ByteArray,
        srcLength: Int,
        srcBitsPerSample: Int,
        srcIsFloat: Boolean,
        srcIsBigEndian: Boolean,
        dstEncoding: Int
    ): Float {
        if (srcLength <= 0) return 0f
        val dstBits = encodingToBitsAndFloat(dstEncoding).first
        val dstIsFloat = dstEncoding == AudioFormat.ENCODING_PCM_FLOAT

        // Fast zero-conversion path when source and destination encodings match in Little-Endian
        if (!srcIsBigEndian && srcBitsPerSample == dstBits && srcIsFloat == dstIsFloat) {
            if (dstEncoding == AudioFormat.ENCODING_PCM_FLOAT) {
                val floatCount = srcLength / 4
                val floats = FloatArray(floatCount)
                ByteBuffer.wrap(srcBytes, 0, floatCount * 4).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(floats)
                var peak = 0f
                for (i in 0 until floatCount) {
                    val raw = floats[i]
                    val safe = if (raw.isFinite()) raw.coerceIn(-1.0f, 1.0f) else 0f
                    floats[i] = safe
                    if ((i and 7) == 0) {
                        val v = kotlin.math.abs(safe)
                        if (v > peak) peak = v
                    }
                }
                track.write(floats, 0, floatCount, AudioTrack.WRITE_BLOCKING)
                return peak.coerceIn(0f, 1f)
            } else {
                track.write(srcBytes, 0, srcLength, AudioTrack.WRITE_BLOCKING)
                return estimatePeakLevel(srcBytes, srcLength, srcBitsPerSample, srcIsFloat, false)
            }
        }

        // General lossless normalized sample conversion: Src bytes -> Float [-1f..1f] -> Dst AudioTrack
        val bytesPerSrcSample = (srcBitsPerSample / 8).coerceIn(1, 4)
        val sampleCount = srcLength / bytesPerSrcSample
        if (sampleCount <= 0) return 0f

        var peak = 0f
        when (dstEncoding) {
            AudioFormat.ENCODING_PCM_FLOAT -> {
                val out = FloatArray(sampleCount)
                for (i in 0 until sampleCount) {
                    val norm = readNormalizedSample(srcBytes, i * bytesPerSrcSample, srcBitsPerSample, srcIsFloat, srcIsBigEndian)
                    val a = kotlin.math.abs(norm)
                    if (a > peak) peak = a
                    out[i] = norm
                }
                track.write(out, 0, sampleCount, AudioTrack.WRITE_BLOCKING)
            }
            AudioFormat.ENCODING_PCM_32BIT -> {
                val out = ByteArray(sampleCount * 4)
                for (i in 0 until sampleCount) {
                    val int32 = readInt32Sample(srcBytes, i * bytesPerSrcSample, srcBitsPerSample, srcIsFloat, srcIsBigEndian)
                    val a = kotlin.math.abs(int32 / 2147483648.0f)
                    if (a > peak) peak = a
                    val idx = i * 4
                    out[idx] = (int32 and 0xFF).toByte()
                    out[idx + 1] = ((int32 ushr 8) and 0xFF).toByte()
                    out[idx + 2] = ((int32 ushr 16) and 0xFF).toByte()
                    out[idx + 3] = ((int32 ushr 24) and 0xFF).toByte()
                }
                track.write(out, 0, out.size, AudioTrack.WRITE_BLOCKING)
            }
            AudioFormat.ENCODING_PCM_24BIT_PACKED -> {
                val out = ByteArray(sampleCount * 3)
                for (i in 0 until sampleCount) {
                    val int32 = readInt32Sample(srcBytes, i * bytesPerSrcSample, srcBitsPerSample, srcIsFloat, srcIsBigEndian)
                    val int24 = int32 shr 8
                    val a = kotlin.math.abs(int24 / 8388608.0f)
                    if (a > peak) peak = a
                    val idx = i * 3
                    out[idx] = (int24 and 0xFF).toByte()
                    out[idx + 1] = ((int24 ushr 8) and 0xFF).toByte()
                    out[idx + 2] = ((int24 ushr 16) and 0xFF).toByte()
                }
                track.write(out, 0, out.size, AudioTrack.WRITE_BLOCKING)
            }
            else -> {
                val out = ByteArray(sampleCount * 2)
                for (i in 0 until sampleCount) {
                    val int32 = readInt32Sample(srcBytes, i * bytesPerSrcSample, srcBitsPerSample, srcIsFloat, srcIsBigEndian)
                    val int16 = (int32 shr 16).coerceIn(-32768, 32767)
                    val a = kotlin.math.abs(int16 / 32768.0f)
                    if (a > peak) peak = a
                    val idx = i * 2
                    out[idx] = (int16 and 0xFF).toByte()
                    out[idx + 1] = ((int16 ushr 8) and 0xFF).toByte()
                }
                track.write(out, 0, out.size, AudioTrack.WRITE_BLOCKING)
            }
        }
        return peak.coerceIn(0f, 1f)
    }

    /**
     * Decodes [srcLength] bytes into IEEE-754 floats, runs bandlimited [resampler] when
     * source sample rate != AudioTrack output sample rate, and encodes cleanly to [dstEncoding].
     */
    fun writePcmBufferWithResampler(
        track: AudioTrack,
        srcBytes: ByteArray,
        srcLength: Int,
        srcBitsPerSample: Int,
        srcIsFloat: Boolean,
        srcIsBigEndian: Boolean,
        dstEncoding: Int,
        resampler: PcmResampler?
    ): Float {
        if (srcLength <= 0) return 0f
        if (resampler == null || resampler.isBypass) {
            return writePcmBuffer(
                track = track,
                srcBytes = srcBytes,
                srcLength = srcLength,
                srcBitsPerSample = srcBitsPerSample,
                srcIsFloat = srcIsFloat,
                srcIsBigEndian = srcIsBigEndian,
                dstEncoding = dstEncoding
            )
        }

        val bytesPerSrcSample = (srcBitsPerSample / 8).coerceIn(1, 4)
        val channels = resampler.channelCount.coerceIn(1, 8)
        val frameBytes = bytesPerSrcSample * channels
        val inputFrames = srcLength / frameBytes
        if (inputFrames <= 0) return 0f

        val totalInputSamples = inputFrames * channels
        val srcFloats = FloatArray(totalInputSamples)
        for (i in 0 until totalInputSamples) {
            srcFloats[i] = readNormalizedSample(
                buf = srcBytes,
                offset = i * bytesPerSrcSample,
                bitsPerSample = srcBitsPerSample,
                isFloat = srcIsFloat,
                isBigEndian = srcIsBigEndian
            )
        }

        val outFrames = resampler.process(srcFloats, inputFrames)
        if (outFrames <= 0) return 0f

        val outFloats = resampler.lastOutputBuffer
        val outSampleCount = outFrames * channels
        return writeFloatSamplesToTrack(track, outFloats, outSampleCount, dstEncoding)
    }

    fun writeFloatSamplesToTrack(
        track: AudioTrack,
        samples: FloatArray,
        sampleCount: Int,
        dstEncoding: Int
    ): Float {
        if (sampleCount <= 0) return 0f
        var peak = 0f
        when (dstEncoding) {
            AudioFormat.ENCODING_PCM_FLOAT -> {
                for (i in 0 until sampleCount) {
                    val raw = samples[i]
                    val safe = if (raw.isFinite()) raw.coerceIn(-1.0f, 1.0f) else 0f
                    samples[i] = safe
                    if ((i and 3) == 0) {
                        val a = kotlin.math.abs(safe)
                        if (a > peak) peak = a
                    }
                }
                track.write(samples, 0, sampleCount, AudioTrack.WRITE_BLOCKING)
            }
            AudioFormat.ENCODING_PCM_32BIT -> {
                val out = ByteArray(sampleCount * 4)
                for (i in 0 until sampleCount) {
                    val raw = samples[i]
                    val norm = if (raw.isFinite()) raw.coerceIn(-1.0f, 1.0f) else 0f
                    val a = kotlin.math.abs(norm)
                    if (a > peak) peak = a
                    val int32 = (norm.toDouble() * 2147483647.0).toInt()
                    val idx = i * 4
                    out[idx] = (int32 and 0xFF).toByte()
                    out[idx + 1] = ((int32 ushr 8) and 0xFF).toByte()
                    out[idx + 2] = ((int32 ushr 16) and 0xFF).toByte()
                    out[idx + 3] = ((int32 ushr 24) and 0xFF).toByte()
                }
                track.write(out, 0, out.size, AudioTrack.WRITE_BLOCKING)
            }
            AudioFormat.ENCODING_PCM_24BIT_PACKED -> {
                val out = ByteArray(sampleCount * 3)
                for (i in 0 until sampleCount) {
                    val raw = samples[i]
                    val norm = if (raw.isFinite()) raw.coerceIn(-1.0f, 1.0f) else 0f
                    val a = kotlin.math.abs(norm)
                    if (a > peak) peak = a
                    val int24 = (norm.toDouble() * 8388607.0).toInt().coerceIn(-8388608, 8388607)
                    val idx = i * 3
                    out[idx] = (int24 and 0xFF).toByte()
                    out[idx + 1] = ((int24 ushr 8) and 0xFF).toByte()
                    out[idx + 2] = ((int24 ushr 16) and 0xFF).toByte()
                }
                track.write(out, 0, out.size, AudioTrack.WRITE_BLOCKING)
            }
            else -> {
                val out = ByteArray(sampleCount * 2)
                for (i in 0 until sampleCount) {
                    val norm = samples[i].coerceIn(-1.0f, 1.0f)
                    val a = kotlin.math.abs(norm)
                    if (a > peak) peak = a
                    val int16 = (norm * 32767.0f).toInt().coerceIn(-32768, 32767)
                    val idx = i * 2
                    out[idx] = (int16 and 0xFF).toByte()
                    out[idx + 1] = ((int16 ushr 8) and 0xFF).toByte()
                }
                track.write(out, 0, out.size, AudioTrack.WRITE_BLOCKING)
            }
        }
        return peak.coerceIn(0f, 1f)
    }

    private fun readNormalizedSample(
        buf: ByteArray,
        offset: Int,
        bitsPerSample: Int,
        isFloat: Boolean,
        isBigEndian: Boolean
    ): Float {
        if (isFloat && bitsPerSample == 32) {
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
            val value = Float.fromBits(bits)
            return if (value.isNaN()) 0f else value.coerceIn(-1.0f, 1.0f)
        }
        return readInt32Sample(buf, offset, bitsPerSample, false, isBigEndian) / 2147483648.0f
    }

    private fun readInt32Sample(
        buf: ByteArray,
        offset: Int,
        bitsPerSample: Int,
        isFloat: Boolean,
        isBigEndian: Boolean
    ): Int {
        if (isFloat && bitsPerSample == 32) {
            val f = readNormalizedSample(buf, offset, 32, true, isBigEndian)
            return (f.toDouble() * 2147483647.0).toInt()
        }
        return when (bitsPerSample) {
            8 -> {
                val u = buf[offset].toInt() and 0xFF
                (u - 128) shl 24
            }
            16 -> {
                val s = if (isBigEndian) {
                    ((buf[offset].toInt() shl 8) or (buf[offset + 1].toInt() and 0xFF))
                } else {
                    ((buf[offset + 1].toInt() shl 8) or (buf[offset].toInt() and 0xFF))
                }
                s shl 16
            }
            24 -> {
                val s24 = if (isBigEndian) {
                    (buf[offset].toInt() shl 16) or
                        ((buf[offset + 1].toInt() and 0xFF) shl 8) or
                        (buf[offset + 2].toInt() and 0xFF)
                } else {
                    (buf[offset + 2].toInt() shl 16) or
                        ((buf[offset + 1].toInt() and 0xFF) shl 8) or
                        (buf[offset].toInt() and 0xFF)
                }
                s24 shl 8
            }
            32 -> {
                if (isBigEndian) {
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
            }
            else -> 0
        }
    }

    private fun estimatePeakLevel(
        buf: ByteArray,
        len: Int,
        bitsPerSample: Int,
        isFloat: Boolean,
        isBigEndian: Boolean
    ): Float {
        val bps = (bitsPerSample / 8).coerceIn(1, 4)
        val stride = bps * 8
        var peak = 0f
        var i = 0
        while (i + bps <= len) {
            val v = kotlin.math.abs(readNormalizedSample(buf, i, bitsPerSample, isFloat, isBigEndian))
            if (v > peak) peak = v
            i += stride
        }
        return peak.coerceIn(0f, 1f)
    }
}
