package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ColorLens
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Opacity
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.rememberAsyncImagePainter
import com.example.model.SkinTheme
import com.example.util.WallpaperPreset
import java.io.File

@Composable
fun SkinsAndSettingsScreen(
    currentSkin: SkinTheme,
    installedSkins: List<SkinTheme>,
    customColorPresets: List<SkinTheme> = emptyList(),
    wallpaperPresets: List<WallpaperPreset> = emptyList(),
    customWallpaperPath: String? = null,
    customWallpaperName: String? = null,
    isProcessingWallpaper: Boolean = false,
    wallpaperStatusText: String? = null,
    uiOpacity: Float = 0.70f,
    onUiOpacityChange: (Float) -> Unit = {},
    onSelectSkin: (SkinTheme) -> Unit,
    onPickWallpaper: (Uri) -> Unit = {},
    onSelectPresetWallpaper: (String) -> Unit = {},
    onSaveCustomPreset: (String) -> Unit = {},
    onDeleteCustomPreset: (String) -> Unit = {},
    onDeleteSkin: (String) -> Unit = {},
    onClearWallpaper: () -> Unit = {},
    onOpenPlayer: () -> Unit = {},
    scrollState: ScrollState = rememberScrollState(),
    modifier: Modifier = Modifier
) {
    // Zero-permission Android Photo Picker for custom wallpapers
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        uri?.let { onPickWallpaper(it) }
    }

    var showSavePresetDialog by remember { mutableStateOf(false) }
    var presetNameInput by remember { mutableStateOf("") }

    if (showSavePresetDialog) {
        AlertDialog(
            onDismissRequest = { showSavePresetDialog = false },
            containerColor = currentSkin.windowBg,
            title = {
                Text(
                    text = "SAVE COLOR PRESET",
                    color = currentSkin.titleBarText,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Enter a name to save the current extracted color palette as a reusable preset:",
                        color = currentSkin.buttonText,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace
                    )
                    OutlinedTextField(
                        value = presetNameInput,
                        onValueChange = { presetNameInput = it },
                        placeholder = { Text("e.g. Neon Sunset, Midnight Blue", fontSize = 10.sp) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = currentSkin.accentColor,
                            unfocusedBorderColor = currentSkin.buttonBorder,
                            focusedTextColor = currentSkin.buttonText,
                            unfocusedTextColor = currentSkin.buttonText,
                            cursorColor = currentSkin.accentColor
                        ),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("input_preset_name")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val name = presetNameInput.trim().ifBlank { customWallpaperName ?: "Custom Preset" }
                        onSaveCustomPreset(name)
                        showSavePresetDialog = false
                        presetNameInput = ""
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = currentSkin.accentColor),
                    shape = RoundedCornerShape(3.dp),
                    modifier = Modifier.testTag("btn_confirm_save_preset")
                ) {
                    Text(
                        text = "SAVE PRESET",
                        color = currentSkin.lcdBg,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { showSavePresetDialog = false },
                    shape = RoundedCornerShape(3.dp)
                ) {
                    Text(
                        text = "CANCEL",
                        color = currentSkin.buttonText,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(12.dp)
            .testTag("skins_and_settings_screen"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // ==========================================
        // SECTION 1: CUSTOM WALLPAPER & DYNAMIC COLOR THEME
        // ==========================================
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(4.dp))
                .background(currentSkin.buttonBg)
                .border(1.dp, currentSkin.buttonBorder, RoundedCornerShape(4.dp))
                .padding(12.dp)
                .testTag("card_custom_wallpaper_themer")
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Wallpaper,
                            contentDescription = "Custom Wallpaper",
                            tint = currentSkin.accentColor,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "CUSTOM WALLPAPER & DYNAMIC COLORS",
                            color = currentSkin.titleBarText,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                    if (!customWallpaperPath.isNullOrBlank()) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(2.dp))
                                .background(currentSkin.accentColor.copy(alpha = 0.2f))
                                .border(0.5.dp, currentSkin.accentColor, RoundedCornerShape(2.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "ACTIVE",
                                color = currentSkin.accentColor,
                                fontSize = 8.sp,
                                fontWeight = FontWeight.Black,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }

                Text(
                    text = if (!customWallpaperPath.isNullOrBlank()) {
                        "Active wallpaper: \"${customWallpaperName ?: "Custom Backdrop"}\". UI chassis, buttons, and accents are dynamically matched to the artwork."
                    } else {
                        "Pick any photo from your gallery or choose a retro preset. The player chassis, buttons, and glow automatically adapt to the colors of your wallpaper."
                    },
                    color = currentSkin.buttonText.copy(alpha = 0.85f),
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace,
                    lineHeight = 13.sp
                )

                // Extracted Color Swatches Preview
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "EXTRACTED PALETTE:",
                        color = currentSkin.titleBarText,
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                    ColorSwatchPill(label = "CHASSIS", color = currentSkin.windowBg)
                    ColorSwatchPill(label = "BAR", color = currentSkin.titleBarBg)
                    ColorSwatchPill(label = "ACCENT", color = currentSkin.accentColor)
                    ColorSwatchPill(label = "BUTTON", color = currentSkin.buttonBg)
                }

                // Processing indicator
                if (isProcessingWallpaper) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        LinearProgressIndicator(
                            color = currentSkin.accentColor,
                            trackColor = currentSkin.lcdBg,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                        )
                        Text(
                            text = wallpaperStatusText ?: "Extracting colors...",
                            color = currentSkin.accentColor,
                            fontSize = 9.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }

                // Action buttons: Pick from gallery + Save as preset + Reset
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Pick from Gallery
                    Box(
                        modifier = Modifier
                            .weight(1.2f)
                            .defaultMinSize(minHeight = 44.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(currentSkin.buttonBorder)
                            .clickable {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            }
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                            .testTag("btn_pick_wallpaper_gallery"),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.AddPhotoAlternate,
                                contentDescription = "Pick Photo",
                                tint = currentSkin.buttonText,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "CHOOSE PHOTO",
                                color = currentSkin.buttonText,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }

                    // Save as Preset
                    Box(
                        modifier = Modifier
                            .weight(1.1f)
                            .defaultMinSize(minHeight = 44.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(currentSkin.lcdBg)
                            .border(1.dp, currentSkin.accentColor, RoundedCornerShape(3.dp))
                            .clickable {
                                presetNameInput = customWallpaperName ?: "My Preset"
                                showSavePresetDialog = true
                            }
                            .padding(horizontal = 8.dp, vertical = 8.dp)
                            .testTag("btn_save_colors_as_preset"),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.BookmarkAdd,
                                contentDescription = "Save Preset",
                                tint = currentSkin.accentColor,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "SAVE PRESET",
                                color = currentSkin.accentColor,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }

                    // Reset Wallpaper button (if wallpaper is active)
                    if (!customWallpaperPath.isNullOrBlank()) {
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minHeight = 44.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(currentSkin.lcdBg)
                                .border(1.dp, currentSkin.buttonBorder, RoundedCornerShape(3.dp))
                                .clickable { onClearWallpaper() }
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                                .testTag("btn_reset_wallpaper"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "RESET",
                                color = currentSkin.buttonText,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }

                // Built-in Retro Wallpaper Presets row
                if (wallpaperPresets.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "RETRO WALLPAPER PRESETS:",
                            color = currentSkin.titleBarText,
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            wallpaperPresets.forEach { preset ->
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(preset.primaryColor)
                                        .border(1.dp, preset.accentColor.copy(alpha = 0.7f), RoundedCornerShape(3.dp))
                                        .clickable { onSelectPresetWallpaper(preset.id) }
                                        .padding(horizontal = 8.dp, vertical = 6.dp)
                                        .testTag("preset_wallpaper_${preset.id}")
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(
                                            modifier = Modifier
                                                .size(8.dp)
                                                .clip(CircleShape)
                                                .background(preset.accentColor)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = preset.name.uppercase(),
                                            color = Color.White,
                                            fontSize = 8.sp,
                                            fontWeight = FontWeight.Bold,
                                            fontFamily = FontFamily.Monospace
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // ==========================================
        // SECTION 2: MY SAVED COLOR PRESETS
        // ==========================================
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(4.dp))
                .background(currentSkin.buttonBg)
                .border(1.dp, currentSkin.buttonBorder, RoundedCornerShape(4.dp))
                .padding(12.dp)
                .testTag("card_my_color_presets")
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.ColorLens,
                            contentDescription = "My Presets",
                            tint = currentSkin.accentColor,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "MY COLOR PRESETS (${customColorPresets.size})",
                            color = currentSkin.titleBarText,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }

                if (customColorPresets.isEmpty()) {
                    Text(
                        text = "No custom presets saved yet. Choose a wallpaper above and tap 'SAVE PRESET' to save your customized color schemes!",
                        color = currentSkin.buttonText.copy(alpha = 0.7f),
                        fontSize = 9.sp,
                        fontFamily = FontFamily.Monospace,
                        lineHeight = 13.sp
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        customColorPresets.forEach { preset ->
                            val isSelected = currentSkin.id == preset.id
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(if (isSelected) currentSkin.accentColor.copy(alpha = 0.2f) else currentSkin.windowBg)
                                    .border(
                                        width = if (isSelected) 1.5.dp else 1.dp,
                                        color = if (isSelected) currentSkin.accentColor else currentSkin.buttonBorder,
                                        shape = RoundedCornerShape(3.dp)
                                    )
                                    .clickable { onSelectSkin(preset) }
                                    .padding(8.dp)
                                    .testTag("item_custom_preset_${preset.id}")
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = preset.name,
                                            color = if (isSelected) currentSkin.accentColor else currentSkin.buttonText,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            fontFamily = FontFamily.Monospace
                                        )
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            MiniColorDot(preset.windowBg)
                                            MiniColorDot(preset.titleBarBg)
                                            MiniColorDot(preset.accentColor)
                                            MiniColorDot(preset.buttonBg)
                                        }
                                    }

                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        if (isSelected) {
                                            Text(
                                                text = "ACTIVE",
                                                color = currentSkin.accentColor,
                                                fontSize = 8.sp,
                                                fontWeight = FontWeight.Black,
                                                fontFamily = FontFamily.Monospace
                                            )
                                        }

                                        // Delete preset button
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(2.dp))
                                                .background(Color(0xFF38141E))
                                                .border(0.5.dp, Color(0xFFEF4444), RoundedCornerShape(2.dp))
                                                .clickable { onDeleteCustomPreset(preset.id) }
                                                .padding(horizontal = 6.dp, vertical = 3.dp)
                                                .testTag("btn_delete_preset_${preset.id}")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Delete,
                                                contentDescription = "Delete Preset",
                                                tint = Color(0xFFEF4444),
                                                modifier = Modifier.size(12.dp)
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

        // ==========================================
        // SECTION 3: INTERFACE TRANSPARENCY CONTROLS
        // ==========================================
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(4.dp))
                .background(currentSkin.buttonBg)
                .border(1.dp, currentSkin.buttonBorder, RoundedCornerShape(4.dp))
                .padding(12.dp)
                .testTag("card_interface_transparency")
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Opacity,
                            contentDescription = "Interface Transparency",
                            tint = currentSkin.accentColor,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "INTERFACE TRANSPARENCY",
                            color = currentSkin.titleBarText,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(2.dp))
                            .background(currentSkin.accentColor.copy(alpha = 0.2f))
                            .border(0.5.dp, currentSkin.accentColor, RoundedCornerShape(2.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "${(uiOpacity * 100).toInt()}% OPACITY",
                            color = currentSkin.accentColor,
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Black,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }

                Text(
                    text = "Controls player window and panel translucency so custom wallpapers show through. Classic Audio Nexus LCD readout remains solid black for maximum contrast.",
                    color = currentSkin.buttonText.copy(alpha = 0.85f),
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace,
                    lineHeight = 13.sp
                )

                // Slider control
                Slider(
                    value = uiOpacity,
                    onValueChange = onUiOpacityChange,
                    valueRange = 0.20f..1.0f,
                    colors = SliderDefaults.colors(
                        thumbColor = currentSkin.accentColor,
                        activeTrackColor = currentSkin.accentColor,
                        inactiveTrackColor = currentSkin.lcdBg
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("slider_ui_opacity")
                )

                // Quick preset buttons (Translucent 40%, Balanced 70%, Solid 100%)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val presets = listOf(
                        Pair("TRANSLUCENT 40%", 0.40f),
                        Pair("BALANCED 70%", 0.70f),
                        Pair("SOLID 100%", 1.00f)
                    )
                    presets.forEach { (label, value) ->
                        val isSelected = kotlin.math.abs(uiOpacity - value) < 0.05f
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 36.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(if (isSelected) currentSkin.accentColor.copy(alpha = 0.25f) else currentSkin.lcdBg)
                                .border(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = if (isSelected) currentSkin.accentColor else currentSkin.buttonBorder,
                                    shape = RoundedCornerShape(3.dp)
                                )
                                .clickable { onUiOpacityChange(value) }
                                .padding(vertical = 8.dp, horizontal = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                color = if (isSelected) currentSkin.accentColor else currentSkin.buttonText,
                                fontSize = 8.sp,
                                fontWeight = if (isSelected) FontWeight.Black else FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }

        // ==========================================
        // SECTION 4: BUILT-IN RETRO SKINS (OFFLINE)
        // ==========================================
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Palette,
                    contentDescription = "Installed Colors",
                    tint = currentSkin.accentColor,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "BUILT-IN RETRO SKINS (${installedSkins.size})",
                    color = currentSkin.titleBarText,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
            }
            Text(
                text = "ACTIVE: ${currentSkin.name.uppercase()}",
                color = currentSkin.accentColor,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )
        }

        // Built-in skin cards
        installedSkins.forEach { skin ->
            val isCurrent = currentSkin.id == skin.id
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(3.dp))
                    .background(if (isCurrent) currentSkin.accentColor.copy(alpha = 0.15f) else currentSkin.windowBg)
                    .border(
                        width = if (isCurrent) 1.5.dp else 1.dp,
                        color = if (isCurrent) currentSkin.accentColor else currentSkin.buttonBorder,
                        shape = RoundedCornerShape(3.dp)
                    )
                    .clickable { onSelectSkin(skin) }
                    .padding(10.dp)
                    .testTag("skin_item_${skin.id}")
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = skin.name,
                                color = if (isCurrent) currentSkin.accentColor else currentSkin.titleBarText,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                            if (isCurrent) {
                                Spacer(modifier = Modifier.width(6.dp))
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = "Active",
                                    tint = currentSkin.accentColor,
                                    modifier = Modifier.size(12.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = skin.description,
                            color = currentSkin.buttonText.copy(alpha = 0.7f),
                            fontSize = 8.sp,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 2
                        )
                    }

                    // Color swatches indicator and delete button
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            MiniColorDot(skin.windowBg)
                            MiniColorDot(skin.titleBarBg)
                            MiniColorDot(skin.accentColor)
                            MiniColorDot(skin.buttonBg)
                        }

                        // Delete retro skin button
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(2.dp))
                                .background(Color(0xFF38141E))
                                .border(0.5.dp, Color(0xFFEF4444), RoundedCornerShape(2.dp))
                                .clickable { onDeleteSkin(skin.id) }
                                .padding(horizontal = 6.dp, vertical = 3.dp)
                                .testTag("btn_delete_skin_${skin.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = "Delete Skin ${skin.name}",
                                tint = Color(0xFFEF4444),
                                modifier = Modifier.size(12.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ColorSwatchPill(label: String, color: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(2.dp))
            .background(Color.Black.copy(alpha = 0.3f))
            .padding(horizontal = 4.dp, vertical = 2.dp)
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(modifier = Modifier.width(3.dp))
        Text(
            text = label,
            color = Color(0xFFCBD5E1),
            fontSize = 7.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace
        )
    }
}

@Composable
private fun MiniColorDot(color: Color) {
    Box(
        modifier = Modifier
            .size(10.dp)
            .clip(CircleShape)
            .background(color)
            .border(0.5.dp, Color.White.copy(alpha = 0.4f), CircleShape)
    )
}
