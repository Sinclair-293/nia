package com.nodus.app.state

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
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
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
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
     * @property retries 요청이 몰려 거절당했거나 답변을 받다가 연결이 끊겼을 때 기다렸다가 다시 보낼 횟수. 0이 아니면
     *   서버에 닿지 못한 요청은 요금이 들지 않으므로 제한 시간이 될 때까지 다시 보낸다.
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

    /** 연결이 끊겨 다시 보내려고 기다리는 호출의 수 */
    var reconnecting by mutableIntStateOf(0)
        private set

    /** 지금 이 모델에 웹 도구를 줄 수 있는지 */
    fun reachesWeb(model: String): Boolean = catalog.reachesWeb(model) && (offline[model] ?: 0) <= SystemClock.elapsedRealtime()

    /** 검색 요금을 낼 수 있는지 */
    val canPaySearch: Boolean get() = WebSearch.searches(spending.available) > 0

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
        return Attempt(id, request, onSend, onLate, onChange).run()
    }

    /** 호출 하나. 끊기면 버리고 다시 보내며, 그때까지 든 요금과 토큰을 함께 센다. */
    private inner class Attempt(
        id: String,
        private val request: Request,
        private val onSend: () -> Unit,
        private val onLate: (Double) -> Unit,
        private val onChange: (ChatMessage) -> Unit,
    ) {
        private val model = request.model
        private val settings = request.settings
        private val direct = catalog.directProvider(model, settings)
        private val info = catalog.find(model)
        private var answer = AnswerBuilder(model, null)
        private var blank = ChatMessage(id = id, role = Role.ASSISTANT, model = model)

        /** 연결이 끊겨 버린 답변에 든 토큰 */
        private var wasted: ChatMessage? = null
        private var lastChange = 0L

        /** 요청이 몰려 다시 보낸 횟수 */
        private var retries = 0

        /** 요청이 서버에 닿은 뒤에 끊긴 횟수 */
        private var cuts = 0

        /** 이어서 연결하지 못한 횟수 */
        private var tries = 0

        /** 지금 보내는 요청을 셌는지. 서버에 닿지 못해 다시 보내는 것은 새 요청으로 세지 않는다. */
        private var sent = false

        /** 아직 연결하지 못하고 있으면 그 이유 */
        private var offlineError: IOException? = null

        private var options = (request.web && reachesWeb(model)).let { web ->
            Options(
                pages = web,
                searchTool = web || settings.searchMode == SearchMode.AUTO && direct == null && catalog.canSearchByTool(listOf(model)),
                caching = request.cacheSession != null && PromptCache.supports(settings, model),
                summary = direct != null,
                reasoning = reasoningFor(info, ReasoningEffort.of(settings.reasoningEffort)),
            )
        }

        suspend fun run(): ChatMessage {
            try {
                withTimeout(request.seconds * 1000L) { receive() }
                answer.error = answer.problem(request.plan)
                    ?: tr("모델이 답변을 거절했습니다.", "The model refused to answer.").takeIf { answer.text.isBlank() || RefusalDetector.isRefusal(answer.text, answer.finish) }
            } catch (e: TimeoutCancellationException) {
                // 답변이 늦은 것이 아니라 끝내 연결하지 못했으면 그 이유를 알린다.
                answer.error = offlineError?.takeIf { answer.isEmpty }?.let { describeError(it, direct) } ?: timeLimit(request.seconds)
            } catch (e: CancellationException) {
                answer.error = ChatMessage.STOPPED
                throw e
            } catch (e: IOException) {
                answer.error = describeError(e, direct) + request.plan.priceCapHint(e)
            } catch (e: RuntimeException) {
                // 조각 하나의 예상하지 못한 오류로 나머지까지 멈추지 않게 한다.
                answer.error = tr("예상하지 못한 오류: ${e.javaClass.simpleName}", "Unexpected error: ${e.javaClass.simpleName}")
            } finally {
                settle()
            }
            return answer.applyTo(blank)
        }

        /** 끝까지 받는다. 다시 보내면 될 오류는 기다렸다가 다시 보내고, 아니면 던진다. */
        private suspend fun receive() {
            while (true) {
                try {
                    return stream()
                } catch (e: ApiException) {
                    onRejected(e)
                } catch (e: IOException) {
                    onDisconnected(e)
                }
            }
        }

        /** 서버가 오류로 답했다. 요청이 몰렸으면 기다리고, 거부당한 항목이 있으면 그것만 빼고 다시 보낸다. */
        private suspend fun onRejected(e: ApiException) {
            offlineError = null
            tries = 0
            sent = false
            val daily = DAILY.containsMatchIn(e.message.orEmpty())
            if (e.code in BUSY && answer.isEmpty) resting[model] = SystemClock.elapsedRealtime() + if (daily) DAILY_REST else REST
            if (e.code in BUSY && !daily && retries < request.retries && !(answer.isEmpty && request.others())) {
                retries++
                restart()
                return delay((RETRY_DELAY * retries).coerceAtMost(MAX_DELAY))
            }
            if (!answer.isEmpty) throw e
            val next = options.without(e) ?: throw e
            if (options.pages && !next.pages) offline[model] = SystemClock.elapsedRealtime() + OFFLINE
            options = next
        }

        /** 연결하지 못했거나 받다가 끊겼다. 간격을 늘려 가며 다시 연결한다. */
        private suspend fun onDisconnected(e: IOException) {
            // 응답의 형식이 틀렸으면 다시 보내도 같다.
            if (request.retries == 0 || e.cause is RuntimeException) throw e
            if (!e.isUnreached) {
                if (cuts == request.retries) throw e
                cuts++
                sent = false
            }
            restart()
            offlineError = e
            reconnecting++
            try {
                delay((RECONNECT_DELAY shl tries.coerceAtMost(4)).coerceAtMost(MAX_RECONNECT_DELAY))
            } finally {
                reconnecting--
            }
            tries++
        }

        private fun body(): JsonObject {
            val budget = spending.available?.div(request.share)
            val built = ChatRequest.build(
                settings = settings,
                model = model,
                fallbacks = emptyList(),
                systemPrompt = if (options.pages) request.system + "\n\n" + WebSearch.workerRule(search = WebSearch.searches(budget) > 0) else request.system,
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

        private suspend fun stream() {
            val body = withContext(Dispatchers.IO) { body() }
            if (!sent) onSend()
            sent = true
            val events = if (direct == null) client.stream(settings.apiKey.trim(), body) else directClient.stream(direct, direct.key(settings), model, body)
            events.collect { event ->
                offlineError = null
                tries = 0
                answer.add(event)
                val now = System.currentTimeMillis()
                if (now - lastChange >= 300 + answer.length / 100) {
                    lastChange = now
                    onChange(answer.applyTo(blank))
                }
            }
        }

        /** 끊긴 답변을 버리고 처음부터 다시 받을 준비를 한다. 든 요금과 토큰은 남긴다. */
        private fun restart() {
            val generation = answer.generationId
            if (generation != null) {
                answer.ended = true
                if (direct != null) {
                    answer.cost = answer.priceBy(info) { tokens.estimate(model, request.history) }
                    answer.cost?.let(spending::addDirect)
                } else spending.record(settings.apiKey.trim(), generation, answer.cost, answer.ownKeyCost) {
                    blank = blank.plusCost(it)
                    onLate(it)
                }
                val lost = answer.applyTo(blank)
                blank = blank.copy(cost = lost.cost)
                val prompt = answer.promptTokens ?: tokens.estimate(model, request.history)
                wasted = lost.copy(content = "", reasoning = "", citations = emptyList(), promptTokens = (wasted?.promptTokens ?: 0) + prompt)
            }
            answer = AnswerBuilder(model, wasted)
        }

        /** 끝난 답변의 요금과 토큰을 적는다. 중단했을 때도 한다. */
        private fun settle() {
            answer.ended = true
            if (direct != null && answer.generationId != null) {
                answer.cost = answer.priceBy(info) { tokens.estimate(model, request.history) }
            }
            onChange(answer.applyTo(blank))
            if (direct != null) answer.cost?.let(spending::addDirect)
            else spending.record(settings.apiKey.trim(), answer.generationId, answer.cost, answer.ownKeyCost, onLate)
            val countable = settings.searchMode == SearchMode.OFF && !options.pages && request.history.none { m -> m.attachments.any { it.isImage } }
            val actual = answer.promptTokens
            if (actual != null && countable && sameModel(answer.served, model)) tokens.learn(model, request.system, request.history, actual)
        }
    }

    private companion object {
        /** 잠시 뒤에 다시 보내면 될 수 있는 오류 */
        val BUSY = setOf(429, 502, 503)
        val DAILY = Regex("per-?day", RegexOption.IGNORE_CASE)
        const val RETRY_DELAY = 15_000L
        const val MAX_DELAY = 60_000L

        /** 거절한 모델을 쉬게 두는 시간. 하루 한도에 걸렸으면 길게 둔다. */
        const val REST = 60_000L
        const val DAILY_REST = 3_600_000L
        const val OFFLINE = 600_000L

        /** 끊긴 연결을 다시 해 보는 간격. 이어서 실패하면 두 배씩 늘린다. 와이파이와 데이터를 오갈 때는 몇 초면 돌아온다. */
        const val RECONNECT_DELAY = 2000L
        const val MAX_RECONNECT_DELAY = 30_000L

        /** 서버에 요청이 닿기 전에 난 오류인지. 연결 제한 시간은 응답을 기다린 시간과 같은 예외라 문구로 구분한다. */
        val IOException.isUnreached: Boolean
            get() = this is UnknownHostException || this is ConnectException || this is NoRouteToHostException ||
                this is SocketTimeoutException && message.orEmpty().startsWith("failed to connect", ignoreCase = true)
    }

    private fun timeLimit(seconds: Int): String {
        val minutes = seconds / 60
        return tr("제한 시간 ${minutes}분을 넘겨 중단했습니다.", "Stopped because it went over the ${minutes}-minute limit.")
    }
}
