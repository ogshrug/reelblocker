package com.reelblocker.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.reelblocker.R

/** "ReelBlocker Quiet": near-black, one lime accent, Inter, no decoration. */
object Quiet {
    val Bg = Color(0xFF0B0C0E)
    val Surface = Color(0xFF141518)
    val Line = Color(0xFF22242A)
    val Text = Color(0xFFF2F2F3)
    val Muted = Color(0xFF8A8D94)
    val Faint = Color(0xFF5A5D64)
    val Lime = Color(0xFFC8F169)
    val Danger = Color(0xFFFF7A6B)
}

val Inter = FontFamily(
    Font(R.font.inter_light, FontWeight.Light),
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_bold, FontWeight.Bold),
)

private val colors = darkColorScheme(
    primary = Quiet.Lime,
    onPrimary = Quiet.Bg,
    primaryContainer = Color(0xFF1C2410),
    onPrimaryContainer = Quiet.Lime,
    secondary = Quiet.Text,
    onSecondary = Quiet.Bg,
    secondaryContainer = Quiet.Line,
    onSecondaryContainer = Quiet.Text,
    background = Quiet.Bg,
    onBackground = Quiet.Text,
    surface = Quiet.Bg,
    onSurface = Quiet.Text,
    surfaceVariant = Quiet.Line,
    onSurfaceVariant = Quiet.Muted,
    surfaceContainer = Quiet.Surface,
    surfaceContainerLow = Quiet.Surface,
    surfaceContainerHigh = Quiet.Surface,
    surfaceContainerHighest = Quiet.Line,
    outline = Quiet.Line,
    outlineVariant = Quiet.Line,
    error = Quiet.Danger,
    onError = Quiet.Bg,
    errorContainer = Color(0xFF2A1512),
    onErrorContainer = Color(0xFFFFB4A8),
)

private fun TextStyle.inter() = copy(fontFamily = Inter)

private val base = Typography()
private val typography = Typography(
    displayLarge = base.displayLarge.inter().copy(fontWeight = FontWeight.Light),
    displayMedium = base.displayMedium.inter().copy(fontWeight = FontWeight.Light),
    displaySmall = base.displaySmall.inter(),
    headlineLarge = base.headlineLarge.inter().copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp),
    headlineMedium = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 28.sp, lineHeight = 34.sp, letterSpacing = (-0.5).sp),
    headlineSmall = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = (-0.3).sp),
    titleLarge = base.titleLarge.inter().copy(fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 22.sp),
    titleSmall = base.titleSmall.inter(),
    bodyLarge = TextStyle(fontFamily = Inter, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontFamily = Inter, fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontFamily = Inter, fontSize = 13.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 20.sp),
    labelMedium = base.labelMedium.inter(),
    labelSmall = base.labelSmall.inter(),
)

private val shapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
)

@Composable
fun ReelTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colors, typography = typography, shapes = shapes, content = content)
}
