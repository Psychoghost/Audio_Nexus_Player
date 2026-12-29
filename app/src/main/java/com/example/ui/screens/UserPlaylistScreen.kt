package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.state.ToggleableState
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
import com.example.model.deduplicated
import com.example.model.isDuplicateOf
import com.example.model.SkinTheme
import com.example.model.UserCustomPlaylist
import java.util.Locale

@Composable
fun UserPlaylistScreen(
    playlists: List<UserCustomPlaylist>,
    availableTracks: List<AudioTrackItem>,
    skin: SkinTheme,
    onCreatePlaylist: (String) -> Unit,
    onDeletePlaylist: (String) -> Unit,
    onPlayPlaylist: (UserCustomPlaylist) -> Unit,
    onAddTracksToPlaylist: (String, List<AudioTrackItem>) -> Unit,
    onRemoveTrackFromPlaylist: (String, Int) -> Unit,
    onUpdatePlaylist: (String, String, List<AudioTrackItem>) -> Unit = { _, _, _ -> },
    onOpenMusicTab: () -> Unit = {},
    listState: LazyListState = rememberLazyListState(),
    modifier: Modifier = Modifier
) {
    var showCreateDialog by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }
    var expandedPlaylistId by remember { mutableStateOf<String?>(null) }
    var playlistToAddSongsTo by remember { mutableStateOf<UserCustomPlaylist?>(null) }
    var playlistToEdit by remember { mutableStateOf<UserCustomPlaylist?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(skin.windowBg)
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Screen Header Bar
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(3.dp))
                .background(skin.lcdBg)
                .border(1.dp, skin.buttonBorder, RoundedCornerShape(3.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.QueueMusic,
                        contentDescription = "User Playlists",
                        tint = skin.accentColor,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = "CUSTOM PLAYLISTS",
                            color = skin.accentColor,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                        Text(
                            text = "${playlists.size} playlists saved",
                            color = skin.lcdTextSecondary.copy(alpha = 0.8f),
                            fontSize = 9.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }

                // New Playlist Button
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 36.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(skin.buttonBg)
                        .border(1.dp, skin.accentColor, RoundedCornerShape(3.dp))
                        .clickable {
                            newPlaylistName = ""
                            showCreateDialog = true
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .testTag("btn_new_playlist_header"),
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.PlaylistAdd,
                            contentDescription = "New Playlist",
                            tint = skin.accentColor,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "New Playlist",
                            color = skin.accentColor,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
            }
        }

        // Empty State or List of Playlists
        if (playlists.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(4.dp))
                    .background(skin.lcdBg.copy(alpha = 0.7f))
                    .border(1.dp, skin.buttonBorder.copy(alpha = 0.5f), RoundedCornerShape(4.dp))
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Large icon labeled New Playlist
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(RoundedCornerShape(36.dp))
                            .background(skin.buttonBg)
                            .border(1.5.dp, skin.accentColor, RoundedCornerShape(36.dp))
                            .clickable {
                                newPlaylistName = ""
                                showCreateDialog = true
                            }
                            .testTag("btn_new_playlist_empty_icon"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlaylistAdd,
                            contentDescription = "New Playlist",
                            tint = skin.accentColor,
                            modifier = Modifier.size(36.dp)
                        )
                    }

                    // Prominent button labeled New Playlist
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 44.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(skin.accentColor)
                            .clickable {
                                newPlaylistName = ""
                                showCreateDialog = true
                            }
                            .padding(horizontal = 20.dp, vertical = 10.dp)
                            .testTag("btn_new_playlist_empty_label"),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = null,
                                tint = skin.lcdBg,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "New Playlist",
                                color = skin.lcdBg,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Black,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }

                    Text(
                        text = "Create your own custom playlists.\nAdd tracks from your music library anytime.",
                        color = skin.lcdTextSecondary.copy(alpha = 0.8f),
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("user_playlists_list"),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(playlists, key = { idx, playlist -> "${playlist.id}_$idx" }) { _, playlist ->
                    val isExpanded = expandedPlaylistId == playlist.id
                    UserPlaylistItemCard(
                        playlist = playlist,
                        isExpanded = isExpanded,
                        skin = skin,
                        onToggleExpand = {
                            expandedPlaylistId = if (isExpanded) null else playlist.id
                        },
                        onPlay = { onPlayPlaylist(playlist) },
                        onAddSongs = { playlistToAddSongsTo = playlist },
                        onEdit = { playlistToEdit = playlist },
                        onDelete = { onDeletePlaylist(playlist.id) },
                        onRemoveTrack = { idx -> onRemoveTrackFromPlaylist(playlist.id, idx) }
                    )
                }
            }
        }
    }

    // Dialog: Create New Playlist
    if (showCreateDialog) {
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            containerColor = skin.windowBg,
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.PlaylistAdd,
                        contentDescription = null,
                        tint = skin.accentColor,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "NEW PLAYLIST",
                        color = skin.accentColor,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Enter a name for your custom playlist:",
                        color = skin.buttonText,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace
                    )
                    OutlinedTextField(
                        value = newPlaylistName,
                        onValueChange = { newPlaylistName = it },
                        placeholder = {
                            Text(
                                text = "e.g., Favorites, Chill Vibes, Gym",
                                color = skin.buttonText.copy(alpha = 0.4f),
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = skin.lcdTextPrimary,
                            unfocusedTextColor = skin.lcdTextPrimary,
                            focusedBorderColor = skin.accentColor,
                            unfocusedBorderColor = skin.buttonBorder,
                            focusedContainerColor = skin.lcdBg,
                            unfocusedContainerColor = skin.lcdBg
                        ),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("input_new_playlist_name")
                    )
                }
            },
            confirmButton = {
                Box(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 38.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(skin.accentColor)
                        .clickable(enabled = newPlaylistName.trim().isNotBlank()) {
                            if (newPlaylistName.trim().isNotBlank()) {
                                onCreatePlaylist(newPlaylistName.trim())
                                showCreateDialog = false
                            }
                        }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                        .testTag("btn_confirm_create_playlist"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "CREATE",
                        color = skin.lcdBg,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }
            },
            dismissButton = {
                Box(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 38.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(skin.buttonBg)
                        .border(1.dp, skin.buttonBorder, RoundedCornerShape(3.dp))
                        .clickable { showCreateDialog = false }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .testTag("btn_cancel_create_playlist"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "CANCEL",
                        color = skin.buttonText,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        )
    }

    // Dialog: Add Songs to Playlist from Available Tracks
    if (playlistToAddSongsTo != null) {
        val targetPlaylist = playlistToAddSongsTo!!
        AddSongsToPlaylistDialog(
            playlist = targetPlaylist,
            availableTracks = availableTracks,
            skin = skin,
            onDismiss = { playlistToAddSongsTo = null },
            onConfirmAdd = { selectedTracks ->
                onAddTracksToPlaylist(targetPlaylist.id, selectedTracks.deduplicated())
                playlistToAddSongsTo = null
            }
        )
    }

    // Dialog: Edit Existing Playlist (Rename, Reorder, Remove tracks)
    if (playlistToEdit != null) {
        val targetPlaylist = playlistToEdit!!
        EditPlaylistDialog(
            playlist = targetPlaylist,
            skin = skin,
            onDismiss = { playlistToEdit = null },
            onSave = { newName, updatedTracks ->
                onUpdatePlaylist(targetPlaylist.id, newName, updatedTracks)
                playlistToEdit = null
            }
        )
    }
}

@Composable
private fun UserPlaylistItemCard(
    playlist: UserCustomPlaylist,
    isExpanded: Boolean,
    skin: SkinTheme,
    onToggleExpand: () -> Unit,
    onPlay: () -> Unit,
    onAddSongs: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onRemoveTrack: (Int) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(4.dp))
            .background(skin.lcdBg)
            .border(1.dp, skin.buttonBorder, RoundedCornerShape(4.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Header Row: Name, Track Count, Expand Chevron
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onToggleExpand() },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = playlist.name,
                    color = skin.lcdTextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${playlist.tracks.size} ${if (playlist.tracks.size == 1) "track" else "tracks"}",
                    color = skin.accentColor.copy(alpha = 0.9f),
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
            Icon(
                imageVector = if (isExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                contentDescription = if (isExpanded) "Collapse" else "Expand",
                tint = skin.accentColor,
                modifier = Modifier.size(18.dp)
            )
        }

        // Action Buttons Row: PLAY | + ADD | EDIT | DELETE
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Play Button
            Box(
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 36.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(if (playlist.tracks.isNotEmpty()) skin.accentColor else skin.buttonBg.copy(alpha = 0.5f))
                    .clickable(enabled = playlist.tracks.isNotEmpty()) { onPlay() }
                    .padding(horizontal = 6.dp, vertical = 6.dp)
                    .testTag("btn_play_playlist_${playlist.id}"),
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = "Play",
                        tint = if (playlist.tracks.isNotEmpty()) skin.lcdBg else skin.buttonText.copy(alpha = 0.4f),
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(2.dp))
                    Text(
                        text = "PLAY",
                        color = if (playlist.tracks.isNotEmpty()) skin.lcdBg else skin.buttonText.copy(alpha = 0.4f),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }

            // Add Tracks Button
            Box(
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 36.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(skin.buttonBg)
                    .border(1.dp, skin.accentColor, RoundedCornerShape(3.dp))
                    .clickable { onAddSongs() }
                    .padding(horizontal = 6.dp, vertical = 6.dp)
                    .testTag("btn_add_songs_${playlist.id}"),
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = "Add Tracks",
                        tint = skin.accentColor,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(modifier = Modifier.width(2.dp))
                    Text(
                        text = "ADD",
                        color = skin.accentColor,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }

            // Edit Playlist Button
            Box(
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 36.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(skin.buttonBg)
                    .border(1.dp, skin.buttonBorder, RoundedCornerShape(3.dp))
                    .clickable { onEdit() }
                    .padding(horizontal = 6.dp, vertical = 6.dp)
                    .testTag("btn_edit_playlist_${playlist.id}"),
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = "Edit Playlist",
                        tint = skin.buttonText,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(
                        text = "EDIT",
                        color = skin.buttonText,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }

            // Delete Playlist Button
            Box(
                modifier = Modifier
                    .defaultMinSize(minWidth = 38.dp, minHeight = 36.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(skin.buttonBg)
                    .border(1.dp, skin.buttonBorder, RoundedCornerShape(3.dp))
                    .clickable { onDelete() }
                    .padding(horizontal = 8.dp, vertical = 6.dp)
                    .testTag("btn_delete_playlist_${playlist.id}"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = "Delete Playlist",
                    tint = Color(0xFFF43F5E),
                    modifier = Modifier.size(14.dp)
                )
            }
        }

        // Expanded Track List
        AnimatedVisibility(visible = isExpanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (playlist.tracks.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(2.dp))
                            .background(skin.windowBg.copy(alpha = 0.5f))
                            .padding(12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No songs added yet. Tap \"ADD\" to add by song, album, or artist.",
                            color = skin.lcdTextSecondary.copy(alpha = 0.7f),
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                } else {
                    playlist.tracks.forEachIndexed { index, track ->
                        val totalSec = track.durationMs / 1000
                        val durStr = if (track.isStream) "LIVE" else String.format(Locale.US, "%02d:%02d", totalSec / 60, totalSec % 60)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(2.dp))
                                .background(skin.windowBg.copy(alpha = 0.6f))
                                .border(0.5.dp, skin.buttonBorder.copy(alpha = 0.4f), RoundedCornerShape(2.dp))
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${index + 1}.",
                                    color = skin.accentColor,
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                    modifier = Modifier.width(22.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = track.title,
                                        color = skin.lcdTextPrimary,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${track.artist} • ${track.format} $durStr",
                                        color = skin.lcdTextSecondary.copy(alpha = 0.7f),
                                        fontSize = 9.sp,
                                        fontFamily = FontFamily.Monospace,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            // Remove single track button
                            IconButton(
                                onClick = { onRemoveTrack(index) },
                                modifier = Modifier.size(24.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Remove Track",
                                    tint = Color(0xFFF43F5E),
                                    modifier = Modifier.size(13.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private enum class AddToPlaylistMode(val label: String) {
    SONG("SONG"),
    ALBUM("ALBUM"),
    ARTIST("ARTIST")
}

private data class PlaylistTrackGroup(
    val key: String,
    val title: String,
    val subtitle: String,
    val tracks: List<AudioTrackItem>
)

@Composable
private fun AddSongsToPlaylistDialog(
    playlist: UserCustomPlaylist,
    availableTracks: List<AudioTrackItem>,
    skin: SkinTheme,
    onDismiss: () -> Unit,
    onConfirmAdd: (List<AudioTrackItem>) -> Unit
) {
    var addMode by remember { mutableStateOf(AddToPlaylistMode.SONG) }
    var searchQuery by remember { mutableStateOf("") }
    val selectedTracks = remember { mutableStateListOf<AudioTrackItem>() }
    val collapsedAlbumKeys = remember { mutableStateListOf<String>() }
    val collapsedArtistKeys = remember { mutableStateListOf<String>() }

    // Filter out songs already in this playlist so user cannot duplicate entries
    val uniqueAvailable = remember(availableTracks, playlist.tracks) {
        availableTracks.deduplicated().filterNot { avail ->
            playlist.tracks.any { it.isDuplicateOf(avail) }
        }
    }

    val allAlbums = remember(uniqueAvailable) {
        uniqueAvailable
            .groupBy { it.album.trim().ifBlank { "Unknown Album" }.lowercase(Locale.ROOT) }
            .entries
            .map { (normKey, tracks) ->
                val sortedTracks = tracks.sortedWith(
                    compareBy<AudioTrackItem> { it.trackNumber }
                        .thenBy { it.title.lowercase(Locale.ROOT) }
                )
                val albumTitle = sortedTracks.first().album.trim().ifBlank { "Unknown Album" }
                val distinctArtists = sortedTracks.map { it.artist.trim().ifBlank { "Unknown Artist" } }.distinct()
                val artistLabel = when {
                    distinctArtists.size == 1 -> distinctArtists.first()
                    distinctArtists.size <= 2 -> distinctArtists.joinToString(", ")
                    else -> "Various Artists"
                }
                PlaylistTrackGroup(
                    key = "album_$normKey",
                    title = albumTitle,
                    subtitle = "$artistLabel • ${sortedTracks.size} ${if (sortedTracks.size == 1) "song" else "songs"}",
                    tracks = sortedTracks
                )
            }
            .sortedBy { it.title.lowercase(Locale.ROOT) }
    }

    val allArtists = remember(uniqueAvailable) {
        uniqueAvailable
            .groupBy { it.artist.trim().ifBlank { "Unknown Artist" }.lowercase(Locale.ROOT) }
            .entries
            .map { (normKey, tracks) ->
                val sortedTracks = tracks.sortedWith(
                    compareBy<AudioTrackItem> { it.album.lowercase(Locale.ROOT) }
                        .thenBy { it.trackNumber }
                        .thenBy { it.title.lowercase(Locale.ROOT) }
                )
                val artistName = sortedTracks.first().artist.trim().ifBlank { "Unknown Artist" }
                val albumCount = sortedTracks.map { it.album.trim().ifBlank { "Unknown Album" }.lowercase(Locale.ROOT) }.distinct().size
                val albumWord = if (albumCount == 1) "album" else "albums"
                val songWord = if (sortedTracks.size == 1) "song" else "songs"
                PlaylistTrackGroup(
                    key = "artist_$normKey",
                    title = artistName,
                    subtitle = "$albumCount $albumWord • ${sortedTracks.size} $songWord",
                    tracks = sortedTracks
                )
            }
            .sortedBy { it.title.lowercase(Locale.ROOT) }
    }

    val filteredSongs = remember(uniqueAvailable, searchQuery) {
        val base = uniqueAvailable.sortedBy { it.title.lowercase(Locale.ROOT) }
        if (searchQuery.isBlank()) base
        else base.filter {
            it.title.contains(searchQuery, ignoreCase = true) ||
                it.artist.contains(searchQuery, ignoreCase = true) ||
                it.album.contains(searchQuery, ignoreCase = true)
        }
    }

    val filteredAlbums = remember(allAlbums, searchQuery) {
        if (searchQuery.isBlank()) allAlbums
        else allAlbums.mapNotNull { group ->
            val albumMatches = group.title.contains(searchQuery, ignoreCase = true) ||
                group.subtitle.contains(searchQuery, ignoreCase = true)
            if (albumMatches) {
                group
            } else {
                val matchingTracks = group.tracks.filter {
                    it.title.contains(searchQuery, ignoreCase = true) ||
                        it.artist.contains(searchQuery, ignoreCase = true)
                }
                if (matchingTracks.isEmpty()) null else group.copy(tracks = matchingTracks)
            }
        }
    }

    val filteredArtists = remember(allArtists, searchQuery) {
        if (searchQuery.isBlank()) allArtists
        else allArtists.mapNotNull { group ->
            val artistMatches = group.title.contains(searchQuery, ignoreCase = true)
            if (artistMatches) {
                group
            } else {
                val matchingTracks = group.tracks.filter {
                    it.title.contains(searchQuery, ignoreCase = true) ||
                        it.album.contains(searchQuery, ignoreCase = true)
                }
                if (matchingTracks.isEmpty()) null else group.copy(tracks = matchingTracks)
            }
        }
    }

    fun isTrackSelected(track: AudioTrackItem): Boolean {
        return selectedTracks.any { it.id == track.id || it.isDuplicateOf(track) }
    }

    fun toggleTrackSelection(track: AudioTrackItem, checked: Boolean? = null) {
        val currentlyChecked = isTrackSelected(track)
        val shouldCheck = checked ?: !currentlyChecked
        if (shouldCheck) {
            if (!currentlyChecked) selectedTracks.add(track)
        } else {
            selectedTracks.removeAll { it.id == track.id || it.isDuplicateOf(track) }
        }
    }

    fun addAllToSelection(tracks: List<AudioTrackItem>) {
        tracks.forEach { track ->
            if (!isTrackSelected(track)) selectedTracks.add(track)
        }
    }

    fun removeAllFromSelection(tracks: List<AudioTrackItem>) {
        selectedTracks.removeAll { selected ->
            tracks.any { target -> selected.id == target.id || selected.isDuplicateOf(target) }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = skin.windowBg,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "ADD TO: ${playlist.name.uppercase()}",
                        color = skin.accentColor,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${selectedTracks.size} ${if (selectedTracks.size == 1) "song" else "songs"} selected",
                        color = skin.lcdTextSecondary,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
                if (selectedTracks.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(3.dp))
                            .background(skin.buttonBg)
                            .border(1.dp, skin.buttonBorder, RoundedCornerShape(3.dp))
                            .clickable { selectedTracks.clear() }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                            .testTag("btn_clear_selected_tracks")
                    ) {
                        Text(
                            text = "CLEAR",
                            color = skin.buttonText,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(360.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // Mode Selector: By Song, By Album, By Artist
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(3.dp))
                        .background(skin.lcdBg)
                        .border(1.dp, skin.buttonBorder, RoundedCornerShape(3.dp))
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    AddToPlaylistMode.values().forEach { mode ->
                        val isSelected = addMode == mode
                        val modeIcon = when (mode) {
                            AddToPlaylistMode.SONG -> Icons.Default.MusicNote
                            AddToPlaylistMode.ALBUM -> Icons.Default.Album
                            AddToPlaylistMode.ARTIST -> Icons.Default.Person
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 36.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(if (isSelected) skin.accentColor else skin.buttonBg.copy(alpha = 0.6f))
                                .clickable {
                                    addMode = mode
                                }
                                .padding(horizontal = 4.dp, vertical = 6.dp)
                                .testTag("add_mode_${mode.name.lowercase(Locale.ROOT)}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = modeIcon,
                                    contentDescription = mode.label,
                                    tint = if (isSelected) skin.lcdBg else skin.buttonText,
                                    modifier = Modifier.size(13.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = mode.label,
                                    color = if (isSelected) skin.lcdBg else skin.buttonText,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }

                // Search Field
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = {
                        val hint = when (addMode) {
                            AddToPlaylistMode.SONG -> "Search songs, albums, or artists..."
                            AddToPlaylistMode.ALBUM -> "Search albums or songs..."
                            AddToPlaylistMode.ARTIST -> "Search artists, albums, or songs..."
                        }
                        Text(
                            text = hint,
                            color = skin.buttonText.copy(alpha = 0.4f),
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = null,
                            tint = skin.accentColor,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = skin.lcdTextPrimary,
                        unfocusedTextColor = skin.lcdTextPrimary,
                        focusedBorderColor = skin.accentColor,
                        unfocusedBorderColor = skin.buttonBorder,
                        focusedContainerColor = skin.lcdBg,
                        unfocusedContainerColor = skin.lcdBg
                    ),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("input_add_to_playlist_search")
                )

                val isCurrentListEmpty = when (addMode) {
                    AddToPlaylistMode.SONG -> filteredSongs.isEmpty()
                    AddToPlaylistMode.ALBUM -> filteredAlbums.isEmpty()
                    AddToPlaylistMode.ARTIST -> filteredArtists.isEmpty()
                }

                if (isCurrentListEmpty) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        val emptyMessage = when {
                            availableTracks.isEmpty() -> "No tracks in library yet.\nScan device music or import audio files first."
                            uniqueAvailable.isEmpty() -> "All library tracks are already in this playlist."
                            addMode == AddToPlaylistMode.SONG -> "No songs matching search."
                            addMode == AddToPlaylistMode.ALBUM -> "No albums or songs matching search."
                            else -> "No artists or songs matching search."
                        }
                        Text(
                            text = emptyMessage,
                            color = skin.lcdTextSecondary,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(3.dp))
                            .background(skin.lcdBg)
                            .padding(4.dp)
                            .testTag("add_to_playlist_list"),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        when (addMode) {
                            AddToPlaylistMode.SONG -> {
                                itemsIndexed(filteredSongs, key = { idx, track -> "song_${track.id}_$idx" }) { idx, track ->
                                    SelectableSongRow(
                                        title = track.title,
                                        subtitle = "${track.artist} • ${track.album}",
                                        isChecked = isTrackSelected(track),
                                        skin = skin,
                                        testTagName = "add_song_row_$idx",
                                        onToggle = { checked -> toggleTrackSelection(track, checked) }
                                    )
                                }
                            }

                            AddToPlaylistMode.ALBUM -> {
                                filteredAlbums.forEachIndexed { albumIdx, group ->
                                    val isExpanded = searchQuery.isNotBlank() || !collapsedAlbumKeys.contains(group.key)
                                    val pickedInGroup = group.tracks.count { isTrackSelected(it) }
                                    val allGroupSelected = group.tracks.isNotEmpty() && pickedInGroup == group.tracks.size
                                    val groupToggleState = when {
                                        allGroupSelected -> ToggleableState.On
                                        pickedInGroup > 0 -> ToggleableState.Indeterminate
                                        else -> ToggleableState.Off
                                    }
                                    item(key = "album_hdr_${group.key}_$albumIdx") {
                                        CategorizedGroupHeader(
                                            title = group.title,
                                            subtitle = group.subtitle,
                                            pickedCount = pickedInGroup,
                                            toggleState = groupToggleState,
                                            isExpanded = isExpanded,
                                            icon = Icons.Default.Album,
                                            skin = skin,
                                            headerTestTag = "add_album_header_$albumIdx",
                                            checkboxTestTag = "add_album_checkbox_$albumIdx",
                                            onToggleGroupCheck = {
                                                if (allGroupSelected) {
                                                    removeAllFromSelection(group.tracks)
                                                } else {
                                                    addAllToSelection(group.tracks)
                                                }
                                            },
                                            onToggleExpand = {
                                                if (collapsedAlbumKeys.contains(group.key)) {
                                                    collapsedAlbumKeys.remove(group.key)
                                                } else {
                                                    collapsedAlbumKeys.add(group.key)
                                                }
                                            }
                                        )
                                    }
                                    if (isExpanded) {
                                        itemsIndexed(
                                            items = group.tracks,
                                            key = { songIdx, track -> "album_song_${group.key}_${track.id}_$songIdx" }
                                        ) { songIdx, track ->
                                            val prefix = if (track.trackNumber > 0) "${track.trackNumber}. " else ""
                                            SelectableSongRow(
                                                title = "$prefix${track.title}",
                                                subtitle = track.artist,
                                                isChecked = isTrackSelected(track),
                                                skin = skin,
                                                testTagName = "add_album_${albumIdx}_song_${songIdx}",
                                                onToggle = { checked -> toggleTrackSelection(track, checked) },
                                                indentStart = true
                                            )
                                        }
                                    }
                                }
                            }

                            AddToPlaylistMode.ARTIST -> {
                                filteredArtists.forEachIndexed { artistIdx, group ->
                                    val isExpanded = searchQuery.isNotBlank() || !collapsedArtistKeys.contains(group.key)
                                    val pickedInGroup = group.tracks.count { isTrackSelected(it) }
                                    val allGroupSelected = group.tracks.isNotEmpty() && pickedInGroup == group.tracks.size
                                    val groupToggleState = when {
                                        allGroupSelected -> ToggleableState.On
                                        pickedInGroup > 0 -> ToggleableState.Indeterminate
                                        else -> ToggleableState.Off
                                    }
                                    item(key = "artist_hdr_${group.key}_$artistIdx") {
                                        CategorizedGroupHeader(
                                            title = group.title,
                                            subtitle = group.subtitle,
                                            pickedCount = pickedInGroup,
                                            toggleState = groupToggleState,
                                            isExpanded = isExpanded,
                                            icon = Icons.Default.Person,
                                            skin = skin,
                                            headerTestTag = "add_artist_header_$artistIdx",
                                            checkboxTestTag = "add_artist_checkbox_$artistIdx",
                                            onToggleGroupCheck = {
                                                if (allGroupSelected) {
                                                    removeAllFromSelection(group.tracks)
                                                } else {
                                                    addAllToSelection(group.tracks)
                                                }
                                            },
                                            onToggleExpand = {
                                                if (collapsedArtistKeys.contains(group.key)) {
                                                    collapsedArtistKeys.remove(group.key)
                                                } else {
                                                    collapsedArtistKeys.add(group.key)
                                                }
                                            }
                                        )
                                    }
                                    if (isExpanded) {
                                        itemsIndexed(
                                            items = group.tracks,
                                            key = { songIdx, track -> "artist_song_${group.key}_${track.id}_$songIdx" }
                                        ) { songIdx, track ->
                                            val prefix = if (track.trackNumber > 0) "${track.trackNumber}. " else ""
                                            SelectableSongRow(
                                                title = "$prefix${track.title}",
                                                subtitle = track.album,
                                                isChecked = isTrackSelected(track),
                                                skin = skin,
                                                testTagName = "add_artist_${artistIdx}_song_${songIdx}",
                                                onToggle = { checked -> toggleTrackSelection(track, checked) },
                                                indentStart = true
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Box(
                modifier = Modifier
                    .defaultMinSize(minHeight = 38.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(if (selectedTracks.isNotEmpty()) skin.accentColor else skin.buttonBg.copy(alpha = 0.5f))
                    .clickable(enabled = selectedTracks.isNotEmpty()) {
                        onConfirmAdd(selectedTracks.toList())
                    }
                    .padding(horizontal = 14.dp, vertical = 8.dp)
                    .testTag("btn_confirm_add_tracks"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "ADD TO PLAYLIST (${selectedTracks.size})",
                    color = if (selectedTracks.isNotEmpty()) skin.lcdBg else skin.buttonText.copy(alpha = 0.4f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
            }
        },
        dismissButton = {
            Box(
                modifier = Modifier
                    .defaultMinSize(minHeight = 38.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(skin.buttonBg)
                    .border(1.dp, skin.buttonBorder, RoundedCornerShape(3.dp))
                    .clickable(onClick = onDismiss)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "CANCEL",
                    color = skin.buttonText,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
            }
        }
    )
}

@Composable
private fun CategorizedGroupHeader(
    title: String,
    subtitle: String,
    pickedCount: Int,
    toggleState: ToggleableState,
    isExpanded: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    skin: SkinTheme,
    headerTestTag: String,
    checkboxTestTag: String,
    onToggleGroupCheck: () -> Unit,
    onToggleExpand: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp)
            .defaultMinSize(minHeight = 44.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(skin.windowBg.copy(alpha = 0.85f))
            .border(0.5.dp, skin.buttonBorder.copy(alpha = 0.7f), RoundedCornerShape(3.dp))
            .clickable { onToggleExpand() }
            .padding(horizontal = 6.dp, vertical = 5.dp)
            .testTag(headerTestTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TriStateCheckbox(
                state = toggleState,
                onClick = onToggleGroupCheck,
                colors = CheckboxDefaults.colors(
                    checkedColor = skin.accentColor,
                    checkmarkColor = skin.lcdBg,
                    uncheckedColor = skin.buttonBorder
                ),
                modifier = Modifier
                    .size(24.dp)
                    .testTag(checkboxTestTag)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = skin.accentColor,
                modifier = Modifier.size(14.dp)
            )
            Spacer(modifier = Modifier.width(5.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = skin.accentColor,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    color = skin.lcdTextSecondary.copy(alpha = 0.8f),
                    fontSize = 8.sp,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (pickedCount > 0) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(2.dp))
                        .background(skin.accentColor.copy(alpha = 0.2f))
                        .border(0.5.dp, skin.accentColor, RoundedCornerShape(2.dp))
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "$pickedCount picked",
                        color = skin.accentColor,
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
            Icon(
                imageVector = if (isExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                contentDescription = if (isExpanded) "Collapse $title" else "Expand $title",
                tint = skin.accentColor,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
private fun SelectableSongRow(
    title: String,
    subtitle: String,
    isChecked: Boolean,
    skin: SkinTheme,
    testTagName: String,
    onToggle: (Boolean?) -> Unit,
    indentStart: Boolean = false
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = if (indentStart) 10.dp else 0.dp)
            .defaultMinSize(minHeight = 48.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(if (isChecked) skin.buttonBg else Color.Transparent)
            .clickable { onToggle(null) }
            .padding(horizontal = 6.dp, vertical = 4.dp)
            .testTag(testTagName),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(
            checked = isChecked,
            onCheckedChange = { checked -> onToggle(checked) },
            colors = CheckboxDefaults.colors(
                checkedColor = skin.accentColor,
                checkmarkColor = skin.lcdBg,
                uncheckedColor = skin.buttonBorder
            ),
            modifier = Modifier.size(24.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = if (isChecked) skin.accentColor else skin.lcdTextPrimary,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                color = skin.lcdTextSecondary.copy(alpha = 0.7f),
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun EditPlaylistDialog(
    playlist: UserCustomPlaylist,
    skin: SkinTheme,
    onDismiss: () -> Unit,
    onSave: (String, List<AudioTrackItem>) -> Unit
) {
    var editedName by remember(playlist.id) { mutableStateOf(playlist.name) }
    val editedTracks = remember(playlist.id) {
        mutableStateListOf<AudioTrackItem>().apply { addAll(playlist.tracks) }
    }
    val selectedForRemoval = remember(playlist.id) { mutableStateListOf<String>() }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = skin.windowBg,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Edit,
                    contentDescription = null,
                    tint = skin.accentColor,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "EDIT PLAYLIST",
                    color = skin.accentColor,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(350.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = editedName,
                    onValueChange = { editedName = it },
                    label = {
                        Text(
                            text = "Playlist Name",
                            color = skin.lcdTextSecondary,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = skin.lcdTextPrimary,
                        unfocusedTextColor = skin.lcdTextPrimary,
                        focusedBorderColor = skin.accentColor,
                        unfocusedBorderColor = skin.buttonBorder,
                        focusedContainerColor = skin.lcdBg,
                        unfocusedContainerColor = skin.lcdBg
                    ),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("input_edit_playlist_name")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${editedTracks.size} ${if (editedTracks.size == 1) "track" else "tracks"} in playlist",
                        color = skin.lcdTextSecondary,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace
                    )
                    if (selectedForRemoval.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(3.dp))
                                .background(Color(0xFFF43F5E).copy(alpha = 0.2f))
                                .border(1.dp, Color(0xFFF43F5E), RoundedCornerShape(3.dp))
                                .clickable {
                                    editedTracks.removeAll { it.id in selectedForRemoval }
                                    selectedForRemoval.clear()
                                }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                .testTag("btn_edit_remove_selected")
                        ) {
                            Text(
                                text = "REMOVE SELECTED (${selectedForRemoval.size})",
                                color = Color(0xFFF43F5E),
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }

                if (editedTracks.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(3.dp))
                            .background(skin.lcdBg)
                            .padding(12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No tracks left in this playlist.\nTap SAVE to keep changes or CANCEL.",
                            color = skin.lcdTextSecondary,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(3.dp))
                            .background(skin.lcdBg)
                            .padding(4.dp)
                            .testTag("edit_playlist_tracks_list"),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        itemsIndexed(editedTracks, key = { idx, track -> "edit_${track.id}_$idx" }) { idx, track ->
                            val isCheckedForRemoval = selectedForRemoval.contains(track.id)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 46.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(if (isCheckedForRemoval) Color(0xFFF43F5E).copy(alpha = 0.14f) else Color.Transparent)
                                    .padding(horizontal = 4.dp, vertical = 4.dp)
                                    .testTag("edit_playlist_track_row_$idx"),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = isCheckedForRemoval,
                                    onCheckedChange = { checked ->
                                        if (checked) {
                                            if (!selectedForRemoval.contains(track.id)) selectedForRemoval.add(track.id)
                                        } else {
                                            selectedForRemoval.remove(track.id)
                                        }
                                    },
                                    colors = CheckboxDefaults.colors(
                                        checkedColor = Color(0xFFF43F5E),
                                        checkmarkColor = Color.White,
                                        uncheckedColor = skin.buttonBorder
                                    ),
                                    modifier = Modifier
                                        .size(24.dp)
                                        .testTag("edit_track_checkbox_$idx")
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${idx + 1}. ${track.title}",
                                        color = skin.lcdTextPrimary,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${track.artist} • ${track.album}",
                                        color = skin.lcdTextSecondary.copy(alpha = 0.7f),
                                        fontSize = 9.sp,
                                        fontFamily = FontFamily.Monospace,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                // Move Up
                                IconButton(
                                    onClick = {
                                        if (idx > 0) {
                                            val item = editedTracks.removeAt(idx)
                                            editedTracks.add(idx - 1, item)
                                        }
                                    },
                                    enabled = idx > 0,
                                    modifier = Modifier
                                        .size(28.dp)
                                        .testTag("btn_edit_move_up_$idx")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.KeyboardArrowUp,
                                        contentDescription = "Move Track Up",
                                        tint = if (idx > 0) skin.accentColor else skin.buttonText.copy(alpha = 0.25f),
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                                // Move Down
                                IconButton(
                                    onClick = {
                                        if (idx < editedTracks.lastIndex) {
                                            val item = editedTracks.removeAt(idx)
                                            editedTracks.add(idx + 1, item)
                                        }
                                    },
                                    enabled = idx < editedTracks.lastIndex,
                                    modifier = Modifier
                                        .size(28.dp)
                                        .testTag("btn_edit_move_down_$idx")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.KeyboardArrowDown,
                                        contentDescription = "Move Track Down",
                                        tint = if (idx < editedTracks.lastIndex) skin.accentColor else skin.buttonText.copy(alpha = 0.25f),
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                                // Quick remove single track
                                IconButton(
                                    onClick = {
                                        selectedForRemoval.remove(track.id)
                                        editedTracks.removeAt(idx)
                                    },
                                    modifier = Modifier
                                        .size(28.dp)
                                        .testTag("btn_edit_remove_track_$idx")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Remove Track",
                                        tint = Color(0xFFF43F5E),
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Box(
                modifier = Modifier
                    .defaultMinSize(minHeight = 38.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(if (editedName.trim().isNotBlank()) skin.accentColor else skin.buttonBg.copy(alpha = 0.5f))
                    .clickable(enabled = editedName.trim().isNotBlank()) {
                        onSave(editedName.trim(), editedTracks.toList())
                    }
                    .padding(horizontal = 14.dp, vertical = 8.dp)
                    .testTag("btn_save_edit_playlist"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "SAVE",
                    color = if (editedName.trim().isNotBlank()) skin.lcdBg else skin.buttonText.copy(alpha = 0.4f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
            }
        },
        dismissButton = {
            Box(
                modifier = Modifier
                    .defaultMinSize(minHeight = 38.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(skin.buttonBg)
                    .border(1.dp, skin.buttonBorder, RoundedCornerShape(3.dp))
                    .clickable(onClick = onDismiss)
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .testTag("btn_cancel_edit_playlist"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "CANCEL",
                    color = skin.buttonText,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
            }
        }
    )
}
