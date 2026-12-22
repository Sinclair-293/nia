package com.nia.studio.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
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
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.nia.studio.ChatViewModel
import com.nia.studio.Screen
import com.nia.studio.data.MemoryItem
import com.nia.studio.data.PdfEngine
import com.nia.studio.data.PresetMode
import com.nia.studio.logic.FORMAT_CHIPS
import com.nia.studio.logic.PromptBuilder
import com.nia.studio.logic.ReasoningEffort
import com.nia.studio.logic.appliedOption
import com.nia.studio.logic.find
import com.nia.studio.logic.formatUsd
import com.nia.studio.logic.priceLabel
import com.nia.studio.logic.priceRuleLabel
import com.nia.studio.logic.reasoningLabel
import com.nia.studio.logic.reasoningOptions
import java.util.Locale
import kotlin.math.roundToInt

@Composable
private fun FullScreen(title: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    BackHandler(onBack = onClose)
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClose) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "뒤로") }
                Text(title, fontSize = 18.sp)
            }
            HorizontalDivider()
            Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), Alignment.TopCenter) {
                Column(
                    Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    content = content,
                )
            }
        }
    }
}

@Composable
private fun Section(title: String) =
    Text(title, Modifier.padding(top = 6.dp), color = Palette.Highlight, fontWeight = FontWeight.Bold)

@Composable
private fun Hint(text: String) = Text(text, fontSize = 12.sp, lineHeight = 17.sp, color = Palette.Muted)

@Composable
private fun Toggle(title: String, description: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title)
            Hint(description)
        }
        Switch(
            checked,
            onChange,
            colors = SwitchDefaults.colors(checkedTrackColor = Palette.Accent, checkedThumbColor = Palette.OnAccent),
        )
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

@Composable
private fun ModelRow(vm: ChatViewModel, label: String, slug: String, onSelect: (String) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Hint(label)
            Text(slug.ifEmpty { "선택 안 함" })
            val info = vm.catalog.find(slug)
            when {
                info != null -> {
                    Hint(priceLabel(info))
                    priceRuleLabel(info)?.let { rules -> Hint(rules) }
                    if (info.expires.isNotEmpty()) {
                        Text("${info.expires}에 종료될 모델입니다. 다른 모델로 바꾸세요.", color = Palette.Error, fontSize = 12.sp)
                    }
                }
                vm.catalog.isNotEmpty() && slug.isNotEmpty() ->
                    Text("OpenRouter 목록에 없는 모델입니다.", color = Palette.Error, fontSize = 12.sp)
            }
        }
        Box {
            var open by remember { mutableStateOf(false) }
            OutlinedButton({ open = true }) { Text("변경") }
            ModelDropdown(vm, open, slug, { open = false }, onSelect)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(vm: ChatViewModel) {
    val s = vm.settings
    var changingKey by remember { mutableStateOf(false) }
    val openTopUp = rememberTopUp()

    FullScreen("설정", { vm.screen = Screen.CHAT }) {
        Section("API 키")
        if (s.apiKey.isBlank() || changingKey) {
            ApiKeyForm(vm, onSaved = { changingKey = false })
        } else {
            Text("등록됨 (…${s.apiKey.takeLast(4)})")
        }
        if (s.apiKey.isNotBlank()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ changingKey = !changingKey }) { Text(if (changingKey) "취소" else "변경") }
                OutlinedButton(vm::removeApiKey) { Text("삭제") }
            }
        }

        Section("선불 크레딧")
        Text(
            vm.balance?.let { (if (it.isKeyLimit) "키 한도 잔여 " else "잔액 ") + formatUsd(it.remaining) } ?: "잔액 확인 안 됨",
        )
        vm.balanceError?.let { Text("잔액 조회 실패: $it", color = Palette.Error, fontSize = 12.sp) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(vm::refreshBalance) { Text("새로고침") }
            OutlinedButton(openTopUp) { Text("충전") }
        }
        Hint("잔액에 맞춰 답변 길이를 자동으로 제한하고, 잔액이 모자라면 보내지 않습니다.")

        Section("GitHub 연동")
        GitHubForm(vm)

        Section("모델")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton({ vm.refreshModels(manual = true) }, enabled = !vm.loadingModels) { Text("최신 모델 불러오기") }
            Hint(modelsStatus(vm))
        }
        vm.modelsError?.let { Text("목록 갱신 실패. $it", color = Palette.Error, fontSize = 12.sp) }
        ModelRow(vm, "주력 모델", s.primaryModel) { vm.selectModel(it) }
        Toggle(
            "자동 모델 전환",
            "오류나 거절 응답이 나오면 예비 모델로 전환합니다. 거절된 응답도 과금됩니다.",
            s.autoFallback,
        ) { v -> vm.updateSettings { it.copy(autoFallback = v) } }
        if (s.autoFallback) ModelRow(vm, "예비 모델", s.fallbackModel) { vm.selectModel(it, asFallback = true) }

        Section("기본 추론 강도")
        val effort = ReasoningEffort.of(s.reasoningEffort)
        val options = reasoningOptions(vm.primaryInfo)
        val applied = appliedOption(vm.primaryInfo, effort)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { (item, label) ->
                FilterChip(item == applied, { vm.updateSettings { it.copy(reasoningEffort = item.name) } }, { Text(label) })
            }
        }
        Hint("주력 모델: " + reasoningLabel(vm.primaryInfo, effort))
        if (s.autoFallback && s.fallbackModel.isNotBlank()) {
            Hint("예비 모델: " + reasoningLabel(vm.catalog.find(s.fallbackModel), effort))
        }
        Hint("강할수록 어려운 문제에 유리하지만 느리고 비쌉니다. 추론 토큰은 출력 요금으로 과금되고 최대 응답 토큰에 포함됩니다.")

        Section("사용 한도")
        Text("오늘 ${formatUsd(vm.usage.today)} · 누적 ${formatUsd(vm.usage.total)} (이 앱에서 사용한 금액)")
        Toggle(
            "한도 잠금",
            "한도에 도달하면 전송을 차단하고, 남은 한도에 맞춰 답변 길이를 제한합니다.",
            s.budgetLock,
        ) { v -> vm.updateSettings { it.copy(budgetLock = v) } }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumberField("일일 한도 ($)", s.dailyLimit.toString(), Modifier.weight(1f)) { text ->
                parseLimit(text)?.let { v -> vm.updateSettings { it.copy(dailyLimit = v) } } != null
            }
            NumberField("누적 한도 ($)", s.totalLimit.toString(), Modifier.weight(1f)) { text ->
                parseLimit(text)?.let { v -> vm.updateSettings { it.copy(totalLimit = v) } } != null
            }
        }
        Hint("0이면 검사하지 않습니다. 일일 사용량은 자정에 초기화됩니다.")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(vm::resetTodayUsage) { Text("오늘 사용량 초기화") }
            OutlinedButton(vm::resetTotalUsage) { Text("누적 사용량 초기화") }
        }

        Section("답변 품질")
        Toggle(
            "환각 방지 엄격 모드",
            "추측 금지 지침을 추가하고 temperature 0.05, top_p 0.3을 적용합니다." +
                if (vm.primaryInfo?.sampling == false) " 현재 주력 모델은 이 두 값을 지원하지 않아 지침만 적용됩니다." else "",
            s.strictMode,
        ) { v -> vm.updateSettings { it.copy(strictMode = v) } }
        Toggle(
            "연구 컨텍스트 추가",
            "합법적인 보안 교육과 방어 원리 학습이 목적임을 시스템 프롬프트에 추가합니다.",
            s.researchFraming,
        ) { v -> vm.updateSettings { it.copy(researchFraming = v) } }
        Toggle(
            "웹 검색",
            "검색 비용이 추가됩니다.",
            s.webSearch,
        ) { v -> vm.updateSettings { it.copy(webSearch = v) } }
        Text("Temperature: ${String.format(Locale.US, "%.2f", s.temperature)}" + if (s.strictMode) " (엄격 모드: 0.05)" else "")
        Slider(
            value = s.temperature.toFloat(),
            onValueChange = { v -> vm.updateSettings { it.copy(temperature = (v * 20).roundToInt() / 20.0) } },
            valueRange = 0f..2f,
            enabled = !s.strictMode,
        )
        NumberField("최대 응답 토큰 (0 = 제한 없음)", s.maxTokens.toString(), Modifier.fillMaxWidth()) { text ->
            text.toIntOrNull()?.takeIf { it >= 0 }?.let { v -> vm.updateSettings { it.copy(maxTokens = v) } } != null
        }

        Section("PDF 처리")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PdfEngine.entries.forEach { item ->
                FilterChip(s.pdfEngine == item.name, { vm.updateSettings { it.copy(pdfEngine = item.name) } }, { Text(item.label) })
            }
        }
        Hint("자동: 모델이 PDF를 직접 읽지 못하면 유료 OCR(1,000쪽당 $2)을 씁니다. 스캔한 PDF는 무료 텍스트 추출로 읽을 수 없습니다.")

        OutlinedButton({ vm.screen = Screen.MEMORY }) { Text("메모리 및 맞춤 설정") }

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

    FullScreen("메모리 및 맞춤 설정", { vm.screen = Screen.CHAT }) {
        Toggle(
            "맞춤 설정/메모리 전역 적용",
            "아래 내용을 모든 요청의 시스템 프롬프트에 합쳐서 보냅니다.",
            p.enabled,
        ) { v -> vm.updatePersonalization { it.copy(enabled = v) } }

        Section("장기 메모리")
        p.memories.forEach { item ->
            Surface(contentColor = Palette.Text, border = BorderStroke(1.dp, Palette.Border)) {
                Row(Modifier.fillMaxWidth().padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(item.text, Modifier.weight(1f).padding(vertical = 4.dp), fontSize = 14.sp)
                    IconButton({ editing = item }) { Icon(Icons.Rounded.Edit, "수정") }
                    IconButton({
                        vm.updatePersonalization { it.copy(memories = it.memories.filterNot { m -> m.id == item.id }) }
                    }) { Icon(Icons.Rounded.Delete, "삭제") }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = newItem,
                onValueChange = { newItem = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("기억할 내용") },
            )
            Button(
                onClick = {
                    vm.updatePersonalization { it.copy(memories = it.memories + MemoryItem(text = newItem.trim())) }
                    newItem = ""
                },
                enabled = newItem.isNotBlank(),
                modifier = Modifier.padding(start = 8.dp),
                colors = filledColors(),
            ) { Text("추가") }
        }

        Section("사용자 선호사항")
        OutlinedTextField(
            value = p.preferences,
            onValueChange = { v -> vm.updatePersonalization { it.copy(preferences = v) } },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("수준, 목적, 제약사항") },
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
            placeholder = { Text("추가 규칙") },
            minLines = 2,
        )

        TextButton({ showPrompt = !showPrompt }) { Text(if (showPrompt) "최종 시스템 프롬프트 숨기기" else "최종 시스템 프롬프트 보기") }
        if (showPrompt) Hint(PromptBuilder.build(vm.settings, p))
    }

    editing?.let { item ->
        var text by remember(item.id) { mutableStateOf(item.text) }
        AlertDialog(
            onDismissRequest = { editing = null },
            modifier = Modifier.padding(horizontal = 12.dp).widthIn(max = 520.dp).fillMaxWidth().dialogBorder(),
            properties = DialogProperties(usePlatformDefaultWidth = false),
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
