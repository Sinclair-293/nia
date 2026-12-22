package com.nodus.app

import androidx.compose.ui.unit.dp
import com.google.gson.JsonObject
import com.nodus.app.data.ModelInfo
import com.nodus.app.logic.Compression
import com.nodus.app.logic.SpendPlanner
import com.nodus.app.logic.renderMath
import com.nodus.app.logic.rouletteCandidates
import com.nodus.app.logic.speakable
import com.nodus.app.net.ApiException
import com.nodus.app.net.GitHubClient
import com.nodus.app.net.OpenRouterClient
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
}
