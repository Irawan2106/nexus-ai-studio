package com.nexus.studio.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// NEXUS dark palette: deep charcoal + neon cyan/violet
private val NexusDark = darkColorScheme(
    primary = Color(0xFF22D3EE),       // neon cyan
    onPrimary = Color(0xFF062A30),
    primaryContainer = Color(0xFF0E3A44),
    onPrimaryContainer = Color(0xFFCFEEFA),
    secondary = Color(0xFFA78BFA),     // violet
    onSecondary = Color(0xFF1E1033),
    secondaryContainer = Color(0xFF2A1B4A),
    onSecondaryContainer = Color(0xFFE4DEFF),
    tertiary = Color(0xFF34D399),
    background = Color(0xFF0B0E14),    // deep charcoal
    onBackground = Color(0xFFE6EAF2),
    surface = Color(0xFF12161F),
    onSurface = Color(0xFFE6EAF2),
    surfaceVariant = Color(0xFF1B2230),
    onSurfaceVariant = Color(0xFF9AA7BD),
    outline = Color(0xFF2A3448),
    error = Color(0xFFF87171),
)

private val NexusLight = lightColorScheme(
    primary = Color(0xFF0891B2),
    secondary = Color(0xFF7C3AED),
    background = Color(0xFFF6F8FC),
    surface = Color(0xFFFFFFFF),
)

@Composable
fun NexusTheme(content: @Composable () -> Unit) {
    // Always dark — developer dashboard aesthetic.
    MaterialTheme(colorScheme = NexusDark, content = content)
}
