package com.nodus.app

import com.nodus.app.data.AppSettings
import com.nodus.app.data.Attachment
import com.nodus.app.data.ChatMessage
import com.nodus.app.data.ModelInfo
import com.nodus.app.data.PdfEngine
import com.nodus.app.data.Role
import com.nodus.app.logic.ReasoningEffort
import com.nodus.app.logic.appliedOption
import com.nodus.app.logic.reasoningFor
import com.nodus.app.logic.reasoningLabel
import com.nodus.app.logic.reasoningOptions
import com.nodus.app.logic.SearchMode
import com.nodus.app.net.ApiException
import com.nodus.app.net.Balance
import com.nodus.app.net.ChatRequest
import com.nodus.app.net.OpenRouterClient
import com.nodus.app.net.StreamEvent
import com.nodus.app.net.parseModels
import com.nodus.app.net.Provider
import com.nodus.app.state.describeError
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class OpenRouterClientTest {
    private val server = MockWebServer()
    private lateinit var client: OpenRouterClient
    private val body = ChatRequest.build(AppSettings(), "a/b", emptyList(), "sys", emptyList(), null)

    @Before
    fun start() {
        server.start()
        client = OpenRouterClient(server.url("/api/v1/").toString())
    }

    @After
    fun stop() = server.shutdown()

    private fun sse(vararg data: String) =
        MockResponse().setBody(": OPENROUTER PROCESSING\n\n" + data.joinToString("") { "data: $it\n\n" })

    @Test
    fun parsesStreamEventsInOrder() = runBlocking {
        server.enqueue(
            sse(
                """{"id":"gen-1","model":"a/b","choices":[{"delta":{"content":"","reasoning":"생각"},"finish_reason":null}]}""",
                """{"id":"gen-1","model":"a/b","choices":[{"delta":{"content":"안녕","annotations":[{"type":"url_citation","url_citation":{"url":"https://x.y","title":"T"}}]},"finish_reason":"stop"}]}""",
                """{"id":"gen-1","choices":[],"usage":{"cost":0.0015,"prompt_tokens":77,"completion_tokens":12,"completion_tokens_details":{"reasoning_tokens":5}}}""",
                "[DONE]",
            ),
        )
        val events = client.stream("KEY", body).toList()
        assertEquals(StreamEvent.Meta("gen-1", "a/b"), events[0])
        assertEquals(StreamEvent.Reasoning("생각"), events[1])
        assertEquals(StreamEvent.Text("안녕"), events[2])
        assertTrue(events[3] is StreamEvent.Cite)
        assertEquals(StreamEvent.Finish("stop"), events[4])
        assertEquals(StreamEvent.Usage(0.0015, 12, 77, 5), events[5])
        val sent = server.takeRequest()
        assertEquals("/api/v1/chat/completions", sent.path)
        assertEquals("Bearer KEY", sent.getHeader("Authorization"))
    }

    @Test
    fun reportsHttpMidStreamAndTruncatedErrors() {
        server.enqueue(MockResponse().setResponseCode(402).setBody("""{"error":{"code":402,"message":"no credit"}}"""))
        server.enqueue(sse("""{"id":"g","error":{"code":502,"message":"down"},"choices":[]}"""))
        server.enqueue(sse("""{"id":"g","choices":[{"delta":{"content":"x"}}]}"""))
        fun fail() = assertThrows(IOException::class.java) { runBlocking { client.stream("K", body).toList() } }
        (fail() as ApiException).let { assertEquals(402, it.code); assertEquals("no credit", it.message) }
        assertEquals(502, (fail() as ApiException).code)
        assertFalse(fail() is ApiException)
    }

    /** 상태 코드가 200이어도 SSE 대신 오류 JSON이 오거나, 마지막 청크에만 오류가 적히기도 한다. */
    @Test
    fun reportsErrorsInsideSuccessfulResponses() {
        server.enqueue(MockResponse().setBody("{\n  \"error\": {\"code\": 429, \"message\": \"slow down\"}\n}"))
        server.enqueue(MockResponse().setBody("""{"error":"overloaded"}"""))
        server.enqueue(sse("""{"id":"g","choices":[{"delta":{"content":"x"},"finish_reason":"error","error":{"code":503,"message":"busy"}}]}""", "[DONE]"))
        server.enqueue(sse("""{"id":"g","error":{"code":"server_error","message":"broken"},"choices":[]}"""))
        server.enqueue(MockResponse().setBody("<html>login</html>"))
        fun fail() = assertThrows(IOException::class.java) { runBlocking { client.stream("K", body).toList() } }
        (fail() as ApiException).let { assertEquals(429, it.code); assertEquals("slow down", it.message) }
        (fail() as ApiException).let { assertEquals(0, it.code); assertEquals("overloaded", it.message) }
        (fail() as ApiException).let { assertEquals(503, it.code); assertEquals("busy", it.message) }
        (fail() as ApiException).let { assertEquals(0, it.code); assertEquals("broken", it.message) }
        fail().let { assertFalse(it is ApiException); assertFalse("끊겼" in it.message.orEmpty()) }
    }

    /** 검색하겠다는 신호만 받고 끊긴 답변을 완성된 답변으로 보면 안 된다. */
    @Test
    fun toolCallIsNotTheEnd() {
        val call = """{"id":"g","choices":[{"delta":{"content":"x"},"finish_reason":"tool_calls"}]}"""
        server.enqueue(sse(call))
        assertThrows(IOException::class.java) { runBlocking { client.stream("K", body).toList() } }
        server.enqueue(sse(call, """{"id":"g","choices":[{"delta":{"content":"y"},"finish_reason":"stop"}]}"""))
        val events = runBlocking { client.stream("K", body).toList() }
        assertEquals("xy", events.filterIsInstance<StreamEvent.Text>().joinToString("") { it.delta })
    }

    @Test
    fun stopsPromptlyWhenCollectorStops() = runBlocking {
        val chunk = """{"id":"g","choices":[{"delta":{"content":"x"}}]}"""
        server.enqueue(sse(*Array(2000) { chunk }).throttleBody(200, 1, TimeUnit.SECONDS))
        val start = System.nanoTime()
        client.stream("K", body).first { it is StreamEvent.Text }
        assertTrue(System.nanoTime() - start < TimeUnit.SECONDS.toNanos(10))
    }

    @Test
    fun readsBalanceWithKeyLimitFallback() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"data":{"total_credits":10,"total_usage":5.18}}"""))
        assertEquals(4.82, client.balance("K").remaining, 1e-9)

        server.enqueue(MockResponse().setResponseCode(403).setBody("""{"error":{"code":403,"message":"mgmt"}}"""))
        server.enqueue(MockResponse().setBody("""{"data":{"limit_remaining":2.5}}"""))
        assertEquals(Balance(2.5, true), client.balance("K"))

        server.enqueue(MockResponse().setResponseCode(403).setBody("""{"error":{"code":403,"message":"mgmt"}}"""))
        server.enqueue(MockResponse().setBody("""{"data":{"limit_remaining":null}}"""))
        val error = runCatching { client.balance("K") }.exceptionOrNull() as ApiException
        assertEquals("mgmt", error.message)
    }

    @Test
    fun buildsRequestBody() {
        val s = AppSettings(webSearch = SearchMode.ALWAYS.name, strictMode = true, maxTokens = 7)
        val history = listOf(ChatMessage(content = "q"), ChatMessage(role = Role.NOTICE, content = "n"))
        val json = ChatRequest.build(s, "a/b", listOf("c/d:online"), "sys", history, null)
        assertEquals("""["a/b:online","c/d:online"]""", json.get("models").toString())
        assertFalse(json.has("model"))
        assertFalse(json.has("max_tokens"))
        assertEquals(0.05, json.get("temperature").asDouble, 0.0)
        assertEquals(0.3, json.get("top_p").asDouble, 0.0)
        assertEquals(2, json.getAsJsonArray("messages").size())

        val plain = ChatRequest.build(AppSettings(), "a/b", listOf("a/b"), "sys", history, 500, includeSampling = false)
        assertEquals("a/b", plain.get("model").asString)
        assertEquals(500, plain.get("max_tokens").asInt)
        assertFalse(plain.has("models") || plain.has("temperature") || plain.has("top_p"))
    }

    @Test
    fun sendsAttachmentsAsContentParts() {
        val pdf = Attachment(name = "a.pdf", isPdf = true)
        val code = Attachment(name = "x.c")
        val gone = Attachment(name = "gone.txt")
        val history = listOf(ChatMessage(attachments = listOf(pdf, code, gone)), ChatMessage(content = "plain"))
        val settings = AppSettings(pdfEngine = PdfEngine.TEXT.name)
        val json = ChatRequest.build(settings, "a/b", emptyList(), "sys", history, null) {
            when (it.id) {
                pdf.id -> "%PDF-1".toByteArray()
                code.id -> "int a;".toByteArray()
                else -> null
            }
        }
        val messages = json.getAsJsonArray("messages")
        val parts = messages[1].asJsonObject.getAsJsonArray("content")
        assertEquals(
            """{"type":"file","file":{"filename":"a.pdf","file_data":"data:application/pdf;base64,JVBERi0x"}}""",
            parts[0].toString(),
        )
        assertEquals("첨부 파일: x.c\n```c\nint a;\n```", parts[1].asJsonObject.get("text").asString)
        assertTrue(parts[2].asJsonObject.get("text").asString.contains("gone.txt"))
        assertEquals("plain", messages[2].asJsonObject.get("content").asString)
        assertEquals("""[{"id":"file-parser","pdf":{"engine":"cloudflare-ai"}}]""", json.get("plugins").toString())
        assertFalse(ChatRequest.build(AppSettings(), "a/b", emptyList(), "s", history, null).has("plugins"))
    }

    @Test
    fun fitsReasoningEffortToEachModel() {
        val models = parseModels(
            """{"data":[
            {"id":"wide","reasoning":{"mandatory":false,"default_effort":"medium","supported_efforts":["max","high","low","none"]}},
            {"id":"must","reasoning":{"mandatory":true,"supported_efforts":["high","medium","low"]}},
            {"id":"any","reasoning":{"mandatory":false,"supported_efforts":null}},
            {"id":"budget","reasoning":{"mandatory":false,"supports_max_tokens":true}},
            {"id":"switch","reasoning":{"mandatory":false}},
            {"id":"fixed","reasoning":{"mandatory":true}},
            {"id":"plain"}
            ]}""",
        ).associateBy { it.id }

        fun sent(id: String, effort: ReasoningEffort): String {
            val choice = reasoningFor(models[id], effort)
            return ChatRequest.build(AppSettings(), id, emptyList(), "s", emptyList(), null, reasoning = choice).get("reasoning")?.toString() ?: "-"
        }
        models.keys.forEach { assertEquals("-", sent(it, ReasoningEffort.AUTO)) }
        ReasoningEffort.entries.forEach {
            assertEquals("-", sent("plain", it))
            assertEquals("-", sent("fixed", it))
            assertEquals("-", sent("unknown", it))
        }
        assertEquals("""{"effort":"none"}""", sent("wide", ReasoningEffort.NONE))
        assertEquals("""{"effort":"low"}""", sent("wide", ReasoningEffort.MINIMAL))
        assertEquals("""{"effort":"low"}""", sent("wide", ReasoningEffort.MEDIUM))
        assertEquals("""{"effort":"high"}""", sent("wide", ReasoningEffort.XHIGH))
        assertEquals("""{"effort":"low"}""", sent("must", ReasoningEffort.NONE))
        assertEquals("""{"effort":"high"}""", sent("must", ReasoningEffort.MAX))
        assertEquals("""{"effort":"xhigh"}""", sent("any", ReasoningEffort.XHIGH))
        assertEquals("""{"effort":"minimal"}""", sent("budget", ReasoningEffort.MINIMAL))
        assertEquals("""{"effort":"none"}""", sent("switch", ReasoningEffort.NONE))
        assertEquals("""{"enabled":true}""", sent("switch", ReasoningEffort.HIGH))
        assertEquals(listOf("자동", "끄기", "낮음", "높음", "최대"), reasoningOptions(models["wide"]).map { it.second })
        assertEquals(listOf("자동", "낮음", "보통", "높음"), reasoningOptions(models["must"]).map { it.second })
        assertEquals(listOf("자동", "끄기", "켜기"), reasoningOptions(models["switch"]).map { it.second })
        listOf("fixed", "plain", "unknown").forEach { assertTrue(reasoningOptions(models[it]).isEmpty()) }
        // 화면에는 항상 고를 수 있는 선택지 중 하나가 켜져 있어야 한다.
        for (id in listOf("wide", "must", "any", "budget", "switch")) {
            val options = reasoningOptions(models[id]).map { it.first }
            ReasoningEffort.entries.forEach { assertTrue(appliedOption(models[id], it) in options) }
        }
        assertEquals("모델 기본값 (보통)", reasoningLabel(models["wide"], ReasoningEffort.AUTO))
        assertEquals("낮음 (끄기 미지원 모델)", reasoningLabel(models["must"], ReasoningEffort.NONE))
    }

    @Test
    fun parsesModelCatalog() {
        val models = parseModels(
            """{"data":[
            {"id":"a/chat","name":"A","context_length":1000,"pricing":{"prompt":"0.000001","completion":"0.000002"},
             "top_provider":{"max_completion_tokens":50},"supported_parameters":["max_tokens"],
             "endpoints":["/api/v1/chat/completions"]},
            {"id":"a/img","pricing":{"prompt":"0","completion":"0"},"endpoints":["/api/v1/images"]},
            {"id":"a/auto","name":"R","pricing":{"prompt":"-1","completion":"-1"},"top_provider":{"max_completion_tokens":null}}
            ]}""",
        )
        assertEquals(ModelInfo("a/chat", "A", 1000, 1e-6, 2e-6, 50, true, "", false), models[0])
        assertFalse(models[1].chat)
        assertEquals("images", models[1].usage)
        assertTrue(models[2].chat && models[2].promptPrice == null && models[2].maxOutput == null)
        assertTrue(parseModels("oops").isEmpty())
    }

    /** 중단 때문에 끊긴 연결이 통신 오류로 보이면, 압축 전송이 중단을 무시하고 메시지를 보낸다. */
    @Test
    fun stoppingIsNeverReportedAsNetworkError() = runBlocking {
        val chunk = """data: {"id":"g","choices":[{"delta":{"content":"x"}}]}""" + "\n\n"
        val failures = AtomicInteger()
        repeat(300) {
            server.enqueue(MockResponse().setBody(chunk.repeat(2000)).throttleBody(chunk.length.toLong() * 20, 1, TimeUnit.MILLISECONDS))
            val started = CompletableDeferred<Unit>()
            // 앱의 Main.immediate처럼 취소한 자리에서 바로 정리 코드가 실행되어야 순서가 뒤바뀌는 문제가 드러난다.
            val job = launch(Dispatchers.Unconfined) {
                try {
                    client.stream("K", body).collect { started.complete(Unit) }
                } catch (_: IOException) {
                    failures.incrementAndGet()
                }
            }
            started.await()
            job.cancelAndJoin()
        }
        assertEquals(0, failures.get())
    }

    /** 제공하는 쪽이 혼잡한 것을 본인 한도 초과로 안내하면 사용자가 엉뚱한 것을 고친다. */
    @Test
    fun explainsRateLimits() {
        val upstream = ApiException(429, "Provider returned error (google/gemma-4-31b-it:free is temporarily rate-limited upstream. Please retry shortly)")
        assertTrue("혼잡" in describeError(upstream))
        assertFalse("혼잡" in describeError(upstream, Provider.OPENAI))
        assertTrue("하루" in describeError(ApiException(429, "Rate limit exceeded: free-models-per-day. Add 10 credits to unlock 1000 free model requests per day")))
        assertTrue("잠시 후" in describeError(ApiException(429, "Rate limit exceeded: free-models-per-min.")))
    }

    /** 크레딧 부족이 아닌데 충전하라고 안내하면 사용자가 엉뚱한 것을 고친다. */
    @Test
    fun explainsWhichLimitCaused402() {
        fun hint(source: String): String {
            server.enqueue(MockResponse().setResponseCode(402).setBody("""{"error":{"code":402,"message":"no","metadata":{"limit_source":"$source"}}}"""))
            val error = assertThrows(ApiException::class.java) { runBlocking { client.stream("K", body).toList() } }
            return describeError(error)
        }
        hint("openrouter_in_flight_budget").let { assertTrue("잠시 후" in it); assertFalse("부족" in it) }
        hint("openrouter_key_limit").let { assertTrue("키" in it); assertFalse("부족" in it) }
        assertTrue("크레딧이 부족" in hint("openrouter_credits"))
    }

    /** 거절 문구는 본문이 아니라 refusal에 따로 올 수 있다. 버리면 빈 응답으로 보인다. */
    @Test
    fun showsRefusalMessage() = runBlocking {
        server.enqueue(
            sse(
                """{"id":"g","model":"a/b","choices":[{"delta":{"content":null,"refusal":"도와드릴 "}}]}""",
                """{"id":"g","model":"a/b","choices":[{"delta":{"refusal":"수 없습니다"}}]}""",
                """{"id":"g","choices":[{"delta":{"content":"","refusal":null},"finish_reason":"stop"}]}""",
                """{"id":"g","choices":[{"delta":{"content":""},"finish_reason":"stop"}],"usage":{"cost":0.1}}""",
                "[DONE]",
            ),
        )
        val events = client.stream("K", body).toList()
        assertEquals("도와드릴 수 없습니다", events.filterIsInstance<StreamEvent.Text>().joinToString("") { it.delta })
        assertEquals(setOf("refusal"), events.filterIsInstance<StreamEvent.Finish>().map { it.reason }.toSet())
    }

    /** 첫 조각이 오기 전에 멈추거나 끊겨도 요금을 조회할 수 있어야 한다. */
    @Test
    fun knowsGenerationIdBeforeTheFirstChunk() = runBlocking {
        server.enqueue(MockResponse().setHeader("X-Generation-Id", "gen-9").setBody(": OPENROUTER PROCESSING\n\n"))
        val events = mutableListOf<StreamEvent>()
        assertTrue(runCatching { client.stream("K", body).collect { events += it } }.exceptionOrNull() is IOException)
        assertEquals(listOf<StreamEvent>(StreamEvent.Meta("gen-9", "")), events)
    }

    /** 지급받은 크레딧은 구입한 크레딧과 따로 온다. 빼면 쓸 수 있는데도 잔액이 없다고 막는다. */
    @Test
    fun countsGrantedCredits() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"data":{"total_credits":0,"total_usage":0,"grant_credits":250,"grant_usage":102.5}}"""))
        assertEquals(147.5, client.balance("K").remaining, 1e-9)
        server.enqueue(MockResponse().setBody("""{"data":{"total_credits":3,"total_usage":1,"grant_credits":5,"grant_usage":6}}"""))
        assertEquals(2.0, client.balance("K").remaining, 1e-9)
    }
}
