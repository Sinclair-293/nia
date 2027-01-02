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
import com.nodus.app.ChatViewModel
import com.nodus.app.logic.CachePolicy
import com.nodus.app.logic.ReasoningEffort
import com.nodus.app.logic.SearchMode
import com.nodus.app.logic.WebSearch
import com.nodus.app.logic.appliedOption
import com.nodus.app.logic.find
import com.nodus.app.logic.isFree
import com.nodus.app.logic.priceLabel
import com.nodus.app.logic.priceRuleLabel
import com.nodus.app.logic.reasoningLabel
import com.nodus.app.logic.reasoningOptions
import com.nodus.app.logic.searchMode
import com.nodus.app.tr
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun ModelsSection(vm: ChatViewModel) {
    val s = vm.settings
    Section(tr("모델", "Models")) {
        Row(horizontalArrangement = Arrangement.spacedBy(Space.m), verticalAlignment = Alignment.CenterVertically) {
            SoftButton({ vm.refreshModels(manual = true) }, enabled = !vm.loadingModels) { Text(tr("최신 모델 불러오기", "Load latest models")) }
            Meta(modelsStatus(vm))
        }
        vm.modelsError?.let { ErrorText(tr("목록 갱신 실패: $it", "Could not update the list: $it")) }
        ModelRow(vm, tr("주력 모델", "Primary model"), s.primaryModel) { vm.selectModel(it) }
        Toggle(
            tr("자동 모델 전환", "Automatic model switching"),
            tr("오류·응답 거절 시 예비 모델로 자동 전환 (거절된 응답도 과금)", "Switches to the fallback model on errors or refusals (refused answers are also billed)"),
            s.autoFallback,
        ) { v -> vm.updateSettings { it.copy(autoFallback = v) } }
        if (s.autoFallback) ModelRow(vm, tr("예비 모델", "Fallback model"), s.fallbackModel) { vm.selectModel(it, asFallback = true) }
        if (s.autoFallback && vm.primaryInfo?.isFree == true && vm.fallbacks.isNotEmpty()) {
            val names = vm.fallbacks.joinToString(", ") { it.substringAfter('/') }
            Hint(tr(
                "주력 모델이 무료라서 요금이 나오지 않게 무료 모델로만 전환합니다: $names",
                "The primary model is free, so it switches only to free models and nothing is charged: $names",
            ))
        }
        ModelRow(vm, tr("에스컬레이션 모델", "Escalation model"), s.escalationModel) { id -> vm.updateSettings { it.copy(escalationModel = id) } }
        Hint(tr(
            "답변 아래 위쪽 화살표를 누르면 에스컬레이션 모델이 질문과 이전 답변을 함께 받아 검토하고 다시 답합니다. 이때는 추론 강도를 '높음' 이상으로, 최대 응답 토큰을 두 배로 올립니다.",
            "Tap the up arrows under an answer to have the escalation model review your question and the previous answer, then answer again. This raises the reasoning effort to High or above and doubles the maximum response tokens.",
        ))
    }
}

@Composable
fun ReasoningSection(vm: ChatViewModel) {
    val s = vm.settings
    Section(tr("기본 추론 강도", "Default reasoning effort")) {
        val effort = ReasoningEffort.of(s.reasoningEffort)
        val options = reasoningOptions(vm.primaryInfo)
        val applied = appliedOption(vm.primaryInfo, effort)
        // 추론을 지원하지 않는 모델이면 고를 것이 없다. 빈 줄이 간격만 차지하지 않게 한다.
        if (options.isNotEmpty()) Choices {
            options.forEach { (item, label) ->
                Choice(item == applied, { vm.updateSettings { it.copy(reasoningEffort = item.name) } }, label)
            }
        }
        Hint(tr("주력 모델: ", "Primary model: ") + reasoningLabel(vm.primaryInfo, effort))
        vm.fallbacks.firstOrNull()?.let { Hint(tr("예비 모델: ", "Fallback model: ") + reasoningLabel(vm.catalog.find(it), effort)) }
        Hint(tr(
            "강도가 높을수록 어려운 문제에 유리하지만 느리고 비쌉니다. 추론 토큰은 출력 요금이 적용되며 최대 응답 토큰에 포함됩니다.",
            "Higher effort helps with hard problems but is slower and costs more. Reasoning tokens are billed as output and count toward the maximum response tokens.",
        ))
    }
}

@Composable
fun CachingSection(vm: ChatViewModel) {
    val s = vm.settings
    Section(tr("프롬프트 캐싱", "Prompt caching")) {
        Choices {
            CachePolicy.entries.forEach { item ->
                Choice(CachePolicy.of(s.promptCache) == item, { vm.updateSettings { it.copy(promptCache = item.name) } }, item.label)
            }
        }
        Hint(
            when (CachePolicy.of(s.promptCache)) {
                CachePolicy.OFF -> tr(
                    "Claude 모델에 이전 대화를 보낼 때마다 정가를 냅니다.",
                    "You pay full price every time earlier messages are sent to a Claude model.",
                )
                CachePolicy.AUTO -> tr(
                    "직전 질문 후 5분 안에 이어서 물을 때만 이전 대화를 저장합니다.",
                    "Earlier messages are cached only when you follow up within 5 minutes of your last question.",
                )
                CachePolicy.ALWAYS -> tr(
                    "질문할 때마다 저장합니다. 5분 안에 다시 묻지 않으면 저장 요금만큼 더 비쌉니다.",
                    "Caches on every question. If you do not ask again within 5 minutes, it costs more by the cache write fee.",
                )
            },
        )
        Hint(tr(
            "Claude 모델에 적용 · 저장할 때 입력 요금 1.25배, 다시 읽을 때 0.1배 이하 · 웹 검색이 '항상'이면 검색하는 요청에는 쓰지 않음 · 다른 모델은 제공사가 정한 방식을 따름",
            "For Claude models · caching costs 1.25x the input price, reading back costs 0.1x or less · when web search is Always, not used for requests that search · other models follow their provider's own method",
        ))
    }
}

@Composable
fun WebSearchSection(vm: ChatViewModel) {
    val mode = vm.settings.searchMode
    Section(tr("웹 검색", "Web search")) {
        Choices {
            SearchMode.entries.forEach { item ->
                Choice(mode == item, { vm.updateSettings { it.copy(webSearch = item.name) } }, item.label)
            }
        }
        Hint(
            when (mode) {
                SearchMode.OFF -> tr("모델이 학습한 내용으로만 답합니다.", "Answers only from what the model learned in training.")
                SearchMode.AUTO -> tr(
                    "모델이 필요하다고 판단할 때만 질문당 최대 ${WebSearch.MAX_SEARCHES}번 검색합니다. 모델이 안다고 여기면 검색하지 않을 수 있습니다.",
                    "Searches only when the model decides it is needed, up to ${WebSearch.MAX_SEARCHES} times per question. It may not search if it believes it already knows.",
                )
                SearchMode.ALWAYS -> tr(
                    "질문할 때마다 1번 검색합니다. 최신 정보가 꼭 필요할 때 고르세요.",
                    "Searches once for every question. Choose this when you must have up-to-date information.",
                )
            },
        )
        if (mode == SearchMode.AUTO && !vm.searchesByTool) {
            Hint(tr(
                "지금 고른 주력·예비 모델 중에 도구를 지원하지 않는 모델이 있어 '항상'처럼 질문마다 검색합니다.",
                "One of your primary or fallback models does not support tools, so it searches on every question, like Always.",
            ))
        }
        Hint(tr(
            "검색 비용은 별도이며, 읽은 검색 결과만큼 입력 요금이 늘어납니다. 검색어는 검색 회사에도 전달됩니다.",
            "Searches are billed separately, and the results that are read add to your input cost. Search queries are also sent to a search company.",
        ))
    }
}

@Composable
fun AnswerQualitySection(vm: ChatViewModel) {
    val s = vm.settings
    Section(tr("답변 품질", "Answer quality")) {
        Toggle(
            tr("환각 방지 엄격 모드", "Strict anti-hallucination mode"),
            tr("추측 금지 지침 추가 · temperature 0.05, top_p 0.3 적용", "Adds a no-guessing instruction · uses temperature 0.05 and top_p 0.3") +
                if (vm.primaryInfo?.sampling == false) tr(
                    " (현재 주력 모델은 두 값을 지원하지 않아 지침만 적용)",
                    " (the current primary model does not support these two values, so only the instruction applies)",
                ) else "",
            s.strictMode,
        ) { v -> vm.updateSettings { it.copy(strictMode = v) } }
        Toggle(
            tr("연구 컨텍스트 추가", "Add research context"),
            tr("보안 교육·방어 학습 목적임을 시스템 프롬프트에 명시", "States in the system prompt that the purpose is security education and learning defense"),
            s.researchFraming,
        ) { v -> vm.updateSettings { it.copy(researchFraming = v) } }
        Row {
            Text("Temperature", Modifier.weight(1f), fontWeight = FontWeight.Medium)
            Text(if (s.strictMode) tr(
                "0.05 (엄격 모드)",
                "0.05 (strict mode)",
            ) else String.format(Locale.US, "%.2f", s.temperature), fontFamily = JetBrainsMono, fontSize = TextSize.lead)
        }
        Slider(
            value = s.temperature.toFloat(),
            onValueChange = { v -> vm.updateSettings { it.copy(temperature = (v * 20).roundToInt() / 20.0) } },
            valueRange = 0f..2f,
            enabled = !s.strictMode,
        )
        NumberField(tr("최대 응답 토큰 (0 = 제한 없음)", "Maximum response tokens (0 = no limit)"), s.maxTokens.toString(), Modifier.fillMaxWidth()) { text ->
            text.toIntOrNull()?.takeIf { it >= 0 }?.let { v -> vm.updateSettings { it.copy(maxTokens = v) } } != null
        }
    }
}

@Composable
fun ModelRow(vm: ChatViewModel, label: String, slug: String, keyOnly: Boolean = false, onSelect: (String) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = Space.l), verticalArrangement = Arrangement.spacedBy(Space.s)) {
            Hint(label)
            ModelName(slug.ifEmpty { tr("선택 안 함", "Not selected") }, size = TextSize.lead)
            val info = vm.modelInfo(slug)
            when {
                info?.chat == false -> ErrorText(tr("채팅용이 아니어서 쓸 수 없는 모델입니다.", "This is not a chat model and cannot be used."))
                info != null -> {
                    Meta(priceLabel(info), maxLines = 2)
                    priceRuleLabel(info)?.let { rules -> Meta(rules, maxLines = 6) }
                    if (info.special) ErrorText(tr(
                        "정해진 작업 전용 모델이라 대화에 답하지 못할 수 있습니다.",
                        "This model is built for one specific task and may not answer in a chat.",
                    ))
                    if (vm.againstPolicy(slug)) ErrorText(tr(
                        "대화를 보관하지 않는 제공사가 없습니다. 다른 모델로 변경하세요.",
                        "No provider offers this model without retaining chats. Change to another model.",
                    ))
                    if (info.expires.isNotEmpty()) {
                        ErrorText(tr("${info.expires} 종료 예정 · 다른 모델로 변경하세요.", "Ends ${info.expires} · change to another model."))
                    }
                }
                vm.isGone(slug) -> ErrorText(tr("등록을 지운 AI 서버의 모델입니다. 다른 모델을 고르세요.", "This model's AI server was removed. Choose another model."))
                vm.openRouterListed && slug.isNotEmpty() && vm.directProvider(slug) == null ->
                    ErrorText(tr("OpenRouter 목록에 없는 모델입니다.", "This model is not in the OpenRouter list."))
            }
        }
        Box {
            var open by remember { mutableStateOf(false) }
            SoftButton({ open = true }) { Text(tr("변경", "Change")) }
            ModelDropdown(vm, open, slug, { open = false }, keyOnly, onSelect = onSelect)
        }
    }
}
