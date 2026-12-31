package com.kshitijai.echoflow.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object ObsidianColors {
    val Background = Color(0xFF0B0C10)
    val SurfaceCard = Color(0xFF14161D)
    val SurfaceElevated = Color(0xFF1C1F2A)
    val BorderSubtle = Color(0xFF272B38)
    val Amber = Color(0xFFF59E0B)
    val AmberDim = Color(0x33F59E0B)
    val Indigo = Color(0xFF6366F1)
    val IndigoDim = Color(0x336366F1)
    val Emerald = Color(0xFF10B981)
    val EmeraldDim = Color(0x2E10B981)
    val Rose = Color(0xFFF43F5E)
    val RoseDim = Color(0x2EF43F5E)
    val TextPrimary = Color(0xFFF3F4F6)
    val TextSecondary = Color(0xFF9CA3AF)
    val TextMuted = Color(0xFF6B7280)
}

private val ObsidianColorScheme = darkColorScheme(
    primary = ObsidianColors.Amber,
    onPrimary = Color(0xFF0B0C10),
    secondary = ObsidianColors.Indigo,
    onSecondary = Color.White,
    tertiary = ObsidianColors.Emerald,
    background = ObsidianColors.Background,
    onBackground = ObsidianColors.TextPrimary,
    surface = ObsidianColors.SurfaceCard,
    onSurface = ObsidianColors.TextPrimary,
    surfaceVariant = ObsidianColors.SurfaceElevated,
    onSurfaceVariant = ObsidianColors.TextSecondary,
    outline = ObsidianColors.BorderSubtle,
    error = ObsidianColors.Rose,
    onError = Color.White
)

private val EchoFlowTypography = Typography(
    headlineSmall = TextStyle(
        fontSize = 22.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.3).sp,
        color = ObsidianColors.TextPrimary
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        fontWeight = FontWeight.SemiBold,
        color = ObsidianColors.TextPrimary
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        color = ObsidianColors.TextPrimary
    ),
    bodySmall = TextStyle(
        fontSize = 12.sp,
        lineHeight = 17.sp,
        color = ObsidianColors.TextSecondary
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.4.sp
    )
)

@Composable
fun EchoFlowTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ObsidianColorScheme,
        typography = EchoFlowTypography,
        content = content
    )
}
