package com.example.model

import androidx.compose.ui.graphics.Color

/**
 * Customization settings for all Audio Nexus Home Screen Widgets.
 */
data class WidgetCustomizationConfig(
    val opacity: Float = 1.0f, // 0.2f (glass) to 1.0f (solid)
    val colorTheme: String = "SKIN", // SKIN, CYAN, GREEN, AMBER, OLED
    val showAlbumArt: Boolean = true,
    val showFormatBadge: Boolean = true,
    val showTimeDisplay: Boolean = true,
    val showAppButton: Boolean = true,
    val showVisualizer: Boolean = true
) {
    companion object {
        const val THEME_SKIN = "SKIN"
        const val THEME_CYAN = "CYAN"
        const val THEME_GREEN = "GREEN"
        const val THEME_AMBER = "AMBER"
        const val THEME_OLED = "OLED"

        val THEMES = listOf(THEME_SKIN, THEME_CYAN, THEME_GREEN, THEME_AMBER, THEME_OLED)
    }

    fun resolvePalette(activeSkin: SkinTheme): WidgetPalette = getEffectiveColors(activeSkin)

    fun getEffectiveColors(activeSkin: SkinTheme): WidgetPalette {
        return when (colorTheme) {
            THEME_CYAN -> WidgetPalette(
                windowBg = Color(0xFF0F172A),
                lcdBg = Color(0xFF020617),
                primaryText = Color(0xFF38BDF8),
                secondaryText = Color(0xFF94A3B8),
                timeColor = Color(0xFF00E5FF),
                accentColor = Color(0xFF00E5FF),
                buttonBg = Color(0xFF1E293B),
                buttonBorder = Color(0xFF38BDF8),
                buttonText = Color(0xFFFFFFFF),
                titleBarBg = Color(0xFF090D16),
                titleBarText = Color(0xFF38BDF8)
            )
            THEME_GREEN -> WidgetPalette(
                windowBg = Color(0xFF0D1B0F),
                lcdBg = Color(0xFF030A04),
                primaryText = Color(0xFF22C55E),
                secondaryText = Color(0xFF4ADE80),
                timeColor = Color(0xFF39FF14),
                accentColor = Color(0xFF39FF14),
                buttonBg = Color(0xFF142E18),
                buttonBorder = Color(0xFF22C55E),
                buttonText = Color(0xFFFFFFFF),
                titleBarBg = Color(0xFF060D07),
                titleBarText = Color(0xFF39FF14)
            )
            THEME_AMBER -> WidgetPalette(
                windowBg = Color(0xFF1C1305),
                lcdBg = Color(0xFF0B0701),
                primaryText = Color(0xFFF59E0B),
                secondaryText = Color(0xFFFBBF24),
                timeColor = Color(0xFFFFB703),
                accentColor = Color(0xFFFFB703),
                buttonBg = Color(0xFF2D1F08),
                buttonBorder = Color(0xFFF59E0B),
                buttonText = Color(0xFFFFFFFF),
                titleBarBg = Color(0xFF100B03),
                titleBarText = Color(0xFFFFB703)
            )
            THEME_OLED -> WidgetPalette(
                windowBg = Color(0xFF000000),
                lcdBg = Color(0xFF000000),
                primaryText = Color(0xFFFFFFFF),
                secondaryText = Color(0xFFA1A1AA),
                timeColor = Color(0xFFFFFFFF),
                accentColor = Color(0xFFE4E4E7),
                buttonBg = Color(0xFF18181B),
                buttonBorder = Color(0xFF52525B),
                buttonText = Color(0xFFFFFFFF),
                titleBarBg = Color(0xFF09090B),
                titleBarText = Color(0xFFE4E4E7)
            )
            else -> WidgetPalette(
                windowBg = activeSkin.windowBg,
                lcdBg = activeSkin.lcdBg,
                primaryText = activeSkin.lcdTextPrimary,
                secondaryText = activeSkin.lcdTextSecondary,
                timeColor = activeSkin.lcdTimeColor,
                accentColor = activeSkin.accentColor,
                buttonBg = activeSkin.buttonBg,
                buttonBorder = activeSkin.buttonBorder,
                buttonText = activeSkin.buttonText,
                titleBarBg = activeSkin.titleBarBg,
                titleBarText = activeSkin.titleBarText
            )
        }
    }
}

data class WidgetPalette(
    val windowBg: Color,
    val lcdBg: Color,
    val primaryText: Color,
    val secondaryText: Color,
    val timeColor: Color,
    val accentColor: Color,
    val buttonBg: Color,
    val buttonBorder: Color = accentColor.copy(alpha = 0.6f),
    val buttonText: Color = Color(0xFFFFFFFF),
    val titleBarBg: Color = windowBg,
    val titleBarText: Color = accentColor
) {
    val lcdTextPrimary: Color get() = primaryText
    val lcdTextSecondary: Color get() = secondaryText
    val lcdTimeColor: Color get() = timeColor
}
