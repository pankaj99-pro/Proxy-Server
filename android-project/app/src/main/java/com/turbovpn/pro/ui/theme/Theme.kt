package com.turbovpn.pro.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object TurboColors {
    val DeepObsidian = Color(0xFF0A111A)
    val MidnightSurface = Color(0xFF101925)
    val CardSurface = Color(0xFF131F2C)
    val CardBorder = Color(0xFF233447)
    val EmeraldActive = Color(0xFF2FE59B)
    val CyanGlow = Color(0xFF2CC8F2)
    val TextPrimary = Color(0xFFF1F5F9)
    val TextSecondary = Color(0xFF8FA3B8)
    val TextMuted = Color(0xFF64788E)
    val AmberWarn = Color(0xFFF59E0B)
    val CrimsonAlert = Color(0xFFEF4444)
}

private val DarkScheme = darkColorScheme(
    primary = TurboColors.CyanGlow,
    secondary = TurboColors.EmeraldActive,
    background = TurboColors.DeepObsidian,
    surface = TurboColors.MidnightSurface,
    surfaceVariant = TurboColors.CardSurface,
    onPrimary = TurboColors.DeepObsidian,
    onBackground = TurboColors.TextPrimary,
    onSurface = TurboColors.TextPrimary,
    outline = TurboColors.CardBorder
)

private val AppTypography = Typography(
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 18.sp,
        letterSpacing = 0.5.sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        fontFeatureSettings = "tnum"
    )
)

@Composable
fun TurboVpnTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkScheme,
        typography = AppTypography,
        content = content
    )
}
