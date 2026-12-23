package com.nodus.app.state

import com.nodus.app.data.ChatMessage
import com.nodus.app.data.Role
import com.nodus.app.logic.NcCommand
import com.nodus.app.logic.Netcat
import com.nodus.app.net.TcpClient
import com.nodus.app.net.TcpEvent
import com.nodus.app.tr
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** /nc 명령을 실행한다. API를 쓰지 않고 기기에서 바로 연결하고, 받는 대로 대화에 보여 준다. */
class NetcatRunner(private val chats: Conversations) {
    private val tcp = TcpClient()

    /** 연결하는 동안의 상태를 담을 안내 버블 */
    fun placeholder(command: String) =
        ChatMessage(role = Role.NOTICE, content = Netcat.report(command, null, null, ByteArray(0), Netcat.RUNNING))

    suspend fun run(sessionId: String, messageId: String, command: String, request: NcCommand.Request): Unit = coroutineScope {
        val received = ByteArrayOutputStream()
        var connection: String? = null
        var sent: ByteArray? = null
        val running = Netcat.RUNNING
        var status = running
        var changed = false
        fun show() {
            changed = false
            val content = Netcat.report(command, connection, sent, received.toByteArray(), status)
            chats.replaceMessage(sessionId, messageId) { it.copy(content = content) }
        }
        // 서버가 한 바이트씩 보내도 화면은 0.1초에 한 번만 다시 그린다.
        val painter = launch {
            while (true) {
                delay(100)
                if (changed) show()
            }
        }
        try {
            tcp.exchange(request.host, request.port, request.payload).collect { event ->
                when (event) {
                    is TcpEvent.Connected -> connection = "${event.address} (${event.millis}ms)"
                    is TcpEvent.Sent -> sent = request.payload
                    is TcpEvent.Data -> received.write(event.bytes)
                    is TcpEvent.End -> status = event.reason
                }
                changed = event !is TcpEvent.End
            }
            if (status == running) status = tr("연결 종료", "Connection closed")
        } catch (e: CancellationException) {
            status = tr(ChatMessage.STOPPED, "Stopped")
            throw e
        } catch (e: IOException) {
            status = tr("오류: ${TcpClient.describe(e)}", "Error: ${TcpClient.describe(e)}")
        } finally {
            painter.cancel()
            show()
        }
    }
}
