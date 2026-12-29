package com.example.util

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioMixerAttributes
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log

enum class NativeBitDepthMode(val label: String, val shortLabel: String) {
    AUTO("Auto (File Native)", "AUTO"),
    PCM_16("16-Bit Native DAC", "16-BIT"),
    PCM_24("24-Bit Native DAC", "24-BIT"),
    PCM_32("32-Bit Native DAC", "32-BIT");

    companion object {
        fun fromString(raw: String?): NativeBitDepthMode {
            return entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: AUTO
        }
    }
}

enum class SampleRateMode(val label: String, val shortLabel: String, val targetHz: Int) {
    AUTO("Auto (Source / Cap)", "AUTO", 0),
    MATCH_DAC_MAX("Match DAC Max", "DAC MAX", -1),
    HZ_44100("44.1 kHz", "44.1k", 44100),
    HZ_48000("48 kHz", "48k", 48000),
    HZ_88200("88.2 kHz", "88.2k", 88200),
    HZ_96000("96 kHz", "96k", 96000),
    HZ_176400("176.4 kHz", "176.4k", 176400),
    HZ_192000("192 kHz", "192k", 192000);

    fun isSupportedOnDac(dacInfo: DacCapabilityInfo): Boolean {
        if (targetHz <= 48000) return true // AUTO, DAC MAX, 44.1kHz, 48kHz always available for downsampling
        val maxSupported = (dacInfo.supportedSampleRates.maxOrNull() ?: dacInfo.nativeSampleRateHz)
            .coerceAtLeast(dacInfo.nativeSampleRateHz)
        return dacInfo.supportedSampleRates.contains(targetHz) || maxSupported >= targetHz
    }

    companion object {
        fun fromString(raw: String?): SampleRateMode {
            return entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: AUTO
        }
    }
}

data class DacDeviceReport(
    val id: Int,
    val name: String,
    val typeLabel: String,
    val isInternalPhoneDac: Boolean,
    val isWiredOrUsb: Boolean,
    val encodings: Set<Int>,
    val sampleRates: List<Int>,
    val supportsBitPerfectMixer: Boolean
)

data class DacCapabilityInfo(
    val internalDacName: String = "Internal Phone DAC",
    val activeOutputName: String = "Phone Speaker DAC",
    val activeOutputTypeLabel: String = "INTERNAL DAC",
    val activeDeviceId: Int? = null,
    val nativeSampleRateHz: Int = 48000,
    val nativeFramesPerBuffer: Int = 256,
    val supportedEncodings: Set<Int> = setOf(AudioFormat.ENCODING_PCM_16BIT),
    val internalSupportedEncodings: Set<Int> = setOf(AudioFormat.ENCODING_PCM_16BIT),
    val supportedSampleRates: List<Int> = listOf(44100, 48000),
    val supports16Bit: Boolean = true,
    val supports24BitNative: Boolean = false,
    val supports32BitIntNative: Boolean = false,
    val supports32BitFloatNative: Boolean = false,
    val supportsBitPerfectUsbMixer: Boolean = false,
    val detectedDevices: List<DacDeviceReport> = emptyList()
) {
    val supports32BitNative: Boolean
        get() = supports32BitIntNative || supports32BitFloatNative

    val bitDepthsSummary: String
        get() = buildList {
            if (supports16Bit) add("16-bit")
            if (supports24BitNative) add("24-bit")
            if (supports32BitIntNative) add("32-bit")
            if (supports32BitFloatNative) add("32b Float")
        }.joinToString(" • ").ifEmpty { "16-bit" }

    val maxSampleRateKHzLabel: String
        get() {
            val maxRate = (supportedSampleRates.maxOrNull() ?: nativeSampleRateHz).coerceAtLeast(44100)
            return AudioFileInspector.formatSampleRate(maxRate)
        }

    val sampleRatesSummary: String
        get() = supportedSampleRates
            .distinct()
            .sorted()
            .map { AudioFileInspector.formatSampleRate(it).removeSuffix(" kHz") }
            .joinToString("/")
            .let { if (it.isNotBlank()) "$it kHz" else AudioFileInspector.formatSampleRate(nativeSampleRateHz) }

    val compactStatusLabel: String
        get() = "$activeOutputTypeLabel • Up to $maxSampleRateKHzLabel • $bitDepthsSummary"
}

/**
 * Inspects internal phone audio DAC hardware and connected external wired/USB/Bluetooth DACs
 * using Android's AudioManager, AudioDeviceInfo, and API 34+ AudioMixerAttributes.
 */
object DacCapabilityInspector {
    private const val TAG = "DacCapabilityInspector"

    fun inspect(context: Context): DacCapabilityInfo {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return DacCapabilityInfo()

        val propSampleRate = audioManager.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)
            ?.toIntOrNull()?.takeIf { it > 0 } ?: 48000
        val propFrames = audioManager.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)
            ?.toIntOrNull()?.takeIf { it > 0 } ?: 256

        val rawDevices = try {
            audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.toList().orEmpty()
        } catch (t: Throwable) {
            Log.w(TAG, "Failed querying output devices: ${t.message}")
            emptyList()
        }

        val reports = rawDevices.map { dev ->
            val encSet = LinkedHashSet<Int>()
            try {
                dev.encodings.forEach { encSet.add(it) }
            } catch (_: Throwable) {}

            var bitPerfectMixer = false
            val isUsbAudioEndpoint = dev.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                dev.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                dev.type == AudioDeviceInfo.TYPE_USB_ACCESSORY
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && isUsbAudioEndpoint) {
                try {
                    val mixers = audioManager.getSupportedMixerAttributes(dev)
                    for (mixer in mixers) {
                        encSet.add(mixer.format.encoding)
                        if (mixer.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT) {
                            bitPerfectMixer = true
                        }
                    }
                } catch (_: Throwable) {}
            }

            // Standard PCM 16-bit is baseline supported across Android output endpoints
            if (encSet.isEmpty()) {
                encSet.add(AudioFormat.ENCODING_PCM_16BIT)
            }

            val rates = try {
                dev.sampleRates.filter { it > 0 }.sorted().distinct()
            } catch (_: Throwable) {
                emptyList()
            }

            val type = dev.type
            val isInternal = type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER ||
                type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE ||
                type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                type == AudioDeviceInfo.TYPE_LINE_ANALOG
            val isWiredOrUsb = type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                type == AudioDeviceInfo.TYPE_USB_ACCESSORY ||
                type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                type == AudioDeviceInfo.TYPE_LINE_ANALOG ||
                type == AudioDeviceInfo.TYPE_LINE_DIGITAL

            val rawName = try {
                dev.productName?.toString()?.trim().orEmpty()
            } catch (_: Throwable) {
                ""
            }

            DacDeviceReport(
                id = dev.id,
                name = rawName.ifBlank { defaultNameForType(type) },
                typeLabel = labelForDeviceType(type),
                isInternalPhoneDac = isInternal,
                isWiredOrUsb = isWiredOrUsb,
                encodings = encSet,
                sampleRates = if (rates.isNotEmpty()) rates else listOf(propSampleRate),
                supportsBitPerfectMixer = bitPerfectMixer
            )
        }

        return buildSummary(reports, propSampleRate, propFrames)
    }

    /**
     * Pure deterministic aggregation from raw device reports (directly unit-testable).
     */
    fun buildSummary(
        reports: List<DacDeviceReport>,
        nativeSampleRateHz: Int = 48000,
        nativeFramesPerBuffer: Int = 256
    ): DacCapabilityInfo {
        if (reports.isEmpty()) {
            return DacCapabilityInfo(
                nativeSampleRateHz = nativeSampleRateHz,
                nativeFramesPerBuffer = nativeFramesPerBuffer,
                supportedSampleRates = listOf(nativeSampleRateHz)
            )
        }

        // Priority for active playback output DAC:
        // 1. USB DAC -> 2. Wired Analog/Jack DAC -> 3. Bluetooth -> 4. Internal Speaker/Earpiece -> 5. Any
        val activeDevice = reports.firstOrNull { it.typeLabel == "USB DAC" }
            ?: reports.firstOrNull { it.typeLabel == "WIRED JACK" || it.typeLabel == "LINE DAC" }
            ?: reports.firstOrNull { it.typeLabel == "BLUETOOTH" }
            ?: reports.firstOrNull { it.typeLabel == "INTERNAL DAC" }
            ?: reports.first()

        // Specifically read the phone's internal DAC capabilities (wired analog codec + internal speaker)
        val internalDevices = reports.filter { it.isInternalPhoneDac }
        val internalMergedEncodings = LinkedHashSet<Int>()
        internalDevices.forEach { internalMergedEncodings.addAll(it.encodings) }
        if (internalMergedEncodings.isEmpty()) {
            internalMergedEncodings.add(AudioFormat.ENCODING_PCM_16BIT)
        }

        val internalDacPrimary = internalDevices.firstOrNull { it.typeLabel == "WIRED JACK" || it.typeLabel == "LINE DAC" }
            ?: internalDevices.firstOrNull { it.typeLabel == "INTERNAL DAC" }
            ?: internalDevices.firstOrNull()

        // Evaluate encodings across the active DAC route (plus internal codec when using built-in audio)
        val activeEncodings = LinkedHashSet<Int>()
        activeEncodings.addAll(activeDevice.encodings)
        if (activeDevice.isInternalPhoneDac) {
            activeEncodings.addAll(internalMergedEncodings)
        }
        if (activeEncodings.isEmpty()) {
            activeEncodings.add(AudioFormat.ENCODING_PCM_16BIT)
        }

        val mergedRates = buildList {
            addAll(activeDevice.sampleRates)
            add(nativeSampleRateHz)
        }.filter { it > 0 }.distinct().sorted()

        val supports16Bit = activeEncodings.contains(AudioFormat.ENCODING_PCM_16BIT)
        val supports24Bit = activeEncodings.contains(AudioFormat.ENCODING_PCM_24BIT_PACKED)
        val supports32Int = activeEncodings.contains(AudioFormat.ENCODING_PCM_32BIT)
        val supports32Float = activeEncodings.contains(AudioFormat.ENCODING_PCM_FLOAT)
        val supportsBitPerfectUsb = reports.any { it.supportsBitPerfectMixer }

        val internalName = internalDacPrimary?.name ?: "Phone Internal DAC"

        return DacCapabilityInfo(
            internalDacName = internalName,
            activeOutputName = activeDevice.name,
            activeOutputTypeLabel = activeDevice.typeLabel,
            activeDeviceId = activeDevice.id,
            nativeSampleRateHz = nativeSampleRateHz,
            nativeFramesPerBuffer = nativeFramesPerBuffer,
            supportedEncodings = activeEncodings,
            internalSupportedEncodings = internalMergedEncodings,
            supportedSampleRates = mergedRates,
            supports16Bit = supports16Bit,
            supports24BitNative = supports24Bit,
            supports32BitIntNative = supports32Int,
            supports32BitFloatNative = supports32Float,
            supportsBitPerfectUsbMixer = supportsBitPerfectUsb,
            detectedDevices = reports
        )
    }

    fun registerDeviceCallback(
        context: Context,
        onDevicesChanged: (DacCapabilityInfo) -> Unit
    ): AudioDeviceCallback? {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return null
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                onDevicesChanged(inspect(context))
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                onDevicesChanged(inspect(context))
            }
        }
        return try {
            audioManager.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper()))
            callback
        } catch (t: Throwable) {
            Log.w(TAG, "Failed registering AudioDeviceCallback: ${t.message}")
            null
        }
    }

    fun unregisterDeviceCallback(context: Context, callback: AudioDeviceCallback?) {
        if (callback == null) return
        try {
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            audioManager.unregisterAudioDeviceCallback(callback)
        } catch (_: Throwable) {}
    }

    private fun labelForDeviceType(type: Int): String = when (type) {
        AudioDeviceInfo.TYPE_USB_DEVICE,
        AudioDeviceInfo.TYPE_USB_HEADSET,
        AudioDeviceInfo.TYPE_USB_ACCESSORY -> "USB DAC"
        AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "WIRED JACK"
        AudioDeviceInfo.TYPE_LINE_ANALOG,
        AudioDeviceInfo.TYPE_LINE_DIGITAL -> "LINE DAC"
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        AudioDeviceInfo.TYPE_BLE_HEADSET,
        AudioDeviceInfo.TYPE_BLE_SPEAKER,
        AudioDeviceInfo.TYPE_HEARING_AID -> "BLUETOOTH"
        AudioDeviceInfo.TYPE_HDMI,
        AudioDeviceInfo.TYPE_HDMI_ARC -> "HDMI AUDIO"
        else -> "INTERNAL DAC"
    }

    private fun defaultNameForType(type: Int): String = when (type) {
        AudioDeviceInfo.TYPE_USB_DEVICE,
        AudioDeviceInfo.TYPE_USB_HEADSET -> "External USB-C DAC"
        AudioDeviceInfo.TYPE_USB_ACCESSORY -> "USB Audio Dock"
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        AudioDeviceInfo.TYPE_WIRED_HEADSET -> "3.5mm Phone Analog DAC"
        AudioDeviceInfo.TYPE_LINE_ANALOG -> "Line-Out Analog DAC"
        AudioDeviceInfo.TYPE_LINE_DIGITAL -> "S/PDIF Digital Out"
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        AudioDeviceInfo.TYPE_BLE_HEADSET -> "Bluetooth Wireless Audio"
        AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "Phone Earpiece Codec"
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Phone Internal Codec"
        else -> "Android System Audio DAC"
    }
}
