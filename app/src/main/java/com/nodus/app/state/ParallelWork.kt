package com.nodus.app.state

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nodus.app.data.AppSettings
import com.nodus.app.data.Attachment
import com.nodus.app.data.AttachmentStore
import com.nodus.app.data.ChatMessage
import com.nodus.app.data.Parallel
import com.nodus.app.data.Piece
import com.nodus.app.data.Role
import com.nodus.app.data.SshServer
import com.nodus.app.logic.MergeCheck
import com.nodus.app.logic.Pieces
import com.nodus.app.logic.PromptBuilder
import com.nodus.app.logic.Secrets
import com.nodus.app.logic.Splitter
import com.nodus.app.logic.SpendPlanner
import com.nodus.app.logic.Ssh
import com.nodus.app.tr
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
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

/** 실행할 수 없는 명령이 이만큼 이어지면 그 조각을 그만둔다. */
private const val MAX_FAILURES = 3

/** 보낼 내용이 모델이 읽을 수 있는 길이의 [FULL]을 넘으면, 오래된 실행 결과를 줄여 [ROOM] 아래로 만든다. */
private const val FULL = 0.7
private const val ROOM = 0.4

/**
 * 실행하기 전에 사용자에게 보여 주는 계획. 확인하기 전에는 조각을 하나도 보내지 않는다.
 * @property question 아직 보내지 않은 질문. 실패한 조각을 다시 실행하는 것이면 null이다.
 * @property messageId 다시 실행할 답변의 ID
 * @property indexes 실행할 조각이 그 답변에서 몇 번째인지(0부터)
 * @property typed 판단하기 전에 입력창에 있던 글과 첨부
 * @param merger 결과를 합칠 모델
 * @property judged 판단에 든 비용과 시간
 * @property server 조각이 명령을 스스로 실행할 서버. 자동 실행이 꺼져 있으면 null이다.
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
    merger: String,
) {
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
) {
    // ---- 판단 ----

    /** 판단만 하는 호출에는 웹 검색과 SSH, 답변 형식을 넣지 않는다. */
    private fun judgeSettings() = plain().copy(temperature = 0.0, strictMode = false, maxTokens = JUDGE_TOKENS)

    private fun plain() = config.settings.copy(webSearch = "OFF", sshEnabled = false)

    /**
     * 판단할 요청. 보낼 수 없으면 이유를 알리고 null을 돌려준다.
     * @param shell 조각이 명령을 스스로 실행하는지
     */
    suspend fun judgeRequest(messages: List<ChatMessage>, shell: Boolean): ModelCall.Request? {
        val settings = judgeSettings()
        val message = ChatMessage(role = Role.USER, content = withContext(Dispatchers.IO) { Splitter.transcript(messages, files::read) })
        val plan = check.plan(listOf(message), listOf(settings.judgeModel), settings) ?: return null
        val prompt = if (shell) Splitter.PROMPT + "\n\n" + Splitter.SHELL_NOTE else Splitter.PROMPT
        return ModelCall.Request(settings.judgeModel, PromptBuilder.withLanguage(prompt), listOf(message), settings, plan, JUDGE_SECONDS)
    }

    /** @return 판단과 그 호출의 기록. 응답을 받지 못했으면 나누지 않는 것으로 본다. */
    suspend fun judge(messages: List<ChatMessage>, request: ModelCall.Request): Pair<Splitter.Verdict, Parallel> {
        var requests = 0
        val start = System.nanoTime()
        val answer = call.run(UUID.randomUUID().toString(), request, onSend = { requests++ }, onLate = {})
        val record = Parallel(judge = answer.copy(content = "", reasoning = ""), requests = requests, seconds = secondsSince(start))
        val error = answer.error
        val verdict = if (error != null) Splitter.Verdict.Single(tr("판단하지 못했습니다. $error", "The decision failed. $error"))
        else withContext(Dispatchers.Default) { Splitter.parse(answer.content, messages) }
        return verdict to record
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
        val settings = config.settings.copy(sshEnabled = draft.server != null)
        val system = PromptBuilder.build(settings, config.personalization) + "\n\n" + Pieces.RULE
        val requests = pieces.mapIndexed { i, piece ->
            val plan = check.plan(listOf(safe[i]), listOf(piece.model), settings, share = draft.calls)
            if (plan == null) {
                composer.deleteUnused(copies)
                return null
            }
            ModelCall.Request(piece.model, system, listOf(safe[i]), settings, plan, Parallel.TIME_LIMIT, draft.calls)
        }
        return Ready(requests, pieces, copies)
    }

    /**
     * 조각들을 동시에 실행한다. 모두 성공하면 합치고, 실패한 것이 있으면 결과를 이어 붙여 둔다.
     * @param shell 조각이 명령을 스스로 실행할 길. 없으면 답변만 받는다.
     */
    suspend fun run(sessionId: String, messageId: String, indexes: List<Int>, ready: Ready, shell: WorkerShell?) = timed(sessionId, messageId) {
        try {
            val gate = Semaphore(work(sessionId, messageId)?.limit ?: 1)
            coroutineScope {
                // Main.immediate면 중단할 때 먼저 취소된 조각이 그 자리에서 끝나며 차례를 넘겨, 아직 취소되지 않은 다음 조각이 요청을 보낸다.
                // Main은 이어 실행하는 일을 뒤로 미루므로 그 전에 모든 조각이 취소된다.
                indexes.forEachIndexed { i, index ->
                    launch(Dispatchers.Main) { gate.withPermit { runPiece(sessionId, messageId, index, ready.requests[i], shell) } }
                }
            }
        } finally {
            composer.deleteUnused(ready.copies)
        }
        if (work(sessionId, messageId)?.pieces?.all { it.ok } == true) mergeResults(sessionId, messageId)
    }

    private suspend fun runPiece(sessionId: String, messageId: String, index: Int, request: ModelCall.Request, shell: WorkerShell?) {
        val start = System.nanoTime()
        fun change(edit: (Piece) -> Piece) = changeWork(sessionId, messageId) { work ->
            work.copy(pieces = work.pieces.mapIndexed { i, piece -> if (i == index) edit(piece).copy(seconds = secondsSince(start)) else piece })
        }
        suspend fun ask(request: ModelCall.Request): ChatMessage {
            val id = UUID.randomUUID().toString()
            return call.run(id, request, { countRequest(sessionId, messageId) }, { late(id, it) }) { received -> change { it.copy(answer = received) } }
        }
        change { it.copy(started = true) }
        val answer = if (shell == null) ask(request) else {
            val worker = Worker(request, index, messageId, shell, ::ask, ::change)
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

    /** 한 번에 한 조각의 출력만 검사하고 묻는다. 창이 겹치면 나중 것은 묻지도 못하고 취소된다. */
    private val checking = Mutex()

    /**
     * 명령을 스스로 실행하며 조각 하나를 끝내는 AI. 명령을 요청하지 않는 답변이 나올 때까지 횟수 제한 없이 되풀이한다.
     * @param ask 모델에 보내고 답변을 받는다. 화면에 적는 일까지 한다.
     * @param change 대화에 적힌 조각을 바꾼다.
     */
    private inner class Worker(
        private val request: ModelCall.Request,
        private val index: Int,
        private val messageId: String,
        private val shell: WorkerShell,
        private val ask: suspend (ModelCall.Request) -> ChatMessage,
        private val change: ((Piece) -> Piece) -> Unit,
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
            // 폴더 이름은 다시 실행해도 같고, 다른 병렬 작업의 폴더와는 겹치지 않는다.
            val system = request.system + "\n\n" + Pieces.shellRule("part${index + 1}-${messageId.take(4)}")
            var failures = 0
            while (true) {
                val history = history()
                val plan = check.plan(history, listOf(request.model), request.settings, request.share)
                    ?: return stopped(tr("잔액이나 사용 한도 때문에 다음 요청을 보내지 못했습니다.", "The next request could not be sent because of your balance or usage limit."))
                val answer = ask(request.copy(system = system, history = history, plan = plan, cacheSession = "$messageId-$index"))
                if (answer.error != null || !Ssh.asks(answer.content)) return answer
                val command = Ssh.requested(answer.content)
                val output = ChatMessage(role = Role.NOTICE, content = if (command == null) Pieces.notRun() else Ssh.started(command))
                turns = turns + answer + output
                change { it.copy(turns = it.turns + answer + output, answer = blank()) }
                val finished = try {
                    command != null && shell.run(command) { shown -> replace(output.copy(content = shown)) }
                } catch (e: IOException) {
                    // 시작도 못 했으면 과정에서 빼서, 다시 실행할 때 명령부터 다시 받는다. 실행했으면 출력을 보내지 않고 남겨 둔다.
                    if (turns.last().content != output.content) return stopped(e.message.orEmpty())
                    change { it.copy(turns = it.turns.dropLast(2)) }
                    return answer.copy(error = e.message)
                } finally {
                    onStep()
                }
                failures = if (finished) 0 else failures + 1
                if (failures >= MAX_FAILURES) return stopped(tr("명령을 ${MAX_FAILURES}번 이어서 실행하지 못했습니다.", "$MAX_FAILURES commands in a row could not be run."))
                if (!checkOutputs(turns.takeLast(1))) return stopped(unsent())
            }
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

        /** 보낼 대화. 모델이 읽을 수 있는 길이에 가까워지면 오래된 실행 결과부터 줄인다. */
        private fun history(): List<ChatMessage> {
            val sent = turns.map { if (it.role == Role.NOTICE) it.copy(role = Role.USER) else it }
            fun build() = request.history + sent.mapIndexed { i, turn -> if (i < shortened && turn.role == Role.USER) Pieces.shortened(turn) else turn }
            val limit = catalog.find(request.model)?.contextLength?.takeIf { it > 0 } ?: return build()
            if (build().sumOf(::messageTokens) <= limit * FULL) return build()
            // 한 번에 넉넉히 줄여, 매번 앞부분이 바뀌어 캐시를 못 쓰는 일을 막는다. 마지막 결과는 그대로 둔다.
            while (shortened < sent.size - 1 && build().sumOf(::messageTokens) > limit * ROOM) shortened++
            return build()
        }
    }

    // ---- 합치기 ----

    /** 성공한 결과만으로 합친다. */
    suspend fun merge(sessionId: String, messageId: String) = timed(sessionId, messageId) { mergeResults(sessionId, messageId) }

    /** 결과를 하나로 합친다. 보낼 수 없거나 실패하면 이어 붙인 글이 그대로 남는다. */
    private suspend fun mergeResults(sessionId: String, messageId: String) {
        val messages = chats.messages(sessionId)
        val work = work(sessionId, messageId) ?: return
        val question = messages.take(messages.indexOfFirst { it.id == messageId }).lastOrNull { it.role == Role.USER } ?: return
        val message = ChatMessage(role = Role.USER, content = Pieces.mergeRequest(question.content, work.pieces))
        val safe = secrets.checkAll(listOf(tr("합칠 결과", "Results to merge") to message))?.single() ?: return
        // 합친 글은 조각들을 모두 담아야 하므로 답변 길이를 결과의 합계보다 짧게 두지 않는다.
        val written = work.pieces.sumOf { it.answer.outputTokens ?: 0 }
        val settings = plain().let { if (it.maxTokens == 0) it else it.copy(maxTokens = maxOf(it.maxTokens, written + written / 5)) }
        val model = work.merger.ifEmpty { settings.mergeModel }
        val plan: SpendPlanner.Plan.Send = check.plan(listOf(safe), listOf(model), settings) ?: return
        val id = UUID.randomUUID().toString()
        val request = ModelCall.Request(model, PromptBuilder.withLanguage(Pieces.MERGE_PROMPT), listOf(safe), settings, plan, Parallel.TIME_LIMIT)
        fun keep(answer: ChatMessage) = chats.replaceMessage(sessionId, messageId) {
            it.copy(content = answer.content, parallel = it.parallel?.copy(merge = answer))
        }
        val first = call.run(id, request, { countRequest(sessionId, messageId) }, { late(id, it) }, ::keep)
        keep(first)
        if (work(sessionId, messageId)?.merged != true) return

        // 결과를 가리고 보냈으면 가린 글과 대조한다. 가린 값을 빠진 것으로 보고 되살리면 안 된다.
        val pieces = if (safe == message) work.pieces else work.pieces.map { it.copy(answer = it.answer.copy(content = Secrets.mask(it.answer.content))) }
        suspend fun compare(answer: ChatMessage) = withContext(Dispatchers.Default) { MergeCheck.check(answer.content, pieces, question.content) }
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
        val fix = ChatMessage(role = Role.USER, content = MergeCheck.fixRequest(safe.content, first.content, before))
        if (Secrets.find(first.content).any { it !in Secrets.find(safe.content) }) return
        val fixPlan = check.plan(listOf(fix), listOf(model), settings) ?: return
        val fixId = UUID.randomUUID().toString()
        val fixed = call.run(fixId, request.copy(history = listOf(fix), plan = fixPlan), { countRequest(sessionId, messageId) }, { late(fixId, it) }) { received ->
            changeWork(sessionId, messageId) { it.copy(repair = received.copy(content = "", reasoning = "")) }
        }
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

    private fun late(id: String, cost: Double) = chats.replaceEverywhere(id) { it.plusCost(cost) }

    /** 걸린 시간을 더하고, 중단됐더라도 끝나지 않은 조각을 정리한다. */
    private suspend fun timed(sessionId: String, messageId: String, action: suspend () -> Unit) {
        val start = System.nanoTime()
        try {
            action()
        } finally {
            changeWork(sessionId, messageId) { it.copy(seconds = it.seconds + secondsSince(start)) }
            chats.replaceMessage(sessionId, messageId) { Pieces.settle(it, ChatMessage.STOPPED) }
        }
    }

    private fun secondsSince(start: Long) = (System.nanoTime() - start) / 1e9
}
