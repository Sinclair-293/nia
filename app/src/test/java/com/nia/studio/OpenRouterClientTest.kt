package com.nia.studio

import com.nia.studio.data.AppSettings
import com.nia.studio.data.ChatMessage
import com.nia.studio.data.Role
import com.nia.studio.net.ApiException
import com.nia.studio.net.Balance
import com.nia.studio.net.ChatRequest
import com.nia.studio.net.OpenRouterClient
import com.nia.studio.net.StreamEvent
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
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
    private val body = ChatRequest.build(AppSettings(), "a/b", null, "sys", emptyList())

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
                """{"id":"gen-1","choices":[],"usage":{"cost":0.0015}}""",
                "[DONE]",
            ),
        )
        val events = client.stream("KEY", body).toList()
        assertEquals(StreamEvent.Meta("gen-1", "a/b"), events[0])
        assertEquals(StreamEvent.Reasoning("생각"), events[1])
        assertEquals(StreamEvent.Text("안녕"), events[2])
        assertTrue(events[3] is StreamEvent.Cite)
        assertEquals(StreamEvent.Finish("stop"), events[4])
        assertEquals(StreamEvent.Cost(0.0015), events[5])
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
        val s = AppSettings(webSearch = true, strictMode = true, maxTokens = 0)
        val history = listOf(ChatMessage(content = "q"), ChatMessage(role = Role.NOTICE, content = "n"))
        val json = ChatRequest.build(s, "a/b", "c/d:online", "sys", history)
        assertEquals("""["a/b:online","c/d:online"]""", json.get("models").toString())
        assertFalse(json.has("model"))
        assertFalse(json.has("max_tokens"))
        assertEquals(0.05, json.get("temperature").asDouble, 0.0)
        assertEquals(0.3, json.get("top_p").asDouble, 0.0)
        assertEquals(2, json.getAsJsonArray("messages").size())

        val plain = ChatRequest.build(AppSettings(), "a/b", "a/b", "sys", history, includeSampling = false)
        assertEquals("a/b", plain.get("model").asString)
        assertFalse(plain.has("models") || plain.has("temperature") || plain.has("top_p"))
    }
}
