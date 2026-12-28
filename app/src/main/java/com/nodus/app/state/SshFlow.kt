package com.nodus.app.state

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.nodus.app.Alert
import com.nodus.app.AlertAction
import com.nodus.app.data.AuthException
import com.nodus.app.data.ChatMessage
import com.nodus.app.data.Role
import com.nodus.app.data.SshServer
import com.nodus.app.data.WhitelistMode
import com.nodus.app.logic.Danger
import com.nodus.app.logic.Ssh
import com.nodus.app.logic.Whitelist
import com.nodus.app.tr
import java.io.IOException
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.isActive

/**
 * 허락을 기다리는 명령. 창에 보여 준 문자열이 그대로 실행되도록 만든 뒤에는 바꿀 수 없다.
 * @property dangers 위험해 보이는 이유. 비어 있어도 안전하다는 뜻은 아니다.
 * @property typed 사용자가 /ssh로 직접 입력했는지
 * @property auto 설정에 따라 묻지 않고 실행하는 것인지
 */
class SshApproval(val command: String, val dangers: List<String>, val server: SshServer, val ask: Boolean, val typed: Boolean, val auto: Boolean = false)

/**
 * 서버에서 명령을 실행하고 결과를 AI에게 보내는 흐름. 접속과 실행은 [SshState]가 한다.
 * '매우 위험' 설정이 켜져 있으면 묻지 않고 실행과 답변을 되풀이한다([autoRun]).
 */
class SshFlow(
    private val screen: ScreenState,
    private val work: ActiveWork,
    private val config: SettingsState,
    private val models: ModelCatalog,
    private val chats: Conversations,
    private val composer: ComposerState,
    private val secrets: SecretGuard,
    private val check: SendCheck,
    private val lock: AppLock,
    private val ssh: SshState,
    private val sender: ChatSender,
) {
    /** 사용자의 허락을 기다리는 명령 */
    var approval by mutableStateOf<SshApproval?>(null)
        private set

    private val settings get() = config.settings
    private val current get() = chats.current
    private val busy get() = work.busy

    /** 병렬 작업의 조각들이 명령을 스스로 실행할 서버. 자동 실행을 켰을 때만 있다. */
    val workerServer: SshServer? get() = settings.activeSsh?.takeIf { lock.rules.autoRun }

    /**
     * AI가 낸 명령에서 실행 버튼을 눌렀거나 사용자가 /ssh를 입력했다. 위험해 보이거나 직접 입력한 명령은 창에서 한 번 더 확인받는다.
     * @param ask 끝나면 결과를 AI에게 보낼지
     */
    fun requestSsh(command: String, ask: Boolean, typed: Boolean = false) {
        if (busy) return
        val server = settings.activeSsh
        val problem = if (server == null) tr("설정에서 SSH를 켜고 서버를 등록하세요.", "Turn on SSH and register a server in Settings.") else Ssh.problem(command)
        if (server == null || problem != null) {
            screen.alert = Alert(problem.orEmpty(), if (server == null) AlertAction.SETTINGS else AlertAction.NONE)
            return
        }
        // 허용 목록: 전체 차단이면 막고, 경고만이면 창에 경고를 띄워 한 번 더 확인받는다. 끄기면 offLimits가 비어 있다.
        val offLimits = Whitelist.offLimits(command, settings)
        if (offLimits.isNotEmpty() && settings.whitelistMode == WhitelistMode.BLOCK) {
            screen.alert = Alert(Whitelist.blocked(offLimits))
            return
        }
        val warn = if (offLimits.isNotEmpty()) listOf(Whitelist.warning(offLimits)) else emptyList()
        val wanted = SshApproval(command, Danger.reasons(command) + warn, server, ask, typed)
        if (typed || wanted.dangers.isNotEmpty()) approval = wanted else runSsh(wanted)
    }

    /** 묻지 않고 명령을 실행해도 되는지. 앱을 보고 있지 않으면 SSH가 잠기지 않은 동안만 된다. */
    val shellOpen: Boolean get() = screen.visible && !screen.covered || ssh.open

    private val mayAutoRun: Boolean get() = lock.rules.autoRun && shellOpen

    /** 미뤄 둔 것을 할 수 있게 되면 이어서 한다. 그사이 자동 실행을 껐으면 버린다. 다시 켰을 때 예전 명령이 실행되면 안 된다. */
    suspend fun resumeHeld() = snapshotFlow {
        val waiting = work.held
        if (waiting != null && (!lock.rules.autoRun || mayAutoRun && !busy && screen.alert == null && approval == null && current.id == waiting.sessionId)) waiting else null
    }.filterNotNull().collect {
        work.held = null
        if (lock.rules.autoRun) it.next()
    }

    /**
     * 방금 받은 답변이 명령을 요청했고 '매우 위험' 설정이 켜져 있으면, 위험해 보이는 명령이라도 묻지 않고 실행한 뒤 결과를 AI에게 보낸다.
     * AI가 명령을 그만 내거나 사용자가 중단하거나 끌 때까지 횟수 제한 없이 되풀이한다.
     * 잠겼거나 다른 대화로 옮겼으면 돌아왔을 때 이어서 한다. 그 밖에 어긋난 것이 있으면 실행하지 않고 답변의 버튼을 그대로 둔다.
     */
    fun autoRun(sessionId: String) {
        val server = settings.activeSsh
        val answer = chats.messages(sessionId).lastOrNull()
        if (!lock.rules.autoRun || server == null || answer?.role != Role.ASSISTANT || answer.error != null || answer.parallel != null) return
        val command = Ssh.requested(answer.content, auto = true) ?: return
        if (!mayAutoRun || current.id != sessionId) {
            work.held = ActiveWork.Held(sessionId) { if (current.messages.lastOrNull()?.id == answer.id) autoRun(sessionId) }
            return
        }
        if (busy || approval != null || screen.alert != null) return
        // 허용 목록 전체 차단이면 자동 실행도 막고, 왜 안 했는지 기록을 남긴다. 경고만/끄기면 그대로 실행한다.
        val offLimits = Whitelist.offLimits(command, settings)
        if (offLimits.isNotEmpty() && settings.whitelistMode == WhitelistMode.BLOCK) {
            chats.addNotice(Whitelist.blocked(offLimits))
            return
        }
        runSsh(SshApproval(command, Danger.reasons(command), server, ask = true, typed = false, auto = true))
    }

    /** 창에 보여 준 바로 그 명령을 한 번 실행한다. 그사이 닫혔거나 바뀐 창이면 아무것도 하지 않는다. */
    fun approve(shown: SshApproval) {
        if (approval !== shown) return
        approval = null
        if (!busy && shown.server.sameAs(settings.activeSsh)) runSsh(shown)
    }

    fun decline() {
        approval = null
    }

    /** 허락받은 명령을 서버에서 실행한다. */
    private fun runSsh(approved: SshApproval) {
        val sessionId = current.id
        val temporary = current.temporary
        work.sshSessionId = sessionId
        work.begin {
            var started = false
            val finished = try {
                ssh.prepare(approved.server)
                // 인증하고 접속하는 사이 설정을 껐거나 다시 잠겼으면 실행하지 않는다.
                if (current.id != sessionId || approved.auto && !mayAutoRun) return@begin
                started = true
                // 그사이 새로 쓴 글은 지우지 않는다.
                if (approved.typed && Ssh.parse(composer.input) == approved.command) composer.input = ""
                if (approved.auto) chats.addNotice(tr("묻지 않고 자동 실행", "Ran automatically without asking"))
                val message = ChatMessage(role = Role.NOTICE, content = Ssh.started(approved.command))
                chats.append(sessionId, message)
                // 임시 대화에서 실행한 명령은 흔적을 남기지 않는다.
                val done = ssh.run(approved.server, approved.command, record = !temporary, auto = approved.auto) { shown ->
                    chats.replaceMessage(sessionId, message.id) { it.copy(content = shown) }
                }
                message.id.takeIf { done }
            } catch (e: AuthException) {
                // 인증 창이 떠 있는 사이 앱을 벗어난 것은 거절한 것이 아니다. 돌아오면 다시 묻는다.
                if (started || !approved.auto || shellOpen) {
                    started = true
                    screen.report(e)
                }
                null
            } catch (e: IOException) {
                started = true
                screen.report(e)
                null
            } finally {
                work.sshSessionId = null
                chats.persist(sessionId)
                if (approved.auto && !started && isActive) autoRun(sessionId)
            }
            if (finished == null && approved.auto && settings.notifyDone && started && !screen.visible) screen.notifyDone(failed = true)
            // 그사이 다른 대화로 옮겼으면 보내지 않는다. 결과는 대화에 남아 있어 나중에 보낼 수 있고, 자동 실행이면 돌아왔을 때 이어서 보낸다.
            // 자동 실행을 껐을 때도 묻지 않고 보내지 않는다.
            if (finished == null || !approved.ask || approved.auto && !lock.rules.autoRun) return@begin
            if (current.id == sessionId) sendSshResult(finished)
            else if (approved.auto) work.held = ActiveWork.Held(sessionId) { sendSshResult(finished) }
        }
    }

    /** 실행 결과를 사용자 메시지로 바꿔 AI에게 보낸다. 막히면 결과는 그대로 남는다. */
    fun sendSshResult(messageId: String) {
        fun result() = current.messages.lastOrNull()?.takeIf { it.id == messageId && it.role == Role.NOTICE }
        val shown = result() ?: return
        if (busy) return
        secrets.check(shown.copy(role = Role.USER)) { message ->
            val session = current
            if (message == null || busy || result() == null) return@check
            val before = session.messages.dropLast(1)
            val route = sender.routeFor(before + message)
            val plan = check.plan(before + message, route, models.searchSettings(settings, before + message, route)) ?: return@check
            chats.moveToFront(session.copy(messages = before))
            chats.append(session.id, message)
            secrets.onSent()
            sender.generate(session.id, route, plan)
        }
    }
}
