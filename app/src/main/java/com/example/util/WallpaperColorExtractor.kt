package com.example.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.example.model.SkinTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class WallpaperPreset(
    val id: String,
    val name: String,
    val description: String,
    val primaryColor: Color,
    val accentColor: Color
)

object WallpaperColorExtractor {
    private const val TAG = "WallpaperColorExtractor"

    val retroPresets = listOf(
        WallpaperPreset(
            id = "preset_cyber_neon",
            name = "Cyber Neon Grid",
            description = "Deep synthwave purple with electric cyan and magenta horizon scanlines.",
            primaryColor = Color(0xFF1E0B36),
            accentColor = Color(0xFF00F5FF)
        ),
        WallpaperPreset(
            id = "preset_retro_hifi",
            name = "Retro 90s Hi-Fi",
            description = "Dark titanium chassis with warm vintage amber VU meter glow.",
            primaryColor = Color(0xFF181A1F),
            accentColor = Color(0xFFFFB800)
        ),
        WallpaperPreset(
            id = "preset_vaporwave",
            name = "Vaporwave Sunset",
            description = "Dusk indigo gradient with radiant hot pink and sunset orange.",
            primaryColor = Color(0xFF1B1438),
            accentColor = Color(0xFFFF3399)
        ),
        WallpaperPreset(
            id = "preset_matrix",
            name = "Monochrome Matrix",
            description = "Deep obsidian terminal with electric phosphor green digital glow.",
            primaryColor = Color(0xFF0D140E),
            accentColor = Color(0xFF39FF14)
        )
    )

    /**
     * Extracts dynamic palette colors from a wallpaper Bitmap to generate a full SkinTheme.
     * The Audio Nexus LCD background is kept 100% opaque black for crisp digital contrast.
     */
    fun extractSkinThemeFromBitmap(bitmap: Bitmap, themeName: String, wallpaperPath: String? = null): SkinTheme {
        // Downsample bitmap for fast color quantization
        val sampleW = 64
        val sampleH = 64
        val sampledBmp = if (bitmap.width > sampleW || bitmap.height > sampleH) {
            Bitmap.createScaledBitmap(bitmap, sampleW, sampleH, false)
        } else {
            bitmap
        }

        val pixels = IntArray(sampleW * sampleH)
        sampledBmp.getPixels(pixels, 0, sampleW, 0, 0, sampleW, sampleH)
        if (sampledBmp != bitmap && !sampledBmp.isRecycled) {
            sampledBmp.recycle()
        }

        var maxVibrancy = -1f
        var bestVibrantColor = android.graphics.Color.rgb(0, 245, 255) // Default electric cyan

        var dominantR = 0L
        var dominantG = 0L
        var dominantB = 0L
        var count = 0

        val hsv = FloatArray(3)
        for (color in pixels) {
            val a = (color ushr 24) and 0xFF
            if (a < 128) continue

            val r = (color ushr 16) and 0xFF
            val g = (color ushr 8) and 0xFF
            val b = color and 0xFF

            dominantR += r
            dominantG += g
            dominantB += b
            count++

            android.graphics.Color.colorToHSV(color, hsv)
            val sat = hsv[1]
            val value = hsv[2]

            // Score vibrancy: high saturation and bright value
            if (sat > 0.35f && value > 0.45f) {
                val vibrancy = sat * 0.6f + value * 0.4f
                if (vibrancy > maxVibrancy) {
                    maxVibrancy = vibrancy
                    bestVibrantColor = color
                }
            }
        }

        val avgR = if (count > 0) (dominantR / count).toInt() else 28
        val avgG = if (count > 0) (dominantG / count).toInt() else 30
        val avgB = if (count > 0) (dominantB / count).toInt() else 36

        // Darken dominant color to ensure chassis background is comfortable and controls are clear
        val darkChassisR = (avgR * 0.35f).toInt().coerceIn(16, 45)
        val darkChassisG = (avgG * 0.35f).toInt().coerceIn(18, 48)
        val darkChassisB = (avgB * 0.35f).toInt().coerceIn(24, 58)
        val windowBg = Color(darkChassisR, darkChassisG, darkChassisB)

        val titleBarR = (darkChassisR * 0.75f).toInt().coerceIn(10, 35)
        val titleBarG = (darkChassisG * 0.75f).toInt().coerceIn(12, 38)
        val titleBarB = (darkChassisB * 0.75f).toInt().coerceIn(16, 45)
        val titleBarBg = Color(titleBarR, titleBarG, titleBarB)

        val buttonR = (darkChassisR * 1.5f + 18).toInt().coerceIn(35, 75)
        val buttonG = (darkChassisG * 1.5f + 18).toInt().coerceIn(38, 78)
        val buttonB = (darkChassisB * 1.5f + 20).toInt().coerceIn(45, 90)
        val buttonBg = Color(buttonR, buttonG, buttonB)

        val accentColor = Color(bestVibrantColor)
        val buttonBorder = accentColor.copy(alpha = 0.65f)

        // Always keep LCD readout 100% black for sharp contrast
        val lcdBg = Color.Black
        val lcdTextPrimary = accentColor
        val lcdTextSecondary = accentColor.copy(alpha = 0.8f)
        val lcdTimeColor = accentColor

        return SkinTheme(
            id = "dynamic_${System.currentTimeMillis()}",
            name = themeName,
            description = "Dynamic palette extracted from $themeName",
            windowBg = windowBg,
            titleBarBg = titleBarBg,
            titleBarText = Color.White,
            lcdBg = lcdBg,
            lcdTextPrimary = lcdTextPrimary,
            lcdTextSecondary = lcdTextSecondary,
            lcdTimeColor = lcdTimeColor,
            buttonBg = buttonBg,
            buttonBorder = buttonBorder,
            buttonText = Color(0xFFF8FAFC),
            accentColor = accentColor,
            sliderThumbColor = accentColor,
            sliderTrackColor = titleBarBg,
            visualizerColorStart = accentColor,
            visualizerColorPeak = Color(0xFFFF3366),
            backgroundArtUrl = wallpaperPath
        )
    }

    /**
     * Imports a user-selected wallpaper from a Photo Picker URI, saves it locally,
     * and extracts its dynamic color theme.
     */
    suspend fun importWallpaperFromUri(
        context: Context,
        uri: Uri
    ): Result<Pair<File, SkinTheme>> = withContext(Dispatchers.IO) {
        try {
            var fileName = "Custom Wallpaper"
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && cursor.moveToFirst()) {
                    val name = cursor.getString(idx)
                    if (!name.isNullOrBlank()) {
                        fileName = name.substringBeforeLast(".")
                    }
                }
            }

            val inputStream = context.contentResolver.openInputStream(uri)
                ?: return@withContext Result.failure(Exception("Cannot open selected image"))

            val originalBmp = BitmapFactory.decodeStream(inputStream)
                ?: return@withContext Result.failure(Exception("Could not decode image format"))

            val wallpaperDir = File(context.filesDir, "custom_wallpapers").apply { mkdirs() }
            val outputFile = File(wallpaperDir, "wallpaper_${System.currentTimeMillis()}.png")

            // Scale down if image is excessively large (> 1440w) to conserve memory
            val maxDimension = 1440
            val scaledBmp = if (originalBmp.width > maxDimension || originalBmp.height > maxDimension) {
                val ratio = min(maxDimension.toFloat() / originalBmp.width, maxDimension.toFloat() / originalBmp.height)
                val targetW = (originalBmp.width * ratio).toInt()
                val targetH = (originalBmp.height * ratio).toInt()
                Bitmap.createScaledBitmap(originalBmp, targetW, targetH, true)
            } else {
                originalBmp
            }

            FileOutputStream(outputFile).use { fos ->
                scaledBmp.compress(Bitmap.CompressFormat.PNG, 95, fos)
            }

            val theme = extractSkinThemeFromBitmap(scaledBmp, fileName, outputFile.absolutePath)

            if (scaledBmp != originalBmp && !scaledBmp.isRecycled) scaledBmp.recycle()
            if (!originalBmp.isRecycled) originalBmp.recycle()

            Log.i(TAG, "Imported wallpaper: ${outputFile.absolutePath} with dynamic theme: ${theme.name}")
            Result.success(Pair(outputFile, theme))
        } catch (e: Exception) {
            Log.e(TAG, "Failed to import wallpaper: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * Generates a procedural retro wallpaper for one of the built-in presets.
     */
    suspend fun generatePresetWallpaper(
        context: Context,
        presetId: String
    ): Result<Pair<File, SkinTheme>> = withContext(Dispatchers.IO) {
        try {
            val preset = retroPresets.find { it.id == presetId } ?: retroPresets.first()
            val width = 1080
            val height = 1920

            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)

            val paint = Paint(Paint.ANTI_ALIAS_FLAG)

            // Background Gradient
            val bgGradient = when (preset.id) {
                "preset_cyber_neon" -> LinearGradient(
                    0f, 0f, 0f, height.toFloat(),
                    intArrayOf(
                        android.graphics.Color.rgb(18, 5, 36),
                        android.graphics.Color.rgb(42, 10, 75),
                        android.graphics.Color.rgb(10, 3, 24)
                    ),
                    floatArrayOf(0f, 0.65f, 1f),
                    Shader.TileMode.CLAMP
                )
                "preset_retro_hifi" -> LinearGradient(
                    0f, 0f, width.toFloat(), height.toFloat(),
                    intArrayOf(
                        android.graphics.Color.rgb(20, 22, 28),
                        android.graphics.Color.rgb(32, 35, 44),
                        android.graphics.Color.rgb(16, 17, 22)
                    ),
                    floatArrayOf(0f, 0.5f, 1f),
                    Shader.TileMode.CLAMP
                )
                "preset_vaporwave" -> LinearGradient(
                    0f, 0f, 0f, height.toFloat(),
                    intArrayOf(
                        android.graphics.Color.rgb(26, 15, 60),
                        android.graphics.Color.rgb(75, 20, 95),
                        android.graphics.Color.rgb(20, 8, 40)
                    ),
                    floatArrayOf(0f, 0.6f, 1f),
                    Shader.TileMode.CLAMP
                )
                else -> LinearGradient(
                    0f, 0f, 0f, height.toFloat(),
                    intArrayOf(
                        android.graphics.Color.rgb(8, 14, 10),
                        android.graphics.Color.rgb(16, 32, 20),
                        android.graphics.Color.rgb(5, 10, 6)
                    ),
                    floatArrayOf(0f, 0.5f, 1f),
                    Shader.TileMode.CLAMP
                )
            }

            paint.shader = bgGradient
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
            paint.shader = null

            // Gridlines / retro lines overlay
            paint.strokeWidth = 2f
            val gridColor = preset.accentColor.copy(alpha = 0.22f).toArgb()
            paint.color = gridColor

            val horizon = (height * 0.65f).toInt()
            // Perspective grid
            for (y in horizon until height step 45) {
                canvas.drawLine(0f, y.toFloat(), width.toFloat(), y.toFloat(), paint)
            }
            for (x in 0 until width step 90) {
                canvas.drawLine((width / 2).toFloat(), horizon.toFloat(), x.toFloat(), height.toFloat(), paint)
            }

            // Glow orb/sun on horizon
            val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = preset.accentColor.copy(alpha = 0.35f).toArgb()
            }
            canvas.drawCircle((width / 2).toFloat(), (horizon - 60).toFloat(), 180f, glowPaint)

            val wallpaperDir = File(context.filesDir, "custom_wallpapers").apply { mkdirs() }
            val outputFile = File(wallpaperDir, "${preset.id}.png")

            FileOutputStream(outputFile).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 95, fos)
            }

            val theme = extractSkinThemeFromBitmap(bitmap, preset.name, outputFile.absolutePath)
            if (!bitmap.isRecycled) bitmap.recycle()

            Result.success(Pair(outputFile, theme))
        } catch (e: Exception) {
            Log.e(TAG, "Failed to generate preset wallpaper: ${e.message}", e)
            Result.failure(e)
        }
    }
}
