package com.nodus.app.net

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.nodus.app.data.ModelInfo
import com.nodus.app.data.PriceRule
import com.nodus.app.data.ReasoningSupport
import com.nodus.app.logic.NoRetentionModels
import com.nodus.app.logic.ReasoningEffort

/** 목록에 자격 조건을 알려 주는 필드가 없어 설명문으로 판별한다. 엔드포인트가 빈 것은 정상 별칭과 라우터도 마찬가지다. */
private val approvalPattern = Regex(
    "access is limited|organizations? (?:verified|approved)|" +
        "for approved (?:defenders|organizations|users|researchers)|trusted access|byok only",
    RegexOption.IGNORE_CASE,
)

fun needsApproval(description: String): Boolean = approvalPattern.containsMatchIn(description)

/** 대화가 아닌 한 가지 작업만 하는 모델. 이것도 알려 주는 필드가 없고 일반 채팅 모델처럼 등록돼 있어 ID와 설명문으로 판별한다. */
private val specialPattern = Regex(
    "[/-](?:toolcall|(?:llama-)?guard|safeguard)\\b|constrained decoding model|never generates text|" +
        "is an? (?:[\\w-]+ ){0,4}(?:extraction|summarization) model\\b|safety classification|" +
        "\\bapply model\\b|code-patching|requires the prompt to be in the following format|" +
        "`view_file` and `grep` tools|structured openrouter api request",
    RegexOption.IGNORE_CASE,
)

private const val CHAT_ENDPOINT = "/api/v1/chat/completions"

private val mediaOutputs = setOf("image", "audio", "speech", "video")

/** openrouter/auto 같은 자동 선택은 그림도 낼 수 있다고 적혀 있지만 주로 글로 답하므로 남긴다. */
private fun makesMedia(id: String, model: JsonObject): Boolean = !id.startsWith("openrouter/") &&
    model.obj("architecture")?.items("output_modalities").orEmpty().any { it.isJsonPrimitive && it.asString in mediaOutputs }

fun parseModels(json: String): List<ModelInfo> {
    val root = runCatching { JsonParser.parseString(json).asJsonObject }.getOrNull() ?: return emptyList()
    return root.items("data").filter { it.isJsonObject }.mapNotNull { item ->
        val m = item.asJsonObject
        val id = m.str("id") ?: return@mapNotNull null
        val pricing = m.obj("pricing")
        val endpoints = m.items("endpoints").filter { it.isJsonPrimitive }.map { it.asString }
        // endpoints 정보가 없으면 막지 않고 채팅 가능으로 본다.
        val chat = !makesMedia(id, m) && (endpoints.isEmpty() || CHAT_ENDPOINT in endpoints)
        ModelInfo(
            id = id,
            name = m.str("name") ?: id,
            contextLength = m.count("context_length") ?: 0,
            promptPrice = pricing?.money("prompt"),
            completionPrice = pricing?.money("completion"),
            cacheReadPrice = pricing?.money("input_cache_read"),
            cacheWritePrice = pricing?.money("input_cache_write"),
            maxOutput = m.obj("top_provider")?.int("max_completion_tokens")?.takeIf { it > 0 },
            chat = chat,
            special = chat && specialPattern.containsMatchIn("$id ${m.str("description").orEmpty()}"),
            vision = m.obj("architecture")?.arr("input_modalities")?.any { it.isJsonPrimitive && it.asString == "image" } ?: true,
            sampling = m.get("supported_parameters") == null ||
                m.items("supported_parameters").any { it.isJsonPrimitive && it.asString == "temperature" },
            tools = m.items("supported_parameters").any { it.isJsonPrimitive && it.asString == "tools" },
            restricted = needsApproval(m.str("description").orEmpty()),
            expires = m.str("expiration_date").orEmpty().take(10),
            created = m.dbl("created")?.toLong() ?: 0,
            // 규칙에 없는 가격은 기본 가격을 따른다.
            priceRules = pricing?.items("overrides").orEmpty().filter { it.isJsonObject }.mapNotNull {
                val rule = it.asJsonObject
                PriceRule(
                    minTokens = rule.count("min_prompt_tokens") ?: 0,
                    days = rule.items("utc_days").filter { day -> day.isJsonPrimitive }.map { day -> day.asString.lowercase() },
                    start = rule.int("utc_start"),
                    end = rule.int("utc_end"),
                    prompt = rule.money("prompt") ?: pricing?.money("prompt") ?: return@mapNotNull null,
                    completion = rule.money("completion") ?: pricing?.money("completion") ?: return@mapNotNull null,
                )
            },
            reasoning = m.obj("reasoning")?.let(::reasoningSupport),
        )
    }.distinctBy { it.id }
}

/** 대화를 보관하지 않는 제공사 목록을 모델별로 묶는다. */
fun parseNoRetention(json: String): NoRetentionModels {
    val root = runCatching { JsonParser.parseString(json).asJsonObject }.getOrNull() ?: return emptyMap()
    return root.items("data").filter { it.isJsonObject }.map { it.asJsonObject }
        .mapNotNull { item -> item.str("model_id")?.let { it to (item.str("safety_retention") == "true") } }
        .groupBy({ it.first }, { it.second })
        .mapValues { (_, safety) -> safety.all { it } }
}

private fun reasoningSupport(json: JsonObject) = ReasoningSupport(
    efforts = when {
        // null이면 모든 강도를 받는다는 뜻이다. 강도와 토큰 예산을 바꿔 주는 모델도 마찬가지다.
        json.get("supported_efforts")?.isJsonNull == true || json.str("supports_max_tokens") == "true" &&
            !json.has("supported_efforts") -> ReasoningEffort.LEVELS.map { it.slug }
        else -> json.items("supported_efforts").filter { it.isJsonPrimitive }.map { it.asString }
    },
    mandatory = json.str("mandatory") == "true",
    defaultEffort = json.str("default_effort").orEmpty(),
)
