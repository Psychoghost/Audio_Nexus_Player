package com.example.util

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.telephony.PhoneStateListener
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Robust Phone Call State Reader & Audio Focus Manager.
 *
 * Automatically detects incoming and active phone calls via both TelephonyManager
 * and system AudioManager Audio Focus, pausing playback when a phone rings or is answered,
 * and resuming automatically the moment the call ends.
 */
class PhoneCallStateReader(
    private val context: Context,
    private val coroutineScope: CoroutineScope,
    private val onPausePlayback: (reason: String) -> Unit,
    private val onResumePlayback: (reason: String) -> Unit,
    private val onDuckVolume: (duckFactor: Float) -> Unit,
    private val onRestoreVolume: () -> Unit,
    private val isCurrentlyPlaying: () -> Boolean
) {

    companion object {
        private const val TAG = "PhoneCallReader"
    }

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val telephonyManager = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager

    private val _isPhoneStateReaderActive = MutableStateFlow(false)
    val isPhoneStateReaderActive: StateFlow<Boolean> = _isPhoneStateReaderActive.asStateFlow()

    private val _isCallActive = MutableStateFlow(false)
    val isCallActive: StateFlow<Boolean> = _isCallActive.asStateFlow()

    private val _callStateDescription = MutableStateFlow("Phone Reader: Ready")
    val callStateDescription: StateFlow<String> = _callStateDescription.asStateFlow()

    // Tracking flags
    @Volatile
    private var pausedByPhoneCall = false

    @Volatile
    private var pausedByTransientAudioFocus = false

    @Volatile
    private var isDucked = false

    private var audioFocusRequest: AudioFocusRequest? = null

    // Telephony Callbacks
    private var telephonyCallback: Any? = null
    private var legacyPhoneStateListener: PhoneStateListener? = null
    private var phoneStateBroadcastReceiver: BroadcastReceiver? = null
    private var noisyAudioReceiver: BroadcastReceiver? = null

    private val audioFocusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        coroutineScope.launch(Dispatchers.Main) {
            when (focusChange) {
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                    // Incoming phone call ringing, call connected, or transient interruption
                    Log.i(TAG, "Audio focus lost transiently (phone call / system alert)")
                    _callStateDescription.value = "Phone / System Interruption • Paused"
                    if (isCurrentlyPlaying()) {
                        pausedByTransientAudioFocus = true
                        onPausePlayback("Audio Focus Loss (Phone Call / Alert)")
                    }
                }

                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                    // Short notification sound while on call or system alert
                    Log.i(TAG, "Audio focus ducking requested")
                    isDucked = true
                    onDuckVolume(0.25f)
                }

                AudioManager.AUDIOFOCUS_GAIN -> {
                    // Phone call finished, interruption ended
                    Log.i(TAG, "Audio focus regained")
                    if (isDucked) {
                        isDucked = false
                        onRestoreVolume()
                    }
                    if (pausedByTransientAudioFocus || pausedByPhoneCall) {
                        Log.i(TAG, "Resuming playback after call / transient interruption ended")
                        pausedByTransientAudioFocus = false
                        pausedByPhoneCall = false
                        _callStateDescription.value = "Call Ended • Resumed"
                        onResumePlayback("Interruption Ended")
                    }
                }

                AudioManager.AUDIOFOCUS_LOSS -> {
                    // Permanent audio focus loss
                    Log.i(TAG, "Audio focus permanently lost")
                    pausedByTransientAudioFocus = false
                    pausedByPhoneCall = false
                    if (isCurrentlyPlaying()) {
                        onPausePlayback("Permanent Focus Loss")
                    }
                }
            }
        }
    }

    /**
     * Start phone state monitoring and register telephony callbacks.
     */
    fun startListening() {
        if (_isPhoneStateReaderActive.value) return
        _isPhoneStateReaderActive.value = true

        registerTelephonyStateMonitoring()
        registerBroadcastReceivers()
        Log.i(TAG, "PhoneCallStateReader initialized and active")
    }

    /**
     * Stop phone state monitoring and unregister callbacks.
     */
    fun stopListening() {
        _isPhoneStateReaderActive.value = false
        unregisterTelephonyStateMonitoring()
        unregisterBroadcastReceivers()
        abandonAudioFocus()
    }

    /**
     * Request audio focus from the system before initiating playback.
     */
    fun requestAudioFocus(): Boolean {
        val am = audioManager ?: return true
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val attributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()

                val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(attributes)
                    .setAcceptsDelayedFocusGain(true)
                    .setOnAudioFocusChangeListener(audioFocusChangeListener)
                    .build()

                audioFocusRequest = request
                val result = am.requestAudioFocus(request)
                result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            } else {
                @Suppress("DEPRECATION")
                val result = am.requestAudioFocus(
                    audioFocusChangeListener,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN
                )
                result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed requesting audio focus: ${e.message}")
            true
        }
    }

    /**
     * Abandon audio focus when playback stops.
     */
    fun abandonAudioFocus() {
        val am = audioManager ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                audioFocusRequest?.let { am.abandonAudioFocusRequest(it) }
            } else {
                @Suppress("DEPRECATION")
                am.abandonAudioFocus(audioFocusChangeListener)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed abandoning audio focus: ${e.message}")
        }
    }

    /**
     * Handle incoming/active/idle call state transitions.
     */
    private fun handleCallState(state: Int) {
        coroutineScope.launch(Dispatchers.Main) {
            when (state) {
                TelephonyManager.CALL_STATE_RINGING -> {
                    Log.i(TAG, "Incoming Phone Call Ringing -> Pausing music")
                    _isCallActive.value = true
                    _callStateDescription.value = "Phone Call Ringing • Paused"
                    if (isCurrentlyPlaying()) {
                        pausedByPhoneCall = true
                        onPausePlayback("Incoming Call Ringing")
                    }
                }

                TelephonyManager.CALL_STATE_OFFHOOK -> {
                    Log.i(TAG, "Phone Call Off-Hook (Active/Dialing) -> Ensuring music is paused")
                    _isCallActive.value = true
                    _callStateDescription.value = "Phone Call Active • Paused"
                    if (isCurrentlyPlaying()) {
                        pausedByPhoneCall = true
                        onPausePlayback("Call Connected")
                    }
                }

                TelephonyManager.CALL_STATE_IDLE -> {
                    Log.i(TAG, "Phone Call Ended / Idle state detected")
                    _isCallActive.value = false
                    if (pausedByPhoneCall) {
                        Log.i(TAG, "Resuming music because phone call has ended")
                        pausedByPhoneCall = false
                        _callStateDescription.value = "Phone Call Ended • Resumed"
                        onResumePlayback("Call Ended")
                    } else {
                        _callStateDescription.value = "Phone Reader: Monitoring"
                    }
                }
            }
        }
    }

    private fun registerTelephonyStateMonitoring() {
        val tm = telephonyManager ?: return
        try {
            val hasPermission = try {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.READ_PHONE_STATE
                ) == PackageManager.PERMISSION_GRANTED
            } catch (_: Throwable) {
                false
            }

            if (!hasPermission) {
                Log.i(TAG, "Operating in zero-permission mode: AudioFocus handles phone call pausing and resuming")
                return
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val callback = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
                    override fun onCallStateChanged(state: Int) {
                        handleCallState(state)
                    }
                }
                telephonyCallback = callback
                tm.registerTelephonyCallback(context.mainExecutor, callback)
                Log.i(TAG, "TelephonyCallback registered")
            } else {
                @Suppress("DEPRECATION")
                val listener = object : PhoneStateListener() {
                    @Deprecated("Deprecated in Java")
                    override fun onCallStateChanged(state: Int, phoneNumber: String?) {
                        handleCallState(state)
                    }
                }
                legacyPhoneStateListener = listener
                @Suppress("DEPRECATION")
                tm.listen(listener, PhoneStateListener.LISTEN_CALL_STATE)
                Log.i(TAG, "Legacy PhoneStateListener registered")
            }
        } catch (e: Exception) {
            Log.d(TAG, "Telephony listener optional setup: ${e.message}")
        }
    }

    private fun unregisterTelephonyStateMonitoring() {
        val tm = telephonyManager ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (telephonyCallback as? TelephonyCallback)?.let {
                    tm.unregisterTelephonyCallback(it)
                }
                telephonyCallback = null
            } else {
                legacyPhoneStateListener?.let {
                    @Suppress("DEPRECATION")
                    tm.listen(it, PhoneStateListener.LISTEN_NONE)
                }
                legacyPhoneStateListener = null
            }
        } catch (e: Exception) {
            Log.d(TAG, "Error unregistering telephony listener: ${e.message}")
        }
    }

    private fun registerBroadcastReceivers() {
        val hasPermission = try {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_PHONE_STATE
            ) == PackageManager.PERMISSION_GRANTED
        } catch (_: Throwable) {
            false
        }

        // 1. Phone state change intent broadcast (if permission held)
        if (hasPermission) {
            try {
                val phoneFilter = IntentFilter(TelephonyManager.ACTION_PHONE_STATE_CHANGED)
                val phoneReceiver = object : BroadcastReceiver() {
                    override fun onReceive(context: Context?, intent: Intent?) {
                        if (intent?.action == TelephonyManager.ACTION_PHONE_STATE_CHANGED) {
                            val stateStr = intent.getStringExtra(TelephonyManager.EXTRA_STATE)
                            when (stateStr) {
                                TelephonyManager.EXTRA_STATE_RINGING -> handleCallState(TelephonyManager.CALL_STATE_RINGING)
                                TelephonyManager.EXTRA_STATE_OFFHOOK -> handleCallState(TelephonyManager.CALL_STATE_OFFHOOK)
                                TelephonyManager.EXTRA_STATE_IDLE -> handleCallState(TelephonyManager.CALL_STATE_IDLE)
                            }
                        }
                    }
                }
                phoneStateBroadcastReceiver = phoneReceiver
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    context.registerReceiver(phoneReceiver, phoneFilter, Context.RECEIVER_EXPORTED)
                } else {
                    context.registerReceiver(phoneReceiver, phoneFilter)
                }
            } catch (e: Exception) {
                Log.d(TAG, "Phone state broadcast receiver note: ${e.message}")
            }
        }

        // 2. Unplugged headphones / Bluetooth disconnect (ACTION_AUDIO_BECOMING_NOISY)
        try {
            val noisyFilter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
            val noisyReceiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                        Log.i(TAG, "Headphones/Bluetooth disconnected -> Pausing playback")
                        if (isCurrentlyPlaying()) {
                            onPausePlayback("Headset Disconnected")
                        }
                    }
                }
            }
            noisyAudioReceiver = noisyReceiver
            context.registerReceiver(noisyReceiver, noisyFilter)
        } catch (e: Exception) {
            Log.w(TAG, "Audio becoming noisy receiver registration: ${e.message}")
        }
    }

    private fun unregisterBroadcastReceivers() {
        phoneStateBroadcastReceiver?.let {
            try { context.unregisterReceiver(it) } catch (_: Exception) {}
            phoneStateBroadcastReceiver = null
        }
        noisyAudioReceiver?.let {
            try { context.unregisterReceiver(it) } catch (_: Exception) {}
            noisyAudioReceiver = null
        }
    }
}
