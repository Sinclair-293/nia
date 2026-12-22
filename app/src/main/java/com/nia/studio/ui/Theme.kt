package com.nia.studio.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Cyber Deep Dark */
object Palette {
    val Background = Color(0xFF0D1117)
    val Surface = Color(0xFF161B22)
    val Raised = Color(0xFF21262D)
    val UserBubble = Color(0xFF1F6FEB)
    val Code = Color(0xFF010409)
    val Border = Color(0xFF30363D)
    val Text = Color(0xFFE6EDF3)
    val Muted = Color(0xFF8B949E)
    val Blue = Color(0xFF58A6FF)
    val Selected = Color(0xFF14305A)
    val Error = Color(0xFFF85149)

    val Keyword = Color(0xFFFF7B72)
    val StringLiteral = Color(0xFFA5D6FF)
    val Number = Color(0xFF79C0FF)
    val Comment = Color(0xFF8B949E)
    val Function = Color(0xFFD2A8FF)
}

private val colors = darkColorScheme(
    primary = Palette.UserBubble,
    onPrimary = Color.White,
    primaryContainer = Palette.Selected,
    onPrimaryContainer = Palette.Text,
    secondary = Palette.Blue,
    onSecondary = Palette.Background,
    secondaryContainer = Palette.Selected,
    onSecondaryContainer = Palette.Text,
    background = Palette.Background,
    onBackground = Palette.Text,
    surface = Palette.Background,
    onSurface = Palette.Text,
    surfaceVariant = Palette.Raised,
    onSurfaceVariant = Palette.Muted,
    surfaceContainerLowest = Palette.Background,
    surfaceContainerLow = Palette.Surface,
    surfaceContainer = Palette.Surface,
    surfaceContainerHigh = Palette.Surface,
    surfaceContainerHighest = Palette.Raised,
    outline = Palette.Border,
    outlineVariant = Palette.Border,
    error = Palette.Error,
    onError = Color.White,
)

@Composable
fun NiaTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = colors, content = content)
