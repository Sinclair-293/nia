package com.nodus.app.state

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nodus.app.data.Attachment
import com.nodus.app.data.ChatMessage
import com.nodus.app.data.Parallel
import com.nodus.app.data.Piece
import com.nodus.app.data.SshServer
import com.nodus.app.data.Verdict
import com.nodus.app.logic.Pieces
import com.nodus.app.logic.PromptBuilder
import com.nodus.app.logic.Secrets
import com.nodus.app.logic.Splitter
import com.nodus.app.logic.TokenBudget
import com.nodus.app.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** 돈이 모자라 동시에 실행할 수를 줄일 때, 호출마다 이만큼은 답할 수 있게 한다. */
private const val ROOMY_OUTPUT = 8000

/**
 * 병렬 작업의 창구. 요청을 나눌 수 있는지 판단하고, 조각을 동시에 실행하고, 결과를 합친다.
 *
 * 하는 일은 나눠 맡긴다: 판단은 [PlanJudge], 다듬기는 [TaskRefiner], 조각 하나는 [PieceRunner]와 [ShellWorker],
 * 이어서 계획하는 작업은 [PlannedRun], 합치기는 [ResultMerger]. 진행 상황은 모두 [WorkRecord]로 대화에 적는다.
 */
class ParallelWork(private val tools: ParallelTools) {
    private val refiner = TaskRefiner(tools)
    private val judge = PlanJudge(tools, refiner)
    private val runner = PieceRunner(tools)
    private val merger = ResultMerger(tools)

    /** 연결이 끊겨 다시 연결하고 있는지 */
    val reconnecting: Boolean get() = tools.call.reconnecting > 0

    private fun record(sessionId: String, messageId: String) = WorkRecord(tools.chats, tools.config, sessionId, messageId)

    // ---- 판단 ----

    /** [PlanJudge.judgeRequest] */
    suspend fun judgeRequest(messages: List<ChatMessage>, server: SshServer?, planned: Boolean): ModelCall.Request? = judge.judgeRequest(messages, server, planned)

    /** [PlanJudge.judge] */
    suspend fun judge(messages: List<ChatMessage>, request: ModelCall.Request, planned: Boolean, server: SshServer?): Pair<Splitter.Verdict, Parallel> =
        judge.judge(messages, request, planned, server)

    // ---- 한 번만 나눈 작업 ----

    /** 검사를 마쳐 보내기만 하면 되는 조각들 */
    class Ready(val requests: List<ModelCall.Request>, val pieces: List<Piece>, val copies: List<Attachment>)

    /**
     * 조각마다 보낼 요청을 만들고 비밀 검사와 비용 검사를 한다. 하나라도 보낼 수 없으면 이유를 알리고 null을 돌려준다.
     * @param messages 조각이 맥락을 고른 대화
     */
    suspend fun prepare(draft: ParallelDraft, messages: List<ChatMessage>, missing: () -> Unit): Ready? {
        val built = draft.pieces.map { Pieces.message(it, messages) ?: return null.also { missing() } }
        val safe = tools.secrets.checkAll(built.mapIndexed { i, message ->
            tr("조각 ${draft.indexes[i] + 1}", "Part ${draft.indexes[i] + 1}") to message
        }) ?: return null
        // 저장되는 조각의 내용도 보낸 것과 같게 가린다.
        val pieces = draft.pieces.mapIndexed { i, piece ->
            if (safe[i] == built[i]) piece else piece.copy(title = Secrets.mask(piece.title), task = Secrets.mask(piece.task))
        }
        val copies = safe.flatMap { it.attachments } - built.flatMap { it.attachments }.toSet()
        val shell = draft.server != null
        val settings = tools.workerSettings(shell, tools = shell)
        val system = PromptBuilder.build(settings, tools.config.personalization, autoRun = shell) + "\n\n" + Pieces.RULE
        val requests = pieces.mapIndexed { i, piece ->
            val plan = tools.check.plan(listOf(safe[i]), listOf(piece.model), settings, share = draft.calls)
            if (plan == null) {
                tools.composer.deleteUnused(copies)
                return null
            }
            ModelCall.Request(piece.model, system, listOf(safe[i]), settings, plan, Parallel.TIME_LIMIT, draft.calls, retries = if (shell) RETRIES else 0, web = shell && tools.webOn)
        }
        return Ready(requests, pieces, copies)
    }

    /**
     * 조각들을 동시에 실행한다. 모두 성공하면 합치고, 실패한 것이 있거나 합치지 않기로 했으면 결과를 이어 붙여 둔다.
     * @param shell 조각이 명령을 스스로 실행할 길. 없으면 답변만 받는다.
     */
    suspend fun run(sessionId: String, messageId: String, indexes: List<Int>, ready: Ready, shell: WorkerShell?) = timed(sessionId, messageId) { record ->
        try {
            val gate = Semaphore(record.read()?.limit ?: 1)
            coroutineScope {
                // Main.immediate면 중단할 때 먼저 취소된 조각이 그 자리에서 끝나며 차례를 넘겨, 아직 취소되지 않은 다음 조각이 요청을 보낸다.
                // Main은 이어 실행하는 일을 뒤로 미루므로 그 전에 모든 조각이 취소된다.
                indexes.forEachIndexed { i, index ->
                    launch(Dispatchers.Main) {
                        gate.withPermit {
                            if (record.tight(ready.requests[i].history.sumOf(::messageTokens))) {
                                record.cap()
                                record.refuse(index, TokenBudget.stopped())
                            } else runner.run(record, index, ready.requests[i], shell)
                        }
                    }
                }
            }
        } finally {
            tools.composer.deleteUnused(ready.copies)
        }
        if (!tools.config.settings.parallelJoin && record.read()?.pieces?.all { it.ok } == true) merger.merge(record)
    }

    // ---- Planner가 이끄는 작업 ----

    /**
     * 처음 맡길 일들을 보낼 수 있는지 미리 보고, 동시에 실행할 수를 정한다. 동시에 도는 호출들이 남은 돈을 나눠 쓰므로,
     * 수를 정하지 않은 작업이면 답변이 너무 짧아지지 않는 만큼만 동시에 돌린다.
     * @return 보낼 수 없으면 이유를 알리고 null을 돌려준다.
     */
    fun workers(draft: ParallelDraft, messages: List<ChatMessage>): Int? {
        val settings = tools.workerSettings(draft.server != null, tools = true)
        val request = messages.takeLast(1).map { it.copy(attachments = emptyList()) } // 첨부는 받는 조각이 시작할 때 본다.
        val models = draft.pieces.map { it.model }.ifEmpty { listOf(settings.pieceModel) }.distinct()
        val output = if (settings.maxTokens > 0) minOf(settings.maxTokens, ROOMY_OUTPUT) else ROOMY_OUTPUT
        val limit = if (!settings.unlimited) settings.workers
        else listOf(settings.workers, 24, 16, 12, 8, 6, 4, 3).firstOrNull { n -> models.all { tools.check.fits(request, it, settings, n + 1, output) } } ?: 2
        return limit.takeIf { models.all { tools.check.plan(request, listOf(it), settings, limit + 1) != null } }
    }

    /** 결과를 보며 일을 더해 가다가, 더 할 일이 없으면 합친다. */
    suspend fun runPlanned(sessionId: String, messageId: String, shell: WorkerShell?) = timed(sessionId, messageId) { record ->
        val run = PlannedRun(tools, refiner, runner, record, shell)
        running = run
        hintable = messageId
        run.run()
        stopHints()
        run.finish()
        if (record.read()?.pieces?.any { it.ok } == true) merger.merge(record)
    }

    /** 지금 지시를 더할 수 있는 작업 */
    private var running: PlannedRun? = null

    /** 지금 지시를 더할 수 있는 답변의 ID */
    var hintable by mutableStateOf<String?>(null)
        private set

    private fun stopHints() {
        hintable = null
        running = null
    }

    /**
     * 도는 작업에 사용자의 지시를 더한다. Planner는 다음 계획 때, 명령을 실행하는 조각은 다음 출력과 함께 받는다.
     * 여러 AI에게 가므로 비밀로 보이는 값은 가린다.
     * @return 더했는지. 이미 합치고 있거나 끝났으면 false다.
     */
    fun addHint(sessionId: String, messageId: String, text: String): Boolean {
        val run = running ?: return false
        val record = record(sessionId, messageId)
        val now = record.read()?.takeIf { it.planned && it.hints.size < Parallel.MAX_HINTS } ?: return false
        val hint = Secrets.mask(text).replace(Regex("\\s+"), " ").trim().take(Parallel.MAX_HINT).ifEmpty { return false }
        record.change { it.copy(hints = now.hints + hint) }
        record.persist()
        run.onHint()
        return true
    }

    // ---- 합치기 ----

    /** 성공한 결과만으로 합친다. */
    suspend fun merge(sessionId: String, messageId: String) = timed(sessionId, messageId) { merger.merge(it) }

    /** 걸린 시간을 더하고, 중단됐더라도 끝나지 않은 조각을 정리한다. */
    private suspend fun timed(sessionId: String, messageId: String, action: suspend (WorkRecord) -> Unit) {
        val record = record(sessionId, messageId)
        val start = System.nanoTime()
        try {
            action(record)
        } finally {
            stopHints()
            record.change { it.copy(seconds = it.seconds + secondsSince(start)) }
            record.changeMessage { Pieces.settle(it, ChatMessage.STOPPED) }
        }
    }
}
