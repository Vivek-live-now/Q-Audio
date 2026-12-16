package com.qaudio.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object QAudioColors {
    val SurfaceGraphite = Color(0xFF0F1216)
    val SurfaceContainer = Color(0xFF1A1F26)
    val SurfaceContainerHigh = Color(0xFF232933)
    val ViewportBlack = Color(0xFF090B0E)

    val LabCyan = Color(0xFF4DD0E1)
    val LabTeal = Color(0xFF26A69A)
    val StatusWarning = Color(0xFFFFB74D)
    val StatusDanger = Color(0xFFEF5350)

    val TextPrimary = Color(0xFFE6EDF3)
    val TextSecondary = Color(0xFF8B949E)
    val GridLine = Color(0xFF252C36)
}

private val QAudioDarkScheme = darkColorScheme(
    primary = QAudioColors.LabCyan,
    onPrimary = Color(0xFF00363D),
    primaryContainer = Color(0xFF004F58),
    onPrimaryContainer = Color(0xFF97F0FF),
    secondary = QAudioColors.LabTeal,
    onSecondary = Color(0xFF003731),
    background = QAudioColors.SurfaceGraphite,
    onBackground = QAudioColors.TextPrimary,
    surface = QAudioColors.SurfaceGraphite,
    onSurface = QAudioColors.TextPrimary,
    surfaceVariant = QAudioColors.SurfaceContainer,
    onSurfaceVariant = QAudioColors.TextSecondary,
    surfaceContainer = QAudioColors.SurfaceContainer,
    surfaceContainerHigh = QAudioColors.SurfaceContainerHigh,
    surfaceContainerLowest = QAudioColors.ViewportBlack,
    outline = QAudioColors.GridLine
)

val MonoReadoutStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontFeatureSettings = "tnum",
    fontWeight = FontWeight.SemiBold,
    fontSize = 15.sp
)

val LocalDynamicLabTheme = staticCompositionLocalOf { DynamicLabTheme() }

@Composable
fun QAudioTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = QAudioDarkScheme,
        typography = Typography(),
        content = content
    )
}
