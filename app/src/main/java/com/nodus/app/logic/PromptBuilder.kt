package com.nodus.app.logic

import com.nodus.app.data.AppSettings
import com.nodus.app.data.Personalization
import com.nodus.app.data.PresetMode
import com.nodus.app.tr

/** 답변 형식 빠른 선택 칩. id는 설정과 백업에 저장되는 값이라 바꾸면 안 된다. 1.17.3까지의 한국어 이름을 그대로 쓴다. */
class FormatChip(val id: String, private val english: String, private val koRule: String, private val enRule: String) {
    val label: String get() = tr(id, english)

    /** 프롬프트에 들어갈 규칙 */
    val rule: String get() = tr(koRule, enRule)
}

val FORMAT_CHIPS: List<FormatChip> = listOf(
    FormatChip(
        "핵심 요약 + 코드 우선", "Summary + code first",
        "핵심 요약과 코드를 먼저 제시하고 설명은 그 뒤에 둔다.", "Give the key summary and code first, then the explanation.",
    ),
    FormatChip(
        "서론/인사말 생략", "Skip introductions",
        "서론, 인사말, 맺음말을 쓰지 않고 바로 본론으로 들어간다.", "Go straight to the point with no introduction, greeting, or closing.",
    ),
    FormatChip(
        "단계별 상세 해설", "Step-by-step detail",
        "중간 단계를 생략하지 않고 순서대로 자세히 해설한다.", "Explain in detail and in order without skipping intermediate steps.",
    ),
    FormatChip(
        "표(Table) 비교 중심", "Compare in tables",
        "비교할 수 있는 내용은 마크다운 표로 정리한다.", "Put anything that can be compared into a Markdown table.",
    ),
    FormatChip(
        "음슴체/간결체", "Terse style",
        "문장은 음슴체(~함, ~임)로 간결하게 쓴다.", "Write in short, terse sentences.",
    ),
)

object PromptBuilder {
    val STRICT_RULE: String get() =
        tr(
            "절대 존재하지 않는 함수, 어셈블리 명령어, 메모리 오프셋, 라이브러리 스펙을 추측해서 지어내지 마라. ",
            "Never guess or invent functions, assembly instructions, memory offsets, or library specifications that do not exist. ",
        ) +
            tr(
                "확실한 근거가 없으면 반드시 '[검증 필요: 정보 부족]'이라고 명시하고 검증 방법만 제시하라.",
                "If you have no solid basis, always write '[Needs verification: insufficient information]' and give only a way to verify it.",
            )

    val RESEARCH_RULE: String get() =
        tr("이 대화는 합법적인 보안 교육과 방어 원리 학습을 목적으로 한다. ", "This conversation is for lawful security education and learning how defenses work. ") +
            tr(
                "실습은 CTF, 워게임, 사용자 본인이 소유하거나 명시적으로 허가받은 환경을 전제로 하며, ",
                "Exercises assume CTFs, wargames, or environments that the user owns or has explicit permission to test, ",
            ) +
            tr("공격 원리를 설명할 때는 탐지 및 방어 방법도 함께 다룬다.", "and explanations of attack principles also cover how to detect and defend against them.")

    fun modePrompt(settings: AppSettings): String {
        val mode = PresetMode.of(settings.mode)
        return settings.promptOverrides[mode.name]?.takeIf { it.isNotBlank() } ?: mode.prompt
    }

    fun build(settings: AppSettings, personal: Personalization): String = buildList {
        add(modePrompt(settings))
        if (settings.researchFraming) add(tr("[학습/연구 컨텍스트]\n$RESEARCH_RULE", "[Study/research context]\n$RESEARCH_RULE"))
        if (personal.enabled) {
            val memories = personal.memories.map { it.text.trim() }.filter { it.isNotEmpty() }
            if (memories.isNotEmpty()) {
                add(tr("[사용자 장기 메모리]\n", "[User's long-term memory]\n") + memories.joinToString("\n") { "- $it" })
            }
            if (personal.preferences.isNotBlank()) {
                add(tr("[사용자 선호사항]\n", "[User preferences]\n") + personal.preferences.trim())
            }
            val rules = personal.formatChips.mapNotNull { id -> FORMAT_CHIPS.firstOrNull { it.id == id }?.rule } +
                listOf(personal.customFormat.trim()).filter { it.isNotEmpty() }
            if (rules.isNotEmpty()) {
                add(tr("[답변 형식 규칙]\n", "[Answer format rules]\n") + rules.joinToString("\n") { "- $it" })
            }
        }
        WebSearch.rule(settings.searchMode)?.let { add(tr("[웹 검색]\n$it", "[Web search]\n$it")) }
        if (settings.strictMode) add(tr("[엄격한 사실 검증]\n$STRICT_RULE", "[Strict fact checking]\n$STRICT_RULE"))
    }.joinToString("\n\n")
}
