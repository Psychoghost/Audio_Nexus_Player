package com.example.audio

import java.io.EOFException
import java.io.InputStream
import kotlin.math.abs

data class FlacSeekPoint(
    val sampleNumber: Long,
    val streamOffset: Long,
    val frameSamples: Int
)

data class FlacStreamMetadata(
    val minBlockSize: Int,
    val maxBlockSize: Int,
    val minFrameSize: Int,
    val maxFrameSize: Int,
    val sampleRateHz: Int,
    val channelCount: Int,
    val bitsPerSample: Int,
    val totalSamples: Long,
    val firstFrameOffset: Long,
    val seekPoints: List<FlacSeekPoint>
)

data class FlacDecodedFrame(
    val sampleNumber: Long,
    val blockSize: Int,
    val sampleRateHz: Int,
    val channelCount: Int,
    val bitsPerSample: Int,
    val pcmBytes: ByteArray,
    val pcmByteLength: Int
)

/**
 * Pure-Kotlin RFC 9639–compliant streaming FLAC decoder for 8/16/24/32-bit PCM audio.
 *
 * Eliminates OEM/Android MediaCodec 24-bit FLAC truncation and ENCODING_PCM_FLOAT overgain
 * distortion by decoding frames directly in 64-bit-safe integer arithmetic and emitting
 * exact Little-Endian PCM at the file's true bit depth and sample rate.
 */
class FlacStreamDecoder(
    private val input: InputStream,
    val metadata: FlacStreamMetadata,
    startStreamByteOffset: Long = metadata.firstFrameOffset
) {
    companion object {
        private val CRC8_TABLE = IntArray(256).also { table ->
            val poly = 0x07
            for (i in 0 until 256) {
                var crc = i
                for (b in 0 until 8) {
                    crc = if ((crc and 0x80) != 0) ((crc shl 1) xor poly) and 0xFF else (crc shl 1) and 0xFF
                }
                table[i] = crc
            }
        }

        private val CRC16_TABLE = IntArray(256).also { table ->
            val poly = 0x8005
            for (i in 0 until 256) {
                var crc = i shl 8
                for (b in 0 until 8) {
                    crc = if ((crc and 0x8000) != 0) ((crc shl 1) xor poly) and 0xFFFF else (crc shl 1) and 0xFFFF
                }
                table[i] = crc
            }
        }

        private val SAMPLE_RATE_TABLE = intArrayOf(
            0, 88200, 176400, 192000,
            8000, 16000, 22050, 24000,
            32000, 44100, 48000, 96000
        )

        private val BITS_PER_SAMPLE_TABLE = intArrayOf(0, 8, 12, -1, 16, 20, 24, 32)

        /**
         * Parses leading ID3v2 (if any), `fLaC` magic, STREAMINFO, and SEEKTABLE blocks.
         * Leaves [input] positioned right at the start of the first audio frame (unless error).
         */
        fun parseMetadata(input: InputStream): FlacStreamMetadata? {
            var offset = 0L
            val magic = ByteArray(4)
            if (readFully(input, magic, 0, 4) < 4) return null
            offset += 4L

            if (magic[0].toInt() == 'I'.code && magic[1].toInt() == 'D'.code && magic[2].toInt() == '3'.code) {
                val restId3 = ByteArray(6)
                if (readFully(input, restId3, 0, 6) < 6) return null
                offset += 6L
                val hasFooter = (restId3[1].toInt() and 0x10) != 0
                // Header is magic[0..3] ("ID3", verMajor) + restId3[0..5] (verMinor, flags, 4-byte syncsafe size)
                val id3Size = ((restId3[2].toInt() and 0x7F) shl 21) or
                    ((restId3[3].toInt() and 0x7F) shl 14) or
                    ((restId3[4].toInt() and 0x7F) shl 7) or
                    (restId3[5].toInt() and 0x7F)
                val toSkip = id3Size.toLong() + (if (hasFooter) 10L else 0L)
                offset += skipExact(input, toSkip)
                if (readFully(input, magic, 0, 4) < 4) return null
                offset += 4L
            }

            if (magic[0].toInt() != 'f'.code ||
                magic[1].toInt() != 'L'.code ||
                magic[2].toInt() != 'a'.code ||
                magic[3].toInt() != 'C'.code
            ) {
                return null
            }

            var minBlockSize = 4096
            var maxBlockSize = 4096
            var minFrameSize = 0
            var maxFrameSize = 0
            var sampleRateHz = 0
            var channels = 2
            var bitsPerSample = 16
            var totalSamples = 0L
            var hasStreamInfo = false
            val seekPoints = ArrayList<FlacSeekPoint>()

            val blockHdr = ByteArray(4)
            var guard = 0
            while (guard < 128) {
                guard++
                if (readFully(input, blockHdr, 0, 4) < 4) break
                offset += 4L
                val isLast = (blockHdr[0].toInt() and 0x80) != 0
                val blockType = blockHdr[0].toInt() and 0x7F
                val blockSize = ((blockHdr[1].toInt() and 0xFF) shl 16) or
                    ((blockHdr[2].toInt() and 0xFF) shl 8) or
                    (blockHdr[3].toInt() and 0xFF)

                if (blockType == 0 && blockSize >= 34) {
                    val si = ByteArray(34)
                    val r = readFully(input, si, 0, 34)
                    offset += r
                    if (r == 34) {
                        minBlockSize = ((si[0].toInt() and 0xFF) shl 8) or (si[1].toInt() and 0xFF)
                        maxBlockSize = ((si[2].toInt() and 0xFF) shl 8) or (si[3].toInt() and 0xFF)
                        minFrameSize = ((si[4].toInt() and 0xFF) shl 16) or
                            ((si[5].toInt() and 0xFF) shl 8) or
                            (si[6].toInt() and 0xFF)
                        maxFrameSize = ((si[7].toInt() and 0xFF) shl 16) or
                            ((si[8].toInt() and 0xFF) shl 8) or
                            (si[9].toInt() and 0xFF)
                        var packed = 0L
                        for (i in 10..17) {
                            packed = (packed shl 8) or (si[i].toLong() and 0xFFL)
                        }
                        sampleRateHz = ((packed ushr 44) and 0xFFFFFL).toInt()
                        channels = (((packed ushr 41) and 0x7L).toInt()) + 1
                        bitsPerSample = (((packed ushr 36) and 0x1FL).toInt()) + 1
                        totalSamples = packed and 0xFFFFFFFFFL
                        hasStreamInfo = sampleRateHz > 0
                    }
                    if (blockSize > r) {
                        offset += skipExact(input, (blockSize - r).toLong())
                    }
                } else if (blockType == 3 && blockSize >= 18) {
                    val spBuf = ByteArray(18)
                    val count = blockSize / 18
                    var consumed = 0
                    for (p in 0 until count) {
                        val r = readFully(input, spBuf, 0, 18)
                        offset += r
                        consumed += r
                        if (r < 18) break
                        var sampleNum = 0L
                        var streamOff = 0L
                        for (j in 0..7) {
                            sampleNum = (sampleNum shl 8) or (spBuf[j].toLong() and 0xFFL)
                        }
                        for (j in 8..15) {
                            streamOff = (streamOff shl 8) or (spBuf[j].toLong() and 0xFFL)
                        }
                        val frameSamples = ((spBuf[16].toInt() and 0xFF) shl 8) or (spBuf[17].toInt() and 0xFF)
                        if (sampleNum != -1L && frameSamples > 0 && streamOff >= 0L) {
                            seekPoints.add(FlacSeekPoint(sampleNum, streamOff, frameSamples))
                        }
                    }
                    if (blockSize > consumed) {
                        offset += skipExact(input, (blockSize - consumed).toLong())
                    }
                } else {
                    offset += skipExact(input, blockSize.toLong())
                }

                if (isLast) break
            }

            if (!hasStreamInfo || channels !in 1..8 || bitsPerSample !in 4..32) return null

            return FlacStreamMetadata(
                minBlockSize = minBlockSize.coerceAtLeast(16),
                maxBlockSize = maxBlockSize.coerceAtLeast(16),
                minFrameSize = minFrameSize,
                maxFrameSize = maxFrameSize,
                sampleRateHz = sampleRateHz,
                channelCount = channels,
                bitsPerSample = bitsPerSample,
                totalSamples = totalSamples,
                firstFrameOffset = offset,
                seekPoints = seekPoints
            )
        }

        private fun readFully(input: InputStream, buf: ByteArray, off: Int, len: Int): Int {
            var total = 0
            while (total < len) {
                val r = input.read(buf, off + total, len - total)
                if (r <= 0) break
                total += r
            }
            return total
        }

        private fun skipExact(input: InputStream, bytesToSkip: Long): Long {
            if (bytesToSkip <= 0L) return 0L
            var skipped = 0L
            val scratch = ByteArray(4096)
            while (skipped < bytesToSkip) {
                val rem = bytesToSkip - skipped
                val s = input.skip(rem)
                if (s > 0L) {
                    skipped += s
                } else {
                    val r = input.read(scratch, 0, rem.coerceAtMost(scratch.size.toLong()).toInt())
                    if (r <= 0) break
                    skipped += r
                }
            }
            return skipped
        }
    }

    private val ioBuf = ByteArray(65536)
    private var ioPos = 0
    private var ioLimit = 0
    private var bitBuf = 0
    private var bitsLeft = 0
    private var crc8 = 0
    private var crc16 = 0
    private var bytesConsumed: Long = startStreamByteOffset
    private var cumulativeSampleIndex: Long = 0L

    private val maxCh = metadata.channelCount.coerceIn(1, 8)
    private val initialCap = metadata.maxBlockSize.coerceIn(256, 65536)
    private var channelBuffers = Array(maxCh) { IntArray(initialCap) }
    private var outputBytes = ByteArray(initialCap * maxCh * 4)
    private val qlpCoeffs = IntArray(32)

    val currentByteOffset: Long
        get() = bytesConsumed

    private fun ensureFilled(): Boolean {
        if (ioPos < ioLimit) return true
        val n = input.read(ioBuf, 0, ioBuf.size)
        if (n <= 0) {
            ioPos = 0
            ioLimit = 0
            return false
        }
        ioPos = 0
        ioLimit = n
        return true
    }

    private fun readRawByte(): Int {
        if (!ensureFilled()) return -1
        val b = ioBuf[ioPos++].toInt() and 0xFF
        bytesConsumed++
        crc8 = CRC8_TABLE[(crc8 xor b) and 0xFF]
        crc16 = ((crc16 shl 8) and 0xFFFF) xor CRC16_TABLE[((crc16 ushr 8) xor b) and 0xFF]
        return b
    }

    private fun readRawByteEof(): Int {
        val b = readRawByte()
        if (b < 0) throw EOFException("Unexpected EOF in FLAC stream")
        return b
    }

    private fun alignToByte() {
        bitsLeft = 0
        bitBuf = 0
    }

    private fun readBits(count: Int): Int {
        if (count == 0) return 0
        var rem = count
        var acc = 0
        while (rem > 0) {
            if (bitsLeft == 0) {
                bitBuf = readRawByteEof()
                bitsLeft = 8
            }
            val take = if (rem < bitsLeft) rem else bitsLeft
            val shift = bitsLeft - take
            val mask = (1 shl take) - 1
            acc = (acc shl take) or ((bitBuf ushr shift) and mask)
            bitsLeft = shift
            rem -= take
        }
        return acc
    }

    private fun readSignedBits(count: Int): Int {
        if (count == 0) return 0
        val u = readBits(count)
        if (count >= 32) return u
        val shift = 32 - count
        return (u shl shift) shr shift
    }

    private fun readUnary(): Int {
        var count = 0
        while (true) {
            if (bitsLeft == 0) {
                val b = readRawByteEof()
                if (b == 0) {
                    count += 8
                    continue
                }
                val lz = Integer.numberOfLeadingZeros(b) - 24
                count += lz
                bitBuf = b
                bitsLeft = 8 - lz - 1
                return count
            } else {
                val mask = (1 shl bitsLeft) - 1
                val rem = bitBuf and mask
                if (rem == 0) {
                    count += bitsLeft
                    bitsLeft = 0
                } else {
                    val lz = Integer.numberOfLeadingZeros(rem) - (32 - bitsLeft)
                    count += lz
                    bitsLeft -= (lz + 1)
                    return count
                }
            }
        }
    }

    private fun readUtf8Uint64(): Long {
        val v0 = readBits(8)
        if ((v0 and 0x80) == 0) return v0.toLong()
        if ((v0 and 0xC0) == 0x80 || v0 == 0xFF) throw IllegalStateException("Invalid FLAC UTF-8 prefix")
        var mask = 0x40
        var extraBytes = 0
        var valueMask = 0x3F
        while ((v0 and mask) != 0) {
            extraBytes++
            mask = mask ushr 1
            valueMask = valueMask ushr 1
            if (extraBytes > 6) throw IllegalStateException("Invalid FLAC UTF-8 header")
        }
        var result = (v0 and valueMask).toLong()
        for (i in 0 until extraBytes) {
            val c = readBits(8)
            if ((c and 0xC0) != 0x80) throw IllegalStateException("Invalid FLAC UTF-8 continuation")
            result = (result shl 6) or (c and 0x3F).toLong()
        }
        return result
    }

    private fun compactAndFill(): Boolean {
        val remaining = ioLimit - ioPos
        if (remaining > 0 && ioPos > 0) {
            System.arraycopy(ioBuf, ioPos, ioBuf, 0, remaining)
        }
        ioPos = 0
        ioLimit = remaining.coerceAtLeast(0)
        while (ioLimit < 64) {
            val n = input.read(ioBuf, ioLimit, ioBuf.size - ioLimit)
            if (n <= 0) break
            ioLimit += n
        }
        return ioLimit > 0
    }

    private fun findFrameSyncAndParseHeader(): DecodedFrameHeader? {
        alignToByte()
        var prev = readRawByte()
        if (prev < 0) return null

        while (true) {
            if (prev == 0xFF) {
                val b1 = readRawByte()
                if (b1 < 0) return null
                // Sync code: 11111111 111110xx (bits 1..0 = reserved 0 + blocking strategy)
                if ((b1 and 0xFC) == 0xF8) {
                    if (ioLimit - ioPos < 32) {
                        compactAndFill()
                    }
                    val rollbackIoPos = ioPos
                    val rollbackBytesConsumed = bytesConsumed

                    // Reset CRCs to include exact sync bytes [0xFF, b1]
                    crc8 = 0
                    crc16 = 0
                    crc8 = CRC8_TABLE[(crc8 xor 0xFF) and 0xFF]
                    crc8 = CRC8_TABLE[(crc8 xor b1) and 0xFF]
                    crc16 = ((crc16 shl 8) and 0xFFFF) xor CRC16_TABLE[((crc16 ushr 8) xor 0xFF) and 0xFF]
                    crc16 = ((crc16 shl 8) and 0xFFFF) xor CRC16_TABLE[((crc16 ushr 8) xor b1) and 0xFF]

                    val parsed = try {
                        parseRemainingFrameHeader(blockingStrategy = b1 and 0x01)
                    } catch (_: EOFException) {
                        null
                    } catch (_: Throwable) {
                        null
                    }
                    if (parsed != null) return parsed

                    // False sync: rewind cursor right back to after [0xFF, b1] so no real sync is ever swallowed
                    ioPos = rollbackIoPos
                    bytesConsumed = rollbackBytesConsumed
                    alignToByte()
                }
                prev = b1
            } else {
                prev = readRawByte()
                if (prev < 0) return null
            }
        }
    }

    private data class DecodedFrameHeader(
        val blockingStrategy: Int,
        val blockSize: Int,
        val sampleRateHz: Int,
        val channelAssignment: Int,
        val channels: Int,
        val bitsPerSample: Int,
        val sampleNumber: Long
    )

    private fun parseRemainingFrameHeader(blockingStrategy: Int): DecodedFrameHeader? {
        val b2 = readBits(8)
        val b3 = readBits(8)

        val blockSizeCode = (b2 ushr 4) and 0x0F
        val sampleRateCode = b2 and 0x0F
        val channelAssign = (b3 ushr 4) and 0x0F
        val sampleSizeCode = (b3 ushr 1) and 0x07
        val reservedBit = b3 and 0x01

        if (reservedBit != 0 || blockSizeCode == 0 || sampleRateCode == 15 || sampleSizeCode == 3) {
            return null
        }

        val channels = when (channelAssign) {
            in 0..7 -> channelAssign + 1
            8, 9, 10 -> 2
            else -> return null
        }
        if (channels != metadata.channelCount) {
            return null
        }

        val bps = if (sampleSizeCode == 0) {
            metadata.bitsPerSample
        } else {
            BITS_PER_SAMPLE_TABLE[sampleSizeCode]
        }
        if (bps <= 0 || bps > 32) return null

        val frameOrSampleNumber = readUtf8Uint64()

        val blockSize = when (blockSizeCode) {
            1 -> 192
            in 2..5 -> 576 shl (blockSizeCode - 2)
            6 -> readBits(8) + 1
            7 -> readBits(16) + 1
            in 8..15 -> 256 shl (blockSizeCode - 8)
            else -> return null
        }
        if (blockSize <= 0 || blockSize > 65535) return null

        val sampleRateHz = when (sampleRateCode) {
            0 -> metadata.sampleRateHz
            in 1..11 -> SAMPLE_RATE_TABLE[sampleRateCode]
            12 -> readBits(8) * 1000
            13 -> readBits(16)
            14 -> readBits(16) * 10
            else -> return null
        }
        if (sampleRateHz <= 0) return null

        val computedHeaderCrc8 = crc8
        val expectedHeaderCrc8 = readBits(8)
        if (computedHeaderCrc8 != expectedHeaderCrc8) {
            return null
        }

        val resolvedSampleNumber = if (blockingStrategy == 1) {
            frameOrSampleNumber
        } else {
            frameOrSampleNumber * metadata.maxBlockSize.toLong()
        }

        return DecodedFrameHeader(
            blockingStrategy = blockingStrategy,
            blockSize = blockSize,
            sampleRateHz = sampleRateHz,
            channelAssignment = channelAssign,
            channels = channels,
            bitsPerSample = bps,
            sampleNumber = resolvedSampleNumber
        )
    }

    /**
     * Decodes the next valid FLAC frame from [input] into Little-Endian PCM bytes matching
     * the frame's exact bit depth (8/16/24/32-bit). Returns null cleanly on EOF.
     */
    fun decodeNextFrame(): FlacDecodedFrame? {
        while (true) {
            val header = findFrameSyncAndParseHeader() ?: return null
            val blockSize = header.blockSize
            val channels = header.channels
            val bps = header.bitsPerSample

            if (channelBuffers[0].size < blockSize) {
                channelBuffers = Array(maxCh) { IntArray(blockSize) }
            }

            try {
                for (ch in 0 until channels) {
                    val isSide = (header.channelAssignment == 8 && ch == 1) ||
                        (header.channelAssignment == 9 && ch == 0) ||
                        (header.channelAssignment == 10 && ch == 1)
                    val subBps = if (isSide) bps + 1 else bps
                    decodeSubframe(channelBuffers[ch], blockSize, subBps)
                }

                alignToByte()
                val computedCrc16 = crc16
                val expectedCrc16 = readBits(16)
                if (computedCrc16 != expectedCrc16) {
                    // Corrupt frame or rare false sync; continue searching for next valid frame
                    continue
                }

                // Channel decorrelation for joint stereo modes
                if (channels == 2) {
                    val ch0 = channelBuffers[0]
                    val ch1 = channelBuffers[1]
                    when (header.channelAssignment) {
                        8 -> { // Left / Side -> Right = Left - Side
                            for (i in 0 until blockSize) {
                                ch1[i] = (ch0[i].toLong() - ch1[i].toLong()).toInt()
                            }
                        }
                        9 -> { // Side / Right -> Left = Right + Side
                            for (i in 0 until blockSize) {
                                ch0[i] = (ch1[i].toLong() + ch0[i].toLong()).toInt()
                            }
                        }
                        10 -> { // Mid / Side
                            for (i in 0 until blockSize) {
                                val side = ch1[i].toLong()
                                val mid = (ch0[i].toLong() shl 1) + (side and 1L)
                                ch0[i] = ((mid + side) shr 1).toInt()
                                ch1[i] = ((mid - side) shr 1).toInt()
                            }
                        }
                    }
                }

                val outBps = when {
                    bps <= 8 -> 8
                    bps <= 16 -> 16
                    bps <= 24 -> 24
                    else -> 32
                }
                val bytesPerSample = outBps / 8
                val requiredBytes = blockSize * channels * bytesPerSample
                if (outputBytes.size < requiredBytes) {
                    outputBytes = ByteArray(requiredBytes)
                }

                val shiftUp = outBps - bps
                var outIdx = 0
                when (outBps) {
                    8 -> {
                        for (i in 0 until blockSize) {
                            for (ch in 0 until channels) {
                                val s = channelBuffers[ch][i] shl shiftUp
                                outputBytes[outIdx++] = ((s + 128) and 0xFF).toByte()
                            }
                        }
                    }
                    16 -> {
                        for (i in 0 until blockSize) {
                            for (ch in 0 until channels) {
                                val s = channelBuffers[ch][i] shl shiftUp
                                outputBytes[outIdx++] = (s and 0xFF).toByte()
                                outputBytes[outIdx++] = ((s ushr 8) and 0xFF).toByte()
                            }
                        }
                    }
                    24 -> {
                        for (i in 0 until blockSize) {
                            for (ch in 0 until channels) {
                                val s = channelBuffers[ch][i] shl shiftUp
                                outputBytes[outIdx++] = (s and 0xFF).toByte()
                                outputBytes[outIdx++] = ((s ushr 8) and 0xFF).toByte()
                                outputBytes[outIdx++] = ((s ushr 16) and 0xFF).toByte()
                            }
                        }
                    }
                    else -> {
                        for (i in 0 until blockSize) {
                            for (ch in 0 until channels) {
                                val s = channelBuffers[ch][i] shl shiftUp
                                outputBytes[outIdx++] = (s and 0xFF).toByte()
                                outputBytes[outIdx++] = ((s ushr 8) and 0xFF).toByte()
                                outputBytes[outIdx++] = ((s ushr 16) and 0xFF).toByte()
                                outputBytes[outIdx++] = ((s ushr 24) and 0xFF).toByte()
                            }
                        }
                    }
                }

                val frameStartSample = if (header.sampleNumber >= 0L) header.sampleNumber else cumulativeSampleIndex
                cumulativeSampleIndex = frameStartSample + blockSize

                return FlacDecodedFrame(
                    sampleNumber = frameStartSample,
                    blockSize = blockSize,
                    sampleRateHz = header.sampleRateHz,
                    channelCount = channels,
                    bitsPerSample = outBps,
                    pcmBytes = outputBytes,
                    pcmByteLength = requiredBytes
                )
            } catch (_: EOFException) {
                return null
            } catch (_: Throwable) {
                // Resync to next valid frame if a block is truncated/corrupted
                alignToByte()
            }
        }
    }

    /**
     * Reads only the next valid FLAC frame header without full sample packing (fast for post-seek calibration).
     */
    fun peekNextFrameSampleNumber(): Long? {
        val header = findFrameSyncAndParseHeader() ?: return null
        return header.sampleNumber
    }

    private fun decodeSubframe(out: IntArray, blockSize: Int, subBps: Int) {
        val pad = readBits(1)
        if (pad != 0) throw IllegalStateException("Non-zero subframe padding bit")
        val type = readBits(6)
        val hasWastedBits = readBits(1) == 1
        val wastedBits = if (hasWastedBits) readUnary() + 1 else 0
        if (wastedBits >= subBps) throw IllegalStateException("Invalid wasted bits count: $wastedBits")
        val effBps = subBps - wastedBits

        when {
            type == 0 -> { // CONSTANT
                val c = readSignedBits(effBps)
                for (i in 0 until blockSize) out[i] = c
            }
            type == 1 -> { // VERBATIM
                for (i in 0 until blockSize) out[i] = readSignedBits(effBps)
            }
            type in 8..12 -> { // FIXED
                val order = type - 8
                if (order > blockSize) throw IllegalStateException("Fixed order $order > blockSize $blockSize")
                for (i in 0 until order) out[i] = readSignedBits(effBps)
                decodeResidual(out, blockSize, order)
                when (order) {
                    0 -> Unit
                    1 -> {
                        for (i in 1 until blockSize) {
                            out[i] = (out[i].toLong() + out[i - 1].toLong()).toInt()
                        }
                    }
                    2 -> {
                        for (i in 2 until blockSize) {
                            val p = 2L * out[i - 1].toLong() - out[i - 2].toLong()
                            out[i] = (out[i].toLong() + p).toInt()
                        }
                    }
                    3 -> {
                        for (i in 3 until blockSize) {
                            val p = 3L * out[i - 1].toLong() - 3L * out[i - 2].toLong() + out[i - 3].toLong()
                            out[i] = (out[i].toLong() + p).toInt()
                        }
                    }
                    4 -> {
                        for (i in 4 until blockSize) {
                            val p = 4L * out[i - 1].toLong() -
                                6L * out[i - 2].toLong() +
                                4L * out[i - 3].toLong() -
                                out[i - 4].toLong()
                            out[i] = (out[i].toLong() + p).toInt()
                        }
                    }
                }
            }
            type in 32..63 -> { // LPC
                val order = (type and 0x1F) + 1
                if (order > blockSize) throw IllegalStateException("LPC order $order > blockSize $blockSize")
                for (i in 0 until order) out[i] = readSignedBits(effBps)
                val qlpPrecMinus1 = readBits(4)
                if (qlpPrecMinus1 == 15) throw IllegalStateException("Invalid QLP precision 15")
                val qlpPrecision = qlpPrecMinus1 + 1
                val qlpShift = readSignedBits(5)
                for (j in 0 until order) {
                    qlpCoeffs[j] = readSignedBits(qlpPrecision)
                }
                decodeResidual(out, blockSize, order)

                for (i in order until blockSize) {
                    var sum = 0L
                    for (j in 0 until order) {
                        sum += qlpCoeffs[j].toLong() * out[i - 1 - j].toLong()
                    }
                    val predicted = if (qlpShift >= 0) (sum shr qlpShift) else (sum shl abs(qlpShift))
                    out[i] = (predicted + out[i].toLong()).toInt()
                }
            }
            else -> throw IllegalStateException("Reserved/unsupported FLAC subframe type: $type")
        }

        if (wastedBits > 0) {
            for (i in 0 until blockSize) {
                out[i] = out[i] shl wastedBits
            }
        }
    }

    private fun decodeResidual(out: IntArray, blockSize: Int, predictorOrder: Int) {
        val method = readBits(2)
        if (method > 1) throw IllegalStateException("Reserved residual coding method $method")
        val paramBits = if (method == 0) 4 else 5
        val escapeParam = if (method == 0) 15 else 31

        val partitionOrder = readBits(4)
        val numPartitions = 1 shl partitionOrder
        if (blockSize % numPartitions != 0) {
            throw IllegalStateException("Invalid partition order $partitionOrder for blockSize $blockSize")
        }
        val basePartitionSamples = blockSize ushr partitionOrder
        if (basePartitionSamples < predictorOrder) {
            throw IllegalStateException("Partition smaller than predictor order")
        }

        var sampleIdx = predictorOrder
        for (p in 0 until numPartitions) {
            val count = if (p == 0) basePartitionSamples - predictorOrder else basePartitionSamples
            val riceParam = readBits(paramBits)
            if (riceParam == escapeParam) {
                val unencodedBits = readBits(5)
                if (unencodedBits == 0) {
                    for (k in 0 until count) out[sampleIdx++] = 0
                } else {
                    for (k in 0 until count) out[sampleIdx++] = readSignedBits(unencodedBits)
                }
            } else {
                for (k in 0 until count) {
                    val q = readUnary().toLong()
                    val r = if (riceParam > 0) readBits(riceParam).toLong() else 0L
                    val folded = (q shl riceParam) or r
                    val signedVal = if ((folded and 1L) == 0L) (folded ushr 1) else -(folded ushr 1) - 1L
                    out[sampleIdx++] = signedVal.toInt()
                }
            }
        }
    }
}
