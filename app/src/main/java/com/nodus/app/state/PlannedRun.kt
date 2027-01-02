package com.nodus.app.state

import com.nodus.app.data.ChatMessage
import com.nodus.app.data.Parallel
import com.nodus.app.data.Piece
import com.nodus.app.data.Role
import com.nodus.app.data.Verdict
import com.nodus.app.logic.Evidence
import com.nodus.app.logic.Planner
import com.nodus.app.logic.PromptBuilder
import com.nodus.app.logic.Refiner
import com.nodus.app.logic.Secrets
import com.nodus.app.logic.TokenBudget
import com.nodus.app.tr
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** 다시 계획하기 전에 기다리는 시간. 그사이 끝난 조각의 결과까지 한 번에 보낸다. */
private const val GATHER_MS = 2000L

/** 새 사실만으로 다시 계획할 때 앞의 계획과 두는 간격. 더할 일이 없었으면 두 배씩 늘려, 바뀐 것이 없는데 자꾸 부르지 않게 한다. */
private const val FACT_GAP_MS = 20_000L
private const val MAX_FACT_GAP_MS = 160_000L

/** 다음 계획을 이만큼 이어서 받지 못하면 새 일을 더하지 않고, 있는 일만 끝낸다. */
private const val MAX_MISSES = 2

/**
 * Planner가 이끄는 작업 한 번. 조각을 실행하면서, 결과가 나와 자리가 비면 Planner에게 다음 일을 받아 이어 간다.
 *
 * [run]의 반복은 이렇게 돈다: 시작할 수 있는 조각을 시작하고 → 필요하면 다음 계획을 부탁하고 → 무엇이든 바뀔 때까지 기다린다.
 * 조각과 계획은 따로 도는 코루틴이고, 끝나면 아래의 값을 바꾼 뒤 [wake]로 반복을 깨운다.
 * 이 클래스의 코루틴은 모두 Main에서만 돌아 값을 동시에 바꾸지 않는다. immediate를 쓰지 않는 이유는 [ParallelWork.run]에 있다.
 */
class PlannedRun(
    private val tools: ParallelTools,
    private val refiner: TaskRefiner,
    private val runner: PieceRunner,
    private val record: WorkRecord,
    private val shell: WorkerShell?,
) {
    private val knowledge = shell?.let { ServerKnowledge(tools.config, tools.maps, record, it) }
    private val limit = record.read()?.limit ?: 1

    /** 도는 조각들과 다음 계획이 남은 돈을 나눠 쓴다. */
    private val share = limit + 1

    /** 지금 도는 조각의 자리들 */
    private val running = mutableSetOf<Int>()
    private val changed = Channel<Unit>(Channel.CONFLATED)

    /** 새 결과가 있어 다시 계획해야 하는지. 이어서 하는데 실행할 조각이 없으면 계획부터 받는다. */
    private var news = record.read()?.pieces.orEmpty().all { it.done }

    /** 도는 조각이 새로 알린 사실이 있는지. 결과가 나왔을 때와 달리 간격을 두고 계획한다. */
    private var facts = false
    private var gap = FACT_GAP_MS
    private var timer: Job? = null

    private var planning = false

    /** Planner가 더 할 일이 없다고 했거나 계획을 받을 수 없는지 */
    private var ended = false
    private var misses = 0

    /** 계획을 묻는 사이에 새 지시가 왔는지 */
    private var hinted = false

    /** 계획을 묻는 사이에 틀린 것으로 드러난 발견이 있는지 */
    private var refuted = false

    /** 토큰 한도 때문에 할 일을 두고 기다리는지 */
    private var held = false

    /** 사용자가 명령 실행을 막았으면 새로 시작하지 않는다. */
    private val open: Boolean get() = shell?.closed == null

    private fun wake() {
        changed.trySend(Unit)
    }

    /** 사용자가 지시를 더했을 때 부른다. */
    fun onHint() {
        news = true
        hinted = true
        ended = false
        wake()
    }

    /** 더 할 일이 없을 때까지 돈다. 이미 시작한 조각은 사용자가 중단하지 않는 한 끝까지 둔다. */
    suspend fun run() = coroutineScope {
        while (true) {
            // 계획하는 사이에 조각을 더하면 Planner가 센 번호와 어긋난다.
            if (shell != null && open && !planning && tools.config.settings.parallelRetest) addRetests()
            val pieces = record.read()?.pieces ?: break
            held = false
            if (open) startReady(pieces)
            if (facts && !news && !planning && !ended && timer == null) timer = launch(Dispatchers.Main) {
                delay(gap)
                timer = null
                news = news || facts
                wake()
            }
            // 빈자리가 없으면 계획해도 바로 시작할 수 없으므로, 그동안 나온 결과를 모아 한 번에 묻는다.
            if (open && news && !planning && !ended && running.size < limit) startPlanning()
            if (running.isEmpty() && !planning) break
            changed.receive()
        }
        timer?.cancel()
        if (held) record.cap()
    }

    /** 앞 일이 끝난 조각들을 빈자리만큼 시작한다. */
    private fun CoroutineScope.startReady(pieces: List<Piece>) {
        val ready = pieces.indices.filter { i -> !pieces[i].done && i !in running && pieces[i].after.all { pieces[it].ok } }
        for (index in ready.take(limit - running.size)) {
            if (record.tight(0, running + index)) {
                held = true // 도는 조각이 생각보다 적게 쓰고 끝나면 다시 본다.
                continue
            }
            running += index
            launch(Dispatchers.Main) {
                runPiece(index)
                running -= index
                news = true
                val now = record.read()
                // 이룬 줄 알고 끝냈어도 재검증에서 근거가 틀렸으면 다시 계획해 가짜 성공을 막는다.
                if (now?.pieces?.get(index)?.retest?.any { now.findings.getOrNull(it)?.verdict == Verdict.REFUTED } == true) {
                    refuted = true
                    ended = false
                }
                wake()
            }
        }
    }

    private fun CoroutineScope.startPlanning() {
        val tokens = record.read()?.plans?.lastOrNull { it.promptTokens != null }?.promptTokens ?: PLAN_TOKENS
        if (record.tight(tokens, running)) {
            held = true
            return
        }
        planning = true
        timer?.cancel()
        timer = null
        launch(Dispatchers.Main) {
            if (running.isNotEmpty()) delay(GATHER_MS)
            news = false
            facts = false
            hinted = false
            refuted = false
            afterPlan(planNext())
            planning = false
            wake()
        }
    }

    private fun afterPlan(next: Next) {
        if (next == Next.ADDED || next == Next.NOTHING || next == Next.RETURNED) misses = 0
        when (next) {
            Next.ADDED -> gap = FACT_GAP_MS
            Next.NOTHING -> gap = (gap * 2).coerceAtMost(MAX_FACT_GAP_MS)
            Next.RETURNED -> news = true
            Next.END -> ended = !hinted && !refuted
            Next.STOPPED -> ended = true
            Next.MISSED -> if (++misses < MAX_MISSES) news = true else ended = true
        }
    }

    private fun onFact() {
        facts = true
        wake()
    }

    /** 끝낸 뒤에 부른다. 지도에 마지막으로 적고, 시작하지 못한 조각에 이유를 적는다. */
    suspend fun finish() {
        knowledge?.remember() // 속한 자산이 나중에 알려진 것까지 잇는다.
        // 앞 일이 실패했거나, 토큰 한도에 닿았거나, 명령을 실행할 수 없게 되어 시작하지 못한 조각
        val reason = shell?.closed ?: if (record.read()?.capped == true) TokenBudget.stopped() else tr("앞 일이 끝나지 않아 시작하지 않았습니다.", "Not started because an earlier task did not finish.")
        record.change { work ->
            work.copy(pieces = work.pieces.map {
                if (it.done) it else it.copy(done = true, answer = it.answer.copy(error = reason))
            })
        }
    }

    /** 조각 하나가 받을 글을 지금까지의 결과로 만들어 실행한다. 다른 Worker의 결과에 든 비밀은 묻지 않고 가린다. */
    private suspend fun runPiece(index: Int) {
        fun fail(reason: String) = record.refuse(index, reason)
        val now = record.read() ?: return
        val piece = now.pieces[index]
        val messages = record.asked()
        val message = withContext(Dispatchers.Default) { Planner.message(piece, index, now, messages)?.let { it.copy(content = Secrets.mask(it.content)) } }
            ?: return fail(tr("조각에 필요한 메시지나 파일이 대화에 없습니다.", "A message or file that a part needs is no longer in this chat."))
        val safe = tools.checking.withLock { tools.secrets.checkAll(listOf(tr("조각 ${index + 1}", "Part ${index + 1}") to message)) }?.single()
            ?: return fail(tr("비밀로 보이는 값이 있어 보내지 않았습니다.", "Not sent because it seems to contain secrets."))
        try {
            val settings = tools.workerSettings(shell != null, tools = true)
            val plan = tools.check.plan(listOf(safe), listOf(piece.model), settings, share)
                ?: return fail(tr("잔액이나 사용 한도 또는 모델의 문제로 보내지 못했습니다.", "Could not be sent because of your balance, usage limit, or the model."))
            val system = PromptBuilder.build(settings, tools.config.personalization, autoRun = shell != null) + "\n\n" + Planner.RULE
            // 재검증은 명령의 출력만 보고 판단한다.
            val web = tools.webOn && piece.retest.isEmpty()
            val request = ModelCall.Request(piece.model, system, listOf(safe), settings, plan, Parallel.TIME_LIMIT, share, retries = RETRIES, web = web)
            runner.run(record, index, request, shell, PieceBoard(record, index, now, knowledge, ::onFact))
        } finally {
            tools.composer.deleteUnused(safe.attachments - message.attachments.toSet())
        }
    }

    /** 끝난 조각들이 찾은 것을 다시 확인할 조각을 더한다. 고른 모델이 여럿이면 찾은 것과 다른 모델에 맡긴다. */
    private fun addRetests() {
        val now = record.read() ?: return
        val room = Parallel.MAX_PIECES - now.pieces.size
        val added = Evidence.waiting(now).take(room.coerceAtLeast(0)).map { ids ->
            val finder = now.findings[ids.first()].piece
            val model = now.pieces[finder].model
            Evidence.retest(now, ids, tr("조각 ${finder + 1}의 발견 재검증", "Re-check of part ${finder + 1}"), tools.alternatives(model).firstOrNull() ?: model)
        }
        if (added.isNotEmpty()) record.change { it.copy(pieces = it.pieces + added) }
    }

    /** 다시 계획한 뒤에 할 일. [RETURNED]는 새 일을 Refiner가 모두 돌려보낸 경우, [MISSED]는 답을 받지 못했거나 읽을 수 없는 경우, [STOPPED]는 보낼 수 없는 경우다. */
    private enum class Next { ADDED, NOTHING, RETURNED, END, MISSED, STOPPED }

    /** 지금까지의 결과를 보내 다음 일을 받고, 대화에 적는다. */
    private suspend fun planNext(): Next {
        val now = record.read() ?: return Next.STOPPED
        val messages = record.asked()
        val started = running.toSet()
        val said = knowledge?.reports.orEmpty()
        val assets = knowledge?.known(now).orEmpty()
        val message = ChatMessage(role = Role.USER, content = withContext(Dispatchers.Default) { Secrets.mask(Planner.report(messages, now, started, assets, Evidence.clashes(said))) })
        val settings = tools.judgeSettings(careful = true)
        val model = settings.judgeModel
        val plan = tools.check.plan(listOf(message), listOf(model), settings) ?: return Next.STOPPED
        val prompt = (if (shell != null) Planner.STEP_PROMPT + "\n\n" + Planner.SHELL_NOTE else Planner.STEP_PROMPT) + tools.webNote() + tools.refineNote()
        val request = ModelCall.Request(model, PromptBuilder.withLanguage(prompt), listOf(message), settings, plan, JUDGE_SECONDS, retries = RETRIES)
        val id = UUID.randomUUID().toString()
        fun note(call: ChatMessage, reason: String = "") = record.change { work ->
            work.copy(plans = work.plans.map { if (it.id == id) call.copy(content = reason, reasoning = "", cost = fullCost(it, call)) else it })
        }
        record.change { it.copy(planning = true, plans = it.plans + ChatMessage(id = id, role = Role.ASSISTANT, model = model)) }
        try {
            val answer = tools.call.run(id, request, { record.countRequest() }, { record.late(id, it) }) { note(it) }
            record.countTokens(answer, request)
            if (answer.error != null) return Next.MISSED
            val latest = record.read() ?: return Next.STOPPED
            val step = withContext(Dispatchers.Default) { Planner.step(answer.content, latest, running.toSet(), messages, assets) }
            if (step == null) {
                note(answer.copy(error = tr("계획을 읽을 수 없습니다.", "The plan could not be read.")))
                return Next.MISSED
            }
            note(answer, step.reason)
            record.change { work ->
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
            if (step.fixes.isNotEmpty()) knowledge?.correct(step.fixes)
            if (step.done) return Next.END
            if (step.added.isEmpty()) return Next.NOTHING
            val refined = refineNext(messages, step.added, mayReturn = now.returned.isEmpty())
            record.change { work ->
                work.copy(returned = refined.returned, pieces = work.pieces + refined.pieces.mapIndexed { i, piece -> piece.copy(model = tools.config.settings.pieceModel(work.pieces.size + i)) })
            }
            return if (refined.pieces.isEmpty()) Next.RETURNED else Next.ADDED
        } finally {
            record.change { it.copy(planning = false, refining = false) }
            record.persist()
        }
    }

    /** 도는 작업에 더할 일을 다듬는다. 꺼 두었거나 토큰 한도에 가까우면 Planner가 적은 그대로 돌려준다. */
    private suspend fun refineNext(messages: List<ChatMessage>, tasks: List<Piece>, mayReturn: Boolean): Refiner.Result {
        val now = record.read()
        if (now == null || !tools.config.settings.parallelRefine || record.tight(PLAN_TOKENS, running)) return Refiner.Result(tasks)
        val id = UUID.randomUUID().toString()
        fun note(call: ChatMessage) = record.change { work ->
            work.copy(refines = work.refines.map { if (it.id == id) call.copy(id = id, reasoning = "", cost = fullCost(it, call)) else it })
        }
        record.change { it.copy(refining = true, refines = it.refines + ChatMessage(id = id, role = Role.ASSISTANT, model = tools.config.settings.refineModel)) }
        val (result, call) = refiner.refine(messages, now, tasks, knowledge?.known(now).orEmpty(), shell != null, mayReturn, RETRIES) { request ->
            tools.call.run(id, request, { record.countRequest() }, { record.late(id, it) }) { note(it.copy(content = "")) }.also { record.countTokens(it, request) }
        }
        note(call)
        return result
    }
}
