package com.example.model

enum class MusicOrganizationMode(val label: String, val iconText: String, val description: String) {
    BY_SONG("Songs", "♫", "Listed alphabetically by song title"),
    BY_ARTIST("Artists", "👤", "Organized by artist"),
    BY_ALBUM("Albums", "💿", "Organized by album"),
    BY_GENRE_FORMAT("Format", "🏷", "Grouped by audio format & bitrate"),
    BY_FOLDER("Folders", "📁", "Organized by folder location")
}

data class MusicFolderPreset(
    val id: String,
    val name: String,
    val description: String,
    val tracks: List<AudioTrackItem>
)

data class AudioTrackItem(
    val id: String,
    val title: String,
    val artist: String,
    val album: String = "Audio Nexus High-Res Collection",
    val durationMs: Long = 0L,
    val uri: String,
    val isStream: Boolean = false,
    val format: String = "FLAC",       // FLAC, WAV, ALAC, MP3, AAC, OGG, OPUS, AIFF, SHOUTCAST
    val sampleRate: String = "44.1 kHz", // Actual kHz string
    val bitDepth: String = "16-bit",     // Actual resolution string (16-bit, 24-bit, 32-bit, 32-bit Float)
    val bitrate: String = "-- kbps",     // Actual kbps string
    val streamGenre: String = "",
    val streamServer: String = "",
    val isBundledHighRes: Boolean = false,
    val folderName: String = "Music Library",
    val trackNumber: Int = 1,
    val artworkUri: String? = null,
    val fileSizeBytes: Long = 0L,
    val channelCount: Int = 2,
    val sampleRateHz: Int = 0,
    val bitsPerSample: Int = 0,
    val bitrateBps: Int = 0
) {
    val displaySubtitle: String
        get() = if (isStream) "$artist • $streamGenre" else "$artist • $album"

    val cleanFormatLabel: String
        get() = format
            .replace(" 32b Float", "", ignoreCase = true)
            .replace(" 32-bit Float", "", ignoreCase = true)
            .replace(" Float", "", ignoreCase = true)
            .replace(" PCM", "", ignoreCase = true)
            .trim()
            .ifEmpty { format }

    val channelLayoutLabel: String
        get() = when {
            channelCount == 1 -> "MONO"
            channelCount == 2 || channelCount <= 0 -> "STEREO"
            channelCount == 6 -> "5.1 CH"
            channelCount == 8 -> "7.1 CH"
            else -> "${channelCount}CH"
        }

    val isHighRes: Boolean
        get() = !isStream && (
            sampleRateHz > 48000 ||
                bitsPerSample >= 24 ||
                sampleRate.contains("88.2") ||
                sampleRate.contains("96") ||
                sampleRate.contains("176.4") ||
                sampleRate.contains("192") ||
                sampleRate.contains("352") ||
                sampleRate.contains("384") ||
                bitDepth.contains("24") ||
                bitDepth.contains("32")
            )

    val formattedFileSize: String
        get() = formatBytesCompact(fileSizeBytes)

    val technicalSpecs: String
        get() = buildString {
            append("$cleanFormatLabel • $bitDepth • $sampleRate • $bitrate")
            if (fileSizeBytes > 0L) {
                append(" • $formattedFileSize")
            }
        }

    companion object {
        fun formatBytesCompact(bytes: Long): String {
            if (bytes <= 0L) return ""
            return when {
                bytes >= 1_073_741_824L -> String.format(java.util.Locale.US, "%.2f GB", bytes / 1_073_741_824.0)
                bytes >= 10L * 1_048_576L -> String.format(java.util.Locale.US, "%.1f MB", bytes / 1_048_576.0)
                bytes >= 1_048_576L -> String.format(java.util.Locale.US, "%.2f MB", bytes / 1_048_576.0)
                bytes >= 1024L -> String.format(java.util.Locale.US, "%.0f KB", bytes / 1024.0)
                else -> "$bytes B"
            }
        }
    }
}

object AudioNexusLibrary {
    // Stock audio files removed per user requirement.
    val defaultTracks: List<AudioTrackItem> = emptyList()

    // Curated internet radio station: NewCity Radio
    val curatedStreams: List<AudioTrackItem> = listOf(
        AudioTrackItem(
            id = "stream_newcity_radio",
            title = "NewCity Radio",
            artist = "NewCity Radio Live",
            album = "Live Webcast",
            uri = "https://s3.free-shoutcast.com/stream/18246",
            artworkUri = "https://newcityradio.wpcomstaging.com/wp-content/uploads/2026/09/img_0502.jpeg",
            isStream = true,
            format = "SHOUTCAST v2",
            sampleRate = "44.1 kHz",
            bitDepth = "16-bit",
            bitrate = "320 kbps",
            streamGenre = "Electronic • 80s • Podcasts",
            streamServer = "Shoutcast DNAS v2",
            folderName = "Internet Radio Streams"
        )
    )

    val folderPresets: List<MusicFolderPreset> = listOf(
        MusicFolderPreset(
            id = "folder_all",
            name = "Device Music Collection",
            description = "All music files discovered from device storage",
            tracks = emptyList()
        ),
        MusicFolderPreset(
            id = "folder_streams",
            name = "Internet Radio Streams",
            description = "24/7 Shoutcast and Icecast high-fidelity internet radio streams",
            tracks = curatedStreams
        )
    )
}

private fun decodedUriString(uri: String): String {
    val trimmed = uri.trim()
    if (trimmed.isEmpty()) return ""
    return try {
        android.net.Uri.decode(trimmed)
    } catch (_: Throwable) {
        trimmed
    }
}

private fun extractDecodedFilename(uri: String): String {
    val decoded = decodedUriString(uri).substringBefore('?')
    if (decoded.isEmpty()) return ""
    return decoded.substringAfterLast('/').substringAfterLast(':').trim().lowercase(java.util.Locale.ROOT)
}

private fun isGenericArtistName(artist: String): Boolean {
    val norm = artist.trim().lowercase(java.util.Locale.ROOT)
    return norm.isEmpty() || norm == "unknown artist" ||
        norm == "unknown" || norm == "<unknown>" ||
        norm == "local artist" || norm == "local audio" || norm == "device storage"
}

private fun isGenericAlbumName(album: String): Boolean {
    val norm = album.trim().lowercase(java.util.Locale.ROOT)
    return norm.isEmpty() || norm == "unknown album" ||
        norm == "unknown" || norm == "<unknown>" ||
        norm == "device storage" || norm == "saved media" ||
        norm == "audio nexus high-res collection" || norm == "imported audio files"
}

/**
 * Robust, high-speed duplicate detection between two audio items.
 * Checks exact URI, decoded URI, ID, same-folder filename, and normalized Title+Artist+Album+Duration.
 */
fun AudioTrackItem.isDuplicateOf(other: AudioTrackItem): Boolean {
    // 0. Live radio streams and local audio files are fundamentally different media types
    if (this.isStream != other.isStream) return false

    // 1. Direct ID match
    if (this.id.isNotBlank() && this.id == other.id) return true

    // 2. Direct URI match
    if (this.uri.isNotBlank() && this.uri.equals(other.uri, ignoreCase = true)) return true

    // 2b. Decoded URI match
    val decUriA = decodedUriString(this.uri)
    val decUriB = decodedUriString(other.uri)
    if (decUriA.isNotBlank() && decUriB.isNotBlank() && decUriA.equals(decUriB, ignoreCase = true)) {
        return true
    }

    // For live internet radio streams, ID and URI are the only valid unique identifiers.
    // Never match streams based on filename or generic title/artist!
    if (this.isStream) return false

    // 3. Same-folder decoded filename match (local files only; never collide different folders)
    val fnA = extractDecodedFilename(this.uri)
    val fnB = extractDecodedFilename(other.uri)
    val sameFolder = this.folderName.isNotBlank() &&
        this.folderName.equals(other.folderName, ignoreCase = true)
    if (sameFolder && fnA.isNotBlank() && fnA.contains('.') && fnA == fnB) {
        return true
    }

    // 4. Normalized Title and Artist match (local files only)
    val normTitleA = this.title.trim().substringBeforeLast('.').trim().lowercase(java.util.Locale.ROOT)
    val normTitleB = other.title.trim().substringBeforeLast('.').trim().lowercase(java.util.Locale.ROOT)

    if (normTitleA.isNotBlank() && normTitleA == normTitleB) {
        val normArtistA = this.artist.trim().lowercase(java.util.Locale.ROOT)
        val normArtistB = other.artist.trim().lowercase(java.util.Locale.ROOT)

        val isGenericA = isGenericArtistName(normArtistA)
        val isGenericB = isGenericArtistName(normArtistB)

        val sameArtist = (!isGenericA && !isGenericB && normArtistA == normArtistB) ||
            (isGenericA && isGenericB && (sameFolder || (fnA.isNotBlank() && fnA == fnB)))

        if (sameArtist) {
            val albumA = this.album.trim().lowercase(java.util.Locale.ROOT)
            val albumB = other.album.trim().lowercase(java.util.Locale.ROOT)
            val compatibleAlbum = isGenericAlbumName(albumA) || isGenericAlbumName(albumB) || albumA == albumB

            if (compatibleAlbum) {
                if (this.durationMs > 0L && other.durationMs > 0L) {
                    if (kotlin.math.abs(this.durationMs - other.durationMs) <= 4000L) {
                        return true
                    }
                } else if (this.durationMs == other.durationMs &&
                    (sameFolder || (fnA.isNotBlank() && fnA == fnB))
                ) {
                    return true
                }
            }
        }
    }

    return false
}

/**
 * Filter out all duplicate audio track items with O(N) average performance.
 * Preserves insertion order, never truncates distinct songs across folders/albums,
 * and stays consistent with isDuplicateOf().
 */
fun List<AudioTrackItem>.deduplicated(): List<AudioTrackItem> {
    if (this.size <= 1) return this

    val result = ArrayList<AudioTrackItem>(this.size)
    val seenUris = HashSet<String>(this.size * 2)
    val seenIds = HashSet<String>(this.size * 2)
    val seenFolderFilenames = HashSet<String>(this.size * 2)
    val candidatesByTitle = HashMap<String, MutableList<AudioTrackItem>>(this.size)

    for (item in this) {
        val uri = item.uri.trim()
        val id = item.id.trim()

        // 1. Direct & Decoded URI check
        val lowerUri = uri.lowercase(java.util.Locale.ROOT)
        val decUri = decodedUriString(lowerUri)
        if (uri.isNotEmpty()) {
            if (seenUris.contains(lowerUri) || seenUris.contains(decUri)) {
                continue
            }
        }

        // 2. Direct ID check
        if (id.isNotEmpty() && seenIds.contains(id)) {
            continue
        }

        // Live radio streams are only deduplicated by URI and ID.
        if (item.isStream) {
            if (uri.isNotEmpty()) {
                seenUris.add(lowerUri)
                seenUris.add(decUri)
            }
            if (id.isNotEmpty()) seenIds.add(id)
            result.add(item)
            continue
        }

        // 3. Same-folder decoded filename check for local files
        val decodedFilename = extractDecodedFilename(uri)
        val folderKey = if (item.folderName.isNotBlank() && decodedFilename.isNotEmpty() && decodedFilename.contains('.')) {
            "${item.folderName.trim().lowercase(java.util.Locale.ROOT)}|$decodedFilename"
        } else {
            ""
        }
        if (folderKey.isNotEmpty() && seenFolderFilenames.contains(folderKey)) {
            continue
        }

        // 4. Bucketed metadata duplicate check using isDuplicateOf()
        val normTitle = item.title.trim().substringBeforeLast('.').trim().lowercase(java.util.Locale.ROOT)
        if (normTitle.isNotEmpty()) {
            val bucket = candidatesByTitle[normTitle]
            if (bucket != null && bucket.any { it.isDuplicateOf(item) }) {
                continue
            }
            val targetBucket = bucket ?: ArrayList<AudioTrackItem>(2).also { candidatesByTitle[normTitle] = it }
            targetBucket.add(item)
        }

        if (uri.isNotEmpty()) {
            seenUris.add(lowerUri)
            seenUris.add(decUri)
        }
        if (id.isNotEmpty()) seenIds.add(id)
        if (folderKey.isNotEmpty()) seenFolderFilenames.add(folderKey)

        result.add(item)
    }
    return result
}
