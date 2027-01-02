package com.nodus.app.state

import com.nodus.app.data.ChatMessage
import com.nodus.app.data.Piece
import com.nodus.app.data.Role
import com.nodus.app.data.WhitelistMode
import com.nodus.app.logic.Pieces
import com.nodus.app.logic.Planner
import com.nodus.app.logic.Ssh
import com.nodus.app.logic.Whitelist
import com.nodus.app.tr
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** 실행할 수 없는 명령이 이만큼 이어지면 그 조각을 그만둔다. */
private const val MAX_FAILURES = 3

/** 보낼 내용은 모델이 읽을 수 있는 길이의 이만큼까지 채운다. 설정한 길이가 더 짧으면 그만큼만 채운다. */
internal const val READABLE = 0.7

/** 줄일 때는 넉넉히 줄여, 매번 앞부분이 바뀌어 캐시를 못 쓰는 일을 막는다. */
private const val ROOM = 0.57

/** 같은 명령이 같은 결과를 이만큼 되풀이할 때마다 조각에게 알린다. */
private const val REPEATED = 3

/**
 * 명령을 스스로 실행하며 조각 하나를 끝내는 AI. 명령을 요청하지 않는 답변이 나올 때까지 횟수 제한 없이 되풀이한다.
 * @param ask 모델에 보내고 답변을 받는다. 화면에 적는 일까지 한다.
 * @param change 대화에 적힌 조각을 바꾼다.
 * @param tight 이만큼 드는 요청을 보내면 토큰 한도에 닿는지. 닿으면 마무리해야 한다.
 */
class ShellWorker(
    private val tools: ParallelTools,
    private val request: ModelCall.Request,
    private val index: Int,
    private val messageId: String,
    private val shell: WorkerShell,
    private val board: PieceBoard?,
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
            val share = tools.config.settings.parallelPiece
            val full = share > 0 && turns.sumOf(::ownTokens) - used + next * 2 >= share // 이번 것과 마무리할 것
            val capped = turns.isNotEmpty() && tight(next)
            val last = capped || turns.isNotEmpty() && full
            // 대화에 남기면 이어서 할 때도 명령을 실행하지 않으므로 이번 요청에만 넣는다.
            if (last) history = history.dropLast(1) + history.last().let { it.copy(content = it.content + "\n\n" + if (capped) Pieces.WRAP_UP else Pieces.WRAP_UP_PIECE) }
            val plan = tools.check.plan(history, listOf(request.model), request.settings, request.share)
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
        val safe = tools.checking.withLock { tools.secrets.checkAll(outputs.map { name to it }, saved = true) } ?: return false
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
        val chosen = tools.config.settings.parallelRequest.takeIf { it > 0 }?.let { maxOf(it, request.history.sumOf(::messageTokens) + it / 2) }
        val readable = tools.catalog.find(request.model)?.contextLength?.takeIf { it > 0 }?.let { (it * READABLE).toInt() }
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
