package com.nia.studio.ui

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nia.studio.ArtifactState
import com.nia.studio.logic.EDITOR_SYMBOLS
import com.nia.studio.logic.EDITOR_TAB
import com.nia.studio.logic.lineNumbers

/** 글자를 칠 때마다 전체를 다시 강조하므로 큰 파일에서는 끈다. */
private const val HIGHLIGHT_LIMIT = 20_000

/** 줄 번호와 본문이 같은 스타일을 써야 모든 줄의 높이가 정확히 맞는다. */
private val editorStyle = TextStyle(
    color = Palette.Text,
    fontFamily = FontFamily.Monospace,
    fontSize = 13.sp,
    lineHeight = 18.sp,
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
)

@Composable
fun CodeEditor(state: ArtifactState) {
    val coloring = remember(state.language) {
        VisualTransformation { text ->
            val styled = if (text.length <= HIGHLIGHT_LIMIT) highlight(text.text, state.language) else text
            TransformedText(styled, OffsetMapping.Identity)
        }
    }
    Column(Modifier.fillMaxSize().background(Palette.Code)) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val viewHeight = maxHeight
            // 줄 번호와 본문이 세로 스크롤 하나를 함께 쓰고, 가로로는 본문만 움직인다.
            Row(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                val numbers = remember(state.code) { lineNumbers(state.code) }
                Text(
                    numbers,
                    Modifier.width(40.dp).padding(end = 6.dp, top = 4.dp),
                    style = editorStyle.copy(color = Palette.Muted, textAlign = TextAlign.End),
                    softWrap = false,
                )
                BoxWithConstraints(Modifier.weight(1f)) {
                    val viewWidth = maxWidth
                    Box(Modifier.horizontalScroll(rememberScrollState())) {
                        BasicTextField(
                            value = state.field,
                            onValueChange = state::onInput,
                            modifier = Modifier.widthIn(min = viewWidth).heightIn(min = viewHeight)
                                .padding(top = 4.dp, bottom = 24.dp, end = 24.dp)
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
                                .semantics { contentDescription = "코드 편집기" },
                            textStyle = editorStyle,
                            cursorBrush = SolidColor(Palette.Blue),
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
        HorizontalDivider()
        // 부모가 키보드 높이만큼 여백을 두므로 이 줄은 항상 키보드 바로 위에 온다.
        Row(
            Modifier.fillMaxWidth().background(Palette.Surface).horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ToolIcon(Icons.AutoMirrored.Rounded.Undo, "실행 취소", state.canUndo, state::undo)
            ToolIcon(Icons.AutoMirrored.Rounded.Redo, "다시 실행", state.canRedo, state::redo)
            // 384dp 폭(S24+ 기본 설정)에서 모든 키가 스크롤 없이 보이는 크기
            val key = if (LocalLayout.current == Layout.PHONE) 28 else 44
            ToolKey("Tab", key + 8) { state.insert(EDITOR_TAB) }
            EDITOR_SYMBOLS.forEach { symbol -> ToolKey(symbol, key) { state.insert(symbol) } }
        }
    }
}

// IconButton과 달리 최소 48dp를 차지하지 않아 한 줄에 많이 들어간다.
@Composable
private fun ToolIcon(icon: ImageVector, description: String, enabled: Boolean, onClick: () -> Unit) {
    Box(Modifier.size(32.dp, 38.dp).clickable(enabled = enabled, onClick = onClick), Alignment.Center) {
        Icon(icon, description, Modifier.size(18.dp), tint = if (enabled) Palette.Text else Palette.Disabled)
    }
}

@Composable
private fun ToolKey(label: String, width: Int, onClick: () -> Unit) {
    Box(Modifier.width(width.dp).height(38.dp).clickable(onClick = onClick), Alignment.Center) {
        Text(label, fontFamily = FontFamily.Monospace, fontSize = 14.sp, color = Palette.Text)
    }
}
