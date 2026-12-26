package com.audioextractor.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Light = lightColorScheme(
    primary = Color(0xFF0B5F66),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCDE9EA),
    onPrimaryContainer = Color(0xFF05363A),
    secondaryContainer = Color(0xFFFFDDB8),
    onSecondaryContainer = Color(0xFF4A2A00),
    background = Color(0xFFF5F8F8),
    onBackground = Color(0xFF141D1E),
    surface = Color(0xFFF5F8F8),
    onSurface = Color(0xFF141D1E),
    onSurfaceVariant = Color(0xFF4C5B5D),
    surfaceContainerLow = Color.White,
    surfaceContainer = Color.White,
    surfaceContainerHigh = Color.White,
    surfaceContainerHighest = Color(0xFFDDE6E6),
    outline = Color(0xFF6F7F81),
    outlineVariant = Color(0xFFCAD5D6),
    error = Color(0xFFB3261E),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF82D3D9),
    onPrimary = Color(0xFF00363A),
    primaryContainer = Color(0xFF164A4F),
    onPrimaryContainer = Color(0xFFCDE9EA),
    secondaryContainer = Color(0xFF5E3B0C),
    onSecondaryContainer = Color(0xFFFFDDB8),
    background = Color(0xFF0E1516),
    onBackground = Color(0xFFDEE4E4),
    surface = Color(0xFF0E1516),
    onSurface = Color(0xFFDEE4E4),
    onSurfaceVariant = Color(0xFFA9B8BA),
    surfaceContainerLow = Color(0xFF182122),
    surfaceContainer = Color(0xFF182122),
    surfaceContainerHigh = Color(0xFF202B2C),
    surfaceContainerHighest = Color(0xFF2E3B3C),
    outline = Color(0xFF879698),
    outlineVariant = Color(0xFF374547),
    error = Color(0xFFFFB4AB),
)

@Composable
fun AudioExtractorTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
}
