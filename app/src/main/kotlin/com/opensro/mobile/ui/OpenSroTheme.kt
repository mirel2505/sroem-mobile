package com.opensro.mobile.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object SroColors {
    val Background = Color(0xFF0B1118)
    val Surface = Color(0xFF121A23)
    val SurfaceVariant = Color(0xFF1A2531)
    val SurfaceHigh = Color(0xFF223040)
    val Outline = Color(0xFF2C3B4B)
    val GoldPrimary = Color(0xFFE0B65A)
    val GoldDim = Color(0xFF8F6F2E)
    val IceSecondary = Color(0xFF8FC1D6)
    val TextPrimary = Color(0xFFE9EFF3)
    val TextMuted = Color(0xFF8DA2B1)
    val Danger = Color(0xFFEF6B6B)
    val Success = Color(0xFF5FCB8A)
    val Hp = Color(0xFFE0525B)
    val Mp = Color(0xFF4F8DE8)
    val Scrim = Color(0x99000000)
}

private val OpenSroDarkColorScheme = darkColorScheme(
    primary = SroColors.GoldPrimary,
    onPrimary = Color(0xFF1B1405),
    primaryContainer = Color(0xFF3A2D10),
    onPrimaryContainer = SroColors.GoldPrimary,
    secondary = SroColors.IceSecondary,
    onSecondary = SroColors.Background,
    secondaryContainer = SroColors.SurfaceHigh,
    onSecondaryContainer = SroColors.TextPrimary,
    background = SroColors.Background,
    onBackground = SroColors.TextPrimary,
    surface = SroColors.Surface,
    onSurface = SroColors.TextPrimary,
    surfaceVariant = SroColors.SurfaceVariant,
    onSurfaceVariant = SroColors.TextMuted,
    surfaceContainer = SroColors.Surface,
    surfaceContainerHigh = SroColors.SurfaceVariant,
    surfaceContainerHighest = SroColors.SurfaceHigh,
    outline = SroColors.Outline,
    outlineVariant = SroColors.Outline,
    error = SroColors.Danger,
    onError = SroColors.Background,
)

private val OpenSroTypography = Typography(
    headlineSmall = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.1.sp),
    titleSmall = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.1.sp),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 21.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.4.sp),
    labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.4.sp),
)

@Composable
fun OpenSroTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = OpenSroDarkColorScheme,
        typography = OpenSroTypography,
        content = content,
    )
}
