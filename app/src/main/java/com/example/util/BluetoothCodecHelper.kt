package com.example.util

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.audio.AudioNexusAudioEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.lang.reflect.Method

/**
 * 9 Core Bluetooth Audio Codecs requested:
 * SBC, AAC, aptX, aptX HD, aptX Adaptive, aptX Lossless, LDAC, LHDC, LC3.
 */
enum class AudioCodec(
    val id: String,
    val displayName: String,
    val fullName: String,
    val sampleRates: String,
    val bitDepth: String,
    val bitrate: String,
    val latency: String,
    val description: String,
    val a2dpCodecType: Int? = null,
    val isUniversalBaseline: Boolean = false
) {
    SBC(
        id = "sbc",
        displayName = "SBC",
        fullName = "Subband Codec (Universal A2DP Baseline)",
        sampleRates = "44.1 / 48.0 kHz",
        bitDepth = "16-bit",
        bitrate = "Up to 328 kbps",
        latency = "~150–250 ms",
        description = "Mandatory standard codec across all Bluetooth audio receivers and headphones.",
        a2dpCodecType = 0,
        isUniversalBaseline = true
    ),
    AAC(
        id = "aac",
        displayName = "AAC",
        fullName = "Advanced Audio Coding (MPEG-4)",
        sampleRates = "44.1 / 48.0 kHz",
        bitDepth = "16 / 24-bit",
        bitrate = "256–320 kbps",
        latency = "~120–180 ms",
        description = "High efficiency audio codec with perceptual psychoacoustic modeling. Standard on Apple AirPods and Bose.",
        a2dpCodecType = 1
    ),
    APTX(
        id = "aptx",
        displayName = "aptX",
        fullName = "Qualcomm aptX Classic",
        sampleRates = "44.1 / 48.0 kHz",
        bitDepth = "16-bit",
        bitrate = "352–384 kbps",
        latency = "~70–120 ms",
        description = "Fixed 4:1 ADPCM subband compression offering consistent bitstream delivery and lower latency.",
        a2dpCodecType = 2
    ),
    APTX_HD(
        id = "aptx_hd",
        displayName = "aptX HD",
        fullName = "Qualcomm aptX High Definition",
        sampleRates = "48.0 kHz",
        bitDepth = "24-bit",
        bitrate = "576 kbps",
        latency = "~130–180 ms",
        description = "Hi-Res 24-bit wireless transmission with dedicated frequency allocation for high dynamic range.",
        a2dpCodecType = 3
    ),
    APTX_ADAPTIVE(
        id = "aptx_adaptive",
        displayName = "aptX Adaptive",
        fullName = "Qualcomm aptX Adaptive",
        sampleRates = "44.1 / 48.0 / 96.0 kHz",
        bitDepth = "24-bit",
        bitrate = "279–860 kbps (Dynamic)",
        latency = "~50–80 ms (Ultra-Low)",
        description = "Dynamically auto-scales bitrate and buffer depth based on RF environment and media type.",
        a2dpCodecType = 6
    ),
    APTX_LOSSLESS(
        id = "aptx_lossless",
        displayName = "aptX Lossless",
        fullName = "Qualcomm Snapdragon Sound Lossless",
        sampleRates = "44.1 kHz (Exact CD)",
        bitDepth = "16-bit Bit-Perfect",
        bitrate = "1,100–1,200 kbps (Lossless)",
        latency = "~70–100 ms",
        description = "Bit-for-bit lossless CD-quality audio over Bluetooth with mathematically reversible compression.",
        a2dpCodecType = 7
    ),
    LDAC(
        id = "ldac",
        displayName = "LDAC",
        fullName = "Sony LDAC Hi-Res Wireless",
        sampleRates = "44.1 / 48.0 / 88.2 / 96.0 kHz",
        bitDepth = "16 / 24 / 32-bit",
        bitrate = "330 / 660 / 990 kbps",
        latency = "~150–200 ms",
        description = "Sony's Hi-Res Audio Wireless standard providing up to 990 kbps bandwidth for studio mastering.",
        a2dpCodecType = 4
    ),
    LHDC(
        id = "lhdc",
        displayName = "LHDC",
        fullName = "Savitech Low Latency High-Definition (LHDC / LLAC)",
        sampleRates = "44.1 / 48.0 / 96.0 / 192.0 kHz",
        bitDepth = "16 / 24-bit",
        bitrate = "400 / 560 / 900 / 1,000 kbps",
        latency = "~60–100 ms",
        description = "JAS certified Hi-Res Wireless codec with low-latency LLAC and high bitpool support.",
        a2dpCodecType = 8
    ),
    LC3(
        id = "lc3",
        displayName = "LC3",
        fullName = "Low Complexity Communication Codec (LE Audio)",
        sampleRates = "16 / 24 / 32 / 44.1 / 48.0 kHz",
        bitDepth = "16 / 24 / 32-bit",
        bitrate = "160–345 kbps",
        latency = "~20–40 ms (Isochronous)",
        description = "Bluetooth 5.2+ LE Audio standard providing superior acoustic clarity at 50% reduced bitrate.",
        a2dpCodecType = 5
    );

    companion object {
        fun fromId(id: String): AudioCodec? = entries.find { it.id.equals(id, ignoreCase = true) }
        fun fromDisplayName(name: String): AudioCodec? = entries.find { it.displayName.equals(name, ignoreCase = true) }
    }
}

/**
 * State of connected Bluetooth headphones and supported audio codecs.
 */
data class BluetoothAudioDeviceState(
    val isBluetoothEnabled: Boolean = false,
    val hasPermission: Boolean = false,
    val isConnected: Boolean = false,
    val deviceName: String = "No Bluetooth Headphones",
    val deviceAddress: String? = null,
    val activeCodec: AudioCodec = AudioCodec.SBC,
    val supportedCodecs: Set<AudioCodec> = setOf(AudioCodec.SBC),
    val bitDepth: String = "16-bit",
    val sampleRate: String = "44.1 kHz",
    val channelMode: String = "Stereo (Dual Ch)",
    val bitrateInfo: String = "328 kbps",
    val batteryPercent: Int? = null,
    val isPreviewSimulated: Boolean = false
)

/**
 * Headphone presets allowing instant preview in emulator or device testing.
 */
data class HeadphoneProfilePreset(
    val label: String,
    val modelName: String,
    val activeCodec: AudioCodec,
    val supportedCodecs: Set<AudioCodec>,
    val bitDepth: String,
    val sampleRate: String,
    val bitrateInfo: String
)

object BluetoothCodecHelper {
    private const val TAG = "BluetoothCodecHelper"

    val PRESET_PROFILES = listOf(
        HeadphoneProfilePreset(
            label = "Sony WH-1000XM5",
            modelName = "Sony WH-1000XM5 Hi-Res",
            activeCodec = AudioCodec.LDAC,
            supportedCodecs = setOf(AudioCodec.LDAC, AudioCodec.AAC, AudioCodec.SBC),
            bitDepth = "24-bit / 32-bit Float",
            sampleRate = "96.0 kHz",
            bitrateInfo = "990 kbps (High Quality)"
        ),
        HeadphoneProfilePreset(
            label = "Sennheiser Momentum 4",
            modelName = "Sennheiser Momentum 4",
            activeCodec = AudioCodec.APTX_ADAPTIVE,
            supportedCodecs = setOf(
                AudioCodec.APTX_ADAPTIVE,
                AudioCodec.APTX_HD,
                AudioCodec.APTX,
                AudioCodec.AAC,
                AudioCodec.SBC
            ),
            bitDepth = "24-bit Studio",
            sampleRate = "96.0 kHz",
            bitrateInfo = "860 kbps (Dynamic Scalable)"
        ),
        HeadphoneProfilePreset(
            label = "Bose QuietComfort Ultra",
            modelName = "Bose QuietComfort Ultra",
            activeCodec = AudioCodec.APTX_ADAPTIVE,
            supportedCodecs = setOf(
                AudioCodec.APTX_ADAPTIVE,
                AudioCodec.AAC,
                AudioCodec.SBC
            ),
            bitDepth = "24-bit Immersive",
            sampleRate = "48.0 kHz",
            bitrateInfo = "420 kbps (Adaptive)"
        ),
        HeadphoneProfilePreset(
            label = "Snapdragon Sound Earbuds",
            modelName = "Hi-Fi Snapdragon Sound TWS",
            activeCodec = AudioCodec.APTX_LOSSLESS,
            supportedCodecs = setOf(
                AudioCodec.APTX_LOSSLESS,
                AudioCodec.APTX_ADAPTIVE,
                AudioCodec.APTX_HD,
                AudioCodec.APTX,
                AudioCodec.LC3,
                AudioCodec.AAC,
                AudioCodec.SBC
            ),
            bitDepth = "16-bit Bit-Perfect Lossless",
            sampleRate = "44.1 kHz (CD Reference)",
            bitrateInfo = "1,200 kbps (Bit-for-Bit Lossless)"
        ),
        HeadphoneProfilePreset(
            label = "Nothing Ear (2024) / LHDC",
            modelName = "Nothing Ear Hi-Res (LHDC 5.0)",
            activeCodec = AudioCodec.LHDC,
            supportedCodecs = setOf(
                AudioCodec.LHDC,
                AudioCodec.LDAC,
                AudioCodec.AAC,
                AudioCodec.SBC
            ),
            bitDepth = "24-bit / 192 kHz Ready",
            sampleRate = "96.0 kHz",
            bitrateInfo = "1,000 kbps (LHDC-V)"
        ),
        HeadphoneProfilePreset(
            label = "LE Audio Next-Gen (LC3)",
            modelName = "Bluetooth 5.3 LE Audio IEM",
            activeCodec = AudioCodec.LC3,
            supportedCodecs = setOf(
                AudioCodec.LC3,
                AudioCodec.AAC,
                AudioCodec.SBC
            ),
            bitDepth = "24-bit Isochronous",
            sampleRate = "48.0 kHz",
            bitrateInfo = "345 kbps (High Efficiency)"
        ),
        HeadphoneProfilePreset(
            label = "Apple AirPods Max",
            modelName = "AirPods Max (Spatial Audio)",
            activeCodec = AudioCodec.AAC,
            supportedCodecs = setOf(AudioCodec.AAC, AudioCodec.SBC),
            bitDepth = "16-bit / 24-bit Perceptual",
            sampleRate = "44.1 kHz",
            bitrateInfo = "256 kbps (AAC-LC)"
        ),
        HeadphoneProfilePreset(
            label = "Standard Baseline Receiver",
            modelName = "Universal Bluetooth Receiver",
            activeCodec = AudioCodec.SBC,
            supportedCodecs = setOf(AudioCodec.SBC),
            bitDepth = "16-bit Standard",
            sampleRate = "44.1 kHz",
            bitrateInfo = "328 kbps (Joint Stereo)"
        )
    )

    private val _deviceState = MutableStateFlow(BluetoothAudioDeviceState())
    val deviceState: StateFlow<BluetoothAudioDeviceState> = _deviceState.asStateFlow()

    private var bluetoothAdapter: BluetoothAdapter? = null
    private var a2dpProfile: BluetoothProfile? = null
    private var headsetProfile: BluetoothProfile? = null
    private var cachedOsBatteryPercent: Int? = null
    private var isReceiverRegistered = false
    private var currentConnectedDevice: BluetoothDevice? = null
    private val selectableConfigsMap = mutableMapOf<AudioCodec, Any>()
    private val localCapabilitiesMap = mutableMapOf<AudioCodec, Any>()
    private var applicationContext: Context? = null

    fun init(context: Context) {
        applicationContext = context.applicationContext
        val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        bluetoothAdapter = bluetoothManager?.adapter ?: BluetoothAdapter.getDefaultAdapter()

        refreshDeviceState(context)
        registerBluetoothReceiver(context)
        bindBluetoothProfiles(context)
    }

    fun hasBluetoothPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun refreshDeviceState(context: Context) {
        val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = bluetoothManager?.adapter ?: BluetoothAdapter.getDefaultAdapter()
        bluetoothAdapter = adapter

        val hasPerm = hasBluetoothPermission(context)
        val isEnabled = adapter?.isEnabled == true

        if (adapter == null || !isEnabled) {
            currentConnectedDevice = null
            cachedOsBatteryPercent = null
            _deviceState.value = BluetoothAudioDeviceState(
                isBluetoothEnabled = false,
                hasPermission = hasPerm,
                isConnected = false,
                deviceName = "Bluetooth is Disabled",
                supportedCodecs = setOf(AudioCodec.SBC),
                activeCodec = AudioCodec.SBC,
                batteryPercent = null,
                isPreviewSimulated = false
            )
            return
        }

        if (!hasPerm) {
            currentConnectedDevice = null
            cachedOsBatteryPercent = null
            _deviceState.value = BluetoothAudioDeviceState(
                isBluetoothEnabled = true,
                hasPermission = false,
                isConnected = false,
                deviceName = "Permission Required",
                supportedCodecs = setOf(AudioCodec.SBC),
                activeCodec = AudioCodec.SBC,
                batteryPercent = null,
                isPreviewSimulated = false
            )
            return
        }

        // Re-bind profile proxies if needed when Bluetooth is active
        if (a2dpProfile == null || headsetProfile == null) {
            bindBluetoothProfiles(context)
        }

        try {
            // Check connected A2DP and Headset devices
            var connectedDevice: BluetoothDevice? = null
            val a2dp = a2dpProfile
            if (a2dp != null) {
                try {
                    val getActiveMethod = a2dp.javaClass.methods.find { it.name == "getActiveDevice" && it.parameterTypes.isEmpty() }
                    connectedDevice = getActiveMethod?.invoke(a2dp) as? BluetoothDevice
                } catch (_: Exception) {}
                if (connectedDevice == null) {
                    val devices = a2dp.connectedDevices
                    if (devices.isNotEmpty()) {
                        connectedDevice = devices.first()
                    }
                }
            }

            // Also check Headset profile for active audio device
            val headset = headsetProfile
            if (connectedDevice == null && headset != null) {
                try {
                    val getActiveMethod = headset.javaClass.methods.find { it.name == "getActiveDevice" && it.parameterTypes.isEmpty() }
                    connectedDevice = getActiveMethod?.invoke(headset) as? BluetoothDevice
                } catch (_: Exception) {}
                if (connectedDevice == null) {
                    val devices = headset.connectedDevices
                    if (devices.isNotEmpty()) {
                        connectedDevice = devices.first()
                    }
                }
            }

            // Fallback via AudioManager devices only if profile proxy is still connecting
            if (connectedDevice == null && a2dp == null) {
                val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                val isBtAudioConnected = audioManager?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.any {
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                            it.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                            it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER
                } == true

                if (isBtAudioConnected &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
                ) {
                    val bonded = try {
                        adapter.bondedDevices
                    } catch (_: SecurityException) {
                        null
                    }
                    connectedDevice = bonded?.firstOrNull()
                }
            }

            currentConnectedDevice = connectedDevice
            if (connectedDevice != null) {
                val devName = try {
                    connectedDevice.name ?: "Connected Bluetooth Headphones"
                } catch (_: SecurityException) {
                    "Connected Bluetooth Headphones"
                }

                val detectedCodecs = detectSupportedCodecs(a2dp, connectedDevice)
                val activeCodec = detectActiveCodec(a2dp, connectedDevice, detectedCodecs)
                val battery = queryBatteryLevel(connectedDevice)

                _deviceState.value = BluetoothAudioDeviceState(
                    isBluetoothEnabled = true,
                    hasPermission = true,
                    isConnected = true,
                    deviceName = devName,
                    deviceAddress = try { connectedDevice.address?.takeLast(8)?.let { "...$it" } } catch (_: Exception) { null },
                    activeCodec = activeCodec,
                    supportedCodecs = detectedCodecs,
                    bitDepth = activeCodec.bitDepth,
                    sampleRate = activeCodec.sampleRates.split("/").last().trim(),
                    channelMode = "Stereo (2.0)",
                    bitrateInfo = activeCodec.bitrate,
                    batteryPercent = battery,
                    isPreviewSimulated = false
                )
            } else {
                currentConnectedDevice = null
                cachedOsBatteryPercent = null
                _deviceState.value = BluetoothAudioDeviceState(
                    isBluetoothEnabled = true,
                    hasPermission = true,
                    isConnected = false,
                    deviceName = "No Headphones Connected",
                    supportedCodecs = setOf(AudioCodec.SBC),
                    activeCodec = AudioCodec.SBC,
                    batteryPercent = null,
                    isPreviewSimulated = false
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error refreshing Bluetooth device state: ${e.message}")
        }
    }

    /**
     * Inspects BluetoothA2dp internal codec status via reflection (AOSP getCodecStatus).
     * Extracts all selectable capabilities supported by the connected headphones!
     */
    private fun detectSupportedCodecs(a2dp: BluetoothProfile?, device: BluetoothDevice): Set<AudioCodec> {
        val result = mutableSetOf(AudioCodec.SBC) // SBC is mandatory for all A2DP receivers
        selectableConfigsMap.clear()
        localCapabilitiesMap.clear()

        if (a2dp == null) {
            // Default common codecs when reflection unavailable
            result.add(AudioCodec.AAC)
            return result
        }

        try {
            val getCodecStatusMethod: Method? = a2dp.javaClass.methods.find { it.name == "getCodecStatus" }
            if (getCodecStatusMethod != null) {
                val codecStatus = getCodecStatusMethod.invoke(a2dp, device)
                if (codecStatus != null) {
                    // 1. Query selectable capabilities on headphones
                    val getSelectableMethod: Method? = codecStatus.javaClass.methods.find {
                        it.name == "getCodecsSelectableCapabilities"
                    }
                    val selectableList = getSelectableMethod?.invoke(codecStatus)
                    parseCodecConfigs(selectableList, result, selectableConfigsMap)

                    // 2. Query local capabilities on device hardware
                    val getLocalMethod: Method? = codecStatus.javaClass.methods.find {
                        it.name == "getCodecsLocalCapabilities"
                    }
                    val localList = getLocalMethod?.invoke(codecStatus)
                    parseCodecConfigs(localList, mutableSetOf(), localCapabilitiesMap)
                }
            }
        } catch (e: Exception) {
            Log.d(TAG, "getCodecStatus reflection: ${e.message}")
            result.add(AudioCodec.AAC)
        }

        return result
    }

    private fun detectActiveCodec(a2dp: BluetoothProfile?, device: BluetoothDevice, supported: Set<AudioCodec>): AudioCodec {
        if (a2dp != null) {
            try {
                val getCodecStatusMethod: Method? = a2dp.javaClass.methods.find { it.name == "getCodecStatus" }
                val codecStatus = getCodecStatusMethod?.invoke(a2dp, device)
                if (codecStatus != null) {
                    val getCodecConfigMethod = codecStatus.javaClass.methods.find { it.name == "getCodecConfig" }
                    val codecConfig = getCodecConfigMethod?.invoke(codecStatus)
                    if (codecConfig != null) {
                        val parsed = parseSingleCodecConfig(codecConfig)
                        if (parsed != null) return parsed
                    }
                }
            } catch (e: Exception) {
                Log.d(TAG, "detectActiveCodec reflection: ${e.message}")
            }
        }

        // Return highest quality supported codec
        val priority = listOf(
            AudioCodec.APTX_LOSSLESS,
            AudioCodec.LDAC,
            AudioCodec.LHDC,
            AudioCodec.APTX_ADAPTIVE,
            AudioCodec.APTX_HD,
            AudioCodec.LC3,
            AudioCodec.APTX,
            AudioCodec.AAC,
            AudioCodec.SBC
        )
        return priority.firstOrNull { it in supported } ?: AudioCodec.SBC
    }

    private fun parseCodecConfigs(listOrArray: Any?, targetSet: MutableSet<AudioCodec>, storeMap: MutableMap<AudioCodec, Any>? = null) {
        if (listOrArray == null) return
        val items = when (listOrArray) {
            is Iterable<*> -> listOrArray.toList()
            is Array<*> -> listOrArray.toList()
            else -> emptyList()
        }
        for (item in items) {
            if (item != null) {
                val codec = parseSingleCodecConfig(item)
                if (codec != null) {
                    targetSet.add(codec)
                    storeMap?.put(codec, item)
                }
            }
        }
    }

    private fun parseSingleCodecConfig(config: Any): AudioCodec? {
        return try {
            val getTypeMethod = config.javaClass.methods.find { it.name == "getCodecType" }
            val getNameMethod = config.javaClass.methods.find { it.name == "getCodecName" }
            val codecType = (getTypeMethod?.invoke(config) as? Number)?.toInt()
            val codecName = (getNameMethod?.invoke(config) as? String)?.lowercase() ?: ""

            when {
                codecName.contains("lossless") -> AudioCodec.APTX_LOSSLESS
                codecName.contains("lhdc") || codecName.contains("llac") -> AudioCodec.LHDC
                codecName.contains("adaptive") -> AudioCodec.APTX_ADAPTIVE
                codecName.contains("lc3") -> AudioCodec.LC3
                codecName.contains("ldac") -> AudioCodec.LDAC
                codecName.contains("hd") -> AudioCodec.APTX_HD
                codecName.contains("aptx") -> AudioCodec.APTX
                codecName.contains("aac") -> AudioCodec.AAC
                codecName.contains("sbc") -> AudioCodec.SBC
                codecType == 0 -> AudioCodec.SBC
                codecType == 1 -> AudioCodec.AAC
                codecType == 2 -> AudioCodec.APTX
                codecType == 3 -> AudioCodec.APTX_HD
                codecType == 4 -> AudioCodec.LDAC
                codecType == 5 -> AudioCodec.LC3
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Pulls the exact headphone battery percentage directly from the Android operating system:
     * 1. Official AOSP BluetoothDevice.getBatteryLevel() API (Android 9.0+)
     * 2. BluetoothHeadset (HFP 1.7+ AT+IPHONEACCEV / Hands-Free battery reporting)
     * 3. Android 10+ (API 30+) BluetoothDevice.getMetadata() for METADATA_MAIN_BATTERY (18),
     *    and untethered TWS earbuds left/right batteries (19 & 20)
     * 4. Cached OS battery percentage from BATTERY_LEVEL_CHANGED broadcast intents
     */
    fun queryBatteryLevel(device: BluetoothDevice): Int? {
        // 1. Direct OS API: BluetoothDevice.getBatteryLevel()
        try {
            val getBatteryMethod = device.javaClass.methods.find {
                it.name == "getBatteryLevel" && it.parameterTypes.isEmpty()
            }
            if (getBatteryMethod != null) {
                val level = getBatteryMethod.invoke(device) as? Int
                if (level != null && level in 0..100) {
                    cachedOsBatteryPercent = level
                    return level
                }
            }
        } catch (_: Exception) {}

        // 2. BluetoothHeadset (HFP) profile proxy: AT+IPHONEACCEV / Hands-Free battery reporting
        headsetProfile?.let { headset ->
            try {
                val headsetBatteryMethod = headset.javaClass.methods.find {
                    it.name == "getBatteryLevel" && it.parameterTypes.size == 1 && BluetoothDevice::class.java.isAssignableFrom(it.parameterTypes[0])
                }
                if (headsetBatteryMethod != null) {
                    val level = headsetBatteryMethod.invoke(headset, device) as? Int
                    if (level != null && level in 0..100) {
                        cachedOsBatteryPercent = level
                        return level
                    }
                }
            } catch (_: Exception) {}
        }

        // 3. Android 10+ (API 30+) BluetoothDevice.getMetadata()
        // Key 18: METADATA_MAIN_BATTERY
        // Key 19: METADATA_UNTETHERED_LEFT_BATTERY
        // Key 20: METADATA_UNTETHERED_RIGHT_BATTERY
        try {
            val getMetadataMethod = device.javaClass.methods.find {
                it.name == "getMetadata" && it.parameterTypes.size == 1
            }
            if (getMetadataMethod != null) {
                // Check main battery (key 18)
                val mainBytes = getMetadataMethod.invoke(device, 18) as? ByteArray
                if (mainBytes != null) {
                    val str = String(mainBytes, Charsets.UTF_8).trim()
                    val parsed = str.toIntOrNull()
                    if (parsed != null && parsed in 0..100) {
                        cachedOsBatteryPercent = parsed
                        return parsed
                    }
                }

                // Check TWS earbuds left/right batteries (keys 19 & 20)
                val leftBytes = getMetadataMethod.invoke(device, 19) as? ByteArray
                val rightBytes = getMetadataMethod.invoke(device, 20) as? ByteArray
                val left = leftBytes?.let { String(it, Charsets.UTF_8).trim().toIntOrNull() }
                val right = rightBytes?.let { String(it, Charsets.UTF_8).trim().toIntOrNull() }
                if (left != null && right != null) {
                    val min = minOf(left, right)
                    cachedOsBatteryPercent = min
                    return min
                } else if (left != null) {
                    cachedOsBatteryPercent = left
                    return left
                } else if (right != null) {
                    cachedOsBatteryPercent = right
                    return right
                }
            }
        } catch (_: Exception) {}

        // 4. Return cached OS battery if recently broadcasted
        return cachedOsBatteryPercent
    }

    /**
     * Applies a simulated headphone profile preset for testing and UI inspection.
     */
    fun applyPresetProfile(preset: HeadphoneProfilePreset) {
        _deviceState.value = _deviceState.value.copy(
            isConnected = true,
            deviceName = preset.modelName,
            deviceAddress = "XX:XX:XX:7F:A1",
            activeCodec = preset.activeCodec,
            supportedCodecs = preset.supportedCodecs,
            bitDepth = preset.bitDepth,
            sampleRate = preset.sampleRate,
            channelMode = "Stereo (2.0 High-Res)",
            bitrateInfo = preset.bitrateInfo,
            batteryPercent = 88,
            isPreviewSimulated = true
        )
    }

    /**
     * Executes real hardware Bluetooth audio codec switching:
     * - Configures Optional Codecs state on BluetoothA2dp (enabling for LDAC/aptX/LHDC, disabling for SBC)
     * - Invokes AOSP BluetoothA2dp.setCodecConfigPreference(device, targetConfig) via reflection
     * - Triggers AudioNexusAudioEngine.onBluetoothCodecRenegotiate() to play acoustic switch chime and flush audio buffers
     * - Refreshes live hardware state
     */
    fun selectActiveCodec(targetCodec: AudioCodec, context: Context? = null): Boolean {
        val current = _deviceState.value
        Log.i(TAG, "Executing codec switch to ${targetCodec.displayName}")

        // 1. Immediately update UI state with target codec parameters
        _deviceState.value = current.copy(
            activeCodec = targetCodec,
            bitDepth = targetCodec.bitDepth,
            sampleRate = targetCodec.sampleRates.split("/").last().trim(),
            bitrateInfo = targetCodec.bitrate
        )

        // 2. Audible acoustic confirmation & buffer renegotiation on AudioEngine
        val ctx = context ?: applicationContext
        if (ctx != null) {
            try {
                AudioNexusAudioEngine.getInstance(ctx).onBluetoothCodecRenegotiate(targetCodec.displayName)
            } catch (e: Exception) {
                Log.d(TAG, "AudioEngine codec renegotiation notice: ${e.message}")
            }
        }

        val device = currentConnectedDevice
        val a2dp = a2dpProfile
        var switchInvoked = false

        if (device != null && a2dp != null) {
            try {
                // A) Toggle Optional Codecs preference (necessary for high-res codecs)
                if (targetCodec != AudioCodec.SBC) {
                    try {
                        val enableMethod = a2dp.javaClass.methods.find {
                            it.name == "enableOptionalCodecs" || it.name == "setOptionalCodecsEnabled"
                        }
                        if (enableMethod != null) {
                            if (enableMethod.parameterTypes.size == 1) {
                                enableMethod.invoke(a2dp, device)
                            } else if (enableMethod.parameterTypes.size == 2) {
                                enableMethod.invoke(a2dp, device, 1)
                            }
                        }
                    } catch (e: Exception) {
                        Log.d(TAG, "enableOptionalCodecs exception: ${e.message}")
                    }
                } else {
                    try {
                        val disableMethod = a2dp.javaClass.methods.find {
                            it.name == "disableOptionalCodecs" || it.name == "setOptionalCodecsEnabled"
                        }
                        if (disableMethod != null) {
                            if (disableMethod.parameterTypes.size == 1) {
                                disableMethod.invoke(a2dp, device)
                            } else if (disableMethod.parameterTypes.size == 2) {
                                disableMethod.invoke(a2dp, device, 0)
                            }
                        }
                    } catch (e: Exception) {
                        Log.d(TAG, "disableOptionalCodecs exception: ${e.message}")
                    }
                }

                // B) Prepare elevated BluetoothCodecConfig
                val targetConfig = selectableConfigsMap[targetCodec] ?: localCapabilitiesMap[targetCodec] ?: createCodecConfig(targetCodec)

                if (targetConfig != null) {
                    val configToApply = elevateCodecPriority(targetConfig)

                    // C) Call setCodecConfigPreference(device, configToApply)
                    val setPrefMethod = a2dp.javaClass.methods.find {
                        it.name == "setCodecConfigPreference" && it.parameterTypes.size == 2
                    }
                    if (setPrefMethod != null) {
                        setPrefMethod.invoke(a2dp, device, configToApply)
                        switchInvoked = true
                        val deviceNameSafe = try {
                            if (ctx != null && ContextCompat.checkSelfPermission(ctx, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED) {
                                device.name ?: "Bluetooth Device"
                            } else {
                                current.deviceName
                            }
                        } catch (_: SecurityException) {
                            current.deviceName
                        }
                        Log.i(TAG, "Invoked setCodecConfigPreference for ${targetCodec.displayName} on $deviceNameSafe")
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Hardware setCodecConfigPreference failed: ${e.message}")
            }
        }

        // 3. Schedule auto-refresh to re-query hardware status
        if (ctx != null) {
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                refreshDeviceState(ctx)
            }, 500)
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                refreshDeviceState(ctx)
            }, 1500)
        }

        return switchInvoked
    }

    private fun elevateCodecPriority(sourceConfig: Any): Any {
        return try {
            val builderClass = Class.forName("android.bluetooth.BluetoothCodecConfig\$Builder")
            val builderCtor = builderClass.constructors.find {
                it.parameterTypes.size == 1 && it.parameterTypes[0].name.contains("BluetoothCodecConfig")
            }
            if (builderCtor != null) {
                val builder = builderCtor.newInstance(sourceConfig)
                builderClass.methods.find { it.name == "setCodecPriority" }?.invoke(builder, 1000000)
                builderClass.methods.find { it.name == "build" }?.invoke(builder) ?: sourceConfig
            } else {
                sourceConfig
            }
        } catch (_: Exception) {
            sourceConfig
        }
    }

    private fun createCodecConfig(targetCodec: AudioCodec): Any? {
        val typeInt = targetCodec.a2dpCodecType ?: return null
        return try {
            val builderClass = Class.forName("android.bluetooth.BluetoothCodecConfig\$Builder")
            val builder = builderClass.getDeclaredConstructor().newInstance()
            builderClass.methods.find { it.name == "setCodecType" }?.invoke(builder, typeInt)
            builderClass.methods.find { it.name == "setCodecPriority" }?.invoke(builder, 1000000)
            builderClass.methods.find { it.name == "build" }?.invoke(builder)
        } catch (_: Exception) {
            try {
                val configClass = Class.forName("android.bluetooth.BluetoothCodecConfig")
                val ctor = configClass.constructors.find { it.parameterTypes.size == 9 }
                ctor?.newInstance(typeInt, 1000000, 0, 0, 0, 0L, 0L, 0L, 0L)
            } catch (_: Exception) {
                null
            }
        }
    }

    private fun bindBluetoothProfiles(context: Context) {
        val adapter = bluetoothAdapter ?: return
        if (!adapter.isEnabled) return
        try {
            // Bind A2DP (Audio codecs and high quality media streaming)
            adapter.getProfileProxy(
                context.applicationContext,
                object : BluetoothProfile.ServiceListener {
                    override fun onServiceConnected(profile: Int, proxy: BluetoothProfile?) {
                        if (profile == BluetoothProfile.A2DP) {
                            a2dpProfile = proxy
                            refreshDeviceState(context)
                        }
                    }

                    override fun onServiceDisconnected(profile: Int) {
                        if (profile == BluetoothProfile.A2DP) {
                            a2dpProfile = null
                            refreshDeviceState(context)
                        }
                    }
                },
                BluetoothProfile.A2DP
            )

            // Bind HEADSET (HFP 1.7+ battery reporting & AT commands from operating system)
            adapter.getProfileProxy(
                context.applicationContext,
                object : BluetoothProfile.ServiceListener {
                    override fun onServiceConnected(profile: Int, proxy: BluetoothProfile?) {
                        if (profile == BluetoothProfile.HEADSET) {
                            headsetProfile = proxy
                            refreshDeviceState(context)
                        }
                    }

                    override fun onServiceDisconnected(profile: Int) {
                        if (profile == BluetoothProfile.HEADSET) {
                            headsetProfile = null
                            refreshDeviceState(context)
                        }
                    }
                },
                BluetoothProfile.HEADSET
            )
        } catch (e: Exception) {
            Log.w(TAG, "bindBluetoothProfiles: ${e.message}")
        }
    }

    private fun registerBluetoothReceiver(context: Context) {
        if (isReceiverRegistered) return
        try {
            val filter = IntentFilter().apply {
                addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
                addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
                addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
                addAction("android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED")
                addAction("android.bluetooth.a2dp.profile.action.CODEC_CONFIG_CHANGED")
                addAction("android.bluetooth.headset.profile.action.CONNECTION_STATE_CHANGED")
                addAction(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
                // Operating system battery broadcasts
                addAction("android.bluetooth.device.action.BATTERY_LEVEL_CHANGED")
                addAction("android.bluetooth.headset.profile.action.BATTERY_LEVEL_CHANGED")
                addAction("android.bluetooth.device.action.BATTERY_CHANGED")
            }
            val appContext = context.applicationContext
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(c: Context?, intent: Intent?) {
                    val targetCtx = c ?: appContext
                    intent?.let { handleBroadcast(targetCtx, it) }
                }
            }

            ContextCompat.registerReceiver(
                appContext,
                receiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED
            )
            isReceiverRegistered = true
        } catch (e: Exception) {
            Log.w(TAG, "registerReceiver: ${e.message}")
        }
    }

    internal fun handleBroadcast(context: Context, intent: Intent) {
        val targetCtx = context.applicationContext
        val action = intent.action

        // 1. Immediate response to Bluetooth Adapter power state changes
        if (action == BluetoothAdapter.ACTION_STATE_CHANGED) {
            val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
            if (state == BluetoothAdapter.STATE_OFF || state == BluetoothAdapter.STATE_TURNING_OFF) {
                currentConnectedDevice = null
                cachedOsBatteryPercent = null
                a2dpProfile = null
                headsetProfile = null
                _deviceState.value = BluetoothAudioDeviceState(
                    isBluetoothEnabled = false,
                    hasPermission = hasBluetoothPermission(targetCtx),
                    isConnected = false,
                    deviceName = "Bluetooth is Disabled",
                    supportedCodecs = setOf(AudioCodec.SBC),
                    activeCodec = AudioCodec.SBC,
                    batteryPercent = null,
                    isPreviewSimulated = false
                )
                return
            } else if (state == BluetoothAdapter.STATE_ON) {
                bindBluetoothProfiles(targetCtx)
                refreshDeviceState(targetCtx)
                return
            }
        }

        // 2. Disconnection events
        if (action == BluetoothDevice.ACTION_ACL_DISCONNECTED ||
            action == "android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED" ||
            action == "android.bluetooth.headset.profile.action.CONNECTION_STATE_CHANGED") {
            val profileState = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)
            if (action == BluetoothDevice.ACTION_ACL_DISCONNECTED ||
                profileState == BluetoothProfile.STATE_DISCONNECTED ||
                profileState == BluetoothProfile.STATE_DISCONNECTING) {
                currentConnectedDevice = null
                cachedOsBatteryPercent = null
            }
        }

        // 3. Extract OS battery level extras if broadcasted
        val b1 = intent.getIntExtra("android.bluetooth.device.extra.BATTERY_LEVEL", -1)
        val b2 = intent.getIntExtra("android.bluetooth.headset.extra.BATTERY_LEVEL", -1)
        val b3 = intent.getIntExtra("android.bluetooth.device.extra.BATTERY", -1)
        val found = listOf(b1, b2, b3).firstOrNull { it in 0..100 }
        if (found != null) {
            cachedOsBatteryPercent = found
        }

        refreshDeviceState(targetCtx)
    }
}
