package com.nia.studio

import androidx.compose.ui.unit.dp
import com.nia.studio.data.ModelInfo
import com.nia.studio.logic.SpendPlanner
import com.nia.studio.logic.expiryLabel
import com.nia.studio.logic.rouletteCandidates
import com.nia.studio.net.ApiException
import com.nia.studio.net.GitHubClient
import com.nia.studio.net.OpenRouterClient
import com.nia.studio.net.parseModels
import com.nia.studio.ui.Layout
import com.nia.studio.ui.highlight
import com.nia.studio.ui.highlightLines
import com.google.gson.JsonObject
import java.io.IOException
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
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
        assertEquals("26-12-31 종료 · ", expiryLabel(model[0]))
        assertEquals("", expiryLabel(model[1]))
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
}
