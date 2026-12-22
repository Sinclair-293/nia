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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nodus.app.tr

@Composable
fun FullScreen(title: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    BackHandler(onBack = onClose)
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding()) {
            Row(Modifier.padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClose) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, tr("뒤로", "Back")) }
                Text(title, Modifier.padding(start = 4.dp), style = MaterialTheme.typography.titleLarge)
            }
            Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), Alignment.TopCenter) {
                Column(
                    Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(26.dp),
                    content = content,
                )
            }
        }
    }
}

@Composable
fun Hint(text: String, modifier: Modifier = Modifier) = Text(text, modifier, fontSize = 12.sp, lineHeight = 18.sp, color = Palette.Faint)

@Composable
fun Toggle(title: String, description: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Hint(description)
        }
        Switch(
            checked,
            onChange,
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
