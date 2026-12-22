package com.nodus.app.logic

import com.nodus.app.data.ModelInfo
import com.nodus.app.tr
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.Locale

/** 공백으로 나눈 모든 키워드가 이름이나 ID에 들어 있는 모델만 남긴다. 바로 쓸 수 있는 모델이 먼저 온다. */
fun searchModels(models: List<ModelInfo>, query: String, newest: Boolean = false): List<ModelInfo> {
    val words = query.lowercase(Locale.ROOT).split(Regex("\\s+")).filter { it.isNotEmpty() }
    return models.filter { model ->
        val target = "${model.id} ${model.name}".lowercase(Locale.ROOT)
        words.all { it in target }
    }.let { found -> if (newest) found.sortedByDescending { it.created } else found }
        .sortedBy { if (!it.chat) 2 else if (it.restricted) 1 else 0 }
}

/** 입력 길이와 지금 시각에 적용되는 토큰당 가격. 가격이 정해지지 않은 모델은 null이다. */
fun ModelInfo.rate(inputTokens: Int, now: ZonedDateTime = ZonedDateTime.now()): Pair<Double, Double>? {
    val utc = now.withZoneSameInstant(ZoneOffset.UTC)
    val time = utc.hour * 100 + utc.minute
    val day = utc.dayOfWeek.name.lowercase(Locale.ROOT)
    val rules = priceRules.filter { rule ->
        val start = rule.start ?: 0
        val end = rule.end?.takeIf { it > 0 } ?: 2400
        val inWindow = if (start < end) time in start until end else time >= start || time < end
        (rule.minTokens == 0 || inputTokens > rule.minTokens) && inWindow && (rule.days.isEmpty() || day in rule.days)
    }
    // OpenRouter는 길이 조건이 없는 규칙을 차례로 적용한 뒤, 길이 조건이 가장 높은 규칙 하나를 적용한다.
    val rule = rules.filter { it.minTokens > 0 }.maxByOrNull { it.minTokens } ?: rules.lastOrNull()
    return if (rule != null) rule.prompt to rule.completion else (promptPrice ?: return null) to (completionPrice ?: return null)
}

/** 입력 길이나 시간대와 상관없이 토큰 요금이 없는 모델 */
val ModelInfo.isFree: Boolean
    get() = promptPrice == 0.0 && completionPrice == 0.0 && priceRules.all { it.prompt == 0.0 && it.completion == 0.0 }

/** 무료 모델을 쓸 때 요청 하나에 함께 보낼 예비 모델 수 */
const val MAX_FALLBACKS = 2

/**
 * 무료 모델이 혼잡할 때 대신 답할 무료 모델. 한 제공사의 모델들은 함께 막히기 쉬워 회사마다 하나만 고른다.
 * 도구 호출 전용 모델은 글로 답하지 못하므로, 추론과 temperature를 지원하는지로 거른다.
 * 도구를 모르는 모델이 섞이면 웹 검색이 질문마다 검색하는 방식으로 바뀌므로 그런 모델도 뺀다.
 */
fun freeFallbacks(models: List<ModelInfo>, primary: String, images: Boolean): List<ModelInfo> {
    fun vendor(id: String) = id.removePrefix("~").substringBefore('/')
    return models.filter {
        it.isFree && it.chat && !it.restricted && it.expires.isEmpty() && it.reasoning != null && it.sampling && it.tools &&
            (!images || it.vision) && !it.id.startsWith("~") && vendor(it.id) != vendor(primary)
    }.sortedWith(compareByDescending<ModelInfo> { it.contextLength }.thenByDescending { it.maxOutput ?: 0 }.thenByDescending { it.created })
        .distinctBy { vendor(it.id) }
}

/**
 * 요청 하나의 요금. 가격을 모르면 null이다.
 * @param cached 입력 중 캐시에서 읽은 토큰
 * @param written 입력 중 캐시에 저장한 토큰
 */
fun ModelInfo.cost(input: Int, output: Int, cached: Int = 0, written: Int = 0): Double? {
    val (prompt, completion) = rate(input) ?: return null
    // 입력 길이나 시간대에 따라 가격이 달라져도 캐시 가격의 비율은 같다.
    fun factor(price: Double?) = if (price != null && promptPrice != null && promptPrice > 0) price / promptPrice else 1.0
    // 캐시 토큰은 입력의 일부다. 응답이 어긋나 더 크게 오면 요금이 음수가 되지 않게 자른다.
    val read = cached.coerceIn(0, input)
    val stored = written.coerceIn(0, input - read)
    val units = (input - read - stored) + read * factor(cacheReadPrice) + stored * factor(cacheWritePrice)
    return units * prompt + output * completion
}

/** 가격이 바뀌는 조건을 알려 준다. 가격이 하나뿐이면 null이다. */
fun priceRuleLabel(model: ModelInfo): String? {
    val tiers = model.priceRules.filter { it.minTokens > 0 }.sortedBy { it.minTokens }.map {
        tr(
            "입력 ${contextLabel(it.minTokens)} 토큰 초과 ${perMillion(it.prompt)} / ${perMillion(it.completion)}",
            "Over ${contextLabel(it.minTokens)} input tokens: ${perMillion(it.prompt)} / ${perMillion(it.completion)}",
        )
    }
    val timed = if (model.priceRules.any { it.start != null || it.days.isNotEmpty() }) listOf(tr(
        "시간대·요일별 요금 상이",
        "Price varies by time or day",
    )) else emptyList()
    return (tiers + timed).joinToString(" · ").ifEmpty { null }
}

/** 룰렛이 고를 수 있는 모델: 지금 쓸 수 있는 채팅 모델 전부에서 현재 모델과 곧 종료될 모델을 뺀다. */
fun rouletteCandidates(models: List<ModelInfo>, current: String): List<ModelInfo> =
    models.filter { it.chat && !it.restricted && it.expires.isEmpty() && it.id != current }

fun List<ModelInfo>.find(slug: String): ModelInfo? =
    slug.trim().removeSuffix(":online").let { id -> firstOrNull { it.id == id } }

/** 지금 시각에 짧은 요청에 적용되는 100만 토큰당 가격 */
fun priceLabel(model: ModelInfo): String {
    val (input, output) = model.rate(0) ?: return tr("가격 변동", "Variable price")
    return when {
        input == 0.0 && output == 0.0 -> if (model.chat) tr("무료", "Free") else tr("토큰 외 단위 과금 또는 무료", "Free or billed by a unit other than tokens")
        else -> tr(
            "입력 ${perMillion(input)} · 출력 ${perMillion(output)} (1M 토큰당)",
            "Input ${perMillion(input)} · Output ${perMillion(output)} (per 1M)",
        )
    }
}

/** 소수 둘째 자리까지는 항상, 그 아래는 0이 아닐 때만 넷째 자리까지 쓴다. */
private fun perMillion(price: Double): String {
    val text = String.format(Locale.US, "%.4f", price * 1_000_000)
    return "$" + text.dropLast(2) + text.takeLast(2).trimEnd('0')
}

fun contextLabel(tokens: Int): String = when {
    tokens >= 1_000_000 -> String.format(Locale.US, "%.1fM", tokens / 1_000_000.0).replace(".0M", "M")
    tokens >= 1000 -> String.format(Locale.US, "%.1fK", tokens / 1000.0).replace(".0K", "K")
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
        /**
         * maxTokens가 null이면 보내지 않는다. limited는 금액 때문에 줄였다는 뜻이다.
         * alone이면 예비 모델을 쓸 돈이 없으므로 첫 모델에만 보낸다.
         */
        data class Send(val maxTokens: Int?, val limited: Boolean, val alone: Boolean = false) : Plan
        data object Insufficient : Plan
    }

    /**
     * 예비 모델까지 쓸 수 있는 계획을 세우되, 예비 모델의 가격 때문에 막히면 첫 모델에만 보낸다.
     * 첫 모델이 무료면 예비 모델의 가격 때문에 답변이 짧아지지도 않게 한다.
     */
    fun planRoute(requested: Int, models: List<ModelInfo?>, inputTokens: Int, available: Double?, inputFactor: Double = 1.0): Plan {
        val all = plan(requested, models, inputTokens, available, inputFactor)
        if (models.size < 2 || (all is Plan.Send && !all.limited)) return all
        val first = plan(requested, models.take(1), inputTokens, available, inputFactor)
        val better = first is Plan.Send && (all is Plan.Insufficient || models.first()?.isFree == true)
        return if (better) first.copy(alone = true) else all
    }

    /**
     * @param requested 사용자가 정한 상한(0이면 없음)
     * @param available 쓸 수 있는 금액. 모르면 null
     * @param inputFactor 캐시에 저장할 때처럼 입력이 더 비쌀 수 있으면 곱할 값
     */
    fun plan(requested: Int, models: List<ModelInfo?>, inputTokens: Int, available: Double?, inputFactor: Double = 1.0): Plan {
        val known = models.filterNotNull()
        // 입력과 답변의 합이 컨텍스트를 넘으면 요청이 거부된다. 입력만으로 넘칠 것 같으면 어림값이므로 서버의 판단에 맡긴다.
        val room = known.mapNotNull { it.contextLength.takeIf { size -> size > 0 } }.minOrNull()
            ?.let { it - (inputTokens * INPUT_MARGIN).toInt() }?.takeIf { it >= MIN_OUTPUT }
        val modelMax = (known.mapNotNull { it.maxOutput } + listOfNotNull(room)).minOrNull()
        val wanted = listOfNotNull(requested.takeIf { it > 0 }, modelMax).minOrNull()
        val asIs = Plan.Send(if (requested > 0) wanted else null, limited = false)
        // 실제 토큰이 어림값보다 많아 더 비싼 구간에 들어갈 수도 있다.
        val rates = known.mapNotNull { it.rate((inputTokens * INPUT_MARGIN).toInt()) }
        val inputPrice = rates.maxOfOrNull { it.first } ?: return asIs
        val price = rates.maxOf { it.second }
        if (available == null) return asIs
        val left = available - inputTokens * INPUT_MARGIN * inputFactor * inputPrice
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
