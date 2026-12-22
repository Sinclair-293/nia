package com.nodus.app

import com.google.gson.JsonParser
import com.nodus.app.data.Backup
import com.nodus.app.data.ChatMessage
import com.nodus.app.data.ChatSession
import com.nodus.app.data.ModelInfo
import com.nodus.app.data.PriceRule
import com.nodus.app.data.Role
import com.nodus.app.logic.Bpe
import com.nodus.app.logic.NcCommand
import com.nodus.app.logic.Netcat
import com.nodus.app.logic.OcrLine
import com.nodus.app.logic.SpendPlanner
import com.nodus.app.logic.calibrate
import com.nodus.app.logic.hasHangul
import com.nodus.app.logic.layoutOcr
import com.nodus.app.logic.priceRuleLabel
import com.nodus.app.logic.rate
import com.nodus.app.logic.searchModels
import com.nodus.app.net.TcpClient
import com.nodus.app.net.TcpEvent
import com.nodus.app.net.parseModels
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.time.ZonedDateTime
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolsTest {
    // ---- 토크나이저 ----

    /** 정답은 js-tiktoken 1.0.21의 o200k_base로 만들었다. */
    @Test
    fun countsTokensLikeTheReference() {
        val bpe = Bpe(File("src/main/assets/o200k_base.bin").readBytes())
        val cases = JsonParser.parseString(javaClass.getResource("/o200k_cases.json")!!.readText()).asJsonArray
        assertTrue(cases.size() >= 15)
        for (case in cases.map { it.asJsonObject }) {
            val text = case["t"].asString
            assertEquals(text.take(60), case["n"].asInt, bpe.count(text))
        }
    }

    @Test
    fun countsHugeInputQuickly() {
        val bpe = Bpe(File("src/main/assets/o200k_base.bin").readBytes())
        val start = System.nanoTime()
        assertTrue(bpe.count("A".repeat(300_000)) > 0)
        assertTrue(bpe.count("가".repeat(300_000)) > 0)
        assertTrue(bpe.count(" ".repeat(300_000)) > 0)
        assertTrue(bpe.count("=".repeat(300_000)) > 0)
        assertTrue((System.nanoTime() - start) / 1e9 < 20)
    }

    @Test
    fun calibratesFromServerCounts() {
        assertEquals(1.2, calibrate(null, 1000, 1200)!!, 1e-9)
        assertEquals(1.1, calibrate(1.2, 1000, 1000)!!, 1e-9)
        assertEquals(1.2, calibrate(1.2, 20, 90)!!, 1e-9)
        assertNull(calibrate(null, 1000, 0))
    }

    // ---- 가격 ----

    @Test
    fun picksPriceByLengthAndTime() {
        val model = ModelInfo(
            id = "a/b", promptPrice = 1e-6, completionPrice = 2e-6,
            priceRules = listOf(
                PriceRule(minTokens = 200_000, prompt = 2e-6, completion = 3e-6),
                PriceRule(days = listOf("saturday"), prompt = 5e-7, completion = 1e-6),
                PriceRule(days = listOf("monday"), start = 1500, end = 100, prompt = 4e-7, completion = 9e-7),
            ),
        )
        val tuesday = ZonedDateTime.parse("2026-12-22T12:00:00Z")
        assertEquals(1e-6 to 2e-6, model.rate(199_999, tuesday))
        assertEquals(1e-6 to 2e-6, model.rate(200_000, tuesday))
        assertEquals(2e-6 to 3e-6, model.rate(200_001, tuesday))
        // 입력 길이 조건이 시간 조건보다 우선한다.
        assertEquals(2e-6 to 3e-6, model.rate(200_001, ZonedDateTime.parse("2026-12-19T08:00:00Z")))
        // 한국 시간 일요일 오전 8시는 UTC로 토요일이다.
        assertEquals(5e-7 to 1e-6, model.rate(10, ZonedDateTime.parse("2026-12-20T08:00:00+09:00")))
        assertEquals(4e-7 to 9e-7, model.rate(10, ZonedDateTime.parse("2026-12-21T00:59:00Z")))
        assertEquals(1e-6 to 2e-6, model.rate(10, ZonedDateTime.parse("2026-12-21T01:00:00Z")))
        assertEquals(4e-7 to 9e-7, model.rate(10, ZonedDateTime.parse("2026-12-21T15:00:00Z")))
        assertNull(ModelInfo(id = "x").rate(1, tuesday))
        assertEquals("입력 200K 토큰 초과 $2.00 / $3.00 · 시간대·요일별 요금 상이", priceRuleLabel(model))
        assertNull(priceRuleLabel(ModelInfo()))
    }

    /** 규칙에 없는 가격은 기본 가격을 따르고, 시간 조건이 겹치면 뒤에 적힌 것이 이긴다. */
    @Test
    fun followsDocumentedOverrideOrder() {
        val model = parseModels(
            """{"data":[{"id":"a/b","pricing":{"prompt":"0.000001","completion":"0.000002","overrides":[
            {"utc_days":["tuesday"],"prompt":"0.000003"},
            {"utc_start":1000,"utc_end":1300,"completion":"0.000005"},
            {"min_prompt_tokens":100,"prompt":"0.000009"}]}}]}""",
        ).single()
        assertEquals(1e-6 to 5e-6, model.rate(0, ZonedDateTime.parse("2026-12-22T12:00:00Z")))
        assertEquals(3e-6 to 2e-6, model.rate(0, ZonedDateTime.parse("2026-12-22T13:00:00Z")))
        assertEquals(9e-6 to 2e-6, model.rate(101, ZonedDateTime.parse("2026-12-22T12:00:00Z")))
    }

    /** 어림값이 구간 경계 바로 아래면 실제로는 비싼 구간일 수 있으므로 비싼 쪽으로 계획한다. */
    @Test
    fun plansForTheHigherTierNearTheBoundary() {
        val model = ModelInfo(id = "a/b", promptPrice = 1e-6, completionPrice = 1e-6, priceRules = listOf(PriceRule(minTokens = 1000, prompt = 1e-6, completion = 1e-3)))
        assertEquals(SpendPlanner.Plan.Insufficient, SpendPlanner.plan(4000, listOf(model), 900, 0.1))
        assertEquals(SpendPlanner.Plan.Send(4000, false), SpendPlanner.plan(4000, listOf(model), 800, 0.1))
    }

    @Test
    fun sortsNewestFirstButKeepsUnusableLast() {
        val models = listOf(
            ModelInfo(id = "a/old", created = 1), ModelInfo(id = "a/locked", created = 9, restricted = true),
            ModelInfo(id = "a/new", created = 5), ModelInfo(id = "a/img", created = 10, chat = false),
        )
        assertEquals(listOf("a/new", "a/old", "a/locked", "a/img"), searchModels(models, "", newest = true).map { it.id })
        assertEquals(listOf("a/old", "a/new", "a/locked", "a/img"), searchModels(models, "").map { it.id })
    }

    @Test
    fun backupKeepsTokenCounts() {
        val message = ChatMessage(role = Role.ASSISTANT, content = "x", outputTokens = 9, promptTokens = 1234, hiddenTokens = 5)
        val session = ChatSession(messages = listOf(message))
        assertEquals(session, Backup.decodeSession(com.google.gson.Gson().toJson(session)))
    }

    // ---- /nc ----

    private fun request(text: String) = Netcat.parse(text) as NcCommand.Request

    @Test
    fun parsesNcCommands() {
        assertNull(Netcat.parse("/ncat 1 2"))
        assertNull(Netcat.parse("설명 /nc"))
        request("/nc 10.0.0.1 31337").let {
            assertEquals("10.0.0.1", it.host)
            assertEquals(31337, it.port)
            assertEquals(0, it.payload.size)
        }
        assertEquals("::1", request("/NC [::1] 80 x").host)
        assertArrayEquals(byteArrayOf(0x90.toByte(), 0x41, 10, 13, 9, 0, 0x5C, 0xFF.toByte()), request("""/nc h 1 \x90\x41\n\r\t\0\\\xfF""").payload)
        assertArrayEquals("한글 a  b".toByteArray(), request("/nc h 1 한글 a  b").payload)
        for (bad in listOf("/nc", "/nc h", "/nc h 0", "/nc h 65536", "/nc h x", """/nc h 1 \x9""", """/nc h 1 \xzz""", """/nc h 1 \q""", """/nc h 1 a\""")) {
            assertTrue(bad, Netcat.parse(bad) is NcCommand.Invalid)
        }
    }

    @Test
    fun showsBytesExactly() {
        val bytes = "ok 한\r\n".toByteArray() + byteArrayOf(0, 0x1B, 0xFF.toByte(), 0xED.toByte(), 0x95.toByte(), 13, 0x41)
        assertEquals("ok 한\n\\x00\\x1b\\xff\\xed\\x95\\x0dA", Netcat.printable(bytes))
        // 화면의 글자 순서를 뒤집는 문자는 그대로 그리지 않는다.
        assertEquals("a\\xe2\\x80\\xaeb", Netcat.printable("a\u202Eb".toByteArray()))
        assertEquals("0000  41 42 43 44 45 46 47 48  ABCDEFGH\n0008  0a                       .", Netcat.hexDump("ABCDEFGH\n".toByteArray()))
        val long = Netcat.report("/nc h 1", "h:1 (1ms)", ByteArray(0), ByteArray(5000) { 0x41 }, "끝")
        assertTrue(long.contains("(뒤의 1000자 생략)") && long.contains("(뒤의 3976바이트 생략)") && long.contains("수신  5000바이트"))
    }

    private fun serve(handler: (Socket) -> Unit): ServerSocket =
        ServerSocket(0, 5, InetAddress.getByName("127.0.0.1")).also { server ->
            thread(isDaemon = true) { runCatching { server.accept().use(handler) } }
        }

    private fun run(server: ServerSocket, payload: ByteArray, client: TcpClient = TcpClient(timeout = 1000)) =
        runBlocking { client.exchange("127.0.0.1", server.localPort, payload).toList() }

    private fun received(events: List<TcpEvent>) = events.filterIsInstance<TcpEvent.Data>().fold(ByteArray(0)) { all, it -> all + it.bytes }

    @Test
    fun exchangesRawBytes() {
        val payload = byteArrayOf(0x90.toByte(), 0, 0xFF.toByte(), 10)
        val events = run(
            serve {
                it.getOutputStream().write("banner\n".toByteArray())
                val got = ByteArray(4)
                java.io.DataInputStream(it.getInputStream()).readFully(got)
                it.getOutputStream().write(got)
            },
            payload,
        )
        assertTrue(events[0] is TcpEvent.Connected)
        assertArrayEquals("banner\n".toByteArray() + payload, received(events))
        assertEquals(TcpEvent.End("서버가 연결을 종료함"), events.last())
    }

    @Test
    fun stopsWhenServerIsSilentOrEndless() {
        val silent = run(serve { it.getOutputStream().write(65); Thread.sleep(5000) }, ByteArray(0))
        assertEquals(1, received(silent).size)
        assertEquals(TcpEvent.End("1초 동안 수신 데이터가 없어 연결 종료"), silent.last())

        val flood = run(serve { while (true) it.getOutputStream().write(ByteArray(4096)) }, ByteArray(0))
        assertEquals(TcpClient.MAX_BYTES, received(flood).size)

        val drip = run(serve { while (true) { it.getOutputStream().write(65); Thread.sleep(50) } }, ByteArray(0), TcpClient(1000, total = 2000))
        assertEquals(TcpEvent.End("최대 시간 2초가 지나 연결 종료"), drip.last())
    }

    @Test
    fun reportsRefusedAndCancelsAtOnce() {
        val closed = ServerSocket(0).use { it.localPort }
        val error = assertThrows(IOException::class.java) { runBlocking { TcpClient().exchange("127.0.0.1", closed, ByteArray(0)).toList() } }
        assertEquals("연결이 거부되었습니다. 포트가 닫혀 있습니다.", TcpClient.describe(error))

        val server = serve { Thread.sleep(10_000) }
        val start = System.nanoTime()
        runBlocking {
            val job = async { TcpClient(5000).exchange("127.0.0.1", server.localPort, ByteArray(0)).toList() }
            delay(200)
            job.cancel()
            runCatching { job.await() }
        }
        assertTrue((System.nanoTime() - start) / 1e9 < 2)
    }

    @Test
    fun stoppingNcIsNeverReportedAsError() = runBlocking {
        val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true) {
            while (true) runCatching { server.accept().use { while (true) it.getOutputStream().write(65) } }
        }
        val failures = AtomicInteger()
        repeat(300) {
            val started = CompletableDeferred<Unit>()
            // 앱의 Main.immediate처럼 취소한 자리에서 바로 정리 코드가 실행되어야 순서가 뒤바뀌는 문제가 드러난다.
            val job = launch(Dispatchers.Unconfined) {
                try {
                    TcpClient().exchange("127.0.0.1", server.localPort, ByteArray(0)).collect { if (it is TcpEvent.Data) started.complete(Unit) }
                } catch (_: IOException) {
                    failures.incrementAndGet()
                }
            }
            withTimeout(5000) { started.await() }
            job.cancelAndJoin()
        }
        assertEquals(0, failures.get())
    }

    // ---- OCR ----

    /** 폭 10, 높이 20인 글자로 쓴 글을 angle만큼 기울여 찍은 것처럼 만든다. */
    private fun line(text: String, column: Int, row: Int, angle: Double = 0.0): OcrLine {
        fun turn(x: Double, y: Double) = (x * cos(angle) - y * sin(angle) + 500).toFloat() to (x * sin(angle) + y * cos(angle) + 300).toFloat()
        val (x0, y0) = turn(column * 10.0, row * 30.0)
        val (x1, y1) = turn((column + text.length) * 10.0, row * 30.0)
        return OcrLine(text, x0, y0, x1, y1, 20f)
    }

    @Test
    fun restoresIndentationAndColumns() {
        for (angle in listOf(0.0, 0.12, -0.2, Math.PI / 2)) {
            val lines = listOf(
                line("}", 0, 3, angle), line("gets(buf);", 8, 2, angle), line("int main() {", 0, 0, angle),
                line("0x7ffe", 20, 1, angle), line("char buf;", 4, 1, angle),
            )
            assertEquals("$angle", "int main() {\n    char buf;       0x7ffe\n        gets(buf);\n}", layoutOcr(lines))
        }
        // 한글은 두 칸 폭이므로 뒤에 오는 주석의 자리가 밀리지 않아야 한다.
        fun wide(text: String, column: Int, row: Int, cells: Int) = line("x".repeat(cells), column, row).copy(text = text)
        val mixed = listOf(wide("오류: 권한 없음", 4, 0, 15), line("// EACCES", 24, 0), line("open(path);", 0, 1), line("// EACCES", 24, 1))
        assertEquals("    오류: 권한 없음     // EACCES\nopen(path);             // EACCES", layoutOcr(mixed))
        assertEquals("", layoutOcr(emptyList()))
        assertEquals("", layoutOcr(listOf(line(" ", 0, 0))))
    }

    @Test
    fun usesKoreanModelOnlyForKoreanText() {
        assertTrue(hasHangul(listOf(line("변수 x", 0, 0))))
        assertTrue(hasHangul(listOf(line("값 = 1", 0, 0), line("끝", 0, 1))))
        assertFalse(hasHangul(listOf(line("int main() {", 0, 0), line("이", 0, 1))))
        assertFalse(hasHangul(listOf(line("ㅣ ㅡ ㅇ", 0, 0))))
    }
}
