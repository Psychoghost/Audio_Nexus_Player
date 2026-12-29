package com.example.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipInputStream
import kotlin.math.ceil
import kotlin.math.max

data class WallpaperExtractionResult(
    val file: File,
    val skinName: String,
    val width: Int,
    val height: Int,
    val originalAssetName: String
)

object WszWallpaperExtractor {
    private const val TAG = "WszWallpaperExtractor"

    /**
     * Extracts and scales the primary background/chassis artwork from a .wsz or .zip skin file
     * to native device screen resolution using clean nearest-neighbor pixel-sharp scaling.
     */
    suspend fun extractDeviceResolutionWallpaper(
        context: Context,
        uri: Uri
    ): Result<WallpaperExtractionResult> = withContext(Dispatchers.IO) {
        try {
            var skinDisplayName = "Audio Nexus Wallpaper"
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIndex >= 0 && cursor.moveToFirst()) {
                    val raw = cursor.getString(nameIndex)
                    if (!raw.isNullOrBlank()) {
                        skinDisplayName = raw.replace(".wsz", "", ignoreCase = true)
                            .replace(".zip", "", ignoreCase = true)
                            .replace("_", " ")
                    }
                }
            }

            val inputStream = context.contentResolver.openInputStream(uri)
                ?: return@withContext Result.failure(Exception("Cannot open WSZ skin file"))

            val zipBytes = inputStream.use { it.readBytes() }
            val extractedBitmaps = mutableMapOf<String, ByteArray>()

            ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    val name = entry.name.substringAfterLast("/").substringAfterLast("\\").lowercase()
                    if (name.endsWith(".bmp") || name.endsWith(".png") || name.endsWith(".jpg") || name.endsWith(".jpeg")) {
                        val buffer = ByteArrayOutputStream()
                        val chunk = ByteArray(4096)
                        var read: Int
                        while (zis.read(chunk).also { read = it } != -1) {
                            buffer.write(chunk, 0, read)
                        }
                        extractedBitmaps[name] = buffer.toByteArray()
                    }
                    entry = zis.nextEntry
                }
            }

            if (extractedBitmaps.isEmpty()) {
                return@withContext Result.failure(Exception("No image assets (.bmp, .png) found inside this WSZ archive"))
            }

            // Prioritize the best background graphic asset:
            // 1. Explicit background/wallpaper bitmaps
            // 2. MAIN.BMP (the classic Audio Nexus main window chassis)
            // 3. PLEDIT.BMP (the playlist window chassis)
            // 4. Any other large bitmap
            val candidateKey = extractedBitmaps.keys.firstOrNull { it.contains("wallpaper") || it.contains("background") || it.contains("backdrop") }
                ?: extractedBitmaps.keys.firstOrNull { it == "main.bmp" }
                ?: extractedBitmaps.keys.firstOrNull { it == "pledit.bmp" }
                ?: extractedBitmaps.keys.firstOrNull { it == "titlebar.bmp" }
                ?: extractedBitmaps.keys.maxByOrNull { extractedBitmaps[it]?.size ?: 0 }
                ?: extractedBitmaps.keys.first()

            val rawBytes = extractedBitmaps[candidateKey]
                ?: return@withContext Result.failure(Exception("Failed to read candidate image $candidateKey"))

            val decodeOpts = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val originalBmp = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOpts)
                ?: return@withContext Result.failure(Exception("Unable to decode $candidateKey as a valid bitmap"))

            // Obtain target device display metrics
            val dm = context.resources.displayMetrics
            val deviceWidth = max(dm.widthPixels, 1080)
            val deviceHeight = max(dm.heightPixels, 1920)

            val w0 = originalBmp.width
            val h0 = originalBmp.height

            // Calculate integer scale factor to ensure pixel-sharp retro rendering with no blur
            val scaleX = ceil(deviceWidth.toFloat() / w0.toFloat()).toInt().coerceAtLeast(1)
            val scaleY = ceil(deviceHeight.toFloat() / h0.toFloat()).toInt().coerceAtLeast(1)
            val integerScale = max(scaleX, scaleY)

            val upscaledW = w0 * integerScale
            val upscaledH = h0 * integerScale

            // Nearest-neighbor upscale (filter = false)
            val scaledBmp = Bitmap.createScaledBitmap(originalBmp, upscaledW, upscaledH, false)

            // Compose onto target device-resolution canvas (center-cropped)
            val deviceBmp = Bitmap.createBitmap(deviceWidth, deviceHeight, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(deviceBmp)
            val paint = Paint().apply {
                isFilterBitmap = false
                isDither = false
            }

            val left = (deviceWidth - upscaledW) / 2
            val top = (deviceHeight - upscaledH) / 2
            canvas.drawBitmap(scaledBmp, left.toFloat(), top.toFloat(), paint)

            // Persist device-resolution wallpaper into app storage
            val wallpaperDir = File(context.filesDir, "wsz_wallpapers").apply { mkdirs() }
            val outputFile = File(wallpaperDir, "wallpaper_${System.currentTimeMillis()}.png")

            FileOutputStream(outputFile).use { fos ->
                deviceBmp.compress(Bitmap.CompressFormat.PNG, 100, fos)
            }

            // Cleanup bitmaps
            if (scaledBmp != originalBmp && !scaledBmp.isRecycled) scaledBmp.recycle()
            if (!originalBmp.isRecycled) originalBmp.recycle()
            if (!deviceBmp.isRecycled) deviceBmp.recycle()

            Log.i(TAG, "Successfully extracted and scaled WSZ wallpaper to ${deviceWidth}x$deviceHeight: ${outputFile.absolutePath}")

            Result.success(
                WallpaperExtractionResult(
                    file = outputFile,
                    skinName = skinDisplayName,
                    width = deviceWidth,
                    height = deviceHeight,
                    originalAssetName = candidateKey.uppercase()
                )
            )
        } catch (e: Exception) {
            Log.e(TAG, "Error extracting WSZ wallpaper: ${e.message}", e)
            Result.failure(e)
        }
    }
}
