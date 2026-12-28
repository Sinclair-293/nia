package com.nodus.app.net

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.nodus.app.Outside
import com.nodus.app.data.AppSettings
import com.nodus.app.data.Endpoint
import com.nodus.app.data.Role
import com.nodus.app.tr
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/** OpenRouter를 거치지 않고 바로 보내는 곳 */
sealed interface Direct {
    val label: String

    fun key(settings: AppSettings): String
}

/** 사용자가 등록한 AI 서버 */
data class Registered(val endpoint: Endpoint) : Direct {
    override val label get() = "@${endpoint.name}"

    override fun key(settings: AppSettings) = endpoint.key.trim()
}

/** 승인받은 조직에만 모델을 열어 주는 제공사. 사용자가 발급받은 API 키로 OpenRouter를 거치지 않고 직접 연결한다. */
enum class Provider(override val label: String, private val prefix: String, private val limitedName: String, val keyHint: String, val models: String) : Direct {
    ANTHROPIC("Anthropic", "anthropic/", "claude-mythos", "sk-ant-...", "Mythos"),
    OPENAI("OpenAI", "openai/", "cyber", "sk-...", "Cyber");

    /** 제공사의 모델 이름이 승인이 필요한 종류인지. */
    fun isLimited(name: String): Boolean = limitedName in name

    /** OpenRouter의 이름을 제공사의 이름으로 바꾼다. Anthropic은 버전에 점 대신 붙임표를 쓴다. */
    fun modelId(slug: String): String = slug.trim().removeSuffix(ONLINE).removePrefix(prefix)
        .let { if (this == ANTHROPIC) it.replace('.', '-') else it }

    override fun key(settings: AppSettings): String = when (this) {
        ANTHROPIC -> settings.anthropicKey
        OPENAI -> settings.openAiKey
    }.trim()

    fun withKey(settings: AppSettings, key: String): AppSettings = when (this) {
        ANTHROPIC -> settings.copy(anthropicKey = key)
        OPENAI -> settings.copy(openAiKey = key)
    }

    companion object {
        private const val ONLINE = ":online"

        /** 제공사의 키로 쓸 수 있는 모델이면 그 제공사. 목록에 없는 새 모델도 이름으로 알아본다. */
        fun of(slug: String, restricted: Boolean = false): Provider? {
            val id = slug.trim().removeSuffix(ONLINE)
            if (':' in id) return null // :batch 같은 변형은 OpenRouter에만 있다.
            return entries.firstOrNull { id.startsWith(it.prefix) && (restricted || it.isLimited(id)) }
        }
    }
}

object DirectRequest {
    /** Anthropic은 max_tokens를 생략할 수 없다. */
    private const val DEFAULT_MAX_TOKENS = 64_000

    /**
     * [ChatRequest]가 만든 본문을 제공사의 형식으로 바꾼다. 두 제공사의 이 모델들은 temperature를 받지 않아 넣지 않는다.
     * @param summary 추론 요약을 요청할지
     */
    fun from(direct: Direct, body: JsonObject, summary: Boolean = true): JsonObject = when (direct) {
        is Provider -> from(direct, body, summary)
        is Registered -> EndpointRequest.from(direct.endpoint, body)
    }

    private fun from(provider: Provider, body: JsonObject, summary: Boolean): JsonObject {
        val messages = body.items("messages").map { it.asJsonObject }
        val system = messages.filter { it.str("role") == "system" }.mapNotNull { it.str("content") }.joinToString("\n\n")
        val turns = messages.filter { it.str("role") != "system" }
        val effort = body.obj("reasoning")?.str("effort")
        val maxTokens = body.int("max_tokens")
        return JsonObject().apply {
            addProperty("model", provider.modelId(body.str("model").orEmpty()))
            addProperty("stream", true)
            when (provider) {
                Provider.ANTHROPIC -> {
                    if (system.isNotBlank()) addProperty("system", system)
                    // 첫 메시지는 사용자의 것이어야 한다.
                    add("messages", convert(turns.dropWhile { it.str("role") == Role.ASSISTANT }, ::anthropicPart))
                    addProperty("max_tokens", maxTokens ?: DEFAULT_MAX_TOKENS)
                    body.obj("cache_control")?.let { add("cache_control", it) }
                    add("thinking", JsonObject().apply {
                        addProperty("type", "adaptive")
                        if (summary) addProperty("display", "summarized")
                    })
                    if (effort != null) add("output_config", JsonObject().apply {
                        // 추론을 끄거나 low보다 낮출 수 없다.
                        addProperty("effort", if (effort == "none" || effort == "minimal") "low" else effort)
                    })
                }
                Provider.OPENAI -> {
                    if (system.isNotBlank()) addProperty("instructions", system)
                    add("input", convert(turns, ::openAiPart))
                    // 생략하면 답변이 OpenAI 서버에 30일 이상 저장된다.
                    addProperty("store", false)
                    if (maxTokens != null) addProperty("max_output_tokens", maxTokens)
                    val reasoning = JsonObject().apply {
                        if (effort != null) addProperty("effort", effort)
                        if (summary) addProperty("summary", "auto")
                    }
                    if (reasoning.size() > 0) add("reasoning", reasoning)
                }
            }
        }
    }

    private fun convert(messages: List<JsonObject>, part: (JsonObject) -> JsonObject) = JsonArray().apply {
        messages.forEach { message ->
            add(JsonObject().apply {
                addProperty("role", message.str("role"))
                val parts = message.arr("content")
                if (parts == null) addProperty("content", message.str("content"))
                else add("content", JsonArray().apply { parts.forEach { add(part(it.asJsonObject)) } })
            })
        }
    }

    private fun anthropicPart(part: JsonObject): JsonObject {
        if (part.str("type") != "image_url") return part
        val data = part.obj("image_url")?.str("url").orEmpty()
        return JsonObject().apply {
            addProperty("type", "image")
            add("source", JsonObject().apply {
                addProperty("type", "base64")
                addProperty("media_type", data.substringAfter("data:").substringBefore(';'))
                addProperty("data", data.substringAfter(','))
            })
        }
    }

    private fun openAiPart(part: JsonObject) = JsonObject().apply {
        when (part.str("type")) {
            "image_url" -> {
                addProperty("type", "input_image")
                addProperty("detail", "auto")
                addProperty("image_url", part.obj("image_url")?.str("url"))
            }
            else -> {
                addProperty("type", "input_text")
                addProperty("text", part.str("text"))
            }
        }
    }
}

/** 제공사의 API에 직접 연결한다. Anthropic은 Messages API, OpenAI는 Responses API를 쓴다. */
class DirectClient(
    anthropicUrl: String = Outside.urls.anthropic,
    openAiUrl: String = Outside.urls.openAi,
) {
    private val bases = mapOf(Provider.ANTHROPIC to anthropicUrl.toHttpUrl(), Provider.OPENAI to openAiUrl.toHttpUrl())
    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(600, TimeUnit.SECONDS) // 추론이 길면 첫 글자까지 몇 분이 걸린다.
        .writeTimeout(120, TimeUnit.SECONDS)
        .dispatcher(manyStreams())
        // OkHttp는 다른 주소로 넘어갈 때 Authorization만 지우고 x-api-key는 그대로 보낸다.
        .followRedirects(false)
        .build()

    private val endpoints = EndpointClient()

    /** @param slug 화면에 표시할 OpenRouter 방식의 모델 이름 */
    fun stream(direct: Direct, apiKey: String, slug: String, body: JsonObject): Flow<StreamEvent> = when (direct) {
        is Provider -> stream(direct, apiKey, slug, body)
        is Registered -> endpoints.stream(direct.endpoint, slug, body)
    }

    private fun stream(provider: Provider, apiKey: String, slug: String, body: JsonObject): Flow<StreamEvent> = eventStream(
        http,
        request = {
            request(provider, apiKey, if (provider == Provider.ANTHROPIC) "messages" else "responses")
                .header("Accept", "text/event-stream")
                .post(body.toString().toRequestBody("application/json".toMediaType()))
                .build()
        },
        read = { response, emit -> read(provider, slug, response, emit) },
    )

    /** 이 키로 볼 수 있는 모델의 이름. 키가 틀리면 ApiException(401)을 던진다. */
    suspend fun models(provider: Provider, apiKey: String): List<String> = withContext(Dispatchers.IO) {
        val path = if (provider == Provider.ANTHROPIC) "models?limit=1000" else "models"
        http.newCall(request(provider, apiKey, path).get().build()).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw apiError(response.code, text)
            val root = runCatching { JsonParser.parseString(text).asJsonObject }.getOrNull() ?: throw IOException(tr(
                "응답 형식이 다릅니다.",
                "Unexpected response format.",
            ))
            root.items("data").filter { it.isJsonObject }.mapNotNull { it.asJsonObject.str("id") }
        }
    }

    private fun request(provider: Provider, apiKey: String, path: String): Request.Builder {
        val url = bases.getValue(provider).resolve(path) ?: throw IOException(tr("주소가 올바르지 않습니다.", "The address is not valid."))
        val builder = Request.Builder().url(url)
        if (provider == Provider.OPENAI) return builder.bearer(apiKey)
        checkToken(apiKey)
        return builder.header("x-api-key", apiKey).header("anthropic-version", "2026-10-21")
    }

    private fun read(provider: Provider, slug: String, response: Response, emit: (StreamEvent) -> Boolean) {
        if (!response.isSuccessful) throw apiError(response.code, response.body?.string().orEmpty())
        val source = response.body?.source() ?: throw IOException(tr("응답 본문이 비어 있습니다.", "The response body is empty."))
        val reader = if (provider == Provider.ANTHROPIC) AnthropicReader(slug) else OpenAiReader(slug)
        var open = true
        while (true) {
            val line = source.readUtf8Line() ?: break
            if (!line.startsWith("data:")) continue
            val event = runCatching { JsonParser.parseString(line.removePrefix("data:")).asJsonObject }.getOrNull() ?: continue
            errorIn(event)?.let { throw it }
            reader.read(event) { if (open) open = emit(it) }
            if (reader.done || !open) return
        }
        throw IOException(tr("응답이 끝나기 전에 연결이 끊겼습니다.", "The connection was lost before the response finished."))
    }
}

/** 제공사마다 다른 스트림 이벤트 하나를 앱의 이벤트로 바꾼다. */
private abstract class EventReader(protected val slug: String) {
    var done = false
        protected set
    protected var reasoned = false

    abstract fun read(event: JsonObject, emit: (StreamEvent) -> Unit)

    protected fun text(value: String?, emit: (StreamEvent) -> Unit) {
        if (!value.isNullOrEmpty()) emit(StreamEvent.Text(value))
    }

    protected fun reasoning(value: String?, emit: (StreamEvent) -> Unit) {
        if (value.isNullOrEmpty()) return
        reasoned = true
        emit(StreamEvent.Reasoning(value))
    }
}

private class AnthropicReader(slug: String) : EventReader(slug) {
    override fun read(event: JsonObject, emit: (StreamEvent) -> Unit) {
        when (event.str("type")) {
            "message_start" -> {
                val message = event.obj("message") ?: return
                emit(StreamEvent.Meta(message.str("id").orEmpty(), slug))
                message.obj("usage")?.let { emit(usage(it, output = false)) }
            }
            "content_block_start" -> {
                val block = event.obj("content_block")
                if (block?.str("type") == "thinking" && reasoned) reasoning("\n\n", emit)
                text(block?.str("text"), emit)
            }
            "content_block_delta" -> {
                val delta = event.obj("delta")
                text(delta?.str("text"), emit)
                reasoning(delta?.str("thinking"), emit)
            }
            "message_delta" -> {
                event.obj("usage")?.let { emit(usage(it, output = true)) }
                when (val reason = event.obj("delta")?.str("stop_reason")) {
                    null -> {}
                    "end_turn", "stop_sequence" -> emit(StreamEvent.Finish("stop"))
                    "max_tokens", "model_context_window_exceeded" -> emit(StreamEvent.Finish("length"))
                    else -> emit(StreamEvent.Finish(reason))
                }
            }
            "message_stop" -> done = true
        }
    }

    /** message_start의 출력 토큰은 아직 다 세지 않은 값이다. */
    private fun usage(json: JsonObject, output: Boolean): StreamEvent.Usage {
        // input_tokens에는 캐시를 거친 토큰이 빠져 있다.
        val written = json.count("cache_creation_input_tokens")
        val cached = json.count("cache_read_input_tokens")
        val input = json.count("input_tokens")?.let { it + (written ?: 0) + (cached ?: 0) }
        return StreamEvent.Usage(
            cost = null,
            outputTokens = if (output) json.count("output_tokens") else null,
            promptTokens = input,
            reasoningTokens = json.obj("output_tokens_details")?.count("thinking_tokens") ?: 0,
            cachedTokens = cached,
            writtenTokens = written,
        )
    }
}

private class OpenAiReader(slug: String) : EventReader(slug) {
    private var refused = false

    override fun read(event: JsonObject, emit: (StreamEvent) -> Unit) {
        when (event.str("type")) {
            "response.created" -> emit(StreamEvent.Meta(event.obj("response")?.str("id").orEmpty(), slug))
            "response.output_text.delta" -> text(event.str("delta"), emit)
            "response.refusal.delta" -> {
                refused = true
                text(event.str("delta"), emit)
            }
            "response.reasoning_summary_part.added" -> if (reasoned) reasoning("\n\n", emit)
            "response.reasoning_summary_text.delta" -> reasoning(event.str("delta"), emit)
            "response.completed", "response.incomplete" -> {
                val response = event.obj("response")
                response?.obj("usage")?.let {
                    val reasoning = it.obj("output_tokens_details")?.count("reasoning_tokens") ?: 0
                    val input = it.obj("input_tokens_details")
                    emit(
                        StreamEvent.Usage(
                            null, it.count("output_tokens"), it.count("input_tokens"), reasoning,
                            input?.count("cached_tokens"), input?.count("cache_write_tokens"),
                        ),
                    )
                }
                val reason = response?.obj("incomplete_details")?.str("reason")
                emit(StreamEvent.Finish(if (refused) "refusal" else if (reason == "max_output_tokens") "length" else reason ?: "stop"))
                done = true
            }
            "response.failed" -> throw event.obj("response")?.let(::errorIn) ?: ApiException(0, tr(
                "모델 제공사에서 오류가 발생했습니다.",
                "The model provider reported an error.",
            ))
            "error" -> throw ApiException(0, event.str("message") ?: tr("알 수 없는 오류", "Unknown error"))
        }
    }
}
