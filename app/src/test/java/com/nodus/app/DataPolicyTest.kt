package com.nodus.app

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.nodus.app.data.AppSettings
import com.nodus.app.data.ChatMessage
import com.nodus.app.data.ModelInfo
import com.nodus.app.logic.DataPolicy
import com.nodus.app.logic.policy
import com.nodus.app.logic.withRetention
import com.nodus.app.net.ApiException
import com.nodus.app.net.ChatRequest
import com.nodus.app.net.DirectRequest
import com.nodus.app.net.Provider
import com.nodus.app.net.parseNoRetention
import com.nodus.app.state.describeError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DataPolicyTest {
    private fun body(policy: DataPolicy): JsonObject =
        ChatRequest.build(AppSettings(dataPolicy = policy.name), "a/b", listOf("c/d"), "s", listOf(ChatMessage(content = "q")), 10)

    @Test
    fun blocksTrainingUnlessChosenOtherwise() {
        assertEquals(DataPolicy.NO_TRAINING, AppSettings().policy)
        assertEquals("1.17.1이 저장한 설정", DataPolicy.NO_TRAINING, Gson().fromJson("""{"maxTokens":7}""", AppSettings::class.java).policy)
        assertEquals("모르는 값", DataPolicy.NO_TRAINING, AppSettings(dataPolicy = "?").policy)
    }

    @Test
    fun sendsPolicyWithEveryRequest() {
        val expected = mapOf(
            DataPolicy.ANY to null,
            DataPolicy.NO_TRAINING to """{"data_collection":"deny"}""",
            DataPolicy.NO_RETENTION to """{"data_collection":"deny","zdr":true}""",
        )
        for ((policy, json) in expected) {
            assertEquals(json, body(policy)["provider"]?.toString())
            assertEquals(json, ChatRequest.compress("a/b", "q", 10, policy)["provider"]?.toString())
        }
        for (provider in Provider.entries) {
            assertFalse("제공사가 모르는 항목", DirectRequest.from(provider, body(DataPolicy.NO_RETENTION)).has("provider"))
        }
    }

    @Test
    fun readsRetention() {
        val models = parseNoRetention(
            """{"data":[{"model_id":"a","safety_retention":true},{"model_id":"a","safety_retention":false},{"model_id":"b","safety_retention":true},{"x":1},3]}""",
        )
        assertEquals(mapOf("a" to false, "b" to true), models)
        assertTrue(parseNoRetention("<html>").isEmpty())

        val list = listOf("a", "b", "c", "~a/latest", "openrouter/auto").map { ModelInfo(it) }.withRetention(models)
        assertEquals(listOf(true, true, false, null, null), list.map { it.noRetention })
        assertEquals(listOf(false, true, false, false, false), list.map { it.safetyRetention })
        assertNull("예전에 저장한 목록", Gson().fromJson("""{"id":"a"}""", ModelInfo::class.java).noRetention)
    }

    @Test
    fun explainsPolicyErrors() {
        val error = ApiException(404, "No endpoints found matching your data policy")
        assertTrue("대화 데이터 보호" in describeError(error))
        assertFalse("대화 데이터 보호" in describeError(error, Provider.ANTHROPIC))
        assertTrue("모델 이름" in describeError(ApiException(404, "Model not found")))
    }
}
