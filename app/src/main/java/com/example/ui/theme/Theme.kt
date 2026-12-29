package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColorScheme = darkColorScheme(
    primary = NexusCyan,
    onPrimary = Color(0xFF03161C),
    primaryContainer = Color(0xFF004D59),
    onPrimaryContainer = Color(0xFFA6EEFF),
    secondary = NexusNeonGreen,
    onSecondary = Color(0xFF00390B),
    secondaryContainer = Color(0xFF005313),
    onSecondaryContainer = Color(0xFF86FF86),
    tertiary = NexusGold,
    background = NexusDarkBg,
    onBackground = NexusTextPrimary,
    surface = NexusDarkSurface,
    onSurface = NexusTextPrimary,
    surfaceVariant = NexusDarkSurfaceVariant,
    onSurfaceVariant = NexusTextSecondary
)

@Composable
fun MyApplicationTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = DarkColorScheme,
        typography = Typography,
        content = content
    )
}
