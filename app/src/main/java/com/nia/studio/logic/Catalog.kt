package com.nia.studio.logic

import com.nia.studio.data.ModelInfo
import java.util.Locale

/** 공백으로 나눈 모든 키워드가 이름이나 ID에 들어 있는 모델만 남긴다. 바로 쓸 수 있는 모델이 먼저 온다. */
fun searchModels(models: List<ModelInfo>, query: String): List<ModelInfo> {
    val words = query.lowercase(Locale.ROOT).split(Regex("\\s+")).filter { it.isNotEmpty() }
    return models.filter { model ->
        val target = "${model.id} ${model.name}".lowercase(Locale.ROOT)
        words.all { it in target }
    }.sortedBy { if (!it.chat) 2 else if (it.restricted) 1 else 0 }
}

/** 룰렛이 고를 수 있는 모델: 지금 쓸 수 있는 채팅 모델 전부에서 현재 모델과 곧 종료될 모델을 뺀다. */
fun rouletteCandidates(models: List<ModelInfo>, current: String): List<ModelInfo> =
    models.filter { it.chat && !it.restricted && it.expires.isEmpty() && it.id != current }

fun List<ModelInfo>.find(slug: String): ModelInfo? =
    slug.trim().removeSuffix(":online").let { id -> firstOrNull { it.id == id } }

/** 100만 토큰당 가격 표시 */
fun priceLabel(model: ModelInfo): String {
    val input = model.promptPrice
    val output = model.completionPrice
    return when {
        input == null || output == null -> "가격 변동"
        input == 0.0 && output == 0.0 -> if (model.chat) "무료" else "토큰 외 단위 과금 또는 무료"
        else -> "입력 ${perMillion(input)} / 출력 ${perMillion(output)} (100만 토큰)"
    }
}

/** 종료 예정일이 있으면 "26-12-31 종료 · " */
fun expiryLabel(model: ModelInfo): String =
    if (model.expires.isEmpty()) "" else "${model.expires.removePrefix("20")} 종료 · "

private fun perMillion(price: Double): String {
    val value = price * 1_000_000
    return if (value > 0 && value < 0.1) String.format(Locale.US, "$%.3f", value)
    else String.format(Locale.US, "$%.2f", value)
}

fun contextLabel(tokens: Int): String = when {
    tokens >= 1_000_000 -> String.format(Locale.US, "%.1fM", tokens / 1_000_000.0).replace(".0M", "M")
    tokens >= 1000 -> "${tokens / 1000}K"
    else -> "$tokens"
}

/**
 * OpenRouter는 선불 크레딧에서 max_tokens까지 포함한 최대 비용을 미리 확보하므로,
 * 쓸 수 있는 금액에 맞춰 max_tokens를 줄여야 잔액이 남았는데도 402가 나는 일을 피할 수 있다.
 */
object SpendPlanner {
    const val MIN_OUTPUT = 256

    /** 토큰 수가 어림값이라 입력 비용에 두는 여유 */
    private const val INPUT_MARGIN = 1.2

    sealed interface Plan {
        /** maxTokens가 null이면 보내지 않는다. limited는 금액 때문에 줄였다는 뜻이다. */
        data class Send(val maxTokens: Int?, val limited: Boolean) : Plan
        data object Insufficient : Plan
    }

    /**
     * @param requested 사용자가 정한 상한(0이면 없음)
     * @param available 쓸 수 있는 금액. 모르면 null
     */
    fun plan(requested: Int, models: List<ModelInfo?>, inputTokens: Int, available: Double?): Plan {
        val known = models.filterNotNull()
        // 입력과 답변의 합이 컨텍스트를 넘으면 요청이 거부된다. 입력만으로 넘칠 것 같으면 어림값이므로 서버의 판단에 맡긴다.
        val room = known.mapNotNull { it.contextLength.takeIf { size -> size > 0 } }.minOrNull()
            ?.let { it - (inputTokens * INPUT_MARGIN).toInt() }?.takeIf { it >= MIN_OUTPUT }
        val modelMax = (known.mapNotNull { it.maxOutput } + listOfNotNull(room)).minOrNull()
        val wanted = listOfNotNull(requested.takeIf { it > 0 }, modelMax).minOrNull()
        val asIs = Plan.Send(if (requested > 0) wanted else null, limited = false)
        val price = known.mapNotNull { it.completionPrice }.maxOrNull() ?: return asIs
        val inputPrice = known.mapNotNull { it.promptPrice }.maxOrNull() ?: return asIs
        if (available == null) return asIs
        val left = available - inputTokens * INPUT_MARGIN * inputPrice
        if (left < 0) return Plan.Insufficient
        if (price == 0.0) return asIs
        val affordable = (left / price).coerceAtMost(Int.MAX_VALUE.toDouble()).toInt()
        return when {
            wanted != null && affordable >= wanted -> asIs
            affordable < MIN_OUTPUT -> Plan.Insufficient
            else -> Plan.Send(affordable, limited = true)
        }
    }
}
