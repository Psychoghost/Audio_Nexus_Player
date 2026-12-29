package com.example.util

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.Log
import com.example.model.AudioTrackItem
import com.example.model.deduplicated
import com.example.model.MusicOrganizationMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

object MusicFolderScanner {

    private const val TAG = "MusicFolderScanner"
    private val AUDIO_EXTENSIONS = setOf(
        "mp3", "flac", "wav", "m4a", "aac", "ogg", "opus", "wma", "aiff", "aif", "alac",
        "m4b", "m4p", "ape", "wv", "mid", "midi", "dsf", "dff", "3gp", "mp4", "mka",
        "webm", "amr"
    )

    data class ScanResult(
        val folderName: String,
        val tracks: List<AudioTrackItem>,
        val errorMessage: String? = null
    )

    suspend fun scanFolderUri(
        context: Context,
        treeUri: Uri,
        onProgress: (scannedCount: Int, currentFile: String) -> Unit = { _, _ -> }
    ): ScanResult = withContext(Dispatchers.IO) {
        try {
            // Persist URI read permissions
            try {
                context.contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (e: Exception) {
                Log.w(TAG, "Persistable permission could not be taken", e)
            }

            val docId = try {
                DocumentsContract.getTreeDocumentId(treeUri)
            } catch (_: Exception) {
                treeUri.lastPathSegment ?: ""
            }

            val folderDisplayName = deriveFolderDisplayName(treeUri, docId)
            val relativePath = if (docId.contains(':')) {
                docId.substringAfter(':').trim('/')
            } else {
                docId.trim('/')
            }

            // Optional fast MediaStore index for instant metadata without opening MediaMetadataRetriever on every file
            val mediaStoreByFolderFile = HashMap<String, AudioTrackItem>()
            val mediaStoreTracks = if (MediaStoreAudioScanner.hasStoragePermission(context)) {
                try {
                    queryMediaStoreForFolder(context, relativePath, folderDisplayName, mediaStoreByFolderFile) { _, _ -> }
                } catch (e: Exception) {
                    Log.w(TAG, "MediaStore folder query skipped/failed, proceeding with SAF traversal: ${e.message}")
                    emptyList()
                }
            } else {
                emptyList()
            }

            // Deep Recursive Storage Access Framework (SAF) Directory Traversal
            // Always walk the selected folder tree so unindexed files, 0ms-duration WAVs, and SD-card paths all appear!
            val tracks = mutableListOf<AudioTrackItem>()
            val visitedDocIds = mutableSetOf<String>()
            val dirQueue = ArrayDeque<Pair<String, String>>() // (docId, folderRelativePath)

            dirQueue.add(Pair(docId, folderDisplayName))
            visitedDocIds.add(docId)

            var scannedFiles = 0
            val maxFiles = 50000 // Scan all songs without low artificial caps

            while (dirQueue.isNotEmpty() && scannedFiles < maxFiles) {
                val (currentDirDocId, currentDirName) = dirQueue.removeFirst()
                val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, currentDirDocId)

                val projection = arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                    DocumentsContract.Document.COLUMN_SIZE
                )

                try {
                    context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                        val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                        val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                        val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                        val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)

                        while (cursor.moveToNext() && scannedFiles < maxFiles) {
                            try {
                                val childDocId = if (idIdx >= 0 && !cursor.isNull(idIdx)) cursor.getString(idIdx) else null ?: continue
                                val displayName = if (nameIdx >= 0 && !cursor.isNull(nameIdx)) cursor.getString(nameIdx) ?: "Unknown" else "Unknown"
                                val mimeType = if (mimeIdx >= 0 && !cursor.isNull(mimeIdx)) cursor.getString(mimeIdx) ?: "" else ""
                                val docSizeBytes = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                                    try { cursor.getLong(sizeIdx).coerceAtLeast(0L) } catch (_: Throwable) { 0L }
                                } else 0L

                                if (isDirectory(mimeType)) {
                                    if (!visitedDocIds.contains(childDocId) && dirQueue.size < 10000) {
                                        visitedDocIds.add(childDocId)
                                        val nextDirName = if (currentDirName == folderDisplayName) displayName else "$currentDirName/$displayName"
                                        dirQueue.add(Pair(childDocId, nextDirName))
                                    }
                                } else if (isAudioFile(displayName, mimeType)) {
                                    scannedFiles++
                                    if (scannedFiles % 20 == 0 || scannedFiles == 1) {
                                        onProgress(scannedFiles, displayName)
                                    }

                                    val fileDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childDocId)
                                    val leafFolder = currentDirName.substringAfterLast('/').trim().lowercase(Locale.ROOT)
                                    val fullFileKey = displayName.trim().lowercase(Locale.ROOT)
                                    val baseFileKey = displayName.substringBeforeLast('.').trim().lowercase(Locale.ROOT)
                                    val msMatch = mediaStoreByFolderFile["$leafFolder|$fullFileKey"]
                                        ?: mediaStoreByFolderFile["$leafFolder|$baseFileKey"]

                                    val trackItem = if (msMatch != null) {
                                        if (msMatch.fileSizeBytes > 0L && msMatch.sampleRateHz > 0) {
                                            msMatch.copy(folderName = currentDirName)
                                        } else {
                                            val updatedSize = if (msMatch.fileSizeBytes > 0L) msMatch.fileSizeBytes else docSizeBytes
                                            msMatch.copy(folderName = currentDirName, fileSizeBytes = updatedSize)
                                        }
                                    } else {
                                        extractTrackMetadata(
                                            context = context,
                                            fileUri = fileDocUri,
                                            displayName = displayName,
                                            mimeType = mimeType,
                                            folderName = currentDirName,
                                            index = scannedFiles,
                                            knownSizeBytes = docSizeBytes
                                        )
                                    }
                                    tracks.add(trackItem)
                                }
                            } catch (itemEx: Throwable) {
                                Log.w(TAG, "Skipping corrupted SAF document item", itemEx)
                            }
                        }
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Error querying directory $currentDirDocId", e)
                }
            }

            // Fallback to MediaStore folder tracks only if SAF returned nothing (e.g., restricted virtual provider)
            val finalTracks = if (tracks.isNotEmpty()) {
                tracks.deduplicated()
            } else {
                mediaStoreTracks.deduplicated()
            }

            ScanResult(
                folderName = folderDisplayName,
                tracks = finalTracks,
                errorMessage = if (finalTracks.isEmpty()) "No compatible audio files found in '$folderDisplayName'." else null
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed scanning folder tree", e)
            ScanResult(
                folderName = "Selected Folder",
                tracks = emptyList(),
                errorMessage = e.localizedMessage ?: "Failed to read audio folder"
            )
        }
    }

    private fun isDirectory(mimeType: String): Boolean {
        return mimeType == DocumentsContract.Document.MIME_TYPE_DIR ||
                mimeType.contains("directory", ignoreCase = true) ||
                mimeType.contains("folder", ignoreCase = true)
    }

    private fun isAudioFile(fileName: String, mimeType: String): Boolean {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (AUDIO_EXTENSIONS.contains(ext)) return true
        if (mimeType.startsWith("audio/", ignoreCase = true)) return true
        if (mimeType.contains("ogg", ignoreCase = true)) return true
        if (mimeType.contains("flac", ignoreCase = true)) return true
        if (mimeType.contains("wav", ignoreCase = true)) return true
        if (mimeType.contains("audio", ignoreCase = true)) return true
        return false
    }

    private fun queryMediaStoreForFolder(
        context: Context,
        relativePath: String,
        folderDisplayName: String,
        outByFolderFile: MutableMap<String, AudioTrackItem>,
        onProgress: (count: Int, title: String) -> Unit
    ): List<AudioTrackItem> {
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
            MediaStore.Audio.Media.TRACK
        )

        val cleanRel = relativePath.trim('/')
        val baseAudioFilter = "(${MediaStore.Audio.Media.IS_MUSIC} != 0 OR ${MediaStore.Audio.Media.DURATION} > 2000 OR ${MediaStore.Audio.Media.DURATION} IS NULL OR ${MediaStore.Audio.Media.DURATION} = 0)"
        val (selection, selectionArgs) = if (cleanRel.isNotEmpty()) {
            Pair(
                "(${MediaStore.Audio.Media.DATA} LIKE ? OR ${MediaStore.Audio.Media.DATA} LIKE ?) AND $baseAudioFilter",
                arrayOf("%/$cleanRel/%", "%/$cleanRel")
            )
        } else {
            Pair(baseAudioFilter, null)
        }

        try {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                "${MediaStore.Audio.Media.TITLE} ASC"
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

                var count = 0
                while (cursor.moveToNext()) {
                    try {
                        val id = if (idCol >= 0 && !cursor.isNull(idCol)) cursor.getLong(idCol) else count.toLong()
                        val contentUri = if (idCol >= 0 && id > 0) {
                            ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
                        } else continue

                        val rawDisplayName = if (displayNameCol >= 0 && !cursor.isNull(displayNameCol)) {
                            cursor.getString(displayNameCol) ?: ""
                        } else ""

                        val rawTitle = if (titleCol >= 0 && !cursor.isNull(titleCol)) cursor.getString(titleCol) else null
                        val title = rawTitle?.takeIf { it.isNotBlank() }
                            ?: rawDisplayName.substringBeforeLast('.').takeIf { it.isNotBlank() }
                            ?: "Unknown Track"
                        val rawArtist = if (artistCol >= 0 && !cursor.isNull(artistCol)) cursor.getString(artistCol) else null
                        val artist = if (rawArtist.isNullOrBlank() || rawArtist == "<unknown>") "Unknown Artist" else rawArtist

                        val rawAlbum = if (albumCol >= 0 && !cursor.isNull(albumCol)) cursor.getString(albumCol) else null
                        val album = if (rawAlbum.isNullOrBlank() || rawAlbum == "<unknown>") folderDisplayName else rawAlbum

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

                        val trackNum = if (trackCol >= 0 && !cursor.isNull(trackCol)) {
                            try { cursor.getInt(trackCol) } catch (_: Exception) { (count + 1) }
                        } else (count + 1)

                        val itemFolder = if (rawPath.isNotBlank()) {
                            try { File(rawPath).parentFile?.name ?: folderDisplayName } catch (_: Exception) { folderDisplayName }
                        } else folderDisplayName

                        val inspected = AudioFileInspector.inspectForScan(
                            context = context,
                            uri = contentUri,
                            rawPath = rawPath,
                            fileName = rawDisplayName,
                            mimeType = mimeType,
                            knownSizeBytes = fileSizeBytes,
                            knownBitrateBps = knownBitrateBps,
                            knownDurationMs = durationMs,
                            runExtractorIfNeeded = false
                        )

                        val item = AudioTrackItem(
                            id = "folder_media_${id}_${count}_${System.currentTimeMillis()}",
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
                            folderName = itemFolder,
                            trackNumber = if (trackNum > 0) trackNum else (count + 1),
                            fileSizeBytes = inspected.fileSizeBytes,
                            channelCount = inspected.channelCount,
                            sampleRateHz = inspected.sampleRateHz,
                            bitsPerSample = inspected.bitsPerSample,
                            bitrateBps = inspected.bitrateBps
                        )
                        tracks.add(item)

                        val actualFileName = when {
                            rawPath.isNotBlank() -> try { File(rawPath).name } catch (_: Exception) { rawDisplayName }
                            else -> rawDisplayName
                        }.trim().lowercase(Locale.ROOT)
                        if (actualFileName.isNotEmpty()) {
                            val normFolder = itemFolder.trim().lowercase(Locale.ROOT)
                            outByFolderFile.putIfAbsent("$normFolder|$actualFileName", item)
                            val noExt = actualFileName.substringBeforeLast('.').trim()
                            if (noExt.isNotEmpty()) {
                                outByFolderFile.putIfAbsent("$normFolder|$noExt", item)
                            }
                        }
                        count++
                        if (count % 20 == 0 || count == 1) {
                            onProgress(count, title)
                        }
                    } catch (rowEx: Exception) {
                        Log.w(TAG, "Skipping corrupted MediaStore folder audio row", rowEx)
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Query MediaStore folder failed: ${e.message}")
        }

        return tracks
    }

    private fun extractTrackMetadata(
        context: Context,
        fileUri: Uri,
        displayName: String,
        mimeType: String,
        folderName: String,
        index: Int,
        knownSizeBytes: Long = 0L
    ): AudioTrackItem {
        var title = displayName.substringBeforeLast('.')
        var artist = "Local Artist"
        var album = folderName
        var trackNumber = index

        // Clean title if filename has pattern like "01 - Artist - Song.mp3" or "Artist - Song.mp3"
        val parts = title.split(" - ")
        if (parts.size >= 2) {
            val potentialIndex = parts[0].trim().toIntOrNull()
            if (potentialIndex != null) {
                trackNumber = potentialIndex
                title = parts.drop(1).joinToString(" - ")
            } else {
                artist = parts[0].trim()
                title = parts.drop(1).joinToString(" - ").trim()
            }
        }

        val inspected = AudioFileInspector.inspectTrackFull(
            context = context,
            uri = fileUri,
            displayName = displayName,
            mimeType = mimeType,
            knownSizeBytes = knownSizeBytes,
            includeTags = true
        )

        if (!inspected.title.isNullOrBlank()) title = inspected.title
        if (!inspected.artist.isNullOrBlank()) artist = inspected.artist
        if (!inspected.album.isNullOrBlank()) album = inspected.album
        if (inspected.trackNumber != null && inspected.trackNumber > 0) trackNumber = inspected.trackNumber

        return AudioTrackItem(
            id = "file_${System.currentTimeMillis()}_${fileUri.hashCode()}_$index",
            title = title,
            artist = artist,
            album = album,
            durationMs = inspected.durationMs,
            uri = fileUri.toString(),
            isStream = false,
            format = inspected.format,
            sampleRate = AudioFileInspector.formatSampleRate(inspected.sampleRateHz),
            bitDepth = AudioFileInspector.formatBitDepth(inspected.bitsPerSample, inspected.isFloatPcm),
            bitrate = AudioFileInspector.formatBitrate(inspected.bitrateBps),
            folderName = folderName,
            trackNumber = trackNumber,
            fileSizeBytes = inspected.fileSizeBytes,
            channelCount = inspected.channelCount,
            sampleRateHz = inspected.sampleRateHz,
            bitsPerSample = inspected.bitsPerSample,
            bitrateBps = inspected.bitrateBps
        )
    }

    private fun deriveFolderDisplayName(treeUri: Uri, docId: String): String {
        return try {
            val parts = docId.split(":")
            if (parts.size > 1 && parts[1].isNotBlank()) {
                val clean = parts[1].trimEnd('/')
                clean.substringAfterLast('/')
            } else {
                treeUri.lastPathSegment?.substringAfterLast(':') ?: "Music Folder"
            }
        } catch (_: Exception) {
            "Music Folder"
        }
    }

    /**
     * Helper to organize tracks according to the user's preferred organization mode.
     */
    fun organizeTracks(
        tracks: List<AudioTrackItem>,
        mode: MusicOrganizationMode
    ): Map<String, List<Pair<Int, AudioTrackItem>>> {
        val indexedTracks = tracks.mapIndexed { index, track -> Pair(index, track) }
        return organizeIndexedTracks(indexedTracks, mode)
    }

    /**
     * Organizes already-indexed tracks while preserving original playlist indices 1-to-1.
     */
    fun organizeIndexedTracks(
        indexedTracks: List<Pair<Int, AudioTrackItem>>,
        mode: MusicOrganizationMode
    ): Map<String, List<Pair<Int, AudioTrackItem>>> {
        return when (mode) {
            MusicOrganizationMode.BY_SONG -> {
                indexedTracks
                    .sortedBy { it.second.title.lowercase(Locale.ROOT) }
                    .groupBy {
                        val firstChar = it.second.title.trim().firstOrNull()?.uppercaseChar() ?: '#'
                        if (firstChar.isLetter()) firstChar.toString() else "#"
                    }
            }
            MusicOrganizationMode.BY_ARTIST -> {
                indexedTracks
                    .sortedWith(compareBy({ it.second.artist.lowercase(Locale.ROOT) }, { it.second.album }, { it.second.trackNumber }))
                    .groupBy { it.second.artist }
            }
            MusicOrganizationMode.BY_ALBUM -> {
                indexedTracks
                    .sortedWith(compareBy({ it.second.album.lowercase(Locale.ROOT) }, { it.second.trackNumber }, { it.second.title }))
                    .groupBy { "${it.second.album} • ${it.second.artist}" }
            }
            MusicOrganizationMode.BY_GENRE_FORMAT -> {
                indexedTracks
                    .sortedWith(compareBy({ it.second.format }, { it.second.title }))
                    .groupBy {
                        if (it.second.isStream) "Internet Radio Stream (${it.second.streamGenre.ifEmpty { "Shoutcast" }})"
                        else "${it.second.format} (${it.second.sampleRate} • ${it.second.bitDepth})"
                    }
            }
            MusicOrganizationMode.BY_FOLDER -> {
                indexedTracks
                    .sortedWith(compareBy({ it.second.folderName }, { it.second.trackNumber }, { it.second.title }))
                    .groupBy { "📁 ${it.second.folderName}" }
            }
        }
    }
}
