package com.centralstoragehub.android.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object HubColors {
    val CanvasBg = Color(0xFFF4F6F9)
    val CardBg = Color(0xFFFFFFFF)
    val BorderSubtle = Color(0xFFE2E8F0)
    val Obsidian = Color(0xFF0F172A)
    val ObsidianElevated = Color(0xFF1E293B)
    val DarkCta = Color(0xFF111827)
    val Emerald = Color(0xFF10B981)
    val EmeraldSoft = Color(0xFFECFDF5)
    val EmeraldDark = Color(0xFF047857)
    val TextPrimary = Color(0xFF0F172A)
    val TextSecondary = Color(0xFF475569)
    val TextMuted = Color(0xFF64748B)
    val Danger = Color(0xFFDC2626)
    val DangerSoft = Color(0xFFFEF2F2)
    val Warning = Color(0xFFD97706)
    val WarningSoft = Color(0xFFFFFBEB)
    val InfoTint = Color(0xFFEFF6FF)
    val InfoAccent = Color(0xFF2563EB)
}

private val LightColorScheme = lightColorScheme(
    primary = HubColors.DarkCta,
    onPrimary = Color.White,
    secondary = HubColors.Emerald,
    onSecondary = Color.White,
    background = HubColors.CanvasBg,
    onBackground = HubColors.TextPrimary,
    surface = HubColors.CardBg,
    onSurface = HubColors.TextPrimary,
    surfaceVariant = Color(0xFFF1F5F9),
    onSurfaceVariant = HubColors.TextSecondary,
    outline = HubColors.BorderSubtle,
    error = HubColors.Danger,
    onError = Color.White
)

private val HubTypography = Typography(
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = (-0.2).sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 19.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp
    )
)

@Composable
fun CentralHubTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LightColorScheme,
        typography = HubTypography,
        content = content
    )
}
