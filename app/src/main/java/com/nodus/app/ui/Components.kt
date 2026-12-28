package com.nodus.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.nodus.app.ChatViewModel
import com.nodus.app.tr

/** 입력칸과 버튼 */
val ControlShape = RoundedCornerShape(Space.m)
val CardShape = RoundedCornerShape(Space.l)
val DialogShape = RoundedCornerShape(Space.xl)

/** 떠 있는 요소의 가장자리에만 쓰는 아주 옅은 선 */
val Hairline = BorderStroke(1.dp, Palette.Border)

/** 화면 어디서든 실패를 빨간 글자의 알림창으로 알린다. */
val LocalFail = staticCompositionLocalOf<(String) -> Unit> { {} }

/** 선 대신 바탕의 미세한 명암으로 구분하는 카드 */
fun Modifier.card() = clip(CardShape).background(Palette.Surface)

fun Modifier.dialogBorder() = border(Hairline, DialogShape)

/** 긴 글을 고치는 창의 너비. 기본 너비는 폰에서 좁다. 창에는 [WideDialog]를 함께 쓴다. */
fun Modifier.wideDialog() = padding(horizontal = Space.l).widthIn(max = Width.dialog).fillMaxWidth().dialogBorder()

val WideDialog = DialogProperties(usePlatformDefaultWidth = false)

/** 키나 SSH 내용이 나오는 창. 창은 저마다 따로 캡처되므로 설정이 켜져 있으면 창마다 막는다. */
fun secretDialog(vm: ChatViewModel) = DialogProperties(usePlatformDefaultWidth = false, securePolicy = securePolicy(vm))

fun securePolicy(vm: ChatViewModel) = if (vm.lock.rules.blockCapture) SecureFlagPolicy.SecureOn else SecureFlagPolicy.Inherit

private val buttonPadding = PaddingValues(horizontal = Space.xl, vertical = Space.l)

/** 가장 중요한 동작 하나에만 쓰는 채워진 버튼 */
@Composable
fun PrimaryButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) =
    FilledButton(onClick, modifier, enabled, Palette.Accent, Palette.OnAccent, Palette.Raised, content)

/** 보조 동작. 테두리 없이 한 단계 밝은 바탕으로 구분한다. */
@Composable
fun SoftButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) =
    FilledButton(onClick, modifier, enabled, Palette.Button, Palette.Text, Palette.Button, content)

@Composable
private fun FilledButton(onClick: () -> Unit, modifier: Modifier, enabled: Boolean, fill: Color, text: Color, disabledFill: Color, content: @Composable RowScope.() -> Unit) =
    Button(
        onClick,
        modifier,
        enabled,
        ControlShape,
        ButtonDefaults.buttonColors(containerColor = fill, contentColor = text, disabledContainerColor = disabledFill, disabledContentColor = Palette.Disabled),
        contentPadding = buttonPadding,
        content = content,
    )

/**
 * 위험한 일을 확인받는 창의 버튼. 취소는 테두리만, 실행은 빨간색으로 채워 모양부터 다르고, 잘못 누르지 않게 사이를 띄운다.
 * 이 테두리는 눈에 띄어야 하므로 다른 곳의 옅은 선과 달리 밝은 회색이다.
 * @param action 누르면 일어나는 일. 색을 구분하지 못해도 알 수 있게 "확인"이라고만 쓰지 않는다.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RiskButtons(action: String, onCancel: () -> Unit, enabled: Boolean = true, onAction: () -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.xl, Alignment.End), verticalArrangement = Arrangement.spacedBy(Space.l)) {
        OutlinedButton(
            onCancel,
            shape = ControlShape,
            border = BorderStroke(1.dp, Palette.Faint),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = Palette.Text),
            contentPadding = buttonPadding,
        ) { Text(tr("취소", "Cancel")) }
        Button(
            onAction,
            enabled = enabled,
            shape = ControlShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = Palette.Danger,
                contentColor = Palette.Text,
                disabledContainerColor = Palette.Raised,
                disabledContentColor = Palette.Disabled,
            ),
            contentPadding = buttonPadding,
        ) { Text(action, fontWeight = FontWeight.SemiBold) }
    }

/** 여러 값 중에서 고르는 칩 */
@Composable
fun Choice(selected: Boolean, onClick: () -> Unit, label: String) =
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
        Surface(
            selected = selected,
            onClick = onClick,
            shape = ControlShape,
            color = if (selected) Palette.Selected else Palette.Button,
            contentColor = if (selected) Palette.Text else Palette.Muted,
        ) {
            Row(Modifier.heightIn(min = Touch.compact).padding(horizontal = Space.l, vertical = Space.m)) {
                Text(label, fontSize = TextSize.body, lineHeight = TextSize.body.reading, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium)
            }
        }
    }

@Composable
fun Field(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: @Composable (() -> Unit)? = null,
    placeholder: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null,
    isError: Boolean = false,
    singleLine: Boolean = false,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
) = OutlinedTextField(
    value,
    onValueChange,
    modifier,
    label = label,
    placeholder = placeholder,
    supportingText = supportingText,
    isError = isError,
    singleLine = singleLine,
    minLines = minLines,
    maxLines = maxLines,
    visualTransformation = visualTransformation,
    keyboardOptions = keyboardOptions,
    shape = ControlShape,
    colors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = Palette.Raised,
        unfocusedContainerColor = Palette.Raised,
        errorContainerColor = Palette.Raised,
        focusedBorderColor = Palette.Highlight.copy(alpha = 0.6f),
        unfocusedPlaceholderColor = Palette.Faint,
        focusedPlaceholderColor = Palette.Faint,
    ),
)

@Composable
fun Menu(expanded: Boolean, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) =
    DropdownMenu(expanded, onDismiss, shape = CardShape, containerColor = Palette.Raised, border = Hairline, content = content)

/** 가격, 날짜, 토큰 수처럼 핵심을 보조하는 정보. 자릿수가 맞도록 고정폭으로 쓴다. */
@Composable
fun Meta(text: String, modifier: Modifier = Modifier, maxLines: Int = 1, strong: Boolean = false) = Text(
    text,
    modifier,
    color = if (strong) Palette.Muted else Palette.Faint,
    fontFamily = JetBrainsMono,
    fontSize = TextSize.small,
    lineHeight = TextSize.small.reading,
    maxLines = maxLines,
    overflow = TextOverflow.Ellipsis,
)

/** 오류와 문제는 모두 이 색과 굵기로 쓴다. */
@Composable
fun ErrorText(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, color = Palette.Error, fontSize = TextSize.body, lineHeight = TextSize.body.reading, fontWeight = FontWeight.Medium)

/** 설정 화면의 묶음 */
@Composable
fun Section(title: String, color: Color = Palette.Highlight, content: @Composable ColumnScope.() -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(Space.m)) {
    Text(title, Modifier.padding(start = Space.s), color = color, fontSize = TextSize.body, fontWeight = FontWeight.SemiBold)
    Column(
        Modifier.fillMaxWidth().card().padding(Space.xl),
        verticalArrangement = Arrangement.spacedBy(Space.l),
        content = content,
    )
}

/** 줄이 모자라면 다음 줄로 넘어가는 버튼 묶음 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Choices(content: @Composable FlowRowScope.() -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.m), verticalArrangement = Arrangement.spacedBy(Space.m), content = content)

@Composable
fun MenuItem(label: String, modifier: Modifier = Modifier, color: Color = Color.Unspecified, onClick: () -> Unit) =
    DropdownMenuItem({ Text(label, fontSize = TextSize.lead, color = color) }, onClick, modifier.height(Touch.full))

/** 글 하나를 고치는 창. 빈 글은 저장할 수 없다. */
@Composable
fun EditDialog(
    title: String,
    initial: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
    field: @Composable (value: String, onChange: (String) -> Unit) -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.wideDialog(),
        properties = WideDialog,
        shape = DialogShape,
        title = { Text(title) },
        text = { field(text) { text = it } },
        confirmButton = {
            TextButton({
                onSave(text)
                onDismiss()
            }, enabled = text.isNotBlank()) { Text(tr("저장", "Save")) }
        },
        dismissButton = { TextButton(onDismiss) { Text(tr("취소", "Cancel")) } },
    )
}

@Composable
fun SmallIcon(
    icon: ImageVector,
    description: String,
    tint: Color = Palette.Muted,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val layout = LocalLayout.current
    IconButton(onClick, Modifier.size(layout.touch), enabled = enabled) {
        Icon(icon, description, Modifier.size(layout.icon), tint = if (enabled) tint else Palette.Disabled)
    }
}

@Composable
fun TextAction(text: String, enabled: Boolean = true, color: Color = Palette.Highlight, onClick: () -> Unit) = Text(
    text,
    Modifier.clip(ControlShape).clickable(enabled = enabled, onClick = onClick).padding(horizontal = Space.m, vertical = Space.m),
    fontWeight = FontWeight.Medium,
    fontSize = LocalLayout.current.actionSize,
    lineHeight = LocalLayout.current.actionSize.tight,
    maxLines = 1,
    color = if (enabled) color else Palette.Disabled,
)

/** OutlinedTextField의 큰 최소 높이와 안쪽 여백을 줄인 입력칸. */
@Composable
fun CompactTextField(
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    singleLine: Boolean = false,
    readOnly: Boolean = false,
    mono: Boolean = false,
    color: Color = Palette.Raised,
) {
    // 앱이 글을 넣었을 때(분기, OCR, 코드 첨부) 이어서 쓸 수 있게 커서를 끝에 둔다.
    var state by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    val field = if (state.text == value) state else TextFieldValue(value, TextRange(value.length))
    BasicTextField(
        value = field,
        onValueChange = {
            state = it
            if (it.text != value) onChange(it.text)
        },
        modifier = modifier,
        textStyle = TextStyle(
            color = Palette.Text,
            fontFamily = if (mono) JetBrainsMono else Pretendard,
            fontSize = if (mono) TextSize.body else TextSize.lead,
            lineHeight = TextSize.lead.reading,
            fontFeatureSettings = "tnum",
        ),
        cursorBrush = SolidColor(Palette.Highlight),
        singleLine = singleLine,
        readOnly = readOnly,
        maxLines = if (singleLine) 1 else 6,
        decorationBox = { content ->
            Box(
                Modifier.background(color, CardShape).padding(horizontal = Space.l, vertical = Space.l),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (value.isEmpty()) Text(placeholder, fontSize = TextSize.lead, lineHeight = TextSize.lead.reading, maxLines = 1, color = Palette.Faint)
                content()
            }
        },
    )
}
