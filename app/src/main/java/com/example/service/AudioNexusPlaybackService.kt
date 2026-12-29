package com.example.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.audio.AudioNexusAudioEngine
import com.example.model.AudioTrackItem
import com.example.util.AlbumArtHelper

class AudioNexusPlaybackService : Service() {

    companion object {
        private const val TAG = "AudioNexusService"
        const val CHANNEL_ID = "audionexus_playback_channel_v3"
        const val NOTIFICATION_ID = 2001

        const val ACTION_PLAY = "com.audionexusplayer.service.PLAY"
        const val ACTION_PAUSE = "com.audionexusplayer.service.PAUSE"
        const val ACTION_NEXT = "com.audionexusplayer.service.NEXT"
        const val ACTION_PREV = "com.audionexusplayer.service.PREV"
        const val ACTION_STOP = "com.audionexusplayer.service.STOP"
        const val ACTION_UPDATE_NOTIFICATION = "com.audionexusplayer.service.UPDATE"

        @Volatile
        var isServiceRunning: Boolean = false

        fun start(context: Context) {
            val intent = Intent(context, AudioNexusPlaybackService::class.java)
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed starting service: ${e.message}")
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, AudioNexusPlaybackService::class.java)
            try {
                context.stopService(intent)
            } catch (e: Exception) {
                Log.w(TAG, "Failed stopping service: ${e.message}")
            }
        }

        fun updateNotification(context: Context, track: AudioTrackItem?, isPlaying: Boolean) {
            // Guard: If audio is NOT playing and the service is not already running,
            // never attempt to call startForegroundService. Doing so on Android 12+ (API 31-35)
            // throws ForegroundServiceStartNotAllowedException and crashes the app during music scan.
            if (!isPlaying && !isServiceRunning) {
                return
            }
            try {
                val intent = Intent(context, AudioNexusPlaybackService::class.java).apply {
                    action = ACTION_UPDATE_NOTIFICATION
                }
                if (isPlaying) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        context.startForegroundService(intent)
                    } else {
                        context.startService(intent)
                    }
                } else if (isServiceRunning) {
                    context.startService(intent)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to update service notification: ${e.message}")
            }
        }
    }

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        isServiceRunning = true
        createNotificationChannel()
        initLocks()
        initMediaSession()
    }

    private fun initLocks() {
        try {
            val powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager
            wakeLock = powerManager?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AudioNexus:PlaybackWakeLock")?.apply {
                setReferenceCounted(false)
            }

            val wifiManager = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            wifiLock = wifiManager?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "AudioNexus:WifiLock")?.apply {
                setReferenceCounted(false)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error initializing power/wifi locks: ${e.message}")
        }
    }

    private fun initMediaSession() {
        try {
            mediaSession = MediaSession(this, "AudioNexusPlaybackSession").apply {
                setCallback(object : MediaSession.Callback() {
                    override fun onPlay() {
                        AudioNexusAudioEngine.getInstance(this@AudioNexusPlaybackService).resume()
                    }

                    override fun onPause() {
                        AudioNexusAudioEngine.getInstance(this@AudioNexusPlaybackService).pause()
                    }

                    override fun onSkipToNext() {
                        AudioNexusAudioEngine.getInstance(this@AudioNexusPlaybackService).nextTrack()
                    }

                    override fun onSkipToPrevious() {
                        AudioNexusAudioEngine.getInstance(this@AudioNexusPlaybackService).previousTrack()
                    }

                    override fun onStop() {
                        val engine = AudioNexusAudioEngine.getInstance(this@AudioNexusPlaybackService)
                        engine.stop()
                        releaseLocks()
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    }

                    override fun onSeekTo(pos: Long) {
                        AudioNexusAudioEngine.getInstance(this@AudioNexusPlaybackService).seekTo(pos)
                    }
                })

                val sessionActivityIntent = Intent(this@AudioNexusPlaybackService, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                }
                setSessionActivity(
                    PendingIntent.getActivity(
                        this@AudioNexusPlaybackService,
                        0,
                        sessionActivityIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                )
                isActive = true
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error initializing MediaSession: ${e.message}")
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val engine = AudioNexusAudioEngine.getInstance(this)

        when (intent?.action) {
            ACTION_PLAY -> engine.resume()
            ACTION_PAUSE -> engine.pause()
            ACTION_NEXT -> engine.nextTrack()
            ACTION_PREV -> engine.previousTrack()
            ACTION_STOP -> {
                engine.stop()
                releaseLocks()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
        }

        val track = engine.currentTrack
        val isPlaying = engine.isPlaying.value

        // Acquire or release wake locks based on playback state
        if (isPlaying) {
            acquireLocks()
        } else {
            releaseLocks()
        }

        val notification = buildNotification(track, isPlaying)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            // Explicitly notify manager so active tray updates in-place immediately when permitted
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            ) {
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                nm?.notify(NOTIFICATION_ID, notification)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start foreground service: ${e.message}")
        }

        return START_STICKY
    }

    private fun acquireLocks() {
        try {
            if (wakeLock?.isHeld == false) {
                wakeLock?.acquire(3 * 60 * 60 * 1000L) // 3 hours timeout safety
            }
            if (wifiLock?.isHeld == false) {
                wifiLock?.acquire()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error acquiring wake/wifi locks: ${e.message}")
        }
    }

    private fun releaseLocks() {
        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
            if (wifiLock?.isHeld == true) {
                wifiLock?.release()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error releasing wake/wifi locks: ${e.message}")
        }
    }

    private fun updateMediaSessionState(
        track: AudioTrackItem?,
        isPlaying: Boolean,
        positionMs: Long,
        artwork: Bitmap
    ) {
        val session = mediaSession ?: return
        try {
            val duration = track?.durationMs ?: 0L
            val metaBuilder = MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, track?.title ?: "Audio Nexus")
                .putString(MediaMetadata.METADATA_KEY_ARTIST, track?.artist ?: "Audio Nexus Hi-Fi Engine")
                .putString(MediaMetadata.METADATA_KEY_ALBUM, track?.album ?: "Audio Nexus Collection")
                .putLong(MediaMetadata.METADATA_KEY_DURATION, if (track?.isStream == true) -1L else duration)
                .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, artwork)
                .putBitmap(MediaMetadata.METADATA_KEY_ART, artwork)
            session.setMetadata(metaBuilder.build())

            val stateInt = if (isPlaying) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED
            val actions = PlaybackState.ACTION_PLAY or
                    PlaybackState.ACTION_PAUSE or
                    PlaybackState.ACTION_PLAY_PAUSE or
                    PlaybackState.ACTION_SKIP_TO_NEXT or
                    PlaybackState.ACTION_SKIP_TO_PREVIOUS or
                    PlaybackState.ACTION_STOP or
                    PlaybackState.ACTION_SEEK_TO

            val stateBuilder = PlaybackState.Builder()
                .setActions(actions)
                .setState(stateInt, positionMs, if (isPlaying) 1.0f else 0.0f)
            session.setPlaybackState(stateBuilder.build())
        } catch (e: Exception) {
            Log.w(TAG, "Failed updating MediaSession metadata: ${e.message}")
        }
    }

    private fun buildNotification(track: AudioTrackItem?, isPlaying: Boolean): Notification {
        val title = track?.title ?: "Audio Nexus Player"
        val artist = track?.artist ?: "Audio Nexus Hi-Fi Engine"
        val subtitle = track?.technicalSpecs ?: "Lossless Hi-Fi Engine"

        val artwork = AlbumArtHelper.getAlbumArtBitmap(this, track, 256)
        val engine = AudioNexusAudioEngine.getInstance(this)
        val positionMs = engine.playbackPositionMs.value

        updateMediaSessionState(track, isPlaying, positionMs, artwork)

        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val openAppPending = PendingIntent.getActivity(
            this, 0, openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val playPauseActionIntent = Intent(this, AudioNexusPlaybackService::class.java).apply {
            action = if (isPlaying) ACTION_PAUSE else ACTION_PLAY
        }
        val playPausePending = PendingIntent.getService(
            this, 1, playPauseActionIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val nextIntent = Intent(this, AudioNexusPlaybackService::class.java).apply {
            action = ACTION_NEXT
        }
        val nextPending = PendingIntent.getService(
            this, 2, nextIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val prevIntent = Intent(this, AudioNexusPlaybackService::class.java).apply {
            action = ACTION_PREV
        }
        val prevPending = PendingIntent.getService(
            this, 3, prevIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, AudioNexusPlaybackService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this, 4, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val mediaStyle = Notification.MediaStyle()
            .setMediaSession(mediaSession?.sessionToken)
            .setShowActionsInCompactView(0, 1, 2)

        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(artist)
            .setSubText(subtitle)
            .setSmallIcon(R.drawable.ic_widget_album_placeholder)
            .setLargeIcon(artwork)
            .setContentIntent(openAppPending)
            .setStyle(mediaStyle)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(isPlaying)
            .addAction(
                Notification.Action.Builder(
                    android.R.drawable.ic_media_previous, "Previous", prevPending
                ).build()
            )
            .addAction(
                Notification.Action.Builder(
                    if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                    if (isPlaying) "Pause" else "Play",
                    playPausePending
                ).build()
            )
            .addAction(
                Notification.Action.Builder(
                    android.R.drawable.ic_media_next, "Next", nextPending
                ).build()
            )
            .addAction(
                Notification.Action.Builder(
                    android.R.drawable.ic_menu_close_clear_cancel, "Stop", stopPending
                ).build()
            )
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Audio Nexus Music Playback",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Audio Nexus player notification and background playback controls"
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        val engine = AudioNexusAudioEngine.getInstance(this)
        if (!engine.isPlaying.value) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        isServiceRunning = false
        releaseLocks()
        try {
            mediaSession?.isActive = false
            mediaSession?.release()
            mediaSession = null
        } catch (e: Exception) {
            Log.w(TAG, "Error releasing media session: ${e.message}")
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
