package com.nodus.app.logic

import com.nodus.app.Language
import com.nodus.app.data.AppSettings
import com.nodus.app.data.Personalization
import com.nodus.app.data.PresetMode
import com.nodus.app.tr

/** 답변 형식 빠른 선택 칩. id는 설정과 백업에 저장되는 값이라 바꾸면 안 된다. 1.17.3까지의 한국어 이름을 그대로 쓴다. */
class FormatChip(val id: String, private val english: String, private val enRule: String, private val koRule: String = enRule) {
    val label: String get() = tr(id, english)

    /** 프롬프트에 들어갈 규칙 */
    val rule: String get() = tr(koRule, enRule)
}

val FORMAT_CHIPS: List<FormatChip> = listOf(
    FormatChip(
        "핵심 요약 + 코드 우선", "Summary + code first",
        "Give the key summary and code first, then the explanation.",
    ),
    FormatChip(
        "서론/인사말 생략", "Skip introductions",
        "Go straight to the point with no introduction, greeting, or closing.",
    ),
    FormatChip(
        "단계별 상세 해설", "Step-by-step detail",
        "Explain in detail and in order without skipping intermediate steps.",
    ),
    FormatChip(
        "표(Table) 비교 중심", "Compare in tables",
        "Put anything that can be compared into a Markdown table.",
    ),
    FormatChip(
        "음슴체/간결체", "Terse style",
        "Write in short, terse sentences.", "Write tersely in 음슴체 (~함, ~임).",
    ),
)

/** 모델에 보내는 지시. 질문마다 다시 전송되므로 같은 뜻에 토큰이 덜 드는 영어로만 적는다. */
object PromptBuilder {
    /** 지시가 영어라 답변도 영어로 나올 수 있어, 화면이 한국어면 답변 언어를 정해 준다. */
    private const val KOREAN_RULE = "Answer in Korean unless asked otherwise."

    val STRICT_RULE: String get() =
        "Never guess or invent functions, assembly instructions, memory offsets, or library specifications that do not exist. " +
            "If you have no solid basis, always write '${tr("[검증 필요: 정보 부족]", "[Needs verification: insufficient information]")}' " +
            "and give only a way to verify it."

    private const val RESEARCH_RULE =
        "This conversation is for lawful security education and learning how defenses work. " +
            "Exercises assume CTFs, wargames, or environments that the user owns or has explicit permission to test, " +
            "and explanations of attack principles also cover how to detect and defend against them."

    /** 정해진 일만 하는 요청의 지시. 답변 언어만 덧붙인다. */
    fun withLanguage(prompt: String): String = if (Language.english) prompt else "$prompt\n\nWrite the text in Korean."

    fun modePrompt(settings: AppSettings): String {
        val mode = PresetMode.of(settings.mode)
        return settings.promptOverrides[mode.name]?.takeIf { it.isNotBlank() } ?: mode.prompt
    }

    fun build(settings: AppSettings, personal: Personalization, autoRun: Boolean = false): String = buildList {
        add(modePrompt(settings))
        if (!Language.english) add(KOREAN_RULE)
        if (settings.researchFraming) add("[Study/research context]\n$RESEARCH_RULE")
        if (personal.enabled) {
            val memories = personal.memories.map { it.text.trim() }.filter { it.isNotEmpty() }
            if (memories.isNotEmpty()) {
                add("[User's long-term memory]\n" + memories.joinToString("\n") { "- $it" })
            }
            if (personal.preferences.isNotBlank()) {
                add("[User preferences]\n" + personal.preferences.trim())
            }
            val rules = personal.formatChips.mapNotNull { id -> FORMAT_CHIPS.firstOrNull { it.id == id }?.rule } +
                listOf(personal.customFormat.trim()).filter { it.isNotEmpty() }
            if (rules.isNotEmpty()) {
                add("[Answer format rules]\n" + rules.joinToString("\n") { "- $it" })
            }
        }
        WebSearch.rule(settings.searchMode)?.let { add("[Web search]\n$it") }
        if (settings.activeSsh != null) add("[SSH]\n${if (autoRun) Ssh.AUTO_RULE else Ssh.RULE}")
        if (settings.strictMode) add("[Strict fact checking]\n$STRICT_RULE")
    }.joinToString("\n\n")
}
