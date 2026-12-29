package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.AudioNexusLibrary
import com.example.model.AudioTrackItem
import com.example.model.SkinTheme
import com.example.ui.components.TrackArtworkThumbnail

@Composable
fun StreamsScreen(
    currentTrack: AudioTrackItem?,
    isPlaying: Boolean,
    isBuffering: Boolean,
    streamIcyTitle: String?,
    skin: SkinTheme,
    customUrl: String,
    customName: String,
    savedStations: List<AudioTrackItem> = emptyList(),
    onUrlChange: (String) -> Unit,
    onNameChange: (String) -> Unit,
    onAddCustomStream: (String, String) -> Unit,
    onPlayCuratedStream: (AudioTrackItem) -> Unit,
    onRemoveSavedStation: (String) -> Unit = {},
    onSaveCuratedStation: (AudioTrackItem) -> Unit = {},
    onImportPlaylists: (List<Uri>) -> Unit = {},
    onAddCustomStreamWithIcon: ((String, String, String?) -> Unit)? = null,
    listState: LazyListState = rememberLazyListState(),
    modifier: Modifier = Modifier
) {
    var showCustomDialog by remember { mutableStateOf(false) }
    var customIconUrl by remember { mutableStateOf("") }
    val context = LocalContext.current
    val playlistPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            onImportPlaylists(uris)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(12.dp)
            .testTag("streams_screen"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Live Stream Status Box
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(3.dp))
                .background(skin.lcdBg)
                .border(1.dp, skin.buttonBorder, RoundedCornerShape(3.dp))
                .padding(10.dp)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Sensors,
                            contentDescription = "Stream Signal",
                            tint = if (isPlaying && currentTrack?.isStream == true) Color(0xFF22C55E) else skin.buttonText.copy(alpha = 0.5f),
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "SHOUTCAST v2 & ICECAST v2 DIRECT STREAM",
                            color = skin.titleBarText,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    }

                    if (isBuffering) {
                        Text(
                            text = "● BUFFERING...",
                            color = Color(0xFFEAB308),
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    } else if (isPlaying && currentTrack?.isStream == true) {
                        Text(
                            text = "● CONNECTED (LIVE)",
                            color = Color(0xFF22C55E),
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                if (currentTrack?.isStream == true) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TrackArtworkThumbnail(
                            track = currentTrack,
                            borderColor = skin.accentColor,
                            contentDescription = "Live Station Artwork",
                            targetSizePx = 160,
                            cornerRadius = 4.dp,
                            borderWidth = 1.dp,
                            allowCrossfade = true,
                            modifier = Modifier.size(52.dp)
                        )

                        Spacer(modifier = Modifier.width(10.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Station: ${currentTrack.title}",
                                color = skin.lcdTextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 1
                            )
                            Text(
                                text = "Now Playing: ${streamIcyTitle ?: currentTrack.displaySubtitle}",
                                color = skin.lcdTextSecondary,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 1
                            )
                            Text(
                                text = "Specs: ${currentTrack.bitrate} • ${currentTrack.sampleRate} • Server: ${currentTrack.streamServer}",
                                color = skin.buttonText.copy(alpha = 0.6f),
                                fontSize = 9.sp,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 1
                            )
                        }
                    }
                } else {
                    Text(
                        text = "Select an internet radio stream below or import playlists (M3U, PLS, XSPF). Stations and artwork save permanently across restarts.",
                        color = skin.buttonText.copy(alpha = 0.7f),
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }

        // Add Custom Stream Form or Trigger Button
        if (showCustomDialog) {
            Card(
                colors = CardDefaults.cardColors(containerColor = skin.windowBg),
                border = androidx.compose.foundation.BorderStroke(1.dp, skin.accentColor),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "ADD & SAVE SHOUTCAST v2 / ICECAST v2 STREAM",
                        color = skin.accentColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )

                    // Quick Icecast v2 & Shoutcast template chips
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(2.dp))
                                .background(skin.buttonBg)
                                .border(0.5.dp, skin.buttonBorder, RoundedCornerShape(2.dp))
                                .clickable {
                                    onNameChange("NewCity Radio (Featured)")
                                    onUrlChange("https://s3.free-shoutcast.com/stream/18246")
                                    customIconUrl = "https://newcityradio.wpcomstaging.com/wp-content/uploads/2026/09/img_0502.jpeg"
                                }
                                .padding(horizontal = 6.dp, vertical = 3.dp)
                        ) {
                            Text("+ NewCity Radio", color = Color(0xFFF59E0B), fontSize = 9.sp, fontFamily = FontFamily.Monospace)
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(2.dp))
                                .background(skin.buttonBg)
                                .border(0.5.dp, skin.buttonBorder, RoundedCornerShape(2.dp))
                                .clickable {
                                    onNameChange("SomaFM Groove Salad (Icecast v2)")
                                    onUrlChange("https://ice1.somafm.com/groovesalad-256-mp3")
                                    customIconUrl = "https://somafm.com/img3/groovesalad-400.jpg"
                                }
                                .padding(horizontal = 6.dp, vertical = 3.dp)
                        ) {
                            Text("+ Groove Salad", color = skin.buttonText, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(2.dp))
                                .background(skin.buttonBg)
                                .border(0.5.dp, skin.buttonBorder, RoundedCornerShape(2.dp))
                                .clickable {
                                    onNameChange("Radio Paradise (Icecast v2)")
                                    onUrlChange("https://stream.radioparadise.com/mellow-128")
                                    customIconUrl = "https://img.radioparadise.com/covers/l/cover_default.jpg"
                                }
                                .padding(horizontal = 6.dp, vertical = 3.dp)
                        ) {
                            Text("+ RP Mellow", color = skin.buttonText, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
                        }
                    }

                    OutlinedTextField(
                        value = customName,
                        onValueChange = onNameChange,
                        label = { Text("Station Name (e.g. Groove Salad Icecast)") },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = skin.buttonText,
                            unfocusedTextColor = skin.buttonText,
                            focusedContainerColor = skin.lcdBg,
                            unfocusedContainerColor = skin.lcdBg,
                            focusedBorderColor = skin.accentColor,
                            unfocusedBorderColor = skin.buttonBorder
                        ),
                        modifier = Modifier.fillMaxWidth().testTag("input_custom_stream_name")
                    )

                    OutlinedTextField(
                        value = customUrl,
                        onValueChange = onUrlChange,
                        label = { Text("Stream URL (Shoutcast v2 / Icecast v2 /status-json.xsl)") },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = skin.buttonText,
                            unfocusedTextColor = skin.buttonText,
                            focusedContainerColor = skin.lcdBg,
                            unfocusedContainerColor = skin.lcdBg,
                            focusedBorderColor = skin.accentColor,
                            unfocusedBorderColor = skin.buttonBorder
                        ),
                        modifier = Modifier.fillMaxWidth().testTag("input_custom_stream_url")
                    )

                    OutlinedTextField(
                        value = customIconUrl,
                        onValueChange = { customIconUrl = it },
                        label = { Text("Station Icon URL (e.g. https://.../logo.png)") },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = skin.buttonText,
                            unfocusedTextColor = skin.buttonText,
                            focusedContainerColor = skin.lcdBg,
                            unfocusedContainerColor = skin.lcdBg,
                            focusedBorderColor = skin.accentColor,
                            unfocusedBorderColor = skin.buttonBorder
                        ),
                        modifier = Modifier.fillMaxWidth().testTag("input_custom_stream_icon")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        Button(
                            onClick = {
                                showCustomDialog = false
                                customIconUrl = ""
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = skin.buttonBg)
                        ) {
                            Text("Cancel", color = skin.buttonText)
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = {
                                if (customUrl.isNotBlank()) {
                                    if (onAddCustomStreamWithIcon != null) {
                                        onAddCustomStreamWithIcon(customUrl, customName, customIconUrl.takeIf { it.isNotBlank() })
                                    } else {
                                        onAddCustomStream(customUrl, customName)
                                    }
                                    showCustomDialog = false
                                    customIconUrl = ""
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = skin.accentColor),
                            modifier = Modifier.testTag("btn_connect_custom_stream")
                        ) {
                            Text("Save & Play", color = skin.lcdBg, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 44.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(skin.buttonBg)
                        .border(1.dp, skin.buttonBorder, RoundedCornerShape(3.dp))
                        .clickable { showCustomDialog = true }
                        .padding(horizontal = 8.dp, vertical = 10.dp)
                        .testTag("btn_open_custom_stream_form"),
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "Add custom stream",
                            tint = skin.accentColor,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "+ ADD URL",
                            color = skin.buttonText,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1.3f)
                        .defaultMinSize(minHeight = 44.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(skin.buttonBg)
                        .border(1.dp, skin.buttonBorder, RoundedCornerShape(3.dp))
                        .clickable {
                            playlistPickerLauncher.launch(
                                arrayOf(
                                    "*/*",
                                    "audio/x-mpegurl",
                                    "application/vnd.apple.mpegurl",
                                    "audio/x-scpls",
                                    "application/xspf+xml",
                                    "text/plain"
                                )
                            )
                        }
                        .padding(horizontal = 8.dp, vertical = 10.dp)
                        .testTag("btn_import_playlists"),
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.FolderOpen,
                            contentDescription = "Import Playlists",
                            tint = skin.accentColor,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "📂 IMPORT M3U / PLS",
                            color = skin.buttonText,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
            }
        }

        // Stations List
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Saved Custom Stations Section
            if (savedStations.isNotEmpty()) {
                item {
                    Text(
                        text = "SAVED RADIO STATIONS (${savedStations.size})",
                        color = skin.accentColor,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)
                    )
                }

                items(savedStations) { savedItem ->
                    val isCurrent = currentTrack?.uri == savedItem.uri

                    StreamCardItem(
                        stream = savedItem,
                        isCurrent = isCurrent,
                        isPlaying = isCurrent && isPlaying,
                        skin = skin,
                        isSaved = true,
                        onPlay = { onPlayCuratedStream(savedItem) },
                        onDelete = { onRemoveSavedStation(savedItem.id) }
                    )
                }
            }

            if (savedStations.isEmpty() && AudioNexusLibrary.curatedStreams.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(3.dp))
                            .background(skin.windowBg.copy(alpha = 0.6f))
                            .border(1.dp, skin.buttonBorder.copy(alpha = 0.4f), RoundedCornerShape(3.dp))
                            .padding(16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "ALL RADIO STATIONS REMOVED",
                                color = skin.accentColor,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                            Text(
                                text = "All preset radio stations have been removed per your request. You can import custom M3U / PLS playlists or add a URL above.",
                                color = skin.buttonText.copy(alpha = 0.7f),
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                        }
                    }
                }
            }

            if (AudioNexusLibrary.curatedStreams.isNotEmpty()) {
                item {
                    Text(
                        text = if (AudioNexusLibrary.curatedStreams.size == 1) "RADIO STATION" else "RADIO STATIONS (${AudioNexusLibrary.curatedStreams.size})",
                        color = skin.titleBarText,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
                    )
                }

                items(AudioNexusLibrary.curatedStreams) { streamItem ->
                    val isCurrent = currentTrack?.uri == streamItem.uri
                    val isSaved = savedStations.any { it.uri == streamItem.uri }

                    StreamCardItem(
                        stream = streamItem,
                        isCurrent = isCurrent,
                        isPlaying = isCurrent && isPlaying,
                        skin = skin,
                        isSaved = isSaved,
                        onPlay = { onPlayCuratedStream(streamItem) },
                        onToggleFavorite = {
                            if (isSaved) {
                                onRemoveSavedStation(streamItem.id)
                            } else {
                                onSaveCuratedStation(streamItem)
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun StreamCardItem(
    stream: AudioTrackItem,
    isCurrent: Boolean,
    isPlaying: Boolean,
    skin: SkinTheme,
    isSaved: Boolean = false,
    onPlay: () -> Unit,
    onDelete: (() -> Unit)? = null,
    onToggleFavorite: (() -> Unit)? = null
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(3.dp))
            .background(if (isCurrent) skin.buttonBg else skin.windowBg.copy(alpha = 0.8f))
            .border(
                width = 1.dp,
                color = if (isCurrent) skin.accentColor else skin.buttonBorder.copy(alpha = 0.4f),
                shape = RoundedCornerShape(3.dp)
            )
            .clickable { onPlay() }
            .padding(8.dp)
            .testTag("stream_item_${stream.id}")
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
                    track = stream,
                    borderColor = if (isCurrent) skin.accentColor else skin.buttonBorder,
                    contentDescription = "${stream.title} Artwork",
                    targetSizePx = 120,
                    cornerRadius = 3.dp,
                    borderWidth = 1.dp,
                    allowCrossfade = false,
                    modifier = Modifier.size(44.dp)
                )

                Spacer(modifier = Modifier.width(8.dp))

                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stream.title,
                            color = if (isCurrent) skin.accentColor else skin.buttonText,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1
                        )
                        if (stream.id == "stream_newcity_radio") {
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "★ FEATURED",
                                color = Color(0xFFF59E0B),
                                fontSize = 8.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                        if (isSaved) {
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "★ SAVED",
                                color = skin.accentColor,
                                fontSize = 8.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                    Text(
                        text = "${stream.streamGenre} • ${stream.album}",
                        color = skin.buttonText.copy(alpha = 0.7f),
                        fontSize = 10.sp,
                        maxLines = 1
                    )
                    Text(
                        text = "${stream.bitrate} ${stream.format} • ${stream.streamServer}",
                        color = skin.lcdTextPrimary,
                        fontSize = 9.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onDelete != null) {
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "Delete saved station",
                            tint = Color(0xFFF43F5E),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                } else if (onToggleFavorite != null) {
                    IconButton(
                        onClick = onToggleFavorite,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = if (isSaved) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                            contentDescription = "Save to favorites",
                            tint = if (isSaved) skin.accentColor else skin.buttonText.copy(alpha = 0.6f),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(2.dp))
                        .background(if (isPlaying) skin.accentColor else skin.buttonBg)
                        .border(1.dp, skin.buttonBorder, RoundedCornerShape(2.dp))
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = if (isPlaying) "TUNED IN" else "TUNE IN",
                        color = if (isPlaying) skin.lcdBg else skin.buttonText,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }
    }
}
