package com.nodus.app.state

import com.nodus.app.logic.Compression
import com.nodus.app.logic.DataPolicy
import com.nodus.app.logic.cost
import com.nodus.app.logic.estimateTokens
import com.nodus.app.logic.find
import com.nodus.app.logic.formatUsd
import com.nodus.app.logic.policy
import com.nodus.app.net.ChatRequest
import com.nodus.app.net.OpenRouterClient
import com.nodus.app.net.StreamEvent
import com.nodus.app.tr
import java.io.IOException
import kotlinx.coroutines.withTimeoutOrNull

private const val COMPRESS_TIMEOUT_MS = 30_000L

/** 보낼 글을 줄인다. 저렴한 모델이 줄인 글에 빠진 것이 있거나 이득이 없으면 공백과 중복만 정리한다. */
class PromptCompressor(
    private val client: OpenRouterClient,
    private val config: SettingsState,
    private val catalog: ModelCatalog,
    private val spending: Spending,
) {
    /** @property notice 얼마나 줄었는지 알려 주는 말 */
    class Result(val text: String, val notice: String)

    /** 모델의 응답. 끝까지 받지 못했으면 text가 null이다. */
    private class Reply(val text: String?, val complete: Boolean, val cost: Double?)

    suspend fun compress(text: String): Result {
        val tidy = Compression.tidy(text)
        val before = estimateTokens(text)
        fun result(output: String, how: String): Result {
            val after = estimateTokens(output)
            val saved = if (before > 0) (before - after) * 100 / before else 0
            return Result(output, tr("압축: 약 $before -> ${after}토큰 (-$saved%) · $how", "Compressed: about $before -> $after tokens (-$saved%) · $how"))
        }

        val settings = config.settings
        // OpenRouter를 거치지 않고 보내려는 글을 압축하려고 다른 회사의 모델에 보내지 않는다.
        if (catalog.directProvider(settings.primaryModel) != null || catalog.isGone(settings.primaryModel)) return result(tidy, tr(
            "공백과 중복만 정리 (직접 연결 모델은 AI 압축 안 함)",
            "only whitespace and duplicates removed (AI compression is not used for directly connected models)",
        ))
        val apiKey = settings.apiKey.trim()
        val masked = Compression.mask(tidy)?.takeIf { apiKey.isNotEmpty() } ?: return result(tidy, tr(
            "공백과 중복만 정리",
            "only whitespace and duplicates removed",
        ))
        val available = listOfNotNull(spending.balance?.remaining, spending.limitLeft).minOrNull()
        // 보관하지 않는 제공사는 학습에도 쓰지 않으므로, 두 단계 모두 그런 제공사가 없는 모델은 건너뛴다.
        val candidates = if (settings.policy == DataPolicy.ANY) catalog.models else catalog.models.filter { it.noRetention != false }
        val model = Compression.chooseModel(candidates, catalog.find(settings.primaryModel), masked.tokens, available)
            ?: return result(tidy, tr("공백과 중복만 정리 (AI 압축 효과 없음)", "only whitespace and duplicates removed (AI compression would not help)"))

        val reply = ask(apiKey, model.id, masked)
        val output = reply.text?.takeIf { reply.complete }?.let(masked::restore)
        val price = reply.cost?.let { " ${formatUsd(it)}" }.orEmpty()
        return when {
            output != null -> result(output, "${model.id.substringAfter('/')}$price")
            reply.text != null -> result(tidy, tr(
                "공백과 중복만 정리 (AI 결과에 누락이 있어 제외$price)",
                "only whitespace and duplicates removed (AI result dropped content and was discarded$price)",
            ))
            else -> result(tidy, tr("공백과 중복만 정리 (AI 압축 실패)", "only whitespace and duplicates removed (AI compression failed)"))
        }
    }

    private suspend fun ask(apiKey: String, model: String, masked: Compression.Masked): Reply {
        val answer = StringBuilder()
        var finish: String? = null
        var cost: Double? = null
        var ownKeyCost = 0.0
        var generationId: String? = null
        val received = try {
            withTimeoutOrNull(COMPRESS_TIMEOUT_MS) {
                client.stream(apiKey, ChatRequest.compress(model, masked.text, masked.tokens + 64, config.settings.policy)).collect { event ->
                    when (event) {
                        is StreamEvent.Meta -> generationId = event.id
                        is StreamEvent.Text -> answer.append(event.delta)
                        is StreamEvent.Finish -> finish = event.reason
                        is StreamEvent.Usage -> if (event.cost != null) {
                            cost = event.cost
                            ownKeyCost = event.ownKeyCost
                        }
                        else -> Unit
                    }
                }
                true
            } ?: false
        } catch (_: IOException) {
            false
        } finally {
            spending.record(apiKey, generationId, cost, ownKeyCost)
        }
        return Reply(answer.toString().takeIf { received }, finish == "stop", cost)
    }
}
