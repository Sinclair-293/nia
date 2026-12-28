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
import androidx.compose.ui.unit.DpSize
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
    val Button = Color(0xFF1A1A1A)

    /** 말풍선과 주요 버튼의 바탕. 흰 글자가 읽히도록 마스 그린을 어둡게 한 색이고, 어두워서 글자색으로는 쓰지 않는다. */
    val Accent = Color(0xFF007070)
    val OnAccent = Color.White
    val Border = Color.White.copy(alpha = 0.08f)
    val Text = Color(0xFFF0F1F2)
    val Muted = Color(0xFFB4B8BD)

    /** 가격, 날짜, 토큰 수 같은 부가 정보 */
    val Faint = Color(0xFF85898F)

    /** 누를 수 없는 아이콘과 버튼 글자 */
    val Disabled = Color(0xFF757A80)

    /** 링크, 제목, 글자 버튼. 마스 그린(Marrs Green) */
    val Highlight = Color(0xFF008C8C)
    val Selected = Color(0xFF083030)
    val Error = Color(0xFFED3232)

    /** 중단 버튼의 바탕 */
    val Danger = Color(0xFFB3151C)

    /** 코드 강조. IBM Carbon Gray 100 테마(@carbon/themes 11)의 syntax 토큰 */
    val Code = Color(0xFFE0E0E0)
    val Keyword = Color(0xFF4589FF)
    val Control = Color(0xFFBE95FF)
    val Type = Color(0xFF3DDBD9)
    val Function = Color(0xFFF1C21B)
    val Variable = Color(0xFFA6C8FF)
    val Attribute = Color(0xFF33B1FF)
    val Literal = Color(0xFFF4F4F4)
    val Number = Color(0xFF6FDC8C)
    val Comment = Color(0xFF42BE65)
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
    surfaceContainerHighest = Palette.Button,
    // 같은 색이라도 떠 있는 요소에 강조색을 섞어 밝게 만드는 Material 기본 동작을 막는다.
    surfaceTint = Palette.Background,
    outline = Palette.Border,
    outlineVariant = Palette.Border,
    error = Palette.Error,
    onError = Palette.Background,
)

/** Galaxy S24+와 Galaxy Tab S11에서 나오는 세 가지 화면. 분할 화면에서도 맞도록 기기 이름이 아니라 창 크기로 고른다. */
enum class Layout(
    /** 코드와 글자 버튼의 크기 */
    val codeSize: TextUnit,
    val actionSize: TextUnit = codeSize,
    /** 작은 아이콘 버튼이 눌리는 영역과 그림의 크기 */
    val touch: Dp,
    val icon: Dp,
) {
    /** S24+ 세로(384x832dp)와 가로(832x384dp) */
    PHONE(TextSize.small, touch = Touch.compact, icon = Touch.compactIcon),

    /** Tab S11 세로(800x1280dp) */
    TABLET(TextSize.body, touch = Touch.full, icon = Touch.icon),

    /** Tab S11 가로(1280x800dp): 대화 목록과 Artifacts를 채팅 옆에 나란히 둔다. */
    WIDE(TextSize.body, touch = Touch.full, icon = Touch.icon),
    ;

    val codeLine: TextUnit get() = codeSize.reading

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
    fun TextStyle.ui(size: TextUnit, line: TextUnit, weight: FontWeight = FontWeight.Normal) = copy(
        fontFamily = Pretendard,
        fontWeight = weight,
        fontSize = size,
        lineHeight = line,
        letterSpacing = 0.sp,
        fontFeatureSettings = "tnum",
    )
    fun TextStyle.title(size: TextUnit) = ui(size, size.tight, FontWeight.SemiBold)
    fun TextStyle.body(size: TextUnit) = ui(size, size.reading)
    fun TextStyle.label(size: TextUnit) = ui(size, size.tight, FontWeight.Medium)
    copy(
        headlineSmall = headlineSmall.title(TextSize.head),
        titleLarge = titleLarge.title(TextSize.head),
        titleMedium = titleMedium.title(TextSize.lead),
        titleSmall = titleSmall.title(TextSize.lead),
        bodyLarge = bodyLarge.body(TextSize.lead),
        bodyMedium = bodyMedium.body(TextSize.lead),
        bodySmall = bodySmall.body(TextSize.small),
        labelLarge = labelLarge.label(TextSize.lead),
        labelMedium = labelMedium.label(TextSize.small),
        labelSmall = labelSmall.label(TextSize.small),
    )
}

/** 앱이 쓰는 창의 크기 */
val LocalWindow = staticCompositionLocalOf { DpSize(384.dp, 832.dp) }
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
            LocalWindow provides DpSize(maxWidth, maxHeight),
            LocalDensity provides Density(density.density, density.fontScale * scale),
            content = content,
        )
    }
}
