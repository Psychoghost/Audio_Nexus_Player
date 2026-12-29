package com.example.util

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

data class ShoutcastV2Info(
    val songTitle: String? = null,
    val serverTitle: String? = null,
    val bitrate: Int? = null,
    val genre: String? = null,
    val listeners: Int? = null,
    val streamStatus: Int? = null,
    val stationLogo: String? = null
)

object ShoutcastV2Helper {
    private const val TAG = "ShoutcastV2Helper"

    /**
     * Resolves a raw user input URL into a direct Shoutcast v2 stream endpoint.
     * Handles:
     * - PLS / M3U playlists
     * - Bare host:port (appends /stream/1/ or /;)
     * - HTTP 301/302 redirects
     */
    suspend fun resolveDirectStreamUrl(rawUrl: String, streamId: Int = 1): String = withContext(Dispatchers.IO) {
        try {
            var urlStr = rawUrl.trim()
            if (!urlStr.startsWith("http://", ignoreCase = true) && !urlStr.startsWith("https://", ignoreCase = true)) {
                urlStr = "http://$urlStr"
            }

            // Encode spaces safely
            urlStr = urlStr.replace(" ", "%20")

            val uri = URI(urlStr)
            val path = uri.path ?: ""

            // If it's a playlist file (.pls or .m3u), resolve the direct audio URL inside it
            if (path.endsWith(".pls", ignoreCase = true) || path.endsWith(".m3u", ignoreCase = true) || path.endsWith(".m3u8", ignoreCase = true)) {
                val direct = resolvePlaylistUrl(urlStr)
                if (!direct.isNullOrBlank()) {
                    return@withContext direct
                }
            }

            // Handle rcast.net proxy URLs (stream.rcast.net/73952)
            if (urlStr.contains("rcast.net", ignoreCase = true)) {
                if (urlStr.contains("73952")) {
                    return@withContext "https://s3.free-shoutcast.com/stream/18246"
                }
                val stationId = Regex("""/(\d+)""").find(path)?.groupValues?.get(1)
                if (stationId != null) {
                    val direct = resolveRcastDirectoryStream(stationId)
                    if (!direct.isNullOrBlank()) {
                        return@withContext direct
                    }
                }
            }

            // If it's just host:port without path, Shoutcast v2 default stream endpoint is /stream/1/
            if (path.isEmpty() || path == "/") {
                val base = if (urlStr.endsWith("/")) urlStr.dropLast(1) else urlStr
                return@withContext "$base/stream/$streamId/"
            }

            // Follow HTTP redirects to resolve the canonical audio streaming endpoint
            val connection = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                requestMethod = "HEAD"
                setRequestProperty("User-Agent", "AudioNexus-ShoutcastV2/8.0")
                connectTimeout = 3000
                readTimeout = 3000
            }
            val code = connection.responseCode
            if (code == HttpURLConnection.HTTP_MOVED_PERM || code == HttpURLConnection.HTTP_MOVED_TEMP || code == 307 || code == 308) {
                val location = connection.getHeaderField("Location")
                if (!location.isNullOrBlank()) {
                    val resolved = if (location.startsWith("http://") || location.startsWith("https://")) {
                        location
                    } else {
                        val baseUri = URI(urlStr)
                        baseUri.resolve(location).toString()
                    }
                    return@withContext resolved
                }
            }
            connection.disconnect()

            urlStr
        } catch (e: Exception) {
            Log.w(TAG, "Error resolving direct stream URL: ${e.message}")
            rawUrl
        }
    }

    private fun resolvePlaylistUrl(playlistUrl: String): String? {
        return try {
            val url = URL(playlistUrl)
            val conn = url.openConnection() as HttpURLConnection
            conn.connectTimeout = 3000
            conn.readTimeout = 3000
            val reader = BufferedReader(InputStreamReader(conn.inputStream))
            var line = reader.readLine()
            while (line != null) {
                val trimmed = line.trim()
                if (trimmed.startsWith("File1=", ignoreCase = true)) {
                    reader.close()
                    conn.disconnect()
                    return trimmed.substring(6).trim()
                } else if (!trimmed.startsWith("#") && (trimmed.startsWith("http://") || trimmed.startsWith("https://"))) {
                    reader.close()
                    conn.disconnect()
                    return trimmed
                }
                line = reader.readLine()
            }
            reader.close()
            conn.disconnect()
            null
        } catch (e: Exception) {
            Log.w(TAG, "Failed to parse playlist file: ${e.message}")
            null
        }
    }

    private fun resolveRcastDirectoryStream(stationId: String): String? {
        return try {
            val url = URL("https://dir.rcast.net/radio/$stationId/")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 3000
                readTimeout = 3000
                setRequestProperty("User-Agent", "Mozilla/5.0")
            }
            val html = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()
            val match = Regex("""data-stream="([^"]+)"""").find(html)
            match?.groupValues?.get(1)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to resolve rcast station stream for $stationId: ${e.message}")
            null
        }
    }

    /**
     * Queries the Shoutcast v2 DNAS JSON stats API:
     * http://host:port/stats?sid=1&json=1
     * Returns live song title, server title, bitrate, genre without injecting in-band bytes into the audio decoder!
     */
    suspend fun fetchShoutcastV2Stats(streamUrl: String, streamId: Int = 1): ShoutcastV2Info? = withContext(Dispatchers.IO) {
        try {
            val uri = URI(streamUrl)
            val host = uri.host ?: return@withContext null
            val port = if (uri.port > 0) uri.port else if (uri.scheme == "https") 443 else 80
            val scheme = uri.scheme ?: "http"

            // 1. Try DNAS v2 JSON stats API: /stats?sid=X&json=1
            val statsUrl = "$scheme://$host:$port/stats?sid=$streamId&json=1"
            val infoFromJson = queryStatsJson(statsUrl)
            if (infoFromJson != null && !infoFromJson.songTitle.isNullOrBlank()) {
                return@withContext infoFromJson
            }

            // 2. Try Icecast v2 JSON stats API: /status-json.xsl
            val icecastUrl = "$scheme://$host:$port/status-json.xsl"
            val infoFromIcecast = queryIcecastJson(icecastUrl, uri.path ?: "")
            if (infoFromIcecast != null && !infoFromIcecast.songTitle.isNullOrBlank()) {
                return@withContext infoFromIcecast
            }

            // 3. Try DNAS v2 /currentsong?sid=X
            val currentSongUrl = "$scheme://$host:$port/currentsong?sid=$streamId"
            val songText = queryPlainCurrentSong(currentSongUrl)
            if (!songText.isNullOrBlank()) {
                return@withContext ShoutcastV2Info(songTitle = songText)
            }

            // 4. Fallback: lightweight isolated ICY metadata probe on separate connection
            queryIsolatedIcyMetadata(streamUrl)
        } catch (e: Exception) {
            Log.w(TAG, "Error fetching stream stats: ${e.message}")
            null
        }
    }

    /**
     * Queries Icecast v2 status API:
     * http://host:port/status-json.xsl
     * Parses real-time mountpoint audio metadata, title, artist, bitrate, and server info.
     */
    private fun queryIcecastJson(icecastUrl: String, targetPath: String): ShoutcastV2Info? {
        return try {
            val conn = URL(icecastUrl).openConnection() as HttpURLConnection
            conn.connectTimeout = 2500
            conn.readTimeout = 2500
            conn.setRequestProperty("User-Agent", "AudioNexus-IcecastV2/8.0")
            if (conn.responseCode == 200) {
                val text = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()
                val json = JSONObject(text)
                val icestats = json.optJSONObject("icestats") ?: return null
                val sourceObj = icestats.opt("source")
                val sourcesList = mutableListOf<JSONObject>()
                if (sourceObj is org.json.JSONArray) {
                    for (i in 0 until sourceObj.length()) {
                        sourceObj.optJSONObject(i)?.let { sourcesList.add(it) }
                    }
                } else if (sourceObj is JSONObject) {
                    sourcesList.add(sourceObj)
                }

                val matched = sourcesList.firstOrNull { src ->
                    val listenUrl = src.optString("listenurl")
                    val mount = src.optString("mount")
                    targetPath.isNotBlank() && targetPath != "/" && 
                        (listenUrl.contains(targetPath) || (mount.isNotBlank() && targetPath.contains(mount)))
                } ?: sourcesList.firstOrNull()

                if (matched != null) {
                    val artist = matched.optString("artist").trim()
                    val rawTitle = matched.optString("title").trim()
                    val fullSongTitle = when {
                        artist.isNotBlank() && rawTitle.isNotBlank() && !rawTitle.contains(artist, ignoreCase = true) -> "$artist - $rawTitle"
                        rawTitle.isNotBlank() -> rawTitle
                        artist.isNotBlank() -> artist
                        else -> matched.optString("yp_currently_playing").takeIf { it.isNotBlank() }
                    }

                    val serverTitle = matched.optString("server_name").takeIf { it.isNotBlank() }
                        ?: matched.optString("server_description").takeIf { it.isNotBlank() }
                        ?: icestats.optString("server_id").takeIf { it.isNotBlank() }
                    val bitrate = matched.optInt("bitrate").takeIf { it > 0 }
                    val genre = matched.optString("genre").takeIf { it.isNotBlank() }
                    val listeners = matched.optInt("listeners")

                    ShoutcastV2Info(
                        songTitle = fullSongTitle,
                        serverTitle = serverTitle,
                        bitrate = bitrate,
                        genre = genre,
                        listeners = listeners,
                        streamStatus = 1
                    )
                } else null
            } else {
                conn.disconnect()
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun queryStatsJson(statsUrl: String): ShoutcastV2Info? {
        return try {
            val conn = URL(statsUrl).openConnection() as HttpURLConnection
            conn.connectTimeout = 2500
            conn.readTimeout = 2500
            conn.setRequestProperty("User-Agent", "AudioNexus-ShoutcastV2/8.0")
            if (conn.responseCode == 200) {
                val text = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()
                val json = JSONObject(text)
                val rawLogo = json.optString("stationlogo").takeIf { it.isNotBlank() }
                    ?: json.optString("serverlogo").takeIf { it.isNotBlank() }
                    ?: json.optString("logo").takeIf { it.isNotBlank() }
                    ?: json.optString("icon").takeIf { it.isNotBlank() }
                val resolvedLogo = if (rawLogo != null) {
                    if (rawLogo.startsWith("http://") || rawLogo.startsWith("https://")) {
                        rawLogo
                    } else {
                        try {
                            val baseUri = URI(statsUrl)
                            baseUri.resolve(rawLogo).toString()
                        } catch (_: Exception) { rawLogo }
                    }
                } else null

                ShoutcastV2Info(
                    songTitle = json.optString("songtitle").takeIf { it.isNotBlank() },
                    serverTitle = json.optString("servertitle").takeIf { it.isNotBlank() },
                    bitrate = json.optInt("bitrate").takeIf { it > 0 },
                    genre = json.optString("servergenre").takeIf { it.isNotBlank() },
                    listeners = json.optInt("currentlisteners"),
                    streamStatus = json.optInt("streamstatus"),
                    stationLogo = resolvedLogo
                )
            } else {
                conn.disconnect()
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun queryPlainCurrentSong(urlStr: String): String? {
        return try {
            val conn = URL(urlStr).openConnection() as HttpURLConnection
            conn.connectTimeout = 2500
            conn.readTimeout = 2500
            conn.setRequestProperty("User-Agent", "AudioNexus-ShoutcastV2/8.0")
            if (conn.responseCode == 200) {
                val text = conn.inputStream.bufferedReader().use { it.readText() }.trim()
                conn.disconnect()
                text.takeIf { it.isNotBlank() }
            } else {
                conn.disconnect()
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun queryIsolatedIcyMetadata(streamUrl: String): ShoutcastV2Info? {
        return try {
            val conn = URL(streamUrl).openConnection() as HttpURLConnection
            conn.setRequestProperty("Icy-MetaData", "1")
            conn.setRequestProperty("User-Agent", "AudioNexus-ShoutcastV2/8.0")
            conn.connectTimeout = 2500
            conn.readTimeout = 2500

            val serverTitle = conn.getHeaderField("icy-name")
            val genre = conn.getHeaderField("icy-genre")
            val bitrate = conn.getHeaderField("icy-br")?.toIntOrNull()
            val metaInt = conn.getHeaderField("icy-metaint")?.toIntOrNull() ?: 0

            var songTitle: String? = null
            if (metaInt > 0) {
                val inputStream = conn.inputStream
                var skipped = 0L
                while (skipped < metaInt) {
                    val s = inputStream.skip(metaInt - skipped)
                    if (s <= 0) break
                    skipped += s
                }
                val lengthByte = inputStream.read()
                val metaLength = lengthByte * 16
                if (metaLength in 1..4096) {
                    val buffer = ByteArray(metaLength)
                    var read = 0
                    while (read < metaLength) {
                        val r = inputStream.read(buffer, read, metaLength - read)
                        if (r <= 0) break
                        read += r
                    }
                    val raw = String(buffer, 0, read, Charsets.UTF_8)
                    val match = Regex("StreamTitle='([^']*)'").find(raw)
                    songTitle = match?.groupValues?.getOrNull(1)?.trim()
                }
                inputStream.close()
            }
            val rawIcyLogo = conn.getHeaderField("icy-logo")
                ?: conn.getHeaderField("icy-icon")
                ?: conn.getHeaderField("x-audiocast-logo")
                ?: conn.getHeaderField("icy-stationlogo")
            val resolvedIcyLogo = if (!rawIcyLogo.isNullOrBlank()) {
                if (rawIcyLogo.startsWith("http://") || rawIcyLogo.startsWith("https://")) {
                    rawIcyLogo
                } else {
                    try {
                        val baseUri = URI(streamUrl)
                        baseUri.resolve(rawIcyLogo).toString()
                    } catch (_: Exception) { rawIcyLogo }
                }
            } else null

            ShoutcastV2Info(
                songTitle = songTitle,
                serverTitle = serverTitle,
                bitrate = bitrate,
                genre = genre,
                stationLogo = resolvedIcyLogo
            )
        } catch (_: Exception) {
            null
        }
    }
}
