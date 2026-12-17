package com.smartvideodub.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape

/**
 * Palette: a dubbing desk. Periwinkle always means the ORIGINAL audio, mint always means the DUB;
 * amber and coral mean "this line is being squeezed to fit".
 */
object Pal {
    val Ink = Color(0xFF0F1626)
    val Panel = Color(0xFF17213A)
    val PanelHigh = Color(0xFF212D4F)
    val Lane = Color(0xFF0B111F)
    val Line = Color(0xFF2B3861)
    val Text = Color(0xFFE8ECF8)
    val Muted = Color(0xFF9AA6C7)
    val Original = Color(0xFF8C9EFF)
    val Dub = Color(0xFF3DDCB6)
    val Warn = Color(0xFFFFB020)
    val Alert = Color(0xFFFF6B5E)
    val Sky = Color(0xFF7CC4FF)
}

private val Scheme = darkColorScheme(
    primary = Pal.Dub, onPrimary = Pal.Ink,
    primaryContainer = Color(0xFF12403A), onPrimaryContainer = Color(0xFFB8F5E6),
    secondary = Pal.Original, onSecondary = Pal.Ink,
    secondaryContainer = Color(0xFF2A3363), onSecondaryContainer = Color(0xFFDDE2FF),
    tertiary = Pal.Warn, onTertiary = Pal.Ink,
    error = Pal.Alert, onError = Pal.Ink,
    background = Pal.Ink, onBackground = Pal.Text,
    surface = Pal.Panel, onSurface = Pal.Text,
    surfaceVariant = Pal.PanelHigh, onSurfaceVariant = Pal.Muted,
    outline = Pal.Line, outlineVariant = Pal.Line,
)

private val Type = Typography(
    headlineMedium = TextStyle(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp),
    titleLarge = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 17.sp),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 14.sp, fontFamily = FontFamily.Monospace),
)

private val Shape = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
)

@Composable
fun SmartDubTheme(content: @Composable () -> Unit) {
    // A video desk reads best dark in every system mode.
    MaterialTheme(colorScheme = Scheme, typography = Type, shapes = Shape, content = content)
}
