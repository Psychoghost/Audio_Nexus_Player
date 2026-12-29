package com.example.util

import android.content.Context
import android.media.AudioFormat
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import com.example.model.AudioTrackItem
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.pow
import kotlin.math.roundToInt

data class InspectedAudioMetadata(
    val format: String,
    val sampleRateHz: Int,
    val bitsPerSample: Int,
    val isFloatPcm: Boolean = false,
    val bitrateBps: Int = 0,
    val channelCount: Int = 2,
    val durationMs: Long = 0L,
    val fileSizeBytes: Long = 0L,
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val trackNumber: Int? = null
)

data class ContainerHeaderInfo(
    val detectedFormat: String,
    val sampleRateHz: Int = 0,
    val bitsPerSample: Int = 0,
    val isFloatPcm: Boolean = false,
    val bitrateBps: Int = 0,
    val channelCount: Int = 0,
    val durationMs: Long = 0L,
    val audioDataOffset: Long = 0L,
    val audioDataSize: Long = 0L
)

object AudioFileInspector {
    private const val TAG = "AudioFileInspector"

    /**
     * Queries exact byte size for any file:// or content:// URI.
     */
    fun queryFileSize(context: Context, uri: Uri, rawPath: String? = null): Long {
        if (!rawPath.isNullOrBlank()) {
            try {
                val f = File(rawPath)
                if (f.exists() && f.isFile) {
                    val len = f.length()
                    if (len > 0L) return len
                }
            } catch (_: Throwable) {}
        }
        if (uri.scheme.equals("file", ignoreCase = true)) {
            uri.path?.let { path ->
                try {
                    val f = File(path)
                    if (f.exists()) return f.length()
                } catch (_: Throwable) {}
            }
        }
        try {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (idx >= 0 && !cursor.isNull(idx)) {
                        val size = cursor.getLong(idx)
                        if (size > 0L) return size
                    }
                }
            }
        } catch (_: Throwable) {}
        try {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                if (pfd.statSize > 0L) return pfd.statSize
            }
        } catch (_: Throwable) {}
        return 0L
    }

    /**
     * Fast inspection suitable for batch MediaStore/SAF scans.
     * Parses container headers (WAV, FLAC, AIFF, MP3) directly without heavyweight full decoding,
     * falling back to MediaExtractor when container metadata (such as M4A/ALAC/OPUS) needs codec inspection.
     */
    fun inspectForScan(
        context: Context,
        uri: Uri,
        rawPath: String? = null,
        fileName: String = "",
        mimeType: String = "",
        knownSizeBytes: Long = 0L,
        knownBitrateBps: Int = 0,
        knownDurationMs: Long = 0L,
        runExtractorIfNeeded: Boolean = false
    ): InspectedAudioMetadata {
        val fileSize = if (knownSizeBytes > 0L) knownSizeBytes else queryFileSize(context, uri, rawPath)
        val initialFormat = detectFormatFromNameOrMime(rawPath.takeUnless { it.isNullOrBlank() } ?: fileName, mimeType)

        val headerInfo = openStreamForInspection(context, uri, rawPath)?.use { rawStream ->
            val buf = BufferedInputStream(rawStream, 16384)
            parseContainerHeader(buf, initialFormat, fileSize)
        }

        var format = headerInfo?.detectedFormat?.takeIf { it.isNotBlank() } ?: initialFormat
        var sampleRateHz = headerInfo?.sampleRateHz ?: 0
        var bitsPerSample = headerInfo?.bitsPerSample ?: 0
        var isFloatPcm = headerInfo?.isFloatPcm ?: false
        var channelCount = headerInfo?.channelCount?.takeIf { it > 0 } ?: 2
        var durationMs = when {
            knownDurationMs > 0L -> knownDurationMs
            (headerInfo?.durationMs ?: 0L) > 0L -> headerInfo!!.durationMs
            else -> 0L
        }
        var bitrateBps = when {
            (headerInfo?.bitrateBps ?: 0) > 0 -> headerInfo!!.bitrateBps
            knownBitrateBps > 0 -> knownBitrateBps
            else -> 0
        }

        if (runExtractorIfNeeded && (sampleRateHz <= 0 || bitrateBps <= 0 || format == "AAC" || format == "ALAC" || format == "OGG" || format == "OPUS")) {
            val extracted = extractViaMediaExtractor(context, uri, rawPath)
            if (extracted != null) {
                if (extracted.format.isNotBlank() && extracted.format != "AUDIO") {
                    format = extracted.format
                }
                if (sampleRateHz <= 0 && extracted.sampleRateHz > 0) sampleRateHz = extracted.sampleRateHz
                if (bitsPerSample <= 0 && extracted.bitsPerSample > 0) {
                    bitsPerSample = extracted.bitsPerSample
                    isFloatPcm = extracted.isFloatPcm
                }
                if (extracted.channelCount > 0 && (headerInfo == null || headerInfo.channelCount <= 0)) {
                    channelCount = extracted.channelCount
                }
                if (durationMs <= 0L && extracted.durationMs > 0L) durationMs = extracted.durationMs
                if (bitrateBps <= 0 && extracted.bitrateBps > 0) bitrateBps = extracted.bitrateBps
            }
        }

        bitrateBps = computeTrueBitrateFallback(
            format = format,
            existingBitrateBps = bitrateBps,
            sampleRateHz = sampleRateHz,
            channelCount = channelCount,
            bitsPerSample = bitsPerSample,
            fileSizeBytes = fileSize,
            durationMs = durationMs
        )

        if (bitsPerSample <= 0 && isUncompressedOrLossless(format)) {
            bitsPerSample = 16
        }

        return InspectedAudioMetadata(
            format = format,
            sampleRateHz = sampleRateHz,
            bitsPerSample = bitsPerSample,
            isFloatPcm = isFloatPcm,
            bitrateBps = bitrateBps,
            channelCount = channelCount,
            durationMs = durationMs,
            fileSizeBytes = fileSize
        )
    }

    /**
     * Full deep inspection (container header + MediaExtractor + MediaMetadataRetriever + exact file size).
     * Used when importing individual files, loading the active track, or enriching legacy entries.
     */
    fun inspectTrackFull(
        context: Context,
        uri: Uri,
        rawPath: String? = null,
        displayName: String = "",
        mimeType: String = "",
        knownSizeBytes: Long = 0L,
        knownDurationMs: Long = 0L,
        knownBitrateBps: Int = 0,
        includeTags: Boolean = false
    ): InspectedAudioMetadata {
        val fileSize = if (knownSizeBytes > 0L) knownSizeBytes else queryFileSize(context, uri, rawPath)
        val initialFormat = detectFormatFromNameOrMime(rawPath.takeUnless { it.isNullOrBlank() } ?: displayName, mimeType)

        val headerInfo = openStreamForInspection(context, uri, rawPath)?.use { rawStream ->
            parseContainerHeader(BufferedInputStream(rawStream, 16384), initialFormat, fileSize)
        }

        var format = headerInfo?.detectedFormat?.takeIf { it.isNotBlank() } ?: initialFormat
        var sampleRateHz = headerInfo?.sampleRateHz ?: 0
        var bitsPerSample = headerInfo?.bitsPerSample ?: 0
        var isFloatPcm = headerInfo?.isFloatPcm ?: false
        var channelCount = headerInfo?.channelCount?.takeIf { it > 0 } ?: 0
        var durationMs = when {
            (headerInfo?.durationMs ?: 0L) > 0L -> headerInfo!!.durationMs
            knownDurationMs > 0L -> knownDurationMs
            else -> 0L
        }
        var bitrateBps = when {
            (headerInfo?.bitrateBps ?: 0) > 0 -> headerInfo!!.bitrateBps
            knownBitrateBps > 0 -> knownBitrateBps
            else -> 0
        }

        // Probe MediaExtractor if any key stream metric is still missing or container needs codec MIME refinement (M4A -> ALAC vs AAC, OGG -> OPUS vs Vorbis)
        val needsExtractor = sampleRateHz <= 0 || bitsPerSample <= 0 || channelCount <= 0 || bitrateBps <= 0 || durationMs <= 0L ||
            format == "AAC" || format == "ALAC" || format == "OGG" || format == "OPUS" || format == "MP4" || format == "AUDIO"

        if (needsExtractor) {
            val extracted = extractViaMediaExtractor(context, uri, rawPath)
            if (extracted != null) {
                if (extracted.format.isNotBlank() && extracted.format != "AUDIO") {
                    format = extracted.format
                }
                if (sampleRateHz <= 0 && extracted.sampleRateHz > 0) sampleRateHz = extracted.sampleRateHz
                if (bitsPerSample <= 0 && extracted.bitsPerSample > 0) {
                    bitsPerSample = extracted.bitsPerSample
                    isFloatPcm = extracted.isFloatPcm
                }
                if (channelCount <= 0 && extracted.channelCount > 0) channelCount = extracted.channelCount
                if (bitrateBps <= 0 && extracted.bitrateBps > 0) bitrateBps = extracted.bitrateBps
                if (durationMs <= 0L && extracted.durationMs > 0L) durationMs = extracted.durationMs
            }
        }

        var title: String? = null
        var artist: String? = null
        var album: String? = null
        var trackNumber: Int? = null

        val needsRetriever = includeTags || sampleRateHz <= 0 || bitrateBps <= 0 || durationMs <= 0L || bitsPerSample <= 0
        if (needsRetriever) {
            var retriever: MediaMetadataRetriever? = null
            try {
                retriever = MediaMetadataRetriever()
                var opened = false
                if (!rawPath.isNullOrBlank()) {
                    try {
                        retriever.setDataSource(rawPath)
                        opened = true
                    } catch (_: Throwable) {}
                }
                if (!opened) {
                    try {
                        context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                            retriever.setDataSource(pfd.fileDescriptor)
                            opened = true
                        }
                    } catch (_: Throwable) {}
                }
                if (!opened) {
                    retriever.setDataSource(context, uri)
                }

                if (includeTags) {
                    title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }
                    artist = (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                        ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST))
                        ?.takeIf { it.isNotBlank() }
                    album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.takeIf { it.isNotBlank() }
                    val tr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)
                    trackNumber = tr?.split("/")?.firstOrNull()?.trim()?.toIntOrNull()?.takeIf { it > 0 }
                }

                if (durationMs <= 0L) {
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.takeIf { it > 0L }?.let {
                        durationMs = it
                    }
                }
                if (bitrateBps <= 0) {
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull()?.takeIf { it > 0 }?.let {
                        bitrateBps = it
                    }
                }
                if (sampleRateHz <= 0) {
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)?.toIntOrNull()?.takeIf { it > 0 }?.let {
                        sampleRateHz = it
                    }
                }
                if (bitsPerSample <= 0 || (bitsPerSample == 16 && isUncompressedOrLossless(format))) {
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITS_PER_SAMPLE)?.toIntOrNull()?.takeIf { it > 0 }?.let {
                        bitsPerSample = it
                    }
                }
                if (format == "AUDIO") {
                    val mmrMime = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE) ?: ""
                    if (mmrMime.isNotBlank()) {
                        format = detectFormatFromNameOrMime(displayName, mmrMime)
                    }
                }
            } catch (_: Throwable) {
            } finally {
                try { retriever?.release() } catch (_: Throwable) {}
            }
        }

        if (channelCount <= 0) channelCount = 2

        bitrateBps = computeTrueBitrateFallback(
            format = format,
            existingBitrateBps = bitrateBps,
            sampleRateHz = sampleRateHz,
            channelCount = channelCount,
            bitsPerSample = bitsPerSample,
            fileSizeBytes = fileSize,
            durationMs = durationMs
        )

        if (bitsPerSample <= 0) {
            bitsPerSample = 16
        }

        return InspectedAudioMetadata(
            format = format,
            sampleRateHz = sampleRateHz,
            bitsPerSample = bitsPerSample,
            isFloatPcm = isFloatPcm,
            bitrateBps = bitrateBps,
            channelCount = channelCount,
            durationMs = durationMs,
            fileSizeBytes = fileSize,
            title = title,
            artist = artist,
            album = album,
            trackNumber = trackNumber
        )
    }

    /**
     * Merges newly inspected metadata into an existing AudioTrackItem while keeping user-facing tags
     * if they are already populated cleanly.
     */
    fun inspectTrackItem(context: Context, track: AudioTrackItem): AudioTrackItem {
        if (track.isStream || track.uri.isBlank()) return track
        val inspected = inspectTrackFull(
            context = context,
            uri = Uri.parse(track.uri),
            displayName = track.title,
            knownSizeBytes = track.fileSizeBytes,
            knownDurationMs = track.durationMs,
            knownBitrateBps = track.bitrateBps,
            includeTags = false
        )
        return applyInspectedMetadata(track, inspected)
    }

    fun applyInspectedMetadata(track: AudioTrackItem, meta: InspectedAudioMetadata): AudioTrackItem {
        val resolvedFormat = meta.format.takeIf { it.isNotBlank() && it != "AUDIO" } ?: track.cleanFormatLabel
        val resolvedRateHz = if (meta.sampleRateHz > 0) meta.sampleRateHz else track.sampleRateHz
        val resolvedBits = if (meta.bitsPerSample > 0) meta.bitsPerSample else track.bitsPerSample
        val resolvedBitrateBps = if (meta.bitrateBps > 0) meta.bitrateBps else track.bitrateBps
        val resolvedChannels = if (meta.channelCount > 0) meta.channelCount else track.channelCount
        val resolvedSize = if (meta.fileSizeBytes > 0L) meta.fileSizeBytes else track.fileSizeBytes
        val resolvedDuration = if (meta.durationMs > 0L) meta.durationMs else track.durationMs

        return track.copy(
            durationMs = resolvedDuration,
            format = resolvedFormat,
            sampleRate = if (resolvedRateHz > 0) formatSampleRate(resolvedRateHz) else track.sampleRate,
            bitDepth = if (resolvedBits > 0) formatBitDepth(resolvedBits, meta.isFloatPcm) else track.bitDepth,
            bitrate = if (resolvedBitrateBps > 0) formatBitrate(resolvedBitrateBps) else track.bitrate,
            fileSizeBytes = resolvedSize,
            channelCount = resolvedChannels,
            sampleRateHz = resolvedRateHz,
            bitsPerSample = resolvedBits,
            bitrateBps = resolvedBitrateBps
        )
    }

    private fun extractViaMediaExtractor(
        context: Context,
        uri: Uri,
        rawPath: String?
    ): InspectedAudioMetadata? {
        val extractor = MediaExtractor()
        var pfdToClose: android.os.ParcelFileDescriptor? = null
        return try {
            var dataSourceSet = false
            if (!rawPath.isNullOrBlank()) {
                val f = File(rawPath)
                if (f.exists() && f.canRead()) {
                    try {
                        extractor.setDataSource(rawPath)
                        dataSourceSet = true
                    } catch (_: Throwable) {}
                }
            }
            if (!dataSourceSet) {
                try {
                    pfdToClose = context.contentResolver.openFileDescriptor(uri, "r")
                    if (pfdToClose != null) {
                        extractor.setDataSource(pfdToClose.fileDescriptor)
                        dataSourceSet = true
                    }
                } catch (_: Throwable) {}
            }
            if (!dataSourceSet) {
                extractor.setDataSource(context, uri, null)
            }

            var audioFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/", ignoreCase = true)) {
                    audioFormat = fmt
                    break
                }
            }

            if (audioFormat == null) return null

            val mime = audioFormat.getString(MediaFormat.KEY_MIME) ?: ""
            val formatName = detectFormatFromNameOrMime(uri.toString(), mime)
            val sampleRateHz = if (audioFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                audioFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else 0
            val channelCount = if (audioFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                audioFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else 2
            val bitrateBps = if (audioFormat.containsKey(MediaFormat.KEY_BIT_RATE)) {
                audioFormat.getInteger(MediaFormat.KEY_BIT_RATE)
            } else 0
            val durationMs = if (audioFormat.containsKey(MediaFormat.KEY_DURATION)) {
                audioFormat.getLong(MediaFormat.KEY_DURATION) / 1000L
            } else 0L

            var bitsPerSample = 0
            var isFloatPcm = false
            if (audioFormat.containsKey("bits-per-sample")) {
                try {
                    val rawBps = audioFormat.getInteger("bits-per-sample")
                    if (rawBps > 0) bitsPerSample = rawBps
                } catch (_: Throwable) {}
            }
            if (audioFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                when (audioFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)) {
                    AudioFormat.ENCODING_PCM_8BIT -> if (bitsPerSample <= 0) bitsPerSample = 8
                    AudioFormat.ENCODING_PCM_16BIT -> if (bitsPerSample <= 0) bitsPerSample = 16
                    AudioFormat.ENCODING_PCM_24BIT_PACKED -> bitsPerSample = 24
                    AudioFormat.ENCODING_PCM_32BIT -> bitsPerSample = 32
                    AudioFormat.ENCODING_PCM_FLOAT -> {
                        if (bitsPerSample <= 0) bitsPerSample = 32
                        isFloatPcm = (bitsPerSample == 32)
                    }
                }
            }

            InspectedAudioMetadata(
                format = formatName,
                sampleRateHz = sampleRateHz,
                bitsPerSample = bitsPerSample,
                isFloatPcm = isFloatPcm,
                bitrateBps = bitrateBps,
                channelCount = channelCount,
                durationMs = durationMs
            )
        } catch (e: Throwable) {
            Log.d(TAG, "MediaExtractor inspection failed: ${e.message}")
            null
        } finally {
            try { extractor.release() } catch (_: Throwable) {}
            try { pfdToClose?.close() } catch (_: Throwable) {}
        }
    }

    private fun openStreamForInspection(context: Context, uri: Uri, rawPath: String?): InputStream? {
        if (!rawPath.isNullOrBlank()) {
            try {
                val f = File(rawPath)
                if (f.exists() && f.canRead()) {
                    return FileInputStream(f)
                }
            } catch (_: Throwable) {}
        }
        return try {
            context.contentResolver.openInputStream(uri)
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Parses raw audio container headers (RIFF/WAV, fLaC, AIFF/AIFC, ID3+MPEG) directly from bytes.
     * Public so unit tests can directly verify byte-level accuracy across formats.
     */
    fun parseContainerHeader(
        input: InputStream,
        hintFormat: String = "",
        fileSizeBytes: Long = 0L
    ): ContainerHeaderInfo? {
        val buffered = if (input.markSupported()) input else BufferedInputStream(input, 16384)
        buffered.mark(16)
        val probe = ByteArray(12)
        val readCount = readFullyUpTo(buffered, probe, 12)
        if (readCount < 4) return null
        buffered.reset()

        val tag4 = String(probe, 0, 4, Charsets.US_ASCII)
        val tag8 = if (readCount >= 12) String(probe, 8, 4, Charsets.US_ASCII) else ""

        if (tag4 == "RIFF" && tag8 == "WAVE") {
            return parseWaveHeader(buffered, fileSizeBytes)
        }
        if (tag4 == "fLaC") {
            return parseFlacHeader(buffered, fileSizeBytes)
        }
        if (tag4 == "FORM" && (tag8 == "AIFF" || tag8 == "AIFC")) {
            return parseAiffHeader(buffered)
        }
        if (tag4.startsWith("ID3")) {
            // Skip ID3v2 tag cleanly; could precede MP3 or even ID3-tagged FLAC
            val skippedOffset = skipId3v2Tag(buffered)
            buffered.mark(16)
            val afterId3 = ByteArray(4)
            val r2 = readFullyUpTo(buffered, afterId3, 4)
            buffered.reset()
            if (r2 == 4 && String(afterId3, 0, 4, Charsets.US_ASCII) == "fLaC") {
                return parseFlacHeader(buffered, fileSizeBytes, baseOffset = skippedOffset)
            }
            if (hintFormat == "MP3" || hintFormat == "AAC" || hintFormat == "AUDIO" || hintFormat.isBlank()) {
                return parseMp3FrameHeader(buffered, fileSizeBytes, audioOffset = skippedOffset)
            }
        }
        if (hintFormat == "MP3" || (readCount >= 2 && (probe[0].toInt() and 0xFF) == 0xFF && (probe[1].toInt() and 0xE0) == 0xE0)) {
            return parseMp3FrameHeader(buffered, fileSizeBytes, audioOffset = 0L)
        }
        return null
    }

    fun parseWaveHeader(input: InputStream, fileSizeBytes: Long = 0L): ContainerHeaderInfo? {
        val riffHeader = ByteArray(12)
        if (readFullyUpTo(input, riffHeader, 12) < 12) return null
        if (String(riffHeader, 0, 4, Charsets.US_ASCII) != "RIFF" ||
            String(riffHeader, 8, 4, Charsets.US_ASCII) != "WAVE"
        ) return null

        var offset = 12L
        var audioFormat = 1
        var channels = 2
        var sampleRateHz = 0
        var byteRate = 0
        var bitsPerSample = 0
        var dataOffset = 0L
        var dataSize = 0L
        var foundFmt = false
        var foundData = false

        val chunkHdr = ByteArray(8)
        while (!foundData) {
            if (readFullyUpTo(input, chunkHdr, 8) < 8) break
            offset += 8L
            val chunkId = String(chunkHdr, 0, 4, Charsets.US_ASCII)
            val chunkSize = ByteBuffer.wrap(chunkHdr, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL

            if (chunkId == "fmt ") {
                val toRead = chunkSize.toInt().coerceIn(16, 1024)
                val fmtBytes = ByteArray(toRead)
                val actuallyRead = readFullyUpTo(input, fmtBytes, toRead)
                offset += actuallyRead
                if (actuallyRead >= 16) {
                    val buf = ByteBuffer.wrap(fmtBytes, 0, actuallyRead).order(ByteOrder.LITTLE_ENDIAN)
                    audioFormat = buf.short.toInt() and 0xFFFF
                    channels = buf.short.toInt() and 0xFFFF
                    sampleRateHz = buf.int
                    byteRate = buf.int
                    buf.short // blockAlign
                    bitsPerSample = buf.short.toInt() and 0xFFFF
                    if (audioFormat == 0xFFFE && actuallyRead >= 26) {
                        val subFormatTag = buf.getShort(24).toInt() and 0xFFFF
                        if (subFormatTag == 3 || subFormatTag == 1) {
                            audioFormat = subFormatTag
                        }
                    }
                    foundFmt = true
                }
                val extraBytes = chunkSize - actuallyRead
                val padByte = chunkSize and 1L
                val skipped = skipExactly(input, extraBytes + padByte)
                offset += skipped
            } else if (chunkId == "data") {
                dataOffset = offset
                dataSize = if (chunkSize == 0xFFFFFFFFL && fileSizeBytes > offset) {
                    fileSizeBytes - offset
                } else {
                    chunkSize
                }
                foundData = true
            } else {
                val skipTotal = chunkSize + (chunkSize and 1L)
                val skipped = skipExactly(input, skipTotal)
                offset += skipped
                if (skipped < skipTotal) break
            }
        }

        if (!foundFmt || sampleRateHz <= 0) return null
        val isFloat = (audioFormat == 3 && bitsPerSample == 32)
        val effectiveByteRate = if (byteRate > 0) byteRate else (sampleRateHz * channels * (bitsPerSample / 8))
        val bitrateBps = if (effectiveByteRate > 0) effectiveByteRate * 8 else 0
        val durationMs = if (effectiveByteRate > 0 && dataSize > 0L) (dataSize * 1000L) / effectiveByteRate else 0L

        return ContainerHeaderInfo(
            detectedFormat = "WAV",
            sampleRateHz = sampleRateHz,
            bitsPerSample = bitsPerSample,
            isFloatPcm = isFloat,
            bitrateBps = bitrateBps,
            channelCount = channels,
            durationMs = durationMs,
            audioDataOffset = dataOffset,
            audioDataSize = dataSize
        )
    }

    fun parseFlacHeader(input: InputStream, fileSizeBytes: Long = 0L, baseOffset: Long = 0L): ContainerHeaderInfo? {
        val magic = ByteArray(4)
        if (readFullyUpTo(input, magic, 4) < 4) return null
        if (String(magic, 0, 4, Charsets.US_ASCII) != "fLaC") return null

        var offset = baseOffset + 4L
        var sampleRateHz = 0
        var channels = 2
        var bitsPerSample = 0
        var totalSamples = 0L

        val blockHdr = ByteArray(4)
        var guard = 0
        while (guard < 64) {
            guard++
            if (readFullyUpTo(input, blockHdr, 4) < 4) break
            offset += 4L
            val isLast = (blockHdr[0].toInt() and 0x80) != 0
            val blockType = blockHdr[0].toInt() and 0x7F
            val blockSize = ((blockHdr[1].toInt() and 0xFF) shl 16) or
                ((blockHdr[2].toInt() and 0xFF) shl 8) or
                (blockHdr[3].toInt() and 0xFF)

            if (blockType == 0 && blockSize >= 34) {
                val streamInfo = ByteArray(34)
                val r = readFullyUpTo(input, streamInfo, 34)
                offset += r
                if (r == 34) {
                    // Packed 64 bits at bytes 10..17: [20b sampleRate][3b ch-1][5b bps-1][36b totalSamples]
                    var packed = 0L
                    for (i in 10..17) {
                        packed = (packed shl 8) or (streamInfo[i].toLong() and 0xFFL)
                    }
                    sampleRateHz = ((packed ushr 44) and 0xFFFFFL).toInt()
                    channels = (((packed ushr 41) and 0x7L).toInt()) + 1
                    bitsPerSample = (((packed ushr 36) and 0x1FL).toInt()) + 1
                    totalSamples = packed and 0xFFFFFFFFFL
                }
                if (blockSize > r) {
                    offset += skipExactly(input, (blockSize - r).toLong())
                }
            } else {
                offset += skipExactly(input, blockSize.toLong())
            }

            if (isLast) break
        }

        if (sampleRateHz <= 0) return null
        val durationMs = if (totalSamples > 0L) (totalSamples * 1000L) / sampleRateHz else 0L
        val audioBytes = if (fileSizeBytes > offset) fileSizeBytes - offset else 0L
        val bitrateBps = if (audioBytes > 0L && durationMs > 0L) {
            ((audioBytes * 8000L) / durationMs).coerceIn(32_000L, 25_000_000L).toInt()
        } else 0

        return ContainerHeaderInfo(
            detectedFormat = "FLAC",
            sampleRateHz = sampleRateHz,
            bitsPerSample = bitsPerSample,
            isFloatPcm = false,
            bitrateBps = bitrateBps,
            channelCount = channels,
            durationMs = durationMs,
            audioDataOffset = offset,
            audioDataSize = audioBytes
        )
    }

    fun parseAiffHeader(input: InputStream): ContainerHeaderInfo? {
        val formHdr = ByteArray(12)
        if (readFullyUpTo(input, formHdr, 12) < 12) return null
        val form = String(formHdr, 0, 4, Charsets.US_ASCII)
        val sub = String(formHdr, 8, 4, Charsets.US_ASCII)
        if (form != "FORM" || (sub != "AIFF" && sub != "AIFC")) return null

        var offset = 12L
        var channels = 2
        var numSampleFrames = 0L
        var bitsPerSample = 16
        var sampleRateHz = 0
        var isFloatPcm = false
        var dataOffset = 0L
        var dataSize = 0L
        var foundComm = false
        var foundSsnd = false

        val chunkHdr = ByteArray(8)
        while (!(foundComm && foundSsnd)) {
            if (readFullyUpTo(input, chunkHdr, 8) < 8) break
            offset += 8L
            val chunkId = String(chunkHdr, 0, 4, Charsets.US_ASCII)
            val chunkSize = ByteBuffer.wrap(chunkHdr, 4, 4).order(ByteOrder.BIG_ENDIAN).int.toLong() and 0xFFFFFFFFL

            if (chunkId == "COMM") {
                val len = chunkSize.toInt().coerceIn(18, 256)
                val commBytes = ByteArray(len)
                val r = readFullyUpTo(input, commBytes, len)
                offset += r
                if (r >= 18) {
                    val buf = ByteBuffer.wrap(commBytes, 0, r).order(ByteOrder.BIG_ENDIAN)
                    channels = buf.short.toInt() and 0xFFFF
                    numSampleFrames = buf.int.toLong() and 0xFFFFFFFFL
                    bitsPerSample = buf.short.toInt() and 0xFFFF
                    val extBytes = ByteArray(10)
                    buf.get(extBytes)
                    sampleRateHz = parseIeee80ExtendedSampleRate(extBytes)
                    if (sub == "AIFC" && r >= 22) {
                        val compType = String(commBytes, 18, 4, Charsets.US_ASCII)
                        if (compType.equals("fl32", ignoreCase = true)) {
                            isFloatPcm = true
                            bitsPerSample = 32
                        }
                    }
                    foundComm = true
                }
                val rem = (chunkSize - r) + (chunkSize and 1L)
                if (rem > 0L) offset += skipExactly(input, rem)
            } else if (chunkId == "SSND") {
                val ssndPrefix = ByteArray(8)
                val r = readFullyUpTo(input, ssndPrefix, 8)
                offset += r
                val ssndInternalOffset = if (r >= 4) {
                    ByteBuffer.wrap(ssndPrefix, 0, 4).order(ByteOrder.BIG_ENDIAN).int.toLong() and 0xFFFFFFFFL
                } else 0L
                dataOffset = offset + ssndInternalOffset
                dataSize = (chunkSize - r - ssndInternalOffset).coerceAtLeast(0L)
                foundSsnd = true
            } else {
                val rem = chunkSize + (chunkSize and 1L)
                offset += skipExactly(input, rem)
            }
        }

        if (!foundComm || sampleRateHz <= 0) return null
        val durationMs = if (numSampleFrames > 0L) (numSampleFrames * 1000L) / sampleRateHz else 0L
        val bitrateBps = sampleRateHz * channels * bitsPerSample

        return ContainerHeaderInfo(
            detectedFormat = "AIFF",
            sampleRateHz = sampleRateHz,
            bitsPerSample = bitsPerSample,
            isFloatPcm = isFloatPcm,
            bitrateBps = bitrateBps,
            channelCount = channels,
            durationMs = durationMs,
            audioDataOffset = dataOffset,
            audioDataSize = dataSize
        )
    }

    private fun parseMp3FrameHeader(input: InputStream, fileSizeBytes: Long, audioOffset: Long): ContainerHeaderInfo? {
        val searchBuf = ByteArray(8192)
        val n = readFullyUpTo(input, searchBuf, searchBuf.size)
        if (n < 4) return null

        val mpeg1Layer3Bitrates = intArrayOf(0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 0)
        val mpeg2Layer3Bitrates = intArrayOf(0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160, 0)
        val mpeg1Rates = intArrayOf(44100, 48000, 32000, 0)
        val mpeg2Rates = intArrayOf(22050, 24000, 16000, 0)
        val mpeg25Rates = intArrayOf(11025, 12000, 8000, 0)

        for (i in 0 until n - 4) {
            val b0 = searchBuf[i].toInt() and 0xFF
            val b1 = searchBuf[i + 1].toInt() and 0xFF
            if (b0 != 0xFF || (b1 and 0xE0) != 0xE0) continue

            val b2 = searchBuf[i + 2].toInt() and 0xFF
            val b3 = searchBuf[i + 3].toInt() and 0xFF
            val versionBits = (b1 ushr 3) and 0x03
            val layerBits = (b1 ushr 1) and 0x03
            val bitrateIndex = (b2 ushr 4) and 0x0F
            val sampleRateIndex = (b2 ushr 2) and 0x03
            val channelMode = (b3 ushr 6) and 0x03

            if (versionBits == 1 || layerBits == 0 || bitrateIndex == 0 || bitrateIndex == 15 || sampleRateIndex == 3) {
                continue
            }

            val sampleRateHz = when (versionBits) {
                3 -> mpeg1Rates[sampleRateIndex]
                2 -> mpeg2Rates[sampleRateIndex]
                0 -> mpeg25Rates[sampleRateIndex]
                else -> 0
            }
            if (sampleRateHz <= 0) continue

            val frameKbps = when {
                versionBits == 3 && layerBits == 1 -> mpeg1Layer3Bitrates[bitrateIndex]
                (versionBits == 2 || versionBits == 0) && layerBits == 1 -> mpeg2Layer3Bitrates[bitrateIndex]
                else -> mpeg1Layer3Bitrates[bitrateIndex]
            }
            val channels = if (channelMode == 3) 1 else 2
            val samplesPerFrame = if (versionBits == 3) 1152 else 576

            // Check for Xing / Info VBR header inside this first frame
            val sideInfoSize = when {
                versionBits == 3 && channels == 1 -> 17
                versionBits == 3 && channels == 2 -> 32
                channels == 1 -> 9
                else -> 17
            }
            val xingPos = i + 4 + sideInfoSize
            var vbrBitrateBps = frameKbps * 1000
            var durationMs = 0L

            if (xingPos + 12 <= n) {
                val xingTag = String(searchBuf, xingPos, 4, Charsets.US_ASCII)
                if (xingTag == "Xing" || xingTag == "Info") {
                    val flags = ByteBuffer.wrap(searchBuf, xingPos + 4, 4).order(ByteOrder.BIG_ENDIAN).int
                    if ((flags and 0x01) != 0 && xingPos + 12 <= n) {
                        val totalFrames = ByteBuffer.wrap(searchBuf, xingPos + 8, 4).order(ByteOrder.BIG_ENDIAN).int.toLong() and 0xFFFFFFFFL
                        if (totalFrames > 0L) {
                            durationMs = (totalFrames * samplesPerFrame * 1000L) / sampleRateHz
                            val audioBytes = if (fileSizeBytes > audioOffset) fileSizeBytes - audioOffset else 0L
                            if (audioBytes > 0L && durationMs > 0L) {
                                vbrBitrateBps = ((audioBytes * 8000L) / durationMs).coerceIn(32_000L, 400_000L).toInt()
                            }
                        }
                    }
                }
            }

            return ContainerHeaderInfo(
                detectedFormat = "MP3",
                sampleRateHz = sampleRateHz,
                bitsPerSample = 16,
                isFloatPcm = false,
                bitrateBps = vbrBitrateBps,
                channelCount = channels,
                durationMs = durationMs,
                audioDataOffset = audioOffset + i
            )
        }
        return null
    }

    private fun skipId3v2Tag(input: InputStream): Long {
        val hdr = ByteArray(10)
        if (readFullyUpTo(input, hdr, 10) < 10) return 0L
        if (hdr[0].toInt() != 'I'.code || hdr[1].toInt() != 'D'.code || hdr[2].toInt() != '3'.code) return 0L
        val hasFooter = (hdr[5].toInt() and 0x10) != 0
        val tagSize = ((hdr[6].toInt() and 0x7F) shl 21) or
            ((hdr[7].toInt() and 0x7F) shl 14) or
            ((hdr[8].toInt() and 0x7F) shl 7) or
            (hdr[9].toInt() and 0x7F)
        val totalSkip = tagSize.toLong() + (if (hasFooter) 10L else 0L)
        return 10L + skipExactly(input, totalSkip)
    }

    private fun parseIeee80ExtendedSampleRate(bytes: ByteArray): Int {
        if (bytes.size < 10) return 0
        val exp = (((bytes[0].toInt() and 0x7F) shl 8) or (bytes[1].toInt() and 0xFF)) - 16383
        var mantissa = 0L
        for (i in 2..9) {
            mantissa = (mantissa shl 8) or (bytes[i].toLong() and 0xFFL)
        }
        val unsignedMantissa = mantissa.toDouble()
        val valDouble = if (exp == -16383 && mantissa == 0L) {
            0.0
        } else {
            val fraction = if (mantissa < 0) {
                (mantissa ushr 1).toDouble() * 2.0 + (mantissa and 1L).toDouble()
            } else {
                unsignedMantissa
            }
            fraction * 2.0.pow((exp - 63).toDouble())
        }
        return valDouble.roundToInt().coerceIn(0, 1_536_000)
    }

    fun computeTrueBitrateFallback(
        format: String,
        existingBitrateBps: Int,
        sampleRateHz: Int,
        channelCount: Int,
        bitsPerSample: Int,
        fileSizeBytes: Long,
        durationMs: Long
    ): Int {
        if (existingBitrateBps > 0) return existingBitrateBps
        if ((format == "WAV" || format == "AIFF") && sampleRateHz > 0 && channelCount > 0 && bitsPerSample > 0) {
            return sampleRateHz * channelCount * bitsPerSample
        }
        if (fileSizeBytes > 0L && durationMs > 0L) {
            return ((fileSizeBytes * 8000L) / durationMs).coerceIn(8_000L, 50_000_000L).toInt()
        }
        return 0
    }

    fun isUncompressedOrLossless(format: String): Boolean {
        return format.equals("WAV", ignoreCase = true) ||
            format.equals("FLAC", ignoreCase = true) ||
            format.equals("ALAC", ignoreCase = true) ||
            format.equals("AIFF", ignoreCase = true)
    }

    fun detectFormatFromNameOrMime(pathOrName: String, mimeType: String): String {
        val lowerMime = mimeType.lowercase(Locale.ROOT)
        if (lowerMime.contains("alac")) return "ALAC"
        if (lowerMime.contains("flac")) return "FLAC"
        if (lowerMime.contains("opus")) return "OPUS"
        if (lowerMime.contains("vorbis")) return "OGG"
        if (lowerMime.contains("wav") || lowerMime == "audio/raw") return "WAV"
        if (lowerMime.contains("aiff")) return "AIFF"
        if (lowerMime.contains("mpeg") || lowerMime.contains("mp3")) return "MP3"

        val ext = pathOrName.substringBefore('?').substringAfterLast('.', "").uppercase(Locale.ROOT)
        return when {
            ext == "FLAC" -> "FLAC"
            ext == "WAV" -> "WAV"
            ext == "ALAC" -> "ALAC"
            ext == "OPUS" -> "OPUS"
            ext == "OGG" -> "OGG"
            ext == "AIFF" || ext == "AIF" -> "AIFF"
            ext == "AAC" || ext == "M4A" || ext == "M4B" || lowerMime.contains("mp4a") || lowerMime.contains("aac") -> "AAC"
            ext == "WMA" -> "WMA"
            ext == "DSF" || ext == "DFF" -> "DSD"
            ext == "MP3" -> "MP3"
            lowerMime.contains("ogg") -> "OGG"
            ext.isNotBlank() && ext.length <= 5 && ext.all { it.isLetterOrDigit() } -> ext
            else -> "AUDIO"
        }
    }

    fun formatSampleRate(sampleRateHz: Int): String {
        if (sampleRateHz <= 0) return "-- kHz"
        return if (sampleRateHz % 1000 == 0) {
            "${sampleRateHz / 1000} kHz"
        } else {
            val khz = sampleRateHz / 1000.0
            val formatted = String.format(Locale.US, "%.1f", khz)
            "${formatted.removeSuffix(".0")} kHz"
        }
    }

    fun formatBitDepth(bitsPerSample: Int, isFloatPcm: Boolean): String {
        return when {
            isFloatPcm -> "32-bit Float"
            bitsPerSample > 0 -> "${bitsPerSample}-bit"
            else -> "16-bit"
        }
    }

    fun formatBitrate(bitrateBps: Int): String {
        if (bitrateBps <= 0) return "-- kbps"
        val kbps = (bitrateBps + 500) / 1000
        return "${kbps.coerceAtLeast(1)} kbps"
    }

    fun readFullyUpTo(input: InputStream, buffer: ByteArray, length: Int): Int {
        var total = 0
        while (total < length) {
            val r = input.read(buffer, total, length - total)
            if (r <= 0) break
            total += r
        }
        return total
    }

    fun skipExactly(input: InputStream, bytesToSkip: Long): Long {
        if (bytesToSkip <= 0L) return 0L
        var skipped = 0L
        val dummy = ByteArray(4096)
        while (skipped < bytesToSkip) {
            val remaining = bytesToSkip - skipped
            val s = input.skip(remaining)
            if (s > 0L) {
                skipped += s
            } else {
                val r = input.read(dummy, 0, remaining.coerceAtMost(dummy.size.toLong()).toInt())
                if (r <= 0) break
                skipped += r
            }
        }
        return skipped
    }
}
