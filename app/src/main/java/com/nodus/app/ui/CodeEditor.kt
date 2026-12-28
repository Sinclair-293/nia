package com.nodus.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nodus.app.logic.EDITOR_SYMBOLS
import com.nodus.app.logic.EDITOR_TAB
import com.nodus.app.logic.lineNumbers
import com.nodus.app.logic.maskHidden
import com.nodus.app.state.ArtifactState
import com.nodus.app.tr

/** 글자를 칠 때마다 전체를 다시 강조하므로 큰 파일에서는 끈다. */
private const val HIGHLIGHT_LIMIT = 20_000

/** 줄 번호와 본문이 같은 스타일을 써야 모든 줄의 높이가 정확히 맞는다. */
/** 줄 번호가 차지하는 폭 */
internal val LINE_NUMBER_WIDTH = Space.xxl + Space.l

private val editorStyle = TextStyle(
    color = Palette.Text,
    fontFamily = JetBrainsMono,
    fontSize = TextSize.body,
    lineHeight = TextSize.body.reading,
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
)

@Composable
fun CodeEditor(state: ArtifactState) {
    val coloring = remember(state.language) {
        VisualTransformation { text ->
            val shown = maskHidden(text.text)
            val styled = if (text.length <= HIGHLIGHT_LIMIT) highlight(shown, state.language) else AnnotatedString(shown)
            TransformedText(styled, OffsetMapping.Identity)
        }
    }
    Column(Modifier.fillMaxSize().background(Palette.Background)) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val viewHeight = maxHeight
            // 줄 번호와 본문이 세로 스크롤 하나를 함께 쓰고, 가로로는 본문만 움직인다.
            Row(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                val numbers = remember(state.code) { lineNumbers(state.code) }
                Text(
                    numbers,
                    Modifier.width(LINE_NUMBER_WIDTH).padding(end = Space.l, top = Space.m),
                    style = editorStyle.copy(color = Palette.Faint, textAlign = TextAlign.End),
                    softWrap = false,
                )
                BoxWithConstraints(Modifier.weight(1f)) {
                    val viewWidth = maxWidth
                    Box(Modifier.horizontalScroll(rememberScrollState())) {
                        BasicTextField(
                            value = state.field,
                            onValueChange = state::onInput,
                            modifier = Modifier.widthIn(min = viewWidth).heightIn(min = viewHeight)
                                .padding(top = Space.m, bottom = Space.xl, end = Space.xl)
                                .onPreviewKeyEvent { event ->
                                    val action: (() -> Unit)? = when {
                                        event.key == Key.Tab && !event.isShiftPressed -> ({ state.insert(EDITOR_TAB) })
                                        !event.isCtrlPressed -> null
                                        event.key == Key.Y || event.key == Key.Z && event.isShiftPressed -> state::redo
                                        event.key == Key.Z -> state::undo
                                        else -> null
                                    }
                                    if (action != null && event.type == KeyEventType.KeyDown) action()
                                    action != null
                                }
                                .semantics { contentDescription = tr("코드 편집기", "Code editor") },
                            textStyle = editorStyle,
                            cursorBrush = SolidColor(Palette.Highlight),
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.None,
                                autoCorrectEnabled = false,
                            ),
                            visualTransformation = coloring,
                        )
                    }
                }
            }
        }
        // 부모가 키보드 높이만큼 여백을 두므로 이 줄은 항상 키보드 바로 위에 온다.
        Row(
            Modifier.fillMaxWidth().background(Palette.Raised).horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ToolIcon(Glyphs.Undo, tr("실행 취소", "Undo"), state.canUndo, state::undo)
            ToolIcon(Glyphs.Redo, tr("다시 실행", "Redo"), state.canRedo, state::redo)
            // 384dp 폭(S24+ 기본 설정)에서 모든 키가 스크롤 없이 보이는 크기
            val key = if (LocalLayout.current == Layout.PHONE) 28.dp else Touch.full
            ToolKey("Tab", key + Space.m) { state.insert(EDITOR_TAB) }
            EDITOR_SYMBOLS.forEach { symbol -> ToolKey(symbol, key) { state.insert(symbol) } }
        }
    }
}

// IconButton과 달리 최소 48dp를 차지하지 않아 한 줄에 많이 들어간다.
@Composable
private fun ToolIcon(icon: ImageVector, description: String, enabled: Boolean, onClick: () -> Unit) {
    Box(Modifier.size(Space.xxl, Touch.full).clickable(enabled = enabled, onClick = onClick), Alignment.Center) {
        Icon(icon, description, Modifier.size(Space.xl), tint = if (enabled) Palette.Text else Palette.Disabled)
    }
}

@Composable
private fun ToolKey(label: String, width: Dp, onClick: () -> Unit) {
    Box(Modifier.width(width).height(Touch.full).clickable(onClick = onClick), Alignment.Center) {
        Text(label, fontFamily = JetBrainsMono, fontSize = TextSize.lead, color = Palette.Text)
    }
}
