package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import kotlinx.coroutines.flow.StateFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.SkinTheme
import java.util.Locale

@Composable
fun AudioNexusTransportControls(
    skin: SkinTheme,
    isPlaying: Boolean,
    onPrev: () -> Unit,
    onPlay: () -> Unit,
    onPause: () -> Unit,
    onStop: () -> Unit,
    onNext: () -> Unit,
    onOpenFiles: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .testTag("audio_nexus_transport_controls"),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        AudioNexusSquareButton(
            icon = Icons.Default.FastRewind,
            contentDescription = "Previous Track",
            skin = skin,
            onClick = onPrev,
            modifier = Modifier.testTag("btn_prev")
        )

        AudioNexusSquareButton(
            icon = Icons.Default.PlayArrow,
            contentDescription = "Play",
            skin = skin,
            isActive = isPlaying,
            onClick = onPlay,
            modifier = Modifier.testTag("btn_play")
        )

        AudioNexusSquareButton(
            icon = Icons.Default.Pause,
            contentDescription = "Pause",
            skin = skin,
            isActive = !isPlaying,
            onClick = onPause,
            modifier = Modifier.testTag("btn_pause")
        )

        AudioNexusSquareButton(
            icon = Icons.Default.Stop,
            contentDescription = "Stop",
            skin = skin,
            onClick = onStop,
            modifier = Modifier.testTag("btn_stop")
        )

        AudioNexusSquareButton(
            icon = Icons.Default.FastForward,
            contentDescription = "Next Track",
            skin = skin,
            onClick = onNext,
            modifier = Modifier.testTag("btn_next")
        )

        AudioNexusSquareButton(
            icon = Icons.Default.FolderOpen,
            contentDescription = "Eject / Open Audio Files",
            skin = skin,
            onClick = onOpenFiles,
            modifier = Modifier.testTag("btn_eject")
        )
    }
}

@Composable
fun AudioNexusSquareButton(
    icon: ImageVector,
    contentDescription: String,
    skin: SkinTheme,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isActive: Boolean = false
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val bgGradient = if (isPressed || isActive) {
        Brush.verticalGradient(
            colors = listOf(
                skin.buttonBorder.copy(alpha = 0.9f),
                skin.buttonBg
            )
        )
    } else {
        Brush.verticalGradient(
            colors = listOf(
                skin.buttonBg,
                skin.buttonBg.copy(alpha = 0.88f)
            )
        )
    }

    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(bgGradient)
            .border(
                width = 1.dp,
                color = if (isActive) skin.accentColor else skin.buttonBorder,
                shape = RoundedCornerShape(3.dp)
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(8.dp),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (isActive) skin.accentColor else skin.buttonText,
            modifier = Modifier.size(24.dp)
        )
    }
}

@Composable
fun AudioNexusSeekSlider(
    positionMs: Long = 0L,
    durationMs: Long,
    skin: SkinTheme,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    positionMsFlow: StateFlow<Long>? = null
) {
    val livePositionMs = positionMsFlow?.collectAsState()?.value ?: positionMs
    val progress = if (durationMs > 0L) {
        (livePositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "TRACK POSITION",
                color = skin.titleBarText.copy(alpha = 0.8f),
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )
            val posSec = livePositionMs / 1000
            val durSec = durationMs / 1000
            val posStr = remember(posSec, durSec) {
                String.format(Locale.US, "%02d:%02d / %02d:%02d", posSec / 60, posSec % 60, durSec / 60, durSec % 60)
            }
            Text(
                text = posStr,
                color = skin.lcdTextPrimary,
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace
            )
        }

        Slider(
            value = progress,
            onValueChange = { frac ->
                onSeek((frac * durationMs).toLong())
            },
            colors = SliderDefaults.colors(
                thumbColor = skin.sliderThumbColor,
                activeTrackColor = skin.accentColor,
                inactiveTrackColor = skin.sliderTrackColor
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp)
                .testTag("seek_slider")
        )
    }
}

@Composable
fun AudioNexusVolumeAndBalance(
    volume: Float,
    balance: Float,
    skin: SkinTheme,
    onVolumeChange: (Float) -> Unit,
    onBalanceChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center
    ) {
        // Volume
        Column(modifier = Modifier.fillMaxWidth(0.6f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.VolumeUp,
                        contentDescription = "Volume",
                        tint = skin.lcdTextSecondary,
                        modifier = Modifier.size(12.dp)
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(
                        text = "VOLUME",
                        color = skin.titleBarText.copy(alpha = 0.8f),
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }
                Text(
                    text = "${(volume * 100).toInt()}%",
                    color = skin.lcdTextPrimary,
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
            Slider(
                value = volume,
                onValueChange = onVolumeChange,
                colors = SliderDefaults.colors(
                    thumbColor = skin.sliderThumbColor,
                    activeTrackColor = skin.accentColor,
                    inactiveTrackColor = skin.sliderTrackColor
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(28.dp)
                    .testTag("volume_slider")
            )
        }
    }
}

@Composable
fun AudioNexusOptionsRow(
    isShuffle: Boolean,
    isRepeat: Boolean,
    isEqOpen: Boolean,
    isPlOpen: Boolean,
    skin: SkinTheme,
    onToggleShuffle: () -> Unit,
    onToggleRepeat: () -> Unit,
    onToggleEq: () -> Unit,
    onTogglePl: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Shuffle
        AudioNexusTogglePill(
            text = "SHUFFLE",
            icon = Icons.Default.Shuffle,
            isActive = isShuffle,
            skin = skin,
            onClick = onToggleShuffle,
            modifier = Modifier.weight(1f).testTag("toggle_shuffle")
        )

        // Repeat
        AudioNexusTogglePill(
            text = "REPEAT",
            icon = Icons.Default.Repeat,
            isActive = isRepeat,
            skin = skin,
            onClick = onToggleRepeat,
            modifier = Modifier.weight(1f).testTag("toggle_repeat")
        )

        // EQ Window
        AudioNexusTogglePill(
            text = "EQ (10-BAND)",
            icon = null,
            isActive = isEqOpen,
            skin = skin,
            onClick = onToggleEq,
            modifier = Modifier.weight(1.2f).testTag("toggle_eq_window")
        )

        // Music / Playlist Window
        AudioNexusTogglePill(
            text = "MUSIC",
            icon = null,
            isActive = isPlOpen,
            skin = skin,
            onClick = onTogglePl,
            modifier = Modifier.weight(1.1f).testTag("toggle_pl_window")
        )
    }
}

@Composable
fun AudioNexusTogglePill(
    text: String,
    icon: ImageVector?,
    isActive: Boolean,
    skin: SkinTheme,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(if (isActive) skin.accentColor.copy(alpha = 0.25f) else skin.buttonBg)
            .border(
                width = 1.dp,
                color = if (isActive) skin.accentColor else skin.buttonBorder,
                shape = RoundedCornerShape(3.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = text,
                    tint = if (isActive) skin.accentColor else skin.buttonText,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
            }
            Text(
                text = text,
                color = if (isActive) skin.accentColor else skin.buttonText,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                maxLines = 1
            )
        }
    }
}
