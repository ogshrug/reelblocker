package com.reelblocker.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Lime = Color(0xFFC8F169)
val LimeDark = Color(0xFF4F6B00)

private val Dark = darkColorScheme(
    primary = Lime,
    onPrimary = Color(0xFF101418),
    primaryContainer = Color(0xFF2B3A0C),
    onPrimaryContainer = Lime,
    background = Color(0xFF0B0F14),
    surface = Color(0xFF0B0F14),
    surfaceVariant = Color(0xFF1A2129),
    surfaceContainer = Color(0xFF141A21),
    onSurfaceVariant = Color(0xFFA7B0BA),
    error = Color(0xFFFF7A7A),
)

private val Light = lightColorScheme(
    primary = LimeDark,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE3F7B9),
    onPrimaryContainer = Color(0xFF1C2700),
    background = Color(0xFFF7F8F4),
    surface = Color(0xFFF7F8F4),
    surfaceVariant = Color(0xFFE6E9E0),
    surfaceContainer = Color(0xFFEFF1EA),
    onSurfaceVariant = Color(0xFF51574B),
)

@Composable
fun ReelTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
}
