package com.example

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.audio.AudioNexusAudioEngine
import com.example.service.AudioNexusPlaybackService
import com.example.ui.components.AudioNexusTopMenuBar
import com.example.ui.components.ThemeBackgroundArt
import com.example.ui.screens.BluetoothCodecScreen
import com.example.ui.screens.EqualizerScreen
import com.example.ui.screens.PlayerScreen
import com.example.ui.screens.PlaylistScreen
import com.example.ui.screens.SkinsAndSettingsScreen
import com.example.ui.screens.StreamsScreen
import com.example.ui.screens.UserPlaylistScreen
import com.example.ui.theme.MyApplicationTheme
import com.example.viewmodel.AudioNexusTab
import com.example.viewmodel.AudioNexusViewModel

class MainActivity : ComponentActivity() {

    companion object {
        var audioEngineInstance: AudioNexusAudioEngine? = null
    }

    private val viewModel: AudioNexusViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        audioEngineInstance = viewModel.audioEngine
        enableEdgeToEdge()
        handleIntent(intent)

        setContent {
            MyApplicationTheme {
                AudioNexusAppRoot(viewModel = viewModel)
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: android.content.Intent?) {
        val tabExtra = intent?.getStringExtra("EXTRA_TAB")
        if (tabExtra == "EQUALIZER") {
            viewModel.setActiveTab(AudioNexusTab.EQUALIZER)
        }
    }

    override fun onStart() {
        super.onStart()
        if (viewModel.audioEngine.isPlaying.value) {
            AudioNexusPlaybackService.start(this)
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshBluetoothState(this)
        viewModel.refreshDacCapabilities()
        if (com.example.util.MediaStoreAudioScanner.hasStoragePermission(this)) {
            viewModel.startAutoMusicSync(this)
        }
    }

    override fun onStop() {
        super.onStop()
        // Ensure player UI notification in tray is updated and active when backgrounded
        AudioNexusPlaybackService.updateNotification(
            this,
            viewModel.audioEngine.currentTrack,
            viewModel.audioEngine.isPlaying.value
        )
    }

    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 101 && grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            AudioNexusPlaybackService.updateNotification(
                this,
                viewModel.audioEngine.currentTrack,
                viewModel.audioEngine.isPlaying.value
            )
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) {
            // Only stop background playback service if user paused or stopped playback!
            if (!viewModel.audioEngine.isPlaying.value) {
                audioEngineInstance = null
                AudioNexusPlaybackService.stop(this)
            }
        }
    }
}

@Composable
fun AudioNexusAppRoot(viewModel: AudioNexusViewModel) {
    val context = LocalContext.current
    val skin by viewModel.currentSkin.collectAsState()
    val activeTab by viewModel.activeTab.collectAsState()
    val visualizerType by viewModel.visualizerType.collectAsState()
    val showRemaining by viewModel.showTimeRemaining.collectAsState()

    val currentTrack by viewModel.audioEngine.currentTrackFlow.collectAsState()
    val currentTrackIndex by viewModel.audioEngine.currentTrackIndex.collectAsState()
    val isPlaying by viewModel.audioEngine.isPlaying.collectAsState()
    val durationMs by viewModel.audioEngine.durationMs.collectAsState()
    val volume by viewModel.audioEngine.volume.collectAsState()
    val balance by viewModel.audioEngine.balance.collectAsState()
    val isShuffle by viewModel.audioEngine.isShuffle.collectAsState()
    val isRepeat by viewModel.audioEngine.isRepeat.collectAsState()
    val isBuffering by viewModel.audioEngine.isBuffering.collectAsState()
    val streamIcyTitle by viewModel.audioEngine.streamIcyTitle.collectAsState()
    val equalizerState by viewModel.audioEngine.equalizerState.collectAsState()
    val playlist by viewModel.audioEngine.playlist.collectAsState()

    // Saved Radio Stations
    val savedStations by viewModel.savedStations.collectAsState()

    // User Custom Playlists
    val userPlaylists by viewModel.userPlaylists.collectAsState()

    // Music Folder & Organization Mode state
    val selectedFolderName by viewModel.selectedFolderName.collectAsState()
    val organizationMode by viewModel.organizationMode.collectAsState()
    val isScanningFolder by viewModel.isScanningFolder.collectAsState()
    val scanStatusText by viewModel.scanStatusText.collectAsState()
    val folderPresets = viewModel.folderPresets

    val customUrl by viewModel.customStreamUrl.collectAsState()
    val customName by viewModel.customStreamName.collectAsState()

    val installedSkins by viewModel.installedSkins.collectAsState()
    // Custom Color Presets & Custom Wallpaper state
    val customColorPresets by viewModel.customColorPresets.collectAsState()
    val customWallpaperPath by viewModel.customWallpaperPath.collectAsState()
    val customWallpaperName by viewModel.customWallpaperName.collectAsState()
    val isProcessingWallpaper by viewModel.isProcessingWallpaper.collectAsState()
    val wallpaperStatusText by viewModel.wallpaperStatusText.collectAsState()
    val wallpaperPresets = viewModel.wallpaperPresets

    // Interface Dynamic Transparency
    val uiOpacity by viewModel.uiOpacity.collectAsState()

    // Audiophile Bit-Perfect, DAC Inspector, Resampler & Native Resolution Engine State
    val dacCapabilities by viewModel.dacCapabilities.collectAsState()
    val nativeBitDepthMode by viewModel.nativeBitDepthMode.collectAsState()
    val sampleRateMode by viewModel.sampleRateMode.collectAsState()
    val isBitPerfect by viewModel.isBitPerfect.collectAsState()
    val is32BitFloat by viewModel.is32BitFloat.collectAsState()
    val audioOutputInfo by viewModel.audioOutputInfo.collectAsState()

    // Phone Call State Reader & Auto-Pause State
    val isPauseOnCallEnabled by viewModel.isPauseOnCallEnabled.collectAsState()
    val phoneCallStateDescription by viewModel.phoneCallStateDescription.collectAsState()

    // Automatic Music Sync State
    val isAutoSyncMusicEnabled by viewModel.isAutoSyncMusicEnabled.collectAsState()

    // Bluetooth Audio Codec State
    val bluetoothDeviceState by viewModel.bluetoothDeviceState.collectAsState()

    // Media Storage Permission Launcher (Android 13+ READ_MEDIA_AUDIO)
    val mediaAudioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            viewModel.startAutoMusicSync(context)
            viewModel.scanDeviceMusic(context)
        }
    }

    val onTriggerScanMusic: () -> Unit = {
        val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        if (ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED) {
            viewModel.scanDeviceMusic(context)
        } else {
            mediaAudioPermissionLauncher.launch(perm)
        }
    }

    // Folder picker launcher (Storage Access Framework tree URI)
    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            viewModel.scanMusicFolder(context, treeUri)
        }
    }

    // Individual file picker launcher
    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.importLocalAudioFiles(context, uris)
            viewModel.setActiveTab(AudioNexusTab.MUSIC)
        }
    }

    // Handle back button when in sub-screens
    BackHandler(enabled = activeTab != AudioNexusTab.PLAYER) {
        viewModel.setActiveTab(AudioNexusTab.PLAYER)
    }

    // Preserved scroll and list states across screen switches and navigation
    val playerListState = rememberLazyListState()
    val musicListState = rememberLazyListState()
    val streamsListState = rememberLazyListState()
    val userPlaylistListState = rememberLazyListState()
    val equalizerScrollState = rememberScrollState()
    val settingsScrollState = rememberScrollState()
    val saveableStateHolder = rememberSaveableStateHolder()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(skin.windowBg)
    ) {
        // Theme Art Persistent Background Layer (Layered Outside Navigation spanning under status, top bar, & navigation)
        ThemeBackgroundArt(
            skin = skin,
            customWallpaperPath = customWallpaperPath,
            modifier = Modifier.fillMaxSize()
        )

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets(0, 0, 0, 0)
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .windowInsetsPadding(WindowInsets.safeDrawing),
                contentAlignment = Alignment.TopCenter
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 680.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(
                            if (activeTab == AudioNexusTab.PLAYER) Color.Transparent
                            else skin.windowBg.copy(alpha = uiOpacity)
                        )
                        .border(1.5.dp, skin.buttonBorder.copy(alpha = (uiOpacity * 0.7f).coerceIn(0.25f, 0.85f)), RoundedCornerShape(6.dp))
                ) {
                // Top Audio Nexus Window Header & Menu Bar
                AudioNexusTopMenuBar(
                    skin = skin,
                    uiOpacity = uiOpacity,
                    activeTab = activeTab,
                    selectedFolderName = selectedFolderName,
                    organizationMode = organizationMode,
                    folderPresets = folderPresets,
                    isScanning = isScanningFolder,
                    scanStatusText = scanStatusText,
                    onTabSelected = { viewModel.setActiveTab(it) },
                    onSelectSkin = { viewModel.selectSkin(it) },
                    onOpenLocalFiles = { filePickerLauncher.launch(arrayOf("audio/*", "application/ogg", "*/*")) },
                    onSelectFolder = { folderPickerLauncher.launch(null) },
                    onSelectPresetFolder = { viewModel.selectPresetFolder(it) },
                    onSelectOrganizationMode = { viewModel.setOrganizationMode(it) }
                )

                // Screen Window Content with preserved scroll state across exits
                Box(modifier = Modifier.weight(1f)) {
                    saveableStateHolder.SaveableStateProvider(activeTab) {
                        when (activeTab) {
                            AudioNexusTab.PLAYER -> {
                                PlayerScreen(
                                    skin = skin,
                                    uiOpacity = uiOpacity,
                                    hasCustomWallpaper = !customWallpaperPath.isNullOrBlank(),
                                    track = currentTrack,
                                    isPlaying = isPlaying,
                                    durationMs = durationMs,
                                    volume = volume,
                                    balance = balance,
                                    isShuffle = isShuffle,
                                    isRepeat = isRepeat,
                                    showRemaining = showRemaining,
                                    visualizerType = visualizerType,
                                    positionMsFlow = viewModel.audioEngine.playbackPositionMs,
                                    visualizerBandsFlow = viewModel.audioEngine.visualizerBands,
                                    peakBandsFlow = viewModel.audioEngine.peakBands,
                                    isEqOpen = false,
                                    isPlOpen = false,
                                    playlist = playlist,
                                    currentTrackIndex = currentTrackIndex,
                                    selectedFolderName = selectedFolderName,
                                    organizationMode = organizationMode,
                                    onPrev = { viewModel.audioEngine.previousTrack() },
                                    onPlay = { viewModel.audioEngine.resume() },
                                    onPause = { viewModel.audioEngine.pause() },
                                    onStop = { viewModel.audioEngine.stop() },
                                    onNext = { viewModel.audioEngine.nextTrack() },
                                    onOpenFiles = { filePickerLauncher.launch(arrayOf("audio/*", "application/ogg", "*/*")) },
                                    onSeek = { viewModel.audioEngine.seekTo(it) },
                                    onVolumeChange = { viewModel.audioEngine.setVolume(it) },
                                    onBalanceChange = { viewModel.audioEngine.setBalance(it) },
                                    onToggleShuffle = { viewModel.audioEngine.toggleShuffle() },
                                    onToggleRepeat = { viewModel.audioEngine.toggleRepeat() },
                                    onToggleTimeMode = { viewModel.toggleTimeDisplayMode() },
                                    onToggleVisualizerType = { viewModel.toggleVisualizerType() },
                                    onToggleEq = { viewModel.setActiveTab(AudioNexusTab.EQUALIZER) },
                                    onTogglePl = { viewModel.setActiveTab(AudioNexusTab.MUSIC) },
                                    onSelectTrack = { viewModel.audioEngine.playTrack(it) },
                                    onSelectFolder = { folderPickerLauncher.launch(null) },
                                    onScanDeviceMusic = onTriggerScanMusic,
                                    onSelectOrganizationMode = { viewModel.setOrganizationMode(it) },
                                    isBitPerfect = isBitPerfect,
                                    is32BitFloat = is32BitFloat,
                                    audioOutputInfo = audioOutputInfo,
                                    onToggleBitPerfect = { viewModel.toggleBitPerfect() },
                                    onToggle32BitFloat = { viewModel.toggle32BitFloat() },
                                    queueListState = playerListState
                                )
                            }

                            AudioNexusTab.EQUALIZER -> {
                                EqualizerScreen(
                                    equalizerState = equalizerState,
                                    skin = skin,
                                    onBandChange = { idx, gain -> viewModel.audioEngine.setEqualizerBand(idx, gain) },
                                    onPreampChange = { viewModel.audioEngine.setPreamp(it) },
                                    onPresetSelect = { viewModel.audioEngine.applyPreset(it) },
                                    onBassBoostChange = { viewModel.audioEngine.setBassBoost(it) },
                                    onVirtualizerChange = { viewModel.audioEngine.setVirtualizer(it) },
                                    onToggleEnabled = {
                                        viewModel.audioEngine.setEqualizerState(
                                            equalizerState.copy(isEnabled = !equalizerState.isEnabled)
                                        )
                                    },
                                    onResetFlat = { viewModel.audioEngine.applyPreset("Flat") },
                                    dynamicEqSnapshotFlow = viewModel.audioEngine.dynamicEqSnapshot,
                                    visualizerType = visualizerType,
                                    onVisualizerTypeChange = { viewModel.setVisualizerType(it) },
                                    isBitPerfect = isBitPerfect,
                                    is32BitFloat = is32BitFloat,
                                    audioOutputInfo = audioOutputInfo,
                                    dacCapabilities = dacCapabilities,
                                    nativeBitDepthMode = nativeBitDepthMode,
                                    onSelectNativeBitDepthMode = { viewModel.setNativeBitDepthMode(it) },
                                    sampleRateMode = sampleRateMode,
                                    onSelectSampleRateMode = { viewModel.setSampleRateMode(it) },
                                    onRefreshDacCapabilities = { viewModel.refreshDacCapabilities() },
                                    onToggleBitPerfect = { viewModel.toggleBitPerfect() },
                                    onToggle32BitFloat = { viewModel.toggle32BitFloat() },
                                    isPauseOnCallEnabled = isPauseOnCallEnabled,
                                    phoneCallStateDescription = phoneCallStateDescription,
                                    onTogglePauseOnCall = { viewModel.togglePauseOnCall() },
                                    isAutoSyncMusicEnabled = isAutoSyncMusicEnabled,
                                    onToggleAutoSyncMusic = { viewModel.setAutoSyncMusicEnabled(!isAutoSyncMusicEnabled) },
                                    scrollState = equalizerScrollState
                                )
                            }

                            AudioNexusTab.MUSIC -> {
                                PlaylistScreen(
                                    playlist = playlist,
                                    currentTrackIndex = currentTrackIndex,
                                    isPlaying = isPlaying,
                                    skin = skin,
                                    selectedFolderName = selectedFolderName,
                                    organizationMode = organizationMode,
                                    folderPresets = folderPresets,
                                    onSelectTrack = { viewModel.audioEngine.playTrack(it) },
                                    onRemoveTrack = { viewModel.audioEngine.removeTrackFromPlaylist(it) },
                                    onClearPlaylist = { viewModel.audioEngine.clearPlaylist() },
                                    onOpenLocalFiles = { filePickerLauncher.launch(arrayOf("audio/*", "application/ogg", "*/*")) },
                                    onOpenAddStreamDialog = { viewModel.setActiveTab(AudioNexusTab.STREAMS) },
                                    onSelectFolder = { folderPickerLauncher.launch(null) },
                                    onScanDeviceMusic = onTriggerScanMusic,
                                    onSelectPresetFolder = { viewModel.selectPresetFolder(it) },
                                    onSelectOrganizationMode = { viewModel.setOrganizationMode(it) },
                                    listState = musicListState
                                )
                            }

                            AudioNexusTab.PLAYLIST -> {
                                UserPlaylistScreen(
                                    playlists = userPlaylists,
                                    availableTracks = playlist,
                                    skin = skin,
                                    onCreatePlaylist = { viewModel.createUserPlaylist(it) },
                                    onDeletePlaylist = { viewModel.deleteUserPlaylist(it) },
                                    onPlayPlaylist = { viewModel.playUserPlaylist(it) },
                                    onAddTracksToPlaylist = { id, tracks -> viewModel.addTracksToUserPlaylist(id, tracks) },
                                    onRemoveTrackFromPlaylist = { id, idx -> viewModel.removeTrackFromUserPlaylist(id, idx) },
                                    onUpdatePlaylist = { id, name, tracks -> viewModel.updateUserPlaylist(id, name, tracks) },
                                    onOpenMusicTab = { viewModel.setActiveTab(AudioNexusTab.MUSIC) },
                                    listState = userPlaylistListState
                                )
                            }

                            AudioNexusTab.STREAMS -> {
                                StreamsScreen(
                                    currentTrack = currentTrack,
                                    isPlaying = isPlaying,
                                    isBuffering = isBuffering,
                                    streamIcyTitle = streamIcyTitle,
                                    skin = skin,
                                    customUrl = customUrl,
                                    customName = customName,
                                    savedStations = savedStations,
                                    onUrlChange = { viewModel.updateCustomStreamUrl(it) },
                                    onNameChange = { viewModel.updateCustomStreamName(it) },
                                    onAddCustomStream = { url, name -> viewModel.addCustomStream(url, name, null) },
                                    onAddCustomStreamWithIcon = { url, name, iconUrl -> viewModel.addCustomStream(url, name, iconUrl) },
                                    onPlayCuratedStream = { stream ->
                                        viewModel.audioEngine.playStream(stream)
                                        viewModel.setActiveTab(AudioNexusTab.PLAYER)
                                    },
                                    onRemoveSavedStation = { viewModel.removeSavedStation(it) },
                                    onSaveCuratedStation = { viewModel.saveCuratedStation(it) },
                                    onImportPlaylists = { uris -> viewModel.importRadioPlaylists(context, uris) },
                                    listState = streamsListState
                                )
                            }

                            AudioNexusTab.COLORS -> {
                                SkinsAndSettingsScreen(
                                    currentSkin = skin,
                                    installedSkins = installedSkins,
                                    customColorPresets = customColorPresets,
                                    wallpaperPresets = wallpaperPresets,
                                    uiOpacity = uiOpacity,
                                    onUiOpacityChange = { viewModel.setUiOpacity(it) },
                                    customWallpaperPath = customWallpaperPath,
                                    customWallpaperName = customWallpaperName,
                                    isProcessingWallpaper = isProcessingWallpaper,
                                    wallpaperStatusText = wallpaperStatusText,
                                    onSelectSkin = { viewModel.selectSkin(it, navigateToPlayer = true) },
                                    onPickWallpaper = { uri -> viewModel.setCustomWallpaperFromUri(context, uri) },
                                    onSelectPresetWallpaper = { presetId -> viewModel.applyPresetWallpaper(context, presetId) },
                                    onSaveCustomPreset = { name -> viewModel.saveCurrentColorsAsPreset(name) },
                                    onDeleteCustomPreset = { id -> viewModel.deleteColorPreset(id) },
                                    onDeleteSkin = { id -> viewModel.deleteSkin(id) },
                                    onClearWallpaper = { viewModel.clearCustomWallpaper() },
                                    onOpenPlayer = { viewModel.setActiveTab(AudioNexusTab.PLAYER) },
                                    scrollState = settingsScrollState
                                )
                            }

                            AudioNexusTab.BLUETOOTH -> {
                                BluetoothCodecScreen(
                                    deviceState = bluetoothDeviceState,
                                    skin = skin,
                                    onSelectCodec = { viewModel.selectBluetoothCodec(it) },
                                    onRefresh = { viewModel.refreshBluetoothState(context) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
}
