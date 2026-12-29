package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.MusicFolderPreset
import com.example.model.MusicOrganizationMode
import com.example.model.SkinRegistry
import com.example.model.SkinTheme
import com.example.viewmodel.AudioNexusTab

@Composable
fun AudioNexusTopMenuBar(
    skin: SkinTheme,
    activeTab: AudioNexusTab,
    skinScale: Float = 1.0f,
    uiOpacity: Float = 0.70f,
    selectedFolderName: String,
    organizationMode: MusicOrganizationMode,
    folderPresets: List<MusicFolderPreset>,
    isScanning: Boolean = false,
    scanStatusText: String? = null,
    onTabSelected: (AudioNexusTab) -> Unit,
    onSelectSkin: (SkinTheme) -> Unit,
    onToggleDoubleSize: () -> Unit = {},
    onOpenLocalFiles: () -> Unit,
    onSelectFolder: () -> Unit,
    onSelectPresetFolder: (MusicFolderPreset) -> Unit,
    onSelectOrganizationMode: (MusicOrganizationMode) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        // Desktop Window Title Bar
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp)
                .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            skin.titleBarBg.copy(alpha = (uiOpacity * 1.05f).coerceIn(0.25f, 1.0f)),
                            skin.windowBg.copy(alpha = uiOpacity)
                        )
                    )
                )
                .border(
                    width = 1.dp,
                    color = skin.buttonBorder.copy(alpha = 0.7f),
                    shape = RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)
                )
                .padding(horizontal = 6.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Title
                Text(
                    text = "AUDIO NEXUS • ${skin.name.uppercase()}",
                    color = skin.titleBarText,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    letterSpacing = 0.5.sp
                )
            }
        }

        // Primary Menu Bar (File, Player, Equalizer, Playlist, Shoutcast, Skins, Desktop Widget)
        val tabScrollState = rememberScrollState()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(skin.windowBg.copy(alpha = uiOpacity))
                .border(width = 0.5.dp, color = skin.buttonBorder.copy(alpha = (uiOpacity * 0.7f).coerceIn(0.25f, 0.8f)))
                .horizontalScroll(tabScrollState)
                .padding(horizontal = 4.dp, vertical = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            NexusMenuButton(
                text = "PLAYER",
                isSelected = activeTab == AudioNexusTab.PLAYER,
                skin = skin,
                onClick = { onTabSelected(AudioNexusTab.PLAYER) }
            )

            NexusMenuButton(
                text = "EQUALIZER",
                isSelected = activeTab == AudioNexusTab.EQUALIZER,
                skin = skin,
                onClick = { onTabSelected(AudioNexusTab.EQUALIZER) }
            )

            NexusMenuButton(
                text = "MUSIC",
                isSelected = activeTab == AudioNexusTab.MUSIC,
                skin = skin,
                onClick = { onTabSelected(AudioNexusTab.MUSIC) }
            )

            NexusMenuButton(
                text = "PLAYLIST",
                isSelected = activeTab == AudioNexusTab.PLAYLIST,
                skin = skin,
                onClick = { onTabSelected(AudioNexusTab.PLAYLIST) }
            )

            NexusMenuButton(
                text = "RADIO",
                isSelected = activeTab == AudioNexusTab.STREAMS,
                skin = skin,
                onClick = { onTabSelected(AudioNexusTab.STREAMS) }
            )

            // Colors Menu Tab Button (Regular like other options)
            NexusMenuButton(
                text = "COLORS",
                isSelected = activeTab == AudioNexusTab.COLORS,
                skin = skin,
                onClick = { onTabSelected(AudioNexusTab.COLORS) }
            )

            // Bluetooth Menu Tab Button (Lists audio codecs as buttons next to colors)
            NexusMenuButton(
                text = "BLUETOOTH",
                isSelected = activeTab == AudioNexusTab.BLUETOOTH,
                skin = skin,
                onClick = { onTabSelected(AudioNexusTab.BLUETOOTH) }
            )
        }

        // Folder Scan Progress Banner
        AnimatedVisibility(visible = isScanning) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(skin.accentColor.copy(alpha = 0.15f))
                    .border(width = 0.5.dp, color = skin.accentColor.copy(alpha = 0.6f))
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(
                        color = skin.accentColor,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(12.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = scanStatusText ?: "Scanning music directory...",
                        color = skin.accentColor,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
fun NexusMenuButton(
    text: String,
    isSelected: Boolean,
    skin: SkinTheme,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(2.dp))
            .background(if (isSelected) skin.buttonBg else Color.Transparent)
            .border(
                width = 1.dp,
                color = if (isSelected) skin.accentColor else Color.Transparent,
                shape = RoundedCornerShape(2.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = if (isSelected) skin.accentColor else skin.buttonText,
            fontSize = 11.sp,
            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
            fontFamily = FontFamily.Monospace
        )
    }
}
