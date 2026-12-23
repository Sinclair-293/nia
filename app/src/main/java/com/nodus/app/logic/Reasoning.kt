package com.nodus.app.logic

import com.nodus.app.data.ModelInfo
import com.nodus.app.tr

/** OpenRouter의 reasoning.effort 값. 약한 순서로 둔다. */
enum class ReasoningEffort(val slug: String, private val ko: String, private val en: String) {
    AUTO("", "자동", "Auto"),
    NONE("none", "끄기", "Off"),
    MINIMAL("minimal", "최소", "Minimal"),
    LOW("low", "낮음", "Low"),
    MEDIUM("medium", "보통", "Medium"),
    HIGH("high", "높음", "High"),
    XHIGH("xhigh", "매우 높음", "Very high"),
    MAX("max", "최대", "Max");

    val label: String get() = tr(ko, en)

    companion object {
        val LEVELS = entries.filter { it >= MINIMAL }

        fun of(name: String): ReasoningEffort = entries.firstOrNull { it.name == name } ?: AUTO
        fun ofSlug(slug: String): ReasoningEffort? = entries.firstOrNull { it != AUTO && it.slug == slug }
    }
}

/** 요청에 실제로 넣을 추론 설정 */
sealed interface ReasoningChoice {
    /** 아무것도 보내지 않아 모델 기본값을 따른다. */
    data object Default : ReasoningChoice

    /** 강도를 고를 수 없는 모델의 추론을 켠다. */
    data object On : ReasoningChoice
    data class Effort(val effort: ReasoningEffort) : ReasoningChoice
}

/**
 * 원하는 강도를 모델이 받는 값으로 맞춘다. 없는 강도는 가장 가까운 값으로 바꾸고, 거리가 같으면 비용이 적은 쪽을 고른다.
 * 추론이 필수인 모델은 none을 거절하므로 가장 약한 강도를 쓴다.
 */
fun reasoningFor(model: ModelInfo?, wanted: ReasoningEffort): ReasoningChoice {
    val support = model?.reasoning
    if (support == null || wanted == ReasoningEffort.AUTO) return ReasoningChoice.Default
    val levels = support.efforts.mapNotNull { ReasoningEffort.ofSlug(it) }.filter { it != ReasoningEffort.NONE }.sorted()
    return when {
        wanted == ReasoningEffort.NONE && !support.mandatory -> ReasoningChoice.Effort(ReasoningEffort.NONE)
        levels.isNotEmpty() -> ReasoningChoice.Effort(levels.minBy { kotlin.math.abs(it.ordinal - wanted.ordinal) })
        support.mandatory -> ReasoningChoice.Default
        else -> ReasoningChoice.On
    }
}

/**
 * 나누거나 계획하는 호출에 쓸 강도. 이때는 답을 끝까지 받아야 다음으로 넘어가므로, 채팅의 강도가 높아도 약하게 부른다.
 * @param careful 결과를 읽고 정하는 일이라 조금은 생각해야 하는지. 강도를 고를 수 없는 모델이면 켜면 길게 생각하므로 끈다.
 */
fun quickEffort(model: ModelInfo?, usual: ReasoningEffort, careful: Boolean): ReasoningEffort {
    val adjustable = model?.reasoning?.efforts.orEmpty().any { slug -> ReasoningEffort.ofSlug(slug).let { it != null && it != ReasoningEffort.NONE } }
    val quick = if (careful && adjustable) ReasoningEffort.LOW else ReasoningEffort.NONE
    return if (usual == ReasoningEffort.AUTO) quick else minOf(usual, quick)
}

/** 이 모델에서 고를 수 있는 값과 표시할 이름. 조절할 수 없는 모델이면 비어 있다. */
fun reasoningOptions(model: ModelInfo?): List<Pair<ReasoningEffort, String>> {
    val support = model?.reasoning ?: return emptyList()
    val levels = support.efforts.mapNotNull { ReasoningEffort.ofSlug(it) }.filter { it != ReasoningEffort.NONE }.distinct().sorted()
    if (levels.isEmpty() && support.mandatory) return emptyList()
    return buildList {
        add(ReasoningEffort.AUTO to ReasoningEffort.AUTO.label)
        if (!support.mandatory) add(ReasoningEffort.NONE to ReasoningEffort.NONE.label)
        // 강도 구분이 없는 모델은 켜기만 고를 수 있다. OpenRouter는 켜기를 medium으로 처리한다.
        if (levels.isEmpty()) add(ReasoningEffort.MEDIUM to tr("켜기", "On")) else levels.forEach { add(it to it.label) }
    }
}

/** 저장된 강도가 이 모델에서 어느 선택지로 적용되는지 */
fun appliedOption(model: ModelInfo?, wanted: ReasoningEffort): ReasoningEffort = when (val choice = reasoningFor(model, wanted)) {
    ReasoningChoice.Default -> ReasoningEffort.AUTO
    ReasoningChoice.On -> ReasoningEffort.MEDIUM
    is ReasoningChoice.Effort -> choice.effort
}

/** 설정 화면에 보여 줄, 이 모델에 실제로 적용되는 값 */
fun reasoningLabel(model: ModelInfo?, wanted: ReasoningEffort): String {
    val support = model?.reasoning ?: return if (model == null) tr(
        "모델 정보 없음 (기본값 사용)",
        "No model information (uses the default)",
    ) else tr("추론 미지원", "Reasoning not supported")
    return when (val choice = reasoningFor(model, wanted)) {
        ReasoningChoice.On -> tr("켜짐 (강도 구분 없음)", "On (no effort levels)")
        is ReasoningChoice.Effort -> choice.effort.label + when {
            choice.effort == wanted -> ""
            wanted == ReasoningEffort.NONE -> tr(" (끄기 미지원 모델)", " (this model cannot turn it off)")
            else -> tr(" (가장 가까운 강도 적용)", " (closest supported level)")
        }
        ReasoningChoice.Default -> when {
            wanted != ReasoningEffort.AUTO -> tr("항상 켜짐 (조절 미지원)", "Always on (not adjustable)")
            else -> tr("모델 기본값", "Model default") + (ReasoningEffort.ofSlug(support.defaultEffort)?.let { " (${it.label})" } ?: "")
        }
    }
}
