package com.nodus.app.state

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nodus.app.Alert
import com.nodus.app.data.ChatMessage
import com.nodus.app.data.Role
import com.nodus.app.data.SshKeys
import com.nodus.app.data.SshServer
import com.nodus.app.logic.Excerpt
import com.nodus.app.logic.Netcat
import com.nodus.app.logic.Ssh
import com.nodus.app.net.SshClient
import com.nodus.app.net.SshException
import com.nodus.app.tr
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.ProviderException
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** SSH 서버 등록과 명령 실행. 켜져 있지 않으면 아무 데도 접속하지 않는다. */
class SshState(
    private val scope: CoroutineScope,
    private val config: SettingsState,
    private val chats: Conversations,
    private val show: (Alert) -> Unit,
    private val keys: SshKeys = SshKeys.device(),
) {
    private val client = SshClient()
    private var job: Job? = null

    /** 서버에 접속해 등록하거나 삭제하는 중인지 */
    var working by mutableStateOf(false)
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
        val server = offered ?: return
        val secret = password
        cancel()
        work {
            val key = keyStore { load() ?: create() }
            val result = try {
                client.enroll(server, key, secret)
            } catch (e: SshException) {
                if (secret.isEmpty() && e.loginFailed) {
                    manualLine = key.line
                    return@work
                }
                throw e
            }
            config.update { it.copy(ssh = server) }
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
    }

    /** 등록하던 일을 멈춘다. */
    fun stop() {
        job?.cancel()
        clear()
    }

    /** 서버에서 공개키를 지우고 이 기기의 정보도 지운다. 서버에 닿지 않아도 기기에서는 지운다. */
    fun remove() {
        val server = config.settings.ssh ?: return
        work {
            val failure = try {
                val key = keyStore { load() }
                if (key != null) client.revoke(server, key)
                null
            } catch (e: IOException) {
                e.message
            }
            keyStore { delete() }
            config.update { it.copy(ssh = null) }
            if (failure != null) show(Alert(tr(
                "기기에서는 삭제했지만 서버의 공개키는 지우지 못했습니다. 개인키가 없어져 더는 쓸 수 없는 키입니다. 지우려면 서버의 ~/.ssh/authorized_keys에서 nodus로 끝나는 줄을 삭제하세요.\n\n$failure",
                "Deleted from this device, but the public key is still on the server. It can no longer be used because the private key is gone. To remove it, delete the line ending in nodus from ~/.ssh/authorized_keys on the server.\n\n$failure",
            )))
        }
    }

    private fun work(action: suspend () -> Unit) {
        if (job?.isActive == true) return
        working = true
        error = null
        job = scope.launch {
            try {
                action()
            } catch (e: IOException) {
                error = e.message
            } finally {
                working = false
            }
        }
    }

    /** Keystore는 기기에 따라 오래 걸리고, 잘못되면 두 종류의 예외 중 하나를 낸다. */
    private suspend fun <T> keyStore(action: SshKeys.() -> T): T = withContext(Dispatchers.IO) {
        fun fail(e: Exception): Nothing = throw SshException(tr(
            "기기의 보안 저장소에서 SSH 키를 쓸 수 없습니다: ${e.message}",
            "The SSH key in the device's secure storage cannot be used: ${e.message}",
        ))
        try {
            keys.action()
        } catch (e: GeneralSecurityException) {
            fail(e)
        } catch (e: ProviderException) {
            fail(e)
        }
    }

    // ---- 명령 실행 ----

    /** 실행하는 동안의 상태를 담을 메시지 */
    fun placeholder(command: String) = ChatMessage(role = Role.NOTICE, content = Ssh.report(command, "", Netcat.RUNNING))

    /** 명령을 실행하고 결과를 [messageId]에 적는다. 서버의 프로그램이 끝까지 돌았으면 true. */
    suspend fun run(sessionId: String, messageId: String, server: SshServer, command: String): Boolean = coroutineScope {
        val output = Excerpt()
        val start = System.nanoTime()
        var status = Netcat.RUNNING
        var shown = 0L
        fun report() {
            shown = output.total
            val content = Ssh.report(command, output.text(), status)
            chats.replaceMessage(sessionId, messageId) { it.copy(content = content) }
        }
        val painter = launch {
            while (true) {
                delay(300)
                if (output.total != shown) report()
            }
        }
        try {
            val key = keyStore { load() }
                ?: throw SshException(tr("SSH 키가 없습니다. 설정에서 서버를 다시 등록하세요.", "The SSH key is missing. Register the server again in Settings."))
            val code = client.run(server, key, command, output::add)
            status = Ssh.exitStatus(code, String.format(Locale.US, "%.1f", (System.nanoTime() - start) / 1e9))
            true
        } catch (e: CancellationException) {
            status = tr(ChatMessage.STOPPED, "Stopped")
            throw e
        } catch (e: IOException) {
            status = Ssh.errorStatus(e.message.orEmpty())
            false
        } finally {
            painter.cancel()
            report()
        }
    }
}
