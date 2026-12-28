package com.nodus.app.state

import android.security.keystore.KeyPermanentlyInvalidatedException
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nodus.app.Alert
import com.nodus.app.Outside
import com.nodus.app.data.AuthException
import com.nodus.app.data.ChatMessage
import com.nodus.app.data.SshKey
import com.nodus.app.data.SshKeys
import com.nodus.app.data.SshLog
import com.nodus.app.data.SshServer
import com.nodus.app.logic.Excerpt
import com.nodus.app.logic.Netcat
import com.nodus.app.logic.Secrets
import com.nodus.app.logic.ServerSetup
import com.nodus.app.logic.Ssh
import com.nodus.app.net.SshClient
import com.nodus.app.net.SshEnrollment
import com.nodus.app.net.SshException
import com.nodus.app.net.SshLink
import com.nodus.app.tr
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.ProviderException
import java.security.Signature
import java.security.UnrecoverableKeyException
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * SSH 서버 등록과 명령 실행. 켜져 있지 않으면 아무 데도 접속하지 않는다.
 *
 * 접속하기 전에 인증을 받고, 그 연결을 잠길 때까지 쓴다. 잠기면 연결을 끊으므로 다시 쓰려면 인증도 다시 받아야 한다.
 * '잠그지 않음'이면 인증이 필요 없는 키로 명령마다 접속하고 바로 끊는다.
 */
class SshState(
    private val scope: CoroutineScope,
    private val config: SettingsState,
    private val lock: AppLock,
    private val log: SshLog,
    private val show: (Alert) -> Unit,
    private val keys: SshKeys = Outside.sshKeys,
) {
    /** 인증을 마쳐 접속 한 번에 쓸 수 있는 키 */
    private class Pass(val key: SshKey, val signature: Signature)

    /**
     * 접속할 준비
     * @property next 키의 보호 방식이 지금 설정과 달라 바꿔 끼울 새 키
     */
    private class Ticket(val server: SshServer, val current: Pass, val next: Pass?)

    /** 열어 둔 연결 하나와, 지금 그것을 쓰고 있는 명령의 수 */
    private class Line(val link: SshLink) {
        var users = 0
    }

    private val client = SshClient()

    /** 접속하고 키를 바꾸는 일은 한 번에 하나만 한다. 겹치면 한쪽이 쓰는 키를 다른 쪽이 지울 수 있다. 명령을 실행하는 동안은 잡고 있지 않는다. */
    private val gate = Mutex()
    private var job: Job? = null

    /** [work]를 시작한 횟수. 멈춘 작업이 늦게 끝나면서 새 작업의 상태를 지우지 않게 한다. */
    private var works = 0

    /** 새 명령이 쓸 연결. 여기서 뺀 연결은 쓰고 있던 명령이 모두 끝나면 끊는다. */
    private var line: Line? = null
    private var ticket: Ticket? = null

    /** 인증 없이 쓸 수 있다고 확인한 키의 자리. '잠그지 않음'으로 바꿔도 다음에 접속해 키를 바꿀 때까지는 인증이 필요한 키가 남아 있다. */
    private var freeSlot by mutableStateOf<String?>(null)

    init {
        val slot = config.settings.ssh?.keySlot
        if (slot != null && lock.rules.sshNever) scope.launch {
            try {
                freeSlot = slot.takeIf { keyStore { load(slot) }?.guarded == false }
            } catch (e: SshException) {
                // 이유는 접속할 때 알린다.
            }
        }
    }

    /** 서버에 접속해 등록하거나 삭제하는 중인지 */
    var working by mutableStateOf(false)
        private set

    /** [working]인 일이 서버 삭제인지. 잠금 설정에 맞춰 키를 바꾸는 일과 구분한다. */
    var removing by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    /** 호스트 키를 사용자가 확인하기를 기다리는 서버 */
    var offered by mutableStateOf<SshServer?>(null)
        private set

    /** 비밀번호 없이 등록할 때 사용자가 서버에 직접 넣을 줄 */
    var manualLine by mutableStateOf<String?>(null)
        private set

    // 등록이 끝나거나 취소되면 바로 버린다. 저장하지 않는다.
    private var password = ""
    private var waiting = false

    /** 서버의 호스트 키를 받아 와 사용자에게 확인을 맡긴다. 아직 로그인하지 않는다. */
    fun check(host: String, port: String, user: String, password: String) {
        if (working || !config.settings.sshEnabled) return
        val address = host.trim().removeSurrounding("[", "]")
        val number = port.trim().ifEmpty { "22" }.toIntOrNull()?.takeIf { it in 1..65535 }
        val name = user.trim()
        error = when {
            address.isEmpty() || address.any { it.isWhitespace() || it == '@' || it == '/' } -> tr("서버 주소만 입력하세요. 예: 192.168.0.10", "Enter only the server address, for example 192.168.0.10")
            number == null -> tr("포트는 1~65535 사이의 숫자여야 합니다.", "The port must be a number from 1 to 65535.")
            name.isEmpty() || name.any { it.isWhitespace() || it == '@' } -> tr("서버의 아이디를 입력하세요.", "Enter your username on the server.")
            else -> null
        }
        if (error != null || number == null) return
        manualLine = null
        waiting = true
        work {
            val server = client.findHostKey(address, number, name)
            if (waiting) {
                offered = server
                this.password = password
            }
        }
    }

    /** 사용자가 지문을 확인했다. 공개키를 등록하고 폴더를 만든다. */
    fun accept() {
        val server = offered?.copy(keySlot = SshKeys.SLOTS.first()) ?: return
        val secret = password
        cancel()
        work {
            var registered = false
            try {
                register(server, secret)
                registered = true
            } finally {
                if (!registered) close() // 중단했을 때도, 등록하지 못한 서버의 연결을 남겨 두지 않는다.
            }
        }
    }

    private suspend fun register(server: SshServer, secret: String) {
        lock.requireUsable()
        val guarded = !lock.rules.sshNever
        val old = try {
            keyStore { load(server.keySlot)?.takeIf { it.guarded == guarded }?.also { it.begin() } }
        } catch (e: SshException) {
            null // 화면 잠금이 바뀌어 못 쓰게 된 키다. 새로 만든다.
        }
        val key = old ?: keyStore { create(server.keySlot, guarded) }
        if (secret.isEmpty() && old == null) {
            manualLine = key.line // 방금 만든 키라 아직 서버에 없다.
            return
        }
        val pass = authorize(key)
        val result = if (secret.isEmpty()) {
            try {
                keep(client.open(server, key, pass.signature)).link.enroll(key)
            } catch (e: SshException) {
                if (!e.loginFailed) throw e
                manualLine = key.line
                return
            }
        } else {
            enroll(server, secret, pass)
        }
        config.update { it.copy(ssh = server) }
        freeSlot = key.slot.takeIf { !guarded }
        release()
        val notes = listOfNotNull(
            tr("서버를 등록했습니다.", "The server is registered."),
            tr(
                "root 계정입니다. 허락한 명령이 서버 전체를 바꿀 수 있으니 전용 계정으로 다시 등록하는 것이 안전합니다.",
                "This is the root account. A command you approve can change the whole server, so registering a dedicated account is safer.",
            ).takeIf { result.root },
            tr(
                "gdb가 없습니다. 디버깅하려면 서버에서 설치하세요.\nUbuntu·Debian: sudo apt install gdb",
                "gdb is not installed. Install it on the server to debug.\nUbuntu/Debian: sudo apt install gdb",
            ).takeIf { !result.gdb },
        )
        show(Alert(notes.joinToString("\n\n"), isError = notes.size > 1))
    }

    /** 비밀번호로 로그인해 공개키를 넣고, 그 키로 로그인되는지 확인한다. 안 되면 넣은 키를 지운다. */
    private suspend fun enroll(server: SshServer, password: String, pass: Pass): SshEnrollment {
        val first = client.open(server, password)
        try {
            val result = first.enroll(pass.key)
            try {
                keep(client.open(server, pass.key, pass.signature))
            } catch (e: IOException) {
                undo(first, pass.key)
                if (e !is SshException || !e.loginFailed) throw e
                throw SshException(tr(
                    "비밀번호로는 로그인했지만 SSH 키로는 할 수 없습니다. 서버의 sshd 설정에서 PubkeyAuthentication이 켜져 있는지 확인하세요.",
                    "The password worked, but the SSH key did not. Check that PubkeyAuthentication is enabled in the server's sshd settings.",
                ))
            }
            return result
        } catch (e: CancellationException) {
            undo(first, pass.key)
            throw e
        } finally {
            disconnect(first)
        }
    }

    /** 확인 창을 닫거나 설정을 벗어날 때 부른다. */
    fun cancel() {
        waiting = false
        offered = null
        password = ""
    }

    fun clear() {
        cancel()
        error = null
        manualLine = null
        checkup = null
        security = null
    }

    /** 등록하던 일을 멈추고 연결을 끊는다. */
    fun stop() {
        job?.cancel()
        clear()
        close()
    }

    /** 서버를 삭제할 때 함께 지울 것 */
    var onRemove: () -> Unit = {}

    /** 서버에서 공개키를 지우고 이 기기의 정보도 지운다. 서버에 닿지 않아도 기기에서는 지운다. */
    fun remove() {
        val server = config.settings.ssh ?: return
        work(isRemoval = true) {
            val failure = try {
                val opened = connected(server)
                keyStore { load(registered(server).keySlot) }?.let { opened.link.revoke(it) }
                null
            } catch (e: AuthException) {
                if (lock.secure) throw e // 인증하면 서버에서도 지울 수 있으므로 아직 아무것도 지우지 않는다.
                e.message
            } catch (e: IOException) {
                e.message
            }
            close()
            keyStore { SshKeys.SLOTS.forEach(::delete) }
            config.update { it.copy(ssh = null) }
            checkup = null
            security = null
            onRemove()
            lock.change { it.copy(autoRun = false) } // 다음에 등록할 서버에서 묻지 않고 실행되지 않게 한다.
            if (failure != null) show(Alert(tr(
                "기기에서는 삭제했지만 서버의 공개키는 지우지 못했습니다. 개인키가 없어져 더는 쓸 수 없는 키입니다. 지우려면 서버의 ~/.ssh/authorized_keys에서 nodus로 끝나는 줄을 삭제하세요.\n\n$failure",
                "Deleted from this device, but the public key is still on the server. It can no longer be used because the private key is gone. To remove it, delete the line ending in nodus from ~/.ssh/authorized_keys on the server.\n\n$failure",
            )))
        }
    }

    /** 바뀐 잠금 설정에 맞는 키로 지금 바꾼다. 실패하면 다음에 접속할 때 다시 바꾼다. */
    fun renewKey() {
        val server = config.settings.activeSsh ?: return
        work {
            close() // 이미 열린 연결로는 키를 바꾸지 않는다.
            connected(server)
            release()
        }
    }

    private fun work(isRemoval: Boolean = false, action: suspend () -> Unit) {
        if (job?.isActive == true) return
        working = true
        removing = isRemoval
        error = null
        val id = ++works
        job = scope.launch {
            try {
                gate.withLock { action() }
            } catch (e: IOException) {
                if (id == works) error = e.message
            } finally {
                if (id == works) {
                    working = false
                    removing = false
                }
            }
        }
    }

    /** Keystore는 기기에 따라 오래 걸리고, 잘못되면 두 종류의 예외 중 하나를 낸다. */
    private suspend fun <T> keyStore(action: SshKeys.() -> T): T = withContext(Dispatchers.IO) {
        fun fail(e: Exception): Nothing = throw SshException(
            // 화면 잠금을 없애거나 초기화하면 인증이 필요한 키는 영영 쓸 수 없게 된다.
            if (e is KeyPermanentlyInvalidatedException || e is UnrecoverableKeyException) tr(
                "기기의 화면 잠금이 바뀌어 SSH 키를 더는 쓸 수 없습니다. 설정에서 서버를 삭제하고 다시 등록하세요.",
                "The SSH key can no longer be used because the device's screen lock changed. Delete the server in Settings and register it again.",
            ) else tr(
                "기기의 보안 저장소에서 SSH 키를 쓸 수 없습니다: ${e.message}",
                "The SSH key in the device's secure storage cannot be used: ${e.message}",
            ),
        )
        try {
            keys.action()
        } catch (e: GeneralSecurityException) {
            fail(e)
        } catch (e: ProviderException) {
            fail(e)
        }
    }

    // ---- 인증과 연결 ----

    /** 잠금을 푼다. 등록한 서버가 있으면 곧이어 할 접속의 인증까지 한 번에 받는다. */
    suspend fun unlock() {
        val server = config.settings.activeSsh
        // 다른 접속이 끝나기를 기다리느라 화면의 잠금을 늦게 풀지 않는다.
        if (server != null && !lock.rules.sshNever && !usable(server) && gate.tryLock()) {
            try {
                return ready(server)
            } catch (e: SshException) {
                // 키를 쓸 수 없어도 화면의 잠금은 풀 수 있어야 한다. 이유는 접속할 때 알린다.
            } finally {
                gate.unlock()
            }
        }
        lock.ask(tr("Caerbannog 잠금 해제", "Unlock Caerbannog"))
    }

    /** 접속에 필요한 인증을 받아 둔다. 이미 연결돼 있으면 묻지 않는다. */
    suspend fun prepare(server: SshServer) = gate.withLock { ready(registered(server)) }

    /** 지금 등록된 [server]. 기다리는 사이 키가 바뀌었을 수 있으므로 접속하기 직전에 다시 읽는다. */
    private fun registered(server: SshServer): SshServer = config.settings.ssh?.takeIf(server::sameAs)
        ?: throw SshException(tr("등록한 서버가 바뀌어 접속하지 않았습니다.", "The registered server changed, so no connection was made."))

    /** [gate]를 잡고 부른다. */
    private suspend fun ready(server: SshServer) {
        lock.requireUsable()
        if (usable(server)) return
        val guarded = !lock.rules.sshNever
        val key = keyStore { load(server.keySlot) }
            ?: throw SshException(tr("SSH 키가 없습니다. 설정에서 서버를 삭제하고 다시 등록하세요.", "The SSH key is missing. Delete the server in Settings and register it again."))
        freeSlot = key.slot.takeIf { !key.guarded }
        val current = authorize(key)
        val next = if (key.guarded == guarded) null else {
            authorize(keyStore { create(SshKeys.SLOTS.first { it != key.slot }, guarded) })
        }
        // 키를 바꾸다 앱이 종료됐으면 쓰지 않는 키가 남아 있을 수 있다.
        if (next == null) keyStore { SshKeys.SLOTS.filter { it != key.slot }.forEach(::delete) }
        ticket = Ticket(server, current, next)
    }

    /** 사용자가 화면을 보고 있지 않아도 명령을 실행할 수 있는지. 잠겼거나 인증 창을 띄워야 하면 안 된다. */
    val open: Boolean get() = lock.rules.sshNever && freeSlot != null && freeSlot == config.settings.ssh?.keySlot || !lock.locked && (ticket != null || line?.link?.alive == true)

    /** 잠겨 있지 않고, 이어 쓸 연결이나 인증을 마친 키가 있는지 */
    private fun usable(server: SshServer) = !lock.locked && (ticket?.server == server || line?.link?.alive == true)

    private suspend fun authorize(key: SshKey): Pass {
        val signature = keyStore { key.begin() }
        if (key.guarded) lock.ask(tr("서버에 SSH로 접속", "Connect to the server over SSH"), signature)
        return Pass(key, signature)
    }

    /** 열려 있는 연결. 없으면 인증을 받아 접속한다. [gate]를 잡고 부른다. */
    private suspend fun connected(wanted: SshServer): Line {
        val server = registered(wanted)
        ready(server)
        line?.takeIf { it.link.alive }?.let { return it }
        val (current, next) = ticket?.let { it.current to it.next } ?: throw locked()
        ticket = null // 서명 하나로는 한 번만 접속할 수 있다.
        val opened = keep(client.open(server, current.key, current.signature))
        if (next == null) return opened
        return replaceKey(server, opened.link, current.key, next)
    }

    /**
     * 서버의 공개키를 보호 방식이 다른 새 키로 바꾼다. 새 키로 로그인되는 것을 확인하고 저장한 뒤에야 옛 키를 지우므로,
     * 도중에 끊겨도 둘 중 하나로는 접속할 수 있다.
     */
    private suspend fun replaceKey(server: SshServer, opened: SshLink, old: SshKey, next: Pass): Line {
        val renewed = try {
            opened.enroll(next.key)
            client.open(server, next.key, next.signature)
        } catch (e: CancellationException) {
            undo(opened, next.key)
            disconnect(opened)
            throw e
        } catch (e: IOException) {
            undo(opened, next.key)
            disconnect(opened)
            throw e
        }
        config.update { it.copy(ssh = server.copy(keySlot = next.key.slot)) }
        freeSlot = next.key.slot.takeIf { !next.key.guarded }
        // 실패해도 개인키를 지우므로 서버에 남은 옛 줄로는 아무도 접속할 수 없다.
        undo(renewed, old)
        withContext(NonCancellable) { runCatching { keyStore { delete(old.slot) } } }
        return keep(renewed) // 옛 연결도 여기서 끊는다. 먼저 끊느라 기다리면, 그사이 중단했을 때 새 연결이 주인 없이 남는다.
    }

    /** 쓰지 않을 키를 서버에서 지운다. 중단했을 때도 한다. */
    private suspend fun undo(link: SshLink, key: SshKey) = withContext(NonCancellable) { runCatching { link.revoke(key) } }

    /** 새 연결을 앞으로 쓸 연결로 삼고 쓰던 연결은 끊는다. 접속하는 사이 잠겼거나 중단했으면 새 연결도 바로 끊는다. */
    private suspend fun keep(opened: SshLink): Line {
        line?.let(::drop)
        // 잠그지 않기로 했으면 앱 전체 잠금은 화면만 가릴 뿐이라 연결까지 막지 않는다.
        if (lock.locked && !lock.rules.sshNever) {
            disconnect(opened)
            throw locked()
        }
        if (!currentCoroutineContext().isActive) disconnect(opened)
        currentCoroutineContext().ensureActive()
        return Line(opened).also { line = it }
    }

    private fun locked() = AuthException(tr("잠겨서 접속하지 않았습니다. 다시 시도하세요.", "Locked, so no connection was made. Try again."), canceled = true)

    private suspend fun disconnect(old: SshLink) = withContext(NonCancellable + Dispatchers.IO) { old.close() }

    /** 연결을 끊고 인증받아 둔 키도 버린다. 실행 중인 명령이 있으면 모두 끝난 뒤에 끊는다. */
    fun close() {
        ticket = null
        line?.let(::drop)
    }

    /** 새 명령이 쓰지 않게 하고, 쓰는 명령이 없으면 끊는다. */
    private fun drop(old: Line) {
        if (line === old) line = null
        if (old.users == 0) CoroutineScope(Dispatchers.IO).launch { old.link.close() }
    }

    /** 다 쓴 연결을 놓는다. '잠그지 않음'이면 다시 접속할 때 인증이 필요 없으므로 연결을 열어 두지 않는다. */
    private fun release(used: Line? = line) {
        if (used != null && (line !== used || used.users == 0 && (lock.locked || lock.rules.sshNever))) drop(used)
    }

    /** 마지막으로 점검한 결과. 설정을 벗어나면 지운다. */
    var checkup by mutableStateOf<ServerSetup.Checkup?>(null)
        private set

    /** 마지막 보안 점검 결과. 설정을 벗어나면 지운다. */
    var security by mutableStateOf<ServerSetup.Security?>(null)
        private set

    /** 서버에 도구가 있는지, 공간이 남았는지 본다. 사용자가 누를 때만 하고 아무것도 바꾸지 않는다. */
    fun checkServer() {
        val server = config.settings.activeSsh ?: return
        work {
            checkup = null
            val opened = connected(server)
            opened.users++
            try {
                checkup = opened.link.checkup()
            } finally {
                opened.users--
                release(opened)
            }
        }
    }

    /** 앱이 정해진 읽기 전용 명령으로 보안을 점검한다. 사용자가 누를 때만 하고, AI나 실행 기록을 거치지 않는다. */
    fun checkSecurity() {
        val server = config.settings.activeSsh ?: return
        work {
            security = null
            val opened = connected(server)
            opened.users++
            try {
                security = opened.link.securityCheck()
            } finally {
                opened.users--
                release(opened)
            }
        }
    }

    // ---- 명령 실행 ----

    /**
     * 명령을 실행한다. 서버의 프로그램이 끝까지 돌았으면 true. 여러 명령을 동시에 실행해도 된다.
     * @param record 실행 기록에 남길지
     * @param auto 묻지 않고 자동으로 실행하는 것인지. 시간 제한을 두지 않는다.
     * @param onChange 화면에 보일 지금까지의 결과. 끝났을 때도 부른다.
     */
    suspend fun run(server: SshServer, command: String, record: Boolean, auto: Boolean, part: String? = null, onChange: (String) -> Unit): Boolean = coroutineScope {
        val output = Excerpt()
        var status = Netcat.RUNNING
        var shown = 0L
        fun report() {
            shown = output.total
            onChange(Ssh.report(command, output.text(), status))
        }
        val painter = launch {
            while (true) {
                delay(300)
                if (output.total != shown) report()
            }
        }
        var used: Line? = null
        try {
            val opened = gate.withLock {
                try {
                    connected(server).also {
                        it.users++
                        used = it
                    }
                } finally {
                    if (used == null) release()
                }
            }
            val entry = if (record) log.start(Ssh.target(server), Secrets.mask(command), auto) else null
            val start = System.nanoTime()
            val code = if (auto) opened.link.runFreely(command, part, output::add) else opened.link.run(command, output::add)
            if (entry != null) log.finish(entry, code)
            status = Ssh.exitStatus(code, String.format(Locale.US, "%.1f", (System.nanoTime() - start) / 1e9), if (auto) Ssh.NO_LIMIT else Ssh.TIME_LIMIT)
            true
        } catch (e: CancellationException) {
            status = tr(ChatMessage.STOPPED, "Stopped")
            throw e
        } catch (e: IOException) {
            status = Ssh.errorStatus(e.message.orEmpty())
            false
        } finally {
            used?.let {
                it.users--
                release(it)
            }
            painter.cancel()
            report()
        }
    }
}
