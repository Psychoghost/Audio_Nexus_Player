package com.example.util

import android.content.Context
import android.net.Uri
import android.util.Log
import com.example.model.AudioTrackItem
import com.example.model.deduplicated
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.io.StringReader

object PlaylistFileParser {

    private const val TAG = "PlaylistFileParser"

    data class PlaylistParseResult(
        val playlistName: String,
        val tracks: List<AudioTrackItem>,
        val streamCount: Int,
        val localCount: Int
    )

    /**
     * Parse any playlist file (M3U, M3U8, PLS, XSPF, ASX, or plain URL list) from a URI.
     */
    fun parsePlaylist(context: Context, uri: Uri, customName: String? = null): PlaylistParseResult {
        val detectedName = customName
            ?: uri.lastPathSegment?.substringAfterLast("/")?.substringBeforeLast(".")
            ?: "Imported Radio Playlist"

        return try {
            val inputStream = context.contentResolver.openInputStream(uri)
            if (inputStream != null) {
                parseFromStream(inputStream, detectedName)
            } else {
                PlaylistParseResult(detectedName, emptyList(), 0, 0)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed reading playlist from uri $uri: ${e.message}", e)
            PlaylistParseResult(detectedName, emptyList(), 0, 0)
        }
    }

    /**
     * Parse playlist from InputStream with auto-detection of format.
     */
    fun parseFromStream(inputStream: InputStream, playlistName: String): PlaylistParseResult {
        val content = inputStream.bufferedReader().use { it.readText() }
        return parseContent(content, playlistName)
    }

    /**
     * Parse playlist content string by auto-detecting format.
     */
    fun parseContent(content: String, playlistName: String): PlaylistParseResult {
        val trimmed = content.trim()
        val lower = trimmed.lowercase()

        val tracks = when {
            lower.contains("<playlist") && lower.contains("<tracklist") -> {
                parseXspf(content, playlistName)
            }
            lower.startsWith("<asx") || lower.contains("<asx") -> {
                parseAsx(content, playlistName)
            }
            lower.startsWith("[playlist]") || lower.contains("file1=") || lower.contains("file2=") -> {
                parsePls(content, playlistName)
            }
            else -> {
                // Default to M3U / M3U8 / line-based URL list
                parseM3u(content, playlistName)
            }
        }

        val uniqueTracks = tracks.deduplicated()
        val streams = uniqueTracks.count { it.isStream }
        val locals = uniqueTracks.size - streams
        return PlaylistParseResult(playlistName, uniqueTracks, streams, locals)
    }

    /**
     * Parse M3U / M3U8 playlists (Standard, Extended #EXTINF, and IPTV metadata).
     */
    private fun parseM3u(content: String, playlistName: String): List<AudioTrackItem> {
        val tracks = mutableListOf<AudioTrackItem>()
        var currentTitle: String? = null
        var currentArtist: String? = null
        var currentGroup: String? = null
        var currentLogo: String? = null
        var trackIndex = 1

        val lines = content.lines()
        for (rawLine in lines) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue

            if (line.startsWith("#EXTINF:", ignoreCase = true)) {
                // Example: #EXTINF:-1 tvg-logo="http://..." group-title="Music",Artist - Title
                val info = line.substringAfter("#EXTINF:")
                val commaIndex = info.lastIndexOf(',')
                val titlePart = if (commaIndex >= 0) info.substring(commaIndex + 1).trim() else info.trim()

                // Extract tvg-logo or logo if present
                if (line.contains("tvg-logo=\"", ignoreCase = true)) {
                    val logo = line.substringAfter("tvg-logo=\"").substringBefore("\"")
                    if (logo.isNotBlank()) currentLogo = logo
                } else if (line.contains("logo=\"", ignoreCase = true)) {
                    val logo = line.substringAfter("logo=\"").substringBefore("\"")
                    if (logo.isNotBlank()) currentLogo = logo
                }

                // Extract group-title if present
                if (line.contains("group-title=\"", ignoreCase = true)) {
                    val group = line.substringAfter("group-title=\"").substringBefore("\"")
                    if (group.isNotBlank()) currentGroup = group
                }

                if (titlePart.contains(" - ")) {
                    currentArtist = titlePart.substringBefore(" - ").trim()
                    currentTitle = titlePart.substringAfter(" - ").trim()
                } else if (titlePart.isNotBlank()) {
                    currentTitle = titlePart
                    currentArtist = playlistName
                }
            } else if (!line.startsWith("#")) {
                // This line is a URL or file path!
                val uriStr = line
                val isStream = isStreamUri(uriStr)

                val finalTitle = currentTitle ?: extractTitleFromUri(uriStr)
                val finalArtist = currentArtist ?: (if (isStream) playlistName else "Local Media")
                val finalGenre = currentGroup ?: if (isStream) "Internet Radio" else "Playlist Audio"

                val format = if (isStream) {
                    "SHOUTCAST"
                } else {
                    detectFormatFromUri(uriStr)
                }

                tracks.add(
                    AudioTrackItem(
                        id = "imported_${System.currentTimeMillis()}_${trackIndex}_${uriStr.hashCode()}",
                        title = finalTitle,
                        artist = finalArtist,
                        album = playlistName,
                        durationMs = 0L,
                        uri = uriStr,
                        isStream = isStream,
                        format = format,
                        sampleRate = "44.1 kHz",
                        bitDepth = "16-bit",
                        bitrate = if (isStream) "320 kbps" else "1411 kbps",
                        streamGenre = finalGenre,
                        streamServer = if (isStream) extractServerDomain(uriStr) else "",
                        folderName = playlistName,
                        trackNumber = trackIndex++,
                        artworkUri = currentLogo
                    )
                )

                // Reset per-item attributes
                currentTitle = null
                currentArtist = null
                currentGroup = null
                currentLogo = null
            }
        }

        return tracks
    }

    /**
     * Parse Shoutcast / Audio Nexus PLS format:
     * [playlist]
     * File1=http://...
     * Title1=...
     * Length1=-1
     */
    private fun parsePls(content: String, playlistName: String): List<AudioTrackItem> {
        val tracks = mutableListOf<AudioTrackItem>()
        val fileMap = mutableMapOf<Int, String>()
        val titleMap = mutableMapOf<Int, String>()
        val lengthMap = mutableMapOf<Int, Long>()

        val lines = content.lines()
        for (rawLine in lines) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("[")) continue

            val eqIndex = line.indexOf('=')
            if (eqIndex <= 0) continue

            val key = line.substring(0, eqIndex).trim().lowercase()
            val value = line.substring(eqIndex + 1).trim()

            when {
                key.startsWith("file") -> {
                    val num = key.removePrefix("file").toIntOrNull()
                    if (num != null && value.isNotBlank()) fileMap[num] = value
                }
                key.startsWith("title") -> {
                    val num = key.removePrefix("title").toIntOrNull()
                    if (num != null && value.isNotBlank()) titleMap[num] = value
                }
                key.startsWith("length") -> {
                    val num = key.removePrefix("length").toIntOrNull()
                    val sec = value.toLongOrNull()
                    if (num != null && sec != null && sec > 0) lengthMap[num] = sec * 1000L
                }
            }
        }

        val sortedIndices = fileMap.keys.sorted()
        var trackIndex = 1
        for (idx in sortedIndices) {
            val uriStr = fileMap[idx] ?: continue
            val rawTitle = titleMap[idx] ?: extractTitleFromUri(uriStr)
            val isStream = isStreamUri(uriStr)

            val (artist, title) = if (rawTitle.contains(" - ")) {
                Pair(rawTitle.substringBefore(" - ").trim(), rawTitle.substringAfter(" - ").trim())
            } else {
                Pair(playlistName, rawTitle)
            }

            tracks.add(
                AudioTrackItem(
                    id = "pls_${System.currentTimeMillis()}_${trackIndex}_${uriStr.hashCode()}",
                    title = title,
                    artist = artist,
                    album = playlistName,
                    durationMs = lengthMap[idx] ?: 0L,
                    uri = uriStr,
                    isStream = isStream,
                    format = if (isStream) "SHOUTCAST" else detectFormatFromUri(uriStr),
                    sampleRate = "44.1 kHz",
                    bitDepth = "16-bit",
                    bitrate = "320 kbps",
                    streamGenre = "Internet Radio",
                    streamServer = if (isStream) extractServerDomain(uriStr) else "",
                    folderName = playlistName,
                    trackNumber = trackIndex++
                )
            )
        }

        return tracks
    }

    /**
     * Parse XSPF (XML Shareable Playlist Format)
     */
    private fun parseXspf(content: String, playlistName: String): List<AudioTrackItem> {
        val tracks = mutableListOf<AudioTrackItem>()
        try {
            val factory = XmlPullParserFactory.newInstance()
            val parser = factory.newPullParser()
            parser.setInput(StringReader(content))

            var eventType = parser.eventType
            var inTrack = false
            var currentTag = ""
            var location: String? = null
            var title: String? = null
            var creator: String? = null
            var album: String? = null
            var durationMs: Long = 0L
            var trackIndex = 1

            while (eventType != XmlPullParser.END_DOCUMENT) {
                when (eventType) {
                    XmlPullParser.START_TAG -> {
                        currentTag = parser.name.lowercase()
                        if (currentTag == "track") {
                            inTrack = true
                            location = null
                            title = null
                            creator = null
                            album = null
                            durationMs = 0L
                        }
                    }
                    XmlPullParser.TEXT -> {
                        if (inTrack) {
                            val text = parser.text.trim()
                            if (text.isNotEmpty()) {
                                when (currentTag) {
                                    "location" -> location = text
                                    "title" -> title = text
                                    "creator" -> creator = text
                                    "album" -> album = text
                                    "duration" -> durationMs = text.toLongOrNull() ?: 0L
                                }
                            }
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        val endTag = parser.name.lowercase()
                        if (endTag == "track") {
                            if (!location.isNullOrBlank()) {
                                val uriStr = location
                                val isStream = isStreamUri(uriStr)
                                tracks.add(
                                    AudioTrackItem(
                                        id = "xspf_${System.currentTimeMillis()}_${trackIndex}_${uriStr.hashCode()}",
                                        title = title ?: extractTitleFromUri(uriStr),
                                        artist = creator ?: playlistName,
                                        album = album ?: playlistName,
                                        durationMs = durationMs,
                                        uri = uriStr,
                                        isStream = isStream,
                                        format = if (isStream) "SHOUTCAST" else detectFormatFromUri(uriStr),
                                        sampleRate = "44.1 kHz",
                                        bitDepth = "16-bit",
                                        bitrate = "320 kbps",
                                        streamGenre = "Internet Radio",
                                        streamServer = if (isStream) extractServerDomain(uriStr) else "",
                                        folderName = playlistName,
                                        trackNumber = trackIndex++
                                    )
                                )
                            }
                            inTrack = false
                        }
                        currentTag = ""
                    }
                }
                eventType = parser.next()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error parsing XSPF XML", e)
        }
        return tracks
    }

    /**
     * Parse Windows Media ASX format:
     * <asx><entry><title>...</title><ref href="..." /></entry></asx>
     */
    private fun parseAsx(content: String, playlistName: String): List<AudioTrackItem> {
        val tracks = mutableListOf<AudioTrackItem>()
        try {
            val factory = XmlPullParserFactory.newInstance()
            val parser = factory.newPullParser()
            parser.setInput(StringReader(content))

            var eventType = parser.eventType
            var inEntry = false
            var currentTag = ""
            var title: String? = null
            var author: String? = null
            var refHref: String? = null
            var trackIndex = 1

            while (eventType != XmlPullParser.END_DOCUMENT) {
                when (eventType) {
                    XmlPullParser.START_TAG -> {
                        currentTag = parser.name.lowercase()
                        if (currentTag == "entry") {
                            inEntry = true
                            title = null
                            author = null
                            refHref = null
                        } else if (inEntry && currentTag == "ref") {
                            // Check attribute href
                            for (i in 0 until parser.attributeCount) {
                                if (parser.getAttributeName(i).equals("href", ignoreCase = true)) {
                                    refHref = parser.getAttributeValue(i).trim()
                                    break
                                }
                            }
                        }
                    }
                    XmlPullParser.TEXT -> {
                        if (inEntry) {
                            val text = parser.text.trim()
                            if (text.isNotEmpty()) {
                                when (currentTag) {
                                    "title" -> title = text
                                    "author" -> author = text
                                }
                            }
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        val endTag = parser.name.lowercase()
                        if (endTag == "entry") {
                            if (!refHref.isNullOrBlank()) {
                                val uriStr = refHref
                                val isStream = isStreamUri(uriStr)
                                tracks.add(
                                    AudioTrackItem(
                                        id = "asx_${System.currentTimeMillis()}_${trackIndex}_${uriStr.hashCode()}",
                                        title = title ?: extractTitleFromUri(uriStr),
                                        artist = author ?: playlistName,
                                        album = playlistName,
                                        durationMs = 0L,
                                        uri = uriStr,
                                        isStream = isStream,
                                        format = if (isStream) "SHOUTCAST" else detectFormatFromUri(uriStr),
                                        sampleRate = "44.1 kHz",
                                        bitDepth = "16-bit",
                                        bitrate = "320 kbps",
                                        streamGenre = "Internet Radio",
                                        streamServer = if (isStream) extractServerDomain(uriStr) else "",
                                        folderName = playlistName,
                                        trackNumber = trackIndex++
                                    )
                                )
                            }
                            inEntry = false
                        }
                        currentTag = ""
                    }
                }
                eventType = parser.next()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error parsing ASX playlist", e)
        }
        return tracks
    }

    private fun isStreamUri(uriStr: String): Boolean {
        val lower = uriStr.lowercase()
        return lower.startsWith("http://") ||
                lower.startsWith("https://") ||
                lower.startsWith("mms://") ||
                lower.startsWith("rtsp://") ||
                lower.startsWith("icecast://")
    }

    private fun detectFormatFromUri(uriStr: String): String {
        val lower = uriStr.lowercase()
        return when {
            lower.endsWith(".flac") -> "FLAC"
            lower.endsWith(".wav") -> "WAV"
            lower.endsWith(".ogg") || lower.endsWith(".opus") -> "OGG"
            lower.endsWith(".m4a") || lower.endsWith(".aac") -> "AAC"
            lower.endsWith(".mp3") -> "MP3"
            else -> "AUDIO"
        }
    }

    private fun extractTitleFromUri(uriStr: String): String {
        val decoded = try { Uri.decode(uriStr) } catch (_: Exception) { uriStr }
        val segment = decoded.substringAfterLast("/").substringBeforeLast(".")
        return if (segment.isNotBlank()) segment else uriStr
    }

    private fun extractServerDomain(uriStr: String): String {
        return try {
            val uri = Uri.parse(uriStr)
            uri.host ?: "Shoutcast Server"
        } catch (_: Exception) {
            "Shoutcast Server"
        }
    }
}
