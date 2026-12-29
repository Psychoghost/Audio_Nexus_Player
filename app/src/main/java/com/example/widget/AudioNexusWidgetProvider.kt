package com.example.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import com.example.MainActivity
import com.example.R
import com.example.audio.AudioNexusAudioEngine
import com.example.data.StationRepository
import com.example.model.AudioTrackItem
import com.example.model.SkinRegistry
import com.example.model.SkinTheme
import com.example.model.WidgetCustomizationConfig
import java.util.Locale

/**
 * Base AppWidgetProvider providing unified state dispatch, skin coloring,
 * transport actions, and responsive layout scaling across all 4 home screen sizes.
 */
abstract class AudioNexusWidgetBase(private val defaultLayoutRes: Int) : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val engine = AudioNexusAudioEngine.getInstance(context)
        val track = engine.currentTrack ?: AudioNexusWidgetProvider.lastTrack
        val isPlaying = engine.isPlaying.value
        val positionMs = engine.playbackPositionMs.value
        for (appWidgetId in appWidgetIds) {
            updateWidgetInstance(context, appWidgetManager, appWidgetId, track, isPlaying, positionMs, defaultLayoutRes)
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle?
    ) {
        val engine = AudioNexusAudioEngine.getInstance(context)
        val track = engine.currentTrack ?: AudioNexusWidgetProvider.lastTrack
        val isPlaying = engine.isPlaying.value
        val positionMs = engine.playbackPositionMs.value
        val effectiveLayout = resolveResponsiveLayout(newOptions, defaultLayoutRes)
        updateWidgetInstance(context, appWidgetManager, appWidgetId, track, isPlaying, positionMs, effectiveLayout)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val engine = AudioNexusAudioEngine.getInstance(context)
        when (intent.action) {
            AudioNexusWidgetProvider.ACTION_PLAY_PAUSE -> engine.togglePlayPause()
            AudioNexusWidgetProvider.ACTION_NEXT -> engine.nextTrack()
            AudioNexusWidgetProvider.ACTION_PREV -> engine.previousTrack()
            AudioNexusWidgetProvider.ACTION_EQ_TOGGLE -> engine.toggleEqualizer()
            AudioNexusWidgetProvider.ACTION_EQ_PRESET_CYCLE -> engine.cyclePreset()
            AudioNexusWidgetProvider.ACTION_EQ_FLAT -> engine.resetFlat()
            AudioNexusWidgetProvider.ACTION_BASS_INC -> engine.stepBassBoost(15)
            AudioNexusWidgetProvider.ACTION_BASS_DEC -> engine.stepBassBoost(-15)
            AudioNexusWidgetProvider.ACTION_BASS_CYCLE -> engine.cycleBassBoost()
            AudioNexusWidgetProvider.ACTION_PREAMP_INC -> engine.stepPreamp(1.5f)
            AudioNexusWidgetProvider.ACTION_PREAMP_DEC -> engine.stepPreamp(-1.5f)
            AudioNexusWidgetProvider.ACTION_PREAMP_CYCLE -> engine.cyclePreamp()
            AudioNexusWidgetProvider.ACTION_LOW_STEP -> engine.stepLowBands(1.5f)
            AudioNexusWidgetProvider.ACTION_HIGH_STEP -> engine.stepHighBands(1.5f)
        }
    }

    companion object {
        fun resolveResponsiveLayout(options: Bundle?, defaultLayoutRes: Int): Int {
            if (options == null) return defaultLayoutRes
            val minHeight = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
            val minWidth = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
            return when {
                minHeight in 1..85 || minWidth in 1..180 -> R.layout.widget_audio_nexus_compact
                minHeight >= 220 -> R.layout.widget_audio_nexus_console
                minHeight >= 160 -> R.layout.widget_audio_nexus_studio
                else -> defaultLayoutRes
            }
        }

        fun updateWidgetInstance(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
            track: AudioTrackItem?,
            isPlaying: Boolean,
            positionMs: Long,
            layoutRes: Int
        ) {
            val views = RemoteViews(context.packageName, layoutRes)

            val title = track?.title ?: "Audio Nexus - Idle"
            val artist = track?.artist ?: "Tap APP to open library"
            val formatBadge = track?.technicalSpecs ?: "Audio Nexus Hi-Fi Engine"

            val totalSec = positionMs / 1000
            val min = totalSec / 60
            val sec = totalSec % 60
            val timeText = String.format(Locale.US, "%02d:%02d", min, sec)

            views.setTextViewText(R.id.widget_title_text, title)
            views.setTextViewText(R.id.widget_artist_text, artist)
            views.setTextViewText(R.id.widget_format_badge, formatBadge)
            views.setTextViewText(R.id.widget_time_text, timeText)

            // Dynamic skin theming & custom widget styling (opacity, colors, control visibility)
            try {
                val repo = StationRepository.getInstance(context)
                val skinId = repo.getSavedSkinId()
                val skin: SkinTheme = repo.getCustomThemes().firstOrNull { it.id.equals(skinId, ignoreCase = true) }
                    ?: SkinRegistry.getSkinById(skinId)
                    ?: SkinRegistry.AudioNexusClassic

                val config = repo.getWidgetConfig()
                val palette = config.getEffectiveColors(skin)

                // Background color with custom opacity applied
                val alphaInt = (config.opacity * 255).toInt().coerceIn(30, 255)
                val rootBgArgb = (palette.windowBg.toArgb() and 0x00FFFFFF) or (alphaInt shl 24)
                val lcdBgArgb = (palette.lcdBg.toArgb() and 0x00FFFFFF) or (alphaInt shl 24)

                views.setInt(R.id.widget_root, "setBackgroundColor", rootBgArgb)
                views.setInt(R.id.widget_lcd_box, "setBackgroundColor", lcdBgArgb)
                views.setTextColor(R.id.widget_title_text, palette.primaryText.toArgb())
                views.setTextColor(R.id.widget_artist_text, palette.secondaryText.toArgb())
                views.setTextColor(R.id.widget_time_text, palette.timeColor.toArgb())
                views.setTextColor(R.id.widget_format_badge, palette.accentColor.toArgb())

                try { views.setTextColor(R.id.widget_btn_open, palette.accentColor.toArgb()) } catch (_: Exception) {}
                try { views.setTextColor(R.id.widget_btn_eq_preset, palette.accentColor.toArgb()) } catch (_: Exception) {}
                try { views.setTextColor(R.id.widget_btn_eq_bass, palette.primaryText.toArgb()) } catch (_: Exception) {}
                try { views.setTextColor(R.id.widget_btn_eq_preamp, palette.accentColor.toArgb()) } catch (_: Exception) {}
                try { views.setTextColor(R.id.widget_text_bass, palette.accentColor.toArgb()) } catch (_: Exception) {}
                try { views.setTextColor(R.id.widget_text_preamp, palette.primaryText.toArgb()) } catch (_: Exception) {}
                try { views.setTextColor(R.id.widget_btn_low_step, palette.accentColor.toArgb()) } catch (_: Exception) {}
                try { views.setTextColor(R.id.widget_btn_high_step, palette.accentColor.toArgb()) } catch (_: Exception) {}
                try { views.setTextColor(R.id.widget_btn_eq_flat, palette.secondaryText.toArgb()) } catch (_: Exception) {}

                // Element visibility toggles
                val artVisibility = if (config.showAlbumArt) View.VISIBLE else View.GONE
                val badgeVisibility = if (config.showFormatBadge) View.VISIBLE else View.GONE
                val timeVisibility = if (config.showTimeDisplay) View.VISIBLE else View.GONE
                val appBtnVisibility = if (config.showAppButton) View.VISIBLE else View.GONE

                views.setViewVisibility(R.id.widget_album_art, artVisibility)
                views.setViewVisibility(R.id.widget_format_badge, badgeVisibility)
                views.setViewVisibility(R.id.widget_time_text, timeVisibility)
                try { views.setViewVisibility(R.id.widget_btn_open, appBtnVisibility) } catch (_: Exception) {}

                // Dynamic Visual Equalizer:
                // If widget is too small (e.g. compact layout or height <= 85dp / width <= 180dp),
                // don't put the visual EQ on it. If it's big, scale the number of bars and dimensions to fit!
                val options = try { appWidgetManager.getAppWidgetOptions(appWidgetId) } catch (_: Exception) { null }
                val minHeight = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0) ?: 0
                val minWidth = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0) ?: 0

                val isTooSmall = (layoutRes == R.layout.widget_audio_nexus_compact) ||
                        (minHeight in 1..85) ||
                        (minWidth in 1..180)

                val showEq = !isTooSmall && config.showVisualizer
                if (!showEq) {
                    try { views.setViewVisibility(R.id.widget_visualizer_image, View.GONE) } catch (_: Exception) {}
                } else {
                    try {
                        views.setViewVisibility(R.id.widget_visualizer_image, View.VISIBLE)

                        val engine = AudioNexusAudioEngine.getInstance(context)
                        val bands = engine.visualizerBands.value
                        val peaks = engine.peakBands.value

                        // Authentic Audio Nexus VISCOLOR palette mapping:
                        // Line 2: peak, Line 17: base, Line 18: peak cap
                        val visColors = skin.getVisColors()
                        val peakColor = if (visColors != null && visColors.size >= 18) {
                            visColors[2].toArgb()
                        } else if (config.colorTheme == WidgetCustomizationConfig.THEME_SKIN) {
                            skin.visualizerColorPeak.toArgb()
                        } else {
                            palette.accentColor.toArgb()
                        }

                        val startColor = if (visColors != null && visColors.size >= 18) {
                            visColors[17].toArgb()
                        } else if (config.colorTheme == WidgetCustomizationConfig.THEME_SKIN) {
                            skin.visualizerColorStart.toArgb()
                        } else {
                            palette.timeColor.toArgb()
                        }

                        val capColor = if (visColors != null && visColors.size >= 19) {
                            visColors[18].toArgb()
                        } else {
                            peakColor
                        }

                        // Scale dimensions & frequency bar count to fit widget tier
                        val (widthPx, heightPx, barCount) = when {
                            layoutRes == R.layout.widget_audio_nexus_console || minHeight >= 220 -> Triple(380, 52, 24)
                            layoutRes == R.layout.widget_audio_nexus_studio || minHeight >= 160 -> Triple(300, 42, 20)
                            else -> Triple(240, 34, 18)
                        }

                        val eqBitmap = drawVisualizerBitmap(
                            widthPx = widthPx,
                            heightPx = heightPx,
                            bands = bands,
                            peaks = peaks,
                            isPlaying = isPlaying,
                            startColor = startColor,
                            peakColor = peakColor,
                            capColor = capColor,
                            barCount = barCount
                        )
                        views.setImageViewBitmap(R.id.widget_visualizer_image, eqBitmap)
                    } catch (_: Exception) {}
                }
            } catch (_: Exception) {}

            // Populate current Equalizer state values for Studio and Console bigger widgets
            try {
                val engine = AudioNexusAudioEngine.getInstance(context)
                val eqState = engine.equalizerState.value
                val isEqOn = eqState.isEnabled
                val eqText = if (isEqOn) "EQ: ON" else "EQ: OFF"
                val eqColor = if (isEqOn) android.graphics.Color.parseColor("#00FF66") else android.graphics.Color.parseColor("#EF4444")
                try {
                    views.setTextViewText(R.id.widget_btn_eq_toggle, eqText)
                    views.setTextColor(R.id.widget_btn_eq_toggle, eqColor)
                } catch (_: Exception) {}

                val presetName = eqState.activePreset.take(6).uppercase()
                try { views.setTextViewText(R.id.widget_btn_eq_preset, "PRST: $presetName >") } catch (_: Exception) {}

                val bassText = "BASS ${eqState.bassBoostStrength}%"
                try { views.setTextViewText(R.id.widget_btn_eq_bass, bassText) } catch (_: Exception) {}
                try { views.setTextViewText(R.id.widget_text_bass, bassText) } catch (_: Exception) {}

                val preampSign = if (eqState.preampDb > 0) "+" else ""
                val preampText = "PRE $preampSign${String.format(Locale.US, "%.1f", eqState.preampDb)}dB"
                try { views.setTextViewText(R.id.widget_btn_eq_preamp, preampText) } catch (_: Exception) {}
                try { views.setTextViewText(R.id.widget_text_preamp, preampText) } catch (_: Exception) {}
            } catch (_: Exception) {}

            // Normal size album artwork inside margins (180px bitmap for crisp, lightweight display)
            try {
                val artworkBitmap = com.example.util.AlbumArtHelper.getAlbumArtBitmap(context, track, 180)
                views.setImageViewBitmap(R.id.widget_album_art, artworkBitmap)
            } catch (e: Exception) {
                views.setImageViewResource(R.id.widget_album_art, R.drawable.ic_widget_album_placeholder)
            }

            val playIcon = if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
            views.setImageViewResource(R.id.widget_btn_play_pause, playIcon)

            // Pending intents for transport controls
            val playPauseIntent = Intent(context, AudioNexusWidgetProvider::class.java).apply {
                action = AudioNexusWidgetProvider.ACTION_PLAY_PAUSE
            }
            views.setOnClickPendingIntent(
                R.id.widget_btn_play_pause,
                PendingIntent.getBroadcast(context, 101, playPauseIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            )

            val nextIntent = Intent(context, AudioNexusWidgetProvider::class.java).apply {
                action = AudioNexusWidgetProvider.ACTION_NEXT
            }
            views.setOnClickPendingIntent(
                R.id.widget_btn_next,
                PendingIntent.getBroadcast(context, 102, nextIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            )

            val prevIntent = Intent(context, AudioNexusWidgetProvider::class.java).apply {
                action = AudioNexusWidgetProvider.ACTION_PREV
            }
            views.setOnClickPendingIntent(
                R.id.widget_btn_prev,
                PendingIntent.getBroadcast(context, 103, prevIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            )

            // Pending intents for EQ controls on bigger widgets
            fun makeActionPending(action: String, requestCode: Int): PendingIntent {
                val intent = Intent(context, AudioNexusWidgetProvider::class.java).apply {
                    this.action = action
                }
                return PendingIntent.getBroadcast(
                    context, requestCode, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            }

            try { views.setOnClickPendingIntent(R.id.widget_btn_eq_toggle, makeActionPending(AudioNexusWidgetProvider.ACTION_EQ_TOGGLE, 201)) } catch (_: Exception) {}
            try { views.setOnClickPendingIntent(R.id.widget_btn_eq_preset, makeActionPending(AudioNexusWidgetProvider.ACTION_EQ_PRESET_CYCLE, 202)) } catch (_: Exception) {}
            try { views.setOnClickPendingIntent(R.id.widget_btn_eq_flat, makeActionPending(AudioNexusWidgetProvider.ACTION_EQ_FLAT, 203)) } catch (_: Exception) {}
            try { views.setOnClickPendingIntent(R.id.widget_btn_eq_bass, makeActionPending(AudioNexusWidgetProvider.ACTION_BASS_CYCLE, 204)) } catch (_: Exception) {}
            try { views.setOnClickPendingIntent(R.id.widget_btn_eq_preamp, makeActionPending(AudioNexusWidgetProvider.ACTION_PREAMP_CYCLE, 205)) } catch (_: Exception) {}
            try { views.setOnClickPendingIntent(R.id.widget_btn_bass_dec, makeActionPending(AudioNexusWidgetProvider.ACTION_BASS_DEC, 206)) } catch (_: Exception) {}
            try { views.setOnClickPendingIntent(R.id.widget_btn_bass_inc, makeActionPending(AudioNexusWidgetProvider.ACTION_BASS_INC, 207)) } catch (_: Exception) {}
            try { views.setOnClickPendingIntent(R.id.widget_btn_preamp_dec, makeActionPending(AudioNexusWidgetProvider.ACTION_PREAMP_DEC, 208)) } catch (_: Exception) {}
            try { views.setOnClickPendingIntent(R.id.widget_btn_preamp_inc, makeActionPending(AudioNexusWidgetProvider.ACTION_PREAMP_INC, 209)) } catch (_: Exception) {}
            try { views.setOnClickPendingIntent(R.id.widget_btn_low_step, makeActionPending(AudioNexusWidgetProvider.ACTION_LOW_STEP, 210)) } catch (_: Exception) {}
            try { views.setOnClickPendingIntent(R.id.widget_btn_high_step, makeActionPending(AudioNexusWidgetProvider.ACTION_HIGH_STEP, 211)) } catch (_: Exception) {}

            // Open app intent
            val openAppIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            val openAppPending = PendingIntent.getActivity(
                context, 104, openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            try { views.setOnClickPendingIntent(R.id.widget_btn_open, openAppPending) } catch (_: Exception) {}
            views.setOnClickPendingIntent(R.id.widget_lcd_box, openAppPending)
            views.setOnClickPendingIntent(R.id.widget_album_art, openAppPending)

            // Open full EQ tab in app
            val openEqIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra("EXTRA_TAB", "EQUALIZER")
            }
            val openEqPending = PendingIntent.getActivity(
                context, 212, openEqIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            try { views.setOnClickPendingIntent(R.id.widget_btn_eq_full, openEqPending) } catch (_: Exception) {}

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }

        /**
         * Renders the authentic regular Audio Nexus spectrum bars visualizer:
         * - Smooth continuous vertical gradient columns (base startColor to peak peakColor)
         * - Classic Audio Nexus static peak cap at the top of each frequency bar
         * - Authentic 20-band spectrum layout filling the width with clean retro spacing
         * - Subtle 2px ready/idle baseline when stopped or paused
         */
        fun drawVisualizerBitmap(
            widthPx: Int,
            heightPx: Int,
            bands: List<Float>,
            peaks: List<Float>,
            isPlaying: Boolean,
            startColor: Int,
            peakColor: Int,
            capColor: Int,
            barCount: Int = 20
        ): Bitmap {
            val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)

            val count = if (barCount > 0) barCount else bands.size.coerceAtLeast(1)
            val barSpacing = 2.0f
            val totalSpacing = barSpacing * (count - 1)
            val barWidth = ((widthPx.toFloat() - totalSpacing) / count.toFloat()).coerceAtLeast(1f)
            val capHeight = 2.0f

            val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                // Classic Audio Nexus vertical gradient: top of the LCD is peakColor, bottom is startColor
                shader = LinearGradient(
                    0f, 0f, 0f, heightPx.toFloat(),
                    peakColor, startColor,
                    Shader.TileMode.CLAMP
                )
            }
            val capPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = capColor
            }

            for (i in 0 until count) {
                val srcIdx = if (bands.isNotEmpty()) (i * bands.size / count).coerceIn(0, bands.size - 1) else 0
                val rawBand = if (isPlaying && bands.isNotEmpty()) bands[srcIdx] else 0.04f
                val hRatio = rawBand.coerceIn(0.04f, 1.0f)

                val barHeight = (heightPx.toFloat() - capHeight) * hRatio
                val x = i * (barWidth + barSpacing)
                val y = heightPx.toFloat() - barHeight

                // Draw classic Audio Nexus spectrum bar column with smooth continuous vertical gradient
                canvas.drawRect(x, y, x + barWidth, heightPx.toFloat(), barPaint)

                // Classic Audio Nexus peak cap at the top of the bar
                val rawPeak = if (isPlaying && peaks.isNotEmpty()) {
                    peaks[srcIdx.coerceIn(0, peaks.size - 1)].coerceIn(hRatio, 1.0f)
                } else {
                    hRatio
                }
                val capY = (heightPx.toFloat() - (heightPx.toFloat() - capHeight) * rawPeak - capHeight).coerceAtLeast(0f)
                canvas.drawRect(x, capY, x + barWidth, capY + capHeight, capPaint)
            }

            return bitmap
        }
    }
}

/**
 * Standard 4x2 Home Screen Widget
 */
class AudioNexusWidgetProvider : AudioNexusWidgetBase(R.layout.widget_audio_nexus_desktop) {
    companion object {
        const val ACTION_PLAY_PAUSE = "com.audionexusplayer.ACTION_PLAY_PAUSE"
        const val ACTION_NEXT = "com.audionexusplayer.ACTION_NEXT"
        const val ACTION_PREV = "com.audionexusplayer.ACTION_PREV"
        const val ACTION_EQ_TOGGLE = "com.audionexusplayer.ACTION_EQ_TOGGLE"
        const val ACTION_EQ_PRESET_CYCLE = "com.audionexusplayer.ACTION_EQ_PRESET_CYCLE"
        const val ACTION_EQ_FLAT = "com.audionexusplayer.ACTION_EQ_FLAT"
        const val ACTION_BASS_INC = "com.audionexusplayer.ACTION_BASS_INC"
        const val ACTION_BASS_DEC = "com.audionexusplayer.ACTION_BASS_DEC"
        const val ACTION_BASS_CYCLE = "com.audionexusplayer.ACTION_BASS_CYCLE"
        const val ACTION_PREAMP_INC = "com.audionexusplayer.ACTION_PREAMP_INC"
        const val ACTION_PREAMP_DEC = "com.audionexusplayer.ACTION_PREAMP_DEC"
        const val ACTION_PREAMP_CYCLE = "com.audionexusplayer.ACTION_PREAMP_CYCLE"
        const val ACTION_LOW_STEP = "com.audionexusplayer.ACTION_LOW_STEP"
        const val ACTION_HIGH_STEP = "com.audionexusplayer.ACTION_HIGH_STEP"

        var lastTrack: AudioTrackItem? = null
        var lastIsPlaying: Boolean = false
        var lastPositionMs: Long = 0L

        private var cachedSkinId: String = ""
        private var cachedThemeMode: String = ""
        private var cachedStartColor: Int = android.graphics.Color.GREEN
        private var cachedPeakColor: Int = android.graphics.Color.RED
        private var cachedCapColor: Int = android.graphics.Color.YELLOW

        fun getCachedVisualizerColors(context: Context): Triple<Int, Int, Int> {
            try {
                val repo = StationRepository.getInstance(context)
                val skinId = repo.getSavedSkinId()
                val config = repo.getWidgetConfig()

                if (skinId != cachedSkinId || config.colorTheme != cachedThemeMode) {
                    cachedSkinId = skinId
                    cachedThemeMode = config.colorTheme

                    val skin: SkinTheme = repo.getCustomThemes().firstOrNull { it.id.equals(skinId, ignoreCase = true) }
                        ?: SkinRegistry.getSkinById(skinId)
                        ?: SkinRegistry.AudioNexusClassic
                    val palette = config.getEffectiveColors(skin)

                    val visColors = skin.getVisColors()
                    cachedPeakColor = if (visColors != null && visColors.size >= 18) {
                        visColors[2].toArgb()
                    } else if (config.colorTheme == WidgetCustomizationConfig.THEME_SKIN) {
                        skin.visualizerColorPeak.toArgb()
                    } else {
                        palette.accentColor.toArgb()
                    }

                    cachedStartColor = if (visColors != null && visColors.size >= 18) {
                        visColors[17].toArgb()
                    } else if (config.colorTheme == WidgetCustomizationConfig.THEME_SKIN) {
                        skin.visualizerColorStart.toArgb()
                    } else {
                        palette.timeColor.toArgb()
                    }

                    cachedCapColor = if (visColors != null && visColors.size >= 19) {
                        visColors[18].toArgb()
                    } else {
                        cachedPeakColor
                    }
                }
            } catch (_: Exception) {}
            return Triple(cachedStartColor, cachedPeakColor, cachedCapColor)
        }

        /**
         * Ultra-smooth incremental visualizer & time update:
         * Uses partiallyUpdateAppWidget to stream live Audio Nexus spectrum bar frames at 12.5 FPS
         * directly to the launcher with near-zero IPC overhead, zero disk I/O, and no layout re-inflation!
         */
        fun updateWidgetVisualizerOnly(
            context: Context,
            bands: List<Float>,
            peaks: List<Float>,
            isPlaying: Boolean,
            positionMs: Long
        ) {
            try {
                val appWidgetManager = AppWidgetManager.getInstance(context)

                val totalSec = positionMs / 1000
                val min = totalSec / 60
                val sec = totalSec % 60
                val timeText = String.format(Locale.US, "%02d:%02d", min, sec)

                val (startColor, peakColor, capColor) = getCachedVisualizerColors(context)

                val providers = listOf(
                    ComponentName(context, AudioNexusWidgetProvider::class.java) to R.layout.widget_audio_nexus_desktop,
                    ComponentName(context, AudioNexusCompactWidgetProvider::class.java) to R.layout.widget_audio_nexus_compact,
                    ComponentName(context, AudioNexusStudioWidgetProvider::class.java) to R.layout.widget_audio_nexus_studio,
                    ComponentName(context, AudioNexusConsoleWidgetProvider::class.java) to R.layout.widget_audio_nexus_console
                )

                var desktopBitmap: Bitmap? = null
                var studioBitmap: Bitmap? = null
                var consoleBitmap: Bitmap? = null

                for ((comp, defaultLayout) in providers) {
                    val ids = appWidgetManager.getAppWidgetIds(comp)
                    if (ids.isEmpty()) continue

                    for (id in ids) {
                        val opts = appWidgetManager.getAppWidgetOptions(id)
                        val effectiveLayout = resolveResponsiveLayout(opts, defaultLayout)

                        if (effectiveLayout == R.layout.widget_audio_nexus_compact) {
                            val partialViews = RemoteViews(context.packageName, effectiveLayout)
                            partialViews.setTextViewText(R.id.widget_time_text, timeText)
                            appWidgetManager.partiallyUpdateAppWidget(id, partialViews)
                            continue
                        }

                        val minHeight = opts?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0) ?: 0
                        val tier = when {
                            effectiveLayout == R.layout.widget_audio_nexus_console || minHeight >= 220 -> 3
                            effectiveLayout == R.layout.widget_audio_nexus_studio || minHeight >= 160 -> 2
                            else -> 1
                        }

                        val eqBitmap = when (tier) {
                            3 -> {
                                if (consoleBitmap == null) {
                                    consoleBitmap = drawVisualizerBitmap(380, 52, bands, peaks, isPlaying, startColor, peakColor, capColor, 24)
                                }
                                consoleBitmap
                            }
                            2 -> {
                                if (studioBitmap == null) {
                                    studioBitmap = drawVisualizerBitmap(300, 42, bands, peaks, isPlaying, startColor, peakColor, capColor, 20)
                                }
                                studioBitmap
                            }
                            else -> {
                                if (desktopBitmap == null) {
                                    desktopBitmap = drawVisualizerBitmap(240, 34, bands, peaks, isPlaying, startColor, peakColor, capColor, 18)
                                }
                                desktopBitmap
                            }
                        }

                        val partialViews = RemoteViews(context.packageName, effectiveLayout)
                        partialViews.setTextViewText(R.id.widget_time_text, timeText)
                        if (eqBitmap != null) {
                            partialViews.setImageViewBitmap(R.id.widget_visualizer_image, eqBitmap)
                        }

                        appWidgetManager.partiallyUpdateAppWidget(id, partialViews)
                    }
                }
            } catch (_: Exception) {}
        }

        fun updateAllWidgets(
            context: Context,
            track: AudioTrackItem?,
            isPlaying: Boolean,
            positionMs: Long
        ) {
            lastTrack = track
            lastIsPlaying = isPlaying
            lastPositionMs = positionMs

            val appWidgetManager = AppWidgetManager.getInstance(context)

            // Update all 4 widget provider sizes so the active skin, track & artwork update seamlessly!
            val providers = listOf(
                ComponentName(context, AudioNexusWidgetProvider::class.java) to R.layout.widget_audio_nexus_desktop,
                ComponentName(context, AudioNexusCompactWidgetProvider::class.java) to R.layout.widget_audio_nexus_compact,
                ComponentName(context, AudioNexusStudioWidgetProvider::class.java) to R.layout.widget_audio_nexus_studio,
                ComponentName(context, AudioNexusConsoleWidgetProvider::class.java) to R.layout.widget_audio_nexus_console
            )

            for ((comp, defaultLayout) in providers) {
                val ids = appWidgetManager.getAppWidgetIds(comp)
                for (id in ids) {
                    val opts = appWidgetManager.getAppWidgetOptions(id)
                    val effectiveLayout = resolveResponsiveLayout(opts, defaultLayout)
                    updateWidgetInstance(context, appWidgetManager, id, track, isPlaying, positionMs, effectiveLayout)
                }
            }
        }
    }
}

/**
 * Compact 2x1 Home Screen Widget
 */
class AudioNexusCompactWidgetProvider : AudioNexusWidgetBase(R.layout.widget_audio_nexus_compact)

/**
 * Studio 4x3 Home Screen Widget
 */
class AudioNexusStudioWidgetProvider : AudioNexusWidgetBase(R.layout.widget_audio_nexus_studio)

/**
 * Console 4x4 Home Screen Widget
 */
class AudioNexusConsoleWidgetProvider : AudioNexusWidgetBase(R.layout.widget_audio_nexus_console)
