package com.nodus.app

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.nodus.app.data.AppSettings
import com.nodus.app.data.Attachment
import com.nodus.app.data.ChatMessage
import com.nodus.app.data.Role
import com.nodus.app.logic.ReasoningChoice
import com.nodus.app.logic.ReasoningEffort
import com.nodus.app.logic.isOwnAuthority
import com.nodus.app.logic.sandboxOrigin
import com.nodus.app.net.ApiException
import com.nodus.app.net.ChatRequest
import com.nodus.app.net.DirectClient
import com.nodus.app.net.DirectRequest
import com.nodus.app.net.Provider
import com.nodus.app.net.StreamEvent
import java.io.IOException
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class DirectClientTest {
    private val server = MockWebServer()
    private lateinit var client: DirectClient

    @Before
    fun start() {
        server.start()
        client = DirectClient(server.url("/a/v1/").toString(), server.url("/o/v1/").toString())
    }

    @After
    fun stop() = server.shutdown()

    private fun sse(vararg data: String) = MockResponse().setBody(data.joinToString("") { "event: x\ndata: $it\n\n" })

    private fun collect(provider: Provider, slug: String = "s") = runBlocking {
        client.stream(provider, "KEY", slug, JsonObject()).toList()
    }

    private fun request(slug: String, effort: ReasoningEffort? = null, maxTokens: Int? = 1000): JsonObject {
        val image = Attachment(name = "a.jpg", mime = "image/jpeg")
        val pdf = Attachment(name = "b.pdf", isPdf = true)
        val history = listOf(
            ChatMessage(content = "첫 질문"),
            ChatMessage(role = Role.ASSISTANT, content = "첫 답"),
            ChatMessage(content = "둘째", attachments = listOf(image, pdf)),
        )
        val choice = effort?.let { ReasoningChoice.Effort(it) } ?: ReasoningChoice.Default
        val body = ChatRequest.build(AppSettings(), slug, emptyList(), "시스템", history, maxTokens, true, choice, true) { byteArrayOf(1, 2, 3) }
        return DirectRequest.from(Provider.of(slug)!!, body)
    }

    private fun json(text: String) = JsonParser.parseString(text)

    @Test
    fun recognizesOnlyLimitedModels() {
        assertEquals(Provider.ANTHROPIC, Provider.of("anthropic/claude-mythos-5.2"))
        assertEquals(Provider.OPENAI, Provider.of("openai/gpt-6-cyber"))
        assertEquals(Provider.OPENAI, Provider.of("openai/gpt-new", restricted = true))
        listOf("openai/gpt-4o", "anthropic/claude-opus-5.6", "evil/claude-mythos", "x/cyber", "openai/gpt-6-cyber:batch", "").forEach {
            assertNull(it, Provider.of(it))
        }
        assertNull(Provider.of("google/secret", restricted = true))
        assertEquals("claude-mythos-5-2", Provider.ANTHROPIC.modelId("anthropic/claude-mythos-5.2"))
        assertEquals("gpt-5.6-cyber", Provider.OPENAI.modelId("openai/gpt-5.6-cyber"))
    }

    @Test
    fun buildsAnthropicRequest() {
        val body = request("anthropic/claude-mythos-5.2", ReasoningEffort.HIGH)
        assertEquals(setOf("model", "stream", "system", "messages", "max_tokens", "thinking", "output_config"), body.keySet())
        assertEquals("claude-mythos-5-2", body["model"].asString)
        assertEquals("시스템", body["system"].asString)
        assertEquals(1000, body["max_tokens"].asInt)
        assertEquals("high", body.getAsJsonObject("output_config")["effort"].asString)
        val messages = body.getAsJsonArray("messages").map { it.asJsonObject }
        assertEquals(listOf("user", "assistant", "user"), messages.map { it["role"].asString })
        assertEquals("첫 답", messages[1]["content"].asString)
        val parts = messages[2].getAsJsonArray("content").toList()
        assertTrue(json("""{"type":"image","source":{"type":"base64","media_type":"image/jpeg","data":"AQID"}}""") in parts)
        assertTrue(json("""{"type":"document","source":{"type":"base64","media_type":"application/pdf","data":"AQID"}}""") in parts)
        assertTrue(json("""{"type":"text","text":"둘째"}""") in parts)
        assertEquals(64_000, request("anthropic/claude-mythos-5.2", maxTokens = null)["max_tokens"].asInt)
    }

    @Test
    fun buildsOpenAiRequestWithoutStoring() {
        val body = request("openai/gpt-6-cyber", ReasoningEffort.LOW)
        assertEquals(setOf("model", "stream", "instructions", "input", "store", "max_output_tokens", "reasoning"), body.keySet())
        assertFalse(body["store"].asBoolean)
        assertEquals(json("""{"effort":"low","summary":"auto"}"""), body["reasoning"])
        val input = body.getAsJsonArray("input").map { it.asJsonObject }
        assertEquals("첫 답", input[1]["content"].asString)
        val parts = input[2].getAsJsonArray("content").toList()
        assertTrue(json("""{"type":"input_image","detail":"auto","image_url":"data:image/jpeg;base64,AQID"}""") in parts)
        assertTrue(json("""{"type":"input_file","filename":"b.pdf","file_data":"data:application/pdf;base64,AQID"}""") in parts)
        assertTrue(json("""{"type":"input_text","text":"둘째"}""") in parts)
    }

    @Test
    fun readsAnthropicStream() {
        server.enqueue(
            sse(
                """{"type":"message_start","message":{"id":"msg_1","model":"claude-mythos-5-2","usage":{"input_tokens":10,"cache_read_input_tokens":5,"output_tokens":1}}}""",
                """{"type":"content_block_start","index":0,"content_block":{"type":"thinking","thinking":""}}""",
                """{"type":"ping"}""",
                """{"type":"content_block_delta","index":0,"delta":{"type":"thinking_delta","thinking":"생각"}}""",
                """{"type":"content_block_delta","index":0,"delta":{"type":"signature_delta","signature":"x"}}""",
                """{"type":"content_block_stop","index":0}""",
                """{"type":"content_block_start","index":1,"content_block":{"type":"text","text":""}}""",
                """{"type":"content_block_delta","index":1,"delta":{"type":"text_delta","text":"답"}}""",
                """{"type":"message_delta","delta":{"stop_reason":"max_tokens"},"usage":{"output_tokens":20,"output_tokens_details":{"thinking_tokens":7}}}""",
                """{"type":"message_stop"}""",
            ),
        )
        assertEquals(
            listOf(
                StreamEvent.Meta("msg_1", "anthropic/claude-mythos-5.2"),
                StreamEvent.Usage(null, null, 15, 0, 5, null),
                StreamEvent.Reasoning("생각"),
                StreamEvent.Text("답"),
                StreamEvent.Usage(null, 20, null, 7),
                StreamEvent.Finish("length"),
            ),
            collect(Provider.ANTHROPIC, "anthropic/claude-mythos-5.2"),
        )
        val sent = server.takeRequest()
        assertEquals("/a/v1/messages", sent.path)
        assertEquals("KEY", sent.getHeader("x-api-key"))
        assertEquals("2026-10-21", sent.getHeader("anthropic-version"))
        assertNull(sent.getHeader("Authorization"))
    }

    @Test
    fun readsOpenAiStream() {
        val usage = """"usage":{"input_tokens":3,"output_tokens":9,"output_tokens_details":{"reasoning_tokens":4}}"""
        server.enqueue(
            sse(
                """{"type":"response.created","response":{"id":"r1","error":null}}""",
                """{"type":"response.reasoning_summary_text.delta","delta":"생각"}""",
                """{"type":"response.output_text.delta","delta":"답"}""",
                """{"type":"response.incomplete","response":{"error":null,"incomplete_details":{"reason":"max_output_tokens"},$usage}}""",
            ),
        )
        assertEquals(
            listOf(StreamEvent.Meta("r1", "s"), StreamEvent.Reasoning("생각"), StreamEvent.Text("답"), StreamEvent.Usage(null, 9, 3, 4), StreamEvent.Finish("length")),
            collect(Provider.OPENAI),
        )
        val sent = server.takeRequest()
        assertEquals("/o/v1/responses", sent.path)
        assertEquals("Bearer KEY", sent.getHeader("Authorization"))

        server.enqueue(sse("""{"type":"response.refusal.delta","delta":"거절"}""", """{"type":"response.completed","response":{"incomplete_details":null}}"""))
        assertEquals(StreamEvent.Finish("refusal"), collect(Provider.OPENAI).last())
        server.enqueue(sse("""{"type":"response.output_text.delta","delta":"답"}""", """{"type":"response.completed","response":{}}"""))
        assertEquals(StreamEvent.Finish("stop"), collect(Provider.OPENAI).last())
    }

    @Test
    fun reportsErrors() {
        server.enqueue(MockResponse().setResponseCode(403).setBody("""{"error":{"message":"not authorized","type":"x","code":"y"}}"""))
        val denied = assertThrows(ApiException::class.java) { collect(Provider.OPENAI) }
        assertEquals(403, denied.code)
        assertTrue("not authorized" in denied.message!!)

        server.enqueue(sse("""{"type":"error","error":{"type":"overloaded_error","message":"Overloaded"}}"""))
        assertTrue("Overloaded" in assertThrows(ApiException::class.java) { collect(Provider.ANTHROPIC) }.message!!)
        server.enqueue(sse("""{"type":"response.failed","response":{"error":{"code":"server_error","message":"boom"}}}"""))
        assertTrue("boom" in assertThrows(ApiException::class.java) { collect(Provider.OPENAI) }.message!!)
        server.enqueue(sse("""{"type":"error","code":"rate","message":"slow down"}"""))
        assertTrue("slow down" in assertThrows(ApiException::class.java) { collect(Provider.OPENAI) }.message!!)

        // 끝을 알리는 이벤트 없이 끊기면 잘린 답이다.
        server.enqueue(sse("""{"type":"content_block_delta","delta":{"text":"반"}}"""))
        assertThrows(IOException::class.java) { collect(Provider.ANTHROPIC) }
    }

    @Test
    fun neverSendsKeyToRedirectTarget() {
        MockWebServer().use { other ->
            other.start()
            Provider.entries.forEach {
                server.enqueue(MockResponse().setResponseCode(307).setHeader("Location", other.url("/steal")))
                assertThrows(ApiException::class.java) { collect(it) }
                server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", other.url("/steal")))
                assertThrows(ApiException::class.java) { runBlocking { client.models(it, "KEY") } }
            }
            assertEquals(0, other.requestCount)
        }
    }

    @Test
    fun listsModelsAndRejectsBadKey() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"data":[{"id":"claude-mythos-5-2"},{"id":"claude-opus-5-6"}]}"""))
        assertEquals(listOf("claude-mythos-5-2"), client.models(Provider.ANTHROPIC, "KEY").filter(Provider.ANTHROPIC::isLimited))
        server.enqueue(MockResponse().setResponseCode(401).setBody("{}"))
        assertEquals(401, assertThrows(ApiException::class.java) { runBlocking { client.models(Provider.OPENAI, "KEY") } }.code)
        assertEquals(401, assertThrows(ApiException::class.java) { runBlocking { client.models(Provider.ANTHROPIC, "키\n") } }.code)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun recognizesOwnContentAddress() {
        listOf("com.nodus.app.files", "0@com.nodus.app.files", "1@0@com.nodus.app.files").forEach { assertTrue(it, isOwnAuthority(it, "com.nodus.app")) }
        listOf(null, "media", "0@media", "com.nodus.app@media").forEach { assertFalse("$it", isOwnAuthority(it, "com.nodus.app")) }
    }

    @Test
    fun separatesSandboxStorage() {
        assertEquals(sandboxOrigin("a"), sandboxOrigin("a"))
        assertNotEquals(sandboxOrigin("a"), sandboxOrigin("b"))
        assertTrue(Regex("https://a[0-9a-f]{32}\\.artifact\\.invalid/").matches(sandboxOrigin("코드")))
    }
}
