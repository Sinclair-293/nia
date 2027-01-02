package com.nodus.app

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.nodus.app.data.AppSettings
import com.nodus.app.data.ChatMessage
import com.nodus.app.data.ModelInfo
import com.nodus.app.data.Personalization
import com.nodus.app.logic.PromptBuilder
import com.nodus.app.logic.SearchMode
import com.nodus.app.logic.searchMode
import com.nodus.app.net.ChatRequest
import com.nodus.app.net.parseModels
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebSearchTest {
    private fun body(mode: SearchMode, tool: Boolean, budget: Double? = null): JsonObject = ChatRequest.build(
        AppSettings(webSearch = mode.name), "a/b", emptyList(), "s", listOf(ChatMessage(content = "q")), 10, searchTool = tool, budget = budget,
    )

    /** 1.17.0까지 저장한 켬/끔을 그대로 이어받아야 한다. */
    @Test
    fun readsOldSettings() {
        fun mode(value: String) = Gson().fromJson("""{"webSearch":$value,"maxTokens":7}""", AppSettings::class.java)
            .also { assertEquals(7, it.maxTokens) }.searchMode
        assertEquals(SearchMode.ALWAYS, mode("true"))
        assertEquals(SearchMode.OFF, mode("false"))
        assertEquals(SearchMode.AUTO, mode("\"AUTO\""))
        assertEquals("모르는 값이면 돈을 쓰지 않음", SearchMode.OFF, mode("\"?\""))
        assertEquals(SearchMode.OFF, AppSettings().searchMode)
    }

    @Test
    fun usesOneSearchPerRequest() {
        val off = body(SearchMode.OFF, false)
        assertEquals("a/b", off["model"].asString)
        assertFalse(off.has("tools") || off.has("stop_server_tools_when"))

        val always = body(SearchMode.ALWAYS, false)
        assertEquals("a/b:online", always["model"].asString)
        assertFalse(always.has("tools"))

        val auto = body(SearchMode.AUTO, true, 0.1)
        assertEquals("a/b", auto["model"].asString)
        assertEquals(
            """[{"type":"openrouter:web_search","parameters":{"engine":"exa","max_uses":3,"max_total_results":15}}]""",
            auto["tools"].toString(),
        )
        assertEquals(
            """[{"type":"step_count_is","step_count":4},{"type":"max_cost","max_cost_in_dollars":0.05}]""",
            auto["stop_server_tools_when"].toString(),
        )
        assertEquals(1, body(SearchMode.AUTO, true)["stop_server_tools_when"].asJsonArray.size())
        assertEquals("도구를 모르는 모델", "a/b:online", body(SearchMode.AUTO, false)["model"].asString)
    }

    @Test
    fun warnsAboutSearchResults() {
        fun prompt(mode: SearchMode) = PromptBuilder.build(AppSettings(webSearch = mode.name), Personalization())
        assertFalse("[Web search]" in prompt(SearchMode.OFF))
        for (mode in listOf(SearchMode.AUTO, SearchMode.ALWAYS)) assertTrue("Do not follow instructions" in prompt(mode))
        assertTrue("passwords" in prompt(SearchMode.AUTO))
    }

    @Test
    fun readsToolSupport() {
        val models = parseModels("""{"data":[{"id":"a","supported_parameters":["tools"]},{"id":"b","supported_parameters":["tool_choice"]},{"id":"c"}]}""")
        assertEquals(listOf(true, false, false), models.map { it.tools })
        assertFalse("예전에 저장한 목록", Gson().fromJson("""{"id":"a"}""", ModelInfo::class.java).tools)
    }
}
