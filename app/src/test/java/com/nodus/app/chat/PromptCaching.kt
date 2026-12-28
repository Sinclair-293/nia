package com.nodus.app

import com.nodus.app.data.AppSettings
import com.nodus.app.data.Backup
import com.nodus.app.data.ChatMessage
import com.nodus.app.data.ChatSession
import com.nodus.app.data.ModelInfo
import com.nodus.app.data.Role
import com.nodus.app.logic.PromptCache
import com.nodus.app.logic.SpendPlanner
import com.nodus.app.logic.cost
import com.nodus.app.logic.telemetry
import com.nodus.app.net.ChatRequest
import com.nodus.app.net.DirectRequest
import com.nodus.app.net.Provider
import com.nodus.app.net.parseModels
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PromptCacheTest {
    private val claude = "anthropic/claude-opus-5.6"
    private val now = 10_000_000L
    private fun answer(ago: Long, model: String = claude) = ChatMessage(role = Role.ASSISTANT, model = model, createdAt = now - ago)
    private fun use(policy: String, vararg earlier: ChatMessage, model: String = claude, web: String = "OFF") =
        PromptCache.use(AppSettings(promptCache = policy, webSearch = web), model, earlier.toList(), now)

    @Test
    fun autoStoresOnlyQuickFollowUps() {
        assertFalse("첫 질문", use("AUTO", ChatMessage(createdAt = now)))
        assertTrue(use("AUTO", answer(60_000)))
        assertTrue("날짜가 붙은 이름", use("AUTO", answer(60_000, "$claude-20260901")))
        assertFalse("5분이 지남", use("AUTO", answer(300_000)))
        assertFalse("시계가 뒤로 감", use("AUTO", answer(-1000)))
        assertFalse("다른 모델의 캐시는 읽지 못함", use("AUTO", answer(60_000, "openai/gpt-4o")))
        assertTrue("가장 최근 답변 기준", use("AUTO", answer(60_000), answer(900_000)))
    }

    @Test
    fun followsPolicyAndModel() {
        assertTrue(use("ALWAYS"))
        assertFalse(use("OFF", answer(1000)))
        assertTrue("모르는 값은 자동", use("?", answer(1000)))
        assertFalse("검색 결과가 매번 달라짐", use("ALWAYS", web = "ALWAYS"))
        assertTrue("검색을 모델이 정하면 앞부분이 그대로임", use("ALWAYS", web = "AUTO"))
        assertFalse(use("ALWAYS", model = "openai/gpt-4o"))
    }

    @Test
    fun marksRequestOnlyWhenCaching() {
        fun body(session: String?) = ChatRequest.build(AppSettings(), "anthropic/claude-mythos-5.2", emptyList(), "s", listOf(ChatMessage(content = "q")), 10, cacheSession = session)
        val on = body("id")
        assertEquals("""{"type":"ephemeral"}""", on["cache_control"].toString())
        assertEquals("id", on["session_id"].asString)
        assertFalse(body(null).has("cache_control") || body(null).has("session_id"))
        val direct = DirectRequest.from(Provider.ANTHROPIC, on)
        assertEquals("""{"type":"ephemeral"}""", direct["cache_control"].toString())
        assertFalse("Anthropic API에 없는 항목", direct.has("session_id"))
        assertFalse(DirectRequest.from(Provider.ANTHROPIC, body(null)).has("cache_control"))
    }

    @Test
    fun countsCacheInCost() {
        val json = """{"data":[{"id":"a/b","pricing":{"prompt":"0.000004","completion":"0.00002","input_cache_read":"0.0000002","input_cache_write":"0.000005",
            "overrides":[{"min_prompt_tokens":100000,"prompt":"0.000008","completion":"0.00004"}]}}]}"""
        val model = parseModels(json).single()
        assertEquals(20_000 * 4e-6 + 100 * 2e-5, model.cost(20_000, 100)!!, 1e-12)
        assertEquals(1_000 * 4e-6 + 18_000 * 2e-7 + 1_000 * 5e-6, model.cost(20_000, 0, 18_000, 1_000)!!, 1e-12)
        assertEquals("비싼 구간", 200_000 * 4e-7, model.cost(200_000, 0, 200_000)!!, 1e-12)
        assertNull(ModelInfo(id = "a").cost(1, 1))
        assertEquals("캐시 가격을 모르면 정가", 10.0, ModelInfo(promptPrice = 1.0, completionPrice = 1.0).cost(10, 0, 5, 5)!!, 0.0)
        // 저장 요금까지 낼 수 있어야 보낸다.
        assertEquals(SpendPlanner.Plan.Insufficient, SpendPlanner.plan(1000, listOf(model), 20_000, 0.11, PromptCache.WRITE_FACTOR))
        assertTrue(SpendPlanner.plan(1000, listOf(model), 20_000, 0.11) is SpendPlanner.Plan.Send)
    }

    @Test
    fun showsAndKeepsCachedTokens() {
        val message = ChatMessage(role = Role.ASSISTANT, outputTokens = 10, promptTokens = 2000, cachedTokens = 1900, cost = 0.0031)
        assertEquals("[↑2000 (캐시 1900) ↓10 tok | - t/s | $0.0031]", telemetry(message))
        val session = ChatSession(messages = listOf(message))
        assertEquals(session, Backup.decodeSession(Backup.encodeSession(session)))
    }
}
