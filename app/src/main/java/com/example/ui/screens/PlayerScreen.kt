package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.AudioTrackItem
import com.example.model.MusicOrganizationMode
import com.example.model.SkinTheme
import com.example.model.VisualizerType
import com.example.ui.components.PlayerFaceplateArt
import com.example.ui.components.AudioNexusLcdScreen
import com.example.ui.components.AudioNexusOptionsRow
import com.example.ui.components.AudioNexusSeekSlider
import com.example.ui.components.AudioNexusTransportControls
import com.example.ui.components.AudioNexusVolumeAndBalance
import com.example.ui.components.TrackArtworkThumbnail
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

@Composable
fun PlayerScreen(
    skin: SkinTheme,
    track: AudioTrackItem?,
    isPlaying: Boolean,
    positionMs: Long = 0L,
    durationMs: Long,
    volume: Float,
    balance: Float,
    isShuffle: Boolean,
    isRepeat: Boolean,
    showRemaining: Boolean,
    visualizerType: VisualizerType,
    visualizerBands: List<Float> = emptyList(),
    peakBands: List<Float> = emptyList(),
    isEqOpen: Boolean,
    isPlOpen: Boolean,
    playlist: List<AudioTrackItem> = emptyList(),
    uiOpacity: Float = 0.70f,
    hasCustomWallpaper: Boolean = false,
    currentTrackIndex: Int = 0,
    selectedFolderName: String = "Device Music",
    organizationMode: MusicOrganizationMode = MusicOrganizationMode.BY_SONG,
    onPrev: () -> Unit,
    onPlay: () -> Unit,
    onPause: () -> Unit,
    onStop: () -> Unit,
    onNext: () -> Unit,
    onOpenFiles: () -> Unit,
    onSeek: (Long) -> Unit,
    onVolumeChange: (Float) -> Unit,
    onBalanceChange: (Float) -> Unit,
    onToggleShuffle: () -> Unit,
    onToggleRepeat: () -> Unit,
    onToggleTimeMode: () -> Unit,
    onToggleVisualizerType: () -> Unit,
    onToggleEq: () -> Unit,
    onTogglePl: () -> Unit,
    onSelectTrack: (Int) -> Unit = {},
    onSelectFolder: () -> Unit = {},
    onScanDeviceMusic: () -> Unit = {},
    onSelectOrganizationMode: (MusicOrganizationMode) -> Unit = {},
    isBitPerfect: Boolean = true,
    is32BitFloat: Boolean = true,
    audioOutputInfo: String = "Bit-Perfect Mode • 32-Bit Float PCM",
    onToggleBitPerfect: () -> Unit = {},
    onToggle32BitFloat: () -> Unit = {},
    queueListState: LazyListState = rememberLazyListState(),
    modifier: Modifier = Modifier,
    positionMsFlow: StateFlow<Long>? = null,
    visualizerBandsFlow: StateFlow<List<Float>>? = null,
    peakBandsFlow: StateFlow<List<Float>>? = null
) {
    // Compute upcoming song in queue safely with bounds checking
    val nextTrackItem = remember(playlist, currentTrackIndex, isShuffle) {
        if (playlist.size <= 1) null
        else {
            val validIndex = currentTrackIndex.coerceIn(0, playlist.size - 1)
            val nextIdx = (validIndex + 1) % playlist.size
            playlist.getOrNull(nextIdx)?.let { Pair(nextIdx, it) }
        }
    }

    Box(
        modifier = modifier.fillMaxSize()
    ) {
        // Theme Art Faceplate Layer (displays directly on the player interface without interfering with buttons)
        PlayerFaceplateArt(
            skin = skin,
            uiOpacity = uiOpacity,
            hasCustomWallpaper = hasCustomWallpaper,
            modifier = Modifier.matchParentSize()
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp, vertical = 6.dp)
                .testTag("player_screen_content"),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
        // Main Audio Nexus LCD Display
        AudioNexusLcdScreen(
            skin = skin,
            track = track,
            isPlaying = isPlaying,
            positionMs = positionMs,
            durationMs = durationMs,
            showRemaining = showRemaining,
            visualizerType = visualizerType,
            visualizerBands = visualizerBands,
            peakBands = peakBands,
            onToggleTimeMode = onToggleTimeMode,
            onToggleVisualizerType = onToggleVisualizerType,
            positionMsFlow = positionMsFlow,
            visualizerBandsFlow = visualizerBandsFlow,
            peakBandsFlow = peakBandsFlow
        )

        // Track Position / Seek Slider
        AudioNexusSeekSlider(
            positionMs = positionMs,
            durationMs = durationMs,
            skin = skin,
            onSeek = onSeek,
            positionMsFlow = positionMsFlow
        )

        // Volume & Balance Sliders
        AudioNexusVolumeAndBalance(
            volume = volume,
            balance = balance,
            skin = skin,
            onVolumeChange = onVolumeChange,
            onBalanceChange = onBalanceChange
        )

        // Classic Transport Buttons
        AudioNexusTransportControls(
            skin = skin,
            isPlaying = isPlaying,
            onPrev = onPrev,
            onPlay = onPlay,
            onPause = onPause,
            onStop = onStop,
            onNext = onNext,
            onOpenFiles = onOpenFiles
        )

        // Shuffle / Repeat / EQ / PL Window Toggles
        AudioNexusOptionsRow(
            isShuffle = isShuffle,
            isRepeat = isRepeat,
            isEqOpen = isEqOpen,
            isPlOpen = isPlOpen,
            skin = skin,
            onToggleShuffle = onToggleShuffle,
            onToggleRepeat = onToggleRepeat,
            onToggleEq = onToggleEq,
            onTogglePl = onTogglePl
        )

        // Audiophile Technical Metadata Card
        track?.let { t ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(3.dp))
                    .background(skin.windowBg.copy(alpha = (uiOpacity * 0.65f).coerceIn(0.12f, 0.90f)))
                    .border(1.dp, skin.buttonBorder.copy(alpha = (uiOpacity * 0.5f).coerceIn(0.2f, 0.8f)), RoundedCornerShape(3.dp))
                    .padding(8.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "HIGH-FIDELITY AUDIO",
                            color = skin.titleBarText,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(2.dp))
                                .background(if (t.isStream) Color(0xFF1E3A8A) else skin.accentColor.copy(alpha = 0.2f))
                                .border(0.5.dp, skin.accentColor, RoundedCornerShape(2.dp))
                                .padding(horizontal = 4.dp, vertical = 1.dp)
                        ) {
                            Text(
                                text = if (t.isStream) "LIVE STREAM" else "${t.cleanFormatLabel} • ${if (isBitPerfect) "DIRECT" else "DSP"}",
                                color = skin.accentColor,
                                fontSize = 8.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    @OptIn(ExperimentalLayoutApi::class)
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        TechPill(label = "ENC", value = t.cleanFormatLabel, skin = skin)
                        TechPill(label = "RES", value = t.bitDepth, skin = skin)
                        TechPill(label = "RATE", value = t.sampleRate, skin = skin)
                        TechPill(label = "BITRATE", value = t.bitrate, skin = skin)
                        TechPill(label = "CH", value = t.channelLayoutLabel, skin = skin)
                        if (t.fileSizeBytes > 0L) {
                            TechPill(label = "SIZE", value = t.formattedFileSize, skin = skin)
                        }
                    }

                    if (t.isStream && t.streamGenre.isNotBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Server: ${t.streamServer} • Genre: ${t.streamGenre}",
                            color = skin.lcdTextSecondary.copy(alpha = 0.7f),
                            fontSize = 8.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }

                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "● BACKGROUND TRAY:",
                                color = if (isPlaying) Color(0xFF22C55E) else skin.lcdTextSecondary.copy(alpha = 0.6f),
                                fontSize = 8.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (isPlaying) "MEDIA CONTROLS ACTIVE" else "READY IN TRAY",
                                color = if (isPlaying) Color(0xFF00E5FF) else skin.lcdTextSecondary.copy(alpha = 0.6f),
                                fontSize = 8.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }
            }
        }

        // Playback Queue & Folder Section (The ONLY scrollable section on Player screen)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(3.dp))
                .background(skin.windowBg.copy(alpha = (uiOpacity * 0.85f).coerceIn(0.15f, 0.95f)))
                .border(1.dp, skin.buttonBorder.copy(alpha = (uiOpacity * 0.7f).coerceIn(0.25f, 0.8f)), RoundedCornerShape(3.dp))
                .padding(8.dp)
                .testTag("playback_queue_section")
        ) {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // Header Bar: Folder Name
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.QueueMusic,
                        contentDescription = "Playback Queue",
                        tint = skin.accentColor,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "MUSIC QUEUE (${playlist.size} SONGS)",
                        color = skin.titleBarText,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }

                // Spotlight "NEXT SONG" Banner Card
                if (nextTrackItem != null) {
                    val (nextIdx, nextTrack) = nextTrackItem
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(3.dp))
                            .background(skin.lcdBg)
                            .border(1.dp, skin.accentColor.copy(alpha = 0.6f), RoundedCornerShape(3.dp))
                            .clickable { onSelectTrack(nextIdx) }
                            .padding(8.dp)
                            .testTag("up_next_card")
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TrackArtworkThumbnail(
                                    track = nextTrack,
                                    borderColor = skin.accentColor.copy(alpha = 0.5f),
                                    contentDescription = if (nextTrack.isStream) "${nextTrack.title} Station Icon" else "${nextTrack.title} Artwork",
                                    targetSizePx = 96,
                                    cornerRadius = 3.dp,
                                    borderWidth = 0.5.dp,
                                    allowCrossfade = false,
                                    modifier = Modifier.size(38.dp)
                                )

                                Spacer(modifier = Modifier.width(8.dp))

                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = if (isShuffle) "NEXT (SHUFFLE) ⤭" else "NEXT SONG ▶",
                                            color = skin.accentColor,
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Black,
                                            fontFamily = FontFamily.Monospace
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(2.dp))
                                                .background(if (nextTrack.isStream) Color(0xFF1E3A8A) else Color(0xFF0F2B2B))
                                                .padding(horizontal = 4.dp, vertical = 1.dp)
                                        ) {
                                            Text(
                                                text = "${nextTrack.cleanFormatLabel} ${nextTrack.sampleRate}",
                                                color = if (nextTrack.isStream) Color(0xFF93C5FD) else Color(0xFF2DD4BF),
                                                fontSize = 8.sp,
                                                fontWeight = FontWeight.Bold,
                                                fontFamily = FontFamily.Monospace
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = nextTrack.title,
                                        color = skin.lcdTextPrimary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace,
                                        maxLines = 1
                                    )
                                    Text(
                                        text = "${nextTrack.artist} • ${nextTrack.album}",
                                        color = skin.lcdTextSecondary.copy(alpha = 0.8f),
                                        fontSize = 10.sp,
                                        fontFamily = FontFamily.Monospace,
                                        maxLines = 1
                                    )
                                }
                            }

                            // Quick Play Next Button
                            Box(
                                modifier = Modifier
                                    .defaultMinSize(minWidth = 36.dp, minHeight = 36.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(skin.buttonBg)
                                    .border(1.dp, skin.buttonBorder, RoundedCornerShape(3.dp))
                                    .clickable { onNext() }
                                    .padding(horizontal = 8.dp, vertical = 6.dp)
                                    .testTag("btn_skip_to_next"),
                                contentAlignment = Alignment.Center
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Default.SkipNext,
                                        contentDescription = "Skip to Next Track",
                                        tint = skin.buttonText,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(3.dp))
                                    Text(
                                        text = "PLAY",
                                        color = skin.buttonText,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                            }
                        }
                    }
                } else if (playlist.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(3.dp))
                            .background(skin.lcdBg)
                            .padding(12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                            modifier = Modifier.padding(vertical = 8.dp)
                        ) {
                            Text(
                                text = "QUEUE IS EMPTY",
                                color = skin.accentColor,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }

                // Scrollable Queue List like in Music section
                if (playlist.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .clip(RoundedCornerShape(3.dp))
                            .background(skin.lcdBg)
                            .border(1.dp, skin.buttonBorder.copy(alpha = 0.4f), RoundedCornerShape(3.dp))
                            .padding(4.dp)
                    ) {
                        LazyColumn(
                            state = queueListState,
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("player_scrollable_queue")
                        ) {
                            itemsIndexed(
                                items = playlist,
                                key = { index, item -> "${item.id}_$index" },
                                contentType = { _, _ -> "queue_track" }
                            ) { index, queueTrack ->
                                val isSelected = index == currentTrackIndex
                                QueueTrackRow(
                                    index = index,
                                    track = queueTrack,
                                    isSelected = isSelected,
                                    isPlaying = isSelected && isPlaying,
                                    skin = skin,
                                    onSelect = { onSelectTrack(index) }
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

@Composable
private fun QueueTrackRow(
    index: Int,
    track: AudioTrackItem,
    isSelected: Boolean,
    isPlaying: Boolean,
    skin: SkinTheme,
    onSelect: () -> Unit
) {
    val durStr = remember(track.durationMs, track.isStream) {
        if (track.isStream) "LIVE" else {
            val totalSec = (track.durationMs / 1000).coerceAtLeast(0L)
            String.format(Locale.US, "%02d:%02d", totalSec / 60, totalSec % 60)
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(2.dp))
            .background(if (isSelected) skin.buttonBg else Color.Transparent)
            .border(
                width = if (isSelected) 1.dp else 0.5.dp,
                color = if (isSelected) skin.accentColor else skin.buttonBorder.copy(alpha = 0.2f),
                shape = RoundedCornerShape(2.dp)
            )
            .clickable(onClick = onSelect)
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .testTag("queue_track_$index"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier.width(26.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                if (isPlaying) {
                    Icon(
                        imageVector = Icons.Default.VolumeUp,
                        contentDescription = "Playing",
                        tint = skin.accentColor,
                        modifier = Modifier.size(14.dp)
                    )
                } else if (isSelected) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = "Selected",
                        tint = skin.accentColor,
                        modifier = Modifier.size(14.dp)
                    )
                } else {
                    Text(
                        text = "${index + 1}",
                        color = skin.lcdTextSecondary.copy(alpha = 0.6f),
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }

            TrackArtworkThumbnail(
                track = track,
                borderColor = if (isSelected) skin.accentColor else skin.buttonBorder.copy(alpha = 0.4f),
                contentDescription = if (track.isStream) "${track.title} Station Icon" else "${track.title} Artwork",
                targetSizePx = 96,
                cornerRadius = 2.dp,
                borderWidth = 0.5.dp,
                allowCrossfade = false,
                modifier = Modifier.size(28.dp)
            )

            Spacer(modifier = Modifier.width(6.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    color = if (isSelected) skin.accentColor else skin.lcdTextPrimary,
                    fontSize = 11.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${track.artist} • ${track.album}",
                    color = if (isSelected) skin.accentColor.copy(alpha = 0.8f) else skin.lcdTextSecondary.copy(alpha = 0.7f),
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(modifier = Modifier.width(6.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(2.dp))
                    .background(skin.windowBg.copy(alpha = 0.6f))
                    .padding(horizontal = 4.dp, vertical = 1.dp)
            ) {
                Text(
                    text = track.cleanFormatLabel,
                    color = if (isSelected) skin.accentColor else skin.lcdTextSecondary,
                    fontSize = 8.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = durStr,
                color = if (isSelected) skin.accentColor else skin.lcdTextSecondary,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace
            )
        }
    }
}

@Composable
private fun TechPill(
    label: String,
    value: String,
    skin: SkinTheme,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(2.dp))
            .background(skin.lcdBg)
            .border(0.5.dp, skin.buttonBorder.copy(alpha = 0.5f), RoundedCornerShape(2.dp))
            .padding(horizontal = 3.dp, vertical = 2.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "$label: ",
                color = skin.lcdTextSecondary.copy(alpha = 0.6f),
                fontSize = 8.sp,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                softWrap = false
            )
            Text(
                text = value,
                color = skin.lcdTextPrimary,
                fontSize = 8.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
