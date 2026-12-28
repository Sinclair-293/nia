package com.nodus.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Constraints
import com.nodus.app.tr
import kotlin.math.roundToInt

/**
 * 화면을 다 쓰는 설정 화면.
 * @param second 넓은 화면에서 오른쪽 열에, 좁은 화면에서는 [content] 아래에 놓는다.
 */
@Composable
fun FullScreen(
    title: String,
    onClose: () -> Unit,
    second: @Composable ColumnScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    BackHandler(onBack = onClose)
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding()) {
            Row(Modifier.padding(horizontal = Space.s, vertical = Space.s), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClose) { Icon(Glyphs.ArrowBack, tr("뒤로", "Back")) }
                Text(title, Modifier.padding(start = Space.s), style = MaterialTheme.typography.titleLarge)
            }
            Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), Alignment.TopCenter) {
                val wide = LocalLayout.current == Layout.WIDE
                TwoColumns(
                    wide,
                    Modifier.widthIn(max = if (wide) Width.full else Width.reading).fillMaxWidth().padding(start = Space.l, end = Space.l, top = Space.s, bottom = Space.xxl),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(Space.xl), content = content)
                    Column(verticalArrangement = Arrangement.spacedBy(Space.xl), content = second)
                }
            }
        }
    }
}

/** 두 묶음을 황금비로 나란히 또는 위아래로 놓는다. 내용이 많은 첫 묶음이 넓은 쪽이다. 창 크기가 바뀌어도 입력하던 글이 남도록 자리만 바꾼다. */
@Composable
private fun TwoColumns(sideBySide: Boolean, modifier: Modifier, content: @Composable () -> Unit) =
    androidx.compose.ui.layout.Layout(content, modifier) { (first, second), constraints ->
        val gap = Space.xl.roundToPx()
        val full = constraints.maxWidth
        val long = if (sideBySide) ((full - gap) * LONG).roundToInt() else full
        val a = first.measure(Constraints.fixedWidth(long))
        val b = second.measure(Constraints.fixedWidth(if (sideBySide) full - gap - long else full))
        layout(full, if (sideBySide) maxOf(a.height, b.height) else a.height + gap + b.height) {
            a.placeRelative(0, 0)
            if (sideBySide) b.placeRelative(long + gap, 0) else b.placeRelative(0, a.height + gap)
        }
    }

@Composable
fun Hint(text: String, modifier: Modifier = Modifier) = Text(text, modifier, fontSize = TextSize.small, lineHeight = TextSize.small.reading, color = Palette.Faint)

@Composable
fun Toggle(title: String, description: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = Space.l), verticalArrangement = Arrangement.spacedBy(Space.s)) {
            Text(title, fontSize = TextSize.lead, fontWeight = FontWeight.Medium)
            Hint(description)
        }
        Switch(
            checked,
            onChange,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedTrackColor = Palette.Accent,
                checkedThumbColor = Palette.OnAccent,
                uncheckedTrackColor = Palette.Border,
                uncheckedThumbColor = Palette.Faint,
                uncheckedBorderColor = Color.Transparent,
            ),
        )
    }
}

/** 올바른 값일 때만 저장한다. 입력 중인 글자는 화면에만 남는다. */
@Composable
fun NumberField(label: String, value: String, modifier: Modifier = Modifier, save: (String) -> Boolean) {
    var text by remember { mutableStateOf(value) }
    var valid by remember { mutableStateOf(true) }
    Field(
        value = text,
        onValueChange = {
            text = it
            valid = save(it.trim())
        },
        modifier = modifier,
        label = { Text(label) },
        isError = !valid,
        supportingText = if (valid) null else ({ Text(tr("저장 안 됨 · 0 이상의 숫자를 입력하세요.", "Not saved · enter a number that is 0 or higher.")) }),
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
    )
}
