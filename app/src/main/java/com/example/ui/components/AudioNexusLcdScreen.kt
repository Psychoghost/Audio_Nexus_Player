package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.AudioTrackItem
import com.example.model.SkinTheme
import com.example.model.VisualizerType
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale
import kotlin.math.sin

@Composable
fun AudioNexusLcdScreen(
    skin: SkinTheme,
    track: AudioTrackItem?,
    isPlaying: Boolean,
    positionMs: Long = 0L,
    durationMs: Long,
    showRemaining: Boolean,
    visualizerType: VisualizerType,
    visualizerBands: List<Float> = emptyList(),
    peakBands: List<Float> = emptyList(),
    onToggleTimeMode: () -> Unit,
    onToggleVisualizerType: () -> Unit,
    modifier: Modifier = Modifier,
    positionMsFlow: StateFlow<Long>? = null,
    visualizerBandsFlow: StateFlow<List<Float>>? = null,
    peakBandsFlow: StateFlow<List<Float>>? = null
) {
    val titleText = remember(
        track?.title,
        track?.artist,
        track?.format,
        track?.bitDepth,
        track?.sampleRate,
        track?.bitrate,
        track?.fileSizeBytes
    ) {
        track?.let {
            val sizePart = if (it.fileSizeBytes > 0L) " • ${it.formattedFileSize}" else ""
            "${it.title} (${it.artist}) • ${it.cleanFormatLabel} ${it.bitDepth} ${it.sampleRate} • ${it.bitrate}$sizePart • "
        } ?: "Audio Nexus • Audio Nexus Hi-Fi Engine • Ready • "
    }

    // Infinite ticker scroll for long titles (read inside graphicsLayer so zero recomposition occurs!)
    val titleWidthPx = remember(titleText) { mutableFloatStateOf(0f) }
    val marqueeDurationMs = remember(titleText) {
        (titleText.length * 145).coerceIn(9000, 26000)
    }
    val tickerPhaseState = key(titleText) {
        val infiniteTransition = rememberInfiniteTransition(label = "marquee")
        infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = marqueeDurationMs, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "ticker"
        )
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(3.dp))
            .background(skin.lcdBg)
            .border(1.dp, skin.buttonBorder.copy(alpha = 0.7f), RoundedCornerShape(3.dp))
            .padding(6.dp)
            .testTag("audio_nexus_lcd_screen")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {

            // Top Status & Badges Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Format / Bitrate badge
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val kbpsText = track?.bitrate ?: "-- kbps"
                    val khzText = track?.sampleRate ?: "-- kHz"

                    LcdBadge(
                        text = kbpsText,
                        color = skin.lcdTextPrimary,
                        active = isPlaying
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    LcdBadge(
                        text = khzText,
                        color = skin.lcdTextSecondary,
                        active = isPlaying
                    )
                }

                // Time Counter Badge in top status row (scoped to avoid parent recomposition)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable { onToggleTimeMode() }
                ) {
                    LcdTimeCounter(
                        positionMs = positionMs,
                        positionMsFlow = positionMsFlow,
                        durationMs = durationMs,
                        showRemaining = showRemaining,
                        isStream = track?.isStream == true,
                        color = skin.lcdTimeColor,
                        isPlaying = isPlaying
                    )
                }

                // Audio mode indicators: Channel layout / Hi-Res / Stream
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val isHighRes = track?.isHighRes == true
                    val chLabel = track?.channelLayoutLabel ?: "STEREO"

                    LcdBadge(
                        text = chLabel,
                        color = skin.accentColor,
                        active = isPlaying
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    LcdBadge(
                        text = if (track?.isStream == true) "STREAM" else if (isHighRes) "HI-RES" else "PCM",
                        color = skin.lcdTimeColor,
                        active = isPlaying
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            // Main Display Row: Album Art / Station Icon + Visualizer + Song Title Marquee
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(68.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Album Art / Stream Station Icon Display Box (non-blocking async load)
                TrackArtworkThumbnail(
                    track = track,
                    borderColor = skin.buttonBorder.copy(alpha = 0.5f),
                    contentDescription = if (track?.isStream == true) "Station Icon: ${track.title}" else "Album Art: ${track?.title}",
                    targetSizePx = 160,
                    cornerRadius = 2.dp,
                    borderWidth = 1.dp,
                    allowCrossfade = true,
                    modifier = Modifier
                        .size(68.dp)
                        .background(skin.lcdBg, RoundedCornerShape(2.dp))
                        .clickable { onToggleTimeMode() }
                        .testTag("lcd_album_art_box")
                )

                Spacer(modifier = Modifier.width(6.dp))

                // Interactive Visualizer Canvas (Spectrum / Oscilloscope / Fire Peaks)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(2.dp))
                        .background(skin.lcdBg)
                        .border(1.dp, skin.buttonBorder.copy(alpha = 0.5f), RoundedCornerShape(2.dp))
                        .clickable { onToggleVisualizerType() }
                        .testTag("visualizer_canvas_box")
                ) {
                    val bandsState: State<List<Float>> = if (visualizerBandsFlow != null) {
                        visualizerBandsFlow.collectAsState()
                    } else {
                        rememberUpdatedState(visualizerBands)
                    }
                    val peaksState: State<List<Float>> = if (peakBandsFlow != null) {
                        peakBandsFlow.collectAsState()
                    } else {
                        rememberUpdatedState(peakBands)
                    }

                    when (visualizerType) {
                        VisualizerType.SPECTRUM_BARS -> {
                            SpectrumBarsVisualizer(
                                bandsState = bandsState,
                                peaksState = peaksState,
                                colorStart = skin.visualizerColorStart,
                                colorPeak = skin.visualizerColorPeak,
                                visColors = skin.getVisColors()
                            )
                        }
                        VisualizerType.OSCILLOSCOPE -> {
                            OscilloscopeVisualizer(
                                isPlaying = isPlaying,
                                bandsState = bandsState,
                                color = skin.lcdTimeColor
                            )
                        }
                        VisualizerType.FIRE_PEAKS -> {
                            FirePeaksVisualizer(
                                bandsState = bandsState,
                                peaksState = peaksState,
                                colorStart = skin.visualizerColorStart,
                                colorPeak = skin.visualizerColorPeak
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            // Scrolling Marquee Track Banner (uses unbounded width + graphicsLayer translationX: zero clipping, seamless loop)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 24.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .clipToBounds()
                    .background(skin.lcdBg.copy(alpha = 0.85f))
                    .border(0.5.dp, skin.buttonBorder.copy(alpha = 0.35f), RoundedCornerShape(2.dp))
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Row(
                    modifier = Modifier
                        .wrapContentWidth(align = Alignment.Start, unbounded = true)
                        .graphicsLayer {
                            val w = titleWidthPx.floatValue
                            translationX = if (w > 0f) -(tickerPhaseState.value * w) else 0f
                        },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = titleText,
                        color = skin.lcdTextPrimary,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier
                            .onSizeChanged { size ->
                                titleWidthPx.floatValue = size.width.toFloat()
                            }
                            .testTag("lcd_marquee_text")
                    )
                    Text(
                        text = titleText,
                        color = skin.lcdTextPrimary,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}

@Composable
private fun LcdTimeCounter(
    positionMs: Long,
    positionMsFlow: StateFlow<Long>?,
    durationMs: Long,
    showRemaining: Boolean,
    isStream: Boolean,
    color: Color,
    isPlaying: Boolean
) {
    val livePos = positionMsFlow?.collectAsState()?.value ?: positionMs
    val displayMs = if (showRemaining && durationMs > 0L) {
        (durationMs - livePos).coerceAtLeast(0L)
    } else {
        livePos
    }
    val totalSec = displayMs / 1000
    val timeModeText = remember(totalSec, showRemaining, durationMs, isStream) {
        if (isStream) {
            "LIVE"
        } else {
            val minutes = totalSec / 60
            val seconds = totalSec % 60
            val signPrefix = if (showRemaining && durationMs > 0L) "-" else ""
            val timeFormatted = String.format(Locale.US, "%s%02d:%02d", signPrefix, minutes, seconds)
            if (showRemaining) "REM $timeFormatted" else "ELAP $timeFormatted"
        }
    }
    LcdBadge(
        text = timeModeText,
        color = color,
        active = isPlaying
    )
}

@Composable
private fun LcdBadge(text: String, color: Color, active: Boolean) {
    Text(
        text = text,
        color = if (active) color else color.copy(alpha = 0.35f),
        fontSize = 9.sp,
        fontWeight = FontWeight.Bold,
        fontFamily = FontFamily.Monospace,
        letterSpacing = 0.25.sp,
        maxLines = 1,
        softWrap = false
    )
}

@Composable
private fun SpectrumBarsVisualizer(
    bandsState: State<List<Float>>,
    peaksState: State<List<Float>>,
    colorStart: Color,
    colorPeak: Color,
    visColors: List<Color>? = null
) {
    val gradientColors = remember(visColors, colorPeak, colorStart) {
        if (visColors != null && visColors.size >= 18) {
            listOf(visColors[2], visColors[17])
        } else {
            listOf(colorPeak, colorStart)
        }
    }
    val capColor = remember(visColors, colorPeak) {
        if (visColors != null && visColors.size >= 19) {
            visColors[18]
        } else {
            colorPeak
        }
    }

    Canvas(modifier = Modifier.fillMaxSize().padding(3.dp)) {
        val bands = bandsState.value
        val peaks = peaksState.value
        val count = bands.size
        if (count == 0) return@Canvas
        val barSpacing = 2.dp.toPx()
        val totalSpacing = barSpacing * (count - 1)
        val barWidth = ((size.width - totalSpacing) / count).coerceAtLeast(1f)
        val capHeight = 2.dp.toPx()
        val usableHeight = (size.height - capHeight).coerceAtLeast(1f)

        val barBrush = Brush.verticalGradient(
            colors = gradientColors,
            startY = 0f,
            endY = size.height
        )

        for (i in 0 until count) {
            val hRatio = bands[i].coerceIn(0.04f, 1.0f)
            val barHeight = usableHeight * hRatio
            val x = i * (barWidth + barSpacing)
            val y = size.height - barHeight

            drawRect(
                brush = barBrush,
                topLeft = Offset(x, y),
                size = Size(barWidth, barHeight)
            )

            val peakRatio = peaks.getOrElse(i) { hRatio }.coerceIn(hRatio, 1.0f)
            val capY = (size.height - usableHeight * peakRatio - capHeight).coerceAtLeast(0f)
            drawRect(
                color = capColor,
                topLeft = Offset(x, capY),
                size = Size(barWidth, capHeight)
            )
        }
    }
}

@Composable
private fun FirePeaksVisualizer(
    bandsState: State<List<Float>>,
    peaksState: State<List<Float>>,
    colorStart: Color,
    colorPeak: Color
) {
    Canvas(modifier = Modifier.fillMaxSize().padding(3.dp)) {
        val bands = bandsState.value
        val peaks = peaksState.value
        val count = bands.size
        if (count == 0) return@Canvas
        val barSpacing = 2.dp.toPx()
        val totalSpacing = barSpacing * (count - 1)
        val barWidth = ((size.width - totalSpacing) / count).coerceAtLeast(1f)
        val segHeight = 3.dp.toPx()
        val segSpacing = 1.dp.toPx()

        for (i in 0 until count) {
            val hRatio = bands[i].coerceIn(0.02f, 1.0f)
            val barHeight = size.height * hRatio
            val x = i * (barWidth + barSpacing)
            var currentY = size.height - segHeight

            while (currentY >= size.height - barHeight && currentY >= 0f) {
                val ratio = 1f - (currentY / size.height)
                val segColor = when {
                    ratio > 0.8f -> Color(0xFFFF2A2A)
                    ratio > 0.6f -> Color(0xFFFF9500)
                    ratio > 0.4f -> Color(0xFFFFCC00)
                    else -> colorStart
                }
                drawRect(
                    color = segColor,
                    topLeft = Offset(x, currentY),
                    size = Size(barWidth, segHeight)
                )
                currentY -= (segHeight + segSpacing)
            }

            val peakRatio = peaks.getOrElse(i) { hRatio }
            if (peakRatio > hRatio + 0.02f) {
                val peakY = (size.height - (size.height * peakRatio) - 2.dp.toPx()).coerceAtLeast(0f)
                drawRect(
                    color = Color(0xFFFF3B30),
                    topLeft = Offset(x, peakY),
                    size = Size(barWidth, 2.dp.toPx())
                )
            }
        }
    }
}

@Composable
private fun OscilloscopeVisualizer(
    isPlaying: Boolean,
    bandsState: State<List<Float>>,
    color: Color
) {
    val infiniteTransition = rememberInfiniteTransition(label = "oscilloscope")
    val phase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 6.283185f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "osc_phase"
    )

    Canvas(modifier = Modifier.fillMaxSize().padding(horizontal = 4.dp, vertical = 2.dp)) {
        val midY = size.height / 2f
        val path = Path()

        if (!isPlaying) {
            path.moveTo(0f, midY)
            path.lineTo(size.width, midY)
            drawPath(path, color = color.copy(alpha = 0.4f), style = Stroke(width = 1.5.dp.toPx()))
            return@Canvas
        }

        val bands = bandsState.value
        val bassEnergy = if (bands.size >= 4) {
            ((bands[0] + bands[1] + bands[2] + bands[3]) / 4f).coerceIn(0f, 1f)
        } else 0.25f
        val midEnergy = if (bands.size >= 12) {
            ((bands[5] + bands[7] + bands[9] + bands[11]) / 4f).coerceIn(0f, 1f)
        } else bassEnergy
        val highEnergy = if (bands.size >= 18) {
            ((bands[14] + bands[16] + bands[18]) / 3f).coerceIn(0f, 1f)
        } else midEnergy
        val overallEnergy = (bassEnergy * 0.45f + midEnergy * 0.35f + highEnergy * 0.20f).coerceIn(0.02f, 1f)

        val amp = size.height * (0.04f + 0.40f * overallEnergy)
        val step = 3f
        var first = true
        var x = 0f
        while (x <= size.width) {
            val normX = x / size.width
            val wave = sin(normX * 6.0 + phase * 0.6) * (0.45 + bassEnergy * 0.65) +
                sin(normX * 14.0 + phase) * (0.25 + midEnergy * 0.55) +
                sin(normX * 28.0 - phase * 1.6) * (0.08 + highEnergy * 0.45)
            val y = midY + ((wave / 1.85).toFloat() * amp)

            if (first) {
                path.moveTo(x, y)
                first = false
            } else {
                path.lineTo(x, y)
            }
            x += step
        }

        // Glow pass
        drawPath(path, color = color.copy(alpha = 0.35f), style = Stroke(width = 4.dp.toPx()))
        // Core line
        drawPath(path, color = color, style = Stroke(width = 1.5.dp.toPx()))
    }
}

