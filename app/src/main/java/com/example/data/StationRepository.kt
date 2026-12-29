package com.example.data

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.compose.ui.graphics.Color
import com.example.model.AudioTrackItem
import com.example.model.deduplicated
import com.example.model.isDuplicateOf
import com.example.model.EqualizerState
import com.example.model.SkinRegistry
import com.example.model.SkinTheme
import com.example.model.UserCustomPlaylist
import com.example.model.WidgetCustomizationConfig
import com.example.model.withAdaptiveButtons
import org.json.JSONArray
import org.json.JSONObject

class StationRepository(context: Context) {

    private val appContext: Context = context.applicationContext
    private val prefs: SharedPreferences = appContext.getSharedPreferences("audionexus_storage", Context.MODE_PRIVATE)
    private val playlistFile: java.io.File
        get() = java.io.File(appContext.filesDir, "saved_playlist.json")

    companion object {
        private const val TAG = "StationRepository"
        private const val KEY_CUSTOM_STATIONS = "key_custom_stations"
        private const val KEY_SAVED_PLAYLIST = "key_saved_playlist"
        private const val KEY_USER_PLAYLISTS = "key_user_playlists"
        private const val KEY_SAVED_SKIN_ID = "key_saved_skin_id"
        private const val KEY_SAVED_SKIN_SCALE = "key_saved_skin_scale"
        private const val KEY_CUSTOM_SKINS = "key_custom_skins"
        private const val KEY_CUSTOM_WALLPAPER_PATH = "key_custom_wallpaper_path"
        private const val KEY_CUSTOM_WALLPAPER_NAME = "key_custom_wallpaper_name"
        private const val KEY_SAVED_COLOR_PRESETS = "key_saved_color_presets"
        private const val KEY_ACTIVE_SKIN_JSON = "key_active_skin_json"
        private const val KEY_DELETED_SKIN_IDS = "key_deleted_skin_ids"
        private const val KEY_UI_OPACITY = "key_ui_opacity"
        private const val KEY_SAVED_VISUALIZER_TYPE = "key_saved_visualizer_type"
        private const val KEY_WIDGET_OPACITY = "key_widget_opacity"
        private const val KEY_WIDGET_COLOR_THEME = "key_widget_color_theme"
        private const val KEY_WIDGET_SHOW_ALBUM_ART = "key_widget_show_album_art"
        private const val KEY_WIDGET_SHOW_FORMAT_BADGE = "key_widget_show_format_badge"
        private const val KEY_WIDGET_SHOW_TIME = "key_widget_show_time"
        private const val KEY_WIDGET_SHOW_APP_BTN = "key_widget_show_app_btn"
        private const val KEY_WIDGET_SHOW_VISUALIZER = "key_widget_show_visualizer"
        private const val KEY_EQ_ENABLED = "key_eq_enabled"
        private const val KEY_EQ_PREAMP = "key_eq_preamp"
        private const val KEY_EQ_PRESET = "key_eq_preset"
        private const val KEY_EQ_BASS = "key_eq_bass"
        private const val KEY_EQ_VIRTUALIZER = "key_eq_virtualizer"
        private const val KEY_EQ_BANDS = "key_eq_bands"
        private const val KEY_BIT_PERFECT_ENABLED = "key_bit_perfect_enabled"
        private const val KEY_32BIT_FLOAT_ENABLED = "key_32bit_float_enabled"
        private const val KEY_NATIVE_BIT_DEPTH_MODE = "key_native_bit_depth_mode"
        private const val KEY_SAMPLE_RATE_MODE = "key_sample_rate_mode"
        private const val KEY_PAUSE_ON_CALL_ENABLED = "key_pause_on_call_enabled"
        private const val KEY_AUTO_SYNC_MUSIC_ENABLED = "key_auto_sync_music_enabled"
        private const val KEY_LAST_MEDIA_SCAN_TIMESTAMP = "key_last_media_scan_timestamp"
        private const val KEY_LAST_PLAYED_TRACK_ID = "key_last_played_track_id"
        private const val KEY_LAST_PLAYED_TRACK_INDEX = "key_last_played_track_index"

        @Volatile
        private var INSTANCE: StationRepository? = null

        fun getInstance(context: Context): StationRepository {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: StationRepository(context.applicationContext).also { INSTANCE = it }
            }
        }
    }

    /**
     * Get all saved custom and favorite Shoutcast / Icecast radio stations.
     */
    fun getSavedStations(): List<AudioTrackItem> {
        val jsonString = prefs.getString(KEY_CUSTOM_STATIONS, null) ?: return emptyList()
        return try {
            val array = JSONArray(jsonString)
            val list = mutableListOf<AudioTrackItem>()
            var updated = false
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                var track = jsonToTrack(obj)
                if (track.uri.contains("stream.rcast.net/73952") || track.uri.contains("rcast.net/73952")) {
                    track = track.copy(
                        uri = "https://s3.free-shoutcast.com/stream/18246",
                        artworkUri = track.artworkUri ?: "https://newcityradio.wpcomstaging.com/wp-content/uploads/2026/09/img_0502.jpeg"
                    )
                    updated = true
                }
                list.add(track)
            }
            if (updated) {
                writeStationsToPrefs(list)
            }
            list
        } catch (e: Exception) {
            Log.e(TAG, "Error parsing saved stations", e)
            emptyList()
        }
    }

    /**
     * Save a new or updated radio station. Persists immediately.
     */
    fun saveStation(station: AudioTrackItem) {
        val currentList = getSavedStations().toMutableList()
        val existingIndex = currentList.indexOfFirst { it.uri == station.uri || it.id == station.id }
        if (existingIndex >= 0) {
            currentList[existingIndex] = station
        } else {
            currentList.add(station)
        }
        writeStationsToPrefs(currentList)
    }

    /**
     * Save multiple radio stations in batch (e.g. from imported M3U/PLS playlists).
     */
    fun saveStations(stations: List<AudioTrackItem>) {
        val currentList = getSavedStations().toMutableList()
        for (station in stations) {
            val existingIndex = currentList.indexOfFirst { it.uri == station.uri || it.id == station.id }
            if (existingIndex >= 0) {
                currentList[existingIndex] = station
            } else {
                currentList.add(station)
            }
        }
        writeStationsToPrefs(currentList)
    }

    /**
     * Remove a radio station by ID or URI.
     */
    fun removeStation(stationIdOrUri: String) {
        val currentList = getSavedStations().toMutableList()
        currentList.removeAll { it.id == stationIdOrUri || it.uri == stationIdOrUri }
        writeStationsToPrefs(currentList)
    }

    private fun writeStationsToPrefs(stations: List<AudioTrackItem>) {
        try {
            val array = JSONArray()
            for (station in stations) {
                array.put(trackToJson(station))
            }
            prefs.edit().putString(KEY_CUSTOM_STATIONS, array.toString()).apply()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to write stations to preferences", e)
        }
    }

    /**
     * Save the user's active playlist so all tracks persist across restarts without artificial caps.
     */
    fun savePlaylist(tracks: List<AudioTrackItem>) {
        try {
            val uniqueTracks = tracks.deduplicated()
            val array = JSONArray()
            for (t in uniqueTracks) {
                array.put(trackToJson(t))
            }
            val payload = array.toString()
            val tmpFile = java.io.File(appContext.filesDir, "saved_playlist.json.tmp")
            tmpFile.writeText(payload)
            if (!tmpFile.renameTo(playlistFile)) {
                playlistFile.writeText(payload)
                tmpFile.delete()
            }
            if (prefs.contains(KEY_SAVED_PLAYLIST)) {
                prefs.edit().remove(KEY_SAVED_PLAYLIST).apply()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save playlist", e)
        }
    }

    /**
     * Retrieve the user's saved playlist.
     */
    fun getSavedPlaylist(): List<AudioTrackItem> {
        val jsonString = try {
            val file = playlistFile
            if (file.exists() && file.length() > 0L) {
                file.readText()
            } else {
                prefs.getString(KEY_SAVED_PLAYLIST, null)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to read playlist file, falling back to prefs", e)
            prefs.getString(KEY_SAVED_PLAYLIST, null)
        } ?: return emptyList()

        return try {
            val array = JSONArray(jsonString)
            val list = ArrayList<AudioTrackItem>(array.length())
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                list.add(jsonToTrack(obj))
            }
            list.deduplicated()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse saved playlist", e)
            emptyList()
        }
    }

    private fun trackToJson(track: AudioTrackItem): JSONObject {
        return JSONObject().apply {
            put("id", track.id)
            put("title", track.title)
            put("artist", track.artist)
            put("album", track.album)
            put("durationMs", track.durationMs)
            put("uri", track.uri)
            put("isStream", track.isStream)
            put("format", track.format)
            put("sampleRate", track.sampleRate)
            put("bitDepth", track.bitDepth)
            put("bitrate", track.bitrate)
            put("streamGenre", track.streamGenre)
            put("streamServer", track.streamServer)
            put("isBundledHighRes", track.isBundledHighRes)
            put("folderName", track.folderName)
            put("trackNumber", track.trackNumber)
            put("artworkUri", track.artworkUri)
            put("fileSizeBytes", track.fileSizeBytes)
            put("channelCount", track.channelCount)
            put("sampleRateHz", track.sampleRateHz)
            put("bitsPerSample", track.bitsPerSample)
            put("bitrateBps", track.bitrateBps)
        }
    }

    private fun jsonToTrack(obj: JSONObject): AudioTrackItem {
        val rawId = obj.optString("id")
        val safeId = if (rawId.isBlank()) "track_${java.util.UUID.randomUUID()}" else rawId
        return AudioTrackItem(
            id = safeId,
            title = obj.optString("title", "Unknown"),
            artist = obj.optString("artist", "Unknown Artist"),
            album = obj.optString("album", "Saved Media"),
            durationMs = obj.optLong("durationMs", 0L),
            uri = obj.optString("uri", ""),
            isStream = obj.optBoolean("isStream", false),
            format = obj.optString("format", "MP3"),
            sampleRate = obj.optString("sampleRate", "44.1 kHz"),
            bitDepth = obj.optString("bitDepth", "16-bit"),
            bitrate = obj.optString("bitrate", "-- kbps"),
            streamGenre = obj.optString("streamGenre", ""),
            streamServer = obj.optString("streamServer", ""),
            isBundledHighRes = obj.optBoolean("isBundledHighRes", false),
            folderName = obj.optString("folderName", "Music"),
            trackNumber = obj.optInt("trackNumber", 1),
            artworkUri = obj.optString("artworkUri").takeIf { it.isNotBlank() }
                ?: if (rawId == "stream_newcity_radio" || obj.optString("title").contains("NewCity", ignoreCase = true) || obj.optString("uri").contains("18246")) {
                    "https://newcityradio.wpcomstaging.com/wp-content/uploads/2026/09/img_0502.jpeg"
                } else null,
            fileSizeBytes = obj.optLong("fileSizeBytes", 0L),
            channelCount = obj.optInt("channelCount", 2),
            sampleRateHz = obj.optInt("sampleRateHz", 0),
            bitsPerSample = obj.optInt("bitsPerSample", 0),
            bitrateBps = obj.optInt("bitrateBps", 0)
        )
    }

    /**
     * Persist the active skin / theme ID.
     */
    fun saveSkinId(skinId: String) {
        prefs.edit().putString(KEY_SAVED_SKIN_ID, skinId).apply()
    }

    /**
     * Persist the complete active skin theme JSON representation so custom/extracted colors stick across restarts.
     */
    fun saveActiveSkin(skin: SkinTheme) {
        try {
            val json = skinToJson(skin)
            prefs.edit()
                .putString(KEY_SAVED_SKIN_ID, skin.id)
                .putString(KEY_ACTIVE_SKIN_JSON, json.toString())
                .apply()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save active skin JSON", e)
        }
    }

    /**
     * Get the persisted active skin theme. Returns null if not set or invalid.
     */
    fun getActiveSkin(): SkinTheme? {
        val jsonStr = prefs.getString(KEY_ACTIVE_SKIN_JSON, null) ?: return null
        return try {
            jsonToSkin(JSONObject(jsonStr))
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse active skin JSON", e)
            null
        }
    }

    fun markSkinDeleted(skinId: String) {
        val current = getDeletedSkinIds().toMutableSet()
        current.add(skinId)
        prefs.edit().putStringSet(KEY_DELETED_SKIN_IDS, current).apply()
    }

    fun getDeletedSkinIds(): Set<String> {
        return prefs.getStringSet(KEY_DELETED_SKIN_IDS, emptySet()) ?: emptySet()
    }

    /**
     * Get the persisted skin / theme ID.
     */
    fun getSavedSkinId(): String {
        return prefs.getString(KEY_SAVED_SKIN_ID, SkinRegistry.AudioNexusClassic.id) ?: SkinRegistry.AudioNexusClassic.id
    }

    /**
     * Persist skin scale (1.0x, 1.25x, 1.5x).
     */
    fun saveSkinScale(scale: Float) {
        prefs.edit().putFloat(KEY_SAVED_SKIN_SCALE, scale).apply()
    }

    fun getSavedSkinScale(): Float {
        return prefs.getFloat(KEY_SAVED_SKIN_SCALE, 1.0f)
    }

    /**
     * Persist visualizer type mode.
     */
    fun saveVisualizerType(type: String) {
        prefs.edit().putString(KEY_SAVED_VISUALIZER_TYPE, type).apply()
    }

    fun getSavedVisualizerType(): String {
        return prefs.getString(KEY_SAVED_VISUALIZER_TYPE, "SPECTRUM_BARS") ?: "SPECTRUM_BARS"
    }

    /**
     * Bit-Perfect mode: bypasses Android software resampling and DSP coloration for pure DAC playback.
     */
    fun isBitPerfectEnabled(): Boolean = prefs.getBoolean(KEY_BIT_PERFECT_ENABLED, true)

    fun setBitPerfectEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_BIT_PERFECT_ENABLED, enabled).apply()
    }

    /**
     * 32-bit Float engine: uses AudioFormat.ENCODING_PCM_FLOAT for maximum dynamic range and headroom.
     */
    fun is32BitFloatEnabled(): Boolean = prefs.getBoolean(KEY_32BIT_FLOAT_ENABLED, true)

    fun set32BitFloatEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_32BIT_FLOAT_ENABLED, enabled).apply()
    }

    /**
     * Native Bit-Depth selection (AUTO, PCM_16, PCM_24, PCM_32) synced with DAC capability detection.
     */
    fun getNativeBitDepthMode(): String = prefs.getString(KEY_NATIVE_BIT_DEPTH_MODE, "AUTO") ?: "AUTO"

    fun setNativeBitDepthMode(mode: String) {
        prefs.edit().putString(KEY_NATIVE_BIT_DEPTH_MODE, mode).apply()
    }

    /**
     * Sample Rate Converter mode (AUTO, MATCH_DAC_MAX, HZ_44100 .. HZ_192000) for upsampling/downsampling.
     */
    fun getSampleRateMode(): String = prefs.getString(KEY_SAMPLE_RATE_MODE, "AUTO") ?: "AUTO"

    fun setSampleRateMode(mode: String) {
        prefs.edit().putString(KEY_SAMPLE_RATE_MODE, mode).apply()
    }

    /**
     * Persist last played track ID and index.
     */
    fun saveLastPlayedTrack(trackId: String, index: Int) {
        prefs.edit()
            .putString(KEY_LAST_PLAYED_TRACK_ID, trackId)
            .putInt(KEY_LAST_PLAYED_TRACK_INDEX, index)
            .apply()
    }

    fun getLastPlayedTrackId(): String? {
        return prefs.getString(KEY_LAST_PLAYED_TRACK_ID, null)
    }

    fun getLastPlayedTrackIndex(): Int {
        return prefs.getInt(KEY_LAST_PLAYED_TRACK_INDEX, 0)
    }


    /**
     * Get the file path of the active custom extracted wallpaper, if set and exists.
     */
    fun getCustomWallpaperPath(): String? {
        val path = prefs.getString(KEY_CUSTOM_WALLPAPER_PATH, null) ?: return null
        val file = java.io.File(path)
        return if (file.exists() && file.length() > 0) path else null
    }

    /**
     * Get the display name of the skin the wallpaper was extracted from.
     */
    fun getCustomWallpaperName(): String? {
        return prefs.getString(KEY_CUSTOM_WALLPAPER_NAME, null)
    }

    /**
     * Persist the active extracted wallpaper file path.
     */
    fun setCustomWallpaper(path: String?, name: String? = null) {
        prefs.edit().apply {
            if (path == null) {
                remove(KEY_CUSTOM_WALLPAPER_PATH)
                remove(KEY_CUSTOM_WALLPAPER_NAME)
            } else {
                putString(KEY_CUSTOM_WALLPAPER_PATH, path)
                putString(KEY_CUSTOM_WALLPAPER_NAME, name)
            }
            apply()
        }
    }

    /**
     * Clear the active custom wallpaper and revert to curated theme art.
     */
    fun clearCustomWallpaper() {
        setCustomWallpaper(null, null)
    }

    /**
     * Get the user's preferred UI opacity (0.20f to 1.0f). Defaults to 0.70f for frosted glass look.
     */
    fun getUiOpacity(): Float {
        return prefs.getFloat(KEY_UI_OPACITY, 0.70f).coerceIn(0.20f, 1.0f)
    }

    /**
     * Persist the user's preferred UI opacity.
     */
    fun setUiOpacity(opacity: Float) {
        prefs.edit().putFloat(KEY_UI_OPACITY, opacity.coerceIn(0.20f, 1.0f)).apply()
    }

    fun saveCustomTheme(theme: SkinTheme) {
        val current = getCustomThemes().toMutableList()
        val idx = current.indexOfFirst { it.id == theme.id }
        if (idx >= 0) {
            current[idx] = theme
        } else {
            current.add(0, theme)
        }
        val array = JSONArray()
        current.forEach { array.put(skinToJson(it)) }
        prefs.edit().putString(KEY_SAVED_COLOR_PRESETS, array.toString()).apply()
    }

    fun deleteCustomTheme(themeId: String) {
        markSkinDeleted(themeId)
        val current = getCustomThemes().filterNot { it.id == themeId }
        val array = JSONArray()
        current.forEach { array.put(skinToJson(it)) }
        prefs.edit().putString(KEY_SAVED_COLOR_PRESETS, array.toString()).apply()
    }

    fun getCustomThemes(): List<SkinTheme> {
        val jsonStr = prefs.getString(KEY_SAVED_COLOR_PRESETS, null) ?: return emptyList()
        return try {
            val array = JSONArray(jsonStr)
            val list = mutableListOf<SkinTheme>()
            for (i in 0 until array.length()) {
                list.add(jsonToSkin(array.getJSONObject(i)))
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun skinToJson(skin: SkinTheme): JSONObject {
        return JSONObject().apply {
            put("id", skin.id)
            put("name", skin.name)
            put("description", skin.description)
            put("windowBg", skin.windowBg.value.toLong())
            put("titleBarBg", skin.titleBarBg.value.toLong())
            put("titleBarText", skin.titleBarText.value.toLong())
            put("lcdBg", skin.lcdBg.value.toLong())
            put("lcdTextPrimary", skin.lcdTextPrimary.value.toLong())
            put("lcdTextSecondary", skin.lcdTextSecondary.value.toLong())
            put("lcdTimeColor", skin.lcdTimeColor.value.toLong())
            put("buttonBg", skin.buttonBg.value.toLong())
            put("buttonBorder", skin.buttonBorder.value.toLong())
            put("buttonText", skin.buttonText.value.toLong())
            put("accentColor", skin.accentColor.value.toLong())
            put("sliderThumbColor", skin.sliderThumbColor.value.toLong())
            put("sliderTrackColor", skin.sliderTrackColor.value.toLong())
            put("visualizerColorStart", skin.visualizerColorStart.value.toLong())
            put("visualizerColorPeak", skin.visualizerColorPeak.value.toLong())
            if (skin.backgroundArtUrl != null) {
                put("backgroundArtUrl", skin.backgroundArtUrl)
            }
            if (skin.visColorsHex != null) {
                val array = JSONArray()
                skin.visColorsHex.forEach { array.put(it) }
                put("visColorsHex", array)
            }
        }
    }

    private fun jsonToSkin(obj: JSONObject): SkinTheme {
        val visColorsArray = obj.optJSONArray("visColorsHex")
        val visColorsList = if (visColorsArray != null) {
            val list = mutableListOf<String>()
            for (i in 0 until visColorsArray.length()) {
                list.add(visColorsArray.getString(i))
            }
            list
        } else null

        return SkinTheme(
            id = obj.getString("id"),
            name = obj.getString("name"),
            description = obj.optString("description", ""),
            windowBg = Color(obj.getLong("windowBg").toULong()),
            titleBarBg = Color(obj.getLong("titleBarBg").toULong()),
            titleBarText = Color(obj.getLong("titleBarText").toULong()),
            lcdBg = Color(obj.getLong("lcdBg").toULong()),
            lcdTextPrimary = Color(obj.getLong("lcdTextPrimary").toULong()),
            lcdTextSecondary = Color(obj.getLong("lcdTextSecondary").toULong()),
            lcdTimeColor = Color(obj.getLong("lcdTimeColor").toULong()),
            buttonBg = Color(obj.getLong("buttonBg").toULong()),
            buttonBorder = Color(obj.getLong("buttonBorder").toULong()),
            buttonText = Color(obj.getLong("buttonText").toULong()),
            accentColor = Color(obj.getLong("accentColor").toULong()),
            sliderThumbColor = Color(obj.getLong("sliderThumbColor").toULong()),
            sliderTrackColor = Color(obj.getLong("sliderTrackColor").toULong()),
            visualizerColorStart = Color(obj.getLong("visualizerColorStart").toULong()),
            visualizerColorPeak = Color(obj.getLong("visualizerColorPeak").toULong()),
            backgroundArtUrl = obj.optString("backgroundArtUrl").takeIf { it.isNotBlank() },
            visColorsHex = visColorsList
        )
    }

    /**
     * Retrieve the customized home screen widget configuration.
     */
    fun getWidgetConfig(): WidgetCustomizationConfig {
        return WidgetCustomizationConfig(
            opacity = prefs.getFloat(KEY_WIDGET_OPACITY, 1.0f),
            colorTheme = prefs.getString(KEY_WIDGET_COLOR_THEME, WidgetCustomizationConfig.THEME_SKIN) ?: WidgetCustomizationConfig.THEME_SKIN,
            showAlbumArt = prefs.getBoolean(KEY_WIDGET_SHOW_ALBUM_ART, true),
            showFormatBadge = prefs.getBoolean(KEY_WIDGET_SHOW_FORMAT_BADGE, true),
            showTimeDisplay = prefs.getBoolean(KEY_WIDGET_SHOW_TIME, true),
            showAppButton = prefs.getBoolean(KEY_WIDGET_SHOW_APP_BTN, true),
            showVisualizer = prefs.getBoolean(KEY_WIDGET_SHOW_VISUALIZER, true)
        )
    }

    /**
     * Persist customized home screen widget settings.
     */
    fun saveWidgetConfig(config: WidgetCustomizationConfig) {
        prefs.edit()
            .putFloat(KEY_WIDGET_OPACITY, config.opacity.coerceIn(0.2f, 1.0f))
            .putString(KEY_WIDGET_COLOR_THEME, config.colorTheme)
            .putBoolean(KEY_WIDGET_SHOW_ALBUM_ART, config.showAlbumArt)
            .putBoolean(KEY_WIDGET_SHOW_FORMAT_BADGE, config.showFormatBadge)
            .putBoolean(KEY_WIDGET_SHOW_TIME, config.showTimeDisplay)
            .putBoolean(KEY_WIDGET_SHOW_APP_BTN, config.showAppButton)
            .putBoolean(KEY_WIDGET_SHOW_VISUALIZER, config.showVisualizer)
            .apply()
    }

    /**
     * Retrieve the persisted Equalizer state.
     */
    fun getSavedEqualizerState(): EqualizerState {
        val isEnabled = prefs.getBoolean(KEY_EQ_ENABLED, false)
        val preamp = prefs.getFloat(KEY_EQ_PREAMP, 0.0f)
        val preset = prefs.getString(KEY_EQ_PRESET, "Audiophile Reference") ?: "Audiophile Reference"
        val bass = prefs.getInt(KEY_EQ_BASS, 15)
        val virtualizer = prefs.getInt(KEY_EQ_VIRTUALIZER, 20)
        val bandsJson = prefs.getString(KEY_EQ_BANDS, null)
        val bands = if (bandsJson != null) {
            try {
                val array = JSONArray(bandsJson)
                val list = mutableListOf<Float>()
                for (i in 0 until array.length()) {
                    list.add(array.getDouble(i).toFloat())
                }
                if (list.size == 10) list else EqualizerState.PRESETS[preset] ?: EqualizerState().bands
            } catch (_: Exception) {
                EqualizerState.PRESETS[preset] ?: EqualizerState().bands
            }
        } else {
            EqualizerState.PRESETS[preset] ?: EqualizerState().bands
        }
        return EqualizerState(
            isEnabled = isEnabled,
            preampDb = preamp,
            bands = bands,
            bassBoostStrength = bass,
            virtualizerStrength = virtualizer,
            activePreset = preset
        )
    }

    /**
     * Persist Equalizer settings, including enabled state, bands, preamp, and preset.
     */
    fun saveEqualizerState(state: EqualizerState) {
        val bandsArray = JSONArray()
        state.bands.forEach { bandsArray.put(it.toDouble()) }
        prefs.edit()
            .putBoolean(KEY_EQ_ENABLED, state.isEnabled)
            .putFloat(KEY_EQ_PREAMP, state.preampDb)
            .putString(KEY_EQ_PRESET, state.activePreset)
            .putInt(KEY_EQ_BASS, state.bassBoostStrength)
            .putInt(KEY_EQ_VIRTUALIZER, state.virtualizerStrength)
            .putString(KEY_EQ_BANDS, bandsArray.toString())
            .apply()
    }

    /**
     * Get all user-created custom playlists. Defaults to empty list.
     */
    fun getUserPlaylists(): List<UserCustomPlaylist> {
        val jsonString = prefs.getString(KEY_USER_PLAYLISTS, null) ?: return emptyList()
        return try {
            val array = JSONArray(jsonString)
            val list = mutableListOf<UserCustomPlaylist>()
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val id = obj.optString("id", java.util.UUID.randomUUID().toString())
                val name = obj.optString("name", "New Playlist")
                val createdAt = obj.optLong("createdAt", System.currentTimeMillis())
                val tracksArray = obj.optJSONArray("tracks") ?: JSONArray()
                val tracks = mutableListOf<AudioTrackItem>()
                for (j in 0 until tracksArray.length()) {
                    tracks.add(jsonToTrack(tracksArray.getJSONObject(j)))
                }
                list.add(UserCustomPlaylist(id = id, name = name, createdAt = createdAt, tracks = tracks))
            }
            list
        } catch (e: Exception) {
            Log.e(TAG, "Error loading user playlists", e)
            emptyList()
        }
    }

    /**
     * Persist user-created custom playlists.
     */
    fun saveUserPlaylists(playlists: List<UserCustomPlaylist>) {
        try {
            val array = JSONArray()
            for (pl in playlists) {
                val plObj = JSONObject().apply {
                    put("id", pl.id)
                    put("name", pl.name)
                    put("createdAt", pl.createdAt)
                    val tracksArray = JSONArray()
                    for (track in pl.tracks) {
                        tracksArray.put(trackToJson(track))
                    }
                    put("tracks", tracksArray)
                }
                array.put(plObj)
            }
            prefs.edit().putString(KEY_USER_PLAYLISTS, array.toString()).apply()
        } catch (e: Exception) {
            Log.e(TAG, "Error saving user playlists", e)
        }
    }

    /**
     * Create a new custom playlist and persist. Prevents duplicate playlist names.
     */
    fun createUserPlaylist(name: String): UserCustomPlaylist {
        val current = getUserPlaylists().toMutableList()
        val trimmed = name.trim()
        val existing = current.firstOrNull { it.name.trim().equals(trimmed, ignoreCase = true) }
        if (existing != null) {
            return existing
        }
        val newPlaylist = UserCustomPlaylist(name = trimmed)
        current.add(0, newPlaylist)
        saveUserPlaylists(current)
        return newPlaylist
    }

    /**
     * Delete a custom playlist by ID.
     */
    fun deleteUserPlaylist(id: String) {
        val current = getUserPlaylists().toMutableList()
        current.removeAll { it.id == id }
        saveUserPlaylists(current)
    }

    /**
     * Add tracks to a playlist. Strictly prevents duplicate track entries.
     */
    fun addTracksToPlaylist(playlistId: String, tracksToAdd: List<AudioTrackItem>) {
        val current = getUserPlaylists().toMutableList()
        val index = current.indexOfFirst { it.id == playlistId }
        if (index >= 0) {
            val existing = current[index]
            val updatedTracks = existing.tracks.toMutableList()
            for (t in tracksToAdd) {
                if (updatedTracks.none { it.isDuplicateOf(t) }) {
                    updatedTracks.add(t)
                }
            }
            current[index] = existing.copy(tracks = updatedTracks.deduplicated())
            saveUserPlaylists(current)
        }
    }

    /**
     * Remove a single track from a playlist by index or id.
     */
    fun removeTrackFromPlaylist(playlistId: String, trackIndex: Int) {
        val current = getUserPlaylists().toMutableList()
        val index = current.indexOfFirst { it.id == playlistId }
        if (index >= 0) {
            val existing = current[index]
            if (trackIndex in existing.tracks.indices) {
                val updatedTracks = existing.tracks.toMutableList().apply { removeAt(trackIndex) }
                current[index] = existing.copy(tracks = updatedTracks)
                saveUserPlaylists(current)
            }
        }
    }

    /**
     * Edit an existing playlist's name and track list (reorder / remove tracks).
     */
    fun updateUserPlaylist(playlistId: String, newName: String, updatedTracks: List<AudioTrackItem>) {
        val current = getUserPlaylists().toMutableList()
        val index = current.indexOfFirst { it.id == playlistId }
        if (index >= 0) {
            val existing = current[index]
            val trimmedName = newName.trim().ifBlank { existing.name }
            val hasNameConflict = current.any {
                it.id != playlistId && it.name.trim().equals(trimmedName, ignoreCase = true)
            }
            val finalName = if (hasNameConflict) existing.name else trimmedName
            current[index] = existing.copy(
                name = finalName,
                tracks = updatedTracks.deduplicated()
            )
            saveUserPlaylists(current)
        }
    }

    /**
     * Check if pause on phone call is enabled (defaults to true).
     */
    fun isPauseOnCallEnabled(): Boolean {
        return prefs.getBoolean(KEY_PAUSE_ON_CALL_ENABLED, true)
    }

    /**
     * Persist pause on phone call setting.
     */
    fun setPauseOnCallEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PAUSE_ON_CALL_ENABLED, enabled).apply()
    }

    /**
     * Check if auto sync / automatic addition of newly discovered music is enabled (defaults to true).
     */
    fun isAutoSyncMusicEnabled(): Boolean {
        return prefs.getBoolean(KEY_AUTO_SYNC_MUSIC_ENABLED, true)
    }

    /**
     * Persist auto sync music setting.
     */
    fun setAutoSyncMusicEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_SYNC_MUSIC_ENABLED, enabled).apply()
    }

    /**
     * Get the last epoch seconds timestamp when MediaStore was checked/scanned.
     */
    fun getLastMediaScanTimestamp(): Long {
        return prefs.getLong(KEY_LAST_MEDIA_SCAN_TIMESTAMP, 0L)
    }

    /**
     * Set the last epoch seconds timestamp when MediaStore was checked/scanned.
     */
    fun setLastMediaScanTimestamp(timestampSec: Long) {
        prefs.edit().putLong(KEY_LAST_MEDIA_SCAN_TIMESTAMP, timestampSec).apply()
    }
}

