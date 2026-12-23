package com.nodus.app.state

import com.nodus.app.data.ChatMessage
import com.nodus.app.data.Citation
import com.nodus.app.data.ModelInfo
import com.nodus.app.logic.FollowUp
import com.nodus.app.logic.cost
import com.nodus.app.logic.estimateTokens
import com.nodus.app.net.StreamEvent
import com.nodus.app.net.TOOL_CALLS

private fun total(a: Double?, b: Double?): Double? = if (a == null) b else a + (b ?: 0.0)

private fun sum(a: Int?, b: Int?): Int? = if (a == null) b else a + (b ?: 0)

/** 나중에 알게 된 요금을 더한다. */
internal fun ChatMessage.plusCost(late: Double): ChatMessage = copy(cost = total(cost, late))

/**
 * 스트림 이벤트를 모아 답변 메시지 하나를 만든다.
 * @param base 이어서 쓸 답변. 토큰, 시간, 비용은 앞부분과 합친다.
 */
internal class AnswerBuilder(model: String, private val base: ChatMessage?) {
    private val body = StringBuilder()
    private val reasoning = StringBuilder()
    private val citations = LinkedHashMap<String, Citation>()

    /** 실제로 응답한 모델 */
    var served = model
        private set
    var generationId: String? = null
        private set
    var finish: String? = null
        private set
    var cost: Double? = null

    /** 그중 OpenRouter 잔액이 아니라 자체 키로 나간 금액 */
    var ownKeyCost = 0.0
        private set
    var promptTokens: Int? = null
        private set
    private var outputTokens: Int? = null
    private var cachedTokens = 0
    private var writtenTokens = 0
    private var reasoningTokens = 0

    private var firstDeltaAt = 0L
    private var firstTextAt = 0L
    private var lastDeltaAt = 0L

    var error: String? = null

    /** 더 받을 것이 없는지. 토큰 수와 시간, 비용은 다 받은 뒤에만 적는다. */
    var ended = false

    val text: String get() = body.toString()
    val length: Int get() = body.length

    /** 본문도 추론도 오지 않았는지 */
    val isEmpty: Boolean get() = body.isEmpty() && reasoning.isEmpty()

    fun add(event: StreamEvent) {
        when (event) {
            is StreamEvent.Meta -> {
                generationId = event.id
                if (event.model.isNotEmpty()) served = event.model
            }
            is StreamEvent.Text -> {
                markTime()
                if (firstTextAt == 0L) firstTextAt = lastDeltaAt
                // 검색하기 전에 쓴 말과 검색한 뒤의 답변이 한 줄로 붙지 않게 한다.
                if (finish == TOOL_CALLS) {
                    finish = null
                    if (body.isNotBlank()) body.append("\n\n")
                }
                body.append(event.delta)
            }
            is StreamEvent.Reasoning -> {
                markTime()
                reasoning.append(event.delta)
            }
            is StreamEvent.Cite -> citations[event.citation.url] = event.citation
            is StreamEvent.Finish -> finish = event.reason
            is StreamEvent.Usage -> {
                if (event.cost != null) {
                    cost = event.cost
                    ownKeyCost = event.ownKeyCost
                }
                outputTokens = event.outputTokens ?: outputTokens
                promptTokens = event.promptTokens ?: promptTokens
                cachedTokens = event.cachedTokens ?: cachedTokens
                writtenTokens = event.writtenTokens ?: writtenTokens
                reasoningTokens = event.reasoningTokens
            }
        }
    }

    private fun markTime() {
        lastDeltaAt = System.nanoTime()
        if (firstDeltaAt == 0L) firstDeltaAt = lastDeltaAt
    }

    /** 목록의 가격으로 계산한 요금. 제공사가 토큰 수를 알려 주지 않았으면 추정값을 쓴다. */
    fun priceBy(info: ModelInfo?, estimatedInput: () -> Int): Double? =
        info?.cost(promptTokens ?: estimatedInput(), outputTokens ?: estimatedOutput(), cachedTokens, writtenTokens)

    private fun estimatedOutput() = estimateTokens(text) + estimateTokens(reasoning.toString())

    /** 지금까지 받은 내용을 [message]에 반영한다. */
    fun applyTo(message: ChatMessage): ChatMessage {
        // 추론은 요약만 오거나 아예 오지 않기도 해서, 추론 토큰 수를 알면 본문이 온 시간만 잰다.
        val startedAt = if (reasoningTokens > 0) firstTextAt else firstDeltaAt
        val seconds = ((lastDeltaAt - startedAt) / 1e9).takeIf { startedAt != 0L }
        return message.copy(
            // 서버 값이 없을 때만, 다 받은 뒤 한 번 센다.
            outputTokens = if (ended) sum(base?.outputTokens, outputTokens ?: estimatedOutput().takeIf { it > 0 }) else null,
            promptTokens = sum(base?.promptTokens, promptTokens),
            cachedTokens = (base?.cachedTokens ?: 0) + cachedTokens,
            hiddenTokens = (base?.hiddenTokens ?: 0) + reasoningTokens,
            outputEstimated = ended && (outputTokens == null || base?.outputEstimated == true),
            seconds = if (ended) total(base?.seconds, seconds) else null,
            content = if (base == null) text else FollowUp.join(base.content, text),
            reasoning = listOfNotNull(base?.reasoning, reasoning.toString()).filter { it.isNotEmpty() }.joinToString("\n\n"),
            citations = (base?.citations.orEmpty() + citations.values).distinctBy { it.url },
            model = served,
            cost = if (ended) total(message.cost, cost) else message.cost,
            error = error,
        )
    }
}
