package com.nodus.app.ui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** OLED용. 바탕은 순수 검은색이고, 영역은 선 대신 표면의 미세한 명암으로 구분한다. */
object Palette {
    val Background = Color(0xFF000000)

    /** 코드 카드, 설정 묶음, 대화 목록 */
    val Surface = Color(0xFF0A0A0A)

    /** 입력창, 메뉴, 대화상자 */
    val Raised = Color(0xFF121212)

    /** 카드 위에 놓이는 버튼과 칩 */
    val Control = Color(0xFF1A1A1A)

    /** 말풍선과 주요 버튼의 바탕. 어두워서 글자색으로는 쓰지 않는다. */
    val Accent = Color(0xFF0B5D2A)
    val OnAccent = Color.White
    val Border = Color.White.copy(alpha = 0.08f)
    val Text = Color(0xFFF0F1F2)
    val Muted = Color(0xFFB4B8BD)

    /** 가격, 날짜, 토큰 수 같은 부가 정보 */
    val Faint = Color(0xFF85898F)

    /** 누를 수 없는 아이콘과 버튼 글자 */
    val Disabled = Color(0xFF757A80)

    /** 링크, 제목, 글자 버튼. Accent를 검은 배경에서 읽히는 밝기로 올린 색 */
    val Highlight = Color(0xFF1B8F47)
    val Selected = Color(0xFF0A331A)
    val Error = Color(0xFFED3232)

    /** 중단 버튼의 바탕 */
    val Danger = Color(0xFFB3151C)

    val Keyword = Color(0xFFFF7B72)
    val StringLiteral = Color(0xFFA5D6FF)
    val Number = Color(0xFF79C0FF)
    val Comment = Color(0xFFA3A8AE)
    val Function = Color(0xFFD2A8FF)
}

private val colors = darkColorScheme(
    primary = Palette.Highlight,
    onPrimary = Palette.Background,
    primaryContainer = Palette.Selected,
    onPrimaryContainer = Palette.Text,
    secondary = Palette.Highlight,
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
    surfaceContainer = Palette.Raised,
    surfaceContainerHigh = Palette.Raised,
    surfaceContainerHighest = Palette.Control,
    // 같은 색이라도 떠 있는 요소에 강조색을 섞어 밝게 만드는 Material 기본 동작을 막는다.
    surfaceTint = Palette.Background,
    outline = Palette.Border,
    outlineVariant = Palette.Border,
    error = Palette.Error,
    onError = Palette.Background,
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
    PHONE(12.sp, 18.sp, 12.sp, 40.dp, 18.dp),

    /** Tab S11 세로(800x1280dp) */
    TABLET(13.sp, 20.sp, 13.sp, 44.dp, 20.dp),

    /** Tab S11 가로(1280x800dp): 대화 목록과 Artifacts를 채팅 옆에 나란히 둔다. */
    WIDE(13.sp, 20.sp, 13.sp, 44.dp, 20.dp),
    ;

    companion object {
        fun of(width: Dp, height: Dp) = when {
            width < 600.dp || height < 480.dp -> PHONE
            width < 840.dp -> TABLET
            else -> WIDE
        }
    }
}

private val typography = Typography().run {
    // tnum: 모든 숫자의 폭을 같게 해 값이 바뀌어도 자리가 흔들리지 않는다.
    fun TextStyle.ui(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) = copy(
        fontFamily = Pretendard,
        fontWeight = weight,
        fontSize = size.sp,
        lineHeight = line.sp,
        letterSpacing = 0.sp,
        fontFeatureSettings = "tnum",
    )
    copy(
        headlineSmall = headlineSmall.ui(18, 26, FontWeight.SemiBold),
        titleLarge = titleLarge.ui(18, 26, FontWeight.SemiBold),
        titleMedium = titleMedium.ui(15, 22, FontWeight.SemiBold),
        titleSmall = titleSmall.ui(14, 20, FontWeight.SemiBold),
        bodyLarge = bodyLarge.ui(15, 22),
        bodyMedium = bodyMedium.ui(14, 21),
        bodySmall = bodySmall.ui(12, 18),
        labelLarge = labelLarge.ui(14, 20, FontWeight.Medium),
        labelMedium = labelMedium.ui(12, 16, FontWeight.Medium),
        labelSmall = labelSmall.ui(11, 16, FontWeight.Medium),
    )
}

val LocalLayout = staticCompositionLocalOf { Layout.PHONE }

@Composable
fun NodusTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = colors, typography = typography) {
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
