package com.example.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.example.data.StationRepository
import com.example.model.DownloadableSkin
import com.example.model.SkinTheme
import com.example.model.withAdaptiveButtons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream

/**
 * Audio Nexus Classic Skin Engine (.wsz / .zip package parser and renderer).
 *
 * Implements full support for Audio Nexus classic skins:
 * - Unpacks .wsz ZIP archives
 * - Parses VISCOLOR.TXT (24 spectrum and oscilloscope RGB palette lines)
 * - Parses PLEDIT.TXT (playlist editor text & background configurations)
 * - Decodes faceplate bitmaps (MAIN.BMP, TITLEBAR.BMP, CBUTTONS.BMP)
 * - Samples authentic color schemes directly from original Audio Nexus bitmaps
 * - Persists extracted faceplate art for background layering
 *
 * Crucially preserves all modern Android UI buttons and accessible touch targets
 * without breaking transport or navigation controls.
 */
object AudioNexusSkinEngine {

    private const val TAG = "AudioNexusSkinEngine"

    data class ParsedVisColors(
        val hexList: List<String>,
        val bgColor: Color,
        val peakColor: Color,
        val baseColor: Color,
        val capColor: Color,
        val oscColor: Color
    )

    data class ParsedPleditColors(
        val normalText: Color?,
        val currentText: Color?,
        val normalBg: Color?,
        val selectedBg: Color?
    )

    /**
     * Parse an incoming Audio Nexus .wsz / .zip input stream into a complete SkinTheme.
     */
    suspend fun parseWszStream(
        context: Context,
        inputStream: InputStream,
        skinName: String,
        skinId: String = "wsz_${System.currentTimeMillis()}"
    ): SkinTheme = withContext(Dispatchers.IO) {
        var visColors: ParsedVisColors? = null
        var pleditColors: ParsedPleditColors? = null
        var mainBitmap: Bitmap? = null
        var titlebarBitmap: Bitmap? = null
        var cbuttonsBitmap: Bitmap? = null

        try {
            val zis = ZipInputStream(inputStream)
            var entry: ZipEntry? = zis.nextEntry

            while (entry != null) {
                val entryName = entry.name.lowercase(Locale.US)
                val fileName = File(entryName).name.lowercase(Locale.US)

                val buffer = ByteArrayOutputStream()
                val chunk = ByteArray(4096)
                var bytesRead: Int
                while (zis.read(chunk).also { bytesRead = it } != -1) {
                    buffer.write(chunk, 0, bytesRead)
                }
                val fileBytes = buffer.toByteArray()

                when {
                    fileName == "viscolor.txt" -> {
                        visColors = parseVisColorTxt(String(fileBytes, Charsets.ISO_8859_1))
                    }
                    fileName == "pledit.txt" -> {
                        pleditColors = parsePleditTxt(String(fileBytes, Charsets.ISO_8859_1))
                    }
                    fileName == "main.bmp" || fileName == "main.png" -> {
                        mainBitmap = BitmapFactory.decodeByteArray(fileBytes, 0, fileBytes.size)
                    }
                    fileName == "titlebar.bmp" || fileName == "titlebar.png" -> {
                        titlebarBitmap = BitmapFactory.decodeByteArray(fileBytes, 0, fileBytes.size)
                    }
                    fileName == "cbuttons.bmp" || fileName == "cbuttons.png" -> {
                        cbuttonsBitmap = BitmapFactory.decodeByteArray(fileBytes, 0, fileBytes.size)
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
            zis.close()
        } catch (e: Exception) {
            Log.w(TAG, "Exception parsing wsz package: ${e.message}")
        }

        // Save extracted main faceplate to internal files storage for background art
        var savedMainArtPath: String? = null
        if (mainBitmap != null) {
            try {
                val skinDir = File(context.filesDir, "skins/$skinId")
                if (!skinDir.exists()) skinDir.mkdirs()
                val artFile = File(skinDir, "main_faceplate.png")
                FileOutputStream(artFile).use { out ->
                    mainBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                savedMainArtPath = "file://${artFile.absolutePath}"
            } catch (e: Exception) {
                Log.w(TAG, "Failed to persist main faceplate bitmap: ${e.message}")
            }
        }

        // Sample authentic UI colors from extracted faceplate bitmaps and parsed configs
        val sampled = sampleSkinColors(mainBitmap, titlebarBitmap, cbuttonsBitmap, visColors, pleditColors)

        SkinTheme(
            id = skinId,
            name = skinName,
            description = "Audio Nexus Classic .wsz Skin Engine • $skinName",
            windowBg = sampled.windowBg,
            titleBarBg = sampled.titleBarBg,
            titleBarText = sampled.titleBarText,
            lcdBg = sampled.lcdBg,
            lcdTextPrimary = sampled.lcdTextPrimary,
            lcdTextSecondary = sampled.lcdTextSecondary,
            lcdTimeColor = sampled.lcdTimeColor,
            buttonBg = sampled.buttonBg,
            buttonBorder = sampled.buttonBorder,
            buttonText = sampled.buttonText,
            accentColor = sampled.accentColor,
            sliderThumbColor = sampled.sliderThumbColor,
            sliderTrackColor = sampled.sliderTrackColor,
            visualizerColorStart = sampled.visualizerColorStart,
            visualizerColorPeak = sampled.visualizerColorPeak,
            backgroundArtUrl = savedMainArtPath,
            visColorsHex = visColors?.hexList
        ).withAdaptiveButtons()
    }

    /**
     * Import a local Audio Nexus skin (.wsz or .zip) from an Android content URI (e.g. from file picker).
     */
    suspend fun importLocalSkinFile(context: Context, uri: Uri): Result<SkinTheme> = withContext(Dispatchers.IO) {
        try {
            var displayName = "Imported Audio Nexus Skin"
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIndex >= 0 && cursor.moveToFirst()) {
                    val raw = cursor.getString(nameIndex)
                    if (!raw.isNullOrBlank()) {
                        displayName = raw.replace(".wsz", "", ignoreCase = true)
                            .replace(".zip", "", ignoreCase = true)
                            .replace("_", " ")
                    }
                }
            }

            val inputStream = context.contentResolver.openInputStream(uri)
                ?: return@withContext Result.failure(Exception("Cannot read skin file"))

            val skinId = "local_wsz_${System.currentTimeMillis()}"
            val theme = parseWszStream(context, inputStream, displayName, skinId)

            StationRepository.getInstance(context).saveCustomTheme(theme)
            Result.success(theme)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to import local skin: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * Download and unpack an Audio Nexus skin package directly from a URL (e.g. skins.webamp.org or archive.org).
     */
    suspend fun downloadWebampSkin(
        context: Context,
        urlStr: String,
        skinName: String
    ): Result<SkinTheme> = withContext(Dispatchers.IO) {
        try {
            // Sanitize or resolve direct wsz URL if Webamp museum permalink was provided
            val directUrl = resolveWebampDirectDownloadUrl(urlStr)

            val url = URL(directUrl)
            val connection = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 12000
                setRequestProperty("User-Agent", "AudioNexus-SkinEngine/8.0 (Android Hi-Fi)")
                instanceFollowRedirects = true
            }

            val bytes = connection.inputStream.use { it.readBytes() }
            val skinId = "webamp_${System.currentTimeMillis()}"
            val theme = parseWszStream(context, ByteArrayInputStream(bytes), skinName, skinId)

            StationRepository.getInstance(context).saveCustomTheme(theme)
            Result.success(theme)
        } catch (e: Exception) {
            Log.e(TAG, "Webamp download failed for $urlStr: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * Resolves standard skins.webamp.org / archive.org direct .wsz download endpoints.
     */
    private fun resolveWebampDirectDownloadUrl(inputUrl: String): String {
        var trimmed = inputUrl.trim()
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
            trimmed = "https://$trimmed"
        }

        // Online skins storage: Internet Archive classic skins repository
        // Or direct skin file download endpoint
        if (trimmed.contains("skins.webamp.org/skin/")) {
            val md5 = trimmed.substringAfter("skins.webamp.org/skin/").substringBefore("/").trim()
            if (md5.length >= 20) {
                return "https://api.webamp.org/skins/$md5/download"
            }
        }
        return trimmed
    }

    /**
     * Parses VISCOLOR.TXT into the 24 classic Audio Nexus visualizer colors.
     * Line 0: Background
     * Line 1: Zero-line dot
     * Lines 2-17 (16 steps): Spectrum gradient from peak (2) to base (17)
     * Line 18: Peak cap marker
     * Lines 19-23: Oscilloscope wave steps
     */
    fun parseVisColorTxt(content: String): ParsedVisColors? {
        val lines = content.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith(";") && !it.startsWith("//") }

        if (lines.isEmpty()) return null

        val colorsList = mutableListOf<String>()
        val parsedColors = mutableListOf<Color>()

        for (line in lines) {
            val tokens = line.split(Regex("[,;\\s]+")).filter { it.isNotBlank() }
            if (tokens.size >= 3) {
                val r = tokens[0].toIntOrNull()?.coerceIn(0, 255) ?: 0
                val g = tokens[1].toIntOrNull()?.coerceIn(0, 255) ?: 0
                val b = tokens[2].toIntOrNull()?.coerceIn(0, 255) ?: 0
                colorsList.add(String.format(Locale.US, "#%02X%02X%02X", r, g, b))
                parsedColors.add(Color(r, g, b))
            }
        }

        if (parsedColors.size < 18) return null

        val bgColor = parsedColors.getOrElse(0) { Color(0xFF000000) }
        val peakColor = parsedColors.getOrElse(2) { Color(0xFFFF3B30) }
        val baseColor = parsedColors.getOrElse(17) { Color(0xFF00FF66) }
        val capColor = parsedColors.getOrElse(18) { Color(0xFFFFCC00) }
        val oscColor = parsedColors.getOrElse(19) { Color(0xFF00FF66) }

        return ParsedVisColors(
            hexList = colorsList,
            bgColor = bgColor,
            peakColor = peakColor,
            baseColor = baseColor,
            capColor = capColor,
            oscColor = oscColor
        )
    }

    /**
     * Parses PLEDIT.TXT colors.
     */
    fun parsePleditTxt(content: String): ParsedPleditColors {
        var normalText: Color? = null
        var currentText: Color? = null
        var normalBg: Color? = null
        var selectedBg: Color? = null

        for (line in content.lines()) {
            val trimmed = line.trim()
            if (trimmed.startsWith(";") || trimmed.startsWith("[")) continue
            val parts = trimmed.split("=")
            if (parts.size == 2) {
                val key = parts[0].trim().lowercase(Locale.US)
                val colorVal = parseColorString(parts[1].trim())
                when (key) {
                    "normal" -> normalText = colorVal
                    "current" -> currentText = colorVal
                    "normalbg" -> normalBg = colorVal
                    "selectedbg" -> selectedBg = colorVal
                }
            }
        }
        return ParsedPleditColors(normalText, currentText, normalBg, selectedBg)
    }

    private fun parseColorString(str: String): Color? {
        val s = str.trim()
        return try {
            if (s.startsWith("#")) {
                Color(android.graphics.Color.parseColor(s))
            } else {
                val tokens = s.split(Regex("[,;\\s]+")).filter { it.isNotBlank() }
                if (tokens.size >= 3) {
                    val r = tokens[0].toInt().coerceIn(0, 255)
                    val g = tokens[1].toInt().coerceIn(0, 255)
                    val b = tokens[2].toInt().coerceIn(0, 255)
                    Color(r, g, b)
                } else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private data class SampledColors(
        val windowBg: Color,
        val titleBarBg: Color,
        val titleBarText: Color,
        val lcdBg: Color,
        val lcdTextPrimary: Color,
        val lcdTextSecondary: Color,
        val lcdTimeColor: Color,
        val buttonBg: Color,
        val buttonBorder: Color,
        val buttonText: Color,
        val accentColor: Color,
        val sliderThumbColor: Color,
        val sliderTrackColor: Color,
        val visualizerColorStart: Color,
        val visualizerColorPeak: Color
    )

    /**
     * Samples the authentic color palette from MAIN.BMP, TITLEBAR.BMP, CBUTTONS.BMP, and VISCOLOR.TXT.
     */
    private fun sampleSkinColors(
        mainBmp: Bitmap?,
        titlebarBmp: Bitmap?,
        cbuttonsBmp: Bitmap?,
        visColors: ParsedVisColors?,
        pleditColors: ParsedPleditColors?
    ): SampledColors {
        // Fallback default Audio Nexus classic colors
        val defWinBg = Color(0xFF24262E)
        val defTitleBg = Color(0xFF1B1D24)
        val defTitleText = Color(0xFF00FF66)
        val defLcdBg = Color(0xFF060907)
        val defLcdText = Color(0xFF00FF66)
        val defBtnBg = Color(0xFF383C48)
        val defBtnBorder = Color(0xFF545A6B)
        val defBtnText = Color(0xFFE2E8F0)
        val defAccent = Color(0xFFFFB800)

        var winBg = defWinBg
        var titleBg = defTitleBg
        var titleText = defTitleText
        var lcdBg = defLcdBg
        var btnBg = defBtnBg
        var btnBorder = defBtnBorder
        var btnText = defBtnText

        if (mainBmp != null) {
            val w = mainBmp.width
            val h = mainBmp.height

            // Sample window chassis background (lower left chassis area)
            winBg = getPixelSafe(mainBmp, (w * 0.1f).toInt(), (h * 0.85f).toInt(), defWinBg)

            // Sample title bar background (top left)
            titleBg = getPixelSafe(mainBmp, (w * 0.1f).toInt(), (h * 0.05f).toInt(), defTitleBg)

            // Sample LCD background area (middle left inside screen cutout)
            lcdBg = getPixelSafe(mainBmp, (w * 0.2f).toInt(), (h * 0.35f).toInt(), defLcdBg)

            // Sample button face area
            btnBg = getPixelSafe(mainBmp, (w * 0.3f).toInt(), (h * 0.85f).toInt(), defBtnBg)
            btnBorder = getPixelSafe(mainBmp, (w * 0.3f).toInt() - 2, (h * 0.85f).toInt() - 2, defBtnBorder)
        }

        if (titlebarBmp != null) {
            // Sample titlebar text/accent color from active titlebar
            titleText = getPixelSafe(titlebarBmp, (titlebarBmp.width * 0.3f).toInt(), (titlebarBmp.height * 0.15f).toInt(), defTitleText)
        }

        if (cbuttonsBmp != null) {
            // Sample transport button face and text
            btnBg = getPixelSafe(cbuttonsBmp, 10, 10, btnBg)
            btnText = getPixelSafe(cbuttonsBmp, 11, 10, defBtnText)
        }

        // Apply authentic VISCOLOR.TXT overrides when present
        val visPeak = visColors?.peakColor ?: Color(0xFFFF3B30)
        val visStart = visColors?.baseColor ?: Color(0xFF00FF66)
        val visCap = visColors?.capColor ?: Color(0xFFFFD166)

        val lcdTextPrimary = visColors?.baseColor ?: pleditColors?.normalText ?: defLcdText
        val lcdTimeColor = visColors?.capColor ?: visColors?.peakColor ?: defAccent
        val accentColor = visColors?.capColor ?: visPeak

        val resolvedTitleText = if (titleText == titleBg) visStart else titleText
        val resolvedBtnText = if (btnText == btnBg) {
            pleditColors?.normalText ?: resolvedTitleText ?: defBtnText
        } else {
            btnText
        }

        return SampledColors(
            windowBg = winBg,
            titleBarBg = titleBg,
            titleBarText = resolvedTitleText,
            lcdBg = visColors?.bgColor ?: lcdBg,
            lcdTextPrimary = lcdTextPrimary,
            lcdTextSecondary = lcdTextPrimary.copy(alpha = 0.75f),
            lcdTimeColor = lcdTimeColor,
            buttonBg = btnBg,
            buttonBorder = btnBorder,
            buttonText = resolvedBtnText,
            accentColor = accentColor,
            sliderThumbColor = accentColor,
            sliderTrackColor = titleBg,
            visualizerColorStart = visStart,
            visualizerColorPeak = visPeak
        )
    }

    private fun getPixelSafe(bitmap: Bitmap, x: Int, y: Int, defaultColor: Color): Color {
        return try {
            val clampedX = x.coerceIn(0, bitmap.width - 1)
            val clampedY = y.coerceIn(0, bitmap.height - 1)
            val p = bitmap.getPixel(clampedX, clampedY)
            Color(p)
        } catch (_: Exception) {
            defaultColor
        }
    }
}
