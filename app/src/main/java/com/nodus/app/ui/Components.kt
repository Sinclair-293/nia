package com.nodus.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val ControlShape = RoundedCornerShape(10.dp)
val CardShape = RoundedCornerShape(12.dp)
val DialogShape = RoundedCornerShape(16.dp)

/** 떠 있는 요소의 가장자리에만 쓰는 아주 옅은 선 */
val Hairline = BorderStroke(1.dp, Palette.Border)

/** 화면 어디서든 실패를 빨간 글자의 알림창으로 알린다. */
val LocalFail = staticCompositionLocalOf<(String) -> Unit> { {} }

/** 선 대신 바탕의 미세한 명암으로 구분하는 카드 */
fun Modifier.card() = clip(CardShape).background(Palette.Surface)

fun Modifier.dialogBorder() = border(Hairline, DialogShape)

private val buttonPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp)

/** 가장 중요한 동작 하나에만 쓰는 채워진 버튼 */
@Composable
fun PrimaryButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) =
    Button(
        onClick,
        modifier,
        enabled,
        ControlShape,
        ButtonDefaults.buttonColors(
            containerColor = Palette.Accent,
            contentColor = Palette.OnAccent,
            disabledContainerColor = Palette.Raised,
            disabledContentColor = Palette.Disabled,
        ),
        contentPadding = buttonPadding,
        content = content,
    )

/** 보조 동작. 테두리 없이 한 단계 밝은 바탕으로 구분한다. */
@Composable
fun SoftButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) =
    Button(
        onClick,
        modifier,
        enabled,
        ControlShape,
        ButtonDefaults.buttonColors(
            containerColor = Palette.Control,
            contentColor = Palette.Text,
            disabledContainerColor = Palette.Control,
            disabledContentColor = Palette.Disabled,
        ),
        contentPadding = buttonPadding,
        content = content,
    )

/** 여러 값 중에서 고르는 칩 */
@Composable
fun Choice(selected: Boolean, onClick: () -> Unit, label: String) =
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
        Surface(
            selected = selected,
            onClick = onClick,
            shape = ControlShape,
            color = if (selected) Palette.Selected else Palette.Control,
            contentColor = if (selected) Palette.Text else Palette.Muted,
        ) {
            Row(Modifier.heightIn(min = 40.dp).padding(horizontal = 14.dp, vertical = 10.dp)) {
                Text(label, fontSize = 13.sp, lineHeight = 20.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium)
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
    fontSize = 11.sp,
    lineHeight = 16.sp,
    maxLines = maxLines,
    overflow = TextOverflow.Ellipsis,
)

/** 오류와 문제는 모두 이 색과 굵기로 쓴다. */
@Composable
fun ErrorText(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, color = Palette.Error, fontSize = 13.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium)

/** 설정 화면의 묶음 */
@Composable
fun Section(title: String, content: @Composable ColumnScope.() -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    Text(title, Modifier.padding(start = 4.dp), color = Palette.Highlight, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    Column(
        Modifier.fillMaxWidth().card().padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        content = content,
    )
}
