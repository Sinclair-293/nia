package com.nodus.app.net

import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.HostKey
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.Identity
import com.jcraft.jsch.JSch
import com.jcraft.jsch.JSchAlgoNegoFailException
import com.jcraft.jsch.JSchChangedHostKeyException
import com.jcraft.jsch.JSchException
import com.jcraft.jsch.JSchUnknownHostKeyException
import com.jcraft.jsch.Session
import com.jcraft.jsch.SocketFactory
import com.jcraft.jsch.terminate
import com.jcraft.jsch.UserInfo
import com.nodus.app.data.SshKey
import com.nodus.app.data.SshServer
import com.nodus.app.logic.ServerSetup
import com.nodus.app.logic.Ssh
import com.nodus.app.logic.Tailnet
import com.nodus.app.tr
import java.io.ByteArrayOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.ConnectException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.GeneralSecurityException
import java.security.ProviderException
import java.security.Signature
import java.util.Base64
import kotlin.concurrent.thread
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/** 사용자에게 그대로 보여 줄 수 있는 SSH 오류 */
class SshException(message: String, val loginFailed: Boolean = false) : IOException(message)

/** 등록하면서 알게 된 서버의 상태 */
data class SshEnrollment(val root: Boolean, val gdb: Boolean)

/** 본인 서버에 접속한다. 호스트 키가 등록한 것과 다르면 로그인하기 전에 멈춘다. */
class SshClient(private val connectTimeout: Int = 10_000) {
    /** 로그인하지 않고 서버의 호스트 키만 받아 온다. */
    suspend fun findHostKey(host: String, port: Int, user: String): SshServer {
        val pin = Pin(null)
        val server = SshServer(host, port, user)
        val session = session(server, pin)
        connect(session) {
            try {
                session.connect(connectTimeout)
            } catch (_: JSchUnknownHostKeyException) {
                // 확인한 적 없는 키라 여기서 멈춘다. 비밀번호는 아직 보내지 않았다.
            } finally {
                session.disconnect()
            }
        }
        val key = pin.offered ?: throw SshException("no host key")
        return server.copy(hostKeyType = HostKey(host, key).type, hostKey = Base64.getEncoder().encodeToString(key))
    }

    /**
     * SSH 키로 로그인한다.
     * @param signature 이미 인증을 받아 바로 쓸 수 있는 서명. 접속 한 번에 하나를 쓴다.
     */
    suspend fun open(server: SshServer, key: SshKey, signature: Signature): SshLink = login(server, KeystoreIdentity(key, signature)) {
        setConfig("PreferredAuthentications", "publickey")
        setConfig("PubkeyAcceptedAlgorithms", SshKey.TYPE)
    }

    /** 비밀번호로 로그인한다. 서버를 등록할 때만 쓴다. */
    suspend fun open(server: SshServer, password: String): SshLink = login(server) {
        setConfig("PreferredAuthentications", "password,keyboard-interactive")
        setPassword(password.toByteArray())
    }

    private suspend fun login(server: SshServer, identity: Identity? = null, credentials: Session.() -> Unit): SshLink {
        val session = session(server, Pin(Base64.getDecoder().decode(server.hostKey)), identity)
        session.setConfig("server_host_key", if (server.hostKeyType == "ssh-rsa") RSA else server.hostKeyType)
        session.credentials()
        val sockets = PatientSockets(connectTimeout)
        session.setSocketFactory(sockets)
        try {
            connect(session) { session.connect(connectTimeout) }
            sockets.session = session
        } catch (e: CancellationException) {
            // 로그인이 끝나는 순간에 취소됐으면 이미 연결돼 있을 수 있다. 아무도 쓰지 않을 연결을 남기지 않는다.
            withContext(NonCancellable + Dispatchers.IO) { session.disconnect() }
            throw e
        }
        return SshLink(session, connectTimeout)
    }

    /** 다른 스레드에서 접속하고, 취소하면 바로 끊는다. */
    private suspend fun connect(session: Session, work: () -> Unit) = suspendCancellableCoroutine { result ->
        val io = CoroutineScope(Dispatchers.IO)
        io.launch {
            try {
                work()
                // JSch는 접속이 끝나기 전의 disconnect()를 무시한다. 그사이 취소됐으면 여기서 끊는다.
                if (!result.isActive) session.disconnect()
                result.resume(Unit)
            } catch (e: Exception) {
                session.disconnect()
                result.resumeWithException(explain(e, session.host))
            }
        }
        result.invokeOnCancellation { io.launch { session.disconnect() } }
    }

    private fun session(server: SshServer, pin: Pin, identity: Identity? = null): Session {
        val jsch = JSch()
        if (identity != null) jsch.addIdentity(identity, null)
        return jsch.getSession(server.user, server.host, server.port).apply { harden(pin) }
    }

    private fun Session.harden(pin: Pin) {
        hostKeyRepository = pin
        // 안드로이드에 들어 있는 암호화 구현만 쓴다. CBC와 SHA-1은 받지 않는다.
        setConfig("StrictHostKeyChecking", "yes")
        setConfig("kex", "ecdh-sha2-nistp256,ecdh-sha2-nistp384,ecdh-sha2-nistp521,diffie-hellman-group16-sha512,diffie-hellman-group14-sha256")
        setConfig("server_host_key", "ecdsa-sha2-nistp256,ecdsa-sha2-nistp384,ecdsa-sha2-nistp521,$RSA")
        for (way in listOf("c2s", "s2c")) {
            setConfig("cipher.$way", "aes256-gcm@openssh.com,aes128-gcm@openssh.com,aes256-ctr,aes128-ctr")
            setConfig("mac.$way", "hmac-sha2-256-etm@openssh.com,hmac-sha2-512-etm@openssh.com,hmac-sha2-256,hmac-sha2-512")
            setConfig("compression.$way", "none")
        }
        // 이만큼 조용하면 읽기가 멈춘다. 연결이 살아 있는지는 PatientSockets가 확인하므로 JSch는 확인하지 않는다.
        serverAliveInterval = 10_000
        serverAliveCountMax = 0
    }

    /**
     * 조용한 연결이 살아 있는지 확인하며 기다린다. JSch도 같은 일을 하지만 패킷을 받는 도중이었으면 이미 받은 앞부분을 버리고
     * 처음부터 다시 읽어서, 통신이 잠깐 멈췄다 이어진 멀쩡한 연결을 끊는다. 여기서는 읽던 자리에서 그대로 기다린다.
     */
    private class PatientSockets(private val timeout: Int) : SocketFactory {
        /** 로그인을 마친 연결. 그 전에는 기다리지 않고 실패한다. */
        @Volatile
        var session: Session? = null

        override fun createSocket(host: String, port: Int) = Socket().apply {
            try {
                connect(InetSocketAddress(host, port), timeout)
            } catch (e: IOException) {
                close()
                throw e
            }
        }

        override fun getOutputStream(socket: Socket): OutputStream = socket.getOutputStream()

        override fun getInputStream(socket: Socket): InputStream = object : FilterInputStream(socket.getInputStream()) {
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                var asked = 0
                while (true) {
                    try {
                        return super.read(b, off, len)
                    } catch (e: SocketTimeoutException) {
                        val opened = session
                        if (opened == null || asked == MAX_ASKS) throw e
                        asked++
                        // 키를 다시 교환하는 중이면 보내는 쪽이 기다린다. 그 응답을 읽어야 하는 이 스레드가 함께 기다리면 안 된다.
                        thread(isDaemon = true) { runCatching { opened.sendKeepAliveMsg() } }
                    }
                }
            }
        }
    }

    /** 등록한 호스트 키 하나만 받아들인다. 등록한 것이 없으면 받은 키를 적어 두고 거절한다. */
    private class Pin(private val known: ByteArray?) : HostKeyRepository {
        @Volatile
        var offered: ByteArray? = null

        override fun check(host: String?, key: ByteArray): Int {
            offered = key
            return when {
                known == null -> HostKeyRepository.NOT_INCLUDED
                known.contentEquals(key) -> HostKeyRepository.OK
                else -> HostKeyRepository.CHANGED
            }
        }

        override fun add(hostkey: HostKey?, ui: UserInfo?) = Unit
        override fun remove(host: String?, type: String?) = Unit
        override fun remove(host: String?, type: String?, key: ByteArray?) = Unit
        override fun getKnownHostsRepositoryID() = "nodus"
        override fun getHostKey(): Array<HostKey> = emptyArray()
        override fun getHostKey(host: String?, type: String?): Array<HostKey> = emptyArray()
    }

    /** 서명을 Keystore에 맡긴다. 개인키는 이 클래스도 볼 수 없다. */
    private class KeystoreIdentity(private val key: SshKey, private val signature: Signature) : Identity {
        override fun setPassphrase(passphrase: ByteArray?) = true
        override fun getPublicKeyBlob() = key.blob

        /** JSch는 다른 예외를 삼키고 "Auth fail"로 바꾸므로, 서버의 거부와 구분되는 예외로 던진다. */
        override fun getSignature(data: ByteArray) = try {
            key.sign(data, signature)
        } catch (e: GeneralSecurityException) {
            throw ProviderException(e)
        }

        override fun getAlgName() = SshKey.TYPE
        override fun getName() = "nodus"
        override fun isEncrypted() = false
        override fun clear() = Unit
    }

    companion object {
        /** 응답 없는 연결을 끊기 전에 확인하는 횟수 */
        private const val MAX_ASKS = 2
        private const val RSA = "rsa-sha2-512,rsa-sha2-256"

        /** @param host 접속하려던 서버. Tailscale 주소인데 이 기기에서 꺼져 있으면 그렇게 알린다. */
        fun explain(e: Exception, host: String? = null): SshException = e as? SshException ?: SshException(
            if (host != null && Tailnet.isAddress(host) && isUnreachable(e) && TailnetState.connected() == false) Tailnet.offMessage() else describe(e),
            loginFailed = isLoginFailure(e),
        )

        /** 서버의 답을 받지 못한 오류인지 */
        private fun isUnreachable(e: Exception): Boolean {
            val causes = generateSequence<Throwable>(e) { it.cause }.take(5).toList()
            val message = causes.joinToString(" ") { it.message.orEmpty() }.lowercase()
            return causes.any { it is UnknownHostException } || listOf("unreach", "timeout", "timed out").any { it in message }
        }

        private fun isLoginFailure(e: Exception) = e is JSchException && e.message.orEmpty().startsWith("Auth ")

        private fun describe(e: Exception): String {
            val causes = generateSequence<Throwable>(e) { it.cause }.take(5).toList()
            val message = causes.joinToString(" ") { it.message.orEmpty() }
            return when {
                e is JSchChangedHostKeyException -> tr(
                    "서버의 호스트 키가 등록할 때와 다릅니다. 다른 서버가 끼어들었을 수 있어 접속하지 않았습니다. 서버를 다시 설치한 것이 맞다면 설정에서 삭제하고 다시 등록하세요.",
                    "The server's host key differs from the one you registered. Another server may be impersonating it, so no connection was made. If you reinstalled the server, delete it in Settings and register it again.",
                )
                e is JSchAlgoNegoFailException -> tr(
                    "서버와 공통으로 쓸 수 있는 암호화 방식이 없습니다. ECDSA 또는 RSA 호스트 키와 ecdh-sha2-nistp256 키 교환이 필요합니다.",
                    "There is no encryption method in common with the server. It needs an ECDSA or RSA host key and ecdh-sha2-nistp256 key exchange.",
                )
                isLoginFailure(e) -> tr(
                    "로그인이 거부되었습니다. 아이디와 비밀번호, 또는 서버에 등록된 공개키를 확인하세요. 2단계 인증을 요구하는 서버에는 접속할 수 없습니다.",
                    "Login was refused. Check your username and password, or the public key registered on the server. Servers that require two-factor authentication are not supported.",
                )
                causes.any { it is UnknownHostException } -> tr("서버 주소를 찾을 수 없습니다.", "Server address not found.")
                causes.any { it is ConnectException } && "refused" in message -> tr("연결이 거부되었습니다. sshd가 켜져 있는지와 포트를 확인하세요.", "Connection refused. Check that sshd is running and the port is correct.")
                "ENETUNREACH" in message || "EHOSTUNREACH" in message || "unreachable" in message -> tr(
                    "서버까지 가는 경로가 없습니다. Wi-Fi나 Tailscale 같은 VPN을 확인하세요.",
                    "No route to the server. Check your Wi-Fi or a VPN such as Tailscale.",
                )
                causes.any { it is GeneralSecurityException || it is ProviderException } -> tr(
                    "기기의 보안 저장소가 SSH 키의 서명을 거부했습니다. 다시 시도해 인증하세요.",
                    "The device's secure storage refused to sign with the SSH key. Try again and verify it is you.",
                )
                "timeout" in message.lowercase() || "timed out" in message.lowercase() -> tr(
                    "시간 안에 응답이 없습니다. 서버가 켜져 있는지, 밖이라면 Tailscale 같은 VPN이 켜져 있는지 확인하세요.",
                    "No response in time. Check that the server is on and, if you are away from home, that a VPN such as Tailscale is connected.",
                )
                "session is down" in message || "channel is down" in message ->
                    tr("서버와의 연결이 끊어졌습니다. 다시 시도하세요.", "The connection to the server was lost. Try again.")
                "invalid server's version string" in message || "connection is closed by foreign host" in message ->
                    tr("SSH 서버의 응답이 아니거나 서버가 연결을 끊었습니다. 포트를 확인하세요.", "This is not an SSH server, or it closed the connection. Check the port.")
                else -> message.trim().ifEmpty { e.javaClass.simpleName }
            }
        }
    }
}

/** 로그인한 연결 하나. 잠글 때까지 열어 두고 명령마다 채널만 새로 만든다. 여러 명령이 동시에 써도 된다. */
class SshLink internal constructor(private val session: Session, private val timeout: Int) {
    val alive: Boolean get() = session.isConnected && !broken && !closing

    /** 아직 끝나지 않은 명령의 수. 멈추는 중인 것도 센다. 종료 신호가 서버에 닿기 전에 끊으면 서버의 프로그램이 계속 돈다. */
    private var running = 0

    @Volatile
    private var closing = false

    /** 이상이 있어 새 명령에 쓰지 않을 연결인지 */
    @Volatile
    private var broken = false

    /** 연결을 끊는다. 끝나지 않은 명령이 있으면 모두 끝난 뒤에 끊는다. 통신이 필요하므로 화면 스레드에서 부르지 않는다. */
    fun close() {
        synchronized(this) {
            closing = true
            if (running > 0) return
        }
        session.disconnect()
    }

    /** 명령 하나가 끝났다. 끊기로 한 연결이면 마지막 명령이 끊는다. */
    private fun leave(call: Call) {
        call.over = true
        val last = synchronized(this) { --running == 0 && (closing || broken) }
        if (last) session.disconnect()
    }

    /** 공개키를 서버에 등록하고 폴더를 만든다. */
    suspend fun enroll(key: SshKey): SshEnrollment {
        currentCoroutineContext().ensureActive()
        // 중단해도 서버의 스크립트가 끝나기를 기다린다. 기다리지 않으면, 뒤이어 키를 지운 다음에 스크립트가 키를 넣을 수 있다.
        val done = withContext(NonCancellable) { execute(Ssh.ENROLL_SCRIPT, key.line) }
        if (done.code == Ssh.UNSAFE_FOLDER) throw unsafeFolder()
        if (done.code == Ssh.NO_TIMEOUT) throw SshException(tr("서버에 timeout 명령(coreutils)이 필요합니다.", "The server needs the timeout command (coreutils)."))
        val answer = done.ready ?: throw SshException(tr("서버에 공개키를 등록하지 못했습니다.", "Could not register the public key on the server.") + done.reason)
        return SshEnrollment(root = " uid=0 " in answer, gdb = "gdb=yes" in answer)
    }

    /** 서버에 무엇이 준비되어 있는지 본다. 아무것도 바꾸지 않는다. */
    suspend fun checkup(): ServerSetup.Checkup {
        val done = execute(ServerSetup.CHECK_SCRIPT, "")
        return ServerSetup.checkup(done.ready ?: throw SshException(tr("서버를 점검하지 못했습니다.", "Could not check the server.") + done.reason))
    }

    /** 읽기만 하는 보안 점검. 정해진 명령만 돌리고 아무것도 바꾸지 않는다. */
    suspend fun securityCheck(): ServerSetup.Security {
        val done = execute(ServerSetup.SECURITY_SCRIPT, "")
        return ServerSetup.security(done.ready ?: throw SshException(tr("서버를 점검하지 못했습니다.", "Could not check the server.") + done.reason))
    }

    /** 서버에서 공개키를 지운다. */
    suspend fun revoke(key: SshKey) {
        val done = execute(Ssh.REMOVE_SCRIPT, key.encoded)
        if (done.ready == null) throw SshException(tr("서버에서 공개키를 지우지 못했습니다.", "Could not remove the public key from the server.") + done.reason)
    }

    /**
     * ~/nodus에서 명령 하나를 실행하고 종료 코드를 돌려준다. 취소하면 서버의 프로그램도 멈춘다.
     * @param onOutput 받는 대로 부른다. 화면 스레드가 아니다.
     */
    suspend fun run(command: String, onOutput: (ByteArray) -> Unit): Int = run(command, Ssh.runScript(Ssh.TIME_LIMIT), MAX_BYTES, onOutput)

    /**
     * [run]과 같지만 시간 제한이 없다. 출력도 끝없이 쏟아져 모바일 데이터를 다 쓰는 일만 막는다.
     * @param part 있으면 ~/nodus가 아니라 그 안의 이 폴더에서 시작한다. 없으면 만든다.
     */
    suspend fun runFreely(command: String, part: String? = null, onOutput: (ByteArray) -> Unit): Int =
        run(command, Ssh.runScript(Ssh.NO_LIMIT, part), MAX_FREE_BYTES, onOutput)

    private suspend fun run(command: String, script: String, bytes: Int, onOutput: (ByteArray) -> Unit): Int {
        val done = execute(script, command, bytes, onOutput)
        return when {
            done.ready != null -> done.code
            done.code == Ssh.NO_FOLDER -> throw SshException(tr(
                "서버에 ~/${Ssh.FOLDER} 폴더가 없습니다. 폴더를 만들거나 서버를 다시 등록하세요.",
                "There is no ~/${Ssh.FOLDER} folder on the server. Create it or register the server again.",
            ))
            done.code == Ssh.UNSAFE_FOLDER -> throw unsafeFolder()
            done.code == Ssh.NO_PART -> throw SshException(tr(
                "~/${Ssh.FOLDER} 안에 조각이 쓸 폴더를 만들지 못했습니다. 디스크 공간과 권한을 확인하세요.",
                "Could not create a folder for this part inside ~/${Ssh.FOLDER}. Check the disk space and permissions.",
            ))
            else -> throw SshException(tr("서버에서 명령을 시작하지 못했습니다.", "Could not start the command on the server.") + done.reason)
        }
    }

    private fun unsafeFolder() = SshException(tr(
        "~/${Ssh.FOLDER}가 바로가기(심볼릭 링크)이거나 이 계정의 폴더가 아니라서 쓰지 않습니다.",
        "~/${Ssh.FOLDER} is a symbolic link or does not belong to this account, so it will not be used.",
    ))

    /** @property ready 스크립트가 준비를 마쳤다고 알린 줄. 거기까지 가지 못했으면 null이다. */
    private class Done(val code: Int, val ready: String?, private val errors: String) {
        val reason: String get() = errors.trim().take(300).let { if (it.isEmpty()) "" else "\n$it" }
    }

    private suspend fun execute(script: String, input: String, maxBytes: Int = MAX_BYTES, onOutput: (ByteArray) -> Unit = {}): Done {
        // 이미 중단했으면 서버에서 아무것도 시작하지 않는다.
        currentCoroutineContext().ensureActive()
        return start(script, input, maxBytes, onOutput)
    }

    /** 실행 중인 명령 하나 */
    private class Call {
        @Volatile
        var channel: ChannelExec? = null

        /** 서버가 실행 요청을 받아들였는지 */
        @Volatile
        var accepted = false

        /** 서버의 스크립트가 입력을 다 읽고 돌기 시작했는지 */
        @Volatile
        var begun = false

        @Volatile
        var over = false
    }

    private suspend fun start(script: String, input: String, maxBytes: Int, onOutput: (ByteArray) -> Unit): Done = suspendCancellableCoroutine { result ->
        val io = CoroutineScope(Dispatchers.IO)
        val call = Call()
        synchronized(this) { running++ }
        io.launch {
            try {
                if (!result.isActive) return@launch leave(call) // 시작하기 전에 중단했다.
                val channel = session.openChannel("exec") as ChannelExec
                call.channel = channel
                val done = try {
                    read(call, channel, script, input, maxBytes, onOutput)
                } finally {
                    channel.disconnect()
                }
                leave(call)
                result.resume(done)
            } catch (e: Exception) {
                val problem = when {
                    e is SshException -> e // 한도를 넘겨 멈췄다. 연결은 온전하다.
                    refused(call.channel) -> SshException(tr(
                        "서버가 이 연결에서 명령을 더 동시에 실행하게 해 주지 않습니다. 동시에 실행할 조각을 줄이거나 서버의 sshd 설정에서 MaxSessions를 늘리세요.",
                        "The server does not allow more commands at the same time on this connection. Run fewer parts at a time, or raise MaxSessions in the server's sshd settings.",
                    ))
                    else -> {
                        broken = true // 연결이 온전한지 알 수 없으므로 이어 쓰지 않는다.
                        SshClient.explain(e)
                    }
                }
                leave(call)
                result.resumeWithException(problem)
            }
        }
        result.invokeOnCancellation {
            io.launch {
                if (stop(call)) return@launch
                broken = true
                call.channel?.disconnect()
            }
        }
    }

    /** 서버가 채널을 열어 주지 않았는지. JSch는 거절한 이유의 번호(RFC 4254 5.1절)를 종료 코드 자리에 적는다. */
    private fun refused(channel: ChannelExec?) = channel != null && session.isConnected && channel.exitStatus > 0

    /**
     * 서버의 프로그램을 멈추고 끝날 때까지 기다린다. 연결을 끊기만 하면 제한 시간까지 계속 돈다.
     * @return 끝났는지. 신호를 받지 않는 옛 서버이거나 통신이 끊겼으면 false다.
     */
    private fun stop(call: Call): Boolean {
        var sent = false
        var deadline: Long? = null
        while (!call.over) {
            if (call.begun && !sent) {
                sent = true
                deadline = System.nanoTime() + STOP_WAIT
                runCatching { call.channel?.terminate() }
            } else if (call.accepted && deadline == null) {
                // 입력을 보내는 중에 프로그램이 끝나면 남은 입력이 닫힌 채널로 간다. 시작한 것을 확인할 때까지 기다린다.
                deadline = System.nanoTime() + STOP_WAIT
            }
            if (deadline != null && System.nanoTime() - deadline > 0) return false
            Thread.sleep(20)
        }
        return true
    }

    /** [input]은 표준 입력으로 보낸다. 준비를 알리는 줄까지는 결과에 넣지 않는다. */
    private fun read(call: Call, channel: ChannelExec, script: String, input: String, maxBytes: Int, onOutput: (ByteArray) -> Unit): Done {
        channel.setCommand(script)
        channel.setInputStream(input.toByteArray().inputStream())
        val errors = Capped()
        channel.setErrStream(errors)
        val stream = channel.inputStream
        channel.connect(timeout)
        call.accepted = true
        val head = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var ready: String? = null
        var received = 0
        while (true) {
            val count = stream.read(buffer)
            if (count < 0) break
            received += count
            if (ready != null) {
                onOutput(buffer.copyOf(count))
            } else {
                head.write(buffer, 0, count)
                // 바이트와 글자가 하나씩 짝이 맞는 문자표로 찾는다.
                val text = head.toString(Charsets.ISO_8859_1.name())
                val mark = readyLine.find(text)
                if (mark != null) {
                    ready = mark.groupValues[1]
                    call.begun = true
                    val rest = text.substring(mark.range.last + 1)
                    if (rest.isNotEmpty()) onOutput(rest.toByteArray(Charsets.ISO_8859_1))
                }
            }
            // 준비를 알리기 전의 글은 명령의 출력이 아니다. 끝없이 보내는 서버 때문에 메모리가 바닥나지 않게 한다.
            val limit = if (ready == null) MAX_BYTES else maxBytes
            if (received > limit) {
                // 신호에 대한 서버의 응답을 받으려면 밀린 출력을 계속 읽어야 한다. 읽은 것은 버린다.
                thread { if (!stop(call)) channel.disconnect() }
                runCatching { while (stream.read(buffer) >= 0) continue }
                throw SshException(tr("출력이 ${limit / 1024 / 1024}MB를 넘어 중단했습니다.", "Stopped: the output went over ${limit / 1024 / 1024} MB."))
            }
        }
        // 종료 코드는 출력이 끝난 뒤에 따로 온다.
        val deadline = System.nanoTime() + 5_000_000_000
        while (!channel.isClosed && System.nanoTime() < deadline) Thread.sleep(10)
        // 연결이 끊기면 JSch는 채널을 먼저 닫고 나서 연결이 끊겼다고 표시한다. 바로 확인하면 잘린 출력을 다 받은 것으로 잘못 안다.
        val settled = System.nanoTime() + LOST_WAIT
        while (channel.exitStatus < 0 && channel.exitSignal == null && session.isConnected && System.nanoTime() < settled) Thread.sleep(10)
        if (channel.exitStatus < 0 && !session.isConnected) throw SshException(tr("실행 중에 연결이 끊어졌습니다.", "The connection was lost while the command was running."))
        return Done(channel.exitStatus, ready, errors.toString())
    }

    /** 처음 4KB만 남긴다. */
    private class Capped : ByteArrayOutputStream() {
        override fun write(b: ByteArray, off: Int, len: Int) = super.write(b, off, minOf(len, 4096 - count))
        override fun write(b: Int) {
            if (count < 4096) super.write(b)
        }
    }

    private companion object {
        const val MAX_BYTES = 1024 * 1024
        const val MAX_FREE_BYTES = 100 * 1024 * 1024
        const val STOP_WAIT = 3_000_000_000L
        const val LOST_WAIT = 2_000_000_000L
        val readyLine = Regex("(?:^|\n)(${Ssh.READY}[^\n]*)\n")
    }
}
