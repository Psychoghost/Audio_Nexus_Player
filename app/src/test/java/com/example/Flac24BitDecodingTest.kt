package com.example

import com.example.audio.AudioTrackOutputHelper
import com.example.audio.FlacStreamDecoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt
import kotlin.math.sin

class Flac24BitDecodingTest {

    private class BitWriter {
        private val out = ByteArrayOutputStream()
        private var currentByte = 0
        private var bitPos = 0

        fun writeBits(value: Long, count: Int) {
            for (i in count - 1 downTo 0) {
                currentByte = (currentByte shl 1) or (((value ushr i) and 1L).toInt())
                bitPos++
                if (bitPos == 8) {
                    out.write(currentByte)
                    currentByte = 0
                    bitPos = 0
                }
            }
        }

        fun writeUnary(zeros: Int) {
            for (i in 0 until zeros) writeBits(0L, 1)
            writeBits(1L, 1)
        }

        fun writeUtf8Uint(v: Long) {
            if (v <= 0x7FL) {
                writeBits(v, 8)
                return
            }
            var bytesNeeded = 2
            var cap = 0x7FFL
            while (v > cap && bytesNeeded < 7) {
                bytesNeeded++
                cap = (cap shl 5) or 0x1FL
            }
            val leadOnes = ((1 shl bytesNeeded) - 1) shl (8 - bytesNeeded)
            val topShift = (bytesNeeded - 1) * 6
            val firstVal = leadOnes or ((v ushr topShift).toInt() and ((1 shl (7 - bytesNeeded)) - 1))
            writeBits(firstVal.toLong(), 8)
            for (b in bytesNeeded - 2 downTo 0) {
                val chunk = 0x80 or ((v ushr (b * 6)).toInt() and 0x3F)
                writeBits(chunk.toLong(), 8)
            }
        }

        fun alignByte() {
            if (bitPos > 0) {
                writeBits(0L, 8 - bitPos)
            }
        }

        fun toByteArray(): ByteArray = out.toByteArray()
    }

    private fun crc8(data: ByteArray): Int {
        var crc = 0
        for (byte in data) {
            crc = crc xor (byte.toInt() and 0xFF)
            for (b in 0 until 8) {
                crc = if ((crc and 0x80) != 0) ((crc shl 1) xor 0x07) and 0xFF else (crc shl 1) and 0xFF
            }
        }
        return crc and 0xFF
    }

    private fun crc16(data: ByteArray): Int {
        var crc = 0
        for (byte in data) {
            crc = crc xor ((byte.toInt() and 0xFF) shl 8)
            for (b in 0 until 8) {
                crc = if ((crc and 0x8000) != 0) ((crc shl 1) xor 0x8005) and 0xFFFF else (crc shl 1) and 0xFFFF
            }
        }
        return crc and 0xFFFF
    }

    private fun buildStreamInfoBlock(
        minBlockSize: Int,
        maxBlockSize: Int,
        sampleRateHz: Int,
        channels: Int,
        bitsPerSample: Int,
        totalSamples: Long,
        isLast: Boolean
    ): ByteArray {
        val w = BitWriter()
        w.writeBits(if (isLast) 1L else 0L, 1)
        w.writeBits(0L, 7) // STREAMINFO
        w.writeBits(34L, 24)
        w.writeBits(minBlockSize.toLong(), 16)
        w.writeBits(maxBlockSize.toLong(), 16)
        w.writeBits(0L, 24)
        w.writeBits(0L, 24)
        w.writeBits(sampleRateHz.toLong(), 20)
        w.writeBits((channels - 1).toLong(), 3)
        w.writeBits((bitsPerSample - 1).toLong(), 5)
        w.writeBits(totalSamples, 36)
        for (i in 0 until 16) w.writeBits(0L, 8) // MD5
        return w.toByteArray()
    }

    private fun buildFlacFrame(
        sampleNumber: Long,
        blockSize: Int,
        sampleRateHz: Int,
        channelAssignment: Int,
        bps: Int,
        writeSubframes: (BitWriter) -> Unit
    ): ByteArray {
        val hdr = BitWriter()
        hdr.writeBits(0x3FFE, 14) // sync
        hdr.writeBits(0, 1) // reserved
        hdr.writeBits(1, 1) // variable blocksize (UTF-8 is sampleNumber)

        // blockSize code: use 6 -> 8-bit (blockSize - 1) if <= 256, else 7 -> 16-bit
        if (blockSize <= 256) {
            hdr.writeBits(6, 4)
        } else {
            hdr.writeBits(7, 4)
        }
        hdr.writeBits(0, 4) // sample rate from STREAMINFO
        hdr.writeBits(channelAssignment.toLong(), 4)
        val bpsCode = when (bps) {
            8 -> 1
            16 -> 4
            24 -> 6
            32 -> 7
            else -> 0
        }
        hdr.writeBits(bpsCode.toLong(), 3)
        hdr.writeBits(0, 1) // reserved
        hdr.writeUtf8Uint(sampleNumber)
        if (blockSize <= 256) {
            hdr.writeBits((blockSize - 1).toLong(), 8)
        } else {
            hdr.writeBits((blockSize - 1).toLong(), 16)
        }
        val hdrBytesNoCrc = hdr.toByteArray()
        val headerCrc8 = crc8(hdrBytesNoCrc)

        val frameWriter = BitWriter()
        for (b in hdrBytesNoCrc) frameWriter.writeBits((b.toInt() and 0xFF).toLong(), 8)
        frameWriter.writeBits(headerCrc8.toLong(), 8)

        writeSubframes(frameWriter)
        frameWriter.alignByte()

        val bodyBytes = frameWriter.toByteArray()
        val frameCrc16 = crc16(bodyBytes)

        val finalOut = ByteArrayOutputStream()
        finalOut.write(bodyBytes)
        finalOut.write((frameCrc16 ushr 8) and 0xFF)
        finalOut.write(frameCrc16 and 0xFF)
        return finalOut.toByteArray()
    }

    private fun readSigned24Le(bytes: ByteArray, sampleIdx: Int): Int {
        val off = sampleIdx * 3
        return (bytes[off + 2].toInt() shl 16) or
            ((bytes[off + 1].toInt() and 0xFF) shl 8) or
            (bytes[off].toInt() and 0xFF)
    }

    @Test
    fun decodes24BitStereoFlac_VerbatimConstantFixedLpcAndMidSide_BitExact() {
        val sampleRate = 96000
        val blockSize = 64
        val totalSamples = (blockSize * 3).toLong()

        // Expected samples per frame: [frame][ch][i]
        // Frame 0: CONSTANT silent left, VERBATIM full-scale 24-bit extrema right
        val f0L = IntArray(blockSize) { 0 }
        val f0R = IntArray(blockSize) { i ->
            when (i) {
                0 -> 8388607   // +2^23 - 1 full scale
                1 -> -8388608  // -2^23 full scale
                2 -> -1
                3 -> 1
                4 -> 32768
                5 -> -32768
                else -> ((sin(i * 0.25) * 8000000.0).roundToInt()).coerceIn(-8388608, 8388607)
            }
        }

        // Frame 1: FIXED order 1 on Mid, FIXED order 2 on Side (Mid/Side channelAssignment = 10)
        val f1L = IntArray(blockSize) { i -> ((i - 32) * 120000).coerceIn(-8388608, 8388607) }
        val f1R = IntArray(blockSize) { i -> (((32 - i) * 95000) + ((i % 2) * 1)).coerceIn(-8388608, 8388607) }

        // Frame 2: LPC order 2 + wasted bits (2 LSBs zero) on Left, CONSTANT non-zero on Right
        val f2L = IntArray(blockSize)
        f2L[0] = 4000 shl 2
        f2L[1] = 8000 shl 2
        // y[i] = y[i-1] + residual (qlpCoeff=[1], qlpShift=0) in 22-bit domain then << 2
        for (i in 2 until blockSize) {
            f2L[i] = (4000 + i * 2500) shl 2
        }
        val f2R = IntArray(blockSize) { -4194304 } // -0.5 full scale 24-bit

        val streamOut = ByteArrayOutputStream()
        streamOut.write("fLaC".toByteArray(Charsets.US_ASCII))
        streamOut.write(
            buildStreamInfoBlock(
                minBlockSize = blockSize,
                maxBlockSize = blockSize,
                sampleRateHz = sampleRate,
                channels = 2,
                bitsPerSample = 24,
                totalSamples = totalSamples,
                isLast = true
            )
        )

        // Frame 0
        streamOut.write(
            buildFlacFrame(0L, blockSize, sampleRate, channelAssignment = 1, bps = 24) { w ->
                // Left: CONSTANT 0
                w.writeBits(0, 1) // pad
                w.writeBits(0, 6) // CONSTANT
                w.writeBits(0, 1) // no wasted
                w.writeBits(0, 24)

                // Right: VERBATIM 24-bit
                w.writeBits(0, 1)
                w.writeBits(1, 6) // VERBATIM
                w.writeBits(0, 1)
                for (v in f0R) {
                    w.writeBits(v.toLong() and 0xFFFFFFL, 24)
                }
            }
        )

        // Frame 1: Mid/Side with FIXED order 1 & order 2 + unencoded residual partition
        streamOut.write(
            buildFlacFrame(blockSize.toLong(), blockSize, sampleRate, channelAssignment = 10, bps = 24) { w ->
                val mid = IntArray(blockSize) { i -> (f1L[i] + f1R[i]) shr 1 }
                val side = IntArray(blockSize) { i -> f1L[i] - f1R[i] }

                // Subframe 0 (Mid, 24-bit, FIXED order 1)
                w.writeBits(0, 1)
                w.writeBits(8 + 1, 6) // FIXED order 1
                w.writeBits(0, 1)
                w.writeBits(mid[0].toLong() and 0xFFFFFFL, 24)
                w.writeBits(0, 2) // residual coding method 0 (4-bit param)
                w.writeBits(0, 4) // partition order 0
                w.writeBits(15, 4) // escape: unencoded residuals
                w.writeBits(25, 5) // 25-bit signed residuals
                for (i in 1 until blockSize) {
                    val res = mid[i] - mid[i - 1]
                    w.writeBits(res.toLong() and 0x1FFFFFFL, 25)
                }

                // Subframe 1 (Side, 25-bit, FIXED order 2, Rice method 1)
                w.writeBits(0, 1)
                w.writeBits(8 + 2, 6) // FIXED order 2
                w.writeBits(0, 1)
                w.writeBits(side[0].toLong() and 0x1FFFFFFL, 25)
                w.writeBits(side[1].toLong() and 0x1FFFFFFL, 25)
                w.writeBits(1, 2) // residual coding method 1 (5-bit param)
                w.writeBits(0, 4) // partition order 0
                w.writeBits(31, 5) // escape: unencoded residuals
                w.writeBits(26, 5) // 26-bit signed residuals
                for (i in 2 until blockSize) {
                    val pred = 2L * side[i - 1] - side[i - 2]
                    val res = side[i].toLong() - pred
                    w.writeBits(res and 0x3FFFFFFL, 26)
                }
            }
        )

        // Inject a bogus false sync byte sequence in padding/corruption test stream separately below;
        // here write Frame 2 cleanly with LPC + wasted bits (2 wasted bits)
        streamOut.write(
            buildFlacFrame((blockSize * 2).toLong(), blockSize, sampleRate, channelAssignment = 1, bps = 24) { w ->
                // Subframe 0: LPC order 1, wastedBits = 2 (unary 1 -> 1+1=2), effective bps = 22
                val eff = IntArray(blockSize) { i -> f2L[i] shr 2 }
                w.writeBits(0, 1)
                w.writeBits(32, 6) // LPC order 1 (32 + (order - 1))
                w.writeBits(1, 1) // has wasted bits
                w.writeUnary(1) // wastedBits = 1 + 1 = 2
                w.writeBits(eff[0].toLong() and 0x3FFFFFL, 22) // warmup[0]
                w.writeBits(4, 4) // qlpPrecision - 1 = 4 -> 5-bit coeffs
                w.writeBits(0, 5) // qlpShift = 0
                w.writeBits(1, 5) // qlpCoeff[0] = 1
                w.writeBits(0, 2) // Rice method 0
                w.writeBits(0, 4) // partition order 0
                w.writeBits(10, 4) // riceParam = 10
                for (i in 1 until blockSize) {
                    val res = eff[i] - eff[i - 1]
                    val folded = if (res >= 0) (res shl 1) else ((-res shl 1) - 1)
                    val q = folded ushr 10
                    val r = folded and 0x3FF
                    w.writeUnary(q)
                    w.writeBits(r.toLong(), 10)
                }

                // Subframe 1: CONSTANT
                w.writeBits(0, 1)
                w.writeBits(0, 6)
                w.writeBits(0, 1)
                w.writeBits(f2R[0].toLong() and 0xFFFFFFL, 24)
            }
        )

        val flacBytes = streamOut.toByteArray()
        val input = ByteArrayInputStream(flacBytes)
        val meta = FlacStreamDecoder.parseMetadata(input)
        assertNotNull(meta)
        meta!!
        assertEquals(sampleRate, meta.sampleRateHz)
        assertEquals(2, meta.channelCount)
        assertEquals(24, meta.bitsPerSample)
        assertEquals(totalSamples, meta.totalSamples)

        val decoder = FlacStreamDecoder(input, meta, meta.firstFrameOffset)

        val dec0 = decoder.decodeNextFrame()!!
        assertEquals(0L, dec0.sampleNumber)
        assertEquals(24, dec0.bitsPerSample)
        assertEquals(blockSize * 2 * 3, dec0.pcmByteLength)
        for (i in 0 until blockSize) {
            assertEquals("f0 L[$i]", f0L[i], readSigned24Le(dec0.pcmBytes, i * 2))
            assertEquals("f0 R[$i]", f0R[i], readSigned24Le(dec0.pcmBytes, i * 2 + 1))
        }

        val dec1 = decoder.decodeNextFrame()!!
        assertEquals(blockSize.toLong(), dec1.sampleNumber)
        for (i in 0 until blockSize) {
            assertEquals("f1 L[$i]", f1L[i], readSigned24Le(dec1.pcmBytes, i * 2))
            assertEquals("f1 R[$i]", f1R[i], readSigned24Le(dec1.pcmBytes, i * 2 + 1))
        }

        val dec2 = decoder.decodeNextFrame()!!
        assertEquals((blockSize * 2).toLong(), dec2.sampleNumber)
        for (i in 0 until blockSize) {
            assertEquals("f2 L[$i]", f2L[i], readSigned24Le(dec2.pcmBytes, i * 2))
            assertEquals("f2 R[$i]", f2R[i], readSigned24Le(dec2.pcmBytes, i * 2 + 1))
        }

        assertEquals(null, decoder.decodeNextFrame())
    }

    @Test
    fun parsesId3v2TaggedFlacWithFooterAndResyncsAfterFalseSync() {
        val payload = ByteArrayOutputStream()
        // ID3v2.4 header with footer flag (0x10) and size = 12 bytes + 10-byte footer
        payload.write(byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 4, 0, 0x10, 0, 0, 0, 12))
        payload.write(ByteArray(12) { 0x41 }) // ID3 body
        payload.write("3DI".toByteArray(Charsets.US_ASCII) + ByteArray(7) { 0 }) // ID3 footer (10 bytes)

        payload.write("fLaC".toByteArray(Charsets.US_ASCII))
        payload.write(buildStreamInfoBlock(32, 32, 48000, 2, 24, 32L, isLast = true))

        // Inject garbage + false frame sync before actual valid frame
        payload.write(byteArrayOf(0x11, 0xFF.toByte(), 0xF8.toByte(), 0x55, 0x22, 0xFF.toByte(), 0xF9.toByte(), 0x00))

        payload.write(
            buildFlacFrame(0L, 32, 48000, channelAssignment = 1, bps = 24) { w ->
                for (ch in 0..1) {
                    w.writeBits(0, 1)
                    w.writeBits(0, 6) // CONSTANT
                    w.writeBits(0, 1)
                    w.writeBits((123456 * (ch + 1)).toLong(), 24)
                }
            }
        )

        val input = ByteArrayInputStream(payload.toByteArray())
        val meta = FlacStreamDecoder.parseMetadata(input)
        assertNotNull(meta)
        val decoder = FlacStreamDecoder(input, meta!!, meta.firstFrameOffset)
        val frame = decoder.decodeNextFrame()
        assertNotNull(frame)
        assertEquals(123456, readSigned24Le(frame!!.pcmBytes, 0))
        assertEquals(246912, readSigned24Le(frame.pcmBytes, 1))
    }

    @Test
    fun floatValidationRejectsQuietIntroThen256xOverdriveAndMislabeledInt16() {
        fun floatsToLeBytes(floats: FloatArray): ByteArray {
            val bb = ByteBuffer.allocate(floats.size * 4).order(ByteOrder.LITTLE_ENDIAN)
            floats.forEach { bb.putFloat(it) }
            return bb.array()
        }

        // 1. Silent intro must return INSUFFICIENT_SIGNAL, NOT VALID!
        val silence = floatsToLeBytes(FloatArray(64) { 0f })
        assertEquals(
            AudioTrackOutputHelper.FloatPcmValidationResult.INSUFFICIENT_SIGNAL,
            AudioTrackOutputHelper.validateNormalizedFloatPcm(silence, silence.size)
        )

        // 2. Clean normalized 24-bit float sine wave returns VALID and passes overflow guard
        val clean = floatsToLeBytes(FloatArray(128) { i -> (0.85 * sin(i * 0.2)).toFloat() })
        assertEquals(
            AudioTrackOutputHelper.FloatPcmValidationResult.VALID,
            AudioTrackOutputHelper.validateNormalizedFloatPcm(clean, clean.size)
        )
        assertFalse(AudioTrackOutputHelper.hasFloatOverflowOrCorruption(clean, clean.size))

        // 3. 256x-overdriven 24-bit-as-16-bit float output (e.g. loud section after quiet intro) -> INVALID / overflow
        val overdriven = floatsToLeBytes(FloatArray(128) { i -> (0.015f * 256f) * sin(i * 0.2).toFloat() })
        assertEquals(
            AudioTrackOutputHelper.FloatPcmValidationResult.INVALID,
            AudioTrackOutputHelper.validateNormalizedFloatPcm(overdriven, overdriven.size)
        )
        assertTrue(AudioTrackOutputHelper.hasFloatOverflowOrCorruption(overdriven, overdriven.size))

        // 4. Mislabeled int16 bytes interpreted as float (denormals) -> INVALID / corruption
        val mislabeledInt16 = ByteArray(128 * 4) { i -> ((i * 73) and 0x7F).toByte() }
        assertEquals(
            AudioTrackOutputHelper.FloatPcmValidationResult.INVALID,
            AudioTrackOutputHelper.validateNormalizedFloatPcm(mislabeledInt16, mislabeledInt16.size)
        )
        assertTrue(AudioTrackOutputHelper.hasFloatOverflowOrCorruption(mislabeledInt16, mislabeledInt16.size))

        // 5. NaN / Infinity -> INVALID / corruption
        val nanBytes = floatsToLeBytes(FloatArray(32) { i -> if (i == 10) Float.NaN else 0.1f })
        assertEquals(
            AudioTrackOutputHelper.FloatPcmValidationResult.INVALID,
            AudioTrackOutputHelper.validateNormalizedFloatPcm(nanBytes, nanBytes.size)
        )
        assertTrue(AudioTrackOutputHelper.hasFloatOverflowOrCorruption(nanBytes, nanBytes.size))
    }
}
