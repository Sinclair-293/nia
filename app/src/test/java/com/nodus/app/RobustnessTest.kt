package com.nodus.app

import androidx.compose.ui.unit.dp
import com.google.gson.JsonObject
import com.nodus.app.data.Backup
import com.nodus.app.data.ModelInfo
import com.nodus.app.logic.Compression
import com.nodus.app.logic.SpendPlanner
import com.nodus.app.logic.cost
import com.nodus.app.logic.makeTitle
import com.nodus.app.logic.renderMath
import com.nodus.app.logic.rouletteCandidates
import com.nodus.app.logic.speakable
import com.nodus.app.logic.takeWhole
import com.nodus.app.net.ApiException
import com.nodus.app.net.GitHubClient
import com.nodus.app.net.OpenRouterClient
import com.nodus.app.net.StreamEvent
import com.nodus.app.net.parseModels
import com.nodus.app.ui.Layout
import com.nodus.app.ui.clockText
import com.nodus.app.ui.headingText
import com.nodus.app.ui.highlight
import com.nodus.app.ui.highlightLines
import com.nodus.app.ui.inlineText
import com.nodus.app.ui.isTableSeparator
import java.io.IOException
import java.time.LocalDateTime
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** 입력이나 서버 응답이 잘못돼도 앱이 종료되지 않는지 확인한다. */
class RobustnessTest {
    @Test
    fun rejectsKeysThatCannotBeHeaders() {
        val ai = OpenRouterClient("http://127.0.0.1:1/")
        val git = GitHubClient("http://127.0.0.1:1/")
        for (key in listOf("sk-키", "abc\u200b", "a\nb")) {
            assertEquals(401, assertThrows(ApiException::class.java) { runBlocking { ai.checkKey(key) } }.code)
            assertEquals(401, assertThrows(ApiException::class.java) { runBlocking { ai.stream(key, JsonObject()).collect() } }.code)
            assertEquals(401, assertThrows(ApiException::class.java) { runBlocking { git.tree(key, "a/b", "main") } }.code)
        }
    }

    @Test
    fun malformedResponsesBecomeIoErrors() {
        val server = MockWebServer()
        server.start()
        val url = server.url("/").toString()
        try {
            val bodies = listOf("", "<html>", "[]", "null", """{"data":null}""", """{"data":[1,null,{"id":{}}]}""", """{"tree":null,"truncated":null}""")
            for (body in bodies) {
                repeat(2) { server.enqueue(MockResponse().setBody(body)) }
                assertThrows(body, IOException::class.java) { runBlocking { OpenRouterClient(url).models() } }
                runBlocking {
                    try {
                        GitHubClient(url).tree("T", "a/b", "main")
                    } catch (_: IOException) {
                    }
                }
            }
            server.enqueue(MockResponse().setBody("data: {\"choices\":[null,{}],\"usage\":{\"cost\":{}},\"id\":[]}\n\ndata: 1\n\ndata: {\"choices\":{}}\n\n"))
            assertThrows(IOException::class.java) { runBlocking { OpenRouterClient(url).stream("k", JsonObject()).collect() } }
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun highlightsHugeStringsAndSplitsLines() {
        val huge = "x = \"" + "a\\n".repeat(30_000) + "\""
        assertEquals(huge, highlight(huge, "js").text)
        val code = "/* a\nb */ int x = 0x10;\n\nreturn \"s\";"
        val whole = highlight(code, "c")
        var start = 0
        highlightLines(code, "c").zip(code.split("\n")).forEach { (line, text) ->
            assertEquals(whole.subSequence(start, start + text.length), line)
            start += text.length + 1
        }
    }

    @Test
    fun marksRetiringModels() {
        val model = parseModels("""{"data":[{"id":"a/b","expiration_date":"2026-12-31"},{"id":"a/c","expiration_date":null}]}""")
        assertEquals("2026-12-31", model[0].expires)
        assertEquals("", model[1].expires)
        assertEquals(listOf("a/c"), rouletteCandidates(model, "").map { it.id })
    }

    @Test
    fun outputFitsInRemainingContext() {
        val model = ModelInfo("a/b", contextLength = 32_000, promptPrice = 0.0, completionPrice = 0.0, maxOutput = 32_000)
        assertEquals(SpendPlanner.Plan.Send(8_000, false), SpendPlanner.plan(16_000, listOf(model), 20_000, 1.0))
        assertEquals(SpendPlanner.Plan.Send(16_000, false), SpendPlanner.plan(16_000, listOf(model), 1_000, 1.0))
    }

    @Test
    fun picksLayoutForBothDevices() {
        assertEquals(Layout.PHONE, Layout.of(384.dp, 832.dp))
        assertEquals(Layout.PHONE, Layout.of(832.dp, 384.dp))
        assertEquals(Layout.TABLET, Layout.of(800.dp, 1280.dp))
        assertEquals(Layout.WIDE, Layout.of(1280.dp, 800.dp))
        assertEquals(Layout.TABLET, Layout.of(640.dp, 800.dp)) // Tab S11 좌우 분할
    }

    /** 같은 기호가 끝없이 이어지는 답변에도 화면이 멈추지 않아야 한다. 고치기 전에는 몇 초에서 몇십 초가 걸렸다. */
    @Test
    fun degenerateTextDoesNotFreeze() {
        val units = listOf("[", "[a](", "\\(", "\\[", "\\(a", "`", "~", "*", " **a", "$", "\n", " ", "_{", "|-")
        for (unit in units) {
            val text = "# a" + unit.repeat(20_000 / unit.length) + "x"
            val started = System.nanoTime()
            inlineText(text)
            renderMath(text)
            speakable(text)
            Compression.tidy(text)
            isTableSeparator(text)
            val millis = (System.nanoTime() - started) / 1_000_000
            assertTrue("$unit: ${millis}ms", millis < 2000)
        }
        val formula = "\\(" + "a".repeat(200_000) + "\\)"
        assertEquals("너무 긴 식은 원문 그대로", formula, renderMath(formula))
        val address = "https://x.com/" + "a".repeat(200_000)
        assertEquals("주소", inlineText("[주소]($address)").text)
        assertEquals(" 주소 ", " " + speakable("[주소]($address)") + " ")
    }

    @Test
    fun markdownKeepsItsMeaning() {
        assertEquals("위키 끝", inlineText("[위키](https://a.b/c_(d)) 끝").text)
        assertEquals("위키 끝", inlineText("""[위키](https://a.b "제목") 끝""").text)
        assertEquals("위키 끝", speakable("[위키](https://a.b/c_(d)) 끝"))
        assertEquals("arr[0] 값", inlineText("arr[0] 값").text)
        assertEquals("C#", headingText("C#"))
        assertEquals("닫음", headingText("닫음 ##"))
        assertEquals("#", headingText("#"))
        for (line in listOf("|---|:-:|", "---|---", " | --- | ---: | ", "|-|")) assertTrue(line, isTableSeparator(line))
        for (line in listOf("", "|", "||---|", "|---||", "| a |", "|--- ---|", "|::-|")) assertFalse(line, isTableSeparator(line))
        assertEquals("x² 과 y₁", renderMath("""\(x^2\) 과 \[y_1\]"""))
        assertEquals("a\nb", renderMath("""\[a \\[b\]""").replace("[", ""))
        assertEquals("닫히지 않은 \\( 식", renderMath("닫히지 않은 \\( 식"))
    }

    @Test
    fun clockFollowsTheHourFormat() {
        val evening = LocalDateTime.of(2026, 12, 22, 21, 5)
        assertEquals("12월 22일 화요일" to "21:05", clockText(evening, true).let { it.date to it.time })
        assertEquals("12월 22일 화요일 오후" to "9:05", clockText(evening, false).let { it.date to it.time })
        assertEquals("12:00", clockText(LocalDateTime.of(2026, 1, 1, 0, 0), false).time)
    }

    /** 비정상적인 금액이 사용액에 더해지면 한도가 무너지고, NaN은 저장하다 앱이 종료된다. */
    @Test
    fun ignoresImpossibleAmountsFromServers() {
        for (bad in listOf("\"NaN\"", "\"Infinity\"", "1e999", "-5", "\"x\"")) {
            val server = MockWebServer()
            server.start()
            try {
                val body = """data: {"id":"g","choices":[{"delta":{},"finish_reason":"stop"}],"usage":{"cost":$bad,"prompt_tokens":-3,"completion_tokens":7}}"""
                server.enqueue(MockResponse().setBody("$body\n\ndata: [DONE]\n\n"))
                val usage = runBlocking { OpenRouterClient(server.url("/").toString()).stream("k", JsonObject()).toList() }
                    .filterIsInstance<StreamEvent.Usage>().single()
                assertEquals(bad, null, usage.cost)
                assertEquals(null, usage.promptTokens)
                assertEquals(7, usage.outputTokens)
            } finally {
                server.shutdown()
            }
            val model = parseModels("""{"data":[{"id":"a/b","context_length":-1,"pricing":{"prompt":$bad,"completion":"0.1"}}]}""").single()
            assertEquals(bad, null, model.promptPrice)
            assertEquals(0, model.contextLength)
        }
    }

    @Test
    fun costIsNeverNegative() {
        val model = ModelInfo(id = "a", promptPrice = 1.0, completionPrice = 1.0, cacheReadPrice = 0.1, cacheWritePrice = 1.25)
        assertEquals(1.0 + 2, model.cost(10, 2, cached = 50, written = 50)!!, 1e-9)
        assertEquals(5 + 0.3 + 2.5 + 2, model.cost(10, 2, cached = 3, written = 2)!!, 1e-9)
    }

    @Test
    fun importedChatsCanAlwaysBeSavedAndShown() {
        val version = """{"id":"m1","role":"assistant","content":"v"}"""
        val json = """{"format":"nodus-backup","sessions":[{"id":"s","messages":[
            {"id":"m0","role":"user","attachments":[{"id":"f","tokens":2147483647,"size":-1}]},
            {"id":"m1","role":"assistant","cost":"NaN","seconds":1e999,"versions":[$version,$version]},
            {"id":"m2","role":"assistant","cost":-1,"outputTokens":-1,"versions":[$version]}]}]}"""
        val session = Backup.importJson(json).sessions.single()
        assertEquals(session, Backup.decodeSession(Backup.encodeSession(session)))
        val ids = session.messages.flatMap { m -> m.pages.map { it.id } }
        assertEquals(6, ids.toSet().size)
        assertEquals(listOf("m0", "m1", "m2"), session.messages.map { it.id })
        val file = session.messages.first().attachments.single()
        assertTrue(file.size == 0L && file.tokens in 0..1_000_000)
        assertTrue(session.messages.all { it.cost == null && it.outputTokens == null })
    }

    @Test
    fun cutsTextWithoutSplittingEmoji() {
        assertEquals("a".repeat(31) + "…", makeTitle("a".repeat(31) + "😀 뒤"))
        assertEquals("a".repeat(30) + "😀…", makeTitle("a".repeat(30) + "😀 뒤"))
        assertEquals("😀", takeWhole("😀", 5))
        assertEquals("", takeWhole("😀", 1))
    }

    /** 줄바꿈 문자 \r만 있는 줄 뒤에 코드 블록이 오면 두 줄이 붙어 버렸다. */
    @Test
    fun tidyKeepsLoneCarriageReturns() {
        val log = "진행 50%\r```c\nint a;\n```"
        assertEquals(log, Compression.tidy(log))
        assertEquals("a\n```c\r\nx  \r\n```\r\nb", Compression.tidy("a  \n```c\r\nx  \r\n```\r\nb  "))
    }
}
