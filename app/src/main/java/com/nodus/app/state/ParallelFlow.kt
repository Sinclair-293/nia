package com.nodus.app.state

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nodus.app.Alert
import com.nodus.app.AlertAction
import com.nodus.app.data.Attachment
import com.nodus.app.data.ChatMessage
import com.nodus.app.data.Parallel
import com.nodus.app.data.Piece
import com.nodus.app.data.Role
import com.nodus.app.logic.Splitter
import com.nodus.app.tr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/**
 * 병렬 버튼을 누른 뒤의 흐름: 나눌 수 있는지 묻고, 계획을 보여 주고, 확인받으면 실행한다. 실행 자체는 [ParallelWork]가 한다.
 */
class ParallelFlow(
    private val scope: CoroutineScope,
    private val screen: ScreenState,
    private val work: ActiveWork,
    private val config: SettingsState,
    private val models: ModelCatalog,
    private val chats: Conversations,
    private val composer: ComposerState,
    private val secrets: SecretGuard,
    private val check: SendCheck,
    private val spending: Spending,
    private val ssh: SshState,
    private val parallel: ParallelWork,
    private val sender: ChatSender,
    private val sshFlow: SshFlow,
) {
    /** 사용자의 확인을 기다리는 병렬 작업 계획 */
    var proposal by mutableStateOf<ParallelDraft?>(null)
        private set

    private val settings get() = config.settings
    private val current get() = chats.current
    private val busy get() = work.busy
    private val preparing get() = composer.preparing || secrets.checking

    /** 입력한 요청을 동시에 처리할 조각으로 나눌 수 있는지 판단받는다. 나눌 수 없으면 평소처럼 보낸다. */
    fun splitAndSend() {
        val text = composer.input.trim()
        if (!settings.parallel || text.isEmpty() || busy || preparing) return
        if (sender.isCommand(text)) return sender.send()
        val typed = composer.input to composer.pending
        secrets.check(ChatMessage(role = Role.USER, content = text, attachments = composer.pending)) { message ->
            if (message != null && !busy) judge(message, typed)
        }
    }

    private fun judge(message: ChatMessage, typed: Pair<String, List<Attachment>>) {
        val sessionId = current.id
        val messages = current.messages + message
        fun oneByOne(reason: String) {
            val notice = tr("병렬로 나누지 않고 순서대로 처리합니다 · $reason", "Handled as one request, not in parallel · $reason")
            if (sender.submit(message, notice)) sender.sent(typed.first, typed.second)
        }
        val planned = settings.parallelPlan
        // 순서를 말로 밝힌 요청은 모델에 물을 것도 없이 나누지 않는다. Planner는 순서가 있는 일도 맡긴다.
        if (!planned) Splitter.sequential(message.content)?.let {
            return oneByOne(tr("앞의 결과를 쓰는 작업으로 보입니다 (\"$it\")", "it seems to use an earlier result (\"$it\")"))
        }
        models.partProblem(settings.judgeModel)?.let {
            screen.alert = Alert(tr("판단할 모델을 쓸 수 없어 실행하지 않았습니다.\n${settings.judgeModel}: $it", "Nothing was run because the deciding model cannot be used.\n${settings.judgeModel}: $it"), AlertAction.SETTINGS)
            return
        }
        // 나누지 못하면 그대로 보내야 하므로, 보낼 수 없는 요청이면 판단에 돈을 쓰지 않는다.
        check.plan(messages, sender.routeFor(messages)) ?: return
        val server = sshFlow.workerServer
        work.judgingSince = SystemClock.elapsedRealtime()
        work.judging = true
        work.begin {
            val (verdict, record) = try {
                parallel.judge(messages, parallel.judgeRequest(messages, server, planned) ?: return@begin discardCopies(message), planned, server)
            } catch (e: CancellationException) {
                discardCopies(message)
                throw e
            } finally {
                work.judging = false
                spending.refreshBalance()
            }
            ensureActive() // 중단했다면 여기서 끝나고 보내지 않는다.
            if (current.id != sessionId) {
                screen.alert = Alert(tr("판단하는 중 다른 대화로 이동해 전송을 취소했습니다.", "Sending was canceled because you switched chats while the request was being checked."))
                discardCopies(message)
                return@begin
            }
            when (verdict) {
                is Splitter.Verdict.Single -> oneByOne(verdict.reason)
                is Splitter.Verdict.Split -> proposal = ParallelDraft(
                    sessionId, verdict.reason, verdict.pieces.mapIndexed { i, piece -> piece.copy(model = settings.pieceModel(i)) }, question = message, typed = typed, judged = record,
                    server = server?.takeIf { it.sameAs(sshFlow.workerServer) }, goals = record.goals, merger = settings.mergeModel,
                )
            }
        }
    }

    fun cancel() {
        proposal?.question?.let { discardCopies(it) }
        proposal = null
    }

    /** 보내지 않게 된 메시지에 가린 사본이 있으면 지운다. 원본은 입력창에 남아 있다. */
    private fun discardCopies(message: ChatMessage) = composer.deleteUnused(message.attachments)

    /** 나누지 않고 요청 하나로 보낸다. */
    fun runAsOne(draft: ParallelDraft) {
        val question = draft.question ?: return
        if (proposal !== draft || busy || preparing) return
        proposal = null
        if (current.id == draft.sessionId && sender.submit(question)) sender.sent(draft.typed.first, draft.typed.second)
    }

    /** 확인한 계획대로 조각들을 동시에 실행한다. 보낼 수 없는 조각이 있으면 하나도 보내지 않고 계획을 그대로 둔다. */
    fun run(draft: ParallelDraft) {
        if (proposal !== draft || busy || preparing || secrets.question != null) return
        if ((draft.pieces.map { it.model } + draft.merger).any { models.partProblem(it) != null }) return
        val sessionId = draft.sessionId
        scope.launch {
            val messages = current.messages + listOfNotNull(draft.question)
            // Planner가 이끄는 작업은 앞의 결과에 따라 보낼 글이 달라지므로 조각을 시작할 때 만들고 검사한다.
            var limit = settings.parallelLimit.coerceIn(1, Parallel.MAX)
            val ready = if (draft.planned) {
                limit = parallel.workers(draft, messages.filter { it.role == Role.USER }) ?: return@launch
                ParallelWork.Ready(emptyList(), draft.pieces.toList(), emptyList())
            } else parallel.prepare(draft, messages) {
                screen.alert = Alert(tr("조각에 필요한 메시지나 파일이 대화에 없습니다.", "A message or file that a part needs is no longer in this chat."))
            } ?: return@launch
            val open = proposal === draft && !busy && current.id == sessionId
            val messageId = if (open) place(draft, ready.pieces, limit) else null
            if (messageId == null) return@launch composer.deleteUnused(ready.copies)
            proposal = null
            shell = draft.server?.let { server ->
                WorkerShell(server, ssh, record = !current.temporary) {
                    if (!server.sameAs(sshFlow.workerServer)) false else true.takeIf { sshFlow.shellOpen }
                }
            }
            receiveParallel(sessionId) {
                if (draft.planned) parallel.runPlanned(sessionId, messageId, shell) else parallel.run(sessionId, messageId, draft.indexes, ready, shell)
            }
        }
    }

    /** 질문과 조각들을 대화에 적는다. 다시 실행하는 것이면 그 조각만 새로 시작하게 한다. */
    private fun place(draft: ParallelDraft, pieces: List<Piece>, limit: Int): String? {
        val question = draft.question
        if (question != null) {
            chats.append(draft.sessionId, question)
            sender.sent(draft.typed.first, draft.typed.second)
            val answer = ChatMessage(role = Role.ASSISTANT, parallel = draft.judged.copy(
                pieces = pieces,
                limit = limit,
                merger = draft.merger,
            ))
            chats.append(draft.sessionId, answer)
            return answer.id
        }
        val id = draft.messageId ?: return null
        val old = current.messages.lastOrNull()?.takeIf { it.id == id }?.parallel ?: return null
        chats.replaceMessage(draft.sessionId, id) { message ->
            val kept = old.unmerged()
            message.copy(parallel = kept.copy(
                pieces = old.pieces.mapIndexed { i, piece -> pieces.getOrNull(draft.indexes.indexOf(i)) ?: piece },
                limit = limit,
                merger = draft.merger,
                earlierTokens = kept.tokens,
                capped = false,
                earlierCost = kept.earlierCost + draft.indexes.sumOf { old.pieces[it].cost } - pieces.sumOf { it.cost },
            ))
        }
        return id
    }

    private fun receiveParallel(sessionId: String, action: suspend () -> Unit) {
        val notify = settings.notifyDone
        work.streamingSessionId = sessionId
        work.begin {
            try {
                action()
                if (notify && !screen.visible) {
                    val done = chats.messages(sessionId).lastOrNull()?.parallel?.let { it.merged || settings.parallelJoin && it.joined } == true
                    screen.notifyDone(failed = !done)
                }
            } finally {
                shell = null
                work.streamingSessionId = null
                chats.persist(sessionId)
                spending.refreshBalance()
            }
        }
    }

    /** 지금 병렬 작업의 조각들이 명령을 실행하는 길 */
    var shell: WorkerShell? = null
        private set

    /** 실패한 조각만 다시 실행하는 계획을 보여 준다. Planner가 이끌던 작업은 실패한 것이 없어도 다음 계획부터 이어 간다. 명령을 스스로 실행하던 조각은 실패하기 전까지의 과정에 이어서 한다. */
    fun retry(message: ChatMessage) {
        val work = message.parallel ?: return
        if (busy || preparing || current.messages.lastOrNull()?.id != message.id) return
        val failed = work.pieces.indices.filter { work.pieces[it].failed }
        if (failed.isEmpty() && !work.planned) return
        val server = sshFlow.workerServer
        val pieces = failed.map { i ->
            work.pieces[i].let { Piece(it.title, it.task, it.messages, it.files, it.model, if (server != null) it.turns else emptyList(), after = it.after, from = it.from, retest = it.retest, asked = it.asked, criteria = it.criteria) }
        }
        proposal = ParallelDraft(current.id, "", pieces, failed, messageId = message.id, server = server, goals = work.goals, merger = work.merger)
    }

    /** 이 답변의 병렬 작업이 지시를 더 받을 수 있는지. 합치기 시작하면 받지 않는다. */
    fun canHint(message: ChatMessage): Boolean = parallel.hintable == message.id

    /** 도는 병렬 작업에 지시를 더한다. 비밀로 보이는 값은 가려서 보낸다. 더했으면 true다. */
    fun addHint(message: ChatMessage, text: String): Boolean = work.streamingSessionId == current.id && parallel.addHint(current.id, message.id, text)

    /** 성공한 결과만으로 [model]이 합친다. */
    fun merge(message: ChatMessage, model: String) {
        val sessionId = current.id
        if (busy || preparing || current.messages.lastOrNull()?.id != message.id) return
        models.partProblem(model)?.let {
            screen.alert = Alert("$model: $it", AlertAction.SETTINGS)
            return
        }
        chats.replaceMessage(sessionId, message.id) { m ->
            m.copy(parallel = m.parallel?.unmerged()?.copy(merger = model))
        }
        receiveParallel(sessionId) { parallel.merge(sessionId, message.id) }
    }
}
