package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.example.model.MusicFolderPreset
import com.example.model.MusicOrganizationMode
import com.example.model.SkinTheme
import com.example.ui.components.TrackArtworkThumbnail
import com.example.util.MusicFolderScanner
import java.util.Locale

@Composable
fun PlaylistScreen(
    playlist: List<AudioTrackItem>,
    currentTrackIndex: Int,
    isPlaying: Boolean,
    skin: SkinTheme,
    selectedFolderName: String = "Device Music",
    organizationMode: MusicOrganizationMode = MusicOrganizationMode.BY_SONG,
    folderPresets: List<MusicFolderPreset> = emptyList(),
    onSelectTrack: (Int) -> Unit,
    onRemoveTrack: (Int) -> Unit,
    onClearPlaylist: () -> Unit,
    onOpenLocalFiles: () -> Unit,
    onOpenAddStreamDialog: () -> Unit,
    onSelectFolder: () -> Unit = {},
    onScanDeviceMusic: () -> Unit = {},
    onSelectPresetFolder: (MusicFolderPreset) -> Unit = {},
    onSelectOrganizationMode: (MusicOrganizationMode) -> Unit = {},
    listState: LazyListState = rememberLazyListState(),
    modifier: Modifier = Modifier
) {
    var searchQuery by remember { mutableStateOf("") }
    var presetsMenuOpen by remember { mutableStateOf(false) }

    // Filter tracks by search query
    val filteredTracks = remember(playlist, searchQuery) {
        if (searchQuery.isBlank()) {
            playlist.mapIndexed { index, track -> Pair(index, track) }
        } else {
            playlist.mapIndexed { index, track -> Pair(index, track) }
                .filter { (_, track) ->
                    track.title.contains(searchQuery, ignoreCase = true) ||
                            track.artist.contains(searchQuery, ignoreCase = true) ||
                            track.album.contains(searchQuery, ignoreCase = true) ||
                            track.folderName.contains(searchQuery, ignoreCase = true) ||
                            track.format.contains(searchQuery, ignoreCase = true)
                }
        }
    }

    // Grouping according to organizationMode using 1-to-1 indexed pairs (computed only on list/filter/mode changes)
    val organizedGroups = remember(filteredTracks, organizationMode) {
        MusicFolderScanner.organizeIndexedTracks(filteredTracks, organizationMode)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(12.dp)
            .testTag("playlist_screen"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {


        // Top Bar Organization Mode Options Row
        val orgScroll = rememberScrollState()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(2.dp))
                .background(skin.windowBg.copy(alpha = 0.8f))
                .border(0.5.dp, skin.buttonBorder.copy(alpha = 0.4f), RoundedCornerShape(2.dp))
                .horizontalScroll(orgScroll)
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = "ORGANIZED BY:",
                color = skin.buttonText.copy(alpha = 0.7f),
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )
            MusicOrganizationMode.values().forEach { mode ->
                val isSelected = organizationMode == mode
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(2.dp))
                        .background(if (isSelected) skin.accentColor else skin.buttonBg.copy(alpha = 0.5f))
                        .border(
                            width = if (isSelected) 1.dp else 0.5.dp,
                            color = if (isSelected) skin.accentColor else skin.buttonBorder.copy(alpha = 0.4f),
                            shape = RoundedCornerShape(2.dp)
                        )
                        .clickable { onSelectOrganizationMode(mode) }
                        .padding(horizontal = 7.dp, vertical = 3.dp)
                        .testTag("playlist_org_${mode.name.lowercase()}"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "${mode.iconText} ${mode.label.uppercase()}",
                        color = if (isSelected) skin.lcdBg else skin.buttonText,
                        fontSize = 8.sp,
                        fontWeight = if (isSelected) FontWeight.Black else FontWeight.Normal,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }

        // Search Filter Field
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = {
                Text(
                    "Search by title, artist, album, format...",
                    color = skin.buttonText.copy(alpha = 0.5f),
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace
                )
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = "Search",
                    tint = skin.accentColor,
                    modifier = Modifier.size(16.dp)
                )
            },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    Icon(
                        imageVector = Icons.Default.Clear,
                        contentDescription = "Clear search",
                        tint = skin.buttonText,
                        modifier = Modifier
                            .size(16.dp)
                            .clickable { searchQuery = "" }
                    )
                }
            },
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = skin.buttonText,
                unfocusedTextColor = skin.buttonText,
                focusedContainerColor = skin.lcdBg,
                unfocusedContainerColor = skin.lcdBg,
                focusedBorderColor = skin.accentColor,
                unfocusedBorderColor = skin.buttonBorder
            ),
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("playlist_search_input")
        )

        // Track List Content (Grouped or Flat based on Organization Mode)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(3.dp))
                .background(skin.lcdBg)
                .border(1.dp, skin.buttonBorder.copy(alpha = 0.5f), RoundedCornerShape(3.dp))
        ) {
            if (filteredTracks.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize().padding(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (playlist.isEmpty()) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                            modifier = Modifier.padding(vertical = 12.dp)
                        ) {
                            Text(
                                text = "NO TRACKS IN QUEUE",
                                color = skin.accentColor,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    } else {
                        Text(
                            text = "No tracks matching search query.",
                            color = skin.lcdTextSecondary.copy(alpha = 0.6f),
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.fillMaxSize().padding(4.dp)
                ) {
                    organizedGroups.forEach { (groupName, groupItems) ->
                        item(
                            key = "group_header_$groupName",
                            contentType = "group_header"
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp, bottom = 2.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(skin.buttonBg.copy(alpha = 0.6f))
                                    .border(0.5.dp, skin.buttonBorder.copy(alpha = 0.5f), RoundedCornerShape(2.dp))
                                    .padding(horizontal = 6.dp, vertical = 3.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = groupName.uppercase(),
                                        color = skin.accentColor,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = "${groupItems.size} tracks",
                                        color = skin.buttonText.copy(alpha = 0.7f),
                                        fontSize = 8.sp,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                            }
                        }

                        itemsIndexed(
                            items = groupItems,
                            key = { index, (origIndex, track) -> "${track.id}_${groupName}_${origIndex}_$index" },
                            contentType = { _, _ -> "playlist_track" }
                        ) { _, (origIndex, track) ->
                            val isSelected = origIndex == currentTrackIndex
                            PlaylistItemRow(
                                index = origIndex + 1,
                                track = track,
                                isSelected = isSelected,
                                isPlaying = isSelected && isPlaying,
                                skin = skin,
                                onSelect = { onSelectTrack(origIndex) },
                                onRemove = { onRemoveTrack(origIndex) }
                            )
                        }
                    }
                }
            }
        }

        // Bottom Action Bar: Select Folder | Open Files | Add Stream | Clear
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Select Folder
            Box(
                modifier = Modifier
                    .weight(1.3f)
                    .defaultMinSize(minHeight = 44.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(skin.buttonBg)
                    .border(1.dp, skin.accentColor, RoundedCornerShape(3.dp))
                    .clickable { onSelectFolder() }
                    .padding(horizontal = 6.dp, vertical = 6.dp)
                    .testTag("playlist_btn_select_folder"),
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.FolderOpen,
                        contentDescription = "Select Folder",
                        tint = skin.accentColor,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "SELECT FOLDER",
                        color = skin.accentColor,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }

            // Open Individual Files
            Box(
                modifier = Modifier
                    .weight(1.1f)
                    .defaultMinSize(minHeight = 44.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(skin.buttonBg)
                    .border(1.dp, skin.buttonBorder, RoundedCornerShape(3.dp))
                    .clickable { onOpenLocalFiles() }
                    .padding(horizontal = 4.dp, vertical = 6.dp)
                    .testTag("playlist_btn_open_files"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "+ FILES",
                    color = skin.buttonText,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
            }

            // Add Shoutcast Stream
            Box(
                modifier = Modifier
                    .weight(1.1f)
                    .defaultMinSize(minHeight = 44.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(skin.buttonBg)
                    .border(1.dp, skin.buttonBorder, RoundedCornerShape(3.dp))
                    .clickable { onOpenAddStreamDialog() }
                    .padding(horizontal = 4.dp, vertical = 6.dp)
                    .testTag("playlist_btn_add_stream"),
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Radio,
                        contentDescription = "Radio Stream",
                        tint = skin.buttonText,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(
                        text = "+ STREAM",
                        color = skin.buttonText,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }

            // Clear Playlist
            Box(
                modifier = Modifier
                    .weight(0.9f)
                    .defaultMinSize(minHeight = 44.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(skin.buttonBg)
                    .border(1.dp, skin.buttonBorder, RoundedCornerShape(3.dp))
                    .clickable { onClearPlaylist() }
                    .padding(horizontal = 4.dp, vertical = 6.dp)
                    .testTag("playlist_btn_clear"),
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = "Clear Queue",
                        tint = Color(0xFFF43F5E),
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(
                        text = "CLEAR",
                        color = Color(0xFFF43F5E),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }
    }
}

@Composable
private fun PlaylistItemRow(
    index: Int,
    track: AudioTrackItem,
    isSelected: Boolean,
    isPlaying: Boolean,
    skin: SkinTheme,
    onSelect: () -> Unit,
    onRemove: () -> Unit
) {
    val durStr = remember(track.durationMs, track.isStream) {
        if (track.isStream) "LIVE" else {
            val totalSec = (track.durationMs / 1000).coerceAtLeast(0L)
            String.format(Locale.US, "%02d:%02d", totalSec / 60, totalSec % 60)
        }
    }

    val rowBg = if (isSelected) skin.buttonBg else Color.Transparent
    val textPrimary = if (isSelected) skin.accentColor else skin.lcdTextPrimary
    val textSecondary = if (isSelected) skin.accentColor.copy(alpha = 0.8f) else skin.lcdTextSecondary

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(2.dp))
            .background(rowBg)
            .border(
                width = if (isSelected) 1.dp else 0.5.dp,
                color = if (isSelected) skin.accentColor else skin.buttonBorder.copy(alpha = 0.25f),
                shape = RoundedCornerShape(2.dp)
            )
            .clickable { onSelect() }
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .testTag("playlist_track_$index"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Track index or animated Playing indicator
            Box(
                modifier = Modifier.width(28.dp),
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
                        text = "$index.",
                        color = skin.lcdTextSecondary.copy(alpha = 0.7f),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }

            // Station Icon / Album Art Thumbnail (32dp x 32dp, non-blocking async load)
            TrackArtworkThumbnail(
                track = track,
                borderColor = if (isSelected) skin.accentColor else skin.buttonBorder.copy(alpha = 0.5f),
                contentDescription = if (track.isStream) "${track.title} Station Icon" else "${track.title} Album Art",
                targetSizePx = 96,
                cornerRadius = 3.dp,
                borderWidth = 0.5.dp,
                allowCrossfade = false,
                modifier = Modifier.size(32.dp)
            )

            Spacer(modifier = Modifier.width(8.dp))

            // Track metadata
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    color = textPrimary,
                    fontSize = 11.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (track.isStream) {
                        "${track.artist} • ${track.streamGenre.ifBlank { "Live Stream" }}"
                    } else {
                        "${track.artist} • ${track.album}"
                    },
                    color = textSecondary.copy(alpha = 0.7f),
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (track.fileSizeBytes > 0L) {
                        "${track.bitDepth} • ${track.sampleRate} • ${track.bitrate} • ${track.formattedFileSize}"
                    } else {
                        "${track.bitDepth} • ${track.sampleRate} • ${track.bitrate}"
                    },
                    color = textSecondary.copy(alpha = 0.58f),
                    fontSize = 8.sp,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(modifier = Modifier.width(6.dp))

        // Technical specs & duration & remove action
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Format Badge
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(2.dp))
                    .background(if (track.isStream) Color(0xFF1E3A8A) else Color(0xFF0F2B2B))
                    .padding(horizontal = 3.dp, vertical = 1.dp)
            ) {
                Text(
                    text = track.cleanFormatLabel,
                    color = if (track.isStream) Color(0xFF93C5FD) else Color(0xFF2DD4BF),
                    fontSize = 8.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
            }

            Text(
                text = durStr,
                color = if (isSelected) skin.accentColor else skin.lcdTextSecondary,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace
            )

            Icon(
                imageVector = Icons.Default.Delete,
                contentDescription = "Remove track",
                tint = skin.lcdTextSecondary.copy(alpha = 0.4f),
                modifier = Modifier
                    .size(14.dp)
                    .clickable { onRemove() }
            )
        }
    }
}
