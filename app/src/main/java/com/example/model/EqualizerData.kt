package com.example.model

data class EqualizerBand(
    val index: Int,
    val frequencyLabel: String,
    val centerFreqHz: Int,
    var gainDb: Float = 0.0f // -12.0 to +12.0 dB
)

data class EqualizerState(
    val isEnabled: Boolean = false,
    val preampDb: Float = 0.0f, // -12.0 to +12.0 dB
    val bands: List<Float> = listOf(2.5f, 2.0f, 0.5f, 0.0f, 0.0f, 0.5f, 1.0f, 2.0f, 3.0f, 3.5f),
    val bassBoostStrength: Int = 15, // 0 - 100
    val virtualizerStrength: Int = 20, // 0 - 100
    val activePreset: String = "Audiophile Reference"
) {
    companion object {
        val FREQUENCY_LABELS = listOf(
            "31 Hz", "62 Hz", "125 Hz", "250 Hz", "500 Hz",
            "1 kHz", "2 kHz", "4 kHz", "8 kHz", "16 kHz"
        )
        val CENTER_FREQUENCIES_HZ = listOf(
            31, 62, 125, 250, 500,
            1000, 2000, 4000, 8000, 16000
        )

        val PRESETS: Map<String, List<Float>> = mapOf(
            "Flat" to listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f),
            "Audiophile Reference" to listOf(2.5f, 2.0f, 0.5f, 0.0f, 0.0f, 0.5f, 1.0f, 2.0f, 3.0f, 3.5f),
            "Rock" to listOf(4.5f, 3.0f, -1.0f, -1.5f, 0.5f, 2.0f, 3.5f, 4.0f, 4.5f, 4.0f),
            "Jazz" to listOf(3.0f, 2.0f, 1.0f, 2.0f, -1.0f, -1.0f, 0.0f, 1.5f, 2.5f, 3.0f),
            "Classical" to listOf(4.0f, 3.0f, 2.5f, 1.5f, -1.0f, -1.0f, 0.0f, 2.0f, 3.0f, 3.5f),
            "Techno / Electronic" to listOf(5.0f, 4.0f, 2.0f, 0.0f, -2.0f, 0.0f, 2.0f, 3.5f, 4.0f, 4.5f),
            "Vocal Clarity" to listOf(-2.0f, -1.0f, 0.0f, 1.5f, 3.5f, 3.5f, 2.5f, 1.5f, 0.0f, -1.0f),
            "Bass Extreme" to listOf(9.0f, 7.5f, 5.5f, 3.0f, 1.0f, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f),
            "Audio Nexus Classic" to listOf(3.0f, 2.0f, 0.0f, -2.0f, -1.0f, 1.0f, 3.0f, 4.5f, 5.0f, 5.5f),
            "Acoustic Hi-Fi" to listOf(2.0f, 1.5f, 0.5f, 0.0f, 1.0f, 1.5f, 2.0f, 2.5f, 3.0f, 3.5f)
        )
    }
}
