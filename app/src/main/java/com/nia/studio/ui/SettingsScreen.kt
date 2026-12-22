package com.nia.studio.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nia.studio.ChatViewModel
import com.nia.studio.Screen
import com.nia.studio.data.DEFAULT_MODELS
import com.nia.studio.data.MemoryItem
import com.nia.studio.data.PresetMode
import com.nia.studio.logic.FORMAT_CHIPS
import com.nia.studio.logic.PromptBuilder
import com.nia.studio.logic.formatUsd
import java.util.Locale
import kotlin.math.roundToInt

@Composable
private fun FullScreen(title: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    BackHandler(onBack = onClose)
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "뒤로") }
                Text(title, fontSize = 18.sp)
            }
            HorizontalDivider()
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = content,
            )
        }
    }
}

@Composable
private fun Section(title: String) =
    Text(title, Modifier.padding(top = 12.dp), color = Palette.Blue, fontWeight = FontWeight.Bold)

@Composable
private fun Hint(text: String) = Text(text, fontSize = 12.sp, lineHeight = 17.sp, color = Palette.Muted)

@Composable
private fun Toggle(title: String, description: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title)
            Hint(description)
        }
        Switch(checked, onChange)
    }
}

/** 올바른 값일 때만 저장한다. 입력 중인 글자는 화면에만 남는다. */
@Composable
private fun NumberField(label: String, value: String, modifier: Modifier = Modifier, save: (String) -> Boolean) {
    var text by remember { mutableStateOf(value) }
    var valid by remember { mutableStateOf(true) }
    OutlinedTextField(
        value = text,
        onValueChange = {
            text = it
            valid = save(it.trim())
        },
        modifier = modifier,
        label = { Text(label) },
        isError = !valid,
        supportingText = if (valid) null else ({ Text("0 이상의 숫자를 입력하세요. 저장되지 않았습니다.") }),
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModelPicker(vm: ChatViewModel, label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { onChange(it.trim()) },
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label) },
        supportingText = { Text("provider/model 형식으로 직접 입력할 수 있습니다.") },
        singleLine = true,
    )
    val custom = vm.settings.customModels
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        (DEFAULT_MODELS + custom).forEach { model ->
            FilterChip(
                selected = value == model,
                onClick = { onChange(model) },
                label = { Text(model, fontSize = 12.sp) },
                trailingIcon = if (model !in custom) null else ({
                    IconButton({ vm.updateSettings { it.copy(customModels = it.customModels - model) } }) {
                        Icon(Icons.Default.Close, "$model 칩 삭제")
                    }
                }),
            )
        }
    }
    if (value.isNotBlank() && value !in DEFAULT_MODELS && value !in custom) {
        OutlinedButton({ vm.updateSettings { it.copy(customModels = it.customModels + value) } }) {
            Text("이 모델을 빠른 선택에 추가")
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(vm: ChatViewModel) {
    val s = vm.settings
    var showKey by remember { mutableStateOf(false) }
    val close = {
        vm.screen = Screen.CHAT
        vm.refreshBalance()
    }

    FullScreen("설정", close) {
        Hint("변경한 내용은 바로 저장됩니다.")

        Section("API")
        OutlinedTextField(
            value = s.apiKey,
            onValueChange = { v -> vm.updateSettings { it.copy(apiKey = v.trim()) } },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("OpenRouter API Key") },
            singleLine = true,
            visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            trailingIcon = { TextButton({ showKey = !showKey }) { Text(if (showKey) "숨기기" else "보기") } },
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(vm::refreshBalance) { Text("잔액 확인") }
            Text(
                vm.balance?.let { (if (it.isKeyLimit) "키 한도 잔여 " else "잔액 ") + formatUsd(it.remaining) }.orEmpty(),
                Modifier.padding(start = 12.dp),
            )
        }
        vm.balanceError?.let { Text("잔액 조회 실패 — $it", color = Palette.Error, fontSize = 12.sp) }
        OutlinedButton({ vm.screen = Screen.MEMORY }) { Text("🧠 메모리 & 맞춤 설정") }

        Section("모델")
        ModelPicker(vm, "1순위 주력 모델 (Primary)", s.primaryModel) { v ->
            vm.updateSettings { it.copy(primaryModel = v) }
        }
        Toggle(
            "자동 모델 전환 (Auto-Fallback)",
            "API 오류나 거절 응답이 나오면 2순위 모델로 자동 전환합니다. 거절 후 재시도하면 두 번 과금될 수 있습니다.",
            s.autoFallback,
        ) { v -> vm.updateSettings { it.copy(autoFallback = v) } }
        if (s.autoFallback) {
            ModelPicker(vm, "2순위 자동 전환 모델 (Fallback)", s.fallbackModel) { v ->
                vm.updateSettings { it.copy(fallbackModel = v) }
            }
        }

        Section("사용 한도 (Budget Guard)")
        Text("오늘 ${formatUsd(vm.usage.today)} · 누적 ${formatUsd(vm.usage.total)} (이 앱에서 사용한 금액)")
        Toggle(
            "한도 잠금",
            "사용액이 한도에 도달하면 전송을 차단합니다. 전송 전에 검사하므로 마지막 답변 하나의 비용만큼은 초과할 수 있습니다.",
            s.budgetLock,
        ) { v -> vm.updateSettings { it.copy(budgetLock = v) } }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumberField("일일 최대 사용 한도 ($)", s.dailyLimit.toString(), Modifier.weight(1f)) { text ->
                parseLimit(text)?.let { v -> vm.updateSettings { it.copy(dailyLimit = v) } } != null
            }
            NumberField("누적 최대 사용 한도 ($)", s.totalLimit.toString(), Modifier.weight(1f)) { text ->
                parseLimit(text)?.let { v -> vm.updateSettings { it.copy(totalLimit = v) } } != null
            }
        }
        Hint("0을 입력하면 그 한도는 검사하지 않습니다. 일일 사용량은 자정에 자동으로 초기화됩니다.")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(vm::resetTodayUsage) { Text("오늘 사용량 초기화") }
            OutlinedButton(vm::resetTotalUsage) { Text("누적 사용량 초기화") }
        }

        Section("답변 품질")
        Toggle(
            "환각 방지 엄격 모드 (Strict Fact Mode)",
            "추측 금지 지침을 추가하고 temperature 0.05, top_p 0.3을 강제합니다. Claude 5.6, GPT-5처럼 이 값을 지원하지 않는 모델에는 지침만 적용됩니다.",
            s.strictMode,
        ) { v -> vm.updateSettings { it.copy(strictMode = v) } }
        Toggle(
            "학술/연구 컨텍스트 자동 래핑 (Research Framing)",
            "합법적인 보안 교육과 방어 원리 학습이 목적임을 시스템 프롬프트에 추가합니다.",
            s.researchFraming,
        ) { v -> vm.updateSettings { it.copy(researchFraming = v) } }
        Toggle(
            "🌐 웹 검색 연동",
            "모델 이름 뒤에 :online을 붙여 전송합니다. 검색 비용이 추가됩니다.",
            s.webSearch,
        ) { v -> vm.updateSettings { it.copy(webSearch = v) } }
        Text("Temperature: ${String.format(Locale.US, "%.2f", s.temperature)}" + if (s.strictMode) " (엄격 모드에서 0.05 적용)" else "")
        Slider(
            value = s.temperature.toFloat(),
            onValueChange = { v -> vm.updateSettings { it.copy(temperature = (v * 20).roundToInt() / 20.0) } },
            valueRange = 0f..2f,
            enabled = !s.strictMode,
        )
        NumberField("최대 응답 토큰 (0 = 지정 안 함)", s.maxTokens.toString(), Modifier.fillMaxWidth()) { text ->
            text.toIntOrNull()?.takeIf { it >= 0 }?.let { v -> vm.updateSettings { it.copy(maxTokens = v) } } != null
        }

        Section("시스템 프롬프트")
        val mode = PresetMode.of(s.mode)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PresetMode.entries.forEach { item ->
                FilterChip(item == mode, { vm.updateSettings { it.copy(mode = item.name) } }, { Text(item.label) })
            }
        }
        OutlinedTextField(
            value = s.promptOverrides[mode.name] ?: mode.prompt,
            onValueChange = { v -> vm.updateSettings { it.copy(promptOverrides = it.promptOverrides + (mode.name to v)) } },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("${mode.label} 기본 프롬프트") },
            supportingText = { Text("비워 두면 내장 프롬프트를 사용합니다.") },
            minLines = 5,
            maxLines = 14,
        )
        if (mode.name in s.promptOverrides) {
            OutlinedButton({ vm.updateSettings { it.copy(promptOverrides = it.promptOverrides - mode.name) } }) {
                Text("내장 프롬프트로 되돌리기")
            }
        }
    }
}

private fun parseLimit(text: String): Double? = text.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MemoryScreen(vm: ChatViewModel) {
    val p = vm.personalization
    var newItem by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<MemoryItem?>(null) }
    var showPrompt by remember { mutableStateOf(false) }

    FullScreen("🧠 메모리 & 맞춤 설정", { vm.screen = Screen.CHAT }) {
        Toggle(
            "맞춤 설정/메모리 전역 적용",
            "아래 내용을 모든 요청의 시스템 프롬프트에 합쳐서 보냅니다.",
            p.enabled,
        ) { v -> vm.updatePersonalization { it.copy(enabled = v) } }

        Section("장기 메모리")
        p.memories.forEach { item ->
            Surface(color = Palette.Raised, shape = RoundedCornerShape(8.dp)) {
                Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(item.text, Modifier.weight(1f).padding(vertical = 8.dp), fontSize = 14.sp)
                    IconButton({ editing = item }) { Icon(Icons.Default.Edit, "수정") }
                    IconButton({
                        vm.updatePersonalization { it.copy(memories = it.memories.filterNot { m -> m.id == item.id }) }
                    }) { Icon(Icons.Default.Delete, "삭제") }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = newItem,
                onValueChange = { newItem = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("예: 주력 환경: Ubuntu 22.04 x86_64") },
            )
            Button(
                onClick = {
                    vm.updatePersonalization { it.copy(memories = it.memories + MemoryItem(text = newItem.trim())) }
                    newItem = ""
                },
                enabled = newItem.isNotBlank(),
                modifier = Modifier.padding(start = 8.dp),
            ) { Text("추가") }
        }

        Section("사용자 선호사항")
        OutlinedTextField(
            value = p.preferences,
            onValueChange = { v -> vm.updatePersonalization { it.copy(preferences = v) } },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("수준, 목적, 제약사항을 자유롭게 적으세요.") },
            minLines = 3,
        )

        Section("답변 형식")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FORMAT_CHIPS.keys.forEach { chip ->
                val selected = chip in p.formatChips
                FilterChip(
                    selected = selected,
                    onClick = {
                        vm.updatePersonalization {
                            it.copy(formatChips = if (selected) it.formatChips - chip else it.formatChips + chip)
                        }
                    },
                    label = { Text(chip) },
                )
            }
        }
        OutlinedTextField(
            value = p.customFormat,
            onValueChange = { v -> vm.updatePersonalization { it.copy(customFormat = v) } },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("직접 작성하는 답변 스타일 규칙") },
            minLines = 2,
        )

        TextButton({ showPrompt = !showPrompt }) { Text(if (showPrompt) "최종 시스템 프롬프트 숨기기" else "최종 시스템 프롬프트 보기") }
        if (showPrompt) Hint(PromptBuilder.build(vm.settings, p))
    }

    editing?.let { item ->
        var text by remember(item.id) { mutableStateOf(item.text) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("메모리 수정") },
            text = { OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth()) },
            confirmButton = {
                TextButton(
                    onClick = {
                        vm.updatePersonalization {
                            it.copy(memories = it.memories.map { m -> if (m.id == item.id) m.copy(text = text.trim()) else m })
                        }
                        editing = null
                    },
                    enabled = text.isNotBlank(),
                ) { Text("저장") }
            },
            dismissButton = { TextButton({ editing = null }) { Text("취소") } },
        )
    }
}
