package com.nodus.app.state

import android.os.SystemClock
import com.google.gson.JsonObject
import com.nodus.app.data.AppSettings
import com.nodus.app.data.AttachmentStore
import com.nodus.app.data.ChatMessage
import com.nodus.app.data.Role
import com.nodus.app.logic.PromptCache
import com.nodus.app.logic.ReasoningEffort
import com.nodus.app.logic.RefusalDetector
import com.nodus.app.logic.SearchMode
import com.nodus.app.logic.WebSearch
import com.nodus.app.logic.SpendPlanner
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
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * 대화에 바로 적지 않는 모델 호출 하나. 병렬 작업의 판단, 조각, 합치기에 쓴다.
 * 어느 제공사로 보내든 결과는 같은 모양의 메시지이고, 실패하면 예외 대신 그 메시지의 error에 이유를 적는다.
 */
class ModelCall(
    private val client: OpenRouterClient,
    private val config: SettingsState,
    private val catalog: ModelCatalog,
    private val files: AttachmentStore,
    private val tokens: TokenMeter,
    private val spending: Spending,
) {
    private val directClient = DirectClient()

    /**
     * @property history 보낼 메시지들. 마지막이 답할 메시지다.
     * @property settings 보낼 때 쓸 설정
     * @property seconds 제한 시간. 이만큼 지나면 연결을 끊는다.
     * @property share 남은 돈을 나눠 쓰는 요청 수
     * @property retries 요청이 몰려 거절당했을 때 기다렸다가 다시 보낼 횟수
     * @property others 요청이 몰려 거절당했을 때 기다리지 않고 대신 맡길 모델이 있는지
     * @property web 필요하면 웹을 검색하고 문서를 읽게 할지. 쓸 수 없는 모델이면 웹 없이 보낸다. [settings]의 웹 검색은 꺼 둔다.
     * @property cacheSession 이어서 여러 번 보낼 대화면 그 ID. 앞부분을 제공사의 캐시에 저장한다.
     */
    data class Request(
        val model: String,
        val system: String,
        val history: List<ChatMessage>,
        val settings: AppSettings,
        val plan: SpendPlanner.Plan.Send,
        val seconds: Int,
        val share: Int = 1,
        val cacheSession: String? = null,
        val retries: Int = 0,
        val others: () -> Boolean = { false },
        val web: Boolean = false,
    )

    /** 요청이 몰려 거절한 모델과, 다시 맡겨 볼 시각 */
    private val resting = mutableMapOf<String, Long>()

    /** 웹 도구를 거부한 모델과, 다시 줘 볼 시각. 명령마다 거부당하면 요청이 두 배로 나간다. */
    private val offline = mutableMapOf<String, Long>()

    /** 지금 이 모델에 웹 도구를 줄 수 있는지 */
    fun reachesWeb(model: String): Boolean = catalog.reachesWeb(model) && (offline[model] ?: 0) <= SystemClock.elapsedRealtime()

    /** 방금 요청이 몰려 거절한 모델이라 쉬게 두는지 */
    fun isResting(model: String): Boolean = (resting[model] ?: 0) > SystemClock.elapsedRealtime()

    /**
     * 보내고 끝까지 받는다. 중단하면 받은 만큼을 [onChange]로 넘긴 뒤 취소된다.
     * @param id 결과 메시지의 ID
     * @param onSend 서버에 요청을 보낼 때마다 부른다.
     * @param onLate 응답에 요금이 없어 나중에 알아냈을 때 부른다.
     * @param onChange 지금까지 받은 결과. 끝났을 때도 한 번 부른다.
     */
    suspend fun run(id: String, request: Request, onSend: () -> Unit, onLate: (Double) -> Unit, onChange: (ChatMessage) -> Unit = {}): ChatMessage {
        val model = request.model
        val settings = request.settings
        val direct = catalog.directProvider(model, settings)
        val info = catalog.find(model)
        val answer = AnswerBuilder(model, null)
        val blank = ChatMessage(id = id, role = Role.ASSISTANT, model = model)
        var lastChange = 0L
        val web = request.web && reachesWeb(model)
        var options = Options(
            pages = web,
            searchTool = web || settings.searchMode == SearchMode.AUTO && direct == null && catalog.canSearchByTool(listOf(model)),
            caching = request.cacheSession != null && PromptCache.supports(settings, model),
            summary = direct != null,
            reasoning = reasoningFor(info, ReasoningEffort.of(settings.reasoningEffort)),
        )

        fun body(): JsonObject {
            val budget = spending.available?.div(request.share)
            val built = ChatRequest.build(
                settings = settings,
                model = model,
                fallbacks = emptyList(),
                systemPrompt = if (options.pages) request.system + "\n\n" + WebSearch.workerRule(search = budget == null || budget > 0) else request.system,
                history = request.history,
                maxTokens = request.plan.maxTokens ?: info?.maxOutput.takeIf { direct != null },
                includeSampling = options.sampling,
                reasoning = options.reasoning,
                vision = catalog.readsImages(model),
                cacheSession = request.cacheSession.takeIf { options.caching },
                searchTool = options.searchTool,
                pageTokens = if (options.pages) WebSearch.pageTokens(info?.contextLength) else null,
                budget = budget,
                maxPrice = request.plan.maxPrice,
                readFile = files::read,
            )
            return if (direct == null) built else DirectRequest.from(direct, built, options.summary)
        }

        suspend fun stream() {
            val body = withContext(Dispatchers.IO) { body() }
            onSend()
            val events = if (direct == null) client.stream(settings.apiKey.trim(), body) else directClient.stream(direct, direct.key(settings), model, body)
            events.collect { event ->
                answer.add(event)
                val now = System.currentTimeMillis()
                if (now - lastChange >= 300 + answer.length / 100) {
                    lastChange = now
                    onChange(answer.applyTo(blank))
                }
            }
        }

        var retries = 0
        try {
            withTimeout(request.seconds * 1000L) {
                while (true) {
                    try {
                        stream()
                        break
                    } catch (e: ApiException) {
                        if (!answer.isEmpty) throw e
                        val daily = "per-day" in e.message.orEmpty()
                        if (e.code in BUSY) resting[model] = SystemClock.elapsedRealtime() + if (daily) DAILY_REST else REST
                        if (e.code in BUSY && !daily && retries < request.retries && !request.others()) {
                            retries++
                            delay((RETRY_DELAY * retries).coerceAtMost(MAX_DELAY))
                            continue
                        }
                        val next = options.without(e) ?: throw e
                        if (options.pages && !next.pages) offline[model] = SystemClock.elapsedRealtime() + OFFLINE
                        options = next
                    }
                }
            }
            answer.error = answer.problem(request.plan)
                ?: tr("모델이 답변을 거절했습니다.", "The model refused to answer.").takeIf { answer.text.isBlank() || RefusalDetector.isRefusal(answer.text, answer.finish) }
        } catch (e: TimeoutCancellationException) {
            answer.error = timeLimit(request.seconds)
        } catch (e: CancellationException) {
            answer.error = ChatMessage.STOPPED
            throw e
        } catch (e: IOException) {
            answer.error = describeError(e, direct) + request.plan.priceCapHint(e)
        } catch (e: RuntimeException) {
            // 조각 하나의 예상하지 못한 오류로 나머지까지 멈추지 않게 한다.
            answer.error = tr("예상하지 못한 오류: ${e.javaClass.simpleName}", "Unexpected error: ${e.javaClass.simpleName}")
        } finally {
            answer.ended = true
            if (direct != null && answer.generationId != null) {
                answer.cost = answer.priceBy(info) { tokens.estimate(model, request.history) }
            }
            onChange(answer.applyTo(blank))
            if (direct != null) answer.cost?.let(spending::addDirect)
            else spending.record(settings.apiKey.trim(), answer.generationId, answer.cost, answer.ownKeyCost, onLate)
            val countable = settings.searchMode == SearchMode.OFF && !options.pages && request.history.none { m -> m.attachments.any { it.isPdf || it.isImage } }
            val actual = answer.promptTokens
            if (actual != null && countable && sameModel(answer.served, model)) tokens.learn(model, request.system, request.history, actual)
        }
        return answer.applyTo(blank)
    }

    private companion object {
        /** 잠시 뒤에 다시 보내면 될 수 있는 오류 */
        val BUSY = setOf(429, 502, 503)
        const val RETRY_DELAY = 15_000L
        const val MAX_DELAY = 60_000L

        /** 거절한 모델을 쉬게 두는 시간. 하루 한도에 걸렸으면 길게 둔다. */
        const val REST = 60_000L
        const val DAILY_REST = 3_600_000L
        const val OFFLINE = 600_000L
    }

    private fun timeLimit(seconds: Int): String {
        val minutes = seconds / 60
        return tr("제한 시간 ${minutes}분을 넘겨 중단했습니다.", "Stopped because it went over the ${minutes}-minute limit.")
    }
}
