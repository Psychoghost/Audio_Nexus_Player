package com.example.viewmodel

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.audio.AudioNexusAudioEngine
import com.example.data.StationRepository
import com.example.model.AudioNexusLibrary
import com.example.model.AudioTrackItem
import com.example.model.deduplicated
import com.example.model.DownloadableSkin
import com.example.model.EqualizerState
import com.example.model.MusicFolderPreset
import com.example.model.MusicOrganizationMode
import com.example.model.SkinRegistry
import com.example.model.SkinTheme
import com.example.model.UserCustomPlaylist
import com.example.model.VisualizerType
import com.example.model.WidgetCustomizationConfig
import com.example.util.MediaStoreAudioScanner
import com.example.util.MusicFolderScanner
import com.example.util.WallpaperColorExtractor
import com.example.util.WallpaperPreset
import com.example.widget.AudioNexusWidgetProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import com.example.model.isDuplicateOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import com.example.util.AudioCodec
import com.example.util.AudioFileInspector
import com.example.util.BluetoothCodecHelper
import com.example.util.DacCapabilityInfo
import com.example.util.NativeBitDepthMode
import com.example.util.SampleRateMode

enum class AudioNexusTab {
    PLAYER,
    EQUALIZER,
    MUSIC,
    PLAYLIST,
    STREAMS,
    COLORS,
    BLUETOOTH;

    companion object {
        val CODECS: AudioNexusTab get() = BLUETOOTH
        val SKINS: AudioNexusTab get() = COLORS
        val WIDGET_DOCK: AudioNexusTab get() = PLAYER
    }
}

class AudioNexusViewModel(application: Application) : AndroidViewModel(application) {

    val audioEngine: AudioNexusAudioEngine = AudioNexusAudioEngine.getInstance(application.applicationContext)
    private val stationRepo: StationRepository = StationRepository.getInstance(application.applicationContext)

    private val initialSkin: SkinTheme = run {
        val deletedIds = stationRepo.getDeletedSkinIds()
        val removedIds = setOf("bento_cobalt", "tenchi_muyo_classic")
        val active = stationRepo.getActiveSkin()?.takeIf { it.id !in deletedIds && it.id !in removedIds }
        if (active != null) {
            active
        } else {
            val savedId = stationRepo.getSavedSkinId()
            (stationRepo.getCustomThemes().firstOrNull { it.id.equals(savedId, ignoreCase = true) && it.id !in deletedIds && it.id !in removedIds }
                ?: SkinRegistry.getSkinById(savedId)?.takeIf { it.id !in deletedIds && it.id !in removedIds }
                ?: SkinRegistry.allSkins.firstOrNull { it.id !in deletedIds && it.id !in removedIds }
                ?: SkinRegistry.AudioNexusClassic)
        }
    }
    private val _currentSkin = MutableStateFlow<SkinTheme>(initialSkin)
    val currentSkin: StateFlow<SkinTheme> = _currentSkin.asStateFlow()

    private val _widgetConfig = MutableStateFlow(stationRepo.getWidgetConfig())
    val widgetConfig: StateFlow<WidgetCustomizationConfig> = _widgetConfig.asStateFlow()

    private val _activeTab = MutableStateFlow(AudioNexusTab.PLAYER)
    val activeTab: StateFlow<AudioNexusTab> = _activeTab.asStateFlow()

    private val initialVisualizerType: VisualizerType = run {
        val typeStr = stationRepo.getSavedVisualizerType()
        try {
            VisualizerType.valueOf(typeStr)
        } catch (_: Exception) {
            VisualizerType.SPECTRUM_BARS
        }
    }
    private val _visualizerType = MutableStateFlow(initialVisualizerType)
    val visualizerType: StateFlow<VisualizerType> = _visualizerType.asStateFlow()

    private val _showTimeRemaining = MutableStateFlow(false)
    val showTimeRemaining: StateFlow<Boolean> = _showTimeRemaining.asStateFlow()

    // Bit-Perfect, Native 16/24/32-bit DAC, Resampler & 32-Bit Float audiophile engine states
    val dacCapabilities: StateFlow<DacCapabilityInfo> = audioEngine.dacCapabilities
    val nativeBitDepthMode: StateFlow<NativeBitDepthMode> = audioEngine.nativeBitDepthMode
    val sampleRateMode: StateFlow<SampleRateMode> = audioEngine.sampleRateMode
    val isBitPerfect: StateFlow<Boolean> = audioEngine.isBitPerfect
    val is32BitFloat: StateFlow<Boolean> = audioEngine.is32BitFloat
    val audioOutputInfo: StateFlow<String> = audioEngine.audioOutputInfo

    fun setBitPerfect(enabled: Boolean) = audioEngine.setBitPerfect(enabled)
    fun set32BitFloat(enabled: Boolean) = audioEngine.set32BitFloat(enabled)
    fun toggleBitPerfect() = audioEngine.setBitPerfect(!audioEngine.isBitPerfect.value)
    fun toggle32BitFloat() = audioEngine.set32BitFloat(!audioEngine.is32BitFloat.value)
    fun setNativeBitDepthMode(mode: NativeBitDepthMode) = audioEngine.setNativeBitDepthMode(mode)
    fun setSampleRateMode(mode: SampleRateMode) = audioEngine.setSampleRateMode(mode)
    fun refreshDacCapabilities() = audioEngine.refreshDacCapabilities()

    // Phone Call State Reader & Auto-Pause State
    val isPauseOnCallEnabled: StateFlow<Boolean> = audioEngine.isPauseOnCallEnabled
    val phoneCallStateDescription: StateFlow<String> = audioEngine.phoneCallStateDescription
    val isCallActive: StateFlow<Boolean> = audioEngine.isCallActive

    fun setPauseOnCall(enabled: Boolean) = audioEngine.setPauseOnCallEnabled(enabled)
    fun togglePauseOnCall() = audioEngine.setPauseOnCallEnabled(!audioEngine.isPauseOnCallEnabled.value)

    private val _customStreamUrl = MutableStateFlow("https://stream.rcast.net/73952")
    val customStreamUrl: StateFlow<String> = _customStreamUrl.asStateFlow()

    private val _customStreamName = MutableStateFlow("NewCity Radio")
    val customStreamName: StateFlow<String> = _customStreamName.asStateFlow()

    // Saved & Persisted Radio Stations
    private val _savedStations = MutableStateFlow<List<AudioTrackItem>>(stationRepo.getSavedStations())
    val savedStations: StateFlow<List<AudioTrackItem>> = _savedStations.asStateFlow()

    // User-created Custom Playlists (starts completely empty)
    private val _userPlaylists = MutableStateFlow<List<UserCustomPlaylist>>(stationRepo.getUserPlaylists())
    val userPlaylists: StateFlow<List<UserCustomPlaylist>> = _userPlaylists.asStateFlow()

    // Music Folder & Organization State
    private val initialFolderName = if (audioEngine.playlist.value.isNotEmpty()) {
        "Restored Playlist (${audioEngine.playlist.value.size})"
    } else {
        "Device Music"
    }
    private val _selectedFolderName = MutableStateFlow(initialFolderName)
    val selectedFolderName: StateFlow<String> = _selectedFolderName.asStateFlow()

    private val _isCustomFolder = MutableStateFlow(false)
    val isCustomFolder: StateFlow<Boolean> = _isCustomFolder.asStateFlow()

    private val _organizationMode = MutableStateFlow(MusicOrganizationMode.BY_SONG)
    val organizationMode: StateFlow<MusicOrganizationMode> = _organizationMode.asStateFlow()

    private val _isScanningFolder = MutableStateFlow(false)
    val isScanningFolder: StateFlow<Boolean> = _isScanningFolder.asStateFlow()

    private val _scanStatusText = MutableStateFlow<String?>(null)
    val scanStatusText: StateFlow<String?> = _scanStatusText.asStateFlow()

    private var mediaStoreObserver: ContentObserver? = null
    private var autoSyncJob: Job? = null

    private val _isAutoSyncMusicEnabled = MutableStateFlow(stationRepo.isAutoSyncMusicEnabled())
    val isAutoSyncMusicEnabled: StateFlow<Boolean> = _isAutoSyncMusicEnabled.asStateFlow()

    fun setAutoSyncMusicEnabled(enabled: Boolean) {
        stationRepo.setAutoSyncMusicEnabled(enabled)
        _isAutoSyncMusicEnabled.value = enabled
        if (enabled) {
            startAutoMusicSync(getApplication())
            triggerIncrementalSync(getApplication())
        } else {
            stopAutoMusicSync()
        }
    }

    val folderPresets: List<MusicFolderPreset> = AudioNexusLibrary.folderPresets

    // All Available Skins (Built-in + Custom, with deleted skins excluded)
    private val _installedSkins = MutableStateFlow<List<SkinTheme>>(
        run {
            val deletedIds = stationRepo.getDeletedSkinIds()
            val removedIds = setOf("bento_cobalt", "tenchi_muyo_classic")
            (SkinRegistry.allSkins + stationRepo.getCustomThemes())
                .distinctBy { it.id }
                .filterNot { it.id in deletedIds || it.id in removedIds }
        }
    )
    val installedSkins: StateFlow<List<SkinTheme>> = _installedSkins.asStateFlow()

    // User Saved Custom Named Color Presets
    private val _customColorPresets = MutableStateFlow<List<SkinTheme>>(stationRepo.getCustomThemes())
    val customColorPresets: StateFlow<List<SkinTheme>> = _customColorPresets.asStateFlow()

    // Custom Wallpaper & Dynamic Color Palette State
    private val _customWallpaperPath = MutableStateFlow<String?>(stationRepo.getCustomWallpaperPath())
    val customWallpaperPath: StateFlow<String?> = _customWallpaperPath.asStateFlow()

    private val _customWallpaperName = MutableStateFlow<String?>(stationRepo.getCustomWallpaperName())
    val customWallpaperName: StateFlow<String?> = _customWallpaperName.asStateFlow()

    private val _isProcessingWallpaper = MutableStateFlow(false)
    val isProcessingWallpaper: StateFlow<Boolean> = _isProcessingWallpaper.asStateFlow()

    private val _wallpaperStatusText = MutableStateFlow<String?>(null)
    val wallpaperStatusText: StateFlow<String?> = _wallpaperStatusText.asStateFlow()

    val wallpaperPresets: List<WallpaperPreset> = WallpaperColorExtractor.retroPresets

    // Dynamic UI Transparency / Opacity (0.20f to 1.0f)
    private val _uiOpacity = MutableStateFlow(stationRepo.getUiOpacity())
    val uiOpacity: StateFlow<Float> = _uiOpacity.asStateFlow()

    init {
        // Sync widget updates with audio engine changes
        viewModelScope.launch {
            audioEngine.playbackPositionMs.collect { pos ->
                AudioNexusWidgetProvider.updateAllWidgets(
                    application.applicationContext,
                    audioEngine.currentTrack,
                    audioEngine.isPlaying.value,
                    pos
                )
            }
        }
        viewModelScope.launch {
            audioEngine.isPlaying.collect { isPlaying ->
                AudioNexusWidgetProvider.updateAllWidgets(
                    application.applicationContext,
                    audioEngine.currentTrack,
                    isPlaying,
                    audioEngine.playbackPositionMs.value
                )
            }
        }
        // Initialize Bluetooth audio device & codec status
        BluetoothCodecHelper.init(application.applicationContext)

        // Automatically start real-time library synchronization if storage permission is available
        if (MediaStoreAudioScanner.hasStoragePermission(application.applicationContext)) {
            startAutoMusicSync(application.applicationContext)
            triggerIncrementalSync(application.applicationContext)
        }

        // Enrich any legacy unprobed tracks in the restored playlist with real size/rate/bit-depth/bitrate
        enrichPlaylistMetadataIfNeeded(application.applicationContext)
    }

    private var enrichmentJob: Job? = null

    private fun enrichPlaylistMetadataIfNeeded(context: Context) {
        val unprobed = audioEngine.playlist.value.filter { track ->
            !track.isStream &&
                track.uri.isNotBlank() &&
                (track.sampleRateHz <= 0 || track.fileSizeBytes <= 0L || track.bitrateBps <= 0 || track.bitsPerSample <= 0)
        }
        if (unprobed.isEmpty()) return

        enrichmentJob?.cancel()
        enrichmentJob = viewModelScope.launch(Dispatchers.IO) {
            val batch = HashMap<String, AudioTrackItem>()
            for (track in unprobed) {
                try {
                    val inspected = AudioFileInspector.inspectTrackItem(context, track)
                    if (inspected != track) {
                        batch[track.id] = inspected
                    }
                    if (batch.size >= 25) {
                        val commitMap = batch.toMap()
                        batch.clear()
                        withContext(Dispatchers.Main) {
                            audioEngine.updateTracksMetadata(commitMap)
                        }
                    }
                } catch (_: Throwable) {}
            }
            if (batch.isNotEmpty()) {
                val commitMap = batch.toMap()
                withContext(Dispatchers.Main) {
                    audioEngine.updateTracksMetadata(commitMap)
                }
            }
            stationRepo.savePlaylist(audioEngine.playlist.value)
        }
    }

    val bluetoothDeviceState = BluetoothCodecHelper.deviceState

    fun selectBluetoothCodec(codec: AudioCodec) {
        BluetoothCodecHelper.selectActiveCodec(codec, getApplication())
    }

    fun refreshBluetoothState(context: android.content.Context) {
        BluetoothCodecHelper.refreshDeviceState(context)
    }

    /**
     * Registers a ContentObserver on MediaStore.Audio.Media.EXTERNAL_CONTENT_URI to
     * automatically detect newly added or downloaded music tracks in real-time.
     */
    fun startAutoMusicSync(context: Context) {
        if (mediaStoreObserver != null) return
        if (!MediaStoreAudioScanner.hasStoragePermission(context)) return

        try {
            val handler = Handler(Looper.getMainLooper())
            val observer = object : ContentObserver(handler) {
                override fun onChange(selfChange: Boolean, uri: Uri?) {
                    super.onChange(selfChange, uri)
                    triggerIncrementalSync(context.applicationContext)
                }
            }
            context.applicationContext.contentResolver.registerContentObserver(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                true,
                observer
            )
            mediaStoreObserver = observer
            Log.i("AudioNexusViewModel", "MediaStore ContentObserver registered for auto music sync")
        } catch (e: Exception) {
            Log.e("AudioNexusViewModel", "Could not register MediaStore ContentObserver", e)
        }
    }

    fun stopAutoMusicSync() {
        mediaStoreObserver?.let { observer ->
            try {
                getApplication<Application>().contentResolver.unregisterContentObserver(observer)
            } catch (_: Exception) {}
            mediaStoreObserver = null
        }
    }

    /**
     * Incrementally queries MediaStore for new tracks added since the last check.
     * Appends new songs directly to the player queue without rescanning existing library tracks.
     * Strictly verifies duplicates against all existing playlist tracks.
     */
    fun triggerIncrementalSync(context: Context, forceCheckAllIfNoTimestamp: Boolean = false) {
        if (!stationRepo.isAutoSyncMusicEnabled()) return
        if (!MediaStoreAudioScanner.hasStoragePermission(context)) return

        autoSyncJob?.cancel()
        autoSyncJob = viewModelScope.launch(Dispatchers.IO) {
            // Debounce so multi-file downloads or file manager transfers finish indexing
            delay(1200)

            val lastTimestamp = stationRepo.getLastMediaScanTimestamp()
            val currentTracks = audioEngine.playlist.value

            val sinceTimestamp = if (lastTimestamp > 0L) {
                (lastTimestamp - 10L).coerceAtLeast(0L)
            } else if (forceCheckAllIfNoTimestamp || currentTracks.isEmpty()) {
                0L
            } else {
                (System.currentTimeMillis() / 1000L) - 300L
            }

            val newTracks = MediaStoreAudioScanner.scanIncrementalNewTracks(
                context = context,
                existingTracks = currentTracks,
                sinceTimestampSec = sinceTimestamp
            )

            val nowSec = System.currentTimeMillis() / 1000L
            stationRepo.setLastMediaScanTimestamp(nowSec)

            if (newTracks.isNotEmpty()) {
                withContext(Dispatchers.Main) {
                    audioEngine.addTracksToPlaylist(newTracks)
                    _scanStatusText.value = "Auto-added ${newTracks.size} new track(s) to player"
                }
                delay(3000)
                if (_scanStatusText.value?.startsWith("Auto-added") == true) {
                    _scanStatusText.value = null
                }
            }
        }
    }

    fun setOrganizationMode(mode: MusicOrganizationMode) {
        _organizationMode.value = mode
    }

    fun selectPresetFolder(preset: MusicFolderPreset, playImmediately: Boolean = false) {
        _selectedFolderName.value = preset.name
        _isCustomFolder.value = false
        audioEngine.setPlaylist(preset.tracks, startIndex = 0, playImmediately = playImmediately)
    }

    /**
     * Scan all device audio using MediaStore (Android 13+ READ_MEDIA_AUDIO).
     */
    fun scanDeviceMusic(context: Context) {
        val appContext = context.applicationContext
        viewModelScope.launch {
            _isScanningFolder.value = true
            _scanStatusText.value = "Scanning device audio library..."

            try {
                val scanResult = MediaStoreAudioScanner.scanDeviceAudio(appContext) { count, title ->
                    _scanStatusText.value = "Discovered $count tracks: $title"
                }

                if (scanResult.tracks.isNotEmpty()) {
                    _selectedFolderName.value = "All Device Music (${scanResult.tracks.size})"
                    _isCustomFolder.value = true
                    audioEngine.setPlaylist(scanResult.tracks, startIndex = 0, playImmediately = false)
                    _scanStatusText.value = "Loaded ${scanResult.tracks.size} tracks into player queue"
                    stationRepo.setLastMediaScanTimestamp(System.currentTimeMillis() / 1000L)
                    startAutoMusicSync(appContext)
                } else {
                    _scanStatusText.value = scanResult.errorMessage ?: "No audio files found on device"
                }
            } catch (e: Exception) {
                Log.e("AudioNexusViewModel", "Error scanning device music", e)
                _scanStatusText.value = "Scan error: ${e.localizedMessage ?: "Unknown error"}"
            } finally {
                delay(1200)
                _isScanningFolder.value = false
                _scanStatusText.value = null
            }
        }
    }

    fun scanMusicFolder(context: Context, treeUri: Uri) {
        val appContext = context.applicationContext
        viewModelScope.launch {
            _isScanningFolder.value = true
            _scanStatusText.value = "Accessing folder permissions..."

            try {
                val scanResult = MusicFolderScanner.scanFolderUri(appContext, treeUri) { count, fileName ->
                    _scanStatusText.value = "Scanning music ($count files): $fileName"
                }

                if (scanResult.tracks.isNotEmpty()) {
                    _selectedFolderName.value = scanResult.folderName
                    _isCustomFolder.value = true
                    audioEngine.setPlaylist(scanResult.tracks, startIndex = 0, playImmediately = false)
                    _scanStatusText.value = "Loaded ${scanResult.tracks.size} tracks from '${scanResult.folderName}'"
                } else {
                    _scanStatusText.value = scanResult.errorMessage ?: "No audio files detected in folder"
                }
            } catch (e: Exception) {
                Log.e("AudioNexusViewModel", "Error scanning music folder", e)
                _scanStatusText.value = "Folder error: ${e.localizedMessage ?: "Unknown error"}"
            } finally {
                delay(1200)
                _isScanningFolder.value = false
                _scanStatusText.value = null
            }
        }
    }

    fun selectSkin(skin: SkinTheme, navigateToPlayer: Boolean = false) {
        _currentSkin.value = skin
        stationRepo.saveActiveSkin(skin)
        if (navigateToPlayer) {
            _activeTab.value = AudioNexusTab.PLAYER
        }
    }

    fun deleteSkin(themeId: String) {
        stationRepo.markSkinDeleted(themeId)
        stationRepo.deleteCustomTheme(themeId)
        _customColorPresets.value = stationRepo.getCustomThemes()
        val deletedIds = stationRepo.getDeletedSkinIds()
        val removedIds = setOf("bento_cobalt", "tenchi_muyo_classic")
        val updated = (SkinRegistry.allSkins + stationRepo.getCustomThemes())
            .distinctBy { it.id }
            .filterNot { it.id in deletedIds || it.id in removedIds }
        _installedSkins.value = updated
        if (_currentSkin.value.id == themeId) {
            val fallback = updated.firstOrNull() ?: SkinRegistry.AudioNexusClassic
            _currentSkin.value = fallback
            stationRepo.saveActiveSkin(fallback)
        }
    }

    fun updateWidgetConfig(config: WidgetCustomizationConfig) {
        _widgetConfig.value = config
        stationRepo.saveWidgetConfig(config)
        audioEngine.updateWidget()
    }

    fun setActiveTab(tab: AudioNexusTab) {
        _activeTab.value = tab
        if (tab == AudioNexusTab.BLUETOOTH) {
            BluetoothCodecHelper.refreshDeviceState(getApplication())
        }
    }

    fun setVisualizerType(type: VisualizerType) {
        _visualizerType.value = type
        stationRepo.saveVisualizerType(type.name)
    }

    fun toggleVisualizerType() {
        val next = when (_visualizerType.value) {
            VisualizerType.SPECTRUM_BARS -> VisualizerType.OSCILLOSCOPE
            VisualizerType.OSCILLOSCOPE -> VisualizerType.FIRE_PEAKS
            VisualizerType.FIRE_PEAKS -> VisualizerType.SPECTRUM_BARS
        }
        setVisualizerType(next)
    }

    fun toggleTimeDisplayMode() {
        _showTimeRemaining.value = !_showTimeRemaining.value
    }

    fun updateCustomStreamUrl(url: String) {
        _customStreamUrl.value = url
    }

    fun updateCustomStreamName(name: String) {
        _customStreamName.value = name
    }


    /**
     * Imports a photo from the device Photo Picker, saves it as the active wallpaper,
     * and automatically extracts a dynamic color palette to theme the player.
     */
    fun setCustomWallpaperFromUri(context: Context, uri: Uri) {
        viewModelScope.launch {
            _isProcessingWallpaper.value = true
            _wallpaperStatusText.value = "Importing wallpaper & extracting colors..."

            val result = WallpaperColorExtractor.importWallpaperFromUri(context, uri)
            result.onSuccess { (file, theme) ->
                stationRepo.setCustomWallpaper(file.absolutePath, theme.name)
                _customWallpaperPath.value = file.absolutePath
                _customWallpaperName.value = theme.name
                _currentSkin.value = theme
                stationRepo.saveActiveSkin(theme)
                _wallpaperStatusText.value = "Dynamic palette applied from '${theme.name}'!"
                delay(1200)
                _isProcessingWallpaper.value = false
                _wallpaperStatusText.value = null
            }.onFailure { err ->
                _wallpaperStatusText.value = "Import failed: ${err.message ?: "Invalid image"}"
                delay(2200)
                _isProcessingWallpaper.value = false
                _wallpaperStatusText.value = null
            }
        }
    }

    /**
     * Applies one of the built-in procedural retro wallpaper presets with matched palette.
     */
    fun applyPresetWallpaper(context: Context, presetId: String) {
        viewModelScope.launch {
            _isProcessingWallpaper.value = true
            _wallpaperStatusText.value = "Generating retro wallpaper & color palette..."

            val result = WallpaperColorExtractor.generatePresetWallpaper(context, presetId)
            result.onSuccess { (file, theme) ->
                stationRepo.setCustomWallpaper(file.absolutePath, theme.name)
                _customWallpaperPath.value = file.absolutePath
                _customWallpaperName.value = theme.name
                _currentSkin.value = theme
                stationRepo.saveActiveSkin(theme)
                _wallpaperStatusText.value = "Applied '${theme.name}'!"
                delay(1200)
                _isProcessingWallpaper.value = false
                _wallpaperStatusText.value = null
            }.onFailure { err ->
                _wallpaperStatusText.value = "Generation failed: ${err.message}"
                delay(2200)
                _isProcessingWallpaper.value = false
                _wallpaperStatusText.value = null
            }
        }
    }

    /**
     * Saves the currently active color theme as a user-named custom preset.
     */
    fun saveCurrentColorsAsPreset(name: String) {
        val current = _currentSkin.value
        val safeName = name.trim().ifBlank { "Custom Preset" }
        val newPreset = current.copy(
            id = "preset_${System.currentTimeMillis()}",
            name = safeName,
            description = "User custom color preset"
        )
        stationRepo.saveCustomTheme(newPreset)
        _customColorPresets.value = stationRepo.getCustomThemes()
        val deletedIds = stationRepo.getDeletedSkinIds()
        _installedSkins.value = (SkinRegistry.allSkins + stationRepo.getCustomThemes())
            .distinctBy { it.id }
            .filterNot { it.id in deletedIds }
        _currentSkin.value = newPreset
        stationRepo.saveActiveSkin(newPreset)
    }

    /**
     * Deletes a user-saved custom color preset.
     */
    fun deleteColorPreset(presetId: String) {
        deleteSkin(presetId)
    }

    /**
     * Reverts to curated theme background art by clearing custom wallpaper.
     */
    fun clearCustomWallpaper() {
        stationRepo.clearCustomWallpaper()
        _customWallpaperPath.value = null
        _customWallpaperName.value = null
        val deletedIds = stationRepo.getDeletedSkinIds()
        val savedSkinId = stationRepo.getSavedSkinId()
        val restored = SkinRegistry.getSkinById(savedSkinId)?.takeIf { it.id !in deletedIds }
            ?: stationRepo.getCustomThemes().firstOrNull { it.id == savedSkinId && it.id !in deletedIds }
            ?: _installedSkins.value.firstOrNull()
            ?: SkinRegistry.AudioNexusClassic
        _currentSkin.value = restored
        stationRepo.saveActiveSkin(restored)
    }

    /**
     * Updates and persists the user's preferred interface transparency/opacity (0.20f to 1.0f).
     */
    fun setUiOpacity(opacity: Float) {
        val clamped = opacity.coerceIn(0.20f, 1.0f)
        _uiOpacity.value = clamped
        stationRepo.setUiOpacity(clamped)
    }

    /**
     * Add a custom Shoutcast v2 / Icecast stream with optional station icon and persist it to StationRepository.
     */
    fun addCustomStream(url: String, name: String, iconUrl: String? = null) {
        val rawUrl = if (url.startsWith("http://") || url.startsWith("https://")) url else "http://$url"
        viewModelScope.launch {
            val resolvedUrl = com.example.util.ShoutcastV2Helper.resolveDirectStreamUrl(rawUrl)
            val finalIconUrl = when {
                !iconUrl.isNullOrBlank() -> iconUrl.trim()
                url.contains("somafm.com") -> "https://somafm.com/img3/groovesalad-400.jpg"
                url.contains("radioparadise.com") -> "https://img.radioparadise.com/covers/l/cover_default.jpg"
                url.contains("18246") || name.contains("NewCity", ignoreCase = true) -> "https://newcityradio.wpcomstaging.com/wp-content/uploads/2026/09/img_0502.jpeg"
                else -> null
            }
            val track = AudioTrackItem(
                id = "custom_stream_${System.currentTimeMillis()}",
                title = if (name.isNotBlank()) name else "Shoutcast v2 Radio",
                artist = "Shoutcast DNAS v2",
                album = "Live Webcast",
                uri = resolvedUrl,
                isStream = true,
                format = "SHOUTCAST v2",
                sampleRate = "48 kHz",
                bitDepth = "24-bit",
                bitrate = "320 kbps",
                streamGenre = "Internet Radio",
                streamServer = "Shoutcast DNAS 2.x",
                folderName = "Internet Radio Streams",
                artworkUri = finalIconUrl
            )
            // Persist station
            stationRepo.saveStation(track)
            _savedStations.value = stationRepo.getSavedStations()

            // Add to active player playlist and play immediately
            audioEngine.playStream(track)
            _activeTab.value = AudioNexusTab.PLAYER
        }
    }

    fun removeSavedStation(stationId: String) {
        stationRepo.removeStation(stationId)
        _savedStations.value = stationRepo.getSavedStations()
    }

    fun saveCuratedStation(station: AudioTrackItem) {
        stationRepo.saveStation(station)
        _savedStations.value = stationRepo.getSavedStations()
    }

    fun importRadioPlaylists(context: Context, uris: List<Uri>, onComplete: (Int) -> Unit = {}) {
        viewModelScope.launch {
            val allStations = mutableListOf<AudioTrackItem>()
            for (uri in uris) {
                val result = com.example.util.PlaylistFileParser.parsePlaylist(context, uri)
                allStations.addAll(result.tracks)
            }
            if (allStations.isNotEmpty()) {
                stationRepo.saveStations(allStations)
                _savedStations.value = stationRepo.getSavedStations()
            }
            onComplete(allStations.size)
        }
    }

    fun importLocalAudioFiles(context: Context, uris: List<Uri>) {
        val appContext = context.applicationContext
        viewModelScope.launch {
            val parsedTracks = withContext(Dispatchers.IO) {
                uris.map { uri ->
                    try {
                        val inspected = AudioFileInspector.inspectTrackFull(
                            context = appContext,
                            uri = uri,
                            displayName = uri.lastPathSegment ?: "Unknown Track",
                            includeTags = true
                        )
                        val fallbackTitle = uri.lastPathSegment
                            ?.substringAfterLast('/')
                            ?.substringAfterLast(':')
                            ?.substringBeforeLast('.')
                            ?.takeIf { it.isNotBlank() }
                            ?: "Unknown Track"
                        AudioTrackItem(
                            id = "local_${System.currentTimeMillis()}_${uri.hashCode()}_${java.util.UUID.randomUUID().toString().take(6)}",
                            title = inspected.title?.takeIf { it.isNotBlank() } ?: fallbackTitle,
                            artist = inspected.artist?.takeIf { it.isNotBlank() } ?: "Local Artist",
                            album = inspected.album?.takeIf { it.isNotBlank() } ?: "Device Storage",
                            durationMs = inspected.durationMs,
                            uri = uri.toString(),
                            isStream = false,
                            format = inspected.format,
                            sampleRate = AudioFileInspector.formatSampleRate(inspected.sampleRateHz),
                            bitDepth = AudioFileInspector.formatBitDepth(inspected.bitsPerSample, inspected.isFloatPcm),
                            bitrate = AudioFileInspector.formatBitrate(inspected.bitrateBps),
                            folderName = "Imported Audio Files",
                            trackNumber = inspected.trackNumber ?: 1,
                            fileSizeBytes = inspected.fileSizeBytes,
                            channelCount = inspected.channelCount,
                            sampleRateHz = inspected.sampleRateHz,
                            bitsPerSample = inspected.bitsPerSample,
                            bitrateBps = inspected.bitrateBps
                        )
                    } catch (_: Exception) {
                        val sizeBytes = AudioFileInspector.queryFileSize(appContext, uri)
                        val fmt = AudioFileInspector.detectFormatFromNameOrMime(uri.toString(), "")
                        AudioTrackItem(
                            id = "local_${System.currentTimeMillis()}_${java.util.UUID.randomUUID().toString().take(6)}",
                            title = uri.lastPathSegment?.substringBeforeLast('.') ?: "Imported Audio Track",
                            artist = "Local Audio",
                            uri = uri.toString(),
                            isStream = false,
                            format = fmt,
                            sampleRate = "-- kHz",
                            bitDepth = "--",
                            bitrate = "-- kbps",
                            folderName = "Imported Audio Files",
                            fileSizeBytes = sizeBytes
                        )
                    }
                }
            }

            val currentTracks = audioEngine.playlist.value
            val nonDuplicates = parsedTracks.deduplicated().filterNot { candidate ->
                currentTracks.any { it.isDuplicateOf(candidate) }
            }
            if (nonDuplicates.isNotEmpty()) {
                audioEngine.addTracksToPlaylist(nonDuplicates)
            }
        }
    }

    // User-created Custom Playlist Operations
    fun createUserPlaylist(name: String) {
        stationRepo.createUserPlaylist(name)
        _userPlaylists.value = stationRepo.getUserPlaylists()
    }

    fun deleteUserPlaylist(id: String) {
        stationRepo.deleteUserPlaylist(id)
        _userPlaylists.value = stationRepo.getUserPlaylists()
    }

    fun addTracksToUserPlaylist(playlistId: String, tracks: List<AudioTrackItem>) {
        stationRepo.addTracksToPlaylist(playlistId, tracks.deduplicated())
        _userPlaylists.value = stationRepo.getUserPlaylists()
    }

    fun removeTrackFromUserPlaylist(playlistId: String, trackIndex: Int) {
        stationRepo.removeTrackFromPlaylist(playlistId, trackIndex)
        _userPlaylists.value = stationRepo.getUserPlaylists()
    }

    fun updateUserPlaylist(playlistId: String, newName: String, tracks: List<AudioTrackItem>) {
        stationRepo.updateUserPlaylist(playlistId, newName, tracks)
        _userPlaylists.value = stationRepo.getUserPlaylists()
    }

    fun playUserPlaylist(playlist: UserCustomPlaylist) {
        if (playlist.tracks.isNotEmpty()) {
            audioEngine.setPlaylist(playlist.tracks, playImmediately = true)
            setActiveTab(AudioNexusTab.PLAYER)
        }
    }

    override fun onCleared() {
        super.onCleared()
        stopAutoMusicSync()
        // Do not release audio engine if background playback is active!
        if (!audioEngine.isPlaying.value) {
            audioEngine.release()
        }
    }
}
