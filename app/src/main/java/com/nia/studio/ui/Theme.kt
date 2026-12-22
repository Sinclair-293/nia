package com.nia.studio.ui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nia.studio.R

/** OLED용 순수 검은색 배경과 진한 초록 강조 */
object Palette {
    val Background = Color(0xFF000000)
    val Surface = Color(0xFF121315)
    val Raised = Color(0xFF222427)
    /** 말풍선과 주요 버튼의 바탕. 어두워서 글자색으로는 쓰지 않는다. */
    val Accent = Color(0xFF15803D)
    val OnAccent = Color.White
    val Code = Color(0xFF000000)
    val Border = Color(0xFF3A3D42)
    val Text = Color(0xFFF0F1F2)
    val Muted = Color(0xFFB4B8BD)

    /** 누를 수 없는 아이콘 전용. 글자에는 쓰지 않는다. */
    val Disabled = Color(0xFF757A80)
    /** 링크, 제목, 글자 버튼. Accent를 검은 배경에서 읽히는 밝기로 올린 색 */
    val Highlight = Color(0xFF3DB46A)
    val Selected = Color(0xFF173F28)
    val Error = Color(0xFFFF8A80)

    val Keyword = Color(0xFFFF7B72)
    val StringLiteral = Color(0xFFA5D6FF)
    val Number = Color(0xFF79C0FF)
    val Comment = Color(0xFFA3A8AE)
    val Function = Color(0xFFD2A8FF)
}

private val colors = darkColorScheme(
    primary = Palette.Highlight,
    onPrimary = Palette.Code,
    primaryContainer = Palette.Selected,
    onPrimaryContainer = Palette.Text,
    secondary = Palette.Highlight,
    onSecondary = Palette.Code,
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
    onError = Palette.Code,
)

/** Galaxy S24+와 Galaxy Tab S11에서 나오는 세 가지 화면. 분할 화면에서도 맞도록 기기 이름이 아니라 창 크기로 고른다. */
enum class Layout(
    val codeSize: TextUnit,
    val codeLine: TextUnit,
    val actionSize: TextUnit,
    /** 작은 아이콘 버튼이 눌리는 영역과 그림의 크기 */
    val touch: Dp,
    val icon: Dp,
) {
    /** S24+ 세로(384x832dp)와 가로(832x384dp) */
    PHONE(12.sp, 16.sp, 11.sp, 32.dp, 16.dp),

    /** Tab S11 세로(800x1280dp) */
    TABLET(13.sp, 18.sp, 13.sp, 40.dp, 20.dp),

    /** Tab S11 가로(1280x800dp): 대화 목록과 Artifacts를 채팅 옆에 나란히 둔다. */
    WIDE(13.sp, 18.sp, 13.sp, 40.dp, 20.dp),
    ;

    companion object {
        fun of(width: Dp, height: Dp) = when {
            width < 600.dp || height < 480.dp -> PHONE
            width < 840.dp -> TABLET
            else -> WIDE
        }
    }
}

/**
 * != 나 -> 를 한 글자로 합쳐 그리지 않는 JetBrains Mono NL. 코드와 바이트가 실제 글자 그대로 보인다.
 * 한글 글리프는 이 글꼴에 없어 시스템 글꼴로 표시된다.
 */
val JetBrainsMono = FontFamily(
    Font(R.font.jetbrains_mono_regular),
    Font(R.font.jetbrains_mono_medium, FontWeight.Medium),
    Font(R.font.jetbrains_mono_bold, FontWeight.Bold),
    Font(R.font.jetbrains_mono_italic, style = FontStyle.Italic),
)

private val typography = Typography().run {
    // 고정폭 글꼴은 이미 넓으므로 Material 기본 자간을 없앤다.
    fun TextStyle.mono() = copy(fontFamily = JetBrainsMono, letterSpacing = 0.sp)
    copy(
        displayLarge = displayLarge.mono(), displayMedium = displayMedium.mono(), displaySmall = displaySmall.mono(),
        headlineLarge = headlineLarge.mono(), headlineMedium = headlineMedium.mono(), headlineSmall = headlineSmall.mono(),
        titleLarge = titleLarge.mono(), titleMedium = titleMedium.mono(), titleSmall = titleSmall.mono(),
        bodyLarge = bodyLarge.mono(), bodyMedium = bodyMedium.mono(), bodySmall = bodySmall.mono(),
        labelLarge = labelLarge.mono(), labelMedium = labelMedium.mono(), labelSmall = labelSmall.mono(),
    )
}

/** 채워진 버튼은 진한 초록 바탕에 흰 글자로 그린다. */
@Composable
fun filledColors() = ButtonDefaults.buttonColors(containerColor = Palette.Accent, contentColor = Palette.OnAccent)

val LocalLayout = staticCompositionLocalOf { Layout.PHONE }

@Composable
fun NiaTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = colors, typography = typography) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val layout = Layout.of(maxWidth, maxHeight)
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
