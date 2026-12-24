package com.nodus.app.net

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.nodus.app.data.AppSettings
import com.nodus.app.data.Attachment
import com.nodus.app.data.ChatMessage
import com.nodus.app.data.PdfEngine
import com.nodus.app.data.Role
import com.nodus.app.logic.Compression
import com.nodus.app.logic.DataPolicy
import com.nodus.app.logic.ReasoningChoice
import com.nodus.app.logic.SearchMode
import com.nodus.app.logic.SpendPlanner
import com.nodus.app.logic.WebSearch
import com.nodus.app.logic.fenced
import com.nodus.app.logic.policy
import com.nodus.app.logic.searchMode
import com.nodus.app.tr
import java.util.Base64
import java.util.Locale

object ChatRequest {
    const val STRICT_TEMPERATURE = 0.05
    const val STRICT_TOP_P = 0.3

    /** 질문마다 한 번 검색하는 방식. 도구를 지원하지 않는 모델도 쓸 수 있다. */
    fun online(model: String): String = if (model.endsWith(":online")) model else "$model:online"

    /**
     * fallbacks가 있으면 `models` 배열 라우팅을, 없으면 단일 `model`을 쓴다.
     * @param searchTool 검색할지 모델이 정하게 한다. 아니면 웹 검색이 켜져 있을 때 질문마다 검색한다.
     * @param pageTokens 웹 문서와 PDF도 주소로 읽게 하려면 문서 하나에서 받을 토큰 수. [searchTool]일 때만 쓴다.
     * @param budget 쓸 수 있는 금액. 모르면 null
     * @param maxPrice 이보다 비싼 모델이나 제공사로는 보내지 않는다.
     * @param cacheSession 이전 대화를 캐시에 저장하려면 대화의 ID. 같은 ID의 요청은 캐시가 있는 같은 제공사로 간다.
     */
    fun build(
        settings: AppSettings,
        model: String,
        fallbacks: List<String>,
        systemPrompt: String,
        history: List<ChatMessage>,
        maxTokens: Int?,
        includeSampling: Boolean = true,
        reasoning: ReasoningChoice = ReasoningChoice.Default,
        vision: Boolean = true,
        cacheSession: String? = null,
        searchTool: Boolean = false,
        pageTokens: Int? = null,
        budget: Double? = null,
        maxPrice: SpendPlanner.MaxPrice? = null,
        readFile: (Attachment) -> ByteArray? = { null },
    ): JsonObject {
        val slugs = (listOf(model) + fallbacks).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            .map { if (settings.searchMode != SearchMode.OFF && !searchTool) online(it) else it }
        return JsonObject().apply {
            if (slugs.size > 1) {
                add("models", JsonArray().apply { slugs.forEach { add(it) } })
            } else {
                addProperty("model", slugs.first())
            }
            add("messages", JsonArray().apply {
                add(message("system", systemPrompt))
                history.filter { it.role != Role.NOTICE && (it.content.isNotBlank() || it.attachments.isNotEmpty()) }
                    .forEach { add(message(it, vision, readFile)) }
            })
            addProperty("stream", true)
            addProviderRules(settings.policy, maxPrice)
            if (includeSampling) {
                addProperty("temperature", if (settings.strictMode) STRICT_TEMPERATURE else settings.temperature)
                if (settings.strictMode) addProperty("top_p", STRICT_TOP_P)
            }
            when (reasoning) {
                ReasoningChoice.Default -> {}
                ReasoningChoice.On -> add("reasoning", JsonObject().apply { addProperty("enabled", true) })
                is ReasoningChoice.Effort -> add("reasoning", JsonObject().apply { addProperty("effort", reasoning.effort.slug) })
            }
            if (maxTokens != null) addProperty("max_tokens", maxTokens)
            if (cacheSession != null) {
                // 맨 위에 넣으면 마지막 메시지까지 저장하고, 다음 요청은 겹치는 앞부분을 읽는다.
                add("cache_control", JsonObject().apply { addProperty("type", "ephemeral") })
                addProperty("session_id", cacheSession)
            }
            if (searchTool) addWebTools(budget, pageTokens)
            val engine = PdfEngine.of(settings.pdfEngine).slug
            if (engine.isNotEmpty() && history.any { m -> m.attachments.any { it.isPdf } }) {
                add("plugins", JsonArray().apply {
                    add(JsonObject().apply {
                        addProperty("id", "file-parser")
                        add("pdf", JsonObject().apply { addProperty("engine", engine) })
                    })
                })
            }
        }
    }

    private fun JsonObject.addWebTools(budget: Double?, pageTokens: Int?) {
        val broke = budget != null && budget <= 0.0
        add("tools", JsonArray().apply {
            // 검색은 무료 모델에서도 크레딧이 든다. 잔액이 없으면 무료인 문서 읽기만 준다.
            if (pageTokens == null || !broke) add(JsonObject().apply {
                addProperty("type", "openrouter:web_search")
                add("parameters", JsonObject().apply {
                    // 정하지 않으면 모델 제공사의 검색을 쓰기도 하는데, 그중에는 아래 한도를 무시하는 곳이 있다.
                    addProperty("engine", "exa")
                    addProperty("max_uses", WebSearch.MAX_SEARCHES)
                    addProperty("max_total_results", WebSearch.MAX_RESULTS)
                })
            })
            if (pageTokens != null) add(JsonObject().apply {
                addProperty("type", "openrouter:web_fetch")
                add("parameters", JsonObject().apply {
                    // 제공사가 직접 읽는 방식(native)은 길이 한도를 지키지 않는다.
                    addProperty("engine", if (broke) "openrouter" else "exa")
                    addProperty("max_uses", WebSearch.MAX_PAGES)
                    addProperty("max_content_tokens", pageTokens)
                })
            })
        })
        add("stop_server_tools_when", JsonArray().apply {
            add(JsonObject().apply {
                addProperty("type", "step_count_is")
                addProperty("step_count", if (pageTokens != null) WebSearch.PAGE_STEPS else WebSearch.MAX_STEPS)
            })
            if (budget != null && (pageTokens == null || !broke)) add(JsonObject().apply {
                addProperty("type", "max_cost")
                addProperty("max_cost_in_dollars", budget * WebSearch.BUDGET_SHARE)
            })
        })
    }

    /** 조건에 맞는 제공사가 없으면 OpenRouter가 오류를 낸다. 그때 조건을 빼고 다시 보내면 안 된다. */
    private fun JsonObject.addProviderRules(policy: DataPolicy, maxPrice: SpendPlanner.MaxPrice? = null) {
        if (policy == DataPolicy.ANY && maxPrice == null) return
        add("provider", JsonObject().apply {
            if (policy != DataPolicy.ANY) addProperty("data_collection", "deny")
            if (policy == DataPolicy.NO_RETENTION) addProperty("zdr", true)
            if (maxPrice != null) add("max_price", JsonObject().apply {
                // 100만 토큰당 달러
                addProperty("prompt", String.format(Locale.US, "%.4f", maxPrice.prompt * 1_000_000))
                addProperty("completion", String.format(Locale.US, "%.4f", maxPrice.completion * 1_000_000))
            })
        })
    }

    fun compress(model: String, text: String, maxTokens: Int, policy: DataPolicy): JsonObject = JsonObject().apply {
        addProperty("model", model)
        add("messages", JsonArray().apply {
            add(message("system", Compression.INSTRUCTION))
            add(message("user", "<prompt>\n$text\n</prompt>"))
        })
        addProperty("stream", true)
        addProviderRules(policy)
        addProperty("temperature", 0)
        addProperty("max_tokens", maxTokens)
    }

    /** 첨부가 있으면 content를 배열로 만든다. PDF는 file 항목, 나머지는 text 항목이다. */
    private fun message(message: ChatMessage, vision: Boolean, readFile: (Attachment) -> ByteArray?): JsonObject {
        if (message.attachments.isEmpty()) return message(message.role, message.content)
        val parts = JsonArray()
        if (message.content.isNotBlank()) parts.add(textPart(message.content))
        for (file in message.attachments) {
            if (file.isImage && !vision) {
                parts.add(textPart(tr(
                    "[이미지 ${file.name}: 이 모델은 이미지를 읽지 못해 제외함]",
                    "[Image ${file.name}: left out because this model cannot read images]",
                )))
                continue
            }
            val bytes = readFile(file)
            parts.add(
                when {
                    bytes == null -> textPart(tr(
                        "[첨부 파일 ${file.name}: 이 기기에 파일이 없어 내용을 보내지 못함]",
                        "[Attachment ${file.name}: contents not sent because the file is not on this device]",
                    ))
                    file.isImage -> JsonObject().apply {
                        addProperty("type", "image_url")
                        add("image_url", JsonObject().apply {
                            addProperty("url", "data:${file.mime};base64," + Base64.getEncoder().encodeToString(bytes))
                        })
                    }
                    file.isPdf -> JsonObject().apply {
                        addProperty("type", "file")
                        add("file", JsonObject().apply {
                            addProperty("filename", file.name)
                            addProperty("file_data", "data:application/pdf;base64," + Base64.getEncoder().encodeToString(bytes))
                        })
                    }
                    else -> textPart(tr("첨부 파일: ${file.name}\n", "Attachment: ${file.name}\n") + fenced(bytes.toString(Charsets.UTF_8), file.name))
                },
            )
        }
        return JsonObject().apply {
            addProperty("role", message.role)
            add("content", parts)
        }
    }

    private fun textPart(text: String) = JsonObject().apply {
        addProperty("type", "text")
        addProperty("text", text)
    }

    private fun message(role: String, content: String) = JsonObject().apply {
        addProperty("role", role)
        addProperty("content", content)
    }
}
