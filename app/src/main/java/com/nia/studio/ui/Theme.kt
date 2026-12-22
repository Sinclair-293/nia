package com.nia.studio.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object Palette {
    val Background = Color(0xFF1E1E1E)
    val Sidebar = Color(0xFF252526)
    val Raised = Color(0xFF2D2D30)
    val Border = Color(0xFF3C3C3C)
    val Text = Color(0xFFD4D4D4)
    val Muted = Color(0xFF9D9D9D)
    val Blue = Color(0xFF4FC1FF)
    val UserBubble = Color(0xFF094771)
    val Error = Color(0xFFF48771)

    val Keyword = Color(0xFF569CD6)
    val StringLiteral = Color(0xFFCE9178)
    val Number = Color(0xFFB5CEA8)
    val Comment = Color(0xFF6A9955)
    val Function = Color(0xFFDCDCAA)
}

private val colors = darkColorScheme(
    primary = Palette.Blue,
    onPrimary = Color(0xFF00324A),
    primaryContainer = Palette.UserBubble,
    onPrimaryContainer = Color.White,
    secondary = Color(0xFF4EC9B0),
    onSecondary = Color(0xFF00382E),
    secondaryContainer = Palette.UserBubble,
    onSecondaryContainer = Color.White,
    background = Palette.Background,
    onBackground = Palette.Text,
    surface = Palette.Background,
    onSurface = Palette.Text,
    surfaceVariant = Palette.Raised,
    onSurfaceVariant = Palette.Muted,
    surfaceContainerLowest = Palette.Background,
    surfaceContainerLow = Palette.Sidebar,
    surfaceContainer = Palette.Sidebar,
    surfaceContainerHigh = Palette.Raised,
    surfaceContainerHighest = Palette.Border,
    outline = Color(0xFF6B6B6B),
    outlineVariant = Palette.Border,
    error = Palette.Error,
)

@Composable
fun NiaTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = colors, content = content)
