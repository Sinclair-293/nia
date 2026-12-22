package com.nia.studio.ui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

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

    /** 누를 수 없는 아이콘 전용. 글자에는 쓰지 않는다. */
    val Disabled = Color(0xFF6E7681)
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

/** 창 너비로 나눈 화면 종류. 기기 이름이 아니라 너비를 보므로 회전, 분할 화면, DeX에서도 맞는다. */
enum class Layout(val codeSize: TextUnit, val codeLine: TextUnit) {
    /** 휴대전화 (Galaxy S24+ 등) */
    PHONE(12.sp, 16.sp),

    /** 태블릿 세로 */
    TABLET(13.sp, 18.sp),

    /** 태블릿 가로 (Galaxy Tab S11 등): 대화 목록과 Artifacts를 채팅 옆에 나란히 둔다. */
    WIDE(13.sp, 18.sp),
    ;

    companion object {
        fun of(width: Dp) = when {
            width >= 840.dp -> WIDE
            width >= 600.dp -> TABLET
            else -> PHONE
        }
    }
}

val LocalLayout = staticCompositionLocalOf { Layout.PHONE }

@Composable
fun NiaTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = colors) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val layout = Layout.of(maxWidth)
        val density = LocalDensity.current
        // 태블릿은 휴대전화보다 멀리 두고 보므로 글자만 조금 키운다. 시스템 글꼴 크기 설정은 그대로 반영된다.
        val scale = if (layout == Layout.PHONE) 1f else 1.1f
        CompositionLocalProvider(
            LocalLayout provides layout,
            LocalDensity provides Density(density.density, density.fontScale * scale),
            content = content,
        )
    }
}
