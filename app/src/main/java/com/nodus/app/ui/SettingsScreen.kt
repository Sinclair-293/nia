package com.nodus.app.ui

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.nodus.app.ChatViewModel
import com.nodus.app.Screen
import com.nodus.app.data.MemoryItem
import com.nodus.app.data.PdfEngine
import com.nodus.app.data.PresetMode
import com.nodus.app.logic.FORMAT_CHIPS
import com.nodus.app.logic.PromptBuilder
import com.nodus.app.logic.CachePolicy
import com.nodus.app.logic.ReasoningEffort
import com.nodus.app.logic.appliedOption
import com.nodus.app.logic.find
import com.nodus.app.logic.formatUsd
import com.nodus.app.logic.priceLabel
import com.nodus.app.logic.priceRuleLabel
import com.nodus.app.logic.reasoningLabel
import com.nodus.app.logic.reasoningOptions
import com.nodus.app.net.Provider
import java.util.Locale
import kotlin.math.roundToInt

@Composable
private fun FullScreen(title: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    BackHandler(onBack = onClose)
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding()) {
            Row(Modifier.padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClose) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "뒤로") }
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
private fun Hint(text: String) = Text(text, fontSize = 12.sp, lineHeight = 18.sp, color = Palette.Faint)

@Composable
private fun Toggle(title: String, description: String, checked: Boolean, onChange: (Boolean) -> Unit) {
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
private fun NumberField(label: String, value: String, modifier: Modifier = Modifier, save: (String) -> Boolean) {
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
        supportingText = if (valid) null else ({ Text("저장 안 됨 · 0 이상의 숫자를 입력하세요.") }),
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
    )
}

@Composable
private fun ModelRow(vm: ChatViewModel, label: String, slug: String, onSelect: (String) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Hint(label)
            ModelName(slug.ifEmpty { "선택 안 함" }, size = 15.sp)
            val info = vm.catalog.find(slug)
            when {
                info != null -> {
                    Meta(priceLabel(info), maxLines = 2)
                    priceRuleLabel(info)?.let { rules -> Meta(rules, maxLines = 6) }
                    if (info.expires.isNotEmpty()) {
                        ErrorText("${info.expires} 종료 예정 · 다른 모델로 변경하세요.")
                    }
                }
                vm.catalog.isNotEmpty() && slug.isNotEmpty() && vm.directProvider(slug) == null ->
                    ErrorText("OpenRouter 목록에 없는 모델입니다.")
            }
        }
        Box {
            var open by remember { mutableStateOf(false) }
            SoftButton({ open = true }) { Text("변경") }
            ModelDropdown(vm, open, slug, { open = false }, onSelect)
        }
    }
}

@Composable
private fun ProviderKeyForm(vm: ChatViewModel, provider: Provider) {
    val saved = provider.key(vm.settings)
    var changing by remember { mutableStateOf(false) }
    var key by remember { mutableStateOf("") }
    val error = vm.providerError?.takeIf { it.first == provider }?.second
    DisposableEffect(vm) { onDispose(vm::clearProviderError) }
    if (saved.isEmpty() || changing) {
        Field(
            value = key,
            onValueChange = { key = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("${provider.label} API 키 (${provider.models})") },
            placeholder = { Text(provider.keyHint) },
            singleLine = true,
            isError = error != null,
            supportingText = error?.let { { Text(it) } },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        )
    } else {
        Text("${provider.label} 등록됨 …${saved.takeLast(4)}", fontFamily = JetBrainsMono, fontSize = 14.sp)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (saved.isEmpty() || changing) {
            SoftButton({
                vm.saveProviderKey(provider, key) {
                    key = ""
                    changing = false
                }
            }, enabled = key.isNotBlank() && vm.checkingProvider == null) {
                Text(if (vm.checkingProvider == provider) "확인 중" else "${provider.label} 키 확인 후 저장")
            }
        }
        if (saved.isNotEmpty()) {
            SoftButton({ changing = !changing }) { Text(if (changing) "취소" else "변경") }
            SoftButton({
                changing = false
                vm.removeProviderKey(provider)
            }) { Text("삭제") }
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
        Section("API 키") {
            if (s.apiKey.isBlank() || changingKey) {
                ApiKeyForm(vm, onSaved = { changingKey = false })
            } else {
                Text("등록됨 …${s.apiKey.takeLast(4)}", fontFamily = JetBrainsMono, fontSize = 14.sp)
            }
            if (s.apiKey.isNotBlank()) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SoftButton({ changingKey = !changingKey }) { Text(if (changingKey) "취소" else "변경") }
                    SoftButton(vm::removeApiKey) { Text("삭제") }
                }
            }
        }

        Section("승인 모델용 API 키") {
            Hint("Mythos·Cyber 모델은 제공사의 승인을 받은 조직만 쓸 수 있습니다. 승인받은 조직의 API 키를 등록하면 모델 목록의 잠금이 풀리고, OpenRouter를 거치지 않고 제공사에 직접 연결합니다. 다른 모델은 계속 OpenRouter 키로 연결합니다.")
            Provider.entries.forEach { ProviderKeyForm(vm, it) }
            Hint("요금은 제공사가 청구 · 사용액은 토큰 수와 목록 가격으로 계산한 추정치 · 대화는 그 제공사에만 전송하므로 다른 회사 모델로 자동 전환하거나 AI로 압축하지 않음 · 웹 검색 미지원")
        }

        Section("선불 크레딧") {
            Column {
                Hint(if (vm.balance?.isKeyLimit == true) "키 한도 잔여" else "잔액")
                Text(
                    vm.balance?.let { formatUsd(it.remaining) } ?: "확인 안 됨",
                    fontFamily = JetBrainsMono,
                    fontWeight = FontWeight.Medium,
                    fontSize = 22.sp,
                    lineHeight = 30.sp,
                    color = if (vm.balance?.let { it.remaining <= 0 } == true) Palette.Error else Palette.Text,
                )
            }
            vm.balanceError?.let { ErrorText("잔액 조회 실패: $it" + if (vm.balance != null) " (마지막으로 확인한 잔액 표시)" else "") }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SoftButton(vm::refreshBalance) { Text("새로고침") }
                SoftButton(openTopUp) { Text("충전") }
            }
            Hint("잔액에 맞춰 답변 길이 자동 제한 · 부족하면 전송 차단")
        }

        Section("GitHub 연동") {
            GitHubForm(vm)
        }

        Section("모델") {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                SoftButton({ vm.refreshModels(manual = true) }, enabled = !vm.loadingModels) { Text("최신 모델 불러오기") }
                Meta(modelsStatus(vm))
            }
            vm.modelsError?.let { ErrorText("목록 갱신 실패: $it") }
            ModelRow(vm, "주력 모델", s.primaryModel) { vm.selectModel(it) }
            Toggle(
                "자동 모델 전환",
                "오류·응답 거절 시 예비 모델로 자동 전환 (거절된 응답도 과금)",
                s.autoFallback,
            ) { v -> vm.updateSettings { it.copy(autoFallback = v) } }
            if (s.autoFallback) ModelRow(vm, "예비 모델", s.fallbackModel) { vm.selectModel(it, asFallback = true) }
            ModelRow(vm, "상위 모델", s.escalationModel) { id -> vm.updateSettings { it.copy(escalationModel = id) } }
            Hint("답변 아래 상향 아이콘을 누르면 상위 모델이 질문과 이전 답변을 함께 받아 검토하고 다시 답합니다.")
        }

        Section("알림") {
            val fail = LocalFail.current
            val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
                if (granted) vm.updateSettings { it.copy(notifyDone = true) }
                else fail("알림 권한이 꺼져 있습니다. 시스템 설정에서 Nodus의 알림을 허용하세요.")
            }
            Toggle("답변 완료 알림", "다른 앱을 쓰는 동안 답변이 끝나면 알림 · 답변 내용은 표시하지 않음", s.notifyDone) { on ->
                if (on) permission.launch(Manifest.permission.POST_NOTIFICATIONS) else vm.updateSettings { it.copy(notifyDone = false) }
            }
        }

        Section("기본 추론 강도") {
            val effort = ReasoningEffort.of(s.reasoningEffort)
            val options = reasoningOptions(vm.primaryInfo)
            val applied = appliedOption(vm.primaryInfo, effort)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                options.forEach { (item, label) ->
                    Choice(item == applied, { vm.updateSettings { it.copy(reasoningEffort = item.name) } }, label)
                }
            }
            Hint("주력 모델: " + reasoningLabel(vm.primaryInfo, effort))
            if (s.autoFallback && s.fallbackModel.isNotBlank()) {
                Hint("예비 모델: " + reasoningLabel(vm.catalog.find(s.fallbackModel), effort))
            }
            Hint("강도가 높을수록 어려운 문제에 유리하지만 느리고 비쌉니다. 추론 토큰은 출력 요금이 적용되며 최대 응답 토큰에 포함됩니다.")
        }

        Section("프롬프트 캐싱") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                CachePolicy.entries.forEach { item ->
                    Choice(CachePolicy.of(s.promptCache) == item, { vm.updateSettings { it.copy(promptCache = item.name) } }, item.label)
                }
            }
            Hint(
                when (CachePolicy.of(s.promptCache)) {
                    CachePolicy.OFF -> "Claude 모델에 이전 대화를 보낼 때마다 정가를 냅니다."
                    CachePolicy.AUTO -> "직전 질문 후 5분 안에 이어서 물을 때만 이전 대화를 저장합니다."
                    CachePolicy.ALWAYS -> "질문할 때마다 저장합니다. 5분 안에 다시 묻지 않으면 저장 요금만큼 더 비쌉니다."
                },
            )
            Hint("Claude 모델에 적용 · 저장할 때 입력 요금 1.25배, 다시 읽을 때 0.1배 이하 · 웹 검색 중에는 쓰지 않음 · 다른 모델은 제공사가 정한 방식을 따름")
        }

        Section("사용 한도") {
            Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                listOf("오늘 사용" to vm.usage.today, "누적 사용" to vm.usage.total).forEach { (label, amount) ->
                    Column {
                        Hint(label)
                        Text(formatUsd(amount), fontFamily = JetBrainsMono, fontWeight = FontWeight.Medium, fontSize = 18.sp, lineHeight = 26.sp)
                    }
                }
            }
            Toggle(
                "한도 잠금",
                "한도 도달 시 전송 차단 · 남은 한도에 맞춰 답변 길이 제한",
                s.budgetLock,
            ) { v -> vm.updateSettings { it.copy(budgetLock = v) } }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NumberField("일일 한도 ($)", s.dailyLimit.toString(), Modifier.weight(1f)) { text ->
                    parseLimit(text)?.let { v -> vm.updateSettings { it.copy(dailyLimit = v) } } != null
                }
                NumberField("누적 한도 ($)", s.totalLimit.toString(), Modifier.weight(1f)) { text ->
                    parseLimit(text)?.let { v -> vm.updateSettings { it.copy(totalLimit = v) } } != null
                }
            }
            Hint("이 앱에서 쓴 금액 기준 · 0은 제한 없음 · 일일 사용량은 자정에 초기화")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SoftButton(vm::resetTodayUsage) { Text("오늘 사용량 초기화") }
                SoftButton(vm::resetTotalUsage) { Text("누적 사용량 초기화") }
            }
        }

        Section("답변 품질") {
            Toggle(
                "환각 방지 엄격 모드",
                "추측 금지 지침 추가 · temperature 0.05, top_p 0.3 적용" +
                    if (vm.primaryInfo?.sampling == false) " (현재 주력 모델은 두 값을 지원하지 않아 지침만 적용)" else "",
                s.strictMode,
            ) { v -> vm.updateSettings { it.copy(strictMode = v) } }
            Toggle(
                "연구 컨텍스트 추가",
                "보안 교육·방어 학습 목적임을 시스템 프롬프트에 명시",
                s.researchFraming,
            ) { v -> vm.updateSettings { it.copy(researchFraming = v) } }
            Toggle(
                "웹 검색",
                "최신 정보를 검색해 답변 · 검색 비용 별도",
                s.webSearch,
            ) { v -> vm.updateSettings { it.copy(webSearch = v) } }
            Row {
                Text("Temperature", Modifier.weight(1f), fontWeight = FontWeight.Medium)
                Text(if (s.strictMode) "0.05 (엄격 모드)" else String.format(Locale.US, "%.2f", s.temperature), fontFamily = JetBrainsMono, fontSize = 14.sp)
            }
            Slider(
                value = s.temperature.toFloat(),
                onValueChange = { v -> vm.updateSettings { it.copy(temperature = (v * 20).roundToInt() / 20.0) } },
                valueRange = 0f..2f,
                enabled = !s.strictMode,
            )
            NumberField("최대 응답 토큰 (0 = 제한 없음)", s.maxTokens.toString(), Modifier.fillMaxWidth()) { text ->
                text.toIntOrNull()?.takeIf { it >= 0 }?.let { v -> vm.updateSettings { it.copy(maxTokens = v) } } != null
            }
        }

        Section("PDF 처리") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PdfEngine.entries.forEach { item ->
                    Choice(s.pdfEngine == item.name, { vm.updateSettings { it.copy(pdfEngine = item.name) } }, item.label)
                }
            }
            Hint("자동: PDF를 직접 읽지 못하는 모델은 유료 OCR 사용 (1,000쪽당 $2). 스캔한 PDF는 무료 텍스트 추출로 읽을 수 없습니다.")
        }

        SoftButton({ vm.screen = Screen.MEMORY }, Modifier.fillMaxWidth()) { Text("메모리·맞춤 설정") }

        Section("시스템 프롬프트") {
            val mode = PresetMode.of(s.mode)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PresetMode.entries.forEach { item ->
                    Choice(item == mode, { vm.updateSettings { it.copy(mode = item.name) } }, item.label)
                }
            }
            Field(
                value = s.promptOverrides[mode.name] ?: mode.prompt,
                onValueChange = { v -> vm.updateSettings { it.copy(promptOverrides = it.promptOverrides + (mode.name to v)) } },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("${mode.label} 기본 프롬프트") },
                supportingText = { Text("비워 두면 내장 프롬프트 사용") },
                minLines = 5,
                maxLines = 14,
            )
            if (mode.name in s.promptOverrides) {
                SoftButton({ vm.updateSettings { it.copy(promptOverrides = it.promptOverrides - mode.name) } }) {
                    Text("내장 프롬프트로 복원")
                }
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

    FullScreen("메모리·맞춤 설정", { vm.screen = Screen.CHAT }) {
        Toggle(
            "메모리·맞춤 설정 적용",
            "모든 대화의 시스템 프롬프트에 아래 내용 포함",
            p.enabled,
        ) { v -> vm.updatePersonalization { it.copy(enabled = v) } }

        Section("장기 메모리") {
            p.memories.forEach { item ->
                Surface(color = Palette.Raised, contentColor = Palette.Text, shape = ControlShape) {
                    Row(Modifier.fillMaxWidth().padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(item.text, Modifier.weight(1f).padding(vertical = 10.dp), fontSize = 14.sp)
                        IconButton({ editing = item }) { Icon(Icons.Rounded.Edit, "수정") }
                        IconButton({
                            vm.updatePersonalization { it.copy(memories = it.memories.filterNot { m -> m.id == item.id }) }
                        }) { Icon(Icons.Rounded.Delete, "삭제") }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Field(
                    value = newItem,
                    onValueChange = { newItem = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("기억할 내용") },
                )
                PrimaryButton(
                    onClick = {
                        vm.updatePersonalization { it.copy(memories = it.memories + MemoryItem(text = newItem.trim())) }
                        newItem = ""
                    },
                    enabled = newItem.isNotBlank(),
                    modifier = Modifier.padding(start = 10.dp),
                ) { Text("추가") }
            }
        }

        Section("선호 사항") {
            Field(
                value = p.preferences,
                onValueChange = { v -> vm.updatePersonalization { it.copy(preferences = v) } },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("수준, 목적, 제약사항") },
                minLines = 3,
            )
        }

        Section("답변 형식") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FORMAT_CHIPS.keys.forEach { chip ->
                    val selected = chip in p.formatChips
                    Choice(
                        selected = selected,
                        onClick = {
                            vm.updatePersonalization {
                                it.copy(formatChips = if (selected) it.formatChips - chip else it.formatChips + chip)
                            }
                        },
                        label = chip,
                    )
                }
            }
            Field(
                value = p.customFormat,
                onValueChange = { v -> vm.updatePersonalization { it.copy(customFormat = v) } },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("추가 규칙") },
                minLines = 2,
            )
        }

        TextButton({ showPrompt = !showPrompt }) { Text(if (showPrompt) "최종 프롬프트 숨기기" else "최종 프롬프트 보기") }
        if (showPrompt) Hint(PromptBuilder.build(vm.settings, p))
    }

    editing?.let { item ->
        var text by remember(item.id) { mutableStateOf(item.text) }
        AlertDialog(
            onDismissRequest = { editing = null },
            modifier = Modifier.padding(horizontal = 12.dp).widthIn(max = 520.dp).fillMaxWidth().dialogBorder(),
            properties = DialogProperties(usePlatformDefaultWidth = false),
            shape = DialogShape,
            title = { Text("메모리 수정") },
            text = { Field(text, { text = it }, Modifier.fillMaxWidth()) },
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
