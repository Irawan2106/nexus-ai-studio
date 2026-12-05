package com.nexus.studio.core.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Centralized NEXUS design tokens — single source of truth for the whole app.
 * Owned by :core:designsystem; features must not define their own colors/typography.
 */
object NexusColors {
    val Background = Color(0xFF080B12)
    val Surface = Color(0xFF101622)
    val SurfaceSecondary = Color(0xFF151D2B)
    val Elevated = Color(0xFF1B2535)
    val Primary = Color(0xFF22D3EE)      // cyan
    val Secondary = Color(0xFFA78BFA)    // violet
    val Success = Color(0xFF34D399)
    val Warning = Color(0xFFFBBF24)
    val Error = Color(0xFFFB7185)
    val TextPrimary = Color(0xFFF1F5F9)
    val TextSecondary = Color(0xFF94A3B8)
    val Border = Color(0xFF263449)
    val TerminalBg = Color(0xFF05070D)
}

private val NexusDark = darkColorScheme(
    primary = NexusColors.Primary,
    onPrimary = Color(0xFF04222A),
    primaryContainer = Color(0xFF123A44),
    onPrimaryContainer = Color(0xFFBFF3FA),
    secondary = NexusColors.Secondary,
    onSecondary = Color(0xFF1D1030),
    secondaryContainer = Color(0xFF2A1D4E),
    onSecondaryContainer = Color(0xFFDDD2FF),
    tertiary = NexusColors.Success,
    onTertiary = Color(0xFF04241A),
    background = NexusColors.Background,
    onBackground = NexusColors.TextPrimary,
    surface = NexusColors.Surface,
    onSurface = NexusColors.TextPrimary,
    surfaceVariant = NexusColors.SurfaceSecondary,
    onSurfaceVariant = NexusColors.TextSecondary,
    surfaceContainerLowest = NexusColors.Background,
    surfaceContainerLow = NexusColors.Surface,
    surfaceContainer = NexusColors.SurfaceSecondary,
    surfaceContainerHigh = NexusColors.Elevated,
    surfaceContainerHighest = Color(0xFF22304A),
    outline = NexusColors.Border,
    outlineVariant = Color(0xFF1B2637),
    error = NexusColors.Error,
    onError = Color(0xFF2B0A14),
)

private val NexusTypography = Typography(
    headlineSmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        letterSpacing = (-0.3).sp,
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        letterSpacing = (-0.2).sp,
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
    ),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 21.sp),
    bodyMedium = TextStyle(fontSize = 13.sp, lineHeight = 18.sp),
    bodySmall = TextStyle(fontSize = 11.sp, lineHeight = 15.sp),
    labelSmall = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 10.sp,
        letterSpacing = 0.6.sp,
    ),
)

@Composable
fun NexusTheme(content: @Composable () -> Unit) {
    // Always dark — developer command-center aesthetic.
    MaterialTheme(
        colorScheme = NexusDark,
        typography = NexusTypography,
        content = content,
    )
}
