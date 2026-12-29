package com.example.ui.components

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.model.SkinTheme
import kotlin.math.cos
import kotlin.math.sin

/**
 * Persistent theme artwork layer displayed outside navigation and behind the entire app interface.
 * When a theme is selected or switched, its distinct theme art displays smoothly across the entire screen.
 */
@Composable
fun ThemeBackgroundArt(
    skin: SkinTheme,
    customWallpaperPath: String? = null,
    modifier: Modifier = Modifier
) {
    val wallpaperFile = customWallpaperPath?.let { java.io.File(it) }
    val hasCustomWallpaper = wallpaperFile != null && wallpaperFile.exists() && wallpaperFile.length() > 0

    if (hasCustomWallpaper) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(skin.windowBg)
        ) {
            // Render the extracted WSZ retro artwork at device native resolution
            AsyncImage(
                model = wallpaperFile,
                contentDescription = "Extracted WSZ Wallpaper",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )

            // Adaptive readability scrim ensures full-screen wallpaper doesn't interfere with UI
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = 0.35f),
                                skin.windowBg.copy(alpha = 0.42f),
                                Color.Black.copy(alpha = 0.65f)
                            )
                        )
                    )
            )
        }
    } else {
        Crossfade(
            targetState = skin,
            animationSpec = tween(durationMillis = 400),
            label = "theme_art_crossfade",
            modifier = modifier.fillMaxSize()
        ) { currentSkin ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(currentSkin.windowBg)
            ) {
                if (!currentSkin.backgroundArtUrl.isNullOrBlank()) {
                    // High-resolution user or remote theme art
                    AsyncImage(
                        model = currentSkin.backgroundArtUrl,
                        contentDescription = "Theme Art: ${currentSkin.name}",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                    // Dark scrim to ensure player text & controls remain pristine and readable
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        currentSkin.windowBg.copy(alpha = 0.55f),
                                        currentSkin.windowBg.copy(alpha = 0.82f)
                                    )
                                )
                            )
                    )
                } else {
                    // Procedural stylized theme artwork cached in a GPU layer to avoid redraws during scroll
                    Canvas(modifier = Modifier.fillMaxSize().graphicsLayer()) {
                        drawThemeArtForSkin(currentSkin)

                        // Soft ambient vignette across all themes for depth
                        drawRect(
                            brush = Brush.radialGradient(
                                colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.65f)),
                                center = Offset(size.width / 2f, size.height / 2f),
                                radius = size.width.coerceAtLeast(size.height) * 0.85f
                            ),
                            size = size
                        )
                    }
                }
            }
        }
    }
}

/**
 * Faceplate artwork rendered directly inside the player interface chassis.
 * Positioned behind the transport controls, LCD display, and sliders with a calibrated scrim
 * so the theme/skin art is vibrantly visible on the player faceplate without interfering
 * with any button interactions, click targets, or readability.
 */
@Composable
fun PlayerFaceplateArt(
    skin: SkinTheme,
    uiOpacity: Float = 0.70f,
    hasCustomWallpaper: Boolean = false,
    modifier: Modifier = Modifier
) {
    Crossfade(
        targetState = skin,
        animationSpec = tween(durationMillis = 350),
        label = "player_faceplate_crossfade",
        modifier = modifier
    ) { currentSkin ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(6.dp))
                .background(currentSkin.windowBg.copy(alpha = if (hasCustomWallpaper) (uiOpacity * 0.45f).coerceIn(0.10f, 0.85f) else uiOpacity))
        ) {
            if (hasCustomWallpaper) {
                // Frosted translucent gradient tint over active custom wallpaper
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    currentSkin.windowBg.copy(alpha = 0.15f),
                                    currentSkin.windowBg.copy(alpha = 0.28f),
                                    Color.Black.copy(alpha = 0.45f)
                                )
                            )
                        )
                )
            } else if (!currentSkin.backgroundArtUrl.isNullOrBlank()) {
                // High-resolution user, wsz faceplate or remote theme art
                AsyncImage(
                    model = currentSkin.backgroundArtUrl,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
                // Calibrated gradient scrim: allows the artwork to show vibrantly on the player interface,
                // while keeping button borders, button backgrounds, text labels, and sliders 100% crisp and readable
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    currentSkin.windowBg.copy(alpha = 0.20f),
                                    currentSkin.windowBg.copy(alpha = 0.35f),
                                    currentSkin.windowBg.copy(alpha = 0.55f)
                                )
                            )
                        )
                )
            } else {
                // Procedural stylized theme artwork cached in a GPU layer to avoid redraws during scroll
                Canvas(modifier = Modifier.fillMaxSize().graphicsLayer()) {
                    drawThemeArtForSkin(currentSkin)

                    // Soft ambient gradient so the player controls and text are 100% readable
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                currentSkin.windowBg.copy(alpha = 0.15f),
                                currentSkin.windowBg.copy(alpha = 0.30f),
                                currentSkin.windowBg.copy(alpha = 0.50f)
                            )
                        ),
                        size = size
                    )
                }
            }
        }
    }
}

/**
 * Dispatches procedural artwork generation based on the active theme aesthetic.
 */
fun DrawScope.drawThemeArtForSkin(skin: SkinTheme) {
    when (skin.id) {
        "cyberpunk_neon" -> drawCyberpunkArt(skin)
        "matrix_code" -> drawMatrixArt(skin)
        "eva01_mecha" -> drawEvangelionArt(skin)
        "audio_nexus_classic" -> drawAudioNexusClassicArt(skin)
        "nexus_slate" -> drawNexusSlateArt(skin)
        "xmms_teal" -> drawXmmsTealArt(skin)
        "golden_tube" -> drawGoldenTubeArt(skin)
        "technics_dj" -> drawTechnicsDjArt(skin)
        "sony_walkman" -> drawSonyWalkmanArt(skin)
        "casio_gshock" -> drawCasioGShockArt(skin)
        "pioneer_silver" -> drawPioneerSilverArt(skin)
        "macos9_platinum" -> drawMacOs9PlatinumArt(skin)
        else -> drawGenericThemeArt(skin)
    }
}

/**
 * Tenchi Muyo Anime Classic theme art:
 * Deep starry anime night sky with cherry blossom petals, celestial constellation glow, and cherry blossom pink accents.
 */
private fun DrawScope.drawTenchiMuyoArt(skin: SkinTheme) {
    // Deep royal anime violet sky gradient
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(
                Color(0xFF140824),
                Color(0xFF26123D),
                Color(0xFF3B1A59),
                Color(0xFF200B33)
            )
        )
    )

    // Horizon anime twilight magenta flare
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(Color(0xFFFF77A9).copy(alpha = 0.35f), Color.Transparent),
            center = Offset(size.width * 0.5f, size.height * 0.8f),
            radius = size.width * 0.75f
        ),
        radius = size.width * 0.75f,
        center = Offset(size.width * 0.5f, size.height * 0.8f)
    )

    // Celestial constellation stars
    val starCoords = listOf(
        Pair(0.15f, 0.12f), Pair(0.28f, 0.08f), Pair(0.42f, 0.18f),
        Pair(0.68f, 0.14f), Pair(0.82f, 0.22f), Pair(0.88f, 0.09f),
        Pair(0.20f, 0.32f), Pair(0.75f, 0.40f), Pair(0.10f, 0.55f),
        Pair(0.85f, 0.62f), Pair(0.35f, 0.75f), Pair(0.60f, 0.85f)
    )

    for ((rx, ry) in starCoords) {
        val cx = size.width * rx
        val cy = size.height * ry
        drawCircle(
            color = Color(0xFFFFD166).copy(alpha = 0.85f),
            radius = 2.5f,
            center = Offset(cx, cy)
        )
        drawCircle(
            color = Color(0xFFFF77A9).copy(alpha = 0.3f),
            radius = 7f,
            center = Offset(cx, cy)
        )
    }

    // Floating cherry blossom petals (Sakura)
    val petalCenters = listOf(
        Pair(0.18f, 0.25f), Pair(0.32f, 0.45f), Pair(0.22f, 0.68f),
        Pair(0.72f, 0.28f), Pair(0.84f, 0.52f), Pair(0.65f, 0.72f),
        Pair(0.48f, 0.38f), Pair(0.55f, 0.62f)
    )

    for ((px, py) in petalCenters) {
        val center = Offset(size.width * px, size.height * py)
        val path = Path().apply {
            moveTo(center.x, center.y - 12f)
            cubicTo(center.x + 8f, center.y - 8f, center.x + 10f, center.y + 4f, center.x, center.y + 12f)
            cubicTo(center.x - 10f, center.y + 4f, center.x - 8f, center.y - 8f, center.x, center.y - 12f)
            close()
        }
        drawPath(path, color = Color(0xFFFF77A9).copy(alpha = 0.45f))
    }
}

/**
 * Cyberpunk 2099 Neon theme art:
 * 80s/90s Synthwave perspective laser grid, glowing electric neon horizon, and scanlines.
 */
private fun DrawScope.drawCyberpunkArt(skin: SkinTheme) {
    // Dark void to electric magenta gradient
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(
                Color(0xFF07040D),
                Color(0xFF140722),
                Color(0xFF260538),
                Color(0xFF0A0214)
            )
        )
    )

    // Glowing synthwave neon horizon
    val horizonY = size.height * 0.65f
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(Color(0xFFFF007F).copy(alpha = 0.55f), Color(0xFF00F0FF).copy(alpha = 0.2f), Color.Transparent),
            center = Offset(size.width * 0.5f, horizonY),
            radius = size.width * 0.8f
        ),
        radius = size.width * 0.8f,
        center = Offset(size.width * 0.5f, horizonY)
    )

    // Perspective floor grid lines
    val vanishingX = size.width / 2f
    val numLines = 14
    for (i in 0..numLines) {
        val targetX = (size.width / numLines) * i
        drawLine(
            color = Color(0xFF00F0FF).copy(alpha = 0.35f),
            start = Offset(vanishingX, horizonY),
            end = Offset(targetX, size.height),
            strokeWidth = 1.5f
        )
    }

    // Horizontal grid rungs
    var currY = horizonY + 12f
    var gap = 14f
    while (currY <= size.height) {
        drawLine(
            color = Color(0xFFFF007F).copy(alpha = 0.35f),
            start = Offset(0f, currY),
            end = Offset(size.width, currY),
            strokeWidth = 1.2f
        )
        currY += gap
        gap *= 1.35f
    }
}

/**
 * Matrix Digital Rain theme art:
 * Phosphor green falling matrix code stream columns with glowing bright glyph heads.
 */
private fun DrawScope.drawMatrixArt(skin: SkinTheme) {
    drawRect(color = Color(0xFF010602))

    val colWidth = 28f
    val cols = (size.width / colWidth).toInt()

    for (c in 0..cols) {
        val x = c * colWidth
        val seed = (c * 37) % 100
        val startY = (seed * (size.height / 100f))
        val colHeight = size.height * 0.45f

        // Column gradient
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color.Transparent,
                    Color(0xFF00FF41).copy(alpha = 0.08f),
                    Color(0xFF00FF41).copy(alpha = 0.35f),
                    Color(0xFFD4FFDC).copy(alpha = 0.85f)
                ),
                startY = startY,
                endY = (startY + colHeight).coerceAtMost(size.height)
            ),
            topLeft = Offset(x, startY),
            size = Size(colWidth * 0.6f, colHeight)
        )

        // Bright leader glyph dot
        val headY = (startY + colHeight).coerceAtMost(size.height - 4f)
        drawCircle(
            color = Color(0xFFFFFFFF),
            radius = 2.5f,
            center = Offset(x + (colWidth * 0.3f), headY)
        )
    }
}

/**
 * Neon Evangelion Mecha theme art:
 * Royal purple armor chassis, radioactive green hexagonal AT-field barrier mesh, and emergency hazard stripes.
 */
private fun DrawScope.drawEvangelionArt(skin: SkinTheme) {
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(
                Color(0xFF140722),
                Color(0xFF260D3D),
                Color(0xFF1C082E)
            )
        )
    )

    // Emergency diagonal warning stripes at top and bottom
    val stripeWidth = 24f
    for (i in -10..30) {
        val startX = i * stripeWidth * 2
        drawLine(
            color = Color(0xFFFF9500).copy(alpha = 0.22f),
            start = Offset(startX, 0f),
            end = Offset(startX + 80f, 60f),
            strokeWidth = stripeWidth
        )
    }

    // Hexagonal AT-Field honeycombs
    val hexSize = 42f
    for (row in 2..8) {
        val y = row * hexSize * 1.5f
        val offset = if (row % 2 == 0) 0f else hexSize * 0.866f
        var x = offset
        while (x < size.width) {
            drawCircle(
                color = Color(0xFF39FF14).copy(alpha = 0.15f),
                radius = hexSize * 0.6f,
                center = Offset(x, y),
                style = Stroke(width = 1.5f)
            )
            x += hexSize * 1.732f
        }
    }
}

/**
 * Audio Nexus Classic theme art:
 * Classic charcoal metallic chassis texture, 45-degree micro-perforations, and CRT phosphor accents.
 */
private fun DrawScope.drawAudioNexusClassicArt(skin: SkinTheme) {
    drawRect(
        brush = Brush.linearGradient(
            colors = listOf(
                Color(0xFF24262E),
                Color(0xFF1B1D24),
                Color(0xFF15171D)
            ),
            start = Offset(0f, 0f),
            end = Offset(size.width, size.height)
        )
    )

    // Micro-perforation dots of metallic stereo amplifier casing
    val spacing = 20f
    var y = 0f
    while (y < size.height) {
        var x = 0f
        while (x < size.width) {
            drawCircle(
                color = Color.Black.copy(alpha = 0.28f),
                radius = 1.2f,
                center = Offset(x, y)
            )
            drawCircle(
                color = Color(0xFF545A6B).copy(alpha = 0.15f),
                radius = 1.0f,
                center = Offset(x + 1f, y + 1f)
            )
            x += spacing
        }
        y += spacing
    }

    // Subtle CRT scanlines
    var scanY = 0f
    while (scanY < size.height) {
        drawLine(
            color = Color(0xFF00FF66).copy(alpha = 0.04f),
            start = Offset(0f, scanY),
            end = Offset(size.width, scanY),
            strokeWidth = 1f
        )
        scanY += 4f
    }
}

/**
 * Nexus Dark Slate theme art:
 * Modern carbon fiber weave texture with cyan edge illumination.
 */
private fun DrawScope.drawNexusSlateArt(skin: SkinTheme) {
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(
                Color(0xFF14171E),
                Color(0xFF1A1D24),
                Color(0xFF0D0F14)
            )
        )
    )

    // Cyan accent ambient backlights
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(Color(0xFF00E5FF).copy(alpha = 0.22f), Color.Transparent),
            center = Offset(size.width * 0.85f, size.height * 0.2f),
            radius = size.width * 0.6f
        ),
        radius = size.width * 0.6f,
        center = Offset(size.width * 0.85f, size.height * 0.2f)
    )

    // Carbon fiber 45-degree cross hatch
    val step = 14f
    var d = -size.height
    while (d < size.width + size.height) {
        drawLine(
            color = Color(0xFF282F3F).copy(alpha = 0.25f),
            start = Offset(d, 0f),
            end = Offset(d + size.height, size.height),
            strokeWidth = 1f
        )
        d += step
    }
}

/**
 * Bento Modern Cobalt theme art:
 * Radial brushed cobalt aluminum sheen with deep ocean navy gradients.
 */
private fun DrawScope.drawBentoCobaltArt(skin: SkinTheme) {
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(
                Color(0xFF0B1426),
                Color(0xFF111E38),
                Color(0xFF070D1A)
            )
        )
    )

    // Brushed metal circular sheen
    for (r in listOf(0.3f, 0.5f, 0.7f, 0.9f)) {
        drawCircle(
            color = Color(0xFF3B82F6).copy(alpha = 0.08f),
            radius = size.width * r,
            center = Offset(size.width * 0.5f, size.height * 0.4f),
            style = Stroke(width = 2f)
        )
    }
}

/**
 * XMMS Retro Teal theme art:
 * Unix workstation terminal grid with teal phosphor oscilloscope waveforms.
 */
private fun DrawScope.drawXmmsTealArt(skin: SkinTheme) {
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(
                Color(0xFF051717),
                Color(0xFF0F2B2B),
                Color(0xFF031010)
            )
        )
    )

    // Terminal coordinate grid
    val grid = 40f
    var x = 0f
    while (x < size.width) {
        drawLine(
            color = Color(0xFF2DD4BF).copy(alpha = 0.12f),
            start = Offset(x, 0f),
            end = Offset(x, size.height),
            strokeWidth = 0.8f
        )
        x += grid
    }
    var y = 0f
    while (y < size.height) {
        drawLine(
            color = Color(0xFF2DD4BF).copy(alpha = 0.12f),
            start = Offset(0f, y),
            end = Offset(size.width, y),
            strokeWidth = 0.8f
        )
        y += grid
    }

    // Oscilloscope sinewave watermark
    val wavePath = Path()
    var first = true
    var wx = 0f
    while (wx < size.width) {
        val wy = (size.height * 0.5f) + (sin(wx * 0.015f) * 45f) + (cos(wx * 0.03f) * 20f)
        if (first) {
            wavePath.moveTo(wx, wy)
            first = false
        } else {
            wavePath.lineTo(wx, wy)
        }
        wx += 4f
    }
    drawPath(
        path = wavePath,
        color = Color(0xFF2DD4BF).copy(alpha = 0.25f),
        style = Stroke(width = 2.5f)
    )
}

/**
 * Audiophile Golden Tube theme art:
 * Warm glowing vacuum tube filaments with amber radial heat blooms.
 */
private fun DrawScope.drawGoldenTubeArt(skin: SkinTheme) {
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(
                Color(0xFF1F170E),
                Color(0xFF2B241A),
                Color(0xFF140E08)
            )
        )
    )

    // Tube filament warm glowing circles
    val tubePositions = listOf(
        Pair(0.25f, 0.35f),
        Pair(0.75f, 0.35f),
        Pair(0.50f, 0.65f)
    )

    for ((tx, ty) in tubePositions) {
        val center = Offset(size.width * tx, size.height * ty)
        // Outer heat bloom
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFFFFB800).copy(alpha = 0.40f), Color(0xFFFF5722).copy(alpha = 0.15f), Color.Transparent),
                center = center,
                radius = size.width * 0.35f
            ),
            radius = size.width * 0.35f,
            center = center
        )
        // Tube glass outline
        drawCircle(
            color = Color(0xFFFFD700).copy(alpha = 0.28f),
            radius = 36f,
            center = center,
            style = Stroke(width = 2f)
        )
        // Glowing filament center
        drawCircle(
            color = Color(0xFFFFF2A3),
            radius = 6f,
            center = center
        )
    }
}

/**
 * Technics 1200 DJ theme art:
 * Concentric vinyl groove rings and red strobe dots.
 */
private fun DrawScope.drawTechnicsDjArt(skin: SkinTheme) {
    drawRect(color = Color(0xFF121215))

    // Concentric vinyl grooves
    val center = Offset(size.width * 0.5f, size.height * 0.5f)
    for (r in 1..20) {
        drawCircle(
            color = Color(0xFF2D2D33).copy(alpha = 0.35f),
            radius = r * 18f,
            center = center,
            style = Stroke(width = 1f)
        )
    }

    // Strobe dots along perimeter
    val numDots = 48
    val strobeRadius = 380f
    for (i in 0 until numDots) {
        val angle = (i * 2.0 * Math.PI) / numDots
        val dx = center.x + (cos(angle) * strobeRadius).toFloat()
        val dy = center.y + (sin(angle) * strobeRadius).toFloat()
        drawCircle(
            color = Color(0xFFEF4444).copy(alpha = 0.45f),
            radius = 3.5f,
            center = Offset(dx, dy)
        )
    }
}

/**
 * Sony Walkman Pro WM-D6C theme art:
 * Cassette tape spools outline and studio orange tape counter.
 */
private fun DrawScope.drawSonyWalkmanArt(skin: SkinTheme) {
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(
                Color(0xFF17181A),
                Color(0xFF212226),
                Color(0xFF111214)
            )
        )
    )

    // Cassette spool wheels
    val leftSpool = Offset(size.width * 0.32f, size.height * 0.45f)
    val rightSpool = Offset(size.width * 0.68f, size.height * 0.45f)

    for (spool in listOf(leftSpool, rightSpool)) {
        drawCircle(
            color = Color(0xFFF97316).copy(alpha = 0.35f),
            radius = 45f,
            center = spool,
            style = Stroke(width = 2.5f)
        )
        drawCircle(
            color = Color(0xFFF97316).copy(alpha = 0.20f),
            radius = 24f,
            center = spool,
            style = Stroke(width = 1.5f)
        )
        // Spool teeth
        for (t in 0..5) {
            val a = (t * Math.PI) / 3.0
            val x1 = spool.x + (cos(a) * 12f).toFloat()
            val y1 = spool.y + (sin(a) * 12f).toFloat()
            val x2 = spool.x + (cos(a) * 24f).toFloat()
            val y2 = spool.y + (sin(a) * 24f).toFloat()
            drawLine(
                color = Color(0xFFF97316).copy(alpha = 0.45f),
                start = Offset(x1, y1),
                end = Offset(x2, y2),
                strokeWidth = 2f
            )
        }
    }
}

/**
 * Casio G-Shock Tactical theme art:
 * Honeycomb resin armor texture with teal EL backlight grid.
 */
private fun DrawScope.drawCasioGShockArt(skin: SkinTheme) {
    drawRect(color = Color(0xFF101014))

    // Teal EL glow in center
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(Color(0xFF2DD4BF).copy(alpha = 0.25f), Color.Transparent),
            center = Offset(size.width * 0.5f, size.height * 0.5f),
            radius = size.width * 0.7f
        ),
        radius = size.width * 0.7f,
        center = Offset(size.width * 0.5f, size.height * 0.5f)
    )

    // Tactical armor cross-grid
    val grid = 32f
    var x = 0f
    while (x < size.width) {
        drawLine(
            color = Color(0xFF27272A).copy(alpha = 0.45f),
            start = Offset(x, 0f),
            end = Offset(x, size.height),
            strokeWidth = 1f
        )
        x += grid
    }
    var y = 0f
    while (y < size.height) {
        drawLine(
            color = Color(0xFF27272A).copy(alpha = 0.45f),
            start = Offset(0f, y),
            end = Offset(size.width, y),
            strokeWidth = 1f
        )
        y += grid
    }
}

/**
 * Pioneer Vintage Hi-Fi 1978 theme art:
 * Brushed silver faceplate texture with dual cobalt blue analog meter lamps.
 */
private fun DrawScope.drawPioneerSilverArt(skin: SkinTheme) {
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(
                Color(0xFF252A33),
                Color(0xFF333842),
                Color(0xFF1D2128)
            )
        )
    )

    // Dual VU meter cobalt glow lamps
    val leftMeter = Offset(size.width * 0.3f, size.height * 0.35f)
    val rightMeter = Offset(size.width * 0.7f, size.height * 0.35f)

    for (center in listOf(leftMeter, rightMeter)) {
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFF00E5FF).copy(alpha = 0.38f), Color.Transparent),
                center = center,
                radius = 120f
            ),
            radius = 120f,
            center = center
        )
        // Meter arc outline
        drawCircle(
            color = Color(0xFF67E8F9).copy(alpha = 0.35f),
            radius = 55f,
            center = center,
            style = Stroke(width = 1.5f)
        )
    }
}

/**
 * Mac OS 9 Platinum theme art:
 * Horizontal pinstripe brushed aluminum casing.
 */
private fun DrawScope.drawMacOs9PlatinumArt(skin: SkinTheme) {
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(
                Color(0xFF2E3136),
                Color(0xFF383B40),
                Color(0xFF232529)
            )
        )
    )

    // Horizontal classic Apple pinstripes
    var py = 0f
    while (py < size.height) {
        drawLine(
            color = Color.Black.copy(alpha = 0.25f),
            start = Offset(0f, py),
            end = Offset(size.width, py),
            strokeWidth = 1f
        )
        drawLine(
            color = Color(0xFF818894).copy(alpha = 0.15f),
            start = Offset(0f, py + 1f),
            end = Offset(size.width, py + 1f),
            strokeWidth = 1f
        )
        py += 4f
    }
}

/**
 * Generic / user-custom theme art fallback:
 * Dynamic ambient diagonal gradient mesh reflecting the skin's window, accent, and visualizer colors.
 */
private fun DrawScope.drawGenericThemeArt(skin: SkinTheme) {
    drawRect(
        brush = Brush.linearGradient(
            colors = listOf(
                skin.windowBg,
                skin.titleBarBg,
                skin.windowBg
            ),
            start = Offset(0f, 0f),
            end = Offset(size.width, size.height)
        )
    )

    // Accent light bloom in corner
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(skin.accentColor.copy(alpha = 0.28f), Color.Transparent),
            center = Offset(size.width * 0.8f, size.height * 0.25f),
            radius = size.width * 0.65f
        ),
        radius = size.width * 0.65f,
        center = Offset(size.width * 0.8f, size.height * 0.25f)
    )

    // Visualizer color glow in opposite corner
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(skin.visualizerColorStart.copy(alpha = 0.22f), Color.Transparent),
            center = Offset(size.width * 0.2f, size.height * 0.75f),
            radius = size.width * 0.65f
        ),
        radius = size.width * 0.65f,
        center = Offset(size.width * 0.2f, size.height * 0.75f)
    )
}
