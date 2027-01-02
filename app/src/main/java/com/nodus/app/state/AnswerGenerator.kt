package com.nodus.app.state

import com.google.gson.JsonObject
import com.nodus.app.Alert
import com.nodus.app.data.AppSettings
import com.nodus.app.data.AttachmentStore
import com.nodus.app.data.ChatMessage
import com.nodus.app.data.Role
import com.nodus.app.logic.FollowUp
import com.nodus.app.logic.PromptBuilder
import com.nodus.app.logic.PromptCache
import com.nodus.app.logic.ReasoningChoice
import com.nodus.app.logic.ReasoningEffort
import com.nodus.app.logic.RefusalDetector
import com.nodus.app.logic.SearchMode
import com.nodus.app.logic.SpendPlanner
import com.nodus.app.logic.WebSearch
import com.nodus.app.logic.find
import com.nodus.app.logic.formatUsd
import com.nodus.app.logic.reasoningFor
import com.nodus.app.logic.sameModel
import com.nodus.app.logic.searchMode
import com.nodus.app.net.ApiException
import com.nodus.app.net.ChatRequest
import com.nodus.app.net.DirectClient
import com.nodus.app.net.DirectRequest
import com.nodus.app.net.OpenRouterClient
import com.nodus.app.tr
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 요청 하나의 종류.
 * @property previous 새 답변과 함께 버전으로 묶을 이전 답변들
 * @property extra 요청에만 넣고 대화에는 남기지 않는 메시지
 * @property shown 새 답변을 받기 전에 보이던 버전의 ID
 * @property review 다른 모델에 맡긴 검토인지. 추론 강도와 응답 상한을 높인다.
 * @property base 이어서 쓸 답변. 있으면 새 메시지를 만들지 않고 이 메시지의 뒤에 붙인다.
 */
class Turn(
    val previous: List<ChatMessage> = emptyList(),
    val extra: List<ChatMessage> = emptyList(),
    val base: ChatMessage? = null,
    val shown: String? = null,
    val review: Boolean = false,
)

/** 모델이 거부하면 빼고 다시 보낼 수 있는 요청 항목 */
internal data class Options(
    val sampling: Boolean = true,
    val caching: Boolean,
    val summary: Boolean,
    val reasoning: ReasoningChoice,
    /** 검색할지를 모델에게 맡긴다. 빼면 질문마다 한 번 검색한다. */
    val searchTool: Boolean,
    /** 웹 문서도 읽게 한다. 거부당하면 검색까지 빼고, 질문마다 검색하는 방식으로 바꾸지 않는다. */
    val pages: Boolean = false,
) {
    /** 거부당한 항목만 뺀다. 그런 항목 때문에 난 오류가 아니면 null이다. */
    fun without(e: ApiException): Options? {
        fun rejected(names: String, vararg codes: Int = intArrayOf(400)) =
            e.code in codes && Regex(names, RegexOption.IGNORE_CASE).containsMatchIn(e.message.orEmpty())
        return when {
            // 크레딧이 없으면 402, 작업 공간에서 도구를 막았으면 403이 난다. 웹 없이도 일은 할 수 있다.
            pages && (e.code == 402 || e.code == 403 || rejected(TOOLS, 400, 404)) -> copy(searchTool = false, pages = false)
            // 도구를 지원하는 제공사가 지금 없으면 404가 난다.
            searchTool && rejected(TOOLS, 400, 404) -> copy(searchTool = false, caching = false)
            // 일부 모델은 temperature/top_p나 둘의 동시 지정을 거부한다.
            sampling && rejected("temperature|top_p|sampling") -> copy(sampling = false)
            caching && rejected("cache_control|session_id") -> copy(caching = false)
            // 조직 인증을 마치지 않은 OpenAI 계정은 추론 요약을 받을 수 없다.
            summary && rejected("summar|display") -> copy(summary = false)
            reasoning != ReasoningChoice.Default && rejected("reasoning|effort|thinking") -> copy(reasoning = ReasoningChoice.Default)
            else -> null
        }
    }

    private companion object {
        const val TOOLS = "\\btools?\\b|tool_|server_tools|web_search|web_fetch"
    }
}

/** 대화의 마지막 질문에 대한 답변을 받아 대화에 적는다. */
class AnswerGenerator(
    private val client: OpenRouterClient,
    private val config: SettingsState,
    private val catalog: ModelCatalog,
    private val chats: Conversations,
    private val files: AttachmentStore,
    private val tokens: TokenMeter,
    private val spending: Spending,
    private val check: SendCheck,
    private val alert: (Alert) -> Unit,
) {
    private val directClient = DirectClient()

    /**
     * 답변을 받는다.
     * @return 오류 없이 받았는지. 실패해서 이전 답변으로 되돌렸을 때도 false다.
     */
    suspend fun answer(sessionId: String, models: List<String>, plan: SpendPlanner.Plan.Send, turn: Turn): Boolean {
        try {
            receive(sessionId, models, plan, turn)
            return chats.messages(sessionId).lastOrNull()?.error == null
        } finally {
            restorePrevious(sessionId, turn)
        }
    }

    /** 모델이 거절하고 [models]에 예비 모델이 있으면 첫 예비 모델로 한 번 더 받는다. */
    private suspend fun receive(sessionId: String, models: List<String>, plan: SpendPlanner.Plan.Send, turn: Turn) {
        val wanted = catalog.searchSettings(
            config.settings.let { if (turn.review) FollowUp.reviewSettings(it) else it },
            chats.messages(sessionId),
            models,
            more = turn.base != null,
        )
        val settings = affordSearch(sessionId, wanted, turn)
        val primary = models.first()
        val fallbacks = if (plan.alone) emptyList() else models.drop(1)
        val first = Attempt(settings, sessionId, primary, fallbacks, plan, turn).run()
        // models 라우팅으로 이미 예비 모델이 답했다면 다시 시도할 이유가 없다.
        val fallback = fallbacks.firstOrNull() ?: return
        if (!first.refused || fallbacks.any { sameModel(first.model, it) }) return
        // 첫 응답의 비용이 반영된 잔액과 한도로 다시 검사한다. 보낼 수 없으면 거절한 답변을 그대로 둔다.
        val history = chats.messages(sessionId).filterNot { it.id == first.messageId }
        val next = check.plan(history + turn.extra, listOf(fallback)) ?: return
        chats.replaceMessage(sessionId, first.messageId) {
            ChatMessage(id = it.id, role = Role.NOTICE, content = tr(
                "응답 거절 감지 · 예비 모델($fallback)로 자동 전환",
                "Refusal detected · switched to the fallback model ($fallback)",
            ))
        }
        Attempt(settings, sessionId, fallback, emptyList(), next, turn).run()
    }

    /** 검색할 돈이 없으면 검색을 끈 설정을 돌려주고, 질문이었으면 검색하지 않았다고 대화에 적는다. */
    private fun affordSearch(sessionId: String, settings: AppSettings, turn: Turn): AppSettings {
        if (settings.searchMode == SearchMode.OFF || WebSearch.searches(spending.available) > 0) return settings
        val messages = chats.messages(sessionId)
        val notice = tr(
            "잔액이나 남은 사용 한도가 부족해 웹을 검색하지 않고 답합니다. 웹 검색은 무료 모델에서도 요금이 듭니다.",
            "Answering without a web search because your balance or remaining usage limit is too low. Web searches cost money even with free models.",
        )
        // 다시 생성할 때마다 같은 안내를 쌓지 않는다.
        val told = messages.takeLastWhile { it.role != Role.USER }.any { it.role == Role.NOTICE && it.content == notice }
        if (WebSearch.asked(messages, more = turn.base != null) && !told) chats.append(sessionId, ChatMessage(role = Role.NOTICE, content = notice))
        return settings.copy(webSearch = SearchMode.OFF.name)
    }

    /** 다시 생성하거나 검토를 맡긴 답변이 내용 없이 끝났으면 이전 답변으로 되돌리고 이유를 알린다. */
    private fun restorePrevious(sessionId: String, turn: Turn) {
        val blank = chats.messages(sessionId).lastOrNull()
            ?.takeIf { it.role == Role.ASSISTANT && it.content.isBlank() && it.versions.isNotEmpty() } ?: return
        chats.replaceMessage(sessionId, blank.id) { it.withoutBlank(turn.shown) }
        if (blank.error != ChatMessage.STOPPED) {
            alert(Alert(tr(
                "${blank.error ?: "모델이 답변을 거절했습니다."}\n\n새 답변을 받지 못해 이전 답변을 유지합니다.",
                "${blank.error ?: "The model refused to answer."}\n\nNo new answer was received, so the previous answer is kept.",
            )))
        }
    }

    private class Outcome(val messageId: String, val model: String, val refused: Boolean)

    /** 한 번의 API 호출. 어시스턴트 메시지 하나로 스트리밍하고, 네트워크 오류는 메시지에 기록한다. */
    private inner class Attempt(
        private val settings: AppSettings,
        private val sessionId: String,
        private val model: String,
        fallbacks: List<String>,
        private val plan: SpendPlanner.Plan.Send,
        private val turn: Turn,
    ) {
        private val apiKey = settings.apiKey.trim()
        private val direct = catalog.directProvider(model, settings)
        private val info = catalog.find(model)
        private val system = PromptBuilder.build(settings, config.personalization, config.autoRun())
        private val history = chats.messages(sessionId) + turn.extra
        private val asked = WebSearch.asked(chats.messages(sessionId), more = turn.base != null)

        /**
         * 서버가 이미지를 못 읽는 예비 모델로 넘기면 오류가 나므로 그런 모델은 목록에서 뺀다.
         * 제공사에 직접 연결하는 모델은 OpenRouter의 자동 전환과 함께 쓸 수 없다.
         */
        private var routed = fallbacks.filter {
            val images = history.any { m -> m.attachments.any { it.isImage } }
            direct == null && catalog.directProvider(it, settings) == null && (!images || catalog.readsImages(it))
        }
        private val answer = AnswerBuilder(model, turn.base)
        private var lastFlush = 0L
        private var lastSave = System.currentTimeMillis()

        suspend fun run(): Outcome {
            val searching = settings.searchMode != SearchMode.OFF
            val searchTool = settings.searchMode == SearchMode.AUTO && direct == null && catalog.canSearchByTool(routed + model)
            var options = Options(
                searchTool = searchTool,
                caching = (!searching || searchTool) && PromptCache.use(settings, model, history + turn.previous + listOfNotNull(turn.base), System.currentTimeMillis()),
                summary = direct != null,
                reasoning = reasoningFor(info, ReasoningEffort.of(settings.reasoningEffort)),
            )
            val messageId = (turn.base ?: addMessage()).id
            try {
                while (true) {
                    try {
                        stream(messageId, options)
                        break
                    } catch (e: ApiException) {
                        if (!answer.isEmpty) throw e
                        // 잔액을 모르면 예비 모델의 가격 때문에 막힐 수 있다. 첫 모델에만 다시 보내 본다.
                        if (e.code == 402 && routed.isNotEmpty()) routed = emptyList()
                        else options = options.without(e) ?: throw e
                    }
                }
                answer.error = answer.problem(plan)
            } catch (e: CancellationException) {
                answer.error = ChatMessage.STOPPED
                throw e
            } catch (e: IOException) {
                answer.error = describeError(e, direct) + plan.priceCapHint(e)
            } finally {
                finish(messageId)
            }
            return Outcome(messageId, answer.served, answer.error == null && RefusalDetector.isRefusal(answer.text, answer.finish))
        }

        private fun addMessage() = ChatMessage(
            role = Role.ASSISTANT,
            model = model,
            versions = turn.previous,
            versionIndex = turn.previous.size,
        ).also { chats.append(sessionId, it) }

        private suspend fun stream(messageId: String, options: Options) {
            val body = withContext(Dispatchers.IO) { requestBody(options) }
            val events = if (direct == null) client.stream(apiKey, body) else directClient.stream(direct, direct.key(settings), model, body)
            events.collect { event ->
                answer.add(event)
                val now = System.currentTimeMillis()
                // 답변이 길수록 화면을 다시 그리는 비용이 커지므로 간격을 늘린다.
                if (now - lastFlush >= 60 + answer.length / 200) {
                    lastFlush = now
                    chats.replaceMessage(sessionId, messageId, answer::applyTo)
                }
                // 생성 도중 앱이 종료돼도 받은 내용은 남도록 주기적으로 저장한다.
                if (now - lastSave >= 3000) {
                    lastSave = now
                    chats.persist(sessionId)
                }
            }
        }

        private fun requestBody(options: Options): JsonObject {
            val request = ChatRequest.build(
                // 모델이 도구를 거부했어도, 질문이 아닌 것으로는 검색하지 않는다.
                settings = if (options.searchTool || asked) settings else settings.copy(webSearch = SearchMode.OFF.name),
                model = model,
                fallbacks = routed,
                systemPrompt = system,
                history = history,
                maxTokens = plan.maxTokens ?: info?.maxOutput.takeIf { direct != null },
                includeSampling = options.sampling,
                reasoning = options.reasoning,
                vision = catalog.readsImages(model),
                cacheSession = sessionId.takeIf { options.caching },
                searchTool = options.searchTool,
                budget = spending.available,
                maxPrice = plan.maxPrice,
                readFile = files::read,
            )
            return if (direct == null) request else DirectRequest.from(direct, request, options.summary)
        }

        /** 받은 만큼을 대화에 적고 요금을 기록한다. 중단하거나 실패했을 때도 부른다. */
        private fun finish(messageId: String) {
            answer.ended = true
            // 제공사는 금액을 알려 주지 않으므로 토큰 수와 목록의 가격으로 계산한다. 응답이 시작되기 전에 실패했으면 요금이 없다.
            if (direct != null && answer.generationId != null) {
                answer.cost = answer.priceBy(info) { tokens.estimate(model, history) }
            }
            chats.replaceMessage(sessionId, messageId, answer::applyTo)
            if (direct != null) {
                answer.cost?.let(spending::addDirect)
            } else {
                spending.record(apiKey, answer.generationId, answer.cost, answer.ownKeyCost) { late ->
                    chats.replaceEverywhere(messageId) { it.plusCost(late) }
                }
            }
            // 검색 결과는 앱이 셀 수 없으므로 그런 요청으로는 보정하지 않는다.
            val countable = settings.searchMode == SearchMode.OFF && history.none { m -> m.attachments.any { it.isImage } }
            val actual = answer.promptTokens
            if (actual != null && countable && sameModel(answer.served, model)) tokens.learn(model, system, history, actual)
        }
    }
}

/** 가격 상한에 맞는 곳이 없어 거절됐을 수 있으면 그 상한을 알려 준다. */
internal fun SpendPlanner.Plan.Send.priceCapHint(e: IOException): String {
    val cap = maxPrice?.takeIf { e is ApiException && e.code in setOf(400, 404, 503) } ?: return ""
    val price = formatUsd(cap.completion * 1_000_000)
    return tr(
        "\n\n남은 사용 한도를 지키려고 출력 요금이 1M 토큰당 $price 이하인 모델만 쓰도록 요청했습니다. 맞는 모델이 없으면 한도를 늘리거나 가격이 표시된 모델을 선택하세요.",
        "\n\nTo stay within your usage limit, only models costing up to $price per 1M output tokens were allowed. If none fits, raise the limit or choose a model with a listed price.",
    )
}

/** 연결은 정상적으로 끝났지만 답변이 비었거나 잘렸으면 그 이유 */
internal fun AnswerBuilder.problem(plan: SpendPlanner.Plan.Send): String? {
    val blank = text.isBlank()
    return when {
        finish == "length" && blank ->
            tr("추론에 응답 토큰을 모두 써서 답변이 없습니다. ", "All response tokens were used for reasoning, so there is no answer. ") +
                if (plan.limited) tr(
                    "잔액이나 사용 한도가 부족하므로 설정에서 추론 강도를 낮추세요.",
                    "Your balance or usage limit is low, so lower the reasoning effort in Settings.",
                )
                else tr("설정에서 추론 강도를 낮추거나 최대 응답 토큰을 늘리세요.", "Lower the reasoning effort or raise the maximum response tokens in Settings.")
        finish == "length" && plan.limited ->
            tr(
                "잔액 또는 사용 한도에 맞춘 ${plan.maxTokens}토큰 제한에 도달해 답변이 잘렸습니다.",
                "The answer was cut off at ${plan.maxTokens} tokens, the most your balance or usage limit allows.",
            )
        finish == "length" -> tr(
            "최대 응답 토큰에 도달해 답변이 잘렸습니다. 설정에서 늘리세요.",
            "The answer was cut off at the maximum response tokens. Raise it in Settings.",
        )
        blank && finish != "content_filter" && finish != "refusal" -> tr(
            "모델이 빈 응답을 보냈습니다.",
            "The model sent an empty response.",
        )
        else -> null
    }
}
