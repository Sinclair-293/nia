package com.nodus.app.state

import com.nodus.app.Alert
import com.nodus.app.data.Attachment
import com.nodus.app.data.ChatMessage
import com.nodus.app.data.MemoryItem
import com.nodus.app.data.Role
import com.nodus.app.logic.ErrorAnalysis
import com.nodus.app.logic.FollowUp
import com.nodus.app.logic.NcCommand
import com.nodus.app.logic.Netcat
import com.nodus.app.logic.Secrets
import com.nodus.app.logic.SpendPlanner
import com.nodus.app.logic.Ssh
import com.nodus.app.logic.find
import com.nodus.app.logic.parseMemoryCommand
import com.nodus.app.logic.runLocalCommand
import com.nodus.app.tr
import kotlinx.coroutines.ensureActive

/**
 * 입력한 글을 보내고 답변을 받는 흐름. 비밀 검사와 비용 검사를 통과해야 보낸다.
 * API에 보내지 않고 앱이 처리하는 명령(/nc, /ssh, /기억해 등)도 여기서 가려낸다.
 */
class ChatSender(
    private val screen: ScreenState,
    private val work: ActiveWork,
    private val config: SettingsState,
    private val models: ModelCatalog,
    private val chats: Conversations,
    private val composer: ComposerState,
    private val secrets: SecretGuard,
    private val check: SendCheck,
    private val generator: AnswerGenerator,
    private val compressor: PromptCompressor,
    private val spending: Spending,
    private val netcat: NetcatRunner,
    private val saveDrafts: () -> Unit,
) {
    /** 사용자가 /ssh로 명령을 입력했을 때 부른다. */
    var onCommand: (String) -> Unit = {}

    /** 답변을 오류 없이 다 받았을 때 그 대화의 ID로 부른다. */
    var onReceived: (String) -> Unit = {}

    private val settings get() = config.settings
    private val current get() = chats.current
    private val busy get() = work.busy
    private val preparing get() = composer.preparing || secrets.checking

    fun send() {
        val text = composer.input.trim()
        if ((text.isEmpty() && composer.pending.isEmpty()) || busy || preparing) return
        if (!runCommand(text)) sendInput(text)
    }

    /** API에 보내지 않고 앱이 처리하는 명령이면 처리하고 true를 돌려준다. */
    private fun runCommand(text: String): Boolean {
        val notice = runLocalCommand(text) ?: when (val command = Netcat.parse(text)) {
            is NcCommand.Invalid -> "> $text\n${command.message}"
            is NcCommand.Request -> {
                composer.input = ""
                connect(text, command)
                return true
            }
            null -> {
                val typed = Ssh.parse(text)
                if (typed != null) {
                    // 허락하지 않은 명령은 고쳐 쓸 수 있게 입력창에 남긴다.
                    onCommand(typed)
                    return true
                }
                remember(parseMemoryCommand(text) ?: return false)
            }
        }
        composer.input = ""
        chats.addNotice(notice)
        return true
    }

    /** 앱이 처리하는 명령인지 */
    fun isCommand(text: String) = runLocalCommand(text) != null || Netcat.parse(text) != null || Ssh.parse(text) != null || parseMemoryCommand(text) != null

    /** 메모리에 저장하고 결과를 알리는 말을 돌려준다. */
    private fun remember(memory: String): String {
        if (memory.isEmpty()) return tr("오류: 저장할 내용이 없습니다.\n사용법: /기억해 <내용> 또는 /memory <내용>", "Error: Nothing to save.\nUsage: /memory <text>")
        config.updatePersonalization { it.copy(memories = it.memories + MemoryItem(text = memory)) }
        return tr("메모리에 저장됨: $memory", "Saved to memory: $memory") + if (Secrets.find(memory).isEmpty()) "" else tr(
            "\n오류: 비밀로 보이는 값이 있습니다. 메모리는 질문마다 묻지 않고 AI에게 전송되니 메모리 화면에서 지우세요.",
            "\nError: This looks like it contains a secret. Memory is sent to the AI with every question without asking, so remove it on the memory screen.",
        )
    }

    private fun connect(command: String, request: NcCommand.Request) {
        val sessionId = current.id
        val message = netcat.placeholder(command)
        chats.append(sessionId, message)
        work.ncSessionId = sessionId
        work.begin {
            try {
                netcat.run(sessionId, message.id, command, request)
            } finally {
                work.ncSessionId = null
                chats.persist(sessionId)
            }
        }
    }

    private fun sendInput(content: String) {
        val typed = composer.input
        val files = composer.pending
        secrets.check(ChatMessage(role = Role.USER, content = content, attachments = files)) { message ->
            if (message != null && submit(message)) sent(typed, files)
        }
    }

    fun sent(typed: String, files: List<Attachment>) {
        composer.clearSent(typed, files)
        secrets.onSent()
        saveDrafts()
    }

    /** 입력창에 붙여 넣은 에러 로그를 분석 지침과 함께 보낸다. */
    fun analyzeInput() {
        if (composer.input.isBlank() || busy || preparing) return
        sendInput(ErrorAnalysis.fromLog(composer.input))
    }

    /** 이 대화를 보낼 모델들 */
    fun routeFor(history: List<ChatMessage>) = models.route(images = history.any { m -> m.attachments.any { it.isImage } })

    /** 비밀 검사를 마친 메시지를 보낸다. 보냈으면 true. 막혔으면 이유를 경고로 띄우고 false를 돌려준다. */
    fun submit(message: ChatMessage, notice: String? = null): Boolean {
        if (busy) return false
        val route = routeFor(current.messages + message)
        val plan = check.plan(current.messages + message, route) ?: return false
        val id = current.id
        if (notice != null) chats.addNotice(notice)
        chats.append(id, message)
        generate(id, route, plan)
        return true
    }

    /** 입력을 압축한 뒤 보낸다. 중단하거나 막히면 원문이 입력창에 그대로 남는다. */
    fun compressAndSend() {
        val text = composer.input.trim()
        if (text.isEmpty() || busy || preparing) return
        if (isCommand(text)) return send()
        val files = composer.pending
        // 압축도 다른 모델에 보내는 일이므로 그보다 먼저 검사한다.
        secrets.check(ChatMessage(role = Role.USER, content = text, attachments = files)) { message ->
            if (message != null && !busy) compress(message, text, files)
        }
    }

    private fun compress(message: ChatMessage, typed: String, files: List<Attachment>) {
        val sessionId = current.id
        // 어차피 보낼 수 없는 요청이면 압축에 돈을 쓰지 않는다.
        val question = current.messages + message
        check.plan(question, routeFor(question)) ?: return
        work.compressing = true
        work.begin {
            val result = try {
                compressor.compress(message.content)
            } finally {
                work.compressing = false
            }
            ensureActive() // 중단했다면 여기서 끝나고 보내지 않는다.
            if (current.id != sessionId) {
                val kept = if (composer.input.trim().startsWith(typed)) tr(" 입력한 내용은 그대로 유지됩니다.", " Your text is still in the composer.input box.") else ""
                screen.alert = Alert(tr("압축 중 다른 대화로 이동해 전송을 취소했습니다.$kept", "Sending was canceled because you switched chats during compression.$kept"))
                return@begin
            }
            val original = if (result.text == message.content) "" else message.content
            if (submit(message.copy(content = result.text, original = original), result.notice)) sent(typed, files)
        }
    }

    fun generate(sessionId: String, route: List<String>, plan: SpendPlanner.Plan.Send, turn: Turn = Turn()) {
        val notify = settings.notifyDone
        work.streamingSessionId = sessionId
        chats.update(sessionId) { it.copy(model = route.first()) }
        work.begin {
            val received = try {
                generator.answer(sessionId, route, plan, turn)
            } finally {
                work.streamingSessionId = null
                chats.persist(sessionId)
                spending.refreshBalance()
            }
            if (received) onReceived(sessionId)
            // 이어서 명령을 실행하면 아직 끝난 것이 아니다.
            if (notify && !screen.visible && work.sshSessionId == null) screen.notifyDone(failed = !received)
        }
    }

    // ---- 다시 답하기 ----

    /** 같은 질문에 다시 답하게 한다. 이전 답변은 버전으로 남는다. */
    fun regenerate() = afterCheck {
        val messages = current.messages
        val lastUser = messages.indexOfLast { it.role == Role.USER }
        if (lastUser < 0) return@afterCheck
        val answer = messages.drop(lastUser + 1).lastOrNull { it.role == Role.ASSISTANT }
        val kept = messages.take(lastUser + 1)
        answerAgain(kept, answer, routeFor(kept))
    }

    /** 새 메시지 없이 대화를 다시 보내는 일도 비밀 검사를 마친 뒤에 한다. */
    private fun afterCheck(send: () -> Unit) {
        if (!busy) secrets.check(null) {
            secrets.onSent()
            if (!busy) send()
        }
    }

    /** 마지막 답변의 검토를 [model]에 맡긴다. 질문과 이전 답변을 함께 보내고, 새 답변은 같은 자리의 다음 버전이 된다. */
    fun escalate(model: String) = afterCheck {
        val answer = current.messages.lastOrNull()?.takeIf { it.role == Role.ASSISTANT } ?: return@afterCheck
        val review = if (answer.content.isBlank()) emptyList() else {
            listOf(answer, ChatMessage(role = Role.USER, content = FollowUp.ESCALATE))
        }
        // 더 약할 수 있는 예비 모델로 넘어가지 않도록 고른 모델 하나에만 보낸다.
        answerAgain(current.messages.dropLast(1), answer, listOf(model.trim()), review, isReview = true)
    }

    private fun answerAgain(
        kept: List<ChatMessage>,
        old: ChatMessage?,
        route: List<String>,
        extra: List<ChatMessage> = emptyList(),
        isReview: Boolean = false,
    ) {
        val session = current
        val wanted = models.searchSettings(if (isReview) FollowUp.reviewSettings(settings) else settings, kept, route)
        val plan = check.plan(kept + extra, route, wanted) ?: return
        // 아직 목록에 없는 새 갈래에서도 다시 생성할 수 있다.
        chats.moveToFront(session.copy(messages = kept))
        // 내용 없이 오류로 끝난 답변은 남겨 둘 이유가 없다.
        val previous = old?.pages.orEmpty().filter { it.content.isNotBlank() }
        generate(session.id, route, plan, Turn(previous, extra, shown = old?.id, review = isReview))
    }

    /** 길이 제한이나 중단, 연결 끊김으로 잘린 답변을 이어서 받는다. */
    fun continueAnswer() = afterCheck {
        val session = current
        val cut = session.messages.lastOrNull()?.takeIf { it.role == Role.ASSISTANT && it.error != null && it.content.isNotBlank() && it.parallel == null } ?: return@afterCheck
        val route = listOf(models.slugOf(cut.model))
        val extra = listOf(ChatMessage(role = Role.USER, content = FollowUp.CONTINUE))
        val plan = check.plan(session.messages + extra, route, models.searchSettings(settings, session.messages, route, more = true)) ?: return@afterCheck
        generate(session.id, route, plan, Turn(extra = extra, base = cut))
    }
}
