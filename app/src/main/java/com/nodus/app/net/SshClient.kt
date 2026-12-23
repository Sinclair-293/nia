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
import com.jcraft.jsch.UserInfo
import com.nodus.app.data.SshKey
import com.nodus.app.data.SshServer
import com.nodus.app.logic.Ssh
import com.nodus.app.tr
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.ConnectException
import java.net.UnknownHostException
import java.util.Base64
import kotlin.concurrent.thread
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine

/** 사용자에게 그대로 보여 줄 수 있는 SSH 오류 */
class SshException(message: String, val loginFailed: Boolean = false) : IOException(message)

/** 등록하면서 알게 된 서버의 상태 */
data class SshEnrollment(val root: Boolean, val gdb: Boolean)

/** 명령마다 새로 접속하고 끝나면 끊는다. 호스트 키가 등록한 것과 다르면 로그인하기 전에 멈춘다. */
class SshClient(private val connectTimeout: Int = 10_000) {
    /** 로그인하지 않고 서버의 호스트 키만 받아 온다. */
    suspend fun findHostKey(host: String, port: Int, user: String): SshServer {
        val pin = Pin(null)
        val server = SshServer(host, port, user)
        return blocking(session(server, pin)) { link ->
            try {
                link.session.connect(connectTimeout)
            } catch (_: JSchUnknownHostKeyException) {
                // 확인한 적 없는 키라 여기서 멈춘다. 비밀번호는 아직 보내지 않았다.
            }
            val key = pin.offered ?: throw IOException("no host key")
            server.copy(hostKeyType = HostKey(host, key).type, hostKey = Base64.getEncoder().encodeToString(key))
        }
    }

    /** 공개키를 서버에 등록하고 폴더를 만든 뒤, 그 키로 로그인되는지 확인한다. [password]가 비어 있으면 이미 등록한 키로 로그인한다. */
    suspend fun enroll(server: SshServer, key: SshKey, password: String): SshEnrollment {
        val answer = login(server, key, password) { link ->
            val done = execute(link, Ssh.ENROLL_SCRIPT, key.line)
            if (done.code == Ssh.UNSAFE_FOLDER) throw unsafeFolder()
            if (done.code == Ssh.NO_TIMEOUT) throw SshException(tr("서버에 timeout 명령(coreutils)이 필요합니다.", "The server needs the timeout command (coreutils)."))
            done.ready ?: throw SshException(tr("서버에 공개키를 등록하지 못했습니다.", "Could not register the public key on the server.") + done.reason)
        }
        if (password.isNotEmpty()) {
            try {
                login(server, key, "") { }
            } catch (e: SshException) {
                runCatching { revoke(server, key, password) } // 쓰지 못할 키를 남겨 두지 않는다.
                if (!e.loginFailed) throw e
                throw SshException(tr(
                    "비밀번호로는 로그인했지만 SSH 키로는 할 수 없습니다. 서버의 sshd 설정에서 PubkeyAuthentication이 켜져 있는지 확인하세요.",
                    "The password worked, but the SSH key did not. Check that PubkeyAuthentication is enabled in the server's sshd settings.",
                ))
            }
        }
        return SshEnrollment(root = " uid=0 " in answer, gdb = "gdb=yes" in answer)
    }

    /** 서버에서 이 앱의 공개키를 지운다. */
    suspend fun revoke(server: SshServer, key: SshKey, password: String = "") = login(server, key, password) { link ->
        val done = execute(link, Ssh.REMOVE_SCRIPT, key.encoded)
        if (done.ready == null) throw SshException(tr("서버에서 공개키를 지우지 못했습니다.", "Could not remove the public key from the server.") + done.reason)
    }

    /**
     * ~/nodus에서 명령 하나를 실행하고 종료 코드를 돌려준다. 취소하면 서버의 프로그램도 멈춘다.
     * @param onOutput 받는 대로 부른다. 화면 스레드가 아니다.
     */
    suspend fun run(server: SshServer, key: SshKey, command: String, onOutput: (ByteArray) -> Unit): Int = login(server, key, "") { link ->
        val done = execute(link, Ssh.RUN_SCRIPT, command, onOutput)
        when {
            done.ready != null -> done.code
            done.code == Ssh.NO_FOLDER -> throw SshException(tr(
                "서버에 ~/${Ssh.FOLDER} 폴더가 없습니다. 폴더를 만들거나 서버를 다시 등록하세요.",
                "There is no ~/${Ssh.FOLDER} folder on the server. Create it or register the server again.",
            ))
            done.code == Ssh.UNSAFE_FOLDER -> throw unsafeFolder()
            else -> throw SshException(tr("서버에서 명령을 시작하지 못했습니다.", "Could not start the command on the server.") + done.reason)
        }
    }

    private fun unsafeFolder() = SshException(tr(
        "~/${Ssh.FOLDER}가 바로가기(심볼릭 링크)이거나 이 계정의 폴더가 아니라서 쓰지 않습니다.",
        "~/${Ssh.FOLDER} is a symbolic link or does not belong to this account, so it will not be used.",
    ))

    private suspend fun <T> login(server: SshServer, key: SshKey, password: String, work: (Link) -> T): T {
        val session = session(server, Pin(Base64.getDecoder().decode(server.hostKey)), if (password.isEmpty()) key else null)
        session.setConfig("server_host_key", if (server.hostKeyType == "ssh-rsa") RSA else server.hostKeyType)
        if (password.isEmpty()) {
            session.setConfig("PreferredAuthentications", "publickey")
        } else {
            session.setConfig("PreferredAuthentications", "password,keyboard-interactive")
            session.setPassword(password.toByteArray())
        }
        return blocking(session) {
            it.session.connect(connectTimeout)
            work(it)
        }
    }

    private fun session(server: SshServer, pin: Pin, key: SshKey? = null): Session {
        val jsch = JSch()
        if (key != null) jsch.addIdentity(KeystoreIdentity(key), null)
        return jsch.getSession(server.user, server.host, server.port).apply {
            hostKeyRepository = pin
            // 안드로이드에 들어 있는 암호화 구현만 쓴다. CBC와 SHA-1은 받지 않는다.
            setConfig("StrictHostKeyChecking", "yes")
            setConfig("kex", "ecdh-sha2-nistp256,ecdh-sha2-nistp384,ecdh-sha2-nistp521,diffie-hellman-group16-sha512,diffie-hellman-group14-sha256")
            setConfig("server_host_key", "ecdsa-sha2-nistp256,ecdsa-sha2-nistp384,ecdsa-sha2-nistp521,$RSA")
            setConfig("PubkeyAcceptedAlgorithms", SshKey.TYPE)
            for (way in listOf("c2s", "s2c")) {
                setConfig("cipher.$way", "aes256-gcm@openssh.com,aes128-gcm@openssh.com,aes256-ctr,aes128-ctr")
                setConfig("mac.$way", "hmac-sha2-256-etm@openssh.com,hmac-sha2-512-etm@openssh.com,hmac-sha2-256,hmac-sha2-512")
                setConfig("compression.$way", "none")
            }
            // 출력이 없는 동안에도 연결이 살아 있는지 확인한다.
            serverAliveInterval = 10_000
            serverAliveCountMax = 2
        }
    }

    /** 연결 하나와 거기서 실행 중인 명령 */
    private class Link(val session: Session) {
        @Volatile
        var channel: ChannelExec? = null

        /** 연결을 끊기만 하면 서버의 프로그램은 제한 시간까지 계속 돈다. 신호를 받지 않는 옛 서버에서는 그 제한 시간이 멈춘다. */
        fun stop() {
            runCatching { channel?.sendSignal("TERM") }
            session.disconnect()
        }
    }

    /** @property ready 스크립트가 준비를 마쳤다고 알린 줄. 거기까지 가지 못했으면 null이다. */
    private class Done(val code: Int, val ready: String?, private val errors: String) {
        val reason: String get() = errors.trim().take(300).let { if (it.isEmpty()) "" else "\n$it" }
    }

    /** [input]은 표준 입력으로 보낸다. 준비를 알리는 줄까지는 결과에 넣지 않는다. */
    private fun execute(link: Link, script: String, input: String, onOutput: (ByteArray) -> Unit = {}): Done {
        val channel = link.session.openChannel("exec") as ChannelExec
        link.channel = channel
        channel.setCommand(script)
        channel.setInputStream(input.toByteArray().inputStream())
        val errors = Capped()
        channel.setErrStream(errors)
        val stream = channel.inputStream
        channel.connect(connectTimeout)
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
                val mark = readyLine.find(text) ?: continue
                ready = mark.groupValues[1]
                val rest = text.substring(mark.range.last + 1)
                if (rest.isNotEmpty()) onOutput(rest.toByteArray(Charsets.ISO_8859_1))
            }
            if (received > MAX_BYTES) {
                // 신호에 대한 서버의 응답을 받으려면 밀린 출력을 계속 읽어야 한다. 읽은 것은 버린다.
                thread { link.stop() }
                runCatching { while (stream.read(buffer) >= 0) Unit }
                throw SshException(tr("출력이 ${MAX_BYTES / 1024 / 1024}MB를 넘어 중단했습니다.", "Stopped: the output went over ${MAX_BYTES / 1024 / 1024} MB."))
            }
        }
        // 종료 코드는 출력이 끝난 뒤에 따로 온다.
        val deadline = System.nanoTime() + 5_000_000_000
        while (!channel.isClosed && System.nanoTime() < deadline) Thread.sleep(10)
        if (channel.exitStatus < 0 && !link.session.isConnected) throw SshException(tr("실행 중에 연결이 끊어졌습니다.", "The connection was lost while the command was running."))
        return Done(channel.exitStatus, ready, errors.toString())
    }

    /** 다른 스레드에서 실행하고, 취소하면 연결을 닫아 멈춰 있던 읽기도 바로 끝낸다. */
    private suspend fun <T> blocking(session: Session, work: (Link) -> T): T = suspendCancellableCoroutine { result ->
        val link = Link(session)
        val io = CoroutineScope(Dispatchers.IO)
        io.launch {
            try {
                val value = work(link)
                session.disconnect()
                result.resume(value)
            } catch (e: Exception) {
                session.disconnect()
                result.resumeWithException(if (e is SshException) e else SshException(describe(e), loginFailed = isLoginFailure(e)))
            }
        }
        result.invokeOnCancellation { io.launch { link.stop() } }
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
    private class KeystoreIdentity(private val key: SshKey) : Identity {
        override fun setPassphrase(passphrase: ByteArray?) = true
        override fun getPublicKeyBlob() = key.blob
        override fun getSignature(data: ByteArray) = key.sign(data)
        override fun getAlgName() = SshKey.TYPE
        override fun getName() = "nodus"
        override fun isEncrypted() = false
        override fun clear() = Unit
    }

    /** 처음 4KB만 남긴다. */
    private class Capped : ByteArrayOutputStream() {
        override fun write(b: ByteArray, off: Int, len: Int) = super.write(b, off, minOf(len, 4096 - count))
        override fun write(b: Int) {
            if (count < 4096) super.write(b)
        }
    }

    companion object {
        const val MAX_BYTES = 1024 * 1024
        private const val RSA = "rsa-sha2-512,rsa-sha2-256"
        private val readyLine = Regex("(?:^|\n)(${Ssh.READY}[^\n]*)\n")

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
                "timeout" in message.lowercase() || "timed out" in message.lowercase() -> tr(
                    "시간 안에 응답이 없습니다. 서버가 켜져 있는지, 밖이라면 Tailscale 같은 VPN이 켜져 있는지 확인하세요.",
                    "No response in time. Check that the server is on and, if you are away from home, that a VPN such as Tailscale is connected.",
                )
                "invalid server's version string" in message || "connection is closed by foreign host" in message ->
                    tr("SSH 서버의 응답이 아니거나 서버가 연결을 끊었습니다. 포트를 확인하세요.", "This is not an SSH server, or it closed the connection. Check the port.")
                else -> message.trim().ifEmpty { e.javaClass.simpleName }
            }
        }
    }
}
