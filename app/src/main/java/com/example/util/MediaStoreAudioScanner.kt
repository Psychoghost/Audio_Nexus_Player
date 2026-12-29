package com.example.util

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.model.AudioTrackItem
import com.example.model.deduplicated
import com.example.model.isDuplicateOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

object MediaStoreAudioScanner {

    private const val TAG = "MediaStoreAudioScanner"

    data class ScanResult(
        val totalCount: Int,
        val tracks: List<AudioTrackItem>,
        val errorMessage: String? = null
    )

    fun hasStoragePermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_MEDIA_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    private val VALID_AUDIO_EXTENSIONS = setOf(
        "mp3", "flac", "wav", "m4a", "aac", "ogg", "opus", "wma", "aiff", "aif", "alac",
        "m4b", "m4p", "ape", "wv", "dsf", "dff", "mka"
    )

    private fun hasKnownAudioExtension(path: String, displayName: String, mimeType: String): Boolean {
        val extPath = path.substringAfterLast('.', "").lowercase(Locale.ROOT)
        val extName = displayName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return VALID_AUDIO_EXTENSIONS.contains(extPath) ||
            VALID_AUDIO_EXTENSIONS.contains(extName) ||
            mimeType.startsWith("audio/", ignoreCase = true)
    }

    private fun isSystemAlertAudio(path: String, isMusic: Boolean, durationMs: Long, displayName: String, mimeType: String): Boolean {
        if (isMusic) return false
        val lowerPath = path.lowercase(Locale.ROOT)
        if (lowerPath.contains("/notifications/") ||
            lowerPath.contains("/ringtones/") ||
            lowerPath.contains("/alarms/") ||
            lowerPath.contains("/system/media/audio/")
        ) {
            return true
        }
        if (durationMs in 1L..2000L) return true
        if (durationMs <= 0L && !hasKnownAudioExtension(path, displayName, mimeType)) return true
        return false
    }

    suspend fun scanDeviceAudio(
        context: Context,
        onProgress: (count: Int, title: String) -> Unit = { _, _ -> }
    ): ScanResult = withContext(Dispatchers.IO) {
        if (!hasStoragePermission(context)) {
            return@withContext ScanResult(
                totalCount = 0,
                tracks = emptyList(),
                errorMessage = "Audio storage permission required to scan music."
            )
        }

        val tracks = mutableListOf<AudioTrackItem>()
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.MIME_TYPE,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.BITRATE,
            MediaStore.Audio.Media.TRACK,
            MediaStore.Audio.Media.IS_MUSIC
        )

        // Include music, >2s audio, and audio with unprobed (0/null) duration (e.g. 32-bit float WAVs);
        // short system sounds are filtered out cleanly in Kotlin.
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 OR ${MediaStore.Audio.Media.DURATION} > 2000 OR ${MediaStore.Audio.Media.DURATION} IS NULL OR ${MediaStore.Audio.Media.DURATION} = 0"
        val sortOrder = "${MediaStore.Audio.Media.TITLE} ASC"

        try {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                null,
                sortOrder
            )?.use { cursor ->
                val idCol = cursor.getColumnIndex(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndex(MediaStore.Audio.Media.TITLE)
                val displayNameCol = cursor.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)
                val artistCol = cursor.getColumnIndex(MediaStore.Audio.Media.ARTIST)
                val albumCol = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM)
                val durationCol = cursor.getColumnIndex(MediaStore.Audio.Media.DURATION)
                val dataCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
                val mimeCol = cursor.getColumnIndex(MediaStore.Audio.Media.MIME_TYPE)
                val sizeCol = cursor.getColumnIndex(MediaStore.Audio.Media.SIZE)
                val bitrateCol = cursor.getColumnIndex(MediaStore.Audio.Media.BITRATE)
                val trackCol = cursor.getColumnIndex(MediaStore.Audio.Media.TRACK)
                val isMusicCol = cursor.getColumnIndex(MediaStore.Audio.Media.IS_MUSIC)

                var count = 0
                while (cursor.moveToNext()) {
                    try {
                        val id = if (idCol >= 0 && !cursor.isNull(idCol)) cursor.getLong(idCol) else count.toLong()
                        val contentUri: Uri = if (idCol >= 0 && id > 0) {
                            ContentUris.withAppendedId(
                                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                                id
                            )
                        } else {
                            continue
                        }

                        val displayName = if (displayNameCol >= 0 && !cursor.isNull(displayNameCol)) {
                            cursor.getString(displayNameCol) ?: ""
                        } else ""

                        val rawTitle = if (titleCol >= 0 && !cursor.isNull(titleCol)) {
                            cursor.getString(titleCol)
                        } else null
                        val title = rawTitle?.takeIf { it.isNotBlank() }
                            ?: displayName.substringBeforeLast('.').takeIf { it.isNotBlank() }
                            ?: "Unknown Track"

                        val rawArtist = if (artistCol >= 0 && !cursor.isNull(artistCol)) cursor.getString(artistCol) else null
                        val artist = if (rawArtist.isNullOrBlank() || rawArtist == "<unknown>") "Unknown Artist" else rawArtist

                        val rawAlbum = if (albumCol >= 0 && !cursor.isNull(albumCol)) cursor.getString(albumCol) else null
                        val album = if (rawAlbum.isNullOrBlank() || rawAlbum == "<unknown>") "Device Storage" else rawAlbum

                        val durationMs = if (durationCol >= 0 && !cursor.isNull(durationCol)) {
                            try { cursor.getLong(durationCol) } catch (_: Exception) { 0L }
                        } else 0L

                        val rawPath = if (dataCol >= 0 && !cursor.isNull(dataCol)) {
                            try { cursor.getString(dataCol) ?: "" } catch (_: Exception) { "" }
                        } else ""

                        val mimeType = if (mimeCol >= 0 && !cursor.isNull(mimeCol)) {
                            try { cursor.getString(mimeCol) ?: "" } catch (_: Exception) { "" }
                        } else ""

                        val fileSizeBytes = if (sizeCol >= 0 && !cursor.isNull(sizeCol)) {
                            try { cursor.getLong(sizeCol).coerceAtLeast(0L) } catch (_: Exception) { 0L }
                        } else 0L

                        val knownBitrateBps = if (bitrateCol >= 0 && !cursor.isNull(bitrateCol)) {
                            try { cursor.getInt(bitrateCol).coerceAtLeast(0) } catch (_: Exception) { 0 }
                        } else 0

                        val isMusic = if (isMusicCol >= 0 && !cursor.isNull(isMusicCol)) {
                            try { cursor.getInt(isMusicCol) != 0 } catch (_: Exception) { false }
                        } else false

                        if (isSystemAlertAudio(rawPath, isMusic, durationMs, displayName, mimeType)) {
                            continue
                        }

                        val trackNum = if (trackCol >= 0 && !cursor.isNull(trackCol)) {
                            try { cursor.getInt(trackCol) } catch (_: Exception) { 1 }
                        } else 1

                        val folderName = if (rawPath.isNotBlank()) {
                            try {
                                File(rawPath).parentFile?.name ?: "Device Music"
                            } catch (_: Exception) {
                                "Device Music"
                            }
                        } else "Device Music"

                        val inspected = AudioFileInspector.inspectForScan(
                            context = context,
                            uri = contentUri,
                            rawPath = rawPath,
                            fileName = displayName,
                            mimeType = mimeType,
                            knownSizeBytes = fileSizeBytes,
                            knownBitrateBps = knownBitrateBps,
                            knownDurationMs = durationMs,
                            runExtractorIfNeeded = false
                        )

                        val item = AudioTrackItem(
                            id = "media_${id}_${count}_${System.currentTimeMillis()}",
                            title = title,
                            artist = artist,
                            album = album,
                            durationMs = if (inspected.durationMs > 0L) inspected.durationMs else durationMs,
                            uri = contentUri.toString(),
                            isStream = false,
                            format = inspected.format,
                            sampleRate = AudioFileInspector.formatSampleRate(inspected.sampleRateHz),
                            bitDepth = AudioFileInspector.formatBitDepth(inspected.bitsPerSample, inspected.isFloatPcm),
                            bitrate = AudioFileInspector.formatBitrate(inspected.bitrateBps),
                            isBundledHighRes = false,
                            folderName = folderName,
                            trackNumber = if (trackNum > 0) trackNum else (count + 1),
                            fileSizeBytes = inspected.fileSizeBytes,
                            channelCount = inspected.channelCount,
                            sampleRateHz = inspected.sampleRateHz,
                            bitsPerSample = inspected.bitsPerSample,
                            bitrateBps = inspected.bitrateBps
                        )

                        tracks.add(item)
                        count++
                        if (count % 20 == 0 || count == 1) {
                            onProgress(count, title)
                        }
                    } catch (rowEx: Exception) {
                        Log.w(TAG, "Skipping unreadable MediaStore audio row", rowEx)
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error querying MediaStore", e)
            return@withContext ScanResult(
                totalCount = 0,
                tracks = emptyList(),
                errorMessage = "Failed to scan audio: ${e.message}"
            )
        }

        val uniqueTracks = tracks.deduplicated()
        ScanResult(
            totalCount = uniqueTracks.size,
            tracks = uniqueTracks,
            errorMessage = if (uniqueTracks.isEmpty()) "No music files found on device. Add audio files to Music or Downloads folder." else null
        )
    }

    /**
     * Incremental MediaStore query:
     * Discovers ONLY new or recently added music tracks without scanning the entire library again.
     * Strictly prevents duplicate entries while preserving distinct albums/versions/high-res files.
     */
    suspend fun scanIncrementalNewTracks(
        context: Context,
        existingTracks: List<AudioTrackItem>,
        sinceTimestampSec: Long = 0L
    ): List<AudioTrackItem> = withContext(Dispatchers.IO) {
        if (!hasStoragePermission(context)) {
            return@withContext emptyList()
        }

        val existingUris = HashSet<String>(existingTracks.size * 2)
        val existingByTitle = HashMap<String, MutableList<AudioTrackItem>>(existingTracks.size)
        for (existing in existingTracks) {
            if (existing.uri.isNotBlank()) {
                existingUris.add(existing.uri.lowercase(Locale.ROOT))
                val dec = try { Uri.decode(existing.uri).lowercase(Locale.ROOT) } catch (_: Throwable) { "" }
                if (dec.isNotBlank()) existingUris.add(dec)
            }
            if (!existing.isStream) {
                val normTitle = existing.title.trim().substringBeforeLast('.').trim().lowercase(Locale.ROOT)
                if (normTitle.isNotEmpty()) {
                    existingByTitle.getOrPut(normTitle) { ArrayList(2) }.add(existing)
                }
            }
        }

        val newTracks = mutableListOf<AudioTrackItem>()
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.MIME_TYPE,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.BITRATE,
            MediaStore.Audio.Media.TRACK,
            MediaStore.Audio.Media.IS_MUSIC,
            MediaStore.Audio.Media.DATE_ADDED,
            MediaStore.Audio.Media.DATE_MODIFIED
        )

        val baseFilter = "(${MediaStore.Audio.Media.IS_MUSIC} != 0 OR ${MediaStore.Audio.Media.DURATION} > 2000 OR ${MediaStore.Audio.Media.DURATION} IS NULL OR ${MediaStore.Audio.Media.DURATION} = 0)"
        val selection: String
        val selectionArgs: Array<String>?
        if (sinceTimestampSec > 0L) {
            selection = "$baseFilter AND (${MediaStore.Audio.Media.DATE_ADDED} >= ? OR ${MediaStore.Audio.Media.DATE_MODIFIED} >= ?)"
            selectionArgs = arrayOf(sinceTimestampSec.toString(), sinceTimestampSec.toString())
        } else {
            selection = baseFilter
            selectionArgs = null
        }
        val sortOrder = "${MediaStore.Audio.Media.DATE_ADDED} DESC"

        try {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                sortOrder
            )?.use { cursor ->
                val idCol = cursor.getColumnIndex(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndex(MediaStore.Audio.Media.TITLE)
                val displayNameCol = cursor.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)
                val artistCol = cursor.getColumnIndex(MediaStore.Audio.Media.ARTIST)
                val albumCol = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM)
                val durationCol = cursor.getColumnIndex(MediaStore.Audio.Media.DURATION)
                val dataCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
                val mimeCol = cursor.getColumnIndex(MediaStore.Audio.Media.MIME_TYPE)
                val sizeCol = cursor.getColumnIndex(MediaStore.Audio.Media.SIZE)
                val bitrateCol = cursor.getColumnIndex(MediaStore.Audio.Media.BITRATE)
                val trackCol = cursor.getColumnIndex(MediaStore.Audio.Media.TRACK)
                val isMusicCol = cursor.getColumnIndex(MediaStore.Audio.Media.IS_MUSIC)

                var count = 0
                while (cursor.moveToNext()) {
                    try {
                        val id = if (idCol >= 0 && !cursor.isNull(idCol)) cursor.getLong(idCol) else count.toLong()
                        val contentUri: Uri = if (idCol >= 0 && id > 0) {
                            ContentUris.withAppendedId(
                                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                                id
                            )
                        } else {
                            continue
                        }
                        val uriString = contentUri.toString()

                        // Quick set check: if URI already in playlist, definitely skip
                        if (existingUris.contains(uriString.lowercase(Locale.ROOT))) {
                            continue
                        }

                        val displayName = if (displayNameCol >= 0 && !cursor.isNull(displayNameCol)) {
                            cursor.getString(displayNameCol) ?: ""
                        } else ""

                        val rawTitle = if (titleCol >= 0 && !cursor.isNull(titleCol)) {
                            cursor.getString(titleCol)
                        } else null
                        val title = rawTitle?.takeIf { it.isNotBlank() }
                            ?: displayName.substringBeforeLast('.').takeIf { it.isNotBlank() }
                            ?: "Unknown Track"

                        val rawArtist = if (artistCol >= 0 && !cursor.isNull(artistCol)) cursor.getString(artistCol) else null
                        val artist = if (rawArtist.isNullOrBlank() || rawArtist == "<unknown>") "Unknown Artist" else rawArtist

                        val rawAlbum = if (albumCol >= 0 && !cursor.isNull(albumCol)) cursor.getString(albumCol) else null
                        val album = if (rawAlbum.isNullOrBlank() || rawAlbum == "<unknown>") "Device Storage" else rawAlbum

                        val durationMs = if (durationCol >= 0 && !cursor.isNull(durationCol)) {
                            try { cursor.getLong(durationCol) } catch (_: Exception) { 0L }
                        } else 0L

                        val rawPath = if (dataCol >= 0 && !cursor.isNull(dataCol)) {
                            try { cursor.getString(dataCol) ?: "" } catch (_: Exception) { "" }
                        } else ""

                        val mimeType = if (mimeCol >= 0 && !cursor.isNull(mimeCol)) {
                            try { cursor.getString(mimeCol) ?: "" } catch (_: Exception) { "" }
                        } else ""

                        val fileSizeBytes = if (sizeCol >= 0 && !cursor.isNull(sizeCol)) {
                            try { cursor.getLong(sizeCol).coerceAtLeast(0L) } catch (_: Exception) { 0L }
                        } else 0L

                        val knownBitrateBps = if (bitrateCol >= 0 && !cursor.isNull(bitrateCol)) {
                            try { cursor.getInt(bitrateCol).coerceAtLeast(0) } catch (_: Exception) { 0 }
                        } else 0

                        val isMusic = if (isMusicCol >= 0 && !cursor.isNull(isMusicCol)) {
                            try { cursor.getInt(isMusicCol) != 0 } catch (_: Exception) { false }
                        } else false

                        if (isSystemAlertAudio(rawPath, isMusic, durationMs, displayName, mimeType)) {
                            continue
                        }

                        val trackNum = if (trackCol >= 0 && !cursor.isNull(trackCol)) {
                            try { cursor.getInt(trackCol) } catch (_: Exception) { 1 }
                        } else 1

                        val folderName = if (rawPath.isNotBlank()) {
                            try {
                                File(rawPath).parentFile?.name ?: "Device Music"
                            } catch (_: Exception) {
                                "Device Music"
                            }
                        } else "Device Music"

                        val inspected = AudioFileInspector.inspectForScan(
                            context = context,
                            uri = contentUri,
                            rawPath = rawPath,
                            fileName = displayName,
                            mimeType = mimeType,
                            knownSizeBytes = fileSizeBytes,
                            knownBitrateBps = knownBitrateBps,
                            knownDurationMs = durationMs,
                            runExtractorIfNeeded = true
                        )

                        val candidateItem = AudioTrackItem(
                            id = "media_${id}_${System.currentTimeMillis()}",
                            title = title,
                            artist = artist,
                            album = album,
                            durationMs = if (inspected.durationMs > 0L) inspected.durationMs else durationMs,
                            uri = uriString,
                            isStream = false,
                            format = inspected.format,
                            sampleRate = AudioFileInspector.formatSampleRate(inspected.sampleRateHz),
                            bitDepth = AudioFileInspector.formatBitDepth(inspected.bitsPerSample, inspected.isFloatPcm),
                            bitrate = AudioFileInspector.formatBitrate(inspected.bitrateBps),
                            isBundledHighRes = false,
                            folderName = folderName,
                            trackNumber = if (trackNum > 0) trackNum else (count + 1),
                            fileSizeBytes = inspected.fileSizeBytes,
                            channelCount = inspected.channelCount,
                            sampleRateHz = inspected.sampleRateHz,
                            bitsPerSample = inspected.bitsPerSample,
                            bitrateBps = inspected.bitrateBps
                        )

                        val normTitle = candidateItem.title.trim().substringBeforeLast('.').trim().lowercase(Locale.ROOT)
                        val existingMatches = existingByTitle[normTitle]
                        if (existingMatches != null && existingMatches.any { it.isDuplicateOf(candidateItem) }) {
                            continue
                        }

                        val newBucket = existingByTitle.getOrPut(normTitle) { ArrayList(2) }
                        newBucket.add(candidateItem)
                        newTracks.add(candidateItem)
                        count++
                    } catch (rowEx: Exception) {
                        Log.w(TAG, "Skipping incremental audio row", rowEx)
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error in incremental MediaStore scan", e)
        }

        newTracks.deduplicated()
    }
}
