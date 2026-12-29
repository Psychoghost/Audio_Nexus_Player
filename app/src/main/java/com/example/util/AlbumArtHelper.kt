package com.example.util

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.Log
import android.util.LruCache
import android.util.Size
import com.example.model.AudioTrackItem
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Collections
import java.util.HashSet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.cos
import kotlin.math.sin

object AlbumArtHelper {
    private const val TAG = "AlbumArtHelper"
    private const val DEFAULT_TARGET_SIZE = 160

    // Cache of decoded & styled real album art bitmaps (sized to hold plenty of thumbnails during fast scroll)
    private val memoryCache = object : LruCache<String, Bitmap>(200) {
        override fun sizeOf(key: String, value: Bitmap): Int {
            return 1 // count by entries
        }
    }

    // Shared cache for generated vinyl / radio / bundled placeholders so 450 tracks don't duplicate bitmaps
    private val fallbackCache = object : LruCache<String, Bitmap>(48) {
        override fun sizeOf(key: String, value: Bitmap): Int = 1
    }

    // Bounded negative cache for tracks already verified to have no embedded album art
    private val noEmbeddedArtCache = object : LruCache<String, Boolean>(2000) {
        override fun sizeOf(key: String, value: Boolean): Int = 1
    }

    private val networkArtCache = object : LruCache<String, Bitmap>(48) {
        override fun sizeOf(key: String, value: Bitmap): Int = 1
    }

    private val pendingDownloads = Collections.synchronizedSet(HashSet<String>())
    private val downloadScope = CoroutineScope(Dispatchers.IO)

    @OptIn(ExperimentalCoroutinesApi::class)
    private val ioArtDispatcher = Dispatchers.IO.limitedParallelism(3)

    private fun buildCacheKey(track: AudioTrackItem?, targetSize: Int): String {
        return if (track != null) {
            "${track.id}_${track.artworkUri ?: ""}_${track.format}_${targetSize}"
        } else {
            "idle_default_${targetSize}"
        }
    }

    private fun buildFallbackKey(track: AudioTrackItem?, targetSize: Int): String {
        return when {
            track == null -> "idle_${targetSize}"
            isNewCityTrack(track) -> "newcity_${targetSize}"
            track.isStream -> "radio_${track.title.take(14).uppercase()}_${targetSize}"
            else -> "vinyl_${track.format}_${targetSize}"
        }
    }

    fun isNewCityTrack(track: AudioTrackItem?): Boolean {
        if (track == null) return false
        return track.id == "stream_newcity_radio" ||
            track.uri.contains("18246") ||
            track.title.contains("NewCity", ignoreCase = true) ||
            track.artworkUri?.contains("newcityradio", ignoreCase = true) == true
    }

    /**
     * Pure in-memory cache lookup (0ms, zero I/O). Returns null if not yet cached.
     */
    fun getCachedAlbumArtBitmap(
        track: AudioTrackItem?,
        targetSize: Int = DEFAULT_TARGET_SIZE
    ): Bitmap? {
        return memoryCache.get(buildCacheKey(track, targetSize))
    }

    /**
     * Returns whether we already have resolved artwork (or confirmed no embedded art exists)
     * so scrolling rows avoid launching redundant IO coroutines.
     */
    fun isArtworkResolved(
        track: AudioTrackItem?,
        targetSize: Int = DEFAULT_TARGET_SIZE
    ): Boolean {
        if (track == null) return true
        if (memoryCache.get(buildCacheKey(track, targetSize)) != null) return true
        if (isNewCityTrack(track)) return true
        if (track.isStream && track.artworkUri.isNullOrBlank()) return true
        if (track.artworkUri.isNullOrBlank() && noEmbeddedArtCache.get(track.uri) == true) return true
        return false
    }

    /**
     * Non-blocking instant placeholder/fallback bitmap for UI composition.
     * NEVER performs ContentResolver queries, MediaMetadataRetriever, or disk/network I/O.
     */
    fun getInstantPlaceholderBitmap(
        context: Context,
        track: AudioTrackItem?,
        targetSize: Int = DEFAULT_TARGET_SIZE
    ): Bitmap {
        memoryCache.get(buildCacheKey(track, targetSize))?.let { return it }

        val fallbackKey = buildFallbackKey(track, targetSize)
        fallbackCache.get(fallbackKey)?.let { return it }

        var rawBitmap: Bitmap? = null
        if (track != null && isNewCityTrack(track)) {
            try {
                val resId = context.resources.getIdentifier("ic_newcity_radio", "drawable", context.packageName)
                if (resId != 0) {
                    rawBitmap = BitmapFactory.decodeResource(context.resources, resId)
                }
            } catch (_: Throwable) {}
        }

        val generated = when {
            rawBitmap != null -> createRoundedAndFramedArtwork(rawBitmap, targetSize)
            track?.isStream == true -> generateRadioStationArtwork(track, targetSize)
            else -> generateRetroVinylArtwork(track, targetSize)
        }
        fallbackCache.put(fallbackKey, generated)
        return generated
    }

    /**
     * Asynchronous, cancellation-aware artwork loader for Compose LazyColumn/UI.
     * Runs all ContentResolver / MediaMetadataRetriever / disk decoding off the Main Thread.
     */
    suspend fun loadAlbumArtBitmapAsync(
        context: Context,
        track: AudioTrackItem?,
        targetSize: Int = DEFAULT_TARGET_SIZE
    ): Bitmap {
        val cacheKey = buildCacheKey(track, targetSize)
        memoryCache.get(cacheKey)?.let { return it }

        if (track == null || isNewCityTrack(track) || (track.isStream && track.artworkUri.isNullOrBlank())) {
            return getInstantPlaceholderBitmap(context, track, targetSize)
        }

        if (track.artworkUri.isNullOrBlank() && noEmbeddedArtCache.get(track.uri) == true) {
            return getInstantPlaceholderBitmap(context, track, targetSize)
        }

        return withContext(ioArtDispatcher) {
            currentCoroutineContext().ensureActive()
            memoryCache.get(cacheKey)?.let { return@withContext it }
            try {
                getAlbumArtBitmap(context.applicationContext, track, targetSize)
            } catch (t: Throwable) {
                if (t is kotlinx.coroutines.CancellationException) throw t
                getInstantPlaceholderBitmap(context.applicationContext, track, targetSize)
            }
        }
    }

    /**
     * Loads a high-quality, appropriately scaled & rounded album art bitmap for a track or radio station.
     * Guaranteed never to return null and safe against IPC binder overflow.
     * Completely non-blocking: never performs synchronous network I/O on the main thread.
     */
    fun getAlbumArtBitmap(
        context: Context,
        track: AudioTrackItem?,
        targetSize: Int = DEFAULT_TARGET_SIZE
    ): Bitmap {
        val cacheKey = buildCacheKey(track, targetSize)
        memoryCache.get(cacheKey)?.let { return it }

        var rawBitmap: Bitmap? = null

        if (track != null) {
            // Priority: Official bundled station icon for NewCity Radio (instant, 0ms latency)
            if (isNewCityTrack(track)) {
                val fallback = getInstantPlaceholderBitmap(context, track, targetSize)
                memoryCache.put(cacheKey, fallback)
                return fallback
            }

            if (track.isStream) {
                // Radio streams: NEVER call ContentResolver or MediaMetadataRetriever (prevents UI freeze)
                if (!track.artworkUri.isNullOrBlank()) {
                    rawBitmap = loadFromArtworkUri(context, track.artworkUri, targetSize)
                }
            } else if (track.artworkUri.isNullOrBlank() && noEmbeddedArtCache.get(track.uri) == true) {
                val fallback = getInstantPlaceholderBitmap(context, track, targetSize)
                memoryCache.put(cacheKey, fallback)
                return fallback
            } else {
                // Strategy 1: Explicit artworkUri from M3U tvg-logo or XSPF image
                if (!track.artworkUri.isNullOrBlank()) {
                    rawBitmap = loadFromArtworkUri(context, track.artworkUri, targetSize)
                }

                // Strategy 2: ContentResolver.loadThumbnail for API 29+ content URIs
                if (rawBitmap == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && track.uri.startsWith("content://")) {
                    try {
                        val uri = Uri.parse(track.uri)
                        rawBitmap = context.contentResolver.loadThumbnail(
                            uri,
                            Size(targetSize, targetSize),
                            null
                        )
                    } catch (_: Throwable) {}
                }

                // Strategy 3: MediaMetadataRetriever embeddedPicture (local files only!)
                if (rawBitmap == null && track.uri.isNotBlank() && !track.uri.startsWith("http://") && !track.uri.startsWith("https://")) {
                    var retriever: MediaMetadataRetriever? = null
                    try {
                        retriever = MediaMetadataRetriever()
                        val uriStr = track.uri
                        if (uriStr.startsWith("content://")) {
                            retriever.setDataSource(context, Uri.parse(uriStr))
                        } else if (uriStr.startsWith("file://")) {
                            retriever.setDataSource(uriStr.removePrefix("file://"))
                        } else if (uriStr.startsWith("/")) {
                            retriever.setDataSource(uriStr)
                        }

                        val pictureBytes = retriever.embeddedPicture
                        if (pictureBytes != null && pictureBytes.isNotEmpty()) {
                            val boundsOptions = BitmapFactory.Options().apply {
                                inJustDecodeBounds = true
                            }
                            BitmapFactory.decodeByteArray(pictureBytes, 0, pictureBytes.size, boundsOptions)

                            val sampleOptions = BitmapFactory.Options().apply {
                                inSampleSize = calculateInSampleSize(boundsOptions, targetSize, targetSize)
                                inJustDecodeBounds = false
                                inPreferredConfig = Bitmap.Config.ARGB_8888
                            }
                            rawBitmap = BitmapFactory.decodeByteArray(pictureBytes, 0, pictureBytes.size, sampleOptions)
                        }
                    } catch (e: Throwable) {
                        Log.d(TAG, "MediaMetadataRetriever picture not available: ${e.message}")
                    } finally {
                        try {
                            retriever?.release()
                        } catch (_: Throwable) {}
                    }
                }

                // Strategy 4: MediaStore album art URI fallback for content IDs
                if (rawBitmap == null && track.uri.startsWith("content://media/external/audio/media/")) {
                    try {
                        val mediaId = track.uri.substringAfterLast("/").toLongOrNull()
                        if (mediaId != null) {
                            val albumArtUri = Uri.parse("content://media/external/audio/albumart")
                            val artUri = ContentUris.withAppendedId(albumArtUri, mediaId)
                            val stream: InputStream? = context.contentResolver.openInputStream(artUri)
                            stream?.use { input ->
                                rawBitmap = BitmapFactory.decodeStream(input)
                            }
                        }
                    } catch (_: Throwable) {}
                }

                if (rawBitmap == null && track.artworkUri.isNullOrBlank() && track.uri.isNotBlank()) {
                    noEmbeddedArtCache.put(track.uri, true)
                }
            }
        }

        // Strategy 5: Format final bitmap or reuse shared fallback artwork
        val finalBitmap = if (rawBitmap != null) {
            createRoundedAndFramedArtwork(rawBitmap, targetSize)
        } else {
            getInstantPlaceholderBitmap(context, track, targetSize)
        }

        memoryCache.put(cacheKey, finalBitmap)
        return finalBitmap
    }

    private fun loadFromArtworkUri(context: Context, artUriStr: String, targetSize: Int): Bitmap? {
        return try {
            if (artUriStr.startsWith("content://") || artUriStr.startsWith("file://")) {
                val stream = context.contentResolver.openInputStream(Uri.parse(artUriStr))
                stream?.use { BitmapFactory.decodeStream(it) }
            } else if (artUriStr.startsWith("http://") || artUriStr.startsWith("https://")) {
                val cached = networkArtCache.get(artUriStr)
                if (cached != null) {
                    return cached
                }
                // Immediate fallback to bundled official logo for NewCity Radio
                if (artUriStr.contains("newcityradio")) {
                    try {
                        val resId = context.resources.getIdentifier("ic_newcity_radio", "drawable", context.packageName)
                        if (resId != 0) {
                            val bmp = BitmapFactory.decodeResource(context.resources, resId)
                            if (bmp != null) {
                                networkArtCache.put(artUriStr, bmp)
                                return bmp
                            }
                        }
                    } catch (_: Throwable) {}
                }
                // Asynchronously fetch web image on IO dispatcher so main thread NEVER blocks or freezes!
                if (pendingDownloads.add(artUriStr)) {
                    downloadScope.launch {
                        try {
                            val url = URL(artUriStr)
                            val conn = (url.openConnection() as HttpURLConnection).apply {
                                connectTimeout = 4000
                                readTimeout = 4000
                                instanceFollowRedirects = true
                                setRequestProperty("User-Agent", "AudioNexus/6.0")
                            }
                            val bmp = conn.inputStream.use { BitmapFactory.decodeStream(it) }
                            if (bmp != null) {
                                networkArtCache.put(artUriStr, bmp)
                                memoryCache.evictAll()
                            }
                        } catch (e: Throwable) {
                            Log.d(TAG, "Asynchronous artwork download failed: ${e.message}")
                        } finally {
                            pendingDownloads.remove(artUriStr)
                        }
                    }
                }
                null
            } else {
                null
            }
        } catch (e: Throwable) {
            Log.d(TAG, "Could not load image from artworkUri $artUriStr: ${e.message}")
            null
        }
    }

    /**
     * Generates a sleek, dedicated Broadcast Radio Station Artwork with live antenna tower,
     * radio frequency waves, and station call sign.
     */
    fun generateRadioStationArtwork(track: AudioTrackItem, size: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val w = size.toFloat()
        val h = size.toFloat()
        val cx = w / 2f
        val cy = h / 2f
        val cornerRadius = size * 0.12f

        // Dark obsidian radio receiver chassis
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#06090E")
        }
        val bgRect = RectF(0f, 0f, w, h)
        canvas.drawRoundRect(bgRect, cornerRadius, cornerRadius, bgPaint)

        // Neon Cyan Border
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = size * 0.03f
            color = Color.parseColor("#00E5FF")
        }
        canvas.drawRoundRect(bgRect, cornerRadius, cornerRadius, borderPaint)

        // Radio Frequency Grid lines
        val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1f
            color = Color.parseColor("#15202E")
        }
        val step = size / 6f
        for (i in 1..5) {
            canvas.drawLine(step * i, 0f, step * i, h, gridPaint)
            canvas.drawLine(0f, step * i, w, step * i, gridPaint)
        }

        // Radio Transmitter Tower Base & Mast
        val towerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#00E5FF")
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
        }
        val mastTopY = h * 0.28f
        val mastBottomY = h * 0.68f
        canvas.drawLine(cx, mastTopY, cx, mastBottomY, towerPaint)
        canvas.drawLine(cx - (w * 0.22f), mastBottomY, cx, mastTopY, towerPaint)
        canvas.drawLine(cx + (w * 0.22f), mastBottomY, cx, mastTopY, towerPaint)
        // Tower crossbars
        canvas.drawLine(cx - (w * 0.12f), h * 0.48f, cx + (w * 0.12f), h * 0.48f, towerPaint)
        canvas.drawLine(cx - (w * 0.18f), h * 0.58f, cx + (w * 0.18f), h * 0.58f, towerPaint)

        // Transmitter Antenna Ball
        val ballPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#39FF14") // Neon lime
        }
        canvas.drawCircle(cx, mastTopY, size * 0.05f, ballPaint)

        // Radiating Radio Waves (Concentric Arcs)
        val wavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = Color.argb(190, 57, 255, 20)
        }
        val waveCyan = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = Color.argb(160, 0, 229, 255)
        }
        canvas.drawArc(RectF(cx - (w * 0.22f), mastTopY - (h * 0.22f), cx + (w * 0.22f), mastTopY + (h * 0.22f)), 140f, 80f, false, wavePaint)
        canvas.drawArc(RectF(cx - (w * 0.35f), mastTopY - (h * 0.35f), cx + (w * 0.35f), mastTopY + (h * 0.35f)), 130f, 100f, false, waveCyan)

        // Top "● ON AIR" Badge
        val onAirBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#991B1B") // Crimson
        }
        val onAirRect = RectF(w * 0.18f, h * 0.08f, w * 0.82f, h * 0.20f)
        canvas.drawRoundRect(onAirRect, 6f, 6f, onAirBg)

        val onAirText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = size * 0.085f
            isFakeBoldText = true
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("● LIVE ON AIR", cx, h * 0.165f, onAirText)

        // Bottom Banner with Station Name
        val bannerBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0E1624")
        }
        val bannerRect = RectF(0f, h * 0.72f, w, h)
        val bannerPath = Path().apply {
            addRoundRect(
                bannerRect,
                floatArrayOf(0f, 0f, 0f, 0f, cornerRadius, cornerRadius, cornerRadius, cornerRadius),
                Path.Direction.CW
            )
        }
        canvas.drawPath(bannerPath, bannerBg)

        val stationTitle = if (track.title.length > 14) track.title.take(13) + "…" else track.title
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#39FF14")
            textSize = size * 0.11f
            isFakeBoldText = true
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(stationTitle.uppercase(), cx, h * 0.84f, titlePaint)

        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#00E5FF")
            textSize = size * 0.08f
            isFakeBoldText = true
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("SHOUTCAST DIRECT", cx, h * 0.94f, subPaint)

        return bitmap
    }

    /**
     * Resizes and rounds an existing artwork bitmap with a subtle audiophile neon border.
     */
    private fun createRoundedAndFramedArtwork(source: Bitmap, targetSize: Int): Bitmap {
        val output = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val rect = RectF(0f, 0f, targetSize.toFloat(), targetSize.toFloat())
        val cornerRadius = targetSize * 0.12f

        // Clip rounded rectangle
        val path = Path().apply {
            addRoundRect(rect, cornerRadius, cornerRadius, Path.Direction.CW)
        }
        canvas.clipPath(path)

        // Draw source scaled to center crop
        val srcRect = calculateCenterCropRect(source.width, source.height)
        val dstRect = Rect(0, 0, targetSize, targetSize)
        canvas.drawBitmap(source, srcRect, dstRect, paint)

        // Draw sleek neon cyber border
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = targetSize * 0.035f
            color = Color.argb(180, 0, 229, 255) // Cyan #00E5FF
        }
        canvas.drawRoundRect(rect, cornerRadius, cornerRadius, borderPaint)

        return output
    }

    /**
     * Generates a sleek, high-fidelity retro vinyl/cyberdeck artwork for idle or tracks without album art.
     */
    private fun generateRetroVinylArtwork(track: AudioTrackItem?, size: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val w = size.toFloat()
        val h = size.toFloat()
        val cx = w / 2f
        val cy = h / 2f
        val cornerRadius = size * 0.12f

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#090D13") // Deep obsidian
        }
        val bgRect = RectF(0f, 0f, w, h)
        canvas.drawRoundRect(bgRect, cornerRadius, cornerRadius, bgPaint)

        // Outer border
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
            color = Color.parseColor("#00E5FF")
        }
        canvas.drawRoundRect(bgRect, cornerRadius, cornerRadius, borderPaint)

        // Vinyl Record Disc
        val discRadius = (size / 2f) * 0.88f
        val vinylPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#121720")
        }
        canvas.drawCircle(cx, cy, discRadius, vinylPaint)

        // Vinyl Grooves
        val groovePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.2f
            color = Color.parseColor("#1F2937")
        }
        val grooveRadii = listOf(0.80f, 0.72f, 0.64f, 0.56f, 0.48f)
        for (factor in grooveRadii) {
            canvas.drawCircle(cx, cy, discRadius * factor, groovePaint)
        }

        // Holographic groove reflection arc
        val reflectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = Color.argb(120, 57, 255, 20) // Neon lime #39FF14
        }
        canvas.drawArc(
            RectF(cx - discRadius * 0.75f, cy - discRadius * 0.75f, cx + discRadius * 0.75f, cy + discRadius * 0.75f),
            210f, 60f, false, reflectionPaint
        )
        val reflectionCyan = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = Color.argb(120, 0, 229, 255) // Cyan
        }
        canvas.drawArc(
            RectF(cx - discRadius * 0.65f, cy - discRadius * 0.65f, cx + discRadius * 0.65f, cy + discRadius * 0.65f),
            30f, 60f, false, reflectionCyan
        )

        // Center Disc Label
        val labelRadius = discRadius * 0.38f
        val labelBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (track?.isStream == true) Color.parseColor("#7C3AED") else Color.parseColor("#0284C7")
        }
        canvas.drawCircle(cx, cy, labelRadius, labelBgPaint)

        val labelBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = Color.parseColor("#39FF14")
        }
        canvas.drawCircle(cx, cy, labelRadius, labelBorderPaint)

        // Center Spindle Hole
        val spindlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#090D13")
        }
        canvas.drawCircle(cx, cy, labelRadius * 0.28f, spindlePaint)

        // Top or Bottom Format Badge on the cover
        val formatText = track?.format ?: "NEXUS"
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#39FF14")
            textSize = size * 0.11f
            isFakeBoldText = true
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(formatText, cx, cy - labelRadius - (size * 0.04f), textPaint)

        // Badge at bottom
        val subText = if (track != null) "HI-RES" else "READY"
        val subTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#00E5FF")
            textSize = size * 0.09f
            isFakeBoldText = true
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(subText, cx, cy + labelRadius + (size * 0.12f), subTextPaint)

        return bitmap
    }

    private fun calculateCenterCropRect(srcWidth: Int, srcHeight: Int): Rect {
        val minDim = minOf(srcWidth, srcHeight)
        val left = (srcWidth - minDim) / 2
        val top = (srcHeight - minDim) / 2
        return Rect(left, top, left + minDim, top + minDim)
    }

    private fun calculateInSampleSize(
        options: BitmapFactory.Options,
        reqWidth: Int,
        reqHeight: Int
    ): Int {
        val height = options.outHeight
        val width = options.outWidth
        var inSampleSize = 1

        if (height > reqHeight || width > reqWidth) {
            val halfHeight = height / 2
            val halfWidth = width / 2
            while ((halfHeight / inSampleSize) >= reqHeight && (halfWidth / inSampleSize) >= reqWidth) {
                inSampleSize *= 2
            }
        }
        return inSampleSize
    }
}
