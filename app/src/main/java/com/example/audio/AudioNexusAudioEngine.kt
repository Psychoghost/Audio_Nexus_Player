package com.example.audio

import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioMixerAttributes
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaPlayer
import android.media.ToneGenerator
import android.media.audiofx.AudioEffect
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.Virtualizer
import android.media.audiofx.Visualizer
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.data.StationRepository
import com.example.model.AudioTrackItem
import com.example.model.EqualizerState
import com.example.model.deduplicated
import com.example.model.isDuplicateOf
import com.example.service.AudioNexusPlaybackService
import com.example.util.AudioFileInspector
import com.example.util.ContainerHeaderInfo
import com.example.util.DacCapabilityInfo
import com.example.util.DacCapabilityInspector
import com.example.util.NativeBitDepthMode
import com.example.util.PhoneCallStateReader
import com.example.util.SampleRateMode
import com.example.util.ShoutcastV2Helper
import com.example.widget.AudioNexusWidgetProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

class AudioNexusAudioEngine private constructor(private val context: Context) {

    companion object {
        private const val TAG = "AudioNexusEngine"

        @Volatile
        private var INSTANCE: AudioNexusAudioEngine? = null

        fun getInstance(context: Context): AudioNexusAudioEngine {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: AudioNexusAudioEngine(context.applicationContext).also { INSTANCE = it }
            }
        }

        /**
         * Executes one frame of Build 1 / Version 1 direct pulse visualizer ballistics:
         * - Driven strictly by the continuous monotonic [animClockSec] clock
         * - Direct pulse attack (instant snap upward) with 2.6f/sec linear bar decay
         * - Peak hold markers with 0.5f/sec linear decay
         * - Dynamic response to volume and active EQ preamp/bands/bass boost
         */
        internal fun stepBuild1VisualizerFrame(
            bandSmooth: FloatArray,
            currentPeaks: FloatArray,
            animClockSec: Double,
            dt: Float,
            volume: Float,
            eqState: EqualizerState,
            randomValues: FloatArray? = null
        ): Pair<List<Float>, List<Float>> {
            val numBands = bandSmooth.size
            val eqBands = eqState.bands
            val isEqEnabled = eqState.isEnabled
            val preampMultiplier = if (isEqEnabled) 10.0.pow(eqState.preampDb / 20.0).toFloat() else 1.0f
            val bassBoostFactor = if (isEqEnabled) (1.0f + (eqState.bassBoostStrength / 100.0f) * 0.85f) else 1.0f

            val beat = sin(animClockSec * 4.0 * Math.PI).toFloat()
            val subBeat = cos(animClockSec * 8.0 * Math.PI).toFloat()
            val fastJitter = (sin(animClockSec * 16.0 * Math.PI) * 0.5 + 0.5).toFloat()

            val newHeights = ArrayList<Float>(numBands)
            for (i in 0 until numBands) {
                val eqIndex = if (eqBands.isNotEmpty()) (i * eqBands.size / numBands).coerceIn(0, eqBands.size - 1) else 0
                val bandGainDb = if (isEqEnabled && eqBands.isNotEmpty()) eqBands[eqIndex] else 0f
                val bandMultiplier = 10.0.pow(bandGainDb / 20.0).toFloat()

                val freqTaper = 1.0f - (i * 0.02f)
                val boost = if (i < 4) bassBoostFactor else 1.0f
                val rndJitter = randomValues?.getOrNull(i * 2) ?: Random.nextFloat()
                val jitter = 0.80f + 0.38f * rndJitter

                val bandPhase = (animClockSec * (3.0 + i * 0.6)).toFloat()
                val rndHigh = randomValues?.getOrNull(i * 2 + 1) ?: Random.nextFloat()
                val rhythmPulse = when {
                    i < 5 -> ((beat * 0.5f + 0.5f).pow(2) * 0.68f + 0.28f) // Deep bass thump
                    i < 13 -> ((subBeat * 0.5f + 0.5f) * 0.52f + (sin(bandPhase) * 0.5f + 0.5f) * 0.30f + 0.18f) // Mids
                    else -> (fastJitter * 0.48f + rndHigh * 0.34f + 0.18f) // Highs & Cymbal peaks
                }

                val targetHeight = (rhythmPulse * jitter * freqTaper * volume * bandMultiplier * preampMultiplier * boost)
                    .coerceIn(0.06f, 0.98f)

                val prev = bandSmooth[i]
                val smoothed = if (targetHeight > prev) {
                    // Direct pulse attack: snaps immediately to peak values
                    targetHeight
                } else {
                    // Classic Audio Nexus snappy linear decay
                    (prev - (2.6f * dt)).coerceAtLeast(0.04f)
                }
                bandSmooth[i] = smoothed

                val prevPeak = currentPeaks[i]
                val newPeak = if (smoothed >= prevPeak) smoothed else (prevPeak - (0.5f * dt)).coerceAtLeast(smoothed)
                currentPeaks[i] = newPeak
                newHeights.add(smoothed)
            }
            return newHeights to currentPeaks.toList()
        }

        /**
         * Applies Version 1 visualizer ballistics (instant upward attack, 2.6f/sec linear bar decay,
         * 0.5f/sec floating peak-cap decay, and active EQ gain weighting) to a measured 20-band spectrum
         * (real decoded song FFT or radio stream approximation).
         */
        internal fun stepMeasuredSpectrumFrame(
            measuredBands20: FloatArray,
            bandSmooth: FloatArray,
            currentPeaks: FloatArray,
            dt: Float,
            volume: Float,
            eqState: EqualizerState
        ): Pair<List<Float>, List<Float>> {
            val numBands = bandSmooth.size
            val eqBands = eqState.bands
            val isEqEnabled = eqState.isEnabled
            val preampMultiplier = if (isEqEnabled) 10.0.pow(eqState.preampDb / 20.0).toFloat() else 1.0f
            val bassBoostFactor = if (isEqEnabled) (1.0f + (eqState.bassBoostStrength / 100.0f) * 0.85f) else 1.0f
            val volumeScale = 0.35f + 0.65f * volume.coerceIn(0f, 1f)

            val newHeights = ArrayList<Float>(numBands)
            for (i in 0 until numBands) {
                val raw = measuredBands20.getOrElse(i) { 0f }.coerceIn(0f, 1f)
                val targetHeight = if (raw <= 0.001f) {
                    0.04f
                } else {
                    val eqIndex = if (eqBands.isNotEmpty()) (i * eqBands.size / numBands).coerceIn(0, eqBands.size - 1) else 0
                    val bandGainDb = if (isEqEnabled && eqBands.isNotEmpty()) eqBands[eqIndex] else 0f
                    val bandMultiplier = 10.0.pow(bandGainDb / 20.0).toFloat()
                    val boost = if (i < 4) bassBoostFactor else 1.0f
                    (raw * volumeScale * bandMultiplier * preampMultiplier * boost).coerceIn(0.05f, 0.98f)
                }

                val prev = bandSmooth[i]
                val smoothed = if (targetHeight > prev) {
                    // Instant upward attack matching song transients
                    targetHeight
                } else {
                    // Version 1 linear bar decay
                    (prev - (2.6f * dt)).coerceAtLeast(0.04f)
                }
                bandSmooth[i] = smoothed

                val prevPeak = currentPeaks[i]
                val newPeak = if (smoothed >= prevPeak) smoothed else (prevPeak - (0.5f * dt)).coerceAtLeast(smoothed)
                currentPeaks[i] = newPeak
                newHeights.add(smoothed)
            }
            return newHeights to currentPeaks.toList()
        }
    }

    private val coroutineScope = CoroutineScope(Dispatchers.Main + Job())
    private val stationRepo = StationRepository.getInstance(context)

    private var mediaPlayer: MediaPlayer? = null
    private var pcmAudioTrack: AudioTrack? = null
    private var pcmPlaybackJob: Job? = null
    private var currentPfd: ParcelFileDescriptor? = null

    // Audio effects
    private var hardwareEqualizer: Equalizer? = null
    private var hardwareBassBoost: BassBoost? = null
    private var hardwareVirtualizer: Virtualizer? = null
    private var hardwareVisualizer: Visualizer? = null
    private val dynamicsController = DynamicsProcessingController()
    private val dynamicBallisticsState = DynamicBallisticsState()
    private val pcmSpectrumAnalyzer = PcmSpectrumAnalyzer()

    // Check if the native AudioFlinger HAL supports visualization effect
    private var isHardwareVisualizerSupported: Boolean = try {
        val effects = AudioEffect.queryEffects()
        effects?.any {
            it.type == UUID.fromString("e46b26a0-dddd-11db-8afd-0002a5d5c51b")
        } == true
    } catch (_: Throwable) {
        false
    }

    // State flows - initialized with saved playlist if exists, otherwise empty (no stock audio)
    private val _playlist = MutableStateFlow<List<AudioTrackItem>>(stationRepo.getSavedPlaylist().deduplicated())
    val playlist: StateFlow<List<AudioTrackItem>> = _playlist.asStateFlow()

    private val _currentTrackIndex = MutableStateFlow(0)
    val currentTrackIndex: StateFlow<Int> = _currentTrackIndex.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _playbackPositionMs = MutableStateFlow(0L)
    val playbackPositionMs: StateFlow<Long> = _playbackPositionMs.asStateFlow()

    private val _durationMs = MutableStateFlow(0L)
    val durationMs: StateFlow<Long> = _durationMs.asStateFlow()

    private val _volume = MutableStateFlow(0.85f)
    val volume: StateFlow<Float> = _volume.asStateFlow()

    private val _balance = MutableStateFlow(0.0f) // -1.0 (Left) to +1.0 (Right)
    val balance: StateFlow<Float> = _balance.asStateFlow()

    private val _isBuffering = MutableStateFlow(false)
    val isBuffering: StateFlow<Boolean> = _isBuffering.asStateFlow()

    private val _isShuffle = MutableStateFlow(false)
    val isShuffle: StateFlow<Boolean> = _isShuffle.asStateFlow()

    private val _isRepeat = MutableStateFlow(false)
    val isRepeat: StateFlow<Boolean> = _isRepeat.asStateFlow()

    private val _equalizerState = MutableStateFlow(stationRepo.getSavedEqualizerState())
    val equalizerState: StateFlow<EqualizerState> = _equalizerState.asStateFlow()

    // 20 visualizer spectrum bar heights (0.0f to 1.0f) with peak values
    private val _visualizerBands = MutableStateFlow(List(20) { 0.05f })
    val visualizerBands: StateFlow<List<Float>> = _visualizerBands.asStateFlow()

    private val _peakBands = MutableStateFlow(List(20) { 0.05f })
    val peakBands: StateFlow<List<Float>> = _peakBands.asStateFlow()

    private val _dynamicEqSnapshot = MutableStateFlow(
        DynamicsProcessingBallisticsEngine.idleSnapshot(stationRepo.getSavedEqualizerState())
    )
    val dynamicEqSnapshot: StateFlow<DynamicEqVisualizerSnapshot> = _dynamicEqSnapshot.asStateFlow()

    private val _streamIcyTitle = MutableStateFlow<String?>(null)
    val streamIcyTitle: StateFlow<String?> = _streamIcyTitle.asStateFlow()

    private var progressJob: Job? = null
    private var visualizerJob: Job? = null
    private var streamMetadataJob: Job? = null

    // Bit-Perfect, Native 16/24/32-bit DAC Capabilities & Output Engine State
    private val _dacCapabilities = MutableStateFlow(DacCapabilityInspector.inspect(context))
    val dacCapabilities: StateFlow<DacCapabilityInfo> = _dacCapabilities.asStateFlow()

    private val _nativeBitDepthMode = MutableStateFlow(
        NativeBitDepthMode.fromString(stationRepo.getNativeBitDepthMode())
    )
    val nativeBitDepthMode: StateFlow<NativeBitDepthMode> = _nativeBitDepthMode.asStateFlow()

    private val _sampleRateMode = MutableStateFlow(
        SampleRateMode.fromString(stationRepo.getSampleRateMode())
    )
    val sampleRateMode: StateFlow<SampleRateMode> = _sampleRateMode.asStateFlow()

    private var audioDeviceCallback: AudioDeviceCallback? = null

    private val _isBitPerfect = MutableStateFlow(stationRepo.isBitPerfectEnabled())
    val isBitPerfect: StateFlow<Boolean> = _isBitPerfect.asStateFlow()

    private val _is32BitFloat = MutableStateFlow(stationRepo.is32BitFloatEnabled())
    val is32BitFloat: StateFlow<Boolean> = _is32BitFloat.asStateFlow()

    @Volatile
    private var activeOutputSummary: String? = null

    private val _audioOutputInfo = MutableStateFlow(_dacCapabilities.value.compactStatusLabel)
    val audioOutputInfo: StateFlow<String> = _audioOutputInfo.asStateFlow()

    private val playbackSessionId = AtomicLong(0L)
    private val pendingSeekMs = AtomicLong(-1L)

    @Volatile
    private var isPausedFlag = false

    @Volatile
    private var livePcmPeakLevel = 0f

    fun refreshDacCapabilities() {
        val fresh = DacCapabilityInspector.inspect(context)
        _dacCapabilities.value = fresh
        var changed = false
        // If user forced 16/24/32-bit or an explicit sample rate on a DAC that is no longer attached, auto-fallback safely to AUTO
        val currentMode = _nativeBitDepthMode.value
        val validBitDepth = when (currentMode) {
            NativeBitDepthMode.PCM_16 -> if (fresh.supports16Bit) currentMode else NativeBitDepthMode.AUTO
            NativeBitDepthMode.PCM_24 -> if (fresh.supports24BitNative) currentMode else NativeBitDepthMode.AUTO
            NativeBitDepthMode.PCM_32 -> if (fresh.supports32BitNative) currentMode else NativeBitDepthMode.AUTO
            else -> currentMode
        }
        if (validBitDepth != currentMode) {
            _nativeBitDepthMode.value = validBitDepth
            stationRepo.setNativeBitDepthMode(validBitDepth.name)
            changed = true
        }
        val currentRateMode = _sampleRateMode.value
        if (!currentRateMode.isSupportedOnDac(fresh)) {
            _sampleRateMode.value = SampleRateMode.AUTO
            stationRepo.setSampleRateMode(SampleRateMode.AUTO.name)
            changed = true
        }
        activeOutputSummary = null
        updateAudioOutputInfo()
        if (changed) {
            renegotiateCurrentLocalTrack()
        }
    }

    fun setNativeBitDepthMode(mode: NativeBitDepthMode) {
        val caps = _dacCapabilities.value
        val validMode = when (mode) {
            NativeBitDepthMode.PCM_16 -> if (caps.supports16Bit) mode else return
            NativeBitDepthMode.PCM_24 -> if (caps.supports24BitNative) mode else return
            NativeBitDepthMode.PCM_32 -> if (caps.supports32BitNative) mode else return
            else -> mode
        }
        val modeChanged = _nativeBitDepthMode.value != validMode
        _nativeBitDepthMode.value = validMode
        stationRepo.setNativeBitDepthMode(validMode.name)
        activeOutputSummary = null
        updateAudioOutputInfo()
        if (modeChanged) {
            renegotiateCurrentLocalTrack()
        }
    }

    fun setSampleRateMode(mode: SampleRateMode) {
        val caps = _dacCapabilities.value
        if (!mode.isSupportedOnDac(caps)) return
        val modeChanged = _sampleRateMode.value != mode
        _sampleRateMode.value = mode
        stationRepo.setSampleRateMode(mode.name)
        activeOutputSummary = null
        updateAudioOutputInfo()
        if (modeChanged) {
            renegotiateCurrentLocalTrack()
        }
    }

    fun setBitPerfect(enabled: Boolean) {
        val changed = _isBitPerfect.value != enabled
        _isBitPerfect.value = enabled
        stationRepo.setBitPerfectEnabled(enabled)
        activeOutputSummary = null
        updateAudioOutputInfo()
        val eqEnabled = _equalizerState.value.isEnabled
        if (enabled) {
            hardwareEqualizer?.enabled = false
            hardwareBassBoost?.enabled = false
            hardwareVirtualizer?.enabled = false
        } else {
            hardwareEqualizer?.enabled = eqEnabled
            hardwareBassBoost?.enabled = eqEnabled
            hardwareVirtualizer?.enabled = eqEnabled
        }
        dynamicsController.applyEqConfig(_equalizerState.value, enabled)
        if (!_isPlaying.value) {
            _dynamicEqSnapshot.value = DynamicsProcessingBallisticsEngine.idleSnapshot(
                eqState = _equalizerState.value,
                isHardwareAttached = dynamicsController.isAttached,
                attachedAudioSessionId = dynamicsController.currentSessionId,
                isBitPerfect = enabled
            )
        }
        if (changed) {
            val restarted = renegotiateCurrentLocalTrack()
            if (!restarted && !enabled) {
                val sessionId = pcmAudioTrack?.audioSessionId ?: mediaPlayer?.audioSessionId ?: 0
                if (sessionId > 0 && (hardwareEqualizer == null || !dynamicsController.isAttached)) {
                    attachAudioEffects(sessionId)
                }
                syncEqualizerBands()
            }
        }
    }

    fun set32BitFloat(enabled: Boolean) {
        val changed = _is32BitFloat.value != enabled
        _is32BitFloat.value = enabled
        stationRepo.set32BitFloatEnabled(enabled)
        activeOutputSummary = null
        updateAudioOutputInfo()
        if (changed) {
            renegotiateCurrentLocalTrack()
        }
    }

    private fun renegotiateCurrentLocalTrack(): Boolean {
        val track = currentTrack ?: return false
        if (track.isStream) return false
        val hasActivePipeline = pcmPlaybackJob?.isActive == true || mediaPlayer != null || pcmAudioTrack != null
        if (!hasActivePipeline) return false
        val resumePos = _playbackPositionMs.value
        val wasPlaying = _isPlaying.value
        playTrack(_currentTrackIndex.value, initialSeekMs = resumePos, startPaused = !wasPlaying)
        return true
    }

    private fun updateAudioOutputInfo() {
        val active = activeOutputSummary
        if (!active.isNullOrBlank()) {
            _audioOutputInfo.value = active
            return
        }
        val caps = _dacCapabilities.value
        val bp = if (_isBitPerfect.value) "Bit-Perfect" else "DSP Active"
        val depthLabel = when (_nativeBitDepthMode.value) {
            NativeBitDepthMode.AUTO -> "Native Auto"
            NativeBitDepthMode.PCM_16 -> if (caps.supports16Bit) "16-Bit Native DAC" else "Native Auto"
            NativeBitDepthMode.PCM_24 -> if (caps.supports24BitNative) "24-Bit Native DAC" else "Native Auto"
            NativeBitDepthMode.PCM_32 -> if (caps.supports32BitNative) "32-Bit Native DAC" else "Native Auto"
        }
        val rateLabel = _sampleRateMode.value.shortLabel
        _audioOutputInfo.value = "${caps.activeOutputTypeLabel} • $depthLabel • $rateLabel • $bp"
    }

    // Phone Call State Reader & Audio Focus Interruption Manager
    private val _isPauseOnCallEnabled = MutableStateFlow(stationRepo.isPauseOnCallEnabled())
    val isPauseOnCallEnabled: StateFlow<Boolean> = _isPauseOnCallEnabled.asStateFlow()

    private var duckMultiplier = 1.0f

    private val phoneCallReader = PhoneCallStateReader(
        context = context,
        coroutineScope = coroutineScope,
        onPausePlayback = { reason ->
            if (_isPauseOnCallEnabled.value) {
                Log.i(TAG, "PhoneCallStateReader auto-pause triggered: $reason")
                if (_isPlaying.value) {
                    pause()
                }
            }
        },
        onResumePlayback = { reason ->
            if (_isPauseOnCallEnabled.value) {
                Log.i(TAG, "PhoneCallStateReader auto-resume triggered: $reason")
                if (!_isPlaying.value && _playlist.value.isNotEmpty()) {
                    resume()
                }
            }
        },
        onDuckVolume = { factor ->
            if (_isPauseOnCallEnabled.value) {
                setDuckedVolume(factor)
            }
        },
        onRestoreVolume = {
            restoreDuckedVolume()
        },
        isCurrentlyPlaying = { _isPlaying.value }
    )

    val phoneCallStateDescription: StateFlow<String> = phoneCallReader.callStateDescription
    val isCallActive: StateFlow<Boolean> = phoneCallReader.isCallActive

    fun setPauseOnCallEnabled(enabled: Boolean) {
        _isPauseOnCallEnabled.value = enabled
        stationRepo.setPauseOnCallEnabled(enabled)
        if (enabled) {
            phoneCallReader.startListening()
        } else {
            phoneCallReader.stopListening()
        }
    }

    private fun setDuckedVolume(factor: Float) {
        duckMultiplier = factor.coerceIn(0.1f, 1.0f)
        applyVolumeAndBalance()
    }

    private fun restoreDuckedVolume() {
        duckMultiplier = 1.0f
        applyVolumeAndBalance()
    }

    private val _currentTrack = MutableStateFlow<AudioTrackItem?>(_playlist.value.getOrNull(_currentTrackIndex.value))
    val currentTrackFlow: StateFlow<AudioTrackItem?> = _currentTrack.asStateFlow()

    val currentTrack: AudioTrackItem?
        get() = _currentTrack.value

    fun updateCurrentTrackArtwork(artworkUri: String) {
        val index = _currentTrackIndex.value
        val list = _playlist.value.toMutableList()
        if (index in list.indices) {
            val updated = list[index].copy(artworkUri = artworkUri)
            list[index] = updated
            _playlist.value = list
            _currentTrack.value = updated
        }
    }

    init {
        // Restore last played song if available in saved playlist
        val pl = _playlist.value
        val savedTrackId = stationRepo.getLastPlayedTrackId()
        val savedIndex = stationRepo.getLastPlayedTrackIndex()
        val restoredIndex = if (savedTrackId != null) {
            val found = pl.indexOfFirst { it.id == savedTrackId }
            if (found >= 0) found else savedIndex.coerceIn(0, (pl.size - 1).coerceAtLeast(0))
        } else {
            savedIndex.coerceIn(0, (pl.size - 1).coerceAtLeast(0))
        }
        if (pl.isNotEmpty()) {
            _currentTrackIndex.value = restoredIndex
            val restoredTrack = pl.getOrNull(restoredIndex)
            _currentTrack.value = restoredTrack
            _durationMs.value = restoredTrack?.durationMs ?: 0L
        }

        coroutineScope.launch {
            combine(_playlist, _currentTrackIndex) { playlist, idx ->
                playlist.getOrNull(idx)
            }.collect { track ->
                _currentTrack.value = track
            }
        }
        startVisualizerLoop()
        if (_isPauseOnCallEnabled.value) {
            phoneCallReader.startListening()
        }
        audioDeviceCallback = DacCapabilityInspector.registerDeviceCallback(context) { info ->
            coroutineScope.launch(Dispatchers.Main) {
                _dacCapabilities.value = info
                val mode = _nativeBitDepthMode.value
                if (mode == NativeBitDepthMode.PCM_16 && !info.supports16Bit) {
                    _nativeBitDepthMode.value = NativeBitDepthMode.AUTO
                    stationRepo.setNativeBitDepthMode(NativeBitDepthMode.AUTO.name)
                } else if (mode == NativeBitDepthMode.PCM_24 && !info.supports24BitNative) {
                    _nativeBitDepthMode.value = NativeBitDepthMode.AUTO
                    stationRepo.setNativeBitDepthMode(NativeBitDepthMode.AUTO.name)
                } else if (mode == NativeBitDepthMode.PCM_32 && !info.supports32BitNative) {
                    _nativeBitDepthMode.value = NativeBitDepthMode.AUTO
                    stationRepo.setNativeBitDepthMode(NativeBitDepthMode.AUTO.name)
                }
                if (!_sampleRateMode.value.isSupportedOnDac(info)) {
                    _sampleRateMode.value = SampleRateMode.AUTO
                    stationRepo.setSampleRateMode(SampleRateMode.AUTO.name)
                }
                updateAudioOutputInfo()
            }
        }
        val initialCaps = _dacCapabilities.value
        val initialMode = _nativeBitDepthMode.value
        val validatedInitialMode = when (initialMode) {
            NativeBitDepthMode.PCM_16 -> if (initialCaps.supports16Bit) initialMode else NativeBitDepthMode.AUTO
            NativeBitDepthMode.PCM_24 -> if (initialCaps.supports24BitNative) initialMode else NativeBitDepthMode.AUTO
            NativeBitDepthMode.PCM_32 -> if (initialCaps.supports32BitNative) initialMode else NativeBitDepthMode.AUTO
            else -> initialMode
        }
        if (validatedInitialMode != initialMode) {
            _nativeBitDepthMode.value = validatedInitialMode
            stationRepo.setNativeBitDepthMode(validatedInitialMode.name)
        }
        if (!_sampleRateMode.value.isSupportedOnDac(initialCaps)) {
            _sampleRateMode.value = SampleRateMode.AUTO
            stationRepo.setSampleRateMode(SampleRateMode.AUTO.name)
        }
        updateAudioOutputInfo()
    }

    /**
     * Batch-updates inspected metadata on existing tracks in memory without interrupting playback.
     */
    fun updateTracksMetadata(updatedById: Map<String, AudioTrackItem>) {
        if (updatedById.isEmpty()) return
        val currentList = _playlist.value
        var changed = false
        val newList = currentList.map { existing ->
            val replacement = updatedById[existing.id]
            if (replacement != null && replacement != existing) {
                changed = true
                replacement
            } else {
                existing
            }
        }
        if (changed) {
            _playlist.value = newList
            val activeIdx = _currentTrackIndex.value
            val updatedCurrent = newList.getOrNull(activeIdx)
            if (updatedCurrent != null) {
                _currentTrack.value = updatedCurrent
                if (!updatedCurrent.isStream && updatedCurrent.durationMs > 0L && _durationMs.value <= 0L) {
                    _durationMs.value = updatedCurrent.durationMs
                }
                updateServiceAndWidget()
            }
        }
    }

    private fun updateTrackInPlace(updated: AudioTrackItem) {
        val list = _playlist.value.toMutableList()
        val idx = list.indexOfFirst { it.id == updated.id || it.uri == updated.uri }
        if (idx >= 0) {
            list[idx] = updated
            _playlist.value = list
        }
        if (_currentTrack.value?.id == updated.id || _currentTrack.value?.uri == updated.uri) {
            _currentTrack.value = updated
            if (!updated.isStream && updated.durationMs > 0L) {
                _durationMs.value = updated.durationMs
            }
        }
    }

    fun playTrack(index: Int, initialSeekMs: Long = 0L, startPaused: Boolean = false) {
        val tracks = _playlist.value
        if (index !in tracks.indices) return

        val sessionId = playbackSessionId.incrementAndGet()
        isPausedFlag = startPaused
        pendingSeekMs.set(-1L)
        activeOutputSummary = null

        _currentTrackIndex.value = index
        val track = tracks[index]
        _currentTrack.value = track
        stationRepo.saveLastPlayedTrack(track.id, index)
        val previousPcmJob = stopPlayback(incrementSession = false)

        _playbackPositionMs.value = initialSeekMs.coerceAtLeast(0L)
        _durationMs.value = track.durationMs
        _streamIcyTitle.value = null
        if (startPaused) {
            _isPlaying.value = false
        }

        if (visualizerJob?.isActive != true) {
            startVisualizerLoop()
        }

        playMediaUri(
            track = track,
            sessionId = sessionId,
            previousPcmJob = previousPcmJob,
            initialSeekMs = initialSeekMs.coerceAtLeast(0L),
            startPaused = startPaused
        )
        updateServiceAndWidget()
    }

    private fun playMediaUri(
        track: AudioTrackItem,
        sessionId: Long = playbackSessionId.get(),
        previousPcmJob: Job? = null,
        initialSeekMs: Long = 0L,
        startPaused: Boolean = false
    ) {
        val uri = Uri.parse(track.uri)
        val scheme = uri.scheme?.lowercase() ?: ""
        val isHttpStream = track.isStream || scheme == "http" || scheme == "https"

        if (isHttpStream) {
            playViaMediaPlayer(track, sessionId, initialSeekMs, startPaused)
            return
        }

        if (!startPaused && _isPauseOnCallEnabled.value) {
            phoneCallReader.requestAudioFocus()
        }
        _isBuffering.value = true

        pcmPlaybackJob = coroutineScope.launch(Dispatchers.IO) {
            // Wait for any previous AudioTrack pipeline to finish stopping & releasing on its own thread
            try {
                previousPcmJob?.cancelAndJoin()
            } catch (_: Throwable) {}

            if (playbackSessionId.get() != sessionId || !isActive) return@launch

            // Inspect real container & codec specs before building native AudioTrack output
            val inspectedTrack = try {
                if (track.sampleRateHz <= 0 || track.fileSizeBytes <= 0L || track.bitrateBps <= 0 || track.bitsPerSample <= 0) {
                    val fresh = AudioFileInspector.inspectTrackItem(context, track)
                    withContext(Dispatchers.Main) {
                        if (playbackSessionId.get() == sessionId) {
                            updateTrackInPlace(fresh)
                            updateServiceAndWidget()
                        }
                    }
                    fresh
                } else {
                    track
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Track inspection skipped: ${t.message}")
                track
            }

            if (playbackSessionId.get() != sessionId || !isActive) return@launch

            val headerInfo = probeLocalContainerHeader(uri, inspectedTrack.cleanFormatLabel, inspectedTrack.fileSizeBytes)

            var playedNatively = when {
                headerInfo != null && headerInfo.detectedFormat == "WAV" && headerInfo.audioDataSize > 0L -> {
                    playDirectRiffWaveLoop(inspectedTrack, uri, headerInfo, sessionId, initialSeekMs)
                }
                headerInfo != null && headerInfo.detectedFormat == "AIFF" && headerInfo.audioDataSize > 0L -> {
                    playDirectAiffLoop(inspectedTrack, uri, headerInfo, sessionId, initialSeekMs)
                }
                headerInfo != null && headerInfo.detectedFormat == "FLAC" -> {
                    playDirectFlacLoop(inspectedTrack, uri, headerInfo, sessionId, initialSeekMs)
                }
                else -> {
                    playMediaCodecNativeLoop(inspectedTrack, uri, sessionId, initialSeekMs)
                }
            }

            if (!playedNatively &&
                headerInfo != null &&
                headerInfo.detectedFormat == "FLAC" &&
                playbackSessionId.get() == sessionId &&
                isActive
            ) {
                Log.w(TAG, "Direct FLAC decoder falling back to MediaCodec for ${inspectedTrack.title}")
                playedNatively = playMediaCodecNativeLoop(inspectedTrack, uri, sessionId, initialSeekMs)
            }

            if (!playedNatively && playbackSessionId.get() == sessionId && isActive) {
                withContext(Dispatchers.Main) {
                    if (playbackSessionId.get() == sessionId) {
                        Log.i(TAG, "Falling back to MediaPlayer for ${inspectedTrack.title} (${inspectedTrack.format})")
                        playViaMediaPlayer(inspectedTrack, sessionId, initialSeekMs, isPausedFlag)
                    }
                }
            }
        }
    }

    private fun probeLocalContainerHeader(uri: Uri, hintFormat: String, knownSize: Long): ContainerHeaderInfo? {
        return try {
            openLocalInputStream(uri)?.use { stream ->
                AudioFileInspector.parseContainerHeader(BufferedInputStream(stream, 16384), hintFormat, knownSize)
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun openLocalInputStream(uri: Uri): InputStream? {
        if (uri.scheme.equals("file", ignoreCase = true) || uri.scheme.isNullOrBlank()) {
            val path = uri.path
            if (!path.isNullOrBlank()) {
                val f = File(path)
                if (f.exists() && f.canRead()) {
                    return FileInputStream(f)
                }
            }
        }
        return context.contentResolver.openInputStream(uri)
    }

    private fun playViaMediaPlayer(
        track: AudioTrackItem,
        sessionId: Long = playbackSessionId.get(),
        initialSeekMs: Long = 0L,
        startPaused: Boolean = false
    ) {
        try {
            if (playbackSessionId.get() != sessionId) return
            if (!startPaused && _isPauseOnCallEnabled.value) {
                phoneCallReader.requestAudioFocus()
            }
            _isBuffering.value = true
            val uri = Uri.parse(track.uri)
            val scheme = uri.scheme?.lowercase() ?: ""

            val mp = MediaPlayer().apply {
                val attrBuilder = AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                setAudioAttributes(attrBuilder.build())
                setWakeMode(context, PowerManager.PARTIAL_WAKE_LOCK)

                if (scheme == "content") {
                    try {
                        val pfd = context.contentResolver.openFileDescriptor(uri, "r")
                        if (pfd != null) {
                            currentPfd = pfd
                            setDataSource(pfd.fileDescriptor)
                        } else {
                            setDataSource(context, uri)
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "ContentResolver FD failed, falling back to uri: ${e.message}")
                        setDataSource(context, uri)
                    }
                } else if (scheme == "http" || scheme == "https") {
                    var safeUriStr = if (track.uri.contains(" ")) {
                        track.uri.replace(" ", "%20")
                    } else {
                        track.uri
                    }
                    if (safeUriStr.contains("stream.rcast.net/73952", ignoreCase = true) ||
                        safeUriStr.contains("rcast.net/73952", ignoreCase = true) ||
                        safeUriStr.contains("rcast.net/dir/73952", ignoreCase = true)
                    ) {
                        safeUriStr = "https://s3.free-shoutcast.com/stream/18246"
                    }
                    val streamUri = Uri.parse(safeUriStr)
                    val headers = mapOf(
                        "User-Agent" to "AudioNexus-ShoutcastV2/8.0 (Android Hi-Fi)",
                        "Accept" to "*/*",
                        "Connection" to "keep-alive"
                    )
                    try {
                        setDataSource(context, streamUri, headers)
                    } catch (e: Exception) {
                        Log.w(TAG, "setDataSource with headers failed, trying direct string: ${e.message}")
                        setDataSource(safeUriStr)
                    }
                    startShoutcastMetadataTracker(safeUriStr)
                } else if (scheme.isBlank() && track.uri.startsWith("/")) {
                    setDataSource(track.uri)
                } else {
                    setDataSource(context, uri)
                }

                setOnPreparedListener { player ->
                    if (playbackSessionId.get() != sessionId) {
                        try { player.release() } catch (_: Throwable) {}
                        return@setOnPreparedListener
                    }
                    _isBuffering.value = false
                    if (!_isBitPerfect.value) {
                        attachAudioEffects(player.audioSessionId)
                    }
                    applyVolumeAndBalance()
                    if (!track.isStream && initialSeekMs > 0L) {
                        try { player.seekTo(initialSeekMs.toInt()) } catch (_: Throwable) {}
                    }
                    val shouldStart = !startPaused && !isPausedFlag
                    if (shouldStart) {
                        player.start()
                        _isPlaying.value = true
                        isPausedFlag = false
                        startProgressTracker()
                    } else {
                        _isPlaying.value = false
                        isPausedFlag = true
                    }
                    val dur = if (track.isStream) 0L else player.duration.toLong().coerceAtLeast(track.durationMs)
                    _durationMs.value = dur
                    activeOutputSummary = "${track.bitDepth} • ${track.sampleRate} • ${if (track.isStream) "Stream" else "System Media"}"
                    updateAudioOutputInfo()
                    if (visualizerJob?.isActive != true) {
                        startVisualizerLoop()
                    }
                    updateServiceAndWidget()
                }

                setOnCompletionListener {
                    if (playbackSessionId.get() != sessionId) return@setOnCompletionListener
                    if (track.isStream) {
                        Log.i(TAG, "Radio stream closed connection. Auto-reconnecting ${track.title}...")
                        _streamIcyTitle.value = "Reconnecting stream..."
                        coroutineScope.launch {
                            delay(1200)
                            if (playbackSessionId.get() == sessionId && (_isPlaying.value || currentTrack?.id == track.id)) {
                                playViaMediaPlayer(track, sessionId)
                            }
                        }
                    } else if (_isRepeat.value) {
                        playTrack(_currentTrackIndex.value)
                    } else {
                        nextTrack()
                    }
                }

                setOnErrorListener { _, what, extra ->
                    Log.w(TAG, "MediaPlayer error: what=$what, extra=$extra for track ${track.title}")
                    _isBuffering.value = false
                    if (track.isStream && playbackSessionId.get() == sessionId) {
                        _streamIcyTitle.value = "Station Reconnecting..."
                        coroutineScope.launch {
                            delay(1500)
                            if (playbackSessionId.get() != sessionId) return@launch
                            var retryTrack = track
                            if (track.uri.contains("rcast.net") && !track.uri.contains("free-shoutcast.com")) {
                                retryTrack = track.copy(uri = "https://s3.free-shoutcast.com/stream/18246")
                            }
                            playViaMediaPlayer(retryTrack, sessionId)
                        }
                        return@setOnErrorListener true
                    }
                    _isPlaying.value = false
                    true
                }

                setOnBufferingUpdateListener { _, percent ->
                    if (percent < 100 && track.isStream) {
                        _streamIcyTitle.value = "Buffering ${percent}%"
                    }
                }

                prepareAsync()
            }
            mediaPlayer = mp
        } catch (e: Exception) {
            Log.e(TAG, "Error preparing track: ${e.message}")
            _isBuffering.value = false
            _isPlaying.value = false
        }
    }

    /**
     * Plays uncompressed RIFF/WAV files directly via native AudioTrack at exact source/DAC resolution
     * (16-bit, 24-bit packed, 32-bit Int, or 32-bit IEEE Float) and native sample rate.
     * Supports arbitrary file sizes via bounded streaming, clean pause/resume without advancing tracks,
     * and accurate byte-offset seeking.
     */
    private suspend fun playDirectRiffWaveLoop(
        track: AudioTrackItem,
        uri: Uri,
        header: ContainerHeaderInfo,
        sessionId: Long,
        initialSeekMs: Long = 0L
    ): Boolean {
        return playDirectPcmStreamLoop(
            track = track,
            uri = uri,
            header = header,
            srcIsBigEndian = false,
            sessionId = sessionId,
            initialSeekMs = initialSeekMs
        )
    }

    private suspend fun playDirectAiffLoop(
        track: AudioTrackItem,
        uri: Uri,
        header: ContainerHeaderInfo,
        sessionId: Long,
        initialSeekMs: Long = 0L
    ): Boolean {
        return playDirectPcmStreamLoop(
            track = track,
            uri = uri,
            header = header,
            srcIsBigEndian = true,
            sessionId = sessionId,
            initialSeekMs = initialSeekMs
        )
    }

    private suspend fun playDirectPcmStreamLoop(
        track: AudioTrackItem,
        uri: Uri,
        header: ContainerHeaderInfo,
        srcIsBigEndian: Boolean,
        sessionId: Long,
        initialSeekMs: Long = 0L
    ): Boolean {
        var inputStream: InputStream? = null
        var audioTrack: AudioTrack? = null
        var negotiatedOk = false

        try {
            val sampleRate = header.sampleRateHz.takeIf { it > 0 } ?: 44100
            val channels = header.channelCount.coerceIn(1, 8)
            val srcBits = header.bitsPerSample.takeIf { it > 0 } ?: 16
            val srcFloat = header.isFloatPcm
            val dataOffset = header.audioDataOffset.coerceAtLeast(0L)
            val dataSize = header.audioDataSize.coerceAtLeast(0L)
            val bytesPerSampleSrc = (srcBits / 8).coerceIn(1, 4)
            val frameSizeSrc = channels * bytesPerSampleSrc
            val bytesPerSecondSrc = sampleRate.toLong() * frameSizeSrc.toLong()

            if (bytesPerSecondSrc <= 0L || dataSize <= 0L) return false

            val negotiation = AudioTrackOutputHelper.buildNativeAudioTrack(
                context = context,
                desiredSampleRateHz = sampleRate,
                desiredChannelCount = channels,
                sourceBitsPerSample = srcBits,
                sourceIsFloat = srcFloat,
                nativeMode = _nativeBitDepthMode.value,
                dacInfo = _dacCapabilities.value,
                isBitPerfect = _isBitPerfect.value,
                is32BitFloatPreferred = _is32BitFloat.value,
                sampleRateMode = _sampleRateMode.value
            )
            val resampler: PcmResampler? = if (sampleRate != negotiation.outputSampleRateHz) {
                PcmResampler(
                    sourceSampleRateHz = sampleRate,
                    targetSampleRateHz = negotiation.outputSampleRateHz,
                    channelCount = negotiation.outputChannelCount
                )
            } else null

            audioTrack = negotiation.audioTrack
            pcmAudioTrack = audioTrack
            negotiatedOk = true

            val startByte = if (initialSeekMs > 0L) {
                ((initialSeekMs * bytesPerSecondSrc) / 1000L)
                    .let { (it / frameSizeSrc) * frameSizeSrc }
                    .coerceIn(0L, dataSize)
            } else 0L

            inputStream = openLocalInputStream(uri) ?: return false
            AudioFileInspector.skipExactly(inputStream, dataOffset + startByte)

            val trackDurationMs = if (header.durationMs > 0L) header.durationMs else (dataSize * 1000L) / bytesPerSecondSrc

            withContext(Dispatchers.Main) {
                if (playbackSessionId.get() != sessionId) return@withContext
                val updatedTrack = track.copy(
                    durationMs = if (track.durationMs > 0L) track.durationMs else trackDurationMs,
                    sampleRateHz = sampleRate,
                    sampleRate = AudioFileInspector.formatSampleRate(sampleRate),
                    bitsPerSample = srcBits,
                    bitDepth = AudioFileInspector.formatBitDepth(srcBits, srcFloat),
                    bitrateBps = if (header.bitrateBps > 0) header.bitrateBps else (bytesPerSecondSrc * 8L).toInt(),
                    bitrate = AudioFileInspector.formatBitrate(if (header.bitrateBps > 0) header.bitrateBps else (bytesPerSecondSrc * 8L).toInt()),
                    channelCount = channels
                )
                updateTrackInPlace(updatedTrack)
                activeOutputSummary = negotiation.outputSummary
                updateAudioOutputInfo()

                if (!_isBitPerfect.value) {
                    attachAudioEffects(audioTrack.audioSessionId)
                }
                applyVolumeAndBalance()
                if (!isPausedFlag) {
                    audioTrack.play()
                }
                _playbackPositionMs.value = (startByte * 1000L) / bytesPerSecondSrc
                _durationMs.value = updatedTrack.durationMs
                _isBuffering.value = false
                _isPlaying.value = !isPausedFlag
                updateServiceAndWidget()
            }

            // Frame-aligned buffer with carry-over tail so multi-channel 24-bit (3 bytes/sample) reads
            // over ContentResolver InputStreams never drop or misalign bytes across chunk boundaries.
            val alignedChunkBytes = ((16384 / frameSizeSrc).coerceAtLeast(256)) * frameSizeSrc
            val readBuf = ByteArray(alignedChunkBytes)
            var carryBytes = 0
            var streamedBytes = startByte
            var completedNaturally = false

            while (coroutineScope.isActive && playbackSessionId.get() == sessionId) {
                val seekTargetMs = pendingSeekMs.getAndSet(-1L)
                if (seekTargetMs >= 0L) {
                    val targetByte = ((seekTargetMs * bytesPerSecondSrc) / 1000L)
                        .let { (it / frameSizeSrc) * frameSizeSrc }
                        .coerceIn(0L, dataSize)
                    try { inputStream?.close() } catch (_: Throwable) {}
                    inputStream = openLocalInputStream(uri)
                    if (inputStream == null) break
                    AudioFileInspector.skipExactly(inputStream, dataOffset + targetByte)
                    carryBytes = 0
                    streamedBytes = targetByte
                    resampler?.reset()
                    pcmSpectrumAnalyzer.reset()
                    _playbackPositionMs.value = (streamedBytes * 1000L) / bytesPerSecondSrc
                    try {
                        audioTrack.pause()
                        audioTrack.flush()
                        if (!isPausedFlag) {
                            audioTrack.play()
                        }
                    } catch (_: Throwable) {}
                }

                if (isPausedFlag) {
                    delay(40)
                    continue
                }

                val remaining = dataSize - streamedBytes
                if (remaining <= 0L) {
                    completedNaturally = true
                    break
                }

                val curStream = inputStream ?: break
                val maxRoom = readBuf.size - carryBytes
                val toRead = remaining.coerceAtMost(maxRoom.toLong()).toInt()
                val read = if (toRead > 0) curStream.read(readBuf, carryBytes, toRead) else -1
                if (read <= 0) {
                    completedNaturally = true
                    break
                }

                streamedBytes += read
                val totalAvailable = carryBytes + read
                val alignedBytes = (totalAvailable / frameSizeSrc) * frameSizeSrc
                if (alignedBytes > 0) {
                    livePcmPeakLevel = AudioTrackOutputHelper.writePcmBufferWithResampler(
                        track = audioTrack,
                        srcBytes = readBuf,
                        srcLength = alignedBytes,
                        srcBitsPerSample = srcBits,
                        srcIsFloat = srcFloat,
                        srcIsBigEndian = srcIsBigEndian,
                        dstEncoding = negotiation.outputEncoding,
                        resampler = resampler
                    )
                    pcmSpectrumAnalyzer.analyzePcmBytes(
                        bytes = readBuf,
                        length = alignedBytes,
                        sampleRateHz = sampleRate,
                        channelCount = channels,
                        bitsPerSample = srcBits,
                        isFloat = srcFloat,
                        isBigEndian = srcIsBigEndian
                    )
                }
                carryBytes = totalAvailable - alignedBytes
                if (carryBytes > 0) {
                    System.arraycopy(readBuf, alignedBytes, readBuf, 0, carryBytes)
                }
                _playbackPositionMs.value = (streamedBytes * 1000L) / bytesPerSecondSrc
            }

            if (completedNaturally && playbackSessionId.get() == sessionId && !isPausedFlag) {
                try {
                    audioTrack.stop()
                } catch (_: Throwable) {}
                withContext(Dispatchers.Main) {
                    if (playbackSessionId.get() == sessionId) {
                        if (_isRepeat.value) {
                            playTrack(_currentTrackIndex.value)
                        } else {
                            nextTrack()
                        }
                    }
                }
            }
            return true
        } catch (t: Throwable) {
            Log.e(TAG, "Direct PCM AudioTrack failed: ${t.message}", t)
            return negotiatedOk
        } finally {
            livePcmPeakLevel = 0f
            try { inputStream?.close() } catch (_: Throwable) {}
            try {
                audioTrack?.stop()
                audioTrack?.release()
            } catch (_: Throwable) {}
            if (pcmAudioTrack == audioTrack) {
                pcmAudioTrack = null
            }
        }
    }

    /**
     * Decodes FLAC files directly in 64-bit-safe integer arithmetic via [FlacStreamDecoder]
     * and writes exact 16/24/32-bit PCM to [AudioTrackOutputHelper], completely bypassing
     * buggy OEM MediaCodec ENCODING_PCM_FLOAT scaling and 16-bit software truncation.
     */
    private suspend fun playDirectFlacLoop(
        track: AudioTrackItem,
        uri: Uri,
        header: ContainerHeaderInfo,
        sessionId: Long,
        initialSeekMs: Long = 0L
    ): Boolean {
        var inputStream: InputStream? = null
        var audioTrack: AudioTrack? = null
        var producedAnyOutput = false

        try {
            val probeStream = openLocalInputStream(uri) ?: return false
            val bufferedProbe = BufferedInputStream(probeStream, 65536)
            val meta = FlacStreamDecoder.parseMetadata(bufferedProbe)
            if (meta == null) {
                try { bufferedProbe.close() } catch (_: Throwable) {}
                return false
            }
            inputStream = bufferedProbe
            var decoder = FlacStreamDecoder(bufferedProbe, meta, meta.firstFrameOffset)

            val sampleRate = meta.sampleRateHz.takeIf { it > 0 } ?: header.sampleRateHz.takeIf { it > 0 } ?: 44100
            val channels = meta.channelCount.coerceIn(1, 8)
            val srcBits = meta.bitsPerSample.coerceIn(4, 32)
            val totalSamples = meta.totalSamples.coerceAtLeast(0L)
            val durationMs = if (totalSamples > 0L) {
                (totalSamples * 1000L) / sampleRate
            } else {
                header.durationMs
            }

            val negotiation = AudioTrackOutputHelper.buildNativeAudioTrack(
                context = context,
                desiredSampleRateHz = sampleRate,
                desiredChannelCount = channels,
                sourceBitsPerSample = srcBits,
                sourceIsFloat = false,
                nativeMode = _nativeBitDepthMode.value,
                dacInfo = _dacCapabilities.value,
                isBitPerfect = _isBitPerfect.value,
                is32BitFloatPreferred = _is32BitFloat.value,
                sampleRateMode = _sampleRateMode.value
            )
            val resampler: PcmResampler? = if (sampleRate != negotiation.outputSampleRateHz) {
                PcmResampler(
                    sourceSampleRateHz = sampleRate,
                    targetSampleRateHz = negotiation.outputSampleRateHz,
                    channelCount = negotiation.outputChannelCount
                )
            } else null

            audioTrack = negotiation.audioTrack
            pcmAudioTrack = audioTrack

            val knownFileSize = track.fileSizeBytes.takeIf { it > 0L }
                ?: AudioFileInspector.queryFileSize(context, uri)
            val audioDataSize = if (knownFileSize > meta.firstFrameOffset) {
                knownFileSize - meta.firstFrameOffset
            } else {
                header.audioDataSize.coerceAtLeast(0L)
            }

            suspend fun seekFlacDecoderToMs(targetMs: Long): FlacDecodedFrame? {
                if (targetMs <= 0L) {
                    try { inputStream?.close() } catch (_: Throwable) {}
                    val fresh = openLocalInputStream(uri) ?: return null
                    val freshBuf = BufferedInputStream(fresh, 65536)
                    AudioFileInspector.skipExactly(freshBuf, meta.firstFrameOffset)
                    inputStream = freshBuf
                    decoder = FlacStreamDecoder(freshBuf, meta, meta.firstFrameOffset)
                    resampler?.reset()
                    return null
                }

                val targetSample = ((targetMs * sampleRate.toLong()) / 1000L)
                    .let { if (totalSamples > 0L) it.coerceIn(0L, totalSamples) else it.coerceAtLeast(0L) }

                val seekPoint = meta.seekPoints.lastOrNull { it.sampleNumber <= targetSample }
                val startStreamOffset = when {
                    seekPoint != null -> seekPoint.streamOffset.coerceAtLeast(0L)
                    audioDataSize > 0L && totalSamples > 0L -> {
                        val est = (targetSample * audioDataSize) / totalSamples
                        (est - 32768L).coerceAtLeast(0L)
                    }
                    else -> 0L
                }

                var preDecodedFrame: FlacDecodedFrame? = null
                var chosenOffset = startStreamOffset
                var attempt = 0
                while (attempt < 2) {
                    try { inputStream?.close() } catch (_: Throwable) {}
                    val fresh = openLocalInputStream(uri) ?: return null
                    val freshBuf = BufferedInputStream(fresh, 65536)
                    val absoluteSkip = meta.firstFrameOffset + chosenOffset
                    AudioFileInspector.skipExactly(freshBuf, absoluteSkip)
                    inputStream = freshBuf
                    decoder = FlacStreamDecoder(freshBuf, meta, absoluteSkip)

                    var frame = decoder.decodeNextFrame()
                    if (frame != null && chosenOffset > 0L && seekPoint == null && frame.sampleNumber > targetSample) {
                        chosenOffset = 0L
                        attempt++
                        continue
                    }
                    while (frame != null && (frame.sampleNumber + frame.blockSize) <= targetSample) {
                        if (!coroutineScope.isActive || playbackSessionId.get() != sessionId) return null
                        frame = decoder.decodeNextFrame()
                    }
                    preDecodedFrame = frame
                    break
                }
                resampler?.reset()
                return preDecodedFrame
            }

            var pendingInitialFrame: FlacDecodedFrame? = if (initialSeekMs > 0L) {
                seekFlacDecoderToMs(initialSeekMs)
            } else {
                null
            }

            withContext(Dispatchers.Main) {
                if (playbackSessionId.get() != sessionId) return@withContext
                val estBitrateBps = when {
                    track.bitrateBps > 0 -> track.bitrateBps
                    header.bitrateBps > 0 -> header.bitrateBps
                    audioDataSize > 0L && durationMs > 0L -> ((audioDataSize * 8000L) / durationMs).toInt()
                    else -> sampleRate * channels * srcBits
                }
                val updatedTrack = track.copy(
                    durationMs = if (track.durationMs > 0L) track.durationMs else durationMs,
                    sampleRateHz = sampleRate,
                    sampleRate = AudioFileInspector.formatSampleRate(sampleRate),
                    bitsPerSample = srcBits,
                    bitDepth = AudioFileInspector.formatBitDepth(srcBits, false),
                    bitrateBps = estBitrateBps,
                    bitrate = AudioFileInspector.formatBitrate(estBitrateBps),
                    channelCount = channels
                )
                updateTrackInPlace(updatedTrack)
                activeOutputSummary = negotiation.outputSummary
                updateAudioOutputInfo()

                if (!_isBitPerfect.value) {
                    attachAudioEffects(audioTrack.audioSessionId)
                }
                applyVolumeAndBalance()
                if (!isPausedFlag) {
                    audioTrack.play()
                }
                _playbackPositionMs.value = initialSeekMs.coerceAtLeast(0L)
                _durationMs.value = updatedTrack.durationMs
                _isBuffering.value = false
                _isPlaying.value = !isPausedFlag
                updateServiceAndWidget()
            }

            var completedNaturally = false

            while (coroutineScope.isActive && playbackSessionId.get() == sessionId) {
                val seekTargetMs = pendingSeekMs.getAndSet(-1L)
                if (seekTargetMs >= 0L) {
                    pendingInitialFrame = seekFlacDecoderToMs(seekTargetMs)
                    pcmSpectrumAnalyzer.reset()
                    _playbackPositionMs.value = seekTargetMs
                    try {
                        audioTrack.pause()
                        audioTrack.flush()
                        if (!isPausedFlag) {
                            audioTrack.play()
                        }
                    } catch (_: Throwable) {}
                }

                if (isPausedFlag) {
                    delay(40)
                    continue
                }

                val frame = pendingInitialFrame?.also { pendingInitialFrame = null }
                    ?: decoder.decodeNextFrame()

                if (frame == null) {
                    completedNaturally = producedAnyOutput
                    break
                }

                if (frame.pcmByteLength > 0) {
                    livePcmPeakLevel = AudioTrackOutputHelper.writePcmBufferWithResampler(
                        track = audioTrack,
                        srcBytes = frame.pcmBytes,
                        srcLength = frame.pcmByteLength,
                        srcBitsPerSample = frame.bitsPerSample,
                        srcIsFloat = false,
                        srcIsBigEndian = false,
                        dstEncoding = negotiation.outputEncoding,
                        resampler = resampler
                    )
                    pcmSpectrumAnalyzer.analyzePcmBytes(
                        bytes = frame.pcmBytes,
                        length = frame.pcmByteLength,
                        sampleRateHz = sampleRate,
                        channelCount = channels,
                        bitsPerSample = frame.bitsPerSample,
                        isFloat = false,
                        isBigEndian = false
                    )
                    producedAnyOutput = true
                }

                val playedSamples = (frame.sampleNumber + frame.blockSize).coerceAtLeast(0L)
                _playbackPositionMs.value = (playedSamples * 1000L) / sampleRate
            }

            if (completedNaturally && playbackSessionId.get() == sessionId && !isPausedFlag) {
                try {
                    audioTrack.stop()
                } catch (_: Throwable) {}
                withContext(Dispatchers.Main) {
                    if (playbackSessionId.get() == sessionId) {
                        if (_isRepeat.value) {
                            playTrack(_currentTrackIndex.value)
                        } else {
                            nextTrack()
                        }
                    }
                }
            }
            return producedAnyOutput || playbackSessionId.get() != sessionId
        } catch (t: Throwable) {
            Log.w(TAG, "Direct FLAC decode failed (${track.title}): ${t.message}")
            return producedAnyOutput || playbackSessionId.get() != sessionId
        } finally {
            livePcmPeakLevel = 0f
            try { inputStream?.close() } catch (_: Throwable) {}
            try {
                audioTrack?.stop()
                audioTrack?.release()
            } catch (_: Throwable) {}
            if (pcmAudioTrack == audioTrack) {
                pcmAudioTrack = null
            }
        }
    }

    private enum class MediaCodecAttemptOutcome {
        HANDLED,
        RETRY_SAFE_FALLBACK,
        FAILED
    }

    private fun findSoftwareDecoderName(mime: String): String? {
        return try {
            val list = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            list.firstOrNull { info ->
                !info.isEncoder &&
                    (info.name.startsWith("c2.android.", ignoreCase = true) ||
                        info.name.startsWith("omx.google.", ignoreCase = true)) &&
                    info.supportedTypes.any { it.equals(mime, ignoreCase = true) }
            }?.name
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Unified native MediaExtractor + MediaCodec -> AudioTrack playback loop for FLAC, ALAC,
     * MP3, AAC, M4A, OGG, OPUS, and all other container formats.
     * Decodes in bounded chunks (supporting files of any size) and outputs cleanly at the file's
     * native sample rate & highest supported DAC bit depth (16/24/32-bit/Float), validating
     * MediaCodec float buffers so OEM/MediaTek decoders never emit raw int16 bytes as static.
     */
    private suspend fun playMediaCodecNativeLoop(
        track: AudioTrackItem,
        uri: Uri,
        sessionId: Long,
        initialSeekMs: Long = 0L
    ): Boolean {
        val extractor = MediaExtractor()
        var pfdToClose: ParcelFileDescriptor? = null

        try {
            var opened = false
            val rawPath = if (uri.scheme.equals("file", ignoreCase = true) || uri.scheme.isNullOrBlank()) uri.path else null
            if (!rawPath.isNullOrBlank()) {
                try {
                    val f = File(rawPath)
                    if (f.exists() && f.canRead()) {
                        extractor.setDataSource(rawPath)
                        opened = true
                    }
                } catch (_: Throwable) {}
            }
            if (!opened) {
                try {
                    pfdToClose = context.contentResolver.openFileDescriptor(uri, "r")
                    if (pfdToClose != null) {
                        extractor.setDataSource(pfdToClose.fileDescriptor)
                        opened = true
                    }
                } catch (_: Throwable) {}
            }
            if (!opened) {
                extractor.setDataSource(context, uri, null)
            }

            var audioTrackIndex = -1
            var rawFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/", ignoreCase = true)) {
                    audioTrackIndex = i
                    rawFormat = fmt
                    break
                }
            }

            if (audioTrackIndex < 0 || rawFormat == null) return false
            extractor.selectTrack(audioTrackIndex)

            val mime = rawFormat.getString(MediaFormat.KEY_MIME) ?: return false
            val extractorBits = if (rawFormat.containsKey("bits-per-sample")) {
                try { rawFormat.getInteger("bits-per-sample") } catch (_: Throwable) { 0 }
            } else 0
            val extractorEnc = if (rawFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                try { rawFormat.getInteger(MediaFormat.KEY_PCM_ENCODING) } catch (_: Throwable) { 0 }
            } else 0

            val sourceBits = maxOf(track.bitsPerSample, extractorBits)
            val sourceIsFloat = track.bitDepth.contains("Float", ignoreCase = true) ||
                extractorEnc == AudioFormat.ENCODING_PCM_FLOAT
            val sourceIsHighResDepth = sourceBits >= 24 || sourceIsFloat ||
                extractorEnc == AudioFormat.ENCODING_PCM_24BIT_PACKED ||
                extractorEnc == AudioFormat.ENCODING_PCM_32BIT

            // Only request ENCODING_PCM_FLOAT from MediaCodec when the source audio itself has >= 24-bit
            // or float precision (never for 16-bit files, which get widened cleanly in AudioTrackOutputHelper).
            val wantsHighPrecisionCodec = _nativeBitDepthMode.value != NativeBitDepthMode.PCM_16 && sourceIsHighResDepth

            var resumeSeekMs = initialSeekMs
            if (wantsHighPrecisionCodec) {
                var usedDefaultName: String? = null
                val firstOutcome = runMediaCodecAttempt(
                    extractor = extractor,
                    audioTrackIndex = audioTrackIndex,
                    track = track,
                    mime = mime,
                    sessionId = sessionId,
                    initialSeekMs = resumeSeekMs,
                    requestFloatOutput = true,
                    specificCodecName = null,
                    sourceTrackBits = sourceBits,
                    sourceTrackIsFloat = sourceIsFloat,
                    onCodecNameResolved = { usedDefaultName = it }
                )
                if (firstOutcome == MediaCodecAttemptOutcome.HANDLED) return true
                resumeSeekMs = _playbackPositionMs.value.coerceAtLeast(resumeSeekMs)
                if (firstOutcome == MediaCodecAttemptOutcome.RETRY_SAFE_FALLBACK &&
                    playbackSessionId.get() == sessionId && coroutineScope.isActive
                ) {
                    val swDecoder = findSoftwareDecoderName(mime)
                    if (swDecoder != null && !swDecoder.equals(usedDefaultName, ignoreCase = true)) {
                        val swOutcome = runMediaCodecAttempt(
                            extractor = extractor,
                            audioTrackIndex = audioTrackIndex,
                            track = track,
                            mime = mime,
                            sessionId = sessionId,
                            initialSeekMs = resumeSeekMs,
                            requestFloatOutput = true,
                            specificCodecName = swDecoder,
                            sourceTrackBits = sourceBits,
                            sourceTrackIsFloat = sourceIsFloat
                        )
                        if (swOutcome == MediaCodecAttemptOutcome.HANDLED) return true
                        resumeSeekMs = _playbackPositionMs.value.coerceAtLeast(resumeSeekMs)
                    }
                }
            }

            if (playbackSessionId.get() != sessionId || !coroutineScope.isActive) return true

            val safeOutcome = runMediaCodecAttempt(
                extractor = extractor,
                audioTrackIndex = audioTrackIndex,
                track = track,
                mime = mime,
                sessionId = sessionId,
                initialSeekMs = resumeSeekMs,
                requestFloatOutput = false,
                specificCodecName = null,
                sourceTrackBits = sourceBits,
                sourceTrackIsFloat = sourceIsFloat
            )
            return safeOutcome == MediaCodecAttemptOutcome.HANDLED
        } catch (t: Throwable) {
            Log.w(TAG, "MediaCodec native setup error (${track.title}): ${t.message}")
            return false
        } finally {
            try { extractor.release() } catch (_: Throwable) {}
            try { pfdToClose?.close() } catch (_: Throwable) {}
        }
    }

    private suspend fun runMediaCodecAttempt(
        extractor: MediaExtractor,
        audioTrackIndex: Int,
        track: AudioTrackItem,
        mime: String,
        sessionId: Long,
        initialSeekMs: Long,
        requestFloatOutput: Boolean,
        specificCodecName: String?,
        sourceTrackBits: Int,
        sourceTrackIsFloat: Boolean,
        onCodecNameResolved: (String) -> Unit = {}
    ): MediaCodecAttemptOutcome {
        var codec: MediaCodec? = null
        var audioTrack: AudioTrack? = null
        var producedAnyOutput = false

        try {
            if (initialSeekMs > 0L) {
                extractor.seekTo(initialSeekMs * 1000L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                _playbackPositionMs.value = initialSeekMs
            } else {
                extractor.seekTo(0L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            }

            val configureFormat = extractor.getTrackFormat(audioTrackIndex)
            val createdCodec = if (!specificCodecName.isNullOrBlank()) {
                MediaCodec.createByCodecName(specificCodecName)
            } else {
                MediaCodec.createDecoderByType(mime)
            }
            codec = createdCodec
            try { onCodecNameResolved(createdCodec.name) } catch (_: Throwable) {}

            try {
                if (requestFloatOutput) {
                    configureFormat.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_FLOAT)
                }
                createdCodec.configure(configureFormat, null, null, 0)
            } catch (_: Throwable) {
                if (requestFloatOutput) {
                    return MediaCodecAttemptOutcome.RETRY_SAFE_FALLBACK
                }
                val freshFormat = extractor.getTrackFormat(audioTrackIndex)
                createdCodec.reset()
                createdCodec.configure(freshFormat, null, null, 0)
            }
            createdCodec.start()

            // Always read PCM encoding from createdCodec.outputFormat, NEVER from the mutated input format!
            val initialOutFmt = try { createdCodec.outputFormat } catch (_: Throwable) { configureFormat }
            var codecSampleRate = if (initialOutFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                initialOutFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else track.sampleRateHz.takeIf { it > 0 } ?: 44100

            var codecChannels = if (initialOutFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                initialOutFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else track.channelCount.coerceIn(1, 8)

            var codecPcmEncoding = if (initialOutFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                initialOutFmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
            } else AudioFormat.ENCODING_PCM_16BIT

            var negotiation: AudioOutputNegotiation? = null
            var activeResampler: PcmResampler? = null
            var activeTrackRate = -1
            var activeTrackChannels = -1
            var activeTrackSrcEncoding = -1

            suspend fun ensureAudioTrackInitialized(sampleRate: Int, channels: Int, srcPcmEnc: Int): AudioOutputNegotiation {
                val existing = negotiation
                if (existing != null &&
                    sampleRate == activeTrackRate &&
                    channels == activeTrackChannels &&
                    srcPcmEnc == activeTrackSrcEncoding
                ) {
                    return existing
                }
                try { audioTrack?.pause(); audioTrack?.flush(); audioTrack?.stop(); audioTrack?.release() } catch (_: Throwable) {}
                val (srcBits, srcFloat) = AudioTrackOutputHelper.encodingToBitsAndFloat(srcPcmEnc)
                val effectiveSourceBits = if (sourceTrackBits > 0) sourceTrackBits else srcBits
                val effectiveSourceFloat = if (sourceTrackBits > 0) sourceTrackIsFloat else srcFloat

                val built = AudioTrackOutputHelper.buildNativeAudioTrack(
                    context = context,
                    desiredSampleRateHz = sampleRate,
                    desiredChannelCount = channels,
                    sourceBitsPerSample = effectiveSourceBits,
                    sourceIsFloat = effectiveSourceFloat,
                    nativeMode = _nativeBitDepthMode.value,
                    dacInfo = _dacCapabilities.value,
                    isBitPerfect = _isBitPerfect.value,
                    is32BitFloatPreferred = _is32BitFloat.value,
                    sampleRateMode = _sampleRateMode.value
                )
                audioTrack = built.audioTrack
                pcmAudioTrack = built.audioTrack
                negotiation = built
                activeResampler = if (sampleRate != built.outputSampleRateHz) {
                    PcmResampler(
                        sourceSampleRateHz = sampleRate,
                        targetSampleRateHz = built.outputSampleRateHz,
                        channelCount = built.outputChannelCount
                    )
                } else null
                activeTrackRate = sampleRate
                activeTrackChannels = channels
                activeTrackSrcEncoding = srcPcmEnc

                val codecOutRate = sampleRate
                withContext(Dispatchers.Main) {
                    if (playbackSessionId.get() != sessionId) return@withContext
                    activeOutputSummary = built.outputSummary
                    updateAudioOutputInfo()
                    if (track.sampleRateHz <= 0 || track.channelCount != channels) {
                        val updated = track.copy(
                            sampleRateHz = codecOutRate,
                            sampleRate = AudioFileInspector.formatSampleRate(codecOutRate),
                            channelCount = channels
                        )
                        updateTrackInPlace(updated)
                    }
                    if (!_isBitPerfect.value) {
                        attachAudioEffects(built.audioTrack.audioSessionId)
                    }
                    applyVolumeAndBalance()
                    if (!isPausedFlag) {
                        built.audioTrack.play()
                    }
                    _isBuffering.value = false
                    _isPlaying.value = !isPausedFlag
                    updateServiceAndWidget()
                }
                return built
            }

            val bufferInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var validatedFloatPcm = false

            while (coroutineScope.isActive && playbackSessionId.get() == sessionId && !outputDone) {
                val seekTargetMs = pendingSeekMs.getAndSet(-1L)
                if (seekTargetMs >= 0L) {
                    extractor.seekTo(seekTargetMs * 1000L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                    createdCodec.flush()
                    activeResampler?.reset()
                    pcmSpectrumAnalyzer.reset()
                    inputDone = false
                    outputDone = false
                    audioTrack?.let { tr ->
                        try {
                            tr.pause()
                            tr.flush()
                            if (!isPausedFlag) tr.play()
                        } catch (_: Throwable) {}
                    }
                    _playbackPositionMs.value = seekTargetMs
                }

                if (isPausedFlag) {
                    if (negotiation == null && _isBuffering.value) {
                        ensureAudioTrackInitialized(codecSampleRate, codecChannels, codecPcmEncoding)
                    }
                    delay(40)
                    continue
                }

                if (!inputDone) {
                    val inIdx = createdCodec.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val inBuf = createdCodec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            val sampleSize = extractor.readSampleData(inBuf, 0)
                            if (sampleSize < 0) {
                                createdCodec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                val ptsUs = extractor.sampleTime.coerceAtLeast(0L)
                                createdCodec.queueInputBuffer(inIdx, 0, sampleSize, ptsUs, 0)
                                extractor.advance()
                            }
                        }
                    }
                }

                val outIdx = createdCodec.dequeueOutputBuffer(bufferInfo, 10_000L)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val newFmt = createdCodec.outputFormat
                        codecSampleRate = if (newFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            newFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        } else codecSampleRate
                        codecChannels = if (newFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            newFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        } else codecChannels
                        codecPcmEncoding = if (newFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            newFmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        } else AudioFormat.ENCODING_PCM_16BIT
                        validatedFloatPcm = false

                        ensureAudioTrackInitialized(codecSampleRate, codecChannels, codecPcmEncoding)
                    }
                    outIdx >= 0 -> {
                        val outBuf = createdCodec.getOutputBuffer(outIdx)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && outBuf != null && bufferInfo.size > 0) {
                            outBuf.position(bufferInfo.offset)
                            outBuf.limit(bufferInfo.offset + bufferInfo.size)
                            val (srcBits, srcFloat) = AudioTrackOutputHelper.encodingToBitsAndFloat(codecPcmEncoding)
                            val frameBytes = (codecChannels.coerceAtLeast(1)) * (srcBits / 8).coerceIn(1, 4)
                            val alignedSize = (bufferInfo.size / frameBytes) * frameBytes
                            if (alignedSize > 0) {
                                val chunk = ByteArray(alignedSize)
                                outBuf.get(chunk)

                                // Continuously validate ENCODING_PCM_FLOAT buffers before emitting to hardware DAC;
                                // OEM/MediaTek decoders that ignore KEY_PCM_ENCODING or apply 256x gain on 24-bit
                                // after a quiet intro are caught immediately even mid-track.
                                if (srcFloat) {
                                    if (!validatedFloatPcm) {
                                        when (AudioTrackOutputHelper.validateNormalizedFloatPcm(chunk, alignedSize)) {
                                            AudioTrackOutputHelper.FloatPcmValidationResult.INVALID -> {
                                                Log.w(TAG, "Decoder $specificCodecName/$mime emitted corrupt/mislabeled float PCM; falling back cleanly")
                                                createdCodec.releaseOutputBuffer(outIdx, false)
                                                return if (requestFloatOutput) {
                                                    MediaCodecAttemptOutcome.RETRY_SAFE_FALLBACK
                                                } else {
                                                    MediaCodecAttemptOutcome.FAILED
                                                }
                                            }
                                            AudioTrackOutputHelper.FloatPcmValidationResult.VALID -> {
                                                validatedFloatPcm = true
                                            }
                                            AudioTrackOutputHelper.FloatPcmValidationResult.INSUFFICIENT_SIGNAL -> Unit
                                        }
                                    } else if (AudioTrackOutputHelper.hasFloatOverflowOrCorruption(chunk, alignedSize)) {
                                        Log.w(TAG, "Decoder $specificCodecName/$mime overflowed float PCM mid-stream; falling back cleanly")
                                        createdCodec.releaseOutputBuffer(outIdx, false)
                                        return if (requestFloatOutput) {
                                            MediaCodecAttemptOutcome.RETRY_SAFE_FALLBACK
                                        } else {
                                            MediaCodecAttemptOutcome.FAILED
                                        }
                                    }
                                }

                                val activeNeg = ensureAudioTrackInitialized(codecSampleRate, codecChannels, codecPcmEncoding)
                                livePcmPeakLevel = AudioTrackOutputHelper.writePcmBufferWithResampler(
                                    track = activeNeg.audioTrack,
                                    srcBytes = chunk,
                                    srcLength = alignedSize,
                                    srcBitsPerSample = srcBits,
                                    srcIsFloat = srcFloat,
                                    srcIsBigEndian = false,
                                    dstEncoding = activeNeg.outputEncoding,
                                    resampler = activeResampler
                                )
                                pcmSpectrumAnalyzer.analyzePcmBytes(
                                    bytes = chunk,
                                    length = alignedSize,
                                    sampleRateHz = codecSampleRate,
                                    channelCount = codecChannels,
                                    bitsPerSample = srcBits,
                                    isFloat = srcFloat,
                                    isBigEndian = false
                                )
                            }
                            producedAnyOutput = true
                            if (bufferInfo.presentationTimeUs >= 0L) {
                                _playbackPositionMs.value = bufferInfo.presentationTimeUs / 1000L
                            }
                        }
                        createdCodec.releaseOutputBuffer(outIdx, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                }
            }

            if (outputDone && producedAnyOutput && playbackSessionId.get() == sessionId && !isPausedFlag) {
                try { audioTrack?.stop() } catch (_: Throwable) {}
                withContext(Dispatchers.Main) {
                    if (playbackSessionId.get() == sessionId) {
                        if (_isRepeat.value) {
                            playTrack(_currentTrackIndex.value)
                        } else {
                            nextTrack()
                        }
                    }
                }
            }
            return if (producedAnyOutput || playbackSessionId.get() != sessionId) {
                MediaCodecAttemptOutcome.HANDLED
            } else {
                MediaCodecAttemptOutcome.RETRY_SAFE_FALLBACK
            }
        } catch (t: Throwable) {
            Log.w(TAG, "MediaCodec attempt error (requestFloat=$requestFloatOutput, ${track.title}): ${t.message}")
            return when {
                producedAnyOutput -> MediaCodecAttemptOutcome.HANDLED
                requestFloatOutput -> MediaCodecAttemptOutcome.RETRY_SAFE_FALLBACK
                else -> MediaCodecAttemptOutcome.FAILED
            }
        } finally {
            livePcmPeakLevel = 0f
            try { codec?.stop() } catch (_: Throwable) {}
            try { codec?.release() } catch (_: Throwable) {}
            try {
                audioTrack?.stop()
                audioTrack?.release()
            } catch (_: Throwable) {}
            if (pcmAudioTrack == audioTrack) {
                pcmAudioTrack = null
            }
        }
    }

    private fun attachAudioEffects(audioSessionId: Int) {
        if (audioSessionId <= 0) {
            dynamicsController.detachAndRelease()
            return
        }
        try {
            hardwareEqualizer?.release()
            hardwareBassBoost?.release()
            hardwareVirtualizer?.release()
            hardwareVisualizer?.release()
            dynamicsController.detachAndRelease()

            val activeChannels = (currentTrack?.channelCount ?: 2).coerceIn(1, 2)
            val dpAttached = dynamicsController.attachToSession(
                audioSessionId = audioSessionId,
                channelCount = activeChannels,
                eqState = _equalizerState.value,
                isBitPerfect = _isBitPerfect.value
            )

            hardwareEqualizer = try {
                Equalizer(1000, audioSessionId).apply {
                    // Use hardware 5-band Equalizer only as fallback when 10-band DynamicsProcessing is unavailable
                    enabled = _equalizerState.value.isEnabled && !_isBitPerfect.value && !dpAttached
                }
            } catch (e: Throwable) {
                Log.w(TAG, "Hardware Equalizer init skipped: ${e.message}")
                null
            }

            hardwareBassBoost = try {
                BassBoost(1000, audioSessionId).apply {
                    enabled = _equalizerState.value.isEnabled && !_isBitPerfect.value
                    setStrength((_equalizerState.value.bassBoostStrength * 10).coerceIn(0, 1000).toShort())
                }
            } catch (e: Throwable) {
                null
            }

            hardwareVirtualizer = try {
                Virtualizer(1000, audioSessionId).apply {
                    enabled = _equalizerState.value.isEnabled && !_isBitPerfect.value
                    setStrength((_equalizerState.value.virtualizerStrength * 10).coerceIn(0, 1000).toShort())
                }
            } catch (e: Throwable) {
                null
            }

            // Android AudioFlinger strictly enforces RECORD_AUDIO permission for hardware Visualizer,
            // and logs JNI error -3 / AudioFlinger status -1 if effect is missing from HAL or permission is not held.
            // Only instantiate Visualizer if RECORD_AUDIO is granted AND the effect exists in AudioFlinger HAL.
            // Otherwise, AudioNexus relies on its calibrated high-performance algorithmic FFT spectrum engine.
            val hasRecordAudioPermission = try {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
            } catch (_: Throwable) {
                false
            }

            if (hasRecordAudioPermission && isHardwareVisualizerSupported) {
                try {
                    hardwareVisualizer = Visualizer(audioSessionId).apply {
                        val range = Visualizer.getCaptureSizeRange()
                        captureSize = range[0].coerceAtLeast(128)
                        enabled = true
                    }
                } catch (ve: Throwable) {
                    Log.w(TAG, "Hardware Visualizer init fallback: ${ve.message}")
                    hardwareVisualizer = null
                    isHardwareVisualizerSupported = false
                }
            } else {
                hardwareVisualizer = null
            }

            syncEqualizerBands()
            applyVolumeAndBalance()
        } catch (e: Exception) {
            Log.w(TAG, "Could not bind hardware audio effects: ${e.message}")
        }
    }

    private var eqSyncJob: Job? = null

    /**
     * Map UI 10-band equalizer frequency sliders directly to hardware 10-band DynamicsProcessing
     * Post-EQ (with legacy hardware Equalizer fallback if DynamicsProcessing is unavailable).
     */
    fun syncEqualizerBands() {
        val state = _equalizerState.value
        val bitPerfect = _isBitPerfect.value
        dynamicsController.applyEqConfig(state, bitPerfect)
        if (!_isPlaying.value) {
            _dynamicEqSnapshot.value = DynamicsProcessingBallisticsEngine.idleSnapshot(
                eqState = state,
                isHardwareAttached = dynamicsController.isAttached,
                attachedAudioSessionId = dynamicsController.currentSessionId,
                isBitPerfect = bitPerfect
            )
        }
        val eq = hardwareEqualizer ?: return
        eqSyncJob?.cancel()
        eqSyncJob = coroutineScope.launch(Dispatchers.Default) {
            try {
                if (!isActive) return@launch
                eq.enabled = state.isEnabled && !bitPerfect && !dynamicsController.isAttached

                val numHwBands = eq.numberOfBands.toInt()
                val minEqLevel = eq.bandLevelRange[0]
                val maxEqLevel = eq.bandLevelRange[1]
                val uiGains = state.bands

                for (hwBand in 0 until numHwBands) {
                    val uiIndex = (hwBand * uiGains.size / numHwBands).coerceIn(0, uiGains.size - 1)
                    val bandGainDb = uiGains.getOrElse(uiIndex) { 0f }
                    val totalGainDb = (bandGainDb + state.preampDb).coerceIn(-12f, 12f)
                    val millibels = (totalGainDb * 100).toInt().coerceIn(minEqLevel.toInt(), maxEqLevel.toInt()).toShort()
                    eq.setBandLevel(hwBand.toShort(), millibels)
                }

                hardwareBassBoost?.let {
                    it.enabled = state.isEnabled && !bitPerfect
                    it.setStrength((state.bassBoostStrength * 10).coerceIn(0, 1000).toShort())
                }

                hardwareVirtualizer?.let {
                    it.enabled = state.isEnabled && !bitPerfect
                    it.setStrength((state.virtualizerStrength * 10).coerceIn(0, 1000).toShort())
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to sync equalizer: ${e.message}")
            }
        }
    }

    fun togglePlayPause() {
        if (_isPlaying.value) {
            pause()
        } else {
            resume()
        }
    }

    fun resume() {
        if (_isPauseOnCallEnabled.value) {
            phoneCallReader.requestAudioFocus()
        }
        if (visualizerJob?.isActive != true) {
            startVisualizerLoop()
        }
        if (currentTrack == null && _playlist.value.isNotEmpty()) {
            playTrack(0)
            return
        }
        isPausedFlag = false
        mediaPlayer?.let {
            it.start()
            _isPlaying.value = true
            startProgressTracker()
            updateServiceAndWidget()
            return
        }
        if (pcmAudioTrack != null || pcmPlaybackJob?.isActive == true) {
            try { pcmAudioTrack?.play() } catch (_: Exception) {}
            _isPlaying.value = true
            updateServiceAndWidget()
            return
        }
        if (_playlist.value.isNotEmpty()) {
            playTrack(_currentTrackIndex.value)
        }
    }

    fun pause() {
        isPausedFlag = true
        mediaPlayer?.let {
            if (it.isPlaying) it.pause()
        }
        pcmAudioTrack?.let {
            try { it.pause() } catch (_: Exception) {}
        }
        _isPlaying.value = false
        progressJob?.cancel()
        updateServiceAndWidget()
    }

    fun stop() {
        isPausedFlag = false
        activeOutputSummary = null
        stopPlayback(incrementSession = true)
        _playbackPositionMs.value = 0L
        _isPlaying.value = false
        updateAudioOutputInfo()
        updateServiceAndWidget()
    }

    /**
     * Called when the user selects a Bluetooth codec.
     * Plays a crisp acoustic chime through the headphones on STREAM_MUSIC,
     * and momentarily pauses and resumes audio playback to force the hardware A2DP pipeline
     * to flush and re-lock to the newly negotiated codec stream.
     */
    fun onBluetoothCodecRenegotiate(codecName: String) {
        coroutineScope.launch(Dispatchers.Main) {
            playCodecSwitchChime()
            val wasPlaying = _isPlaying.value
            if (wasPlaying) {
                try {
                    isPausedFlag = true
                    mediaPlayer?.let { if (it.isPlaying) it.pause() }
                    pcmAudioTrack?.let { try { it.pause() } catch (_: Exception) {} }
                    delay(260)
                    isPausedFlag = false
                    mediaPlayer?.let {
                        it.start()
                        _isPlaying.value = true
                    }
                    pcmAudioTrack?.let {
                        try { it.play() } catch (_: Exception) {}
                        _isPlaying.value = true
                    }
                    startProgressTracker()
                    refreshDacCapabilities()
                    updateServiceAndWidget()
                } catch (e: Exception) {
                    Log.d(TAG, "Codec renegotiate playback resume: ${e.message}")
                }
            } else {
                refreshDacCapabilities()
            }
        }
    }

    private fun playCodecSwitchChime() {
        try {
            val toneGen = ToneGenerator(AudioManager.STREAM_MUSIC, 85)
            toneGen.startTone(ToneGenerator.TONE_PROP_BEEP2, 120)
            coroutineScope.launch {
                delay(200)
                try { toneGen.release() } catch (_: Exception) {}
            }
        } catch (e: Exception) {
            Log.d(TAG, "Chime error: ${e.message}")
        }
    }

    private fun stopPlayback(incrementSession: Boolean = true): Job? {
        if (incrementSession) {
            playbackSessionId.incrementAndGet()
        }
        pendingSeekMs.set(-1L)
        progressJob?.cancel()
        val previousPcmJob = pcmPlaybackJob
        pcmPlaybackJob = null
        streamMetadataJob?.cancel()
        streamMetadataJob = null
        try {
            mediaPlayer?.stop()
            mediaPlayer?.release()
        } catch (_: Exception) {}
        mediaPlayer = null

        val activePcmTrack = pcmAudioTrack
        pcmAudioTrack = null
        if (activePcmTrack != null) {
            // Unblock any AudioTrack.write(..., WRITE_BLOCKING) cleanly without releasing from a second thread
            // while the IO coroutine is still active; the coroutine's finally block handles stop/release.
            try {
                activePcmTrack.pause()
                activePcmTrack.flush()
            } catch (_: Exception) {}
            if (previousPcmJob == null || !previousPcmJob.isActive) {
                try {
                    activePcmTrack.stop()
                    activePcmTrack.release()
                } catch (_: Exception) {}
            }
        }
        previousPcmJob?.cancel()

        try {
            hardwareVisualizer?.release()
        } catch (_: Exception) {}
        hardwareVisualizer = null
        dynamicsController.detachAndRelease()
        pcmSpectrumAnalyzer.reset()

        try {
            currentPfd?.close()
        } catch (_: Exception) {}
        currentPfd = null

        phoneCallReader.abandonAudioFocus()
        return previousPcmJob
    }

    fun nextTrack() {
        val tracks = _playlist.value
        if (tracks.isEmpty()) return

        val nextIndex = if (_isShuffle.value) {
            Random.nextInt(tracks.size)
        } else {
            (_currentTrackIndex.value + 1) % tracks.size
        }
        playTrack(nextIndex)
    }

    fun previousTrack() {
        val tracks = _playlist.value
        if (tracks.isEmpty()) return

        if (_playbackPositionMs.value > 3000L) {
            seekTo(0L)
            return
        }

        val prevIndex = if (_currentTrackIndex.value - 1 < 0) {
            tracks.size - 1
        } else {
            _currentTrackIndex.value - 1
        }
        playTrack(prevIndex)
    }

    fun seekTo(positionMs: Long) {
        val boundedMs = if (_durationMs.value > 0L) {
            positionMs.coerceIn(0L, _durationMs.value)
        } else {
            positionMs.coerceAtLeast(0L)
        }
        _playbackPositionMs.value = boundedMs
        if (pcmPlaybackJob?.isActive == true) {
            pendingSeekMs.set(boundedMs)
        }
        mediaPlayer?.let {
            try {
                if (it.isPlaying || _isPlaying.value || isPausedFlag) {
                    it.seekTo(boundedMs.toInt())
                }
            } catch (_: Exception) {}
        }
        updateServiceAndWidget()
    }

    fun setVolume(vol: Float) {
        _volume.value = vol.coerceIn(0.0f, 1.0f)
        applyVolumeAndBalance()
    }

    fun setBalance(bal: Float) {
        _balance.value = bal.coerceIn(-1.0f, 1.0f)
        applyVolumeAndBalance()
    }

    private fun applyVolumeAndBalance() {
        val vol = _volume.value
        val bal = _balance.value
        val eqState = _equalizerState.value
        val isEqEnabled = eqState.isEnabled
        val preampDb = if (isEqEnabled) eqState.preampDb else 0f

        // Headroom limiter: prevents digital clipping distortion and audio artifacts
        // when large EQ boosts or bass boosts are applied
        val maxEqBoost = if (isEqEnabled) {
            (eqState.bands.maxOrNull() ?: 0f).coerceAtLeast(0f)
        } else 0f
        val bassBoostDb = if (isEqEnabled) (eqState.bassBoostStrength / 100f) * 4f else 0f
        val totalPeakBoost = maxEqBoost + bassBoostDb
        val headroomAttenuationDb = if (totalPeakBoost > 3f) -(totalPeakBoost - 3f) * 0.4f else 0f

        val effectiveDb = preampDb + headroomAttenuationDb
        val preampMultiplier = 10.0.pow(effectiveDb / 20.0).toFloat().coerceIn(0.05f, 2.0f)

        val effectiveVol = (vol * preampMultiplier * duckMultiplier).coerceIn(0f, 1f)
        val left = (effectiveVol * (1.0f - bal.coerceAtLeast(0f))).coerceIn(0f, 1f)
        val right = (effectiveVol * (1.0f + bal.coerceAtMost(0f))).coerceIn(0f, 1f)
        mediaPlayer?.setVolume(left, right)
        pcmAudioTrack?.setVolume(effectiveVol)
    }

    fun toggleShuffle() {
        _isShuffle.value = !_isShuffle.value
    }

    fun toggleRepeat() {
        _isRepeat.value = !_isRepeat.value
    }

    fun setEqualizerState(state: EqualizerState) {
        _equalizerState.value = state
        stationRepo.saveEqualizerState(state)
        syncEqualizerBands()
        applyVolumeAndBalance()
        updateWidget()
    }

    fun setEqualizerBand(bandIndex: Int, gainDb: Float) {
        val currentBands = _equalizerState.value.bands.toMutableList()
        if (bandIndex in currentBands.indices) {
            currentBands[bandIndex] = gainDb.coerceIn(-12f, 12f)
            val updated = _equalizerState.value.copy(
                bands = currentBands,
                activePreset = "Custom"
            )
            _equalizerState.value = updated
            stationRepo.saveEqualizerState(updated)
            syncEqualizerBands()
            applyVolumeAndBalance()
        }
    }

    fun setPreamp(db: Float) {
        val updated = _equalizerState.value.copy(preampDb = db.coerceIn(-12f, 12f))
        _equalizerState.value = updated
        stationRepo.saveEqualizerState(updated)
        syncEqualizerBands()
        applyVolumeAndBalance()
    }

    fun applyPreset(presetName: String) {
        val gains = EqualizerState.PRESETS[presetName] ?: return
        val updated = _equalizerState.value.copy(
            bands = gains,
            activePreset = presetName
        )
        _equalizerState.value = updated
        stationRepo.saveEqualizerState(updated)
        syncEqualizerBands()
        applyVolumeAndBalance()
    }

    fun setBassBoost(strength: Int) {
        val updated = _equalizerState.value.copy(bassBoostStrength = strength.coerceIn(0, 100))
        _equalizerState.value = updated
        stationRepo.saveEqualizerState(updated)
        syncEqualizerBands()
    }

    fun setVirtualizer(strength: Int) {
        val updated = _equalizerState.value.copy(virtualizerStrength = strength.coerceIn(0, 100))
        _equalizerState.value = updated
        stationRepo.saveEqualizerState(updated)
        syncEqualizerBands()
    }

    fun toggleEqualizer() {
        val current = _equalizerState.value
        val updated = current.copy(isEnabled = !current.isEnabled)
        _equalizerState.value = updated
        stationRepo.saveEqualizerState(updated)
        syncEqualizerBands()
        applyVolumeAndBalance()
        updateWidget()
    }

    fun cyclePreset() {
        val presets = EqualizerState.PRESETS.keys.toList()
        val currentIndex = presets.indexOf(_equalizerState.value.activePreset)
        val nextIndex = if (currentIndex >= 0) (currentIndex + 1) % presets.size else 0
        applyPreset(presets[nextIndex])
        updateWidget()
    }

    fun stepBassBoost(delta: Int) {
        val current = _equalizerState.value.bassBoostStrength
        val next = (current + delta).coerceIn(0, 100)
        setBassBoost(next)
        updateWidget()
    }

    fun cycleBassBoost() {
        val current = _equalizerState.value.bassBoostStrength
        val next = when {
            current < 25 -> 25
            current < 50 -> 50
            current < 75 -> 75
            current < 100 -> 100
            else -> 0
        }
        setBassBoost(next)
        updateWidget()
    }

    fun stepPreamp(deltaDb: Float) {
        val current = _equalizerState.value.preampDb
        val next = kotlin.math.round((current + deltaDb) * 10f) / 10f
        setPreamp(next.coerceIn(-12f, 12f))
        updateWidget()
    }

    fun cyclePreamp() {
        val current = _equalizerState.value.preampDb
        val next = when {
            current < -3f -> -3.0f
            current < 0f -> 0.0f
            current < 3f -> 3.0f
            current < 6f -> 6.0f
            else -> -6.0f
        }
        setPreamp(next)
        updateWidget()
    }

    fun stepLowBands(deltaDb: Float) {
        val currentBands = _equalizerState.value.bands.toMutableList()
        val limit = minOf(2, currentBands.size - 1)
        for (i in 0..limit) {
            currentBands[i] = (currentBands[i] + deltaDb).coerceIn(-12f, 12f)
        }
        _equalizerState.value = _equalizerState.value.copy(
            bands = currentBands,
            activePreset = "Custom"
        )
        syncEqualizerBands()
        applyVolumeAndBalance()
        updateWidget()
    }

    fun stepHighBands(deltaDb: Float) {
        val currentBands = _equalizerState.value.bands.toMutableList()
        val start = maxOf(0, currentBands.size - 3)
        for (i in start until currentBands.size) {
            currentBands[i] = (currentBands[i] + deltaDb).coerceIn(-12f, 12f)
        }
        _equalizerState.value = _equalizerState.value.copy(
            bands = currentBands,
            activePreset = "Custom"
        )
        syncEqualizerBands()
        applyVolumeAndBalance()
        updateWidget()
    }

    fun resetFlat() {
        applyPreset("Flat")
        updateWidget()
    }

    fun setPlaylist(tracks: List<AudioTrackItem>, startIndex: Int = 0, playImmediately: Boolean = false) {
        stop()
        val uniqueTracks = tracks.deduplicated()
        _playlist.value = uniqueTracks
        coroutineScope.launch(Dispatchers.IO) {
            stationRepo.savePlaylist(uniqueTracks)
        }
        val validIndex = if (uniqueTracks.isNotEmpty()) startIndex.coerceIn(0, uniqueTracks.size - 1) else 0
        _currentTrackIndex.value = validIndex
        _currentTrack.value = uniqueTracks.getOrNull(validIndex)
        if (playImmediately && uniqueTracks.isNotEmpty()) {
            playTrack(_currentTrackIndex.value)
        } else {
            updateServiceAndWidget()
        }
    }

    fun playStream(stream: AudioTrackItem) {
        val current = _playlist.value.toMutableList()
        val existingIndex = current.indexOfFirst { it.uri == stream.uri || it.id == stream.id }
        val targetIndex = if (existingIndex >= 0) {
            existingIndex
        } else {
            current.add(stream)
            _playlist.value = current
            coroutineScope.launch(Dispatchers.IO) {
                stationRepo.savePlaylist(current)
            }
            current.size - 1
        }
        playTrack(targetIndex)
    }

    fun addTrackToPlaylist(track: AudioTrackItem, playImmediately: Boolean = false) {
        if (track.isStream) {
            playStream(track)
            return
        }
        val current = _playlist.value
        val existingIndex = current.indexOfFirst { it.isDuplicateOf(track) }
        if (existingIndex >= 0) {
            if (playImmediately) {
                playTrack(existingIndex)
            }
            return
        }
        val updated = (current + track).deduplicated()
        _playlist.value = updated
        coroutineScope.launch(Dispatchers.IO) {
            stationRepo.savePlaylist(updated)
        }
        if (playImmediately) {
            val newIdx = updated.indexOfFirst { it.id == track.id || it.uri == track.uri }
            val playIdx = if (newIdx >= 0) newIdx else (updated.size - 1)
            playTrack(playIdx)
        } else {
            updateServiceAndWidget()
        }
    }

    fun addTracksToPlaylist(tracksToAdd: List<AudioTrackItem>, playImmediately: Boolean = false) {
        if (tracksToAdd.isEmpty()) return
        val current = _playlist.value
        val initialSize = current.size
        val combined = ArrayList<AudioTrackItem>(initialSize + tracksToAdd.size)
        combined.addAll(current)
        combined.addAll(tracksToAdd)
        val deduplicatedCurrent = combined.deduplicated()
        if (deduplicatedCurrent.size == initialSize) {
            return
        }
        _playlist.value = deduplicatedCurrent
        coroutineScope.launch(Dispatchers.IO) {
            stationRepo.savePlaylist(deduplicatedCurrent)
        }
        if (playImmediately && deduplicatedCurrent.size > initialSize) {
            playTrack(initialSize)
        } else {
            updateServiceAndWidget()
        }
    }

    fun removeTrackFromPlaylist(index: Int) {
        val tracks = _playlist.value.toMutableList()
        if (index in tracks.indices) {
            tracks.removeAt(index)
            _playlist.value = tracks
            stationRepo.savePlaylist(tracks)
            if (_currentTrackIndex.value >= tracks.size) {
                _currentTrackIndex.value = (tracks.size - 1).coerceAtLeast(0)
            }
            _currentTrack.value = tracks.getOrNull(_currentTrackIndex.value)
            updateServiceAndWidget()
        }
    }

    fun clearPlaylist() {
        stop()
        _playlist.value = emptyList()
        _currentTrackIndex.value = 0
        _currentTrack.value = null
        stationRepo.savePlaylist(emptyList())
        updateServiceAndWidget()
    }

    private fun startProgressTracker() {
        progressJob?.cancel()
        progressJob = coroutineScope.launch {
            var streamElapsedBase = _playbackPositionMs.value
            var lastUpdateMs = SystemClock.elapsedRealtime()
            while (isActive && _isPlaying.value) {
                val curTrack = currentTrack
                if (curTrack?.isStream == true) {
                    val now = SystemClock.elapsedRealtime()
                    streamElapsedBase += (now - lastUpdateMs)
                    lastUpdateMs = now
                    _playbackPositionMs.value = streamElapsedBase
                } else {
                    mediaPlayer?.let {
                        if (it.isPlaying) {
                            _playbackPositionMs.value = it.currentPosition.toLong()
                        }
                    }
                }
                delay(200)
            }
        }
    }

    /**
     * Dedicated Shoutcast v2 out-of-band metadata tracker.
     * Polls DNAS v2 JSON stats (/stats?sid=1&json=1) or isolated socket header probe
     * without interleaving bytes into the MediaPlayer audio decoder, completely preventing audio clicks and pops!
     */
    private fun startShoutcastMetadataTracker(streamUrl: String) {
        streamMetadataJob?.cancel()
        streamMetadataJob = coroutineScope.launch {
            while (isActive && _isPlaying.value) {
                try {
                    val stats = ShoutcastV2Helper.fetchShoutcastV2Stats(streamUrl)
                    if (stats != null) {
                        withContext(Dispatchers.Main) {
                            if (!stats.songTitle.isNullOrBlank()) {
                                _streamIcyTitle.value = stats.songTitle
                            }
                            val cur = currentTrack
                            if (cur != null && cur.isStream) {
                                val br = stats.bitrate ?: 0
                                val updatedBitrateBps = if (br > 0) br * 1000 else cur.bitrateBps
                                val updatedBitrateStr = if (br > 0) "$br kbps" else cur.bitrate
                                val updatedGenre = stats.genre?.takeIf { it.isNotBlank() } ?: cur.streamGenre
                                val updatedArt = stats.stationLogo?.takeIf { it.isNotBlank() } ?: cur.artworkUri
                                if (updatedBitrateStr != cur.bitrate || updatedGenre != cur.streamGenre || updatedArt != cur.artworkUri) {
                                    updateTrackInPlace(
                                        cur.copy(
                                            bitrate = updatedBitrateStr,
                                            bitrateBps = updatedBitrateBps,
                                            streamGenre = updatedGenre,
                                            artworkUri = updatedArt
                                        )
                                    )
                                }
                            }
                        }
                    }
                } catch (e: Exception) {
                    Log.d(TAG, "Shoutcast v2 metadata poll: ${e.message}")
                }
                delay(12000)
            }
        }
    }

    /**
     * Build 1 classic Audio Nexus spectrum bars visualizer engine:
     * - Direct pulse ballistics with instant peak attack & snappy linear decay (2.6f/s)
     * - Peak-hold caps with smooth linear release (0.5f/s) above each frequency bar
     * - Responds dynamically to playback, tempo, and hardware EQ band gains
     * - Independent monotonic animation clock ensures visualizer never freezes on stop/play
     */
    private fun startVisualizerLoop() {
        visualizerJob?.cancel()
        visualizerJob = coroutineScope.launch(Dispatchers.Default) {
            val numBands = 20
            val bandSmooth = FloatArray(numBands) { 0.04f }
            val currentPeaks = FloatArray(numBands) { 0.04f }
            val fftBytes = ByteArray(128)

            var lastTimeMs = SystemClock.elapsedRealtime()
            var animClock = 0.0
            var widgetFrameCounter = 0
            var wasPlaying = false
            var cachedStreamKey: String? = null
            var cachedStreamProfile: RadioStreamProfile? = null
            val hwMeasuredBands20 = FloatArray(numBands)

            while (isActive) {
                try {
                    if (_isPlaying.value) {
                        val nowMs = SystemClock.elapsedRealtime()
                        val dt = if (!wasPlaying) {
                            0.016f
                        } else {
                            ((nowMs - lastTimeMs) / 1000f).coerceIn(0.005f, 0.05f)
                        }
                        wasPlaying = true
                        lastTimeMs = nowMs
                        animClock += dt

                        val vol = _volume.value
                        val eqState = _equalizerState.value
                        val curTrack = currentTrack
                        val isStreamTrack = curTrack?.isStream == true

                        var newHeights: List<Float> = emptyList()
                        var newPeaks: List<Float> = emptyList()
                        var bandEnergies10: FloatArray? = null
                        var signalSource = VisualizerSignalSource.IDLE

                        // Priority 1: Live decoded PCM 1024-pt FFT spectrum from local track (WAV/AIFF/FLAC/MP3/AAC/OGG)
                        val pcmSnap = if (!isStreamTrack) pcmSpectrumAnalyzer.currentSnapshot() else PcmAnalysisSnapshot()
                        if (!isStreamTrack && pcmSnap.isFresh(nowMs, maxAgeMs = 450L)) {
                            val result = stepMeasuredSpectrumFrame(
                                measuredBands20 = pcmSnap.bands20,
                                bandSmooth = bandSmooth,
                                currentPeaks = currentPeaks,
                                dt = dt,
                                volume = vol,
                                eqState = eqState
                            )
                            newHeights = result.first
                            newPeaks = result.second
                            bandEnergies10 = pcmSnap.bands10
                            signalSource = VisualizerSignalSource.LIVE_PCM_FFT
                        }

                        // Priority 2: Android HAL Visualizer FFT (captures MediaPlayer streams when permitted)
                        if (signalSource == VisualizerSignalSource.IDLE) {
                            val hwVis = hardwareVisualizer
                            if (hwVis != null && hwVis.enabled) {
                                try {
                                    val status = hwVis.getFft(fftBytes)
                                    if (status == Visualizer.SUCCESS) {
                                        var rawFftEnergy = 0f
                                        for (b in fftBytes) {
                                            rawFftEnergy += kotlin.math.abs(b.toInt())
                                        }

                                        // Only use hardware FFT if there is actual non-zero audio spectrum energy
                                        if (rawFftEnergy > 60f) {
                                            for (i in 0 until numBands) {
                                                val fftIdx = (i * 3 + 2).coerceIn(2, 62)
                                                val re = fftBytes[fftIdx * 2].toFloat()
                                                val im = fftBytes[fftIdx * 2 + 1].toFloat()
                                                hwMeasuredBands20[i] = (hypot(re, im) / 64f).coerceIn(0f, 1f)
                                            }
                                            val result = stepMeasuredSpectrumFrame(
                                                measuredBands20 = hwMeasuredBands20,
                                                bandSmooth = bandSmooth,
                                                currentPeaks = currentPeaks,
                                                dt = dt,
                                                volume = vol,
                                                eqState = eqState
                                            )
                                            newHeights = result.first
                                            newPeaks = result.second
                                            bandEnergies10 = DynamicsProcessingBallisticsEngine.aggregate20BandsTo10(
                                                visualizerBands = hwMeasuredBands20.toList()
                                            )
                                            signalSource = VisualizerSignalSource.HARDWARE_FFT
                                        }
                                    }
                                } catch (_: Exception) {
                                    try { hwVis.release() } catch (_: Exception) {}
                                    hardwareVisualizer = null
                                }
                            }
                        }

                        // Priority 3: Genre-, station-, bitrate-, and live ICY-seeded approximation for Internet Radio streams
                        if (signalSource == VisualizerSignalSource.IDLE) {
                            val icyTitle = _streamIcyTitle.value
                            val profileKey = "${curTrack?.id}|${curTrack?.streamGenre}|${curTrack?.title}|${curTrack?.bitrateBps}|$icyTitle"
                            val profile = if (profileKey == cachedStreamKey && cachedStreamProfile != null) {
                                cachedStreamProfile
                            } else {
                                RadioStreamApproximator.buildProfile(curTrack, icyTitle).also {
                                    cachedStreamKey = profileKey
                                    cachedStreamProfile = it
                                }
                            }
                            val approxSample = RadioStreamApproximator.sampleRawSpectrumTargets(profile, animClock)
                            val result = stepMeasuredSpectrumFrame(
                                measuredBands20 = approxSample.bands20,
                                bandSmooth = bandSmooth,
                                currentPeaks = currentPeaks,
                                dt = dt,
                                volume = vol,
                                eqState = eqState
                            )
                            newHeights = result.first
                            newPeaks = result.second
                            bandEnergies10 = approxSample.bands10
                            signalSource = VisualizerSignalSource.STREAM_APPROXIMATION
                        }

                        _visualizerBands.value = newHeights
                        _peakBands.value = newPeaks

                        val dpSnapshot = DynamicsProcessingBallisticsEngine.stepVisualizerFrame(
                            state = dynamicBallisticsState,
                            bandEnergies10 = bandEnergies10 ?: FloatArray(DynamicsProcessingBallisticsEngine.BAND_COUNT),
                            eqState = eqState,
                            dtSec = dt,
                            isPlaying = true,
                            isHardwareAttached = dynamicsController.isAttached,
                            attachedAudioSessionId = dynamicsController.currentSessionId,
                            isBitPerfect = _isBitPerfect.value,
                            signalSource = signalSource
                        )
                        _dynamicEqSnapshot.value = dpSnapshot

                        widgetFrameCounter++
                        if (widgetFrameCounter % 5 == 0) { // ~80ms = 12.5 FPS smooth Audio Nexus animation
                            try {
                                AudioNexusWidgetProvider.updateWidgetVisualizerOnly(
                                    context,
                                    newHeights,
                                    newPeaks,
                                    isPlaying = true,
                                    positionMs = _playbackPositionMs.value
                                )
                            } catch (_: Exception) {}
                        }
                    } else {
                        wasPlaying = false
                        // Check if already at resting baseline
                        var isAtRest = true
                        for (i in 0 until numBands) {
                            if (bandSmooth[i] > 0.0401f || currentPeaks[i] > 0.0401f) {
                                isAtRest = false
                                break
                            }
                        }

                        if (!isAtRest) {
                            lastTimeMs = SystemClock.elapsedRealtime()
                            for (i in 0 until numBands) {
                                bandSmooth[i] = (bandSmooth[i] * 0.85f).coerceAtLeast(0.04f)
                                currentPeaks[i] = (currentPeaks[i] * 0.85f).coerceAtLeast(0.04f)
                            }
                            _visualizerBands.value = bandSmooth.toList()
                            _peakBands.value = currentPeaks.toList()

                            val idleEqState = _equalizerState.value
                            val dpSnapshot = DynamicsProcessingBallisticsEngine.stepVisualizerFrame(
                                state = dynamicBallisticsState,
                                bandEnergies10 = FloatArray(DynamicsProcessingBallisticsEngine.BAND_COUNT),
                                eqState = idleEqState,
                                dtSec = 0.016f,
                                isPlaying = false,
                                isHardwareAttached = dynamicsController.isAttached,
                                attachedAudioSessionId = dynamicsController.currentSessionId,
                                isBitPerfect = _isBitPerfect.value
                            )
                            _dynamicEqSnapshot.value = dpSnapshot
                        } else {
                            // At rest: pause visualizer updates to prevent continuous recompositions & SurfaceSyncGroup stalls
                            delay(200)
                            continue
                        }

                        if (widgetFrameCounter > 0) {
                            widgetFrameCounter = 0
                            try {
                                AudioNexusWidgetProvider.updateWidgetVisualizerOnly(
                                    context,
                                    bandSmooth.toList(),
                                    currentPeaks.toList(),
                                    isPlaying = false,
                                    positionMs = _playbackPositionMs.value
                                )
                            } catch (_: Exception) {}
                        }
                    }
                } catch (e: Exception) {
                    Log.d(TAG, "visualizer step error: ${e.message}")
                }
                delay(16) // 60 FPS fluid frame rate
            }
        }
    }

    fun updateServiceAndWidget() {
        try {
            AudioNexusPlaybackService.updateNotification(context, currentTrack, _isPlaying.value)
            updateWidget()
        } catch (e: Exception) {
            Log.w(TAG, "Error updating notification and widget: ${e.message}")
        }
    }

    fun updateWidget() {
        try {
            AudioNexusWidgetProvider.updateAllWidgets(
                context,
                currentTrack,
                _isPlaying.value,
                _playbackPositionMs.value
            )
        } catch (e: Exception) {
            Log.w(TAG, "Error updating widget: ${e.message}")
        }
    }

    fun release() {
        stopPlayback(incrementSession = true)
        DacCapabilityInspector.unregisterDeviceCallback(context, audioDeviceCallback)
        audioDeviceCallback = null
        visualizerJob?.cancel()
        streamMetadataJob?.cancel()
        hardwareEqualizer?.release()
        hardwareBassBoost?.release()
        hardwareVirtualizer?.release()
        hardwareVisualizer?.release()
        dynamicsController.detachAndRelease()
        pcmSpectrumAnalyzer.reset()
        phoneCallReader.stopListening()
    }
}
