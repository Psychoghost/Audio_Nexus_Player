package com.example.model

import androidx.compose.ui.graphics.Color

enum class VisualizerType {
    SPECTRUM_BARS,
    OSCILLOSCOPE,
    FIRE_PEAKS
}

data class SkinTheme(
    val id: String,
    val name: String,
    val description: String,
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
    val visualizerColorPeak: Color,
    val backgroundArtUrl: String? = null,
    val visColorsHex: List<String>? = null
) {
    fun getVisColors(): List<Color>? {
        return visColorsHex?.mapNotNull { hex ->
            try {
                Color(android.graphics.Color.parseColor(hex))
            } catch (_: Exception) {
                null
            }
        }
    }
}

/**
 * Ensures high-contrast UI buttons that strictly follow the theme's color palette:
 * - If the background is light, UI buttons turn into a darker shade of the theme's color.
 * - If the background is dark, UI buttons turn into a lighter/elevated shade of the theme's color.
 * - Button text, borders, and icons preserve the theme's authentic hues (e.g. mint teal, cyan,
 *   warm amber cream, terminal green, lavender, silver) with guaranteed readability/contrast,
 *   avoiding generic pure white or generic accent colors.
 */
fun SkinTheme.withAdaptiveButtons(): SkinTheme {
    val bgLum = colorLuminance(windowBg)
    val btnLum = colorLuminance(buttonBg)
    val lumDiff = kotlin.math.abs(btnLum - bgLum)

    // Base color to derive button hue from: prefer buttonBg, or windowBg if buttonBg has no distinct color
    val baseThemeColor = if (buttonBg.alpha > 0.05f && (buttonBg.red > 0.05f || buttonBg.green > 0.05f || buttonBg.blue > 0.05f)) {
        buttonBg
    } else {
        windowBg
    }

    val (adaptiveBg, adaptiveBorder, adaptiveText) = if (bgLum > 0.45f) {
        // Light background -> UI buttons turn into a darker shade of the theme's color
        val darkBg = if (btnLum > 0.30f || lumDiff < 0.22f) {
            darkenThemeColor(baseThemeColor, targetLum = 0.18f)
        } else {
            buttonBg
        }

        // Border follows the theme's border or accent, darkened for contrast against light window
        val borderCandidate = if (buttonBorder != windowBg && buttonBorder != darkBg) buttonBorder else accentColor
        val darkBorder = if (colorLuminance(borderCandidate) > 0.38f) {
            darkenThemeColor(borderCandidate, targetLum = 0.28f)
        } else {
            borderCandidate
        }

        // Text follows the theme's authentic button/display color (mint, cyan, amber, gold, lavender, etc.)
        val adaptedText = pickThemeTextColor(
            background = darkBg,
            candidates = listOf(buttonText, titleBarText, lcdTextPrimary, accentColor),
            targetLum = 0.85f
        )
        Triple(darkBg, darkBorder, adaptedText)
    } else {
        // Dark background -> UI buttons turn into a lighter/elevated shade of the theme's color
        val lightBg = if (btnLum < 0.20f || lumDiff < 0.12f) {
            lightenThemeColor(baseThemeColor, targetLum = 0.30f)
        } else {
            buttonBg
        }

        // Border follows the theme's border or accent, elevated if needed
        val borderCandidate = if (buttonBorder != windowBg && buttonBorder != lightBg) buttonBorder else accentColor
        val lightBorder = if (colorLuminance(borderCandidate) < 0.22f) {
            lightenThemeColor(borderCandidate, targetLum = 0.45f)
        } else {
            borderCandidate
        }

        val adaptedText = pickThemeTextColor(
            background = lightBg,
            candidates = listOf(buttonText, titleBarText, lcdTextPrimary, accentColor),
            targetLum = 0.88f
        )
        Triple(lightBg, lightBorder, adaptedText)
    }

    return copy(
        buttonBg = adaptiveBg,
        buttonBorder = adaptiveBorder,
        buttonText = adaptiveText
    )
}

private fun colorLuminance(c: Color): Float =
    0.299f * c.red + 0.587f * c.green + 0.114f * c.blue

private fun colorContrastRatio(c1: Color, c2: Color): Float {
    val l1 = colorLuminance(c1)
    val l2 = colorLuminance(c2)
    return (maxOf(l1, l2) + 0.05f) / (minOf(l1, l2) + 0.05f)
}

private fun darkenThemeColor(c: Color, targetLum: Float): Color {
    val currentLum = colorLuminance(c)
    if (currentLum <= 0.01f) {
        return Color(0xFF181B22)
    }
    val factor = (targetLum / currentLum).coerceIn(0.10f, 0.90f)
    return Color(
        red = (c.red * factor).coerceIn(0f, 1f),
        green = (c.green * factor).coerceIn(0f, 1f),
        blue = (c.blue * factor).coerceIn(0f, 1f),
        alpha = 1f
    )
}

private fun lightenThemeColor(c: Color, targetLum: Float): Color {
    val currentLum = colorLuminance(c)
    if (currentLum <= 0.01f) {
        return Color(0xFF333842)
    }
    val factor = (targetLum / currentLum).coerceIn(1.10f, 4.0f)
    val r = (c.red * factor).coerceIn(0f, 1f)
    val g = (c.green * factor).coerceIn(0f, 1f)
    val b = (c.blue * factor).coerceIn(0f, 1f)
    val newLum = 0.299f * r + 0.587f * g + 0.114f * b
    if (newLum < targetLum * 0.85f) {
        val blendFactor = ((targetLum - newLum) / 0.7f).coerceIn(0f, 0.6f)
        return Color(
            red = (r * (1f - blendFactor) + blendFactor * 0.8f).coerceIn(0f, 1f),
            green = (g * (1f - blendFactor) + blendFactor * 0.8f).coerceIn(0f, 1f),
            blue = (b * (1f - blendFactor) + blendFactor * 0.8f).coerceIn(0f, 1f),
            alpha = 1f
        )
    }
    return Color(r, g, b, 1f)
}

private fun pickThemeTextColor(background: Color, candidates: List<Color>, targetLum: Float): Color {
    val primaryCandidate = candidates.firstOrNull()
    if (primaryCandidate != null && colorContrastRatio(primaryCandidate, background) >= 3.0f) {
        return primaryCandidate
    }

    for (candidate in candidates) {
        if (colorContrastRatio(candidate, background) >= 3.2f) {
            return candidate
        }
    }

    val baseToAdjust = candidates.maxByOrNull {
        val maxChannel = maxOf(it.red, it.green, it.blue)
        val minChannel = minOf(it.red, it.green, it.blue)
        maxChannel - minChannel
    } ?: candidates.firstOrNull() ?: Color(0xFFE2E8F0)

    val currentLum = colorLuminance(baseToAdjust)
    return if (colorLuminance(background) < 0.45f) {
        if (currentLum <= 0.01f) {
            Color(0xFFE2E8F0)
        } else {
            val factor = (targetLum / currentLum).coerceIn(1.1f, 5.0f)
            val r = (baseToAdjust.red * factor).coerceIn(0f, 1f)
            val g = (baseToAdjust.green * factor).coerceIn(0f, 1f)
            val b = (baseToAdjust.blue * factor).coerceIn(0f, 1f)
            Color(r, g, b, 1f)
        }
    } else {
        darkenThemeColor(baseToAdjust, targetLum = 0.15f)
    }
}

data class DownloadableSkin(
    val id: String,
    val name: String,
    val category: String,
    val author: String,
    val downloads: String,
    val rating: Float,
    val fileSizeKb: Int,
    val description: String,
    val theme: SkinTheme
)

object SkinRegistry {
    val AudioNexusClassic = SkinTheme(
        id = "audio_nexus_classic",
        name = "Classic",
        description = "The timeless charcoal metallic chassis with green LED and amber peak indicators.",
        windowBg = Color(0xFF24262E),
        titleBarBg = Color(0xFF1B1D24),
        titleBarText = Color(0xFF00FF66),
        lcdBg = Color(0xFF060907),
        lcdTextPrimary = Color(0xFF00FF66),
        lcdTextSecondary = Color(0xFF4EEB88),
        lcdTimeColor = Color(0xFF39FF14),
        buttonBg = Color(0xFF383C48),
        buttonBorder = Color(0xFF545A6B),
        buttonText = Color(0xFFE2E8F0),
        accentColor = Color(0xFFFFB800),
        sliderThumbColor = Color(0xFFD4AF37),
        sliderTrackColor = Color(0xFF15181F),
        visualizerColorStart = Color(0xFF00FF66),
        visualizerColorPeak = Color(0xFFFF3B30)
    )

    val NexusSlate = SkinTheme(
        id = "nexus_slate",
        name = "Nexus Dark Slate",
        description = "Modern Audio Nexus desktop player theme with deep graphite metal and cyan accents.",
        windowBg = Color(0xFF1A1D24),
        titleBarBg = Color(0xFF121419),
        titleBarText = Color(0xFF38BDF8),
        lcdBg = Color(0xFF080C14),
        lcdTextPrimary = Color(0xFF38BDF8),
        lcdTextSecondary = Color(0xFF94A3B8),
        lcdTimeColor = Color(0xFF00E5FF),
        buttonBg = Color(0xFF282F3F),
        buttonBorder = Color(0xFF3B4459),
        buttonText = Color(0xFFF1F5F9),
        accentColor = Color(0xFF0284C7),
        sliderThumbColor = Color(0xFF38BDF8),
        sliderTrackColor = Color(0xFF0F172A),
        visualizerColorStart = Color(0xFF00E5FF),
        visualizerColorPeak = Color(0xFFF43F5E)
    )

    val BentoCobalt = SkinTheme(
        id = "bento_cobalt",
        name = "Bento Modern Cobalt",
        description = "Audio Nexus Modern Bento style with rich navy blue brushed aluminum and crisp white readout.",
        windowBg = Color(0xFF111E38),
        titleBarBg = Color(0xFF0A1324),
        titleBarText = Color(0xFF60A5FA),
        lcdBg = Color(0xFF060D1A),
        lcdTextPrimary = Color(0xFF93C5FD),
        lcdTextSecondary = Color(0xFF60A5FA),
        lcdTimeColor = Color(0xFFBFDBFE),
        buttonBg = Color(0xFF1E3A8A),
        buttonBorder = Color(0xFF3B82F6),
        buttonText = Color(0xFFFFFFFF),
        accentColor = Color(0xFF3B82F6),
        sliderThumbColor = Color(0xFF60A5FA),
        sliderTrackColor = Color(0xFF0A152B),
        visualizerColorStart = Color(0xFF38BDF8),
        visualizerColorPeak = Color(0xFFEC4899)
    )

    val XmmsTeal = SkinTheme(
        id = "xmms_teal",
        name = "XMMS Retro Teal",
        description = "Classic Unix XMMS player aesthetic with dark teal casing and lime phosphor glow.",
        windowBg = Color(0xFF0F2B2B),
        titleBarBg = Color(0xFF081C1C),
        titleBarText = Color(0xFF2DD4BF),
        lcdBg = Color(0xFF041212),
        lcdTextPrimary = Color(0xFF2DD4BF),
        lcdTextSecondary = Color(0xFF5EEAD4),
        lcdTimeColor = Color(0xFF14B8A6),
        buttonBg = Color(0xFF134E4A),
        buttonBorder = Color(0xFF2DD4BF),
        buttonText = Color(0xFFCCFBF1),
        accentColor = Color(0xFF14B8A6),
        sliderThumbColor = Color(0xFF2DD4BF),
        sliderTrackColor = Color(0xFF041717),
        visualizerColorStart = Color(0xFF2DD4BF),
        visualizerColorPeak = Color(0xFFFBBF24)
    )

    val CyberpunkNeon = SkinTheme(
        id = "cyberpunk_neon",
        name = "Cyberpunk 2099 Neon",
        description = "High contrast pitch-black stealth with glowing electric magenta and cyan laser audio.",
        windowBg = Color(0xFF0D0D12),
        titleBarBg = Color(0xFF050508),
        titleBarText = Color(0xFFFF007F),
        lcdBg = Color(0xFF020204),
        lcdTextPrimary = Color(0xFF00F0FF),
        lcdTextSecondary = Color(0xFFFF007F),
        lcdTimeColor = Color(0xFF00F0FF),
        buttonBg = Color(0xFF1F1B2C),
        buttonBorder = Color(0xFFFF007F),
        buttonText = Color(0xFF00F0FF),
        accentColor = Color(0xFFFF007F),
        sliderThumbColor = Color(0xFFFF007F),
        sliderTrackColor = Color(0xFF08060D),
        visualizerColorStart = Color(0xFF00F0FF),
        visualizerColorPeak = Color(0xFFFF007F)
    )

    val GoldenTube = SkinTheme(
        id = "golden_tube",
        name = "Audiophile Golden Tube",
        description = "Warm champagne gold brushed chassis with warm amber glow of triode vacuum tubes.",
        windowBg = Color(0xFF2B241A),
        titleBarBg = Color(0xFF1C1710),
        titleBarText = Color(0xFFFFBF00),
        lcdBg = Color(0xFF0F0B06),
        lcdTextPrimary = Color(0xFFFFBF00),
        lcdTextSecondary = Color(0xFFE5A100),
        lcdTimeColor = Color(0xFFFFD700),
        buttonBg = Color(0xFF453823),
        buttonBorder = Color(0xFF785E32),
        buttonText = Color(0xFFFFF3D6),
        accentColor = Color(0xFFFFBF00),
        sliderThumbColor = Color(0xFFFFD700),
        sliderTrackColor = Color(0xFF17120A),
        visualizerColorStart = Color(0xFFFFBF00),
        visualizerColorPeak = Color(0xFFFF5722)
    )

    // Online Downloadable Skins Catalog (Audio Nexus Skin Museum & Classic Archive)
    val downloadableCatalog: List<DownloadableSkin> = listOf(
        DownloadableSkin(
            id = "matrix_code",
            name = "Matrix Digital Rain",
            category = "Sci-Fi",
            author = "NeoKinetics",
            downloads = "124k",
            rating = 4.9f,
            fileSizeKb = 142,
            description = "Pitch black chassis with phosphor green glyph stream and bright radioactive VU meters.",
            theme = SkinTheme(
                id = "matrix_code",
                name = "Matrix Digital Rain",
                description = "Pitch black matrix falling code with phosphor green indicators.",
                windowBg = Color(0xFF041006),
                titleBarBg = Color(0xFF020A03),
                titleBarText = Color(0xFF00FF41),
                lcdBg = Color(0xFF010602),
                lcdTextPrimary = Color(0xFF00FF41),
                lcdTextSecondary = Color(0xFF55FF80),
                lcdTimeColor = Color(0xFF00FF41),
                buttonBg = Color(0xFF08260E),
                buttonBorder = Color(0xFF00FF41),
                buttonText = Color(0xFFD4FFDC),
                accentColor = Color(0xFF00FF41),
                sliderThumbColor = Color(0xFF00FF41),
                sliderTrackColor = Color(0xFF020D04),
                visualizerColorStart = Color(0xFF00FF41),
                visualizerColorPeak = Color(0xFFFFFFFF)
            )
        ),
        DownloadableSkin(
            id = "pioneer_silver",
            name = "Pioneer Vintage Hi-Fi 1978",
            category = "Hi-Fi Gear",
            author = "AudiophileJapan",
            downloads = "88k",
            rating = 4.8f,
            fileSizeKb = 210,
            description = "Brushed silver aluminum chassis, analog pilot indicator lamps, and cobalt blue VFD display.",
            theme = SkinTheme(
                id = "pioneer_silver",
                name = "Pioneer Vintage Hi-Fi 1978",
                description = "Brushed silver aluminum with cobalt blue vacuum fluorescent display.",
                windowBg = Color(0xFF333842),
                titleBarBg = Color(0xFF22262E),
                titleBarText = Color(0xFF67E8F9),
                lcdBg = Color(0xFF0A111C),
                lcdTextPrimary = Color(0xFF67E8F9),
                lcdTextSecondary = Color(0xFF38BDF8),
                lcdTimeColor = Color(0xFF00E5FF),
                buttonBg = Color(0xFF474E5D),
                buttonBorder = Color(0xFF94A3B8),
                buttonText = Color(0xFFF8FAFC),
                accentColor = Color(0xFF00E5FF),
                sliderThumbColor = Color(0xFFCBD5E1),
                sliderTrackColor = Color(0xFF1E242E),
                visualizerColorStart = Color(0xFF00E5FF),
                visualizerColorPeak = Color(0xFFE0F2FE)
            )
        ),
        DownloadableSkin(
            id = "sony_walkman",
            name = "Sony Walkman Pro WM-D6C",
            category = "Classic 90s",
            author = "CassetteHeads",
            downloads = "95k",
            rating = 4.9f,
            fileSizeKb = 175,
            description = "Dark anodized graphite metal with bright studio orange and gold silkscreen lettering.",
            theme = SkinTheme(
                id = "sony_walkman",
                name = "Sony Walkman Pro WM-D6C",
                description = "Classic portable cassette deck aesthetic with studio orange indicators.",
                windowBg = Color(0xFF212226),
                titleBarBg = Color(0xFF141517),
                titleBarText = Color(0xFFFB923C),
                lcdBg = Color(0xFF0B0C0E),
                lcdTextPrimary = Color(0xFFFB923C),
                lcdTextSecondary = Color(0xFFFDBA74),
                lcdTimeColor = Color(0xFFF97316),
                buttonBg = Color(0xFF32343A),
                buttonBorder = Color(0xFFF97316),
                buttonText = Color(0xFFFFEDD5),
                accentColor = Color(0xFFF97316),
                sliderThumbColor = Color(0xFFFB923C),
                sliderTrackColor = Color(0xFF131417),
                visualizerColorStart = Color(0xFFF97316),
                visualizerColorPeak = Color(0xFFEF4444)
            )
        ),
        DownloadableSkin(
            id = "macos9_platinum",
            name = "Mac OS 9 Platinum",
            category = "Retro OS",
            author = "CupertinoArchivist",
            downloads = "64k",
            rating = 4.7f,
            fileSizeKb = 190,
            description = "1999 Apple Platinum gray pinstripes with graphite LCD and classic Mac OS rainbow logo.",
            theme = SkinTheme(
                id = "macos9_platinum",
                name = "Mac OS 9 Platinum",
                description = "Classic 1999 Apple Platinum pinstripe skin with crisp monochrome accents.",
                windowBg = Color(0xFF383B40),
                titleBarBg = Color(0xFF27292D),
                titleBarText = Color(0xFFE2E8F0),
                lcdBg = Color(0xFF121417),
                lcdTextPrimary = Color(0xFFF1F5F9),
                lcdTextSecondary = Color(0xFF94A3B8),
                lcdTimeColor = Color(0xFF38BDF8),
                buttonBg = Color(0xFF4C5057),
                buttonBorder = Color(0xFF818894),
                buttonText = Color(0xFFFFFFFF),
                accentColor = Color(0xFF38BDF8),
                sliderThumbColor = Color(0xFF94A3B8),
                sliderTrackColor = Color(0xFF1E2125),
                visualizerColorStart = Color(0xFF38BDF8),
                visualizerColorPeak = Color(0xFFA855F7)
            )
        ),
        DownloadableSkin(
            id = "technics_dj",
            name = "Technics 1200 Direct Drive DJ",
            category = "Hi-Fi Gear",
            author = "VinylMaster",
            downloads = "76k",
            rating = 4.8f,
            fileSizeKb = 165,
            description = "Matte black turntable chassis, red strobe pitch indicators, and quartz lock blue.",
            theme = SkinTheme(
                id = "technics_dj",
                name = "Technics 1200 DJ",
                description = "Legendary direct drive turntable styling with quartz lock strobe lights.",
                windowBg = Color(0xFF1C1C20),
                titleBarBg = Color(0xFF0F0F12),
                titleBarText = Color(0xFFEF4444),
                lcdBg = Color(0xFF08080A),
                lcdTextPrimary = Color(0xFFEF4444),
                lcdTextSecondary = Color(0xFFF87171),
                lcdTimeColor = Color(0xFFEF4444),
                buttonBg = Color(0xFF2D2D33),
                buttonBorder = Color(0xFFEF4444),
                buttonText = Color(0xFFFEE2E2),
                accentColor = Color(0xFFEF4444),
                sliderThumbColor = Color(0xFFEF4444),
                sliderTrackColor = Color(0xFF0D0D10),
                visualizerColorStart = Color(0xFFEF4444),
                visualizerColorPeak = Color(0xFF3B82F6)
            )
        ),
        DownloadableSkin(
            id = "eva01_mecha",
            name = "Neon Evangelion Mecha",
            category = "Sci-Fi",
            author = "Tokyo3Audio",
            downloads = "112k",
            rating = 4.9f,
            fileSizeKb = 198,
            description = "Iconic Eva Unit-01 deep royal purple, neon radioactive green, and emergency orange.",
            theme = SkinTheme(
                id = "eva01_mecha",
                name = "Neon Evangelion Mecha",
                description = "Unit-01 royal purple chassis with radioactive green display.",
                windowBg = Color(0xFF231138),
                titleBarBg = Color(0xFF140722),
                titleBarText = Color(0xFF39FF14),
                lcdBg = Color(0xFF0C0316),
                lcdTextPrimary = Color(0xFF39FF14),
                lcdTextSecondary = Color(0xFFFF9500),
                lcdTimeColor = Color(0xFF39FF14),
                buttonBg = Color(0xFF3B1E5C),
                buttonBorder = Color(0xFF39FF14),
                buttonText = Color(0xFFF3E8FF),
                accentColor = Color(0xFFFF9500),
                sliderThumbColor = Color(0xFF39FF14),
                sliderTrackColor = Color(0xFF13091E),
                visualizerColorStart = Color(0xFF39FF14),
                visualizerColorPeak = Color(0xFFFF2A2A)
            )
        ),

        DownloadableSkin(
            id = "sony_minidisc",
            name = "Sony MiniDisc MZ-R90",
            category = "Hi-Fi Gear",
            author = "MDCommunity",
            downloads = "74k",
            rating = 4.8f,
            fileSizeKb = 162,
            description = "Precision magnesium alloy blue body, ATRAC DSP, and high-contrast sapphire blue backlighting.",
            theme = SkinTheme(
                id = "sony_minidisc",
                name = "Sony MiniDisc MZ-R90",
                description = "MiniDisc ATRAC recorder aesthetic with sapphire blue metallic finish.",
                windowBg = Color(0xFF132035),
                titleBarBg = Color(0xFF0C1424),
                titleBarText = Color(0xFF60A5FA),
                lcdBg = Color(0xFF060B14),
                lcdTextPrimary = Color(0xFF93C5FD),
                lcdTextSecondary = Color(0xFF60A5FA),
                lcdTimeColor = Color(0xFF38BDF8),
                buttonBg = Color(0xFF1E3250),
                buttonBorder = Color(0xFF60A5FA),
                buttonText = Color(0xFFEFF6FF),
                accentColor = Color(0xFF38BDF8),
                sliderThumbColor = Color(0xFF60A5FA),
                sliderTrackColor = Color(0xFF0C1626),
                visualizerColorStart = Color(0xFF38BDF8),
                visualizerColorPeak = Color(0xFFF472B6)
            )
        ),
        DownloadableSkin(
            id = "casio_gshock",
            name = "Casio G-Shock Tactical 1996",
            category = "Classic 90s",
            author = "ToughSolar",
            downloads = "91k",
            rating = 4.7f,
            fileSizeKb = 180,
            description = "Rugged matte black resin case with high-visibility illuminator teal electro-luminescence backlight.",
            theme = SkinTheme(
                id = "casio_gshock",
                name = "Casio G-Shock Tactical 1996",
                description = "Matte black tactical resin casing with teal EL backlight LCD.",
                windowBg = Color(0xFF18181B),
                titleBarBg = Color(0xFF09090B),
                titleBarText = Color(0xFF2DD4BF),
                lcdBg = Color(0xFF041A17),
                lcdTextPrimary = Color(0xFF2DD4BF),
                lcdTextSecondary = Color(0xFF5EEAD4),
                lcdTimeColor = Color(0xFF2DD4BF),
                buttonBg = Color(0xFF27272A),
                buttonBorder = Color(0xFF52525B),
                buttonText = Color(0xFFFAFAFA),
                accentColor = Color(0xFF2DD4BF),
                sliderThumbColor = Color(0xFF2DD4BF),
                sliderTrackColor = Color(0xFF09090B),
                visualizerColorStart = Color(0xFF2DD4BF),
                visualizerColorPeak = Color(0xFFF97316)
            )
        )
    )

    val allSkins: List<SkinTheme> = (listOf(
        AudioNexusClassic,
        NexusSlate,
        XmmsTeal,
        CyberpunkNeon,
        GoldenTube
    ) + downloadableCatalog.map { it.theme }).map { it.withAdaptiveButtons() }

    fun getSkinById(id: String): SkinTheme? {
        if (id.equals("audio_nexus_classic", ignoreCase = true)) {
            return AudioNexusClassic.withAdaptiveButtons()
        }
        val found = allSkins.firstOrNull { it.id.equals(id, ignoreCase = true) }
            ?: downloadableCatalog.firstOrNull { it.id.equals(id, ignoreCase = true) || it.theme.id.equals(id, ignoreCase = true) }?.theme
        return found?.withAdaptiveButtons()
    }
}
