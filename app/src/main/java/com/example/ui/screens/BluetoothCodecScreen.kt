package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.BluetoothConnected
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.SkinTheme
import com.example.util.AudioCodec
import com.example.util.BluetoothAudioDeviceState
import com.example.util.BluetoothCodecHelper

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BluetoothCodecScreen(
    deviceState: BluetoothAudioDeviceState,
    skin: SkinTheme,
    onSelectCodec: (AudioCodec) -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    // Instant update on resume (e.g. returning from pulling down quick settings Bluetooth toggle)
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                onRefresh()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Continuous live polling while viewing Bluetooth screen
    LaunchedEffect(Unit) {
        while (true) {
            onRefresh()
            delay(2000L)
        }
    }

    var selectedCodecForInfo by remember(deviceState.activeCodec) { mutableStateOf(deviceState.activeCodec) }
    var switchFeedbackText by remember { mutableStateOf<String?>("✓ Active Codec: ${deviceState.activeCodec.displayName} (${deviceState.bitDepth} • ${deviceState.sampleRate})") }

    LaunchedEffect(deviceState.activeCodec) {
        switchFeedbackText = "✓ Active Codec: ${deviceState.activeCodec.displayName} (${deviceState.bitDepth} • ${deviceState.sampleRate})"
    }

    val bluetoothPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            onRefresh()
        }
    }

    val scrollState = rememberScrollState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(12.dp)
            .testTag("bluetooth_codec_screen"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Connected Device Hardware Box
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
                            imageVector = if (deviceState.isConnected) Icons.Default.BluetoothConnected else Icons.Default.Bluetooth,
                            contentDescription = "Bluetooth Status",
                            tint = if (deviceState.isConnected) Color(0xFF22C55E) else skin.buttonText.copy(alpha = 0.5f),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "BLUETOOTH AUDIO",
                            color = skin.titleBarText,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (deviceState.isConnected) {
                            deviceState.batteryPercent?.let { battery ->
                                val batteryColor = when {
                                    battery <= 20 -> Color(0xFFEF4444)
                                    battery <= 50 -> Color(0xFFF59E0B)
                                    else -> Color(0xFF22C55E)
                                }
                                Box(
                                    modifier = Modifier
                                        .background(
                                            color = batteryColor.copy(alpha = 0.2f),
                                            shape = RoundedCornerShape(4.dp)
                                        )
                                        .border(
                                            width = 1.dp,
                                            color = batteryColor.copy(alpha = 0.6f),
                                            shape = RoundedCornerShape(4.dp)
                                        )
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = "🔋 $battery%",
                                        color = batteryColor,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                            }
                            Text(
                                text = "● CONNECTED",
                                color = Color(0xFF22C55E),
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                        } else {
                            Text(
                                text = "○ DISCONNECTED",
                                color = skin.buttonText.copy(alpha = 0.6f),
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Headphones,
                        contentDescription = "Headphones",
                        tint = skin.accentColor,
                        modifier = Modifier.size(36.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = deviceState.deviceName,
                            color = skin.lcdTextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Active Codec: ${deviceState.activeCodec.displayName} • ${deviceState.bitDepth} • ${deviceState.sampleRate}",
                            color = skin.lcdTextSecondary,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace
                        )
                        Text(
                            text = "Rate: ${deviceState.bitrateInfo} • Channel: ${deviceState.channelMode}",
                            color = skin.buttonText.copy(alpha = 0.7f),
                            fontSize = 9.sp,
                            fontFamily = FontFamily.Monospace
                        )
                        Text(
                            text = if (deviceState.isConnected) {
                                "Battery: ${deviceState.batteryPercent?.let { "$it% (OS)" } ?: "Not reported by OS"}"
                            } else {
                                "Battery: Standby"
                            },
                            color = skin.lcdTextSecondary,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
            }
        }

        // Hardware Status & Action Controls Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (deviceState.isConnected) "HARDWARE HEADPHONE LINK ACTIVE" else "BLUETOOTH AUDIO STANDBY",
                color = if (deviceState.isConnected) Color(0xFF22C55E) else skin.accentColor,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !deviceState.hasPermission) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(2.dp))
                            .background(skin.accentColor.copy(alpha = 0.2f))
                            .border(1.dp, skin.accentColor, RoundedCornerShape(2.dp))
                            .clickable { bluetoothPermLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT) }
                            .padding(horizontal = 6.dp, vertical = 4.dp)
                    ) {
                        Text("Grant Permission", color = skin.accentColor, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
                    }
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(2.dp))
                        .background(skin.buttonBg)
                        .border(0.5.dp, skin.buttonBorder, RoundedCornerShape(2.dp))
                        .clickable { onRefresh() }
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh", tint = skin.buttonText, modifier = Modifier.size(11.dp))
                        Spacer(modifier = Modifier.width(3.dp))
                        Text("Scan", color = skin.buttonText, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
                    }
                }
            }
        }

        // Section Title: Bluetooth Audio List
        Text(
            text = "BLUETOOTH AUDIO SUPPORTED BY YOUR HEADPHONES",
            color = skin.titleBarText,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace
        )
        Text(
            text = "Active buttons are supported by your connected headphones. Unsupported Bluetooth audio is greyed out.",
            color = skin.buttonText.copy(alpha = 0.7f),
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace
        )

        // 9 Codecs Grid as requested: SBC, AAC, aptX, aptX HD, aptX Adaptive, aptX Lossless, LDAC, LHDC, LC3
        val allCodecs = listOf(
            AudioCodec.SBC,
            AudioCodec.AAC,
            AudioCodec.APTX,
            AudioCodec.APTX_HD,
            AudioCodec.APTX_ADAPTIVE,
            AudioCodec.APTX_LOSSLESS,
            AudioCodec.LDAC,
            AudioCodec.LHDC,
            AudioCodec.LC3
        )

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            maxItemsInEachRow = 3
        ) {
            allCodecs.forEach { codec ->
                val isSupported = codec in deviceState.supportedCodecs
                val isActive = isSupported && codec == deviceState.activeCodec

                CodecButton(
                    codec = codec,
                    isSupported = isSupported,
                    isActive = isActive,
                    isSelected = selectedCodecForInfo == codec,
                    skin = skin,
                    onClick = {
                        selectedCodecForInfo = codec
                        if (isSupported) {
                            switchFeedbackText = "⚡ Switching audio to ${codec.displayName}... Re-locking A2DP stream"
                            onSelectCodec(codec)
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Live Audio Codec Status Confirmation Banner
        AnimatedVisibility(visible = switchFeedbackText != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(3.dp))
                    .background(Color(0xFF22C55E).copy(alpha = 0.15f))
                    .border(1.dp, Color(0xFF22C55E).copy(alpha = 0.7f), RoundedCornerShape(3.dp))
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = Color(0xFF22C55E),
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = switchFeedbackText ?: "",
                        color = Color(0xFF22C55E),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }

        // Selected Codec Specifications Card
        Card(
            colors = CardDefaults.cardColors(containerColor = skin.windowBg),
            border = androidx.compose.foundation.BorderStroke(1.dp, if (selectedCodecForInfo in deviceState.supportedCodecs) skin.accentColor else skin.buttonBorder.copy(alpha = 0.5f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${selectedCodecForInfo.displayName} SPECIFICATION",
                        color = skin.accentColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                    val isSupported = selectedCodecForInfo in deviceState.supportedCodecs
                    val isActive = isSupported && selectedCodecForInfo == deviceState.activeCodec
                    Text(
                        text = when {
                            isActive -> "● ACTIVE CURRENT"
                            isSupported -> "✓ HEADPHONES SUPPORTED"
                            else -> "✕ UNSUPPORTED ON THIS DEVICE"
                        },
                        color = when {
                            isActive -> Color(0xFF22C55E)
                            isSupported -> skin.accentColor
                            else -> Color(0xFFEF4444)
                        },
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }

                Text(
                    text = selectedCodecForInfo.fullName,
                    color = skin.buttonText,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = FontFamily.Monospace
                )

                Text(
                    text = selectedCodecForInfo.description,
                    color = skin.buttonText.copy(alpha = 0.8f),
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace
                )

                Spacer(modifier = Modifier.height(4.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SpecPill(label = "RATE", value = selectedCodecForInfo.sampleRates, skin = skin, modifier = Modifier.weight(1f))
                    SpecPill(label = "DEPTH", value = selectedCodecForInfo.bitDepth, skin = skin, modifier = Modifier.weight(1f))
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SpecPill(label = "BANDWIDTH", value = selectedCodecForInfo.bitrate, skin = skin, modifier = Modifier.weight(1f))
                    SpecPill(label = "LATENCY", value = selectedCodecForInfo.latency, skin = skin, modifier = Modifier.weight(1f))
                }
            }
        }

        // Action Buttons: Open System Bluetooth Settings
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(3.dp))
                    .background(skin.buttonBg)
                    .border(1.dp, skin.buttonBorder, RoundedCornerShape(3.dp))
                    .clickable {
                        try {
                            context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                        } catch (_: Exception) {}
                    }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Settings, contentDescription = null, tint = skin.buttonText, modifier = Modifier.size(13.dp))
                    Spacer(modifier = Modifier.width(5.dp))
                    Text("Bluetooth Settings", color = skin.buttonText, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(3.dp))
                    .background(skin.buttonBg)
                    .border(1.dp, skin.buttonBorder, RoundedCornerShape(3.dp))
                    .clickable {
                        try {
                            context.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
                        } catch (_: Exception) {
                            context.startActivity(Intent(Settings.ACTION_SETTINGS))
                        }
                    }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.CheckCircle, contentDescription = null, tint = skin.accentColor, modifier = Modifier.size(13.dp))
                    Spacer(modifier = Modifier.width(5.dp))
                    Text("Developer Audio EQ", color = skin.accentColor, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                }
            }
        }
    }
}

@Composable
fun CodecButton(
    codec: AudioCodec,
    isSupported: Boolean,
    isActive: Boolean,
    isSelected: Boolean,
    skin: SkinTheme,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    // When unsupported: grey out and disable
    val backgroundColor = when {
        isActive -> skin.accentColor.copy(alpha = 0.25f)
        isSelected && isSupported -> skin.buttonBg
        isSupported -> skin.buttonBg
        else -> skin.windowBg.copy(alpha = 0.4f)
    }

    val borderColor = when {
        isActive -> Color(0xFF22C55E)
        isSelected && isSupported -> skin.accentColor
        isSupported -> skin.accentColor.copy(alpha = 0.6f)
        else -> Color.DarkGray.copy(alpha = 0.4f)
    }

    val textColor = when {
        isActive -> Color(0xFF22C55E)
        isSupported -> skin.buttonText
        else -> skin.buttonText.copy(alpha = 0.35f)
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(backgroundColor)
            .border(width = if (isActive || isSelected) 1.5.dp else 1.dp, color = borderColor, shape = RoundedCornerShape(4.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp)
            .testTag("codec_btn_${codec.id}"),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = codec.displayName,
                color = textColor,
                fontSize = 13.sp,
                fontWeight = if (isSupported) FontWeight.Bold else FontWeight.Normal,
                fontFamily = FontFamily.Monospace,
                textAlign = TextAlign.Center
            )

            // Status Badge
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(2.dp))
                    .background(
                        when {
                            isActive -> Color(0xFF22C55E).copy(alpha = 0.2f)
                            isSupported -> skin.accentColor.copy(alpha = 0.15f)
                            else -> Color.Black.copy(alpha = 0.3f)
                        }
                    )
                    .padding(horizontal = 4.dp, vertical = 2.dp)
            ) {
                Text(
                    text = when {
                        isActive -> "ACTIVE"
                        isSupported -> "SUPPORTED"
                        else -> "UNSUPPORTED"
                    },
                    color = when {
                        isActive -> Color(0xFF22C55E)
                        isSupported -> skin.accentColor
                        else -> Color(0xFF888888)
                    },
                    fontSize = 8.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
            }
        }
    }
}

@Composable
fun SpecPill(
    label: String,
    value: String,
    skin: SkinTheme,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(3.dp))
            .background(skin.lcdBg)
            .border(0.5.dp, skin.buttonBorder, RoundedCornerShape(3.dp))
            .padding(6.dp)
    ) {
        Column {
            Text(text = label, color = skin.accentColor, fontSize = 8.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
            Text(text = value, color = skin.lcdTextPrimary, fontSize = 10.sp, fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
