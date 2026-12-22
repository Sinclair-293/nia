package com.nodus.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nodus.app.ChatViewModel
import com.nodus.app.logic.CachePolicy
import com.nodus.app.logic.ReasoningEffort
import com.nodus.app.logic.SearchMode
import com.nodus.app.logic.WebSearch
import com.nodus.app.logic.appliedOption
import com.nodus.app.logic.find
import com.nodus.app.logic.priceLabel
import com.nodus.app.logic.priceRuleLabel
import com.nodus.app.logic.reasoningLabel
import com.nodus.app.logic.reasoningOptions
import com.nodus.app.logic.searchMode
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun ModelsSection(vm: ChatViewModel) {
    val s = vm.settings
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
        ModelRow(vm, "에스컬레이션 모델", s.escalationModel) { id -> vm.updateSettings { it.copy(escalationModel = id) } }
        Hint("답변 아래 위쪽 화살표를 누르면 에스컬레이션 모델이 질문과 이전 답변을 함께 받아 검토하고 다시 답합니다. 이때는 추론 강도를 '높음' 이상으로, 최대 응답 토큰을 두 배로 올립니다.")
    }
}

@Composable
fun ReasoningSection(vm: ChatViewModel) {
    val s = vm.settings
    Section("기본 추론 강도") {
        val effort = ReasoningEffort.of(s.reasoningEffort)
        val options = reasoningOptions(vm.primaryInfo)
        val applied = appliedOption(vm.primaryInfo, effort)
        Choices {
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
}

@Composable
fun CachingSection(vm: ChatViewModel) {
    val s = vm.settings
    Section("프롬프트 캐싱") {
        Choices {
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
        Hint("Claude 모델에 적용 · 저장할 때 입력 요금 1.25배, 다시 읽을 때 0.1배 이하 · 웹 검색이 '항상'이면 쓰지 않음 · 다른 모델은 제공사가 정한 방식을 따름")
    }
}

@Composable
fun WebSearchSection(vm: ChatViewModel) {
    val mode = vm.settings.searchMode
    Section("웹 검색") {
        Choices {
            SearchMode.entries.forEach { item ->
                Choice(mode == item, { vm.updateSettings { it.copy(webSearch = item.name) } }, item.label)
            }
        }
        Hint(
            when (mode) {
                SearchMode.OFF -> "모델이 학습한 내용으로만 답합니다."
                SearchMode.AUTO -> "모델이 필요하다고 판단할 때만 질문당 최대 ${WebSearch.MAX_SEARCHES}번 검색합니다. 모델이 안다고 여기면 검색하지 않을 수 있습니다."
                SearchMode.ALWAYS -> "질문할 때마다 1번 검색합니다. 최신 정보가 꼭 필요할 때 고르세요."
            },
        )
        if (mode == SearchMode.AUTO && !vm.searchesByTool) {
            Hint("지금 고른 주력·예비 모델 중에 도구를 지원하지 않는 모델이 있어 '항상'처럼 질문마다 검색합니다.")
        }
        Hint("검색 비용은 별도이며, 읽은 검색 결과만큼 입력 요금이 늘어납니다. 검색어는 검색 회사에도 전달됩니다.")
    }
}

@Composable
fun AnswerQualitySection(vm: ChatViewModel) {
    val s = vm.settings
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
}

@Composable
private fun ModelRow(vm: ChatViewModel, label: String, slug: String, onSelect: (String) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Hint(label)
            ModelName(slug.ifEmpty { "선택 안 함" }, size = 15.sp)
            val info = vm.modelInfo(slug)
            when {
                info?.media == true -> ErrorText("그림·음성·영상을 만드는 모델은 지원하지 않습니다.")
                info != null -> {
                    Meta(priceLabel(info), maxLines = 2)
                    priceRuleLabel(info)?.let { rules -> Meta(rules, maxLines = 6) }
                    if (vm.againstPolicy(slug)) ErrorText("대화를 보관하지 않는 제공사가 없습니다. 다른 모델로 변경하세요.")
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
