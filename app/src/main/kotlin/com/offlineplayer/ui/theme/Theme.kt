package com.offlineplayer.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// AMOLED true-black palette for minimal OLED battery draw.
private val AmoledDarkScheme = darkColorScheme(
    primary = Color(0xFF80CBC4),
    onPrimary = Color(0xFF00201D),
    primaryContainer = Color(0xFF004F48),
    onPrimaryContainer = Color(0xFFB2DFDB),
    secondary = Color(0xFF90CAF9),
    onSecondary = Color(0xFF00253A),
    background = Color(0xFF000000),
    onBackground = Color(0xFFECEFF1),
    surface = Color(0xFF0A0A0A),
    onSurface = Color(0xFFECEFF1),
    surfaceVariant = Color(0xFF16181A),
    onSurfaceVariant = Color(0xFFB0BEC5),
    error = Color(0xFFEF9A9A),
)

@Composable
fun OfflinePlayerTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AmoledDarkScheme,
        content = content,
    )
}
