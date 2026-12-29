package com.example.ui.screens

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.PathEffect
import com.example.audio.DynamicEqVisualizerSnapshot
import com.example.audio.DynamicsProcessingBallisticsEngine
import kotlinx.coroutines.flow.StateFlow
import com.example.model.EqualizerState
import com.example.model.SkinTheme
import com.example.model.VisualizerType
import com.example.util.DacCapabilityInfo
import com.example.util.NativeBitDepthMode
import com.example.util.SampleRateMode
import java.util.Locale

@Composable
fun EqualizerScreen(
    equalizerState: EqualizerState,
    skin: SkinTheme,
    onBandChange: (Int, Float) -> Unit,
    onPreampChange: (Float) -> Unit,
    onPresetSelect: (String) -> Unit,
    onBassBoostChange: (Int) -> Unit,
    onVirtualizerChange: (Int) -> Unit,
    onToggleEnabled: () -> Unit,
    onResetFlat: () -> Unit,
    dynamicEqSnapshot: DynamicEqVisualizerSnapshot = DynamicsProcessingBallisticsEngine.idleSnapshot(equalizerState),
    dynamicEqSnapshotFlow: StateFlow<DynamicEqVisualizerSnapshot>? = null,
    visualizerType: VisualizerType = VisualizerType.SPECTRUM_BARS,
    onVisualizerTypeChange: (VisualizerType) -> Unit = {},
    isBitPerfect: Boolean = true,
    is32BitFloat: Boolean = true,
    audioOutputInfo: String = "Bit-Perfect Mode • Direct DAC",
    dacCapabilities: DacCapabilityInfo = DacCapabilityInfo(),
    nativeBitDepthMode: NativeBitDepthMode = NativeBitDepthMode.AUTO,
    onSelectNativeBitDepthMode: (NativeBitDepthMode) -> Unit = {},
    sampleRateMode: SampleRateMode = SampleRateMode.AUTO,
    onSelectSampleRateMode: (SampleRateMode) -> Unit = {},
    onRefreshDacCapabilities: () -> Unit = {},
    onToggleBitPerfect: () -> Unit = {},
    onToggle32BitFloat: () -> Unit = {},
    isPauseOnCallEnabled: Boolean = true,
    phoneCallStateDescription: String = "Phone Reader: Ready",
    onTogglePauseOnCall: () -> Unit = {},
    isAutoSyncMusicEnabled: Boolean = true,
    onToggleAutoSyncMusic: () -> Unit = {},
    scrollState: ScrollState = rememberScrollState(),
    modifier: Modifier = Modifier
) {
    var presetsMenuOpen by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(scrollState)
            .padding(12.dp)
            .testTag("equalizer_screen"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Equalizer Header & Presets Bar
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(3.dp))
                .background(skin.windowBg)
                .border(1.dp, skin.buttonBorder, RoundedCornerShape(3.dp))
                .padding(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // EQ On/Off Toggle
                Box(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp, minWidth = 48.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(if (equalizerState.isEnabled) skin.accentColor else skin.buttonBg)
                        .border(1.dp, skin.buttonBorder, RoundedCornerShape(3.dp))
                        .clickable { onToggleEnabled() }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .testTag("eq_toggle_enabled"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (equalizerState.isEnabled) "EQ: ON" else "EQ: OFF",
                        color = if (equalizerState.isEnabled) skin.lcdBg else skin.buttonText,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Black,
                        fontFamily = FontFamily.Monospace
                    )
                }

                // Presets Dropdown
                Box {
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(skin.buttonBg)
                            .border(1.dp, skin.buttonBorder, RoundedCornerShape(3.dp))
                            .clickable { presetsMenuOpen = true }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                            .testTag("eq_presets_dropdown"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "PRESET: ${equalizerState.activePreset} ▼",
                            color = skin.accentColor,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    }

                    DropdownMenu(
                        expanded = presetsMenuOpen,
                        onDismissRequest = { presetsMenuOpen = false }
                    ) {
                        EqualizerState.PRESETS.keys.forEach { presetName ->
                            DropdownMenuItem(
                                text = { Text(presetName) },
                                onClick = {
                                    presetsMenuOpen = false
                                    onPresetSelect(presetName)
                                }
                            )
                        }
                    }
                }

                // Reset Button
                Box(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(skin.buttonBg)
                        .border(1.dp, skin.buttonBorder, RoundedCornerShape(3.dp))
                        .clickable { onResetFlat() }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .testTag("eq_reset_flat"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "FLAT",
                        color = skin.buttonText,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }

        // 10-Band EQ Curve & Live Song/Stream Spectrum Visualizer
        TenBandEqVisualizerCard(
            equalizerState = equalizerState,
            fallbackSnapshot = dynamicEqSnapshot,
            snapshotFlow = dynamicEqSnapshotFlow,
            isBitPerfect = isBitPerfect,
            skin = skin
        )

        // Preamp Slider
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(3.dp))
                .background(skin.windowBg.copy(alpha = 0.7f))
                .border(1.dp, skin.buttonBorder.copy(alpha = 0.5f), RoundedCornerShape(3.dp))
                .padding(8.dp)
        ) {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "PREAMP GAIN",
                        color = skin.titleBarText,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                    Text(
                        text = String.format(Locale.US, "%+.1f dB", equalizerState.preampDb),
                        color = skin.lcdTextPrimary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }
                Slider(
                    value = equalizerState.preampDb,
                    onValueChange = onPreampChange,
                    valueRange = -12.0f..12.0f,
                    colors = SliderDefaults.colors(
                        thumbColor = skin.sliderThumbColor,
                        activeTrackColor = skin.accentColor,
                        inactiveTrackColor = skin.sliderTrackColor
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(28.dp)
                        .testTag("preamp_slider")
                )
            }
        }

        // 10-Band Graphic Equalizer Sliders
        Text(
            text = "10-BAND GRAPHIC EQUALIZER",
            color = skin.titleBarText,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace
        )

        EqualizerState.FREQUENCY_LABELS.forEachIndexed { index, label ->
            val gain = equalizerState.bands.getOrElse(index) { 0f }
            BandSliderRow(
                index = index,
                frequency = label,
                gainDb = gain,
                skin = skin,
                onGainChange = { newGain -> onBandChange(index, newGain) }
            )
        }

        // DSP Enhancers: Bass Boost & 3D Virtualizer
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Bass Boost
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(3.dp))
                    .background(skin.windowBg.copy(alpha = 0.7f))
                    .border(1.dp, skin.buttonBorder.copy(alpha = 0.5f), RoundedCornerShape(3.dp))
                    .padding(8.dp)
            ) {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "BASS BOOST",
                            color = skin.titleBarText,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                        Text(
                            text = "${equalizerState.bassBoostStrength}%",
                            color = skin.lcdTextPrimary,
                            fontSize = 9.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                    Slider(
                        value = equalizerState.bassBoostStrength.toFloat(),
                        onValueChange = { onBassBoostChange(it.toInt()) },
                        valueRange = 0f..100f,
                        colors = SliderDefaults.colors(
                            thumbColor = skin.sliderThumbColor,
                            activeTrackColor = skin.accentColor,
                            inactiveTrackColor = skin.sliderTrackColor
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(26.dp)
                            .testTag("bass_boost_slider")
                    )
                }
            }

            // Virtualizer Spatializer
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(3.dp))
                    .background(skin.windowBg.copy(alpha = 0.7f))
                    .border(1.dp, skin.buttonBorder.copy(alpha = 0.5f), RoundedCornerShape(3.dp))
                    .padding(8.dp)
            ) {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "3D SPATIALIZER",
                            color = skin.titleBarText,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                        Text(
                            text = "${equalizerState.virtualizerStrength}%",
                            color = skin.lcdTextPrimary,
                            fontSize = 9.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                    Slider(
                        value = equalizerState.virtualizerStrength.toFloat(),
                        onValueChange = { onVirtualizerChange(it.toInt()) },
                        valueRange = 0f..100f,
                        colors = SliderDefaults.colors(
                            thumbColor = skin.sliderThumbColor,
                            activeTrackColor = skin.accentColor,
                            inactiveTrackColor = skin.sliderTrackColor
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(26.dp)
                            .testTag("virtualizer_slider")
                    )
                }
            }
        }

        // Audio Visualizer Rendering Engine
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(3.dp))
                .background(skin.windowBg)
                .border(1.dp, skin.buttonBorder, RoundedCornerShape(3.dp))
                .padding(10.dp)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "AUDIO VISUALIZER RENDERING ENGINE",
                    color = skin.titleBarText,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        Pair("SPECTRUM BARS", VisualizerType.SPECTRUM_BARS),
                        Pair("OSCILLOSCOPE", VisualizerType.OSCILLOSCOPE),
                        Pair("FIRE PEAKS", VisualizerType.FIRE_PEAKS)
                    ).forEach { (label, type) ->
                        val isCurr = visualizerType == type
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 44.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(if (isCurr) skin.accentColor else skin.buttonBg)
                                .border(1.dp, skin.buttonBorder, RoundedCornerShape(3.dp))
                                .clickable { onVisualizerTypeChange(type) }
                                .padding(vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                color = if (isCurr) skin.lcdBg else skin.buttonText,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }
            }
        }

        // Audiophile Bit-Perfect, Internal Phone DAC Inspector & Native 24/32-Bit Engine
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(3.dp))
                .background(skin.windowBg)
                .border(1.dp, skin.buttonBorder, RoundedCornerShape(3.dp))
                .padding(10.dp)
                .testTag("audiophile_engine_card")
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "NATIVE 16/24/32-BIT DAC & BIT-PERFECT ENGINE",
                        color = skin.titleBarText,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(2.dp))
                            .background(skin.accentColor.copy(alpha = 0.2f))
                            .border(0.5.dp, skin.accentColor, RoundedCornerShape(2.dp))
                            .padding(horizontal = 4.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = if (isBitPerfect) "DAC DIRECT" else "DSP MIXED",
                            color = skin.accentColor,
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }

                // Internal Phone DAC Hardware Inspector Readout
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(3.dp))
                        .background(skin.lcdBg.copy(alpha = 0.72f))
                        .border(1.dp, skin.accentColor.copy(alpha = 0.4f), RoundedCornerShape(3.dp))
                        .padding(8.dp)
                        .testTag("dac_hardware_inspector_card")
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "PHONE & OUTPUT DAC HARDWARE",
                                color = skin.accentColor,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                            Box(
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 32.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(skin.buttonBg)
                                    .border(0.5.dp, skin.accentColor, RoundedCornerShape(2.dp))
                                    .clickable { onRefreshDacCapabilities() }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                                    .testTag("refresh_dac_button"),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "SCAN DAC",
                                    color = skin.accentColor,
                                    fontSize = 8.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }

                        Text(
                            text = "ACTIVE OUTPUT: ${dacCapabilities.activeOutputTypeLabel} (${dacCapabilities.activeOutputName})",
                            color = skin.lcdTextPrimary,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "INTERNAL DAC: ${dacCapabilities.internalDacName}",
                            color = skin.lcdTextSecondary.copy(alpha = 0.85f),
                            fontSize = 8.sp,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "SUPPORTED: ${dacCapabilities.bitDepthsSummary} • RATES: ${dacCapabilities.sampleRatesSummary}",
                            color = skin.lcdTimeColor,
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }

                // Native Bit-Depth Resolution Menu Options (24-bit and 32-bit greyed out if unavailable on DAC)
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "NATIVE DAC RESOLUTION TARGET",
                        color = skin.titleBarText,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        NativeBitDepthOptionTile(
                            title = "AUTO NATIVE",
                            isSelected = nativeBitDepthMode == NativeBitDepthMode.AUTO,
                            isSupported = true,
                            skin = skin,
                            testTagName = "native_bit_depth_auto",
                            onClick = { onSelectNativeBitDepthMode(NativeBitDepthMode.AUTO) },
                            modifier = Modifier.weight(1f)
                        )
                        NativeBitDepthOptionTile(
                            title = "16-BIT NATIVE",
                            isSelected = nativeBitDepthMode == NativeBitDepthMode.PCM_16,
                            isSupported = dacCapabilities.supports16Bit,
                            skin = skin,
                            testTagName = "native_bit_depth_16bit",
                            onClick = { onSelectNativeBitDepthMode(NativeBitDepthMode.PCM_16) },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        NativeBitDepthOptionTile(
                            title = "24-BIT NATIVE",
                            isSelected = nativeBitDepthMode == NativeBitDepthMode.PCM_24,
                            isSupported = dacCapabilities.supports24BitNative,
                            skin = skin,
                            testTagName = "native_bit_depth_24bit",
                            onClick = { onSelectNativeBitDepthMode(NativeBitDepthMode.PCM_24) },
                            modifier = Modifier.weight(1f)
                        )
                        NativeBitDepthOptionTile(
                            title = "32-BIT NATIVE",
                            isSelected = nativeBitDepthMode == NativeBitDepthMode.PCM_32,
                            isSupported = dacCapabilities.supports32BitNative,
                            skin = skin,
                            testTagName = "native_bit_depth_32bit",
                            onClick = { onSelectNativeBitDepthMode(NativeBitDepthMode.PCM_32) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // Sample Rate Converter (Downsample unsupported hi-res rates or Upsample to Hi-Res DAC)
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "SAMPLE RATE CONVERTER",
                        color = skin.titleBarText,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        NativeBitDepthOptionTile(
                            title = "AUTO RATE",
                            isSelected = sampleRateMode == SampleRateMode.AUTO,
                            isSupported = true,
                            skin = skin,
                            testTagName = "sample_rate_mode_auto",
                            onClick = { onSelectSampleRateMode(SampleRateMode.AUTO) },
                            modifier = Modifier.weight(1f)
                        )
                        NativeBitDepthOptionTile(
                            title = "DAC MAX",
                            isSelected = sampleRateMode == SampleRateMode.MATCH_DAC_MAX,
                            isSupported = true,
                            skin = skin,
                            testTagName = "sample_rate_mode_dac_max",
                            onClick = { onSelectSampleRateMode(SampleRateMode.MATCH_DAC_MAX) },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        NativeBitDepthOptionTile(
                            title = "44.1 kHz",
                            isSelected = sampleRateMode == SampleRateMode.HZ_44100,
                            isSupported = SampleRateMode.HZ_44100.isSupportedOnDac(dacCapabilities),
                            skin = skin,
                            testTagName = "sample_rate_mode_44100",
                            onClick = { onSelectSampleRateMode(SampleRateMode.HZ_44100) },
                            modifier = Modifier.weight(1f)
                        )
                        NativeBitDepthOptionTile(
                            title = "48 kHz",
                            isSelected = sampleRateMode == SampleRateMode.HZ_48000,
                            isSupported = SampleRateMode.HZ_48000.isSupportedOnDac(dacCapabilities),
                            skin = skin,
                            testTagName = "sample_rate_mode_48000",
                            onClick = { onSelectSampleRateMode(SampleRateMode.HZ_48000) },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val s88 = SampleRateMode.HZ_88200.isSupportedOnDac(dacCapabilities)
                        val s96 = SampleRateMode.HZ_96000.isSupportedOnDac(dacCapabilities)
                        NativeBitDepthOptionTile(
                            title = "88.2 kHz",
                            isSelected = sampleRateMode == SampleRateMode.HZ_88200,
                            isSupported = s88,
                            skin = skin,
                            testTagName = "sample_rate_mode_88200",
                            onClick = { onSelectSampleRateMode(SampleRateMode.HZ_88200) },
                            modifier = Modifier.weight(1f)
                        )
                        NativeBitDepthOptionTile(
                            title = "96 kHz",
                            isSelected = sampleRateMode == SampleRateMode.HZ_96000,
                            isSupported = s96,
                            skin = skin,
                            testTagName = "sample_rate_mode_96000",
                            onClick = { onSelectSampleRateMode(SampleRateMode.HZ_96000) },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val s176 = SampleRateMode.HZ_176400.isSupportedOnDac(dacCapabilities)
                        val s192 = SampleRateMode.HZ_192000.isSupportedOnDac(dacCapabilities)
                        NativeBitDepthOptionTile(
                            title = "176.4 kHz",
                            isSelected = sampleRateMode == SampleRateMode.HZ_176400,
                            isSupported = s176,
                            skin = skin,
                            testTagName = "sample_rate_mode_176400",
                            onClick = { onSelectSampleRateMode(SampleRateMode.HZ_176400) },
                            modifier = Modifier.weight(1f)
                        )
                        NativeBitDepthOptionTile(
                            title = "192 kHz",
                            isSelected = sampleRateMode == SampleRateMode.HZ_192000,
                            isSupported = s192,
                            skin = skin,
                            testTagName = "sample_rate_mode_192000",
                            onClick = { onSelectSampleRateMode(SampleRateMode.HZ_192000) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // Bit-Perfect Toggle Row
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(3.dp))
                        .background(Color.Black.copy(alpha = 0.25f))
                        .border(1.dp, skin.buttonBorder.copy(alpha = 0.5f), RoundedCornerShape(3.dp))
                        .padding(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Bit-Perfect Mode (Direct DAC)",
                                color = skin.titleBarText,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "Bypasses Android mixer & EQ coloration. Delivers pure native PCM/Float bits to internal or USB DAC at exact file sample rate.",
                                color = skin.lcdTextSecondary.copy(alpha = 0.8f),
                                fontSize = 8.sp,
                                fontFamily = FontFamily.Monospace,
                                lineHeight = 11.sp
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp, minWidth = 72.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(if (isBitPerfect) skin.accentColor else skin.buttonBg)
                                .border(1.dp, skin.buttonBorder, RoundedCornerShape(3.dp))
                                .clickable { onToggleBitPerfect() }
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                                .testTag("toggle_bit_perfect_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (isBitPerfect) "ACTIVE" else "OFF",
                                color = if (isBitPerfect) skin.lcdBg else skin.buttonText,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Black,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }

                // 32-Bit Float Engine Toggle Row (greyed out when 32-bit native DAC support is unavailable)
                val floatOptionAvailable = dacCapabilities.supports32BitNative
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .alpha(if (floatOptionAvailable) 1.0f else 0.45f)
                        .clip(RoundedCornerShape(3.dp))
                        .background(if (floatOptionAvailable) Color.Black.copy(alpha = 0.25f) else Color(0xFF1F2429))
                        .border(
                            1.dp,
                            if (floatOptionAvailable) skin.buttonBorder.copy(alpha = 0.5f) else Color(0xFF4B5563),
                            RoundedCornerShape(3.dp)
                        )
                        .padding(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "32-Bit Float Audio Engine",
                                color = if (floatOptionAvailable) skin.titleBarText else Color(0xFF9CA3AF),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = if (floatOptionAvailable) {
                                    "Uses ENCODING_PCM_FLOAT with 32-bit IEEE-754 precision. Eliminates inter-sample clipping and supports native 32-bit float audio."
                                } else {
                                    "Disabled: Active DAC (${dacCapabilities.activeOutputName}) does not report native 32-bit PCM/Float support."
                                },
                                color = if (floatOptionAvailable) skin.lcdTextSecondary.copy(alpha = 0.8f) else Color(0xFF9CA3AF),
                                fontSize = 8.sp,
                                fontFamily = FontFamily.Monospace,
                                lineHeight = 11.sp
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp, minWidth = 72.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(
                                    when {
                                        !floatOptionAvailable -> Color(0xFF2D333B)
                                        is32BitFloat -> skin.accentColor
                                        else -> skin.buttonBg
                                    }
                                )
                                .border(
                                    1.dp,
                                    if (floatOptionAvailable) skin.buttonBorder else Color(0xFF4B5563),
                                    RoundedCornerShape(3.dp)
                                )
                                .clickable(enabled = floatOptionAvailable) { onToggle32BitFloat() }
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                                .testTag("toggle_32bit_float_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = when {
                                    !floatOptionAvailable -> "UNAVAIL"
                                    is32BitFloat -> "32b FLOAT"
                                    else -> "NATIVE PCM"
                                },
                                color = when {
                                    !floatOptionAvailable -> Color(0xFF9CA3AF)
                                    is32BitFloat -> skin.lcdBg
                                    else -> skin.buttonText
                                },
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Black,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }
            }
        }

        // Phone Call State Reader & Auto-Pause
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(3.dp))
                .background(skin.windowBg)
                .border(1.dp, skin.buttonBorder, RoundedCornerShape(3.dp))
                .padding(10.dp)
                .testTag("phone_call_reader_card")
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "PHONE CALL STATE READER & AUTO-PAUSE",
                        color = skin.titleBarText,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(2.dp))
                            .background(if (isPauseOnCallEnabled) skin.accentColor.copy(alpha = 0.2f) else Color.Gray.copy(alpha = 0.2f))
                            .border(0.5.dp, if (isPauseOnCallEnabled) skin.accentColor else Color.Gray, RoundedCornerShape(2.dp))
                            .padding(horizontal = 4.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = if (isPauseOnCallEnabled) "AUTO-PAUSE ON" else "OFF",
                            color = if (isPauseOnCallEnabled) skin.accentColor else skin.buttonText,
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }

                // Phone Call Pause Toggle Row
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(3.dp))
                        .background(Color.Black.copy(alpha = 0.25f))
                        .border(1.dp, skin.buttonBorder.copy(alpha = 0.5f), RoundedCornerShape(3.dp))
                        .padding(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Pause on Incoming & Active Phone Calls",
                                color = skin.titleBarText,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "Zero permissions required. Uses system Audio Focus to automatically pause playback the instant a call rings or connects, and resumes the exact song position when you hang up.",
                                color = skin.lcdTextSecondary.copy(alpha = 0.8f),
                                fontSize = 8.sp,
                                fontFamily = FontFamily.Monospace,
                                lineHeight = 11.sp
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp, minWidth = 72.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(if (isPauseOnCallEnabled) skin.accentColor else skin.buttonBg)
                                .border(1.dp, skin.buttonBorder, RoundedCornerShape(3.dp))
                                .clickable { onTogglePauseOnCall() }
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                                .testTag("toggle_pause_on_call_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (isPauseOnCallEnabled) "ENABLED" else "DISABLED",
                                color = if (isPauseOnCallEnabled) skin.lcdBg else skin.buttonText,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Black,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }
            }
        }

        // Automatic Music Library Sync Card
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(4.dp))
                .background(skin.windowBg)
                .border(1.dp, skin.buttonBorder, RoundedCornerShape(4.dp))
                .padding(10.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "AUTOMATIC MUSIC SYNC (AUTO-ADD NEW TRACKS)",
                        color = skin.titleBarText,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(2.dp))
                            .background(if (isAutoSyncMusicEnabled) skin.accentColor.copy(alpha = 0.2f) else Color.Gray.copy(alpha = 0.2f))
                            .border(0.5.dp, if (isAutoSyncMusicEnabled) skin.accentColor else Color.Gray, RoundedCornerShape(2.dp))
                            .padding(horizontal = 4.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = if (isAutoSyncMusicEnabled) "AUTO-SYNC ON" else "OFF",
                            color = if (isAutoSyncMusicEnabled) skin.accentColor else skin.buttonText,
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }

                // Toggle Row
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(3.dp))
                        .background(Color.Black.copy(alpha = 0.25f))
                        .border(1.dp, skin.buttonBorder.copy(alpha = 0.5f), RoundedCornerShape(3.dp))
                        .padding(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Auto-Add Newly Downloaded & Stored Songs",
                                color = skin.titleBarText,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "Monitors device media storage in real-time. Automatically queries and adds new music files without needing to rescan your entire library again, strictly filtering out duplicate entries.",
                                color = skin.lcdTextSecondary.copy(alpha = 0.8f),
                                fontSize = 8.sp,
                                fontFamily = FontFamily.Monospace,
                                lineHeight = 11.sp
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp, minWidth = 72.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(if (isAutoSyncMusicEnabled) skin.accentColor else skin.buttonBg)
                                .border(1.dp, skin.buttonBorder, RoundedCornerShape(3.dp))
                                .clickable { onToggleAutoSyncMusic() }
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                                .testTag("toggle_auto_sync_music_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (isAutoSyncMusicEnabled) "ENABLED" else "DISABLED",
                                color = if (isAutoSyncMusicEnabled) skin.lcdBg else skin.buttonText,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Black,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BandSliderRow(
    index: Int,
    frequency: String,
    gainDb: Float,
    skin: SkinTheme,
    onGainChange: (Float) -> Unit
) {
    var localGain by remember(gainDb) { mutableFloatStateOf(gainDb) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(30.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = frequency,
            color = skin.buttonText,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.width(60.dp)
        )

        Slider(
            value = localGain,
            onValueChange = {
                localGain = it
                onGainChange(it)
            },
            valueRange = -12.0f..12.0f,
            colors = SliderDefaults.colors(
                thumbColor = skin.sliderThumbColor,
                activeTrackColor = skin.accentColor,
                inactiveTrackColor = skin.sliderTrackColor
            ),
            modifier = Modifier
                .weight(1f)
                .testTag("eq_band_slider_$index")
        )

        Text(
            text = String.format(Locale.US, "%+4.1fdB", localGain),
            color = skin.lcdTextPrimary,
            fontSize = 9.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.width(55.dp)
        )
    }
}

@Composable
private fun NativeBitDepthOptionTile(
    title: String,
    isSelected: Boolean,
    isSupported: Boolean,
    skin: SkinTheme,
    testTagName: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bgColor = when {
        !isSupported -> Color(0xFF1F2429)
        isSelected -> skin.accentColor
        else -> skin.buttonBg
    }
    val borderColor = when {
        !isSupported -> Color(0xFF4B5563)
        isSelected -> skin.accentColor
        else -> skin.buttonBorder
    }
    val titleColor = when {
        !isSupported -> Color(0xFF9CA3AF)
        isSelected -> skin.lcdBg
        else -> skin.buttonText
    }

    Box(
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .alpha(if (isSupported) 1.0f else 0.45f)
            .clip(RoundedCornerShape(3.dp))
            .background(bgColor)
            .border(1.dp, borderColor, RoundedCornerShape(3.dp))
            .clickable(enabled = isSupported) { onClick() }
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .testTag(testTagName),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = title,
            color = titleColor,
            fontSize = 10.sp,
            fontWeight = FontWeight.Black,
            fontFamily = FontFamily.Monospace,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun TenBandEqVisualizerCard(
    equalizerState: EqualizerState,
    fallbackSnapshot: DynamicEqVisualizerSnapshot,
    snapshotFlow: StateFlow<DynamicEqVisualizerSnapshot>?,
    isBitPerfect: Boolean,
    skin: SkinTheme
) {
    val snapshot by if (snapshotFlow != null) {
        snapshotFlow.collectAsState()
    } else {
        remember(fallbackSnapshot) { mutableStateOf(fallbackSnapshot) }
    }

    val statusBadge = when {
        isBitPerfect -> "BIT-PERFECT BYPASS"
        equalizerState.isEnabled -> "10-BAND EQ ACTIVE"
        else -> "EQ OFF (MONITOR)"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(4.dp))
            .background(skin.lcdBg)
            .border(1.dp, skin.buttonBorder, RoundedCornerShape(4.dp))
            .padding(8.dp)
            .testTag("eq_10band_visualizer"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "10-BAND EQ • ${snapshot.signalSourceLabel}",
                color = skin.accentColor,
                fontSize = 9.sp,
                fontWeight = FontWeight.Black,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(2.dp))
                    .background(
                        if (equalizerState.isEnabled && !isBitPerfect) {
                            skin.accentColor.copy(alpha = 0.22f)
                        } else {
                            Color(0xFF1F2937)
                        }
                    )
                    .border(
                        0.5.dp,
                        if (equalizerState.isEnabled && !isBitPerfect) skin.accentColor else Color(0xFF4B5563),
                        RoundedCornerShape(2.dp)
                    )
                    .padding(horizontal = 5.dp, vertical = 2.dp)
            ) {
                Text(
                    text = statusBadge,
                    color = if (equalizerState.isEnabled && !isBitPerfect) skin.accentColor else skin.lcdTextSecondary,
                    fontSize = 8.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
            }
        }

        // 10-Band EQ Curve + Live Song/Stream Spectrum Canvas
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(92.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(Color(0xFF070C12))
                .border(1.dp, Color(0xFF192430), RoundedCornerShape(3.dp))
                .padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val midY = size.height / 2f
                val maxSwingY = size.height * 0.42f

                // 0 dB center line
                drawLine(
                    color = Color(0xFF283848),
                    start = Offset(0f, midY),
                    end = Offset(size.width, midY),
                    strokeWidth = 1.dp.toPx()
                )
                // +6 dB / -6 dB guidelines
                val dashed = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
                drawLine(
                    color = Color(0xFF172330),
                    start = Offset(0f, midY - maxSwingY * 0.5f),
                    end = Offset(size.width, midY - maxSwingY * 0.5f),
                    strokeWidth = 0.8.dp.toPx(),
                    pathEffect = dashed
                )
                drawLine(
                    color = Color(0xFF172330),
                    start = Offset(0f, midY + maxSwingY * 0.5f),
                    end = Offset(size.width, midY + maxSwingY * 0.5f),
                    strokeWidth = 0.8.dp.toPx(),
                    pathEffect = dashed
                )

                val bands10 = snapshot.bands
                val colCount = bands10.size.coerceAtLeast(1)
                val colWidth = size.width / colCount
                val eqPoints = ArrayList<Offset>(colCount)

                for (i in 0 until colCount) {
                    val b = bands10[i]
                    val centerX = i * colWidth + colWidth / 2f
                    val barWidth = (colWidth * 0.58f).coerceAtLeast(8f)
                    val barLeft = centerX - barWidth / 2f

                    // Live song or stream spectrum column across each of the 10 EQ bands
                    val energyHeight = (b.liveEnergy.coerceIn(0.03f, 1f)) * (size.height * 0.82f)
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                skin.visualizerColorPeak.copy(alpha = 0.48f),
                                skin.visualizerColorStart.copy(alpha = 0.16f)
                            ),
                            startY = size.height - energyHeight,
                            endY = size.height
                        ),
                        topLeft = Offset(barLeft, size.height - energyHeight),
                        size = Size(barWidth, energyHeight)
                    )

                    // Floating peak cap per band
                    if (b.peakEnergy > 0.04f) {
                        val capY = (size.height - (b.peakEnergy.coerceIn(0f, 1f) * size.height * 0.82f) - 2.dp.toPx())
                            .coerceAtLeast(0f)
                        drawRect(
                            color = skin.visualizerColorPeak.copy(alpha = 0.85f),
                            topLeft = Offset(barLeft, capY),
                            size = Size(barWidth, 1.8.dp.toPx())
                        )
                    }

                    val y = midY - (b.eqGainDb.coerceIn(-12f, 12f) / 12f) * maxSwingY
                    eqPoints.add(Offset(centerX, y))
                }

                // Smooth cubic curve across all 10 EQ bands
                if (eqPoints.isNotEmpty()) {
                    val responsePath = Path().apply {
                        moveTo(0f, eqPoints[0].y)
                        lineTo(eqPoints[0].x, eqPoints[0].y)
                        for (i in 0 until eqPoints.size - 1) {
                            val p0 = eqPoints[i]
                            val p1 = eqPoints[i + 1]
                            val ctrlX = (p0.x + p1.x) / 2f
                            cubicTo(ctrlX, p0.y, ctrlX, p1.y, p1.x, p1.y)
                        }
                        lineTo(size.width, eqPoints.last().y)
                    }

                    drawPath(
                        path = responsePath,
                        color = skin.accentColor.copy(alpha = 0.30f),
                        style = Stroke(width = 4.5.dp.toPx())
                    )
                    drawPath(
                        path = responsePath,
                        color = skin.accentColor,
                        style = Stroke(width = 2.dp.toPx())
                    )

                    eqPoints.forEach { pt ->
                        drawCircle(
                            color = skin.lcdTextPrimary,
                            radius = 2.4.dp.toPx(),
                            center = pt
                        )
                    }
                }
            }
        }

        // Compact 10-Band Frequency Axis Labels
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            snapshot.bands.forEach { band ->
                Text(
                    text = band.shortLabel,
                    color = skin.lcdTextSecondary,
                    fontSize = 7.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}


