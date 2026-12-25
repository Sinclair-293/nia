package com.nodus.app.state

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nodus.app.data.Asset
import com.nodus.app.data.Attachment
import com.nodus.app.data.AttachmentStore
import com.nodus.app.data.ChatMessage
import com.nodus.app.data.Fact
import com.nodus.app.data.Goal
import com.nodus.app.data.Parallel
import com.nodus.app.data.Piece
import com.nodus.app.data.Role
import com.nodus.app.data.ServerMap
import com.nodus.app.data.SshServer
import com.nodus.app.data.Verdict
import com.nodus.app.data.WhitelistMode
import com.nodus.app.logic.Evidence
import com.nodus.app.logic.MergeCheck
import com.nodus.app.logic.Pieces
import com.nodus.app.logic.Planner
import com.nodus.app.logic.Refiner
import com.nodus.app.logic.Whitelist
import com.nodus.app.logic.PromptBuilder
import com.nodus.app.logic.ReasoningEffort
import com.nodus.app.logic.SearchMode
import com.nodus.app.logic.Secrets
import com.nodus.app.logic.Splitter
import com.nodus.app.logic.SpendPlanner
import com.nodus.app.logic.Ssh
import com.nodus.app.logic.TokenBudget
import com.nodus.app.logic.WebSearch
import com.nodus.app.logic.isFree
import com.nodus.app.logic.quickEffort
import com.nodus.app.logic.searchMode
import com.nodus.app.tr
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

private const val JUDGE_SECONDS = 180
private const val JUDGE_TOKENS = 16_000

/** 다시 계획하기 전에 기다리는 시간. 그사이 끝난 조각의 결과까지 한 번에 보낸다. */
private const val GATHER_MS = 2000L

/** 붐벼서 거절당하면 다시 보내는 횟수. 여러 단계가 이어지는 작업이 한 번의 거절로 끊기지 않게 한다. */
private const val RETRIES = 5

/** 새 사실만으로 다시 계획할 때 앞의 계획과 두는 간격. 더할 일이 없었으면 두 배씩 늘려, 바뀐 것이 없는데 자꾸 부르지 않게 한다. */
private const val FACT_GAP_MS = 20_000L
private const val MAX_FACT_GAP_MS = 160_000L

/** 돈이 모자라 동시에 실행할 수를 줄일 때, 호출마다 이만큼은 답할 수 있게 한다. */
private const val ROOMY_OUTPUT = 8000

/** 다음 계획을 이만큼 이어서 받지 못하면 새 일을 더하지 않고, 있는 일만 끝낸다. */
private const val MAX_MISSES = 2

/** 실행할 수 없는 명령이 이만큼 이어지면 그 조각을 그만둔다. */
private const val MAX_FAILURES = 3

/** 보낼 내용은 모델이 읽을 수 있는 길이의 이만큼까지 채운다. 설정한 길이가 더 짧으면 그만큼만 채운다. */
private const val FULL = 0.7

/** 줄일 때는 넉넉히 줄여, 매번 앞부분이 바뀌어 캐시를 못 쓰는 일을 막는다. */
private const val ROOM = 0.57

/** 처음으로 다시 계획할 때 드는 토큰의 어림값. 그 뒤로는 바로 앞의 계획에 든 만큼으로 본다. */
private const val PLAN_TOKENS = 8000

/** 처음 계획할 때 보내는 서버 지도의 길이 */
private const val START_MAP_CHARS = 8000

/** 같은 명령이 같은 결과를 이만큼 되풀이할 때마다 조각에게 알린다. */
private const val REPEATED = 3

/**
 * 실행하기 전에 사용자에게 보여 주는 계획. 확인하기 전에는 조각을 하나도 보내지 않는다.
 * @property question 아직 보내지 않은 질문. 실패한 조각을 다시 실행하는 것이면 null이다.
 * @property messageId 다시 실행할 답변의 ID
 * @property indexes 실행할 조각이 그 답변에서 몇 번째인지(0부터)
 * @property typed 판단하기 전에 입력창에 있던 글과 첨부
 * @param merger 결과를 합칠 모델
 * @property judged 판단에 든 비용과 시간
 * @property server 조각이 명령을 스스로 실행할 서버. 자동 실행이 꺼져 있으면 null이다.
 * @property goals Planner가 이끄는 작업이면 그 목표
 */
class ParallelDraft(
    val sessionId: String,
    val reason: String,
    pieces: List<Piece>,
    val indexes: List<Int> = pieces.indices.toList(),
    val question: ChatMessage? = null,
    val messageId: String? = null,
    val typed: Pair<String, List<Attachment>> = "" to emptyList(),
    val judged: Parallel = Parallel(),
    val server: SshServer? = null,
    val goals: List<Goal> = emptyList(),
    merger: String,
) {
    /** 결과를 보며 이어서 계획하는 작업인지. 다시 시작할 조각이 없어도 다음 계획부터 이어 갈 수 있다. */
    val planned: Boolean get() = goals.isNotEmpty()

    /** 결과를 합칠 모델. 미리보기에서 바꿀 수 있다. */
    var merger by mutableStateOf(merger)

    /** 미리보기에서 조각마다 모델을 바꿀 수 있다. */
    val pieces = mutableStateListOf<Piece>().apply { addAll(pieces) }

    /** 나갈 수 있는 호출의 최대 개수. 합치기와, 합친 글이 원본과 다를 때 한 번 고치는 호출까지 센다. 조각이 명령을 실행하면 그만큼 더 나간다. */
    val calls: Int get() = pieces.size + 2
}

/** 요청을 나눌 수 있는지 판단하고, 조각을 동시에 실행하고, 결과를 합친다. */
class ParallelWork(
    private val config: SettingsState,
    private val chats: Conversations,
    private val files: AttachmentStore,
    private val composer: ComposerState,
    private val check: SendCheck,
    private val secrets: SecretGuard,
    private val catalog: ModelCatalog,
    private val call: ModelCall,
    private val maps: ServerMap,
) {
    // ---- 판단 ----

    /** 판단만 하는 호출에는 웹 검색과 SSH, 답변 형식을 넣지 않는다. */
    private fun judgeSettings(careful: Boolean, model: String = config.settings.judgeModel) = plain().let {
        val effort = quickEffort(catalog.find(model), ReasoningEffort.of(it.reasoningEffort), careful)
        it.copy(temperature = 0.0, strictMode = false, maxTokens = JUDGE_TOKENS, reasoningEffort = effort.name)
    }

    private fun plain() = config.settings.copy(webSearch = "OFF", sshEnabled = false)

    /**
     * 조각에 쓸 설정
     * @param tools 웹 검색을 켜면 조각이 스스로 검색하고 문서를 읽는지. 그러면 질문마다 검색하는 방식은 쓰지 않는다.
     *   명령을 실행하는 조각에서는 출력을 보낼 때마다 그 출력으로 검색하게 된다.
     */
    private fun workerSettings(shell: Boolean, tools: Boolean) = config.settings.copy(sshEnabled = shell).let { if (tools || !call.canPaySearch) it.copy(webSearch = SearchMode.OFF.name) else it }

    private val webOn: Boolean get() = config.settings.searchMode != SearchMode.OFF

    /** Planner의 지침에 덧붙일, 조각이 웹을 쓸 수 있다는 말. 쓸 수 없으면 비어 있다. */
    private fun webNote(): String {
        val s = config.settings
        return if (webOn && (0 until s.modelSlots).any { call.reachesWeb(s.pieceModel(it)) }) "\n\n" + WebSearch.PLAN_NOTE else ""
    }

    /** Planner의 지침에 덧붙일, 맡긴 일을 Refiner가 다듬는다는 말 */
    private fun refineNote() = if (config.settings.parallelRefine) "\n\n" + Refiner.PLAN_NOTE else ""

    /** 연결이 끊겨 다시 연결하고 있는지 */
    val reconnecting: Boolean get() = call.reconnecting > 0

    /**
     * 판단할 요청. 보낼 수 없으면 이유를 알리고 null을 돌려준다.
     * @param server 조각이 명령을 스스로 실행할 서버. 실행하지 않으면 null이다.
     * @param planned 한 번 나누고 끝내지 않고 Planner가 이끌게 할지
     */
    suspend fun judgeRequest(messages: List<ChatMessage>, server: SshServer?, planned: Boolean): ModelCall.Request? {
        val settings = judgeSettings(careful = planned)
        val shell = server != null
        val known = if (planned && server != null && config.settings.parallelMap) Planner.mapNote(maps.of(server), START_MAP_CHARS) else ""
        val message = ChatMessage(role = Role.USER, content = known.ifEmpty { null }?.plus("\n").orEmpty() + withContext(Dispatchers.IO) { Splitter.transcript(messages, files::read) })
        val plan = check.plan(listOf(message), listOf(settings.judgeModel), settings) ?: return null
        val prompt = when {
            planned -> Planner.START_PROMPT + "\n\n" + Planner.room(settings.workers) + (if (shell) "\n\n" + Planner.SHELL_NOTE else "") + webNote() + refineNote()
            else -> if (shell) Splitter.PROMPT + "\n\n" + Splitter.SHELL_NOTE else Splitter.PROMPT
        }
        return ModelCall.Request(settings.judgeModel, PromptBuilder.withLanguage(prompt), listOf(message), settings, plan, JUDGE_SECONDS)
    }

    /**
     * @param server 조각이 명령을 스스로 실행할 서버
     * @return 판단과 그 호출의 기록. 응답을 받지 못했으면 나누지 않는 것으로 본다. Planner의 계획이면 기록에 목표가 있다.
     */
    suspend fun judge(messages: List<ChatMessage>, request: ModelCall.Request, planned: Boolean, server: SshServer?): Pair<Splitter.Verdict, Parallel> {
        var requests = 0
        val began = System.nanoTime()
        val answer = call.run(UUID.randomUUID().toString(), request, onSend = { requests++ }, onLate = {})
        val record = Parallel(judge = answer.copy(content = "", reasoning = ""), requests = requests, seconds = secondsSince(began), tokens = spent(answer, request))
        val error = answer.error
        if (error != null) return Splitter.Verdict.Single(tr("판단하지 못했습니다. $error", "The decision failed. $error")) to record
        if (!planned) return withContext(Dispatchers.Default) { Splitter.parse(answer.content, messages) } to record
        val start = withContext(Dispatchers.Default) { Planner.start(answer.content, messages) }
        return when {
            start == null -> Splitter.Verdict.Single(tr("계획을 읽을 수 없습니다.", "The plan could not be read.")) to record
            start.pieces.isEmpty() -> Splitter.Verdict.Single(start.reason.ifEmpty { tr("나눌 필요가 없는 작업입니다.", "The task does not need to be split.") }) to record
            else -> {
                val plan = record.copy(goals = start.goals, todo = start.todo)
                if (!config.settings.parallelRefine) return Splitter.Verdict.Split(start.reason, start.pieces) to plan
                val known = if (server != null && config.settings.parallelMap) maps.of(server) else emptyList()
                var used = 0L
                val (refined, note) = refine(messages, plan, start.pieces, known, server != null, mayReturn = true) { ask ->
                    call.run(UUID.randomUUID().toString(), ask, onSend = { requests++ }, onLate = {}).also { used = spent(it, ask) }
                }
                Splitter.Verdict.Split(start.reason, refined.pieces) to
                    plan.copy(refines = listOf(note), returned = refined.returned, requests = requests, seconds = secondsSince(began), tokens = plan.tokens + used)
            }
        }
    }

    /**
     * 새 일들을 Refiner에게 한 번에 보내 다듬는다. 보내지 못했거나 읽을 수 없으면 Planner가 적은 그대로 쓴다.
     * @param work 새 일을 더하기 전의 작업
     * @param tasks 새 일. 이미 있는 조각 뒤에 온다.
     * @param retries 사용자가 보고 있지 않을 때 [ModelCall.Request.retries]
     * @param mayReturn 돌려보낼 수 있는지. 돌려보낸 바로 다음 계획은 다시 돌려보내지 않아, 둘이 끝없이 주고받지 않게 한다.
     * @return 시작할 일과, 그 호출의 기록. 기록의 content에는 돌려보낸 일을, error에는 다듬지 못한 이유를 적는다.
     */
    private suspend fun refine(
        messages: List<ChatMessage>,
        work: Parallel,
        tasks: List<Piece>,
        assets: List<Asset>,
        shell: Boolean,
        mayReturn: Boolean,
        retries: Int = 0,
        send: suspend (ModelCall.Request) -> ChatMessage,
    ): Pair<Refiner.Result, ChatMessage> {
        val asIs = Refiner.Result(tasks)
        val model = config.settings.refineModel
        val settings = judgeSettings(careful = true, model)
        val text = withContext(Dispatchers.Default) { Secrets.mask(Refiner.request(messages.last().content, work, tasks, assets)) }
        val message = ChatMessage(role = Role.USER, content = text)
        val plan = check.quietPlan(listOf(message), model, settings, share = 1)
            ?: return asIs to ChatMessage(role = Role.ASSISTANT, model = model, error = tr("다듬을 모델에 보낼 수 없습니다. 키, 잔액, 사용 한도, 모델이 읽을 수 있는 길이를 확인하세요.", "The refining model could not be used. Check its key, your balance and usage limit, and how much it can read."))
        val prompt = listOfNotNull(Refiner.PROMPT, Refiner.RETURN_RULE.takeIf { mayReturn }, if (shell) Refiner.SHELL_NOTE else Refiner.TEXT_NOTE).joinToString("\n\n")
        val answer = send(ModelCall.Request(model, PromptBuilder.withLanguage(prompt), listOf(message), settings, plan, JUDGE_SECONDS, retries = retries))
        val note = answer.copy(content = "", reasoning = "")
        if (answer.error != null) return asIs to note
        val room = Planner.room(work.pieces)
        val result = withContext(Dispatchers.Default) { Refiner.read(answer.content, tasks, work.pieces.size, room, mayReturn, mustStart = work.pieces.isEmpty(), given = text) }
            ?: return asIs to note.copy(error = tr("다듬은 내용을 읽을 수 없습니다.", "The refined tasks could not be read."))
        return result to note.copy(content = result.returned.joinToString("\n"))
    }

    // ---- 조각 실행 ----

    /** 검사를 마쳐 보내기만 하면 되는 조각들 */
    class Ready(val requests: List<ModelCall.Request>, val pieces: List<Piece>, val copies: List<Attachment>)

    /**
     * 조각마다 보낼 요청을 만들고 비밀 검사와 비용 검사를 한다. 하나라도 보낼 수 없으면 이유를 알리고 null을 돌려준다.
     * @param messages 조각이 맥락을 고른 대화
     */
    suspend fun prepare(draft: ParallelDraft, messages: List<ChatMessage>, missing: () -> Unit): Ready? {
        val built = draft.pieces.map { Pieces.message(it, messages) ?: return null.also { missing() } }
        val safe = secrets.checkAll(built.mapIndexed { i, message ->
            tr("조각 ${draft.indexes[i] + 1}", "Part ${draft.indexes[i] + 1}") to message
        }) ?: return null
        // 저장되는 조각의 내용도 보낸 것과 같게 가린다.
        val pieces = draft.pieces.mapIndexed { i, piece ->
            if (safe[i] == built[i]) piece else piece.copy(title = Secrets.mask(piece.title), task = Secrets.mask(piece.task))
        }
        val copies = safe.flatMap { it.attachments } - built.flatMap { it.attachments }.toSet()
        val shell = draft.server != null
        val settings = workerSettings(shell, tools = shell)
        val system = PromptBuilder.build(settings, config.personalization, autoRun = shell) + "\n\n" + Pieces.RULE
        val requests = pieces.mapIndexed { i, piece ->
            val plan = check.plan(listOf(safe[i]), listOf(piece.model), settings, share = draft.calls)
            if (plan == null) {
                composer.deleteUnused(copies)
                return null
            }
            ModelCall.Request(piece.model, system, listOf(safe[i]), settings, plan, Parallel.TIME_LIMIT, draft.calls, retries = if (shell) RETRIES else 0, web = shell && webOn)
        }
        return Ready(requests, pieces, copies)
    }

    /**
     * 조각들을 동시에 실행한다. 모두 성공하면 합치고, 실패한 것이 있거나 합치지 않기로 했으면 결과를 이어 붙여 둔다.
     * @param shell 조각이 명령을 스스로 실행할 길. 없으면 답변만 받는다.
     */
    suspend fun run(sessionId: String, messageId: String, indexes: List<Int>, ready: Ready, shell: WorkerShell?) = timed(sessionId, messageId) {
        try {
            val gate = Semaphore(work(sessionId, messageId)?.limit ?: 1)
            coroutineScope {
                // Main.immediate면 중단할 때 먼저 취소된 조각이 그 자리에서 끝나며 차례를 넘겨, 아직 취소되지 않은 다음 조각이 요청을 보낸다.
                // Main은 이어 실행하는 일을 뒤로 미루므로 그 전에 모든 조각이 취소된다.
                indexes.forEachIndexed { i, index ->
                    launch(Dispatchers.Main) {
                        gate.withPermit {
                            if (tight(sessionId, messageId, ready.requests[i].history.sumOf(::messageTokens))) {
                                cap(sessionId, messageId)
                                refuse(sessionId, messageId, index, TokenBudget.stopped())
                            } else runPiece(sessionId, messageId, index, ready.requests[i], shell)
                        }
                    }
                }
            }
        } finally {
            composer.deleteUnused(ready.copies)
        }
        if (!config.settings.parallelJoin && work(sessionId, messageId)?.pieces?.all { it.ok } == true) mergeResults(sessionId, messageId)
    }

    // ---- Planner가 이끄는 작업 ----

    /**
     * 처음 맡길 일들을 보낼 수 있는지 미리 보고, 동시에 실행할 수를 정한다. 동시에 도는 호출들이 남은 돈을 나눠 쓰므로,
     * 수를 정하지 않은 작업이면 답변이 너무 짧아지지 않는 만큼만 동시에 돌린다.
     * @return 보낼 수 없으면 이유를 알리고 null을 돌려준다.
     */
    fun workers(draft: ParallelDraft, messages: List<ChatMessage>): Int? {
        val settings = workerSettings(draft.server != null, tools = true)
        val request = messages.takeLast(1).map { it.copy(attachments = emptyList()) } // 첨부는 받는 조각이 시작할 때 본다.
        val models = draft.pieces.map { it.model }.ifEmpty { listOf(settings.pieceModel) }.distinct()
        val output = if (settings.maxTokens > 0) minOf(settings.maxTokens, ROOMY_OUTPUT) else ROOMY_OUTPUT
        val limit = if (!settings.unlimited) settings.workers
        else listOf(settings.workers, 24, 16, 12, 8, 6, 4, 3).firstOrNull { n -> models.all { check.fits(request, it, settings, n + 1, output) } } ?: 2
        return limit.takeIf { models.all { check.plan(request, listOf(it), settings, limit + 1) != null } }
    }

    /**
     * 조각을 실행하면서, 결과가 나와 자리가 비면 Planner에게 다음 일을 받아 이어 간다. 더 할 일이 없으면 합친다.
     * 이미 시작한 조각은 사용자가 중단하지 않는 한 끝까지 둔다.
     */
    suspend fun runPlanned(sessionId: String, messageId: String, shell: WorkerShell?) = timed(sessionId, messageId) {
        scratch = emptyList()
        reports = emptyMap()
        coroutineScope {
            val limit = work(sessionId, messageId)?.limit ?: 1
            val running = mutableSetOf<Int>()
            val changed = Channel<Unit>(Channel.CONFLATED)
            // 새 결과가 있어 다시 계획해야 하는지. 이어서 하는데 실행할 조각이 없으면 계획부터 받는다.
            var news = work(sessionId, messageId)?.pieces.orEmpty().all { it.done }
            var planning = false
            var ended = false
            var misses = 0
            // 도는 조각이 새로 알린 사실이 있는지. 결과가 나왔을 때와 달리 간격을 두고 계획한다.
            var facts = false
            var gap = FACT_GAP_MS
            var timer: Job? = null
            var hinted = false // 계획을 묻는 사이에 새 지시가 왔는지
            var refuted = false // 계획을 묻는 사이에 틀린 것으로 드러난 발견이 있는지
            var held = false // 토큰 한도 때문에 할 일을 두고 기다리는지
            takeHints(messageId) {
                news = true
                hinted = true
                ended = false
                changed.trySend(Unit)
            }
            // 아래의 코루틴은 모두 Main에서만 돌아 값을 동시에 바꾸지 않는다. run()과 같은 이유로 immediate는 쓰지 않는다.
            while (true) {
                // 계획하는 사이에 조각을 더하면 Planner가 센 번호와 어긋난다.
                if (shell != null && shell.closed == null && !planning && config.settings.parallelRetest) addRetests(sessionId, messageId)
                val pieces = work(sessionId, messageId)?.pieces ?: break
                held = false
                val open = shell?.closed == null // 사용자가 명령 실행을 막았으면 새로 시작하지 않는다.
                val ready = pieces.indices.filter { i -> !pieces[i].done && i !in running && pieces[i].after.all { pieces[it].ok } }
                if (open) ready.take(limit - running.size).forEach { index ->
                    if (tight(sessionId, messageId, 0, running + index)) {
                        held = true // 도는 조각이 생각보다 적게 쓰고 끝나면 다시 본다.
                        return@forEach
                    }
                    running += index
                    launch(Dispatchers.Main) {
                        runPlannedPiece(sessionId, messageId, index, shell, limit + 1) {
                            facts = true
                            changed.trySend(Unit)
                        }
                        running -= index
                        news = true
                        val now = work(sessionId, messageId)
                        // 이룬 줄 알고 끝냈어도 재검증에서 근거가 틀렸으면 다시 계획해 가짜 성공을 막는다.
                        if (now?.pieces?.get(index)?.retest?.any { now.findings.getOrNull(it)?.verdict == Verdict.REFUTED } == true) {
                            refuted = true
                            ended = false
                        }
                        changed.trySend(Unit)
                    }
                }
                if (facts && !news && !planning && !ended && timer == null) timer = launch(Dispatchers.Main) {
                    delay(gap)
                    timer = null
                    news = news || facts
                    changed.trySend(Unit)
                }
                // 빈자리가 없으면 계획해도 바로 시작할 수 없으므로, 그동안 나온 결과를 모아 한 번에 묻는다.
                val planTokens = work(sessionId, messageId)?.plans?.lastOrNull { it.promptTokens != null }?.promptTokens ?: PLAN_TOKENS
                val wanted = open && news && !planning && !ended && running.size < limit
                if (wanted && tight(sessionId, messageId, planTokens, running)) held = true
                else if (wanted) {
                    planning = true
                    timer?.cancel()
                    timer = null
                    launch(Dispatchers.Main) {
                        if (running.isNotEmpty()) delay(GATHER_MS)
                        news = false
                        facts = false
                        hinted = false
                        refuted = false
                        when (planNext(sessionId, messageId, running, shell)) {
                            Next.ADDED -> {
                                misses = 0
                                gap = FACT_GAP_MS
                            }
                            Next.NOTHING -> {
                                misses = 0
                                gap = (gap * 2).coerceAtMost(MAX_FACT_GAP_MS)
                            }
                            Next.RETURNED -> {
                                misses = 0
                                news = true
                            }
                            Next.END -> ended = !hinted && !refuted
                            Next.STOPPED -> ended = true
                            Next.MISSED -> if (++misses < MAX_MISSES) news = true else ended = true
                        }
                        planning = false
                        changed.trySend(Unit)
                    }
                }
                if (running.isEmpty() && !planning) break
                changed.receive()
            }
            timer?.cancel()
            if (held) cap(sessionId, messageId)
        }
        takeHints(null, null)
        remember(sessionId, messageId, shell) // 속한 자산이 나중에 알려진 것까지 잇는다.
        // 앞 일이 실패했거나, 토큰 한도에 닿았거나, 명령을 실행할 수 없게 되어 시작하지 못한 조각
        val reason = shell?.closed ?: if (work(sessionId, messageId)?.capped == true) TokenBudget.stopped() else tr("앞 일이 끝나지 않아 시작하지 않았습니다.", "Not started because an earlier task did not finish.")
        changeWork(sessionId, messageId) { work ->
            work.copy(pieces = work.pieces.map {
                if (it.done) it else it.copy(done = true, answer = it.answer.copy(error = reason))
            })
        }
        if (work(sessionId, messageId)?.pieces?.any { it.ok } == true) mergeResults(sessionId, messageId)
    }

    /** 조각 하나가 받을 글을 지금까지의 결과로 만들어 실행한다. 다른 Worker의 결과에 든 비밀은 묻지 않고 가린다. */
    private suspend fun runPlannedPiece(sessionId: String, messageId: String, index: Int, shell: WorkerShell?, share: Int, onFact: () -> Unit) {
        fun fail(reason: String) = refuse(sessionId, messageId, index, reason)
        val now = work(sessionId, messageId) ?: return
        val piece = now.pieces[index]
        val messages = asked(sessionId, messageId)
        val message = withContext(Dispatchers.Default) { Planner.message(piece, index, now, messages)?.let { it.copy(content = Secrets.mask(it.content)) } }
            ?: return fail(tr("조각에 필요한 메시지나 파일이 대화에 없습니다.", "A message or file that a part needs is no longer in this chat."))
        val safe = checking.withLock { secrets.checkAll(listOf(tr("조각 ${index + 1}", "Part ${index + 1}") to message)) }?.single()
            ?: return fail(tr("비밀로 보이는 값이 있어 보내지 않았습니다.", "Not sent because it seems to contain secrets."))
        try {
            val settings = workerSettings(shell != null, tools = true)
            val plan = check.plan(listOf(safe), listOf(piece.model), settings, share)
                ?: return fail(tr("잔액이나 사용 한도 또는 모델의 문제로 보내지 못했습니다.", "Could not be sent because of your balance, usage limit, or the model."))
            val system = PromptBuilder.build(settings, config.personalization, autoRun = shell != null) + "\n\n" + Planner.RULE
            // 재검증은 명령의 출력만 보고 판단한다.
            val web = webOn && piece.retest.isEmpty()
            runPiece(sessionId, messageId, index, ModelCall.Request(piece.model, system, listOf(safe), settings, plan, Parallel.TIME_LIMIT, share, retries = RETRIES, web = web), shell, Board(sessionId, messageId, index, now, shell, onFact))
        } finally {
            composer.deleteUnused(safe.attachments - message.attachments.toSet())
        }
    }

    /**
     * 조각 하나가 일하는 도중에 다른 조각, Planner와 주고받는 곳
     * @param start 조각에게 보낸 글을 만들 때의 상태. 거기 든 것은 다시 알리지 않는다.
     * @param onFact 새 사실을 알렸을 때 부른다.
     */
    private inner class Board(private val sessionId: String, private val messageId: String, private val index: Int, start: Parallel, private val shell: WorkerShell?, private val onFact: () -> Unit) {
        private var seen = start.facts.size
        private var heard = start.hints.size
        private var found = start.findings.size
        private var fixed = start.fixes.size
        private val told = start.pieces.indices.filterTo(mutableSetOf()) { start.pieces[it].done }

        /**
         * 답변에 적힌 사실, 발견, 서버의 구성을 모두가 보게 적는다.
         * @param turns 지금까지의 과정. 발견의 근거를 여기 있는 출력과 대조한다.
         * @param last 마지막 답변인지. 결과로 전해지므로 사실은 따로 알리지 않는다.
         */
        suspend fun post(answer: String, turns: List<ChatMessage>, last: Boolean = false) {
            val now = work(sessionId, messageId) ?: return
            val piece = now.pieces[index]
            // 출력이 길 수 있어 대조는 화면 스레드에서 하지 않는다. 그사이 목록이 바뀔 수 있으므로 읽은 것만 가져와 지금 목록에 더한다.
            val read = withContext(Dispatchers.Default) {
                if (piece.retest.isEmpty()) Evidence.findings(answer, index, turns) else Evidence.verdicts(answer, piece, turns, now.findings)
            }
            val latest = work(sessionId, messageId) ?: return
            val told = Planner.facts(answer, index, latest)
            val facts = if (last) emptyList() else told
            changeWork(sessionId, messageId) { work ->
                if (piece.retest.isEmpty()) work.copy(facts = work.facts + facts, findings = Evidence.join(work.findings, read))
                else Evidence.recheckGoals(work.copy(facts = work.facts + facts, findings = Evidence.judge(work.findings, read, piece.retest)))
            }
            val changed = work(sessionId, messageId)?.findings != latest.findings
            val assets = withContext(Dispatchers.Default) { Evidence.assets(answer, System.currentTimeMillis()) }
            if (assets.isNotEmpty() && shell != null) {
                if (shell.record && config.settings.parallelMap) maps.add(shell.server, assets) else scratch = Evidence.merge(scratch, assets, ServerMap.MAX)
                reports = Evidence.report(reports, index, assets)
            }
            // 작업이 끝나기 전에 멈춰도 남도록 알아낸 즉시 적는다.
            if (changed || told.isNotEmpty()) remember(sessionId, messageId, shell, told - facts.toSet())
            if (facts.isNotEmpty() || read.isNotEmpty() && piece.retest.isEmpty()) onFact()
        }

        /** 지난번에 알린 뒤로 생긴 일 */
        fun news(): String? {
            val now = work(sessionId, messageId) ?: return null
            return Planner.news(now, index, seen, told, heard, if (now.pieces[index].retest.isEmpty()) found else now.findings.size, fixed)?.let(Secrets::mask).also {
                seen = now.facts.size
                heard = now.hints.size
                found = now.findings.size
                fixed = now.fixes.size
                told += now.pieces.indices.filter { now.pieces[it].done }
            }
        }

        suspend fun trace(query: String): String? {
            val now = work(sessionId, messageId) ?: return null
            return withContext(Dispatchers.Default) { Planner.trace(query, now, index)?.let(Secrets::mask) }
        }
    }

    /**
     * 지금까지의 발견과 사실을 서버 지도에 적고, 틀린 것으로 드러난 것은 지도에서 뺀다.
     * @param last 마지막 답변에만 있어 [Parallel.facts]에는 없는 사실
     */
    private suspend fun remember(sessionId: String, messageId: String, shell: WorkerShell?, last: List<Fact> = emptyList()) {
        if (shell == null || !shell.record || !config.settings.parallelMap) return
        while (true) {
            val now = work(sessionId, messageId) ?: return
            val known = maps.of(shell.server)
            val (wrong, notes) = withContext(Dispatchers.Default) {
                Evidence.disproved(now) to Evidence.anchored(now.copy(facts = now.facts + last), known, System.currentTimeMillis())
            }
            // 만드는 사이 판정이 나왔으면 틀린 것을 되살릴 수 있으므로 다시 만든다. 여기부터 적을 때까지는 다른 코루틴이 끼어들지 않는다.
            val latest = work(sessionId, messageId) ?: return
            if (latest.findings != now.findings || latest.fixes != now.fixes) continue
            maps.correct(shell.server, wrong)
            maps.add(shell.server, notes)
            return
        }
    }

    /** 저장하지 않는 작업에서 알아낸 서버의 구성. 작업이 끝나면 쓰지 않는다. */
    private var scratch = emptyList<Asset>()

    /** 도는 작업에서 자산마다 어느 조각이 무엇이라고 알렸는지. 서로 다르게 알린 것을 Planner에게 보여 준다. */
    private var reports = emptyMap<String, List<Evidence.Report>>()

    /** 끝난 조각들이 찾은 것을 다시 확인할 조각을 더한다. 고른 모델이 여럿이면 찾은 것과 다른 모델에 맡긴다. */
    private fun addRetests(sessionId: String, messageId: String) {
        val now = work(sessionId, messageId) ?: return
        val room = Parallel.MAX_PIECES - now.pieces.size
        val added = Evidence.waiting(now).take(room.coerceAtLeast(0)).map { ids ->
            val finder = now.findings[ids.first()].piece
            val model = now.pieces[finder].model
            Evidence.retest(now, ids, tr("조각 ${finder + 1}의 발견 재검증", "Re-check of part ${finder + 1}"), alternatives(model).firstOrNull() ?: model)
        }
        if (added.isNotEmpty()) changeWork(sessionId, messageId) { it.copy(pieces = it.pieces + added) }
    }

    /** [model] 대신 쓸 수 있는, 사용자가 조각에 고른 다른 모델. 무료 모델을 유료 모델로 바꿔 돈이 들게 하지는 않는다. */
    private fun alternatives(model: String): List<String> {
        val settings = config.settings
        val free = catalog.find(model)?.isFree == true
        return (0..<settings.modelSlots).map(settings::pieceModel).distinct().filter { other ->
            other != model && !call.isResting(other) && catalog.find(other)?.chat != false && (!free || catalog.find(other)?.isFree == true)
        }
    }

    /** 다시 계획한 뒤에 할 일. [RETURNED]는 새 일을 Refiner가 모두 돌려보낸 경우, [MISSED]는 답을 받지 못했거나 읽을 수 없는 경우, [STOPPED]는 보낼 수 없는 경우다. */
    private enum class Next { ADDED, NOTHING, RETURNED, END, MISSED, STOPPED }

    /** 지금까지의 결과를 보내 다음 일을 받고, 대화에 적는다. */
    private suspend fun planNext(sessionId: String, messageId: String, running: Set<Int>, shell: WorkerShell?): Next {
        val now = work(sessionId, messageId) ?: return Next.STOPPED
        val messages = asked(sessionId, messageId)
        val started = running.toSet()
        val said = reports
        val assets = known(shell, now)
        val message = ChatMessage(role = Role.USER, content = withContext(Dispatchers.Default) { Secrets.mask(Planner.report(messages, now, started, assets, Evidence.clashes(said))) })
        val settings = judgeSettings(careful = true)
        val model = settings.judgeModel
        val plan = check.plan(listOf(message), listOf(model), settings) ?: return Next.STOPPED
        val prompt = (if (shell != null) Planner.STEP_PROMPT + "\n\n" + Planner.SHELL_NOTE else Planner.STEP_PROMPT) + webNote() + refineNote()
        val request = ModelCall.Request(model, PromptBuilder.withLanguage(prompt), listOf(message), settings, plan, JUDGE_SECONDS, retries = RETRIES)
        val id = UUID.randomUUID().toString()
        fun note(call: ChatMessage, reason: String = "") = changeWork(sessionId, messageId) { work ->
            work.copy(plans = work.plans.map { if (it.id == id) call.copy(content = reason, reasoning = "", cost = fullCost(it, call)) else it })
        }
        changeWork(sessionId, messageId) { it.copy(planning = true, plans = it.plans + ChatMessage(id = id, role = Role.ASSISTANT, model = model)) }
        try {
            val answer = call.run(id, request, { countRequest(sessionId, messageId) }, { late(id, it) }) { note(it) }
            countTokens(sessionId, messageId, answer, request)
            if (answer.error != null) return Next.MISSED
            val latest = work(sessionId, messageId) ?: return Next.STOPPED
            val step = withContext(Dispatchers.Default) { Planner.step(answer.content, latest, running.toSet(), messages, assets) }
            if (step == null) {
                note(answer.copy(error = tr("계획을 읽을 수 없습니다.", "The plan could not be read.")))
                return Next.MISSED
            }
            note(answer, step.reason)
            changeWork(sessionId, messageId) { work ->
                // 계획을 읽는 사이 시작한 조각은 빼지 않는다. 뺀 조각의 결과를 기다리던 것도 함께 뺀다.
                fun waiting(i: Int) = i !in running && !work.pieces[i].done && work.pieces[i].retest.isEmpty()
                val gone = work.pieces.indices.filterTo(mutableSetOf()) { waiting(it) && (step.done || it in step.dropped) }
                do {
                    val more = gone.addAll(work.pieces.indices.filter { waiting(it) && work.pieces[it].after.any(gone::contains) })
                } while (more)
                work.copy(
                    goals = step.goals,
                    todo = step.todo,
                    fixes = work.fixes + step.fixes,
                    returned = emptyList(),
                    pieces = work.pieces.mapIndexed { i, piece -> if (i in gone) piece.copy(done = true, skipped = true) else piece },
                )
            }
            if (step.fixes.isNotEmpty() && shell != null) {
                reports = Evidence.settled(reports, step.fixes)
                if (shell.record) maps.correct(shell.server, step.fixes)
                scratch = Evidence.correct(scratch, step.fixes)
                remember(sessionId, messageId, shell)
            }
            if (step.done) return Next.END
            if (step.added.isEmpty()) return Next.NOTHING
            val refined = refineNext(sessionId, messageId, messages, step.added, running, shell, mayReturn = now.returned.isEmpty())
            changeWork(sessionId, messageId) { work ->
                work.copy(returned = refined.returned, pieces = work.pieces + refined.pieces.mapIndexed { i, piece -> piece.copy(model = config.settings.pieceModel(work.pieces.size + i)) })
            }
            return if (refined.pieces.isEmpty()) Next.RETURNED else Next.ADDED
        } finally {
            changeWork(sessionId, messageId) { it.copy(planning = false, refining = false) }
            chats.persist(sessionId)
        }
    }

    /** 도는 작업에 더할 일을 다듬는다. 꺼 두었거나 토큰 한도에 가까우면 Planner가 적은 그대로 돌려준다. */
    private suspend fun refineNext(sessionId: String, messageId: String, messages: List<ChatMessage>, tasks: List<Piece>, running: Set<Int>, shell: WorkerShell?, mayReturn: Boolean): Refiner.Result {
        val now = work(sessionId, messageId)
        if (now == null || !config.settings.parallelRefine || tight(sessionId, messageId, PLAN_TOKENS, running)) return Refiner.Result(tasks)
        val id = UUID.randomUUID().toString()
        fun note(call: ChatMessage) = changeWork(sessionId, messageId) { work ->
            work.copy(refines = work.refines.map { if (it.id == id) call.copy(id = id, reasoning = "", cost = fullCost(it, call)) else it })
        }
        changeWork(sessionId, messageId) { it.copy(refining = true, refines = it.refines + ChatMessage(id = id, role = Role.ASSISTANT, model = config.settings.refineModel)) }
        val (result, call) = refine(messages, now, tasks, known(shell, now), shell != null, mayReturn, RETRIES) { request ->
            call.run(id, request, { countRequest(sessionId, messageId) }, { late(id, it) }) { note(it.copy(content = "")) }.also { countTokens(sessionId, messageId, it, request) }
        }
        note(call)
        return result
    }

    /** 지금 서버에 대해 알고 있는 것. 최근 것이 앞이다. */
    private fun known(shell: WorkerShell?, work: Parallel): List<Asset> {
        if (shell == null) return emptyList()
        val all = Evidence.merge(if (config.settings.parallelMap) maps.of(shell.server) else emptyList(), scratch.reversed(), ServerMap.MAX)
        return if (shell.record) all else Evidence.correct(all, work.fixes)
    }

    /** 도는 작업의 Planner를 깨운다. 새 지시를 받을 수 있는 동안에만 있다. */
    private var onHint: (() -> Unit)? = null

    /** 지금 지시를 더할 수 있는 답변의 ID */
    var hintable by mutableStateOf<String?>(null)
        private set

    private fun takeHints(messageId: String?, wake: (() -> Unit)?) {
        hintable = messageId
        onHint = wake
    }

    /**
     * 도는 작업에 사용자의 지시를 더한다. Planner는 다음 계획 때, 명령을 실행하는 조각은 다음 출력과 함께 받는다.
     * 여러 AI에게 가므로 비밀로 보이는 값은 가린다.
     * @return 더했는지. 이미 합치고 있거나 끝났으면 false다.
     */
    fun addHint(sessionId: String, messageId: String, text: String): Boolean {
        val wake = onHint ?: return false
        val now = work(sessionId, messageId)?.takeIf { it.planned && it.hints.size < Parallel.MAX_HINTS } ?: return false
        val hint = Secrets.mask(text).replace(Regex("\\s+"), " ").trim().take(Parallel.MAX_HINT).ifEmpty { return false }
        changeWork(sessionId, messageId) { it.copy(hints = now.hints + hint) }
        chats.persist(sessionId)
        wake()
        return true
    }

    // ---- 토큰 한도 ----

    private fun spent(answer: ChatMessage, request: ModelCall.Request) = TokenBudget.of(answer) { request.history.sumOf(::messageTokens) }

    private fun countTokens(sessionId: String, messageId: String, answer: ChatMessage, request: ModelCall.Request) =
        changeWork(sessionId, messageId) { it.copy(tokens = it.tokens + spent(answer, request)) }

    /** 요청을 하나 더 보내면 마무리할 몫이 모자라는지. 도는 동안 설정에서 한도를 바꾸면 그때부터 바꾼 값으로 본다. */
    private fun tight(sessionId: String, messageId: String, next: Int, running: Collection<Int>? = null): Boolean {
        val work = work(sessionId, messageId) ?: return false
        return TokenBudget.isTight(work, config.settings.parallelTokens, next, running ?: work.pieces.indices.filter { work.pieces[it].started && !work.pieces[it].done })
    }

    /** 토큰 한도 때문에 하지 못한 일이 있다고 적는다. */
    private fun cap(sessionId: String, messageId: String) = changeWork(sessionId, messageId) { it.copy(capped = true) }

    /** 조각을 시작하지 않고 이유를 적는다. */
    private fun refuse(sessionId: String, messageId: String, index: Int, reason: String) = changeWork(sessionId, messageId) { work ->
        work.copy(pieces = work.pieces.mapIndexed { i, piece -> if (i == index) piece.copy(done = true, answer = piece.answer.copy(error = reason)) else piece })
    }

    /** 병렬 작업을 시킨 요청까지의 대화 */
    private fun asked(sessionId: String, messageId: String): List<ChatMessage> {
        val messages = chats.messages(sessionId)
        val before = messages.takeWhile { it.id != messageId }
        return before.take(before.indexOfLast { it.role == Role.USER } + 1)
    }

    // ---- 조각 하나 ----

    private suspend fun runPiece(sessionId: String, messageId: String, index: Int, request: ModelCall.Request, shell: WorkerShell?, board: Board? = null) {
        val start = System.nanoTime()
        fun change(edit: (Piece) -> Piece) = changeWork(sessionId, messageId) { work ->
            work.copy(pieces = work.pieces.mapIndexed { i, piece -> if (i == index) edit(piece).copy(seconds = secondsSince(start)) else piece })
        }
        suspend fun send(request: ModelCall.Request): ChatMessage {
            val id = UUID.randomUUID().toString()
            return call.run(id, request, { countRequest(sessionId, messageId) }, { late(id, it) }) { received -> change { it.copy(answer = received) } }
                .also { countTokens(sessionId, messageId, it, request) }
        }
        /** 요청이 몰려 거절당하면, 사용자가 조각에 고른 다른 모델이 이어받는다. 이어서 계획하는 작업에서만 한다. */
        suspend fun ask(request: ModelCall.Request): ChatMessage {
            if (board == null) return send(request)
            fun next(tried: Set<String>): ModelCall.Request? = alternatives(request.model).filter { it !in tried }.firstNotNullOfOrNull { standIn(request, it) }
            var now = if (call.isResting(request.model)) next(setOf(request.model)) ?: request else request
            val tried = mutableSetOf(now.model)
            while (true) {
                val answer = send(now.copy(others = { next(tried) != null }))
                if (answer.error == null || answer.content.isNotBlank() || !call.isResting(now.model)) return answer
                now = next(tried) ?: return answer
                tried += now.model
            }
        }
        change { it.copy(started = true) }
        val answer = if (shell == null) ask(request) else {
            val worker = Worker(request, index, messageId, shell, board, ::ask, ::change) { next -> tight(sessionId, messageId, next).also { if (it) cap(sessionId, messageId) } }
            coroutineScope {
                // 출력이 없는 명령을 기다리는 동안에도 걸린 시간이 멈춰 보이지 않게 한다.
                val clock = launch {
                    while (true) {
                        delay(1000)
                        change { it }
                    }
                }
                try {
                    worker.run(work(sessionId, messageId)?.pieces?.getOrNull(index)?.turns.orEmpty()) {
                        chats.persist(sessionId) // 앱이 종료돼도 실행한 명령과 결과는 남긴다.
                    }
                } finally {
                    clock.cancel()
                }
            }
        }
        change { it.copy(answer = answer, done = true) }
        // 앱이 종료돼도 끝난 조각은 남긴다.
        chats.persist(sessionId)
    }

    /** [request]를 [model]이 대신 받을 수 있으면 그 요청. 읽지 못하는 첨부가 있거나 길이나 돈이 모자라면 null이다. */
    private fun standIn(request: ModelCall.Request, model: String): ModelCall.Request? {
        val room = catalog.find(model)?.contextLength?.takeIf { it > 0 }
        if (room != null && request.history.sumOf(::messageTokens) > room * FULL) return null
        return check.quietPlan(request.history, model, request.settings, request.share)?.let { request.copy(model = model, plan = it) }
    }

    /** 한 번에 한 조각의 출력만 검사하고 묻는다. 창이 겹치면 나중 것은 묻지도 못하고 취소된다. */
    private val checking = Mutex()

    /**
     * 명령을 스스로 실행하며 조각 하나를 끝내는 AI. 명령을 요청하지 않는 답변이 나올 때까지 횟수 제한 없이 되풀이한다.
     * @param ask 모델에 보내고 답변을 받는다. 화면에 적는 일까지 한다.
     * @param change 대화에 적힌 조각을 바꾼다.
     * @param tight 이만큼 드는 요청을 보내면 토큰 한도에 닿는지. 닿으면 마무리해야 한다.
     */
    private inner class Worker(
        private val request: ModelCall.Request,
        private val index: Int,
        private val messageId: String,
        private val shell: WorkerShell,
        private val board: Board?,
        private val ask: suspend (ModelCall.Request) -> ChatMessage,
        private val change: ((Piece) -> Piece) -> Unit,
        private val tight: (next: Int) -> Boolean,
    ) {
        /** 지금까지의 과정. 보낸 것과 같다. */
        private var turns = emptyList<ChatMessage>()

        /** 앞에서부터 이만큼은 실행 결과를 줄여서 보낸다. */
        private var shortened = 0

        /**
         * @param earlier 지난번에 실패하기 전까지의 과정. 이어서 한다.
         * @param onStep 명령 하나가 끝날 때마다 부른다.
         * @return 마지막 답변. 끝내지 못했으면 error에 이유가 있다.
         */
        suspend fun run(earlier: List<ChatMessage>, onStep: () -> Unit): ChatMessage {
            turns = earlier
            // 지난번에 보내지 않기로 한 출력이 들어 있을 수 있다.
            if (!checkOutputs(earlier.filter { it.role == Role.NOTICE })) return stopped(unsent())
            val folder = Pieces.folder(index, messageId)
            val system = request.system + "\n\n" + Pieces.shellRule(folder, board != null)
            var failures = 0
            var asked = "" // 바로 앞에서 찾아본 말
            var repeated = 1 // 같은 명령이 같은 결과를 몇 번 이어서 냈는지
            var before: Pair<String, String>? = null
            val used = turns.sumOf(::ownTokens) // 이어서 하면 한도를 새로 센다.
            while (true) {
                var history = history()
                val next = withContext(Dispatchers.Default) { history.sumOf(::messageTokens) }
                val share = config.settings.parallelPiece
                val full = share > 0 && turns.sumOf(::ownTokens) - used + next * 2 >= share // 이번 것과 마무리할 것
                val capped = turns.isNotEmpty() && tight(next)
                val last = capped || turns.isNotEmpty() && full
                // 대화에 남기면 이어서 할 때도 명령을 실행하지 않으므로 이번 요청에만 넣는다.
                if (last) history = history.dropLast(1) + history.last().let { it.copy(content = it.content + "\n\n" + if (capped) Pieces.WRAP_UP else Pieces.WRAP_UP_PIECE) }
                val plan = check.plan(history, listOf(request.model), request.settings, request.share)
                    ?: return stopped(tr("잔액이나 사용 한도 때문에 다음 요청을 보내지 못했습니다.", "The next request could not be sent because of your balance or usage limit."))
                val answer = ask(request.copy(system = system, history = history, plan = plan, cacheSession = "$messageId-$index"))
                if (answer.error != null) return answer
                if (last || !Ssh.asks(answer.content) && (board == null || Planner.traceQuery(answer.content) == null)) board?.post(answer.content, turns, last = true)
                if (last) {
                    val unfinished = Ssh.asks(answer.content) || board != null && Planner.traceQuery(answer.content) != null
                    return if (unfinished) answer.copy(error = tr("토큰 한도에 닿아 끝내지 못했습니다.", "Could not finish before the token limit was reached.")) else answer
                }
                if (!Ssh.asks(answer.content)) {
                    val query = board?.let { Planner.traceQuery(answer.content) } ?: return answer
                    board.post(answer.content, turns)
                    val found = board.trace(query)
                    add(answer, ChatMessage(role = Role.NOTICE, content = found ?: "Nothing about \"$query\" in the other workers' logs."))
                    onStep()
                    if (found == null || query == asked) failures++
                    asked = query
                    if (failures >= MAX_FAILURES) return stopped(tr("다른 조각의 기록만 되풀이해 찾아 멈췄습니다.", "Stopped because it kept searching the other parts' logs without getting anywhere."))
                    continue
                }
                board?.post(answer.content, turns)
                asked = ""
                val command = Ssh.requested(answer.content, auto = true)
                // 허용 목록 전체 차단이면 실행하지 않고, 그 이유를 결과로 남겨 Worker가 다음 명령을 고치게 한다.
                val blocked = command?.takeIf { request.settings.whitelistMode == WhitelistMode.BLOCK }
                    ?.let { Whitelist.offLimits(it, request.settings) }?.takeIf { it.isNotEmpty() }
                val output = ChatMessage(role = Role.NOTICE, content = when {
                    command == null -> Pieces.notRun()
                    blocked != null -> Whitelist.blocked(blocked)
                    else -> Ssh.started(command)
                })
                add(answer, output)
                val finished = try {
                    command != null && blocked == null && shell.run(command, folder) { shown -> replace(output.copy(content = shown)) }
                } catch (e: IOException) {
                    // 시작도 못 했으면 과정에서 빼서, 다시 실행할 때 명령부터 다시 받는다. 실행했으면 출력을 보내지 않고 남겨 둔다.
                    if (turns.last().content != output.content) return stopped(e.message.orEmpty())
                    change { it.copy(turns = it.turns.dropLast(2)) }
                    return answer.copy(error = e.message)
                } finally {
                    onStep()
                }
                failures = if (finished) 0 else failures + 1
                if (failures >= MAX_FAILURES) return stopped(blocked?.let(Whitelist::blocked) ?: tr("명령을 ${MAX_FAILURES}번 이어서 실행하지 못했습니다.", "$MAX_FAILURES commands in a row could not be run."))
                if (!checkOutputs(turns.takeLast(1))) return stopped(unsent())
                val result = Ssh.split(turns.last().content)
                repeated = if (result == before) repeated + 1 else 1
                before = result
                if (repeated % REPEATED == 0) add(ChatMessage(role = Role.NOTICE, content = Pieces.repeated(repeated)))
                board?.news()?.let { add(ChatMessage(role = Role.NOTICE, content = it)) }
            }
        }

        private fun ownTokens(turn: ChatMessage): Long = if (turn.role == Role.ASSISTANT) (turn.promptTokens ?: 0).toLong() + (turn.outputTokens ?: 0) else 0

        private fun add(vararg messages: ChatMessage) {
            turns = turns + messages
            change { it.copy(turns = it.turns + messages, answer = blank()) }
        }

        /** 출력에 비밀이 있으면 묻는다. 가리기로 했으면 대화에도 가린 것만 남긴다. 보내지 않기로 했으면 false다. */
        private suspend fun checkOutputs(outputs: List<ChatMessage>): Boolean {
            if (outputs.isEmpty()) return true
            val name = tr("조각 ${index + 1}의 명령과 출력", "Command and output of part ${index + 1}")
            val safe = checking.withLock { secrets.checkAll(outputs.map { name to it }, saved = true) } ?: return false
            safe.filterIndexed { i, message -> message != outputs[i] }.forEach(::replace)
            return true
        }

        private fun unsent() = tr("비밀로 보이는 값이 든 출력을 보내지 않아 멈췄습니다.", "Stopped because output that looks like it contains secrets was not sent.")

        private fun blank() = ChatMessage(role = Role.ASSISTANT, model = request.model)

        private fun stopped(reason: String) = blank().copy(error = reason)

        private fun replace(message: ChatMessage) {
            fun swap(list: List<ChatMessage>) = list.map { if (it.id == message.id) message else it }
            turns = swap(turns)
            change { it.copy(turns = swap(it.turns)) }
        }

        /** 보낼 대화. 요청마다 처음부터 다시 보내므로, 정한 길이를 넘으면 오래된 과정부터 줄인다. */
        private suspend fun history(): List<ChatMessage> {
            val sent = turns.map { if (it.role == Role.NOTICE) it.copy(role = Role.USER) else it }
            // 출력 뒤에 온 다른 조각의 소식은 출력과 한 메시지로 보낸다. 사용자와 AI가 번갈아 말해야만 받는 모델이 있다.
            fun build() = request.history + sent.mapIndexed { i, turn -> if (i < shortened) Pieces.shortened(turn) else turn }
                .fold(emptyList<ChatMessage>()) { done, turn ->
                    val last = done.lastOrNull()
                    if (last?.role == Role.USER && turn.role == Role.USER) done.dropLast(1) + last.copy(content = last.content + "\n\n" + turn.content) else done + turn
                }
            // 처음에 받은 글은 줄일 수 없으므로, 그것이 길면 과정을 담을 자리를 따로 준다.
            val chosen = config.settings.parallelRequest.takeIf { it > 0 }?.let { maxOf(it, request.history.sumOf(::messageTokens) + it / 2) }
            val readable = catalog.find(request.model)?.contextLength?.takeIf { it > 0 }?.let { (it * FULL).toInt() }
            val full = listOfNotNull(chosen, readable).minOrNull()
            // 과정이 길면 세고 줄이는 데 오래 걸려 화면 스레드에서 하지 않는다.
            return withContext(Dispatchers.Default) {
                var built = build()
                var size = built.sumOf(::messageTokens)
                if (full != null && size > full) while (shortened < sent.size - 1 && size > full * ROOM) {
                    // 하나 줄일 때마다 전부 다시 세지 않게 줄어든 만큼을 빼 나가고, 끝에 한 번 다시 확인한다. 마지막 결과는 그대로 둔다.
                    var left = size.toDouble()
                    while (shortened < sent.size - 1 && left > full * ROOM) {
                        val turn = sent[shortened++]
                        left -= messageTokens(turn) - messageTokens(Pieces.shortened(turn))
                    }
                    built = build()
                    size = built.sumOf(::messageTokens)
                }
                built
            }
        }
    }

    // ---- 합치기 ----

    /** 성공한 결과만으로 합친다. */
    suspend fun merge(sessionId: String, messageId: String) = timed(sessionId, messageId) { mergeResults(sessionId, messageId) }

    /** 결과를 하나로 합친다. 보낼 수 없거나 실패하면 이어 붙인 글이 그대로 남는다. */
    private suspend fun mergeResults(sessionId: String, messageId: String) {
        val work = work(sessionId, messageId) ?: return
        val question = asked(sessionId, messageId).lastOrNull() ?: return
        // 도는 동안 더한 지시도 요청의 일부다. 이미 가린 글이다.
        val asked = question.content + if (work.hints.isEmpty()) "" else work.hints.joinToString("\n", "\n\n[Added later by the user]\n") { "- $it" }
        val message = withContext(Dispatchers.Default) { ChatMessage(role = Role.USER, content = Pieces.mergeRequest(asked, work.pieces, work.goals, work.findings, work.fixes)) }
        // 긴 요청은 잘라서 보내므로, 자르기 전에 가린 것으로 다시 만든다.
        suspend fun masked() = withContext(Dispatchers.Default) {
            message.copy(content = Secrets.mask(Pieces.mergeRequest(Secrets.mask(asked), work.pieces, work.goals, work.findings, work.fixes)))
        }
        // Planner가 이끄는 작업은 조각끼리 주고받을 때처럼 묻지 않고 가린다.
        val safe = if (work.planned) masked() else {
            val checked = secrets.checkAll(listOf(tr("합칠 결과", "Results to merge") to message))?.single() ?: return
            if (checked == message) message else masked()
        }
        // 합친 글은 조각들을 모두 담아야 하므로 답변 길이를 결과의 합계보다 짧게 두지 않는다.
        val written = work.pieces.sumOf { it.answer.outputTokens ?: 0 }
        val settings = plain().let { if (it.maxTokens == 0 || work.planned) it else it.copy(maxTokens = maxOf(it.maxTokens, written + written / 5)) }
        val model = work.merger.ifEmpty { settings.mergeModel }
        val plan: SpendPlanner.Plan.Send = check.plan(listOf(safe), listOf(model), settings) ?: return
        val id = UUID.randomUUID().toString()
        val request = ModelCall.Request(model, PromptBuilder.withLanguage(if (work.planned) Pieces.PLANNED_MERGE_PROMPT else Pieces.MERGE_PROMPT), listOf(safe), settings, plan, Parallel.TIME_LIMIT, retries = if (work.planned) RETRIES else 0)
        fun keep(answer: ChatMessage) = chats.replaceMessage(sessionId, messageId) {
            it.copy(content = answer.content, parallel = it.parallel?.copy(merge = answer))
        }
        val first = call.run(id, request, { countRequest(sessionId, messageId) }, { late(id, it) }, ::keep)
        countTokens(sessionId, messageId, first, request)
        keep(first)
        if (work(sessionId, messageId)?.merged != true) return

        // 결과를 가리고 보냈으면 가린 글과 대조한다. 가린 값을 빠진 것으로 보고 되살리면 안 된다.
        val pieces = if (safe == message) work.pieces else withContext(Dispatchers.Default) { work.pieces.map { it.copy(answer = it.answer.copy(content = Secrets.mask(it.answer.content))) } }
        // 고친 값과 발견의 근거는 조각의 답변에 없고 출력에만 있을 수 있다.
        val checked = work.findings.joinToString("\n") { it.text + "\n" + it.quote } + "\n" + work.fixes.joinToString("\n") { it.text }
        suspend fun compare(answer: ChatMessage) = withContext(Dispatchers.Default) { MergeCheck.check(answer.content, pieces, asked, all = !work.planned, checked) }
        fun accept(answer: ChatMessage, result: MergeCheck.Result, unused: ChatMessage?) = chats.replaceMessage(sessionId, messageId) {
            // 대조하는 사이 뒤늦게 확인된 비용을 잃지 않게 적어 둔 것을 쓴다.
            fun cost(of: ChatMessage) = listOfNotNull(it.parallel?.merge, it.parallel?.repair).firstOrNull { saved -> saved.id == of.id }?.cost ?: of.cost
            val whole = answer.copy(content = Pieces.closed(answer.content) + MergeCheck.appendix(result, pieces), cost = cost(answer))
            val spare = unused?.let { other -> other.copy(content = "", reasoning = "", cost = cost(other)) }
            it.copy(content = whole.content, parallel = it.parallel?.copy(merge = whole, repair = spare, report = result.report))
        }
        val before = compare(first)
        accept(first, before, null)
        if (before.problems == 0) return
        chats.persist(sessionId)

        // 다른 점을 알려 주고 한 번만 고치게 한다. 나아지지 않으면 처음 글을 둔다.
        val fix = withContext(Dispatchers.Default) {
            val sent = Secrets.find(safe.content)
            if (Secrets.find(first.content).any { it !in sent }) null
            else ChatMessage(role = Role.USER, content = MergeCheck.fixRequest(safe.content, first.content, before))
        } ?: return
        val fixPlan = check.plan(listOf(fix), listOf(model), settings) ?: return
        val fixId = UUID.randomUUID().toString()
        val fixing = request.copy(history = listOf(fix), plan = fixPlan)
        val fixed = call.run(fixId, fixing, { countRequest(sessionId, messageId) }, { late(fixId, it) }) { received ->
            changeWork(sessionId, messageId) { it.copy(repair = received.copy(content = "", reasoning = "")) }
        }
        countTokens(sessionId, messageId, fixed, fixing)
        // 고친 곳만 짧게 답한 글을 전체 대신 쓰지 않는다.
        val whole = fixed.error == null && fixed.content.length * 2 >= first.content.length
        val after = if (whole) compare(fixed) else null
        if (after != null && after.problems < before.problems) accept(fixed, after, unused = first)
    }

    // ---- 기록 ----

    private fun work(sessionId: String, messageId: String) = chats.messages(sessionId).firstOrNull { it.id == messageId }?.parallel

    private fun changeWork(sessionId: String, messageId: String, change: (Parallel) -> Parallel) =
        chats.replaceMessage(sessionId, messageId) { it.copy(parallel = it.parallel?.let(change)) }

    private fun countRequest(sessionId: String, messageId: String) = changeWork(sessionId, messageId) { it.copy(requests = it.requests + 1) }

    /** 요금은 늘기만 하므로, 적어 둔 것과 새로 적을 것 중 큰 쪽에 뒤늦게 알아낸 것까지 들어 있다. */
    private fun fullCost(saved: ChatMessage, new: ChatMessage): Double? = listOfNotNull(saved.cost, new.cost).maxOrNull()

    private fun late(id: String, cost: Double) = chats.replaceEverywhere(id) { it.plusCost(cost) }

    /** 걸린 시간을 더하고, 중단됐더라도 끝나지 않은 조각을 정리한다. */
    private suspend fun timed(sessionId: String, messageId: String, action: suspend () -> Unit) {
        val start = System.nanoTime()
        try {
            action()
        } finally {
            takeHints(null, null)
            changeWork(sessionId, messageId) { it.copy(seconds = it.seconds + secondsSince(start)) }
            chats.replaceMessage(sessionId, messageId) { Pieces.settle(it, ChatMessage.STOPPED) }
        }
    }

    private fun secondsSince(start: Long) = (System.nanoTime() - start) / 1e9
}
