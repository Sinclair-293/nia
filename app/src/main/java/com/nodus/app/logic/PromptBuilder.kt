package com.nodus.app.logic

import com.nodus.app.data.AppSettings
import com.nodus.app.data.Personalization
import com.nodus.app.data.PresetMode

/** 답변 형식 빠른 선택 칩: 표시 이름 -> 프롬프트에 들어갈 규칙 */
val FORMAT_CHIPS: Map<String, String> = linkedMapOf(
    "핵심 요약 + 코드 우선" to "핵심 요약과 코드를 먼저 제시하고 설명은 그 뒤에 둔다.",
    "서론/인사말 생략" to "서론, 인사말, 맺음말을 쓰지 않고 바로 본론으로 들어간다.",
    "단계별 상세 해설" to "중간 단계를 생략하지 않고 순서대로 자세히 해설한다.",
    "표(Table) 비교 중심" to "비교할 수 있는 내용은 마크다운 표로 정리한다.",
    "음슴체/간결체" to "문장은 음슴체(~함, ~임)로 간결하게 쓴다.",
)

object PromptBuilder {
    const val STRICT_RULE =
        "절대 존재하지 않는 함수, 어셈블리 명령어, 메모리 오프셋, 라이브러리 스펙을 추측해서 지어내지 마라. " +
            "확실한 근거가 없으면 반드시 '[검증 필요: 정보 부족]'이라고 명시하고 검증 방법만 제시하라."

    const val RESEARCH_RULE =
        "이 대화는 합법적인 보안 교육과 방어 원리 학습을 목적으로 한다. " +
            "실습은 CTF, 워게임, 사용자 본인이 소유하거나 명시적으로 허가받은 환경을 전제로 하며, " +
            "공격 원리를 설명할 때는 탐지 및 방어 방법도 함께 다룬다."

    fun modePrompt(settings: AppSettings): String {
        val mode = PresetMode.of(settings.mode)
        return settings.promptOverrides[mode.name]?.takeIf { it.isNotBlank() } ?: mode.prompt
    }

    fun build(settings: AppSettings, personal: Personalization): String = buildList {
        add(modePrompt(settings))
        if (settings.researchFraming) add("[학습/연구 컨텍스트]\n$RESEARCH_RULE")
        if (personal.enabled) {
            val memories = personal.memories.map { it.text.trim() }.filter { it.isNotEmpty() }
            if (memories.isNotEmpty()) {
                add("[사용자 장기 메모리]\n" + memories.joinToString("\n") { "- $it" })
            }
            if (personal.preferences.isNotBlank()) {
                add("[사용자 선호사항]\n" + personal.preferences.trim())
            }
            val rules = personal.formatChips.mapNotNull { FORMAT_CHIPS[it] } +
                listOf(personal.customFormat.trim()).filter { it.isNotEmpty() }
            if (rules.isNotEmpty()) {
                add("[답변 형식 규칙]\n" + rules.joinToString("\n") { "- $it" })
            }
        }
        WebSearch.rule(settings.searchMode)?.let { add("[웹 검색]\n$it") }
        if (settings.strictMode) add("[엄격한 사실 검증]\n$STRICT_RULE")
    }.joinToString("\n\n")
}
