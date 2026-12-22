package com.nodus.app.net

import com.nodus.app.tr
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

sealed interface TcpEvent {
    data class Connected(val address: String, val millis: Long) : TcpEvent
    data object Sent : TcpEvent
    class Data(val bytes: ByteArray) : TcpEvent
    data class End(val reason: String) : TcpEvent
}

/** 표준 소켓으로 한 번 보내고, 서버가 닫거나 조용해질 때까지 받는다. */
class TcpClient(private val timeout: Int = 3000, private val total: Long = 30_000) {
    /** 수집을 취소하면 소켓을 닫아, 멈춰 있던 연결과 읽기도 바로 끝난다. */
    fun exchange(host: String, port: Int, payload: ByteArray): Flow<TcpEvent> = callbackFlow {
        val socket = Socket()
        val connected = AtomicBoolean()
        // 이름 조회(DNS)에는 제한 시간을 걸 수 없으므로 연결까지 걸린 전체 시간을 따로 잰다.
        val timer = launch {
            delay(timeout.toLong())
            if (!connected.get()) close(SocketTimeoutException(tr(
                "${timeout / 1000}초 안에 연결하지 못했습니다.",
                "Could not connect within ${timeout / 1000} seconds.",
            )))
            delay(total - timeout)
            trySend(TcpEvent.End(tr("최대 시간 ${total / 1000}초가 지나 연결 종료", "Connection closed: ${total / 1000}-second time limit reached")))
            close()
        }
        // 이름 조회는 중간에 멈출 수 없어, 취소가 그것을 기다리지 않도록 별도 범위에서 실행한다.
        CoroutineScope(Dispatchers.IO).launch {
            try {
                socket.use {
                    val start = System.nanoTime()
                    val address = InetSocketAddress(host, port)
                    if (address.isUnresolved) throw UnknownHostException(tr("호스트를 찾을 수 없습니다: $host", "Host not found: $host"))
                    it.connect(address, timeout)
                    connected.set(true)
                    it.soTimeout = timeout
                    val ip = address.address.hostAddress.orEmpty()
                    trySendBlocking(TcpEvent.Connected(if (':' in ip) "[$ip]:$port" else "$ip:$port", (System.nanoTime() - start) / 1_000_000))
                    if (payload.isNotEmpty()) it.getOutputStream().write(payload)
                    trySendBlocking(TcpEvent.Sent)
                    trySendBlocking(TcpEvent.End(receive(it) { bytes -> trySendBlocking(TcpEvent.Data(bytes)) }))
                }
                close()
            } catch (e: IOException) {
                // 사용자가 중단해 소켓을 닫았을 때 나는 오류는 통신 오류가 아니다.
                if (this@callbackFlow.isActive) close(e)
            } catch (e: RuntimeException) {
                if (this@callbackFlow.isActive) close(IOException(e.message, e))
            }
        }
        awaitClose {
            timer.cancel()
            socket.close()
        }
    }

    private fun receive(socket: Socket, emit: (ByteArray) -> Unit): String {
        val input = socket.getInputStream()
        val buffer = ByteArray(8192)
        var received = 0
        while (received < MAX_BYTES) {
            val count = try {
                input.read(buffer, 0, minOf(buffer.size, MAX_BYTES - received))
            } catch (_: SocketTimeoutException) {
                return tr("${timeout / 1000}초 동안 수신 데이터가 없어 연결 종료", "Connection closed: no data received for ${timeout / 1000} seconds")
            }
            if (count < 0) return tr("서버가 연결을 종료함", "The server closed the connection")
            received += count
            emit(buffer.copyOf(count))
        }
        return tr("${MAX_BYTES / 1024}KB를 수신해 연결 종료", "Connection closed: received ${MAX_BYTES / 1024} KB")
    }

    companion object {
        const val MAX_BYTES = 64 * 1024

        fun describe(e: IOException): String {
            val message = e.message.orEmpty()
            return when {
                "refused" in message || "ECONNREFUSED" in message -> tr("연결이 거부되었습니다. 포트가 닫혀 있습니다.", "Connection refused. The port is closed.")
                "ENETUNREACH" in message || "EHOSTUNREACH" in message -> tr(
                    "호스트까지 가는 경로가 없습니다. Wi-Fi나 VPN을 확인하세요.",
                    "No route to the host. Check your Wi-Fi or VPN.",
                )
                "reset" in message || "ECONNRESET" in message -> tr("서버가 연결을 강제로 끊었습니다 (RST).", "The server reset the connection (RST).")
                e is SocketTimeoutException && "연결하지" !in message && "Could not connect" !in message -> tr("연결 시간이 초과되었습니다.", "The connection timed out.")
                else -> message.ifEmpty { e.javaClass.simpleName }
            }
        }
    }
}
