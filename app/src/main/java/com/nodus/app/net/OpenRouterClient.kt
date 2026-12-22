package com.nodus.app.net

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.nodus.app.data.AppSettings
import com.nodus.app.data.Attachment
import com.nodus.app.data.ChatMessage
import com.nodus.app.data.Citation
import com.nodus.app.data.ModelInfo
import com.nodus.app.data.PdfEngine
import com.nodus.app.data.PriceRule
import com.nodus.app.data.ReasoningSupport
import com.nodus.app.data.Role
import com.nodus.app.logic.Compression
import com.nodus.app.logic.ReasoningChoice
import com.nodus.app.logic.ReasoningEffort
import com.nodus.app.logic.fenced
import java.io.IOException
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

sealed interface StreamEvent {
    /** 생성 ID와 실제로 응답한 모델. */
    data class Meta(val id: String, val model: String) : StreamEvent
    data class Text(val delta: String) : StreamEvent
    data class Reasoning(val delta: String) : StreamEvent
    data class Cite(val citation: Citation) : StreamEvent
    data class Finish(val reason: String) : StreamEvent
    data class Usage(
        val cost: Double?,
        val outputTokens: Int?,
        val promptTokens: Int? = null,
        val reasoningTokens: Int = 0,
        /** 입력 중 캐시에서 읽은 토큰과 캐시에 저장한 토큰. 모르면 null이다. */
        val cachedTokens: Int? = null,
        val writtenTokens: Int? = null,
    ) : StreamEvent
}

class ApiException(val code: Int, message: String) : IOException(message)

/** isKeyLimit=true이면 계정 잔액이 아니라 이 API 키에 걸린 한도의 잔여액이다. */
data class Balance(val remaining: Double, val isKeyLimit: Boolean)

object ChatRequest {
    const val STRICT_TEMPERATURE = 0.05
    const val STRICT_TOP_P = 0.3

    fun online(model: String): String = if (model.endsWith(":online")) model else "$model:online"

    /**
     * fallback이 있으면 `models` 배열 라우팅을, 없으면 단일 `model`을 쓴다.
     * @param cacheSession 이전 대화를 캐시에 저장하려면 대화의 ID. 같은 ID의 요청은 캐시가 있는 같은 제공사로 간다.
     */
    fun build(
        settings: AppSettings,
        model: String,
        fallback: String?,
        systemPrompt: String,
        history: List<ChatMessage>,
        maxTokens: Int?,
        includeSampling: Boolean = true,
        reasoning: ReasoningChoice = ReasoningChoice.Default,
        vision: Boolean = true,
        cacheSession: String? = null,
        readFile: (Attachment) -> ByteArray? = { null },
    ): JsonObject {
        val slugs = listOfNotNull(model, fallback).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            .map { if (settings.webSearch) online(it) else it }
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

    fun compress(model: String, text: String, maxTokens: Int): JsonObject = JsonObject().apply {
        addProperty("model", model)
        add("messages", JsonArray().apply {
            add(message("system", Compression.INSTRUCTION))
            add(message("user", "<prompt>\n$text\n</prompt>"))
        })
        addProperty("stream", true)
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
                parts.add(textPart("[이미지 ${file.name}: 이 모델은 이미지를 읽지 못해 제외함]"))
                continue
            }
            val bytes = readFile(file)
            parts.add(
                when {
                    bytes == null -> textPart("[첨부 파일 ${file.name}: 이 기기에 파일이 없어 내용을 보내지 못함]")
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
                    else -> textPart("첨부 파일: ${file.name}\n" + fenced(bytes.toString(Charsets.UTF_8), file.name))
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

class OpenRouterClient(baseUrl: String = "https://openrouter.ai/api/v1/") {
    private val base = baseUrl.toHttpUrl()
    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .build()

    fun stream(apiKey: String, body: JsonObject): Flow<StreamEvent> = eventStream(
        http,
        request = {
            request(apiKey, "chat/completions")
                .header("Accept", "text/event-stream")
                .post(body.toString().toRequestBody("application/json".toMediaType()))
                .build()
        },
        read = ::read,
    )

    private fun read(response: Response, emit: (StreamEvent) -> Boolean) {
        if (!response.isSuccessful) throw apiError(response.code, response.body?.string().orEmpty())
        val source = response.body?.source() ?: throw IOException("응답 본문이 비어 있습니다.")
        var finished = false
        var metaSent = false
        // 상태 코드가 200이어도 SSE가 아니라 오류 JSON이 올 수 있어, 첫 데이터가 오기 전의 글을 모아 둔다.
        val other = StringBuilder()
        var streamed = false
        while (true) {
            val line = source.readUtf8Line() ?: break
            // ": OPENROUTER PROCESSING" 같은 주석(keep-alive)과 빈 줄은 건너뛴다.
            if (!line.startsWith("data:")) {
                if (!streamed && !line.startsWith(":") && other.length < MAX_ERROR_BODY) other.append(line).append('\n')
                continue
            }
            streamed = true
            val data = line.removePrefix("data:").trim()
            if (data == "[DONE]") return
            val chunk = runCatching { JsonParser.parseString(data).asJsonObject }.getOrNull() ?: continue

            errorIn(chunk)?.let { throw it }

            if (!metaSent) {
                val id = chunk.str("id")
                if (id != null) {
                    metaSent = true
                    if (!emit(StreamEvent.Meta(id, chunk.str("model").orEmpty()))) return
                }
            }
            val choice = chunk.arr("choices")?.firstOrNull()?.takeIf { it.isJsonObject }?.asJsonObject
            val delta = choice?.obj("delta")
            delta?.str("reasoning")?.takeIf { it.isNotEmpty() }?.let { if (!emit(StreamEvent.Reasoning(it))) return }
            delta?.str("content")?.takeIf { it.isNotEmpty() }?.let { if (!emit(StreamEvent.Text(it))) return }
            delta?.arr("annotations")?.forEach { item ->
                val cite = item.takeIf { it.isJsonObject }?.asJsonObject?.obj("url_citation") ?: return@forEach
                val url = cite.str("url") ?: return@forEach
                emit(StreamEvent.Cite(Citation(cite.str("title") ?: url, url)))
            }
            if (choice != null && (choice.has("error") || choice.str("finish_reason") == "error")) {
                throw errorIn(choice) ?: ApiException(0, "모델 제공사에서 오류가 발생했습니다.")
            }
            choice?.str("finish_reason")?.let {
                finished = true
                if (!emit(StreamEvent.Finish(it))) return
            }
            chunk.obj("usage")?.let {
                val reasoning = it.obj("completion_tokens_details")?.count("reasoning_tokens") ?: 0
                val prompt = it.obj("prompt_tokens_details")
                val usage = StreamEvent.Usage(
                    it.money("cost"), it.count("completion_tokens"), it.count("prompt_tokens"), reasoning,
                    prompt?.count("cached_tokens"), prompt?.count("cache_write_tokens"),
                )
                if (!emit(usage)) return
            }
        }
        if (finished) return
        if (streamed || other.isBlank()) throw IOException("응답이 끝나기 전에 연결이 끊겼습니다.")
        throw runCatching { JsonParser.parseString(other.toString()).asJsonObject }.getOrNull()?.let(::errorIn)
            ?: IOException("서버가 답변이 아닌 다른 형식의 응답을 보냈습니다. 네트워크의 로그인 페이지나 프록시를 확인하세요.")
    }

    /** 키가 유효하지 않으면 ApiException(401)을 던진다. */
    suspend fun checkKey(apiKey: String): Unit = withContext(Dispatchers.IO) { getData(apiKey, "key") }

    /** OpenRouter의 모든 모델. 로그인 없이 조회할 수 있다. */
    suspend fun models(): List<ModelInfo> = withContext(Dispatchers.IO) {
        val url = base.newBuilder().addPathSegment("models").addQueryParameter("output_modalities", "all").build()
        http.newCall(Request.Builder().url(url).build()).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw apiError(response.code, text)
            parseModels(text).ifEmpty { throw IOException("모델 목록 응답 형식이 다릅니다.") }
        }
    }

    /**
     * 계정 잔액(/credits)을 조회한다. 키 권한 때문에 401/403이면 /key의 키 한도 잔여액을 쓰고,
     * 키에 한도가 없으면 원래 오류를 던진다.
     */
    suspend fun balance(apiKey: String): Balance = withContext(Dispatchers.IO) {
        try {
            val data = getData(apiKey, "credits")
            val total = data.dbl("total_credits") ?: throw IOException("잔액 응답 형식이 다릅니다.")
            Balance(total - (data.dbl("total_usage") ?: 0.0), isKeyLimit = false)
        } catch (e: ApiException) {
            if (e.code != 401 && e.code != 403) throw e
            val left = runCatching { getData(apiKey, "key").dbl("limit_remaining") }.getOrNull() ?: throw e
            Balance(left, isKeyLimit = true)
        }
    }

    /** 중단된 요청처럼 usage 청크를 받지 못한 생성의 비용을 나중에 조회한다. */
    suspend fun generationCost(apiKey: String, id: String): Double? = withContext(Dispatchers.IO) {
        for (wait in longArrayOf(1500, 3000, 6000, 12000)) {
            delay(wait)
            val cost = try {
                getData(apiKey, "generation", id).money("total_cost")
            } catch (_: IOException) {
                null
            }
            if (cost != null) return@withContext cost
        }
        null
    }

    private fun getData(apiKey: String, path: String, id: String? = null): JsonObject =
        http.newCall(request(apiKey, path, id).get().build()).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw apiError(response.code, text)
            runCatching { JsonParser.parseString(text).asJsonObject }.getOrNull()?.obj("data")
                ?: throw IOException("응답 형식이 다릅니다.")
        }

    private fun request(apiKey: String, path: String, id: String? = null): Request.Builder {
        val url = base.newBuilder().addPathSegments(path)
            .apply { if (id != null) addQueryParameter("id", id) }
            .build()
        return Request.Builder().url(url).bearer(apiKey)
    }

    private companion object {
        const val MAX_ERROR_BODY = 64 * 1024
    }
}

/** 요청을 보내고 [read]가 읽은 이벤트를 차례로 내보낸다. 수집을 취소하면 awaitClose가 HTTP 연결을 끊는다. */
internal fun eventStream(
    http: OkHttpClient,
    request: () -> Request,
    read: (Response, (StreamEvent) -> Boolean) -> Unit,
): Flow<StreamEvent> = callbackFlow {
    val call = http.newCall(request())

    /** 사용자가 중단해 연결을 끊었을 때 나는 오류는 통신 오류가 아니다. */
    fun fail(e: IOException) {
        if (isActive) close(e)
    }
    call.enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) = fail(e)

        override fun onResponse(call: Call, response: Response) {
            try {
                response.use { read(it) { event -> trySendBlocking(event).isSuccess } }
                close()
            } catch (e: IOException) {
                fail(e)
            } catch (e: RuntimeException) {
                // 예상과 다른 형식의 응답 때문에 앱이 종료되지 않게 한다.
                fail(IOException("응답을 해석할 수 없습니다.", e))
            }
        }
    })
    awaitClose { call.cancel() }
}

internal fun apiError(code: Int, body: String): ApiException {
    val error = runCatching { JsonParser.parseString(body).asJsonObject }.getOrNull()?.let(::errorIn)
    return ApiException(code, error?.message ?: body.take(200).ifBlank { "알 수 없는 오류" })
}

/** "error" 항목을 읽는다. 객체가 보통이지만 글자만 오기도 하고, code가 숫자가 아니면 0으로 둔다. */
internal fun errorIn(json: JsonObject): ApiException? {
    json.str("error")?.let { return ApiException(0, it) }
    val error = json.obj("error") ?: return null
    val message = error.str("message") ?: "알 수 없는 오류"
    val detail = error.obj("metadata")?.str("raw")?.take(300)
    return ApiException(error.int("code") ?: 0, if (detail == null) message else "$message ($detail)")
}

/** 복사할 때 섞여 든 한글이나 보이지 않는 문자는 HTTP 헤더에 넣을 수 없어 OkHttp가 IllegalArgumentException을 던진다. */
internal fun checkToken(token: String) {
    if (token.any { it !in '!'..'~' }) throw ApiException(401, "키에 쓸 수 없는 문자가 섞여 있습니다. 다시 복사하세요.")
}

internal fun Request.Builder.bearer(token: String): Request.Builder {
    checkToken(token)
    return header("Authorization", "Bearer $token")
}

/** 목록에 자격 조건을 알려 주는 필드가 없어 설명문으로 판별한다. 엔드포인트가 빈 것은 정상 별칭과 라우터도 마찬가지다. */
private val approvalPattern = Regex(
    "access is limited|organizations? (?:verified|approved)|" +
        "for approved (?:defenders|organizations|users|researchers)|trusted access|byok only",
    RegexOption.IGNORE_CASE,
)

fun needsApproval(description: String): Boolean = approvalPattern.containsMatchIn(description)

private const val CHAT_ENDPOINT = "/api/v1/chat/completions"

fun parseModels(json: String): List<ModelInfo> {
    val root = runCatching { JsonParser.parseString(json).asJsonObject }.getOrNull() ?: return emptyList()
    return root.items("data").filter { it.isJsonObject }.mapNotNull { item ->
        val m = item.asJsonObject
        val id = m.str("id") ?: return@mapNotNull null
        val pricing = m.obj("pricing")
        val endpoints = m.items("endpoints").filter { it.isJsonPrimitive }.map { it.asString }
        // endpoints 정보가 없으면 막지 않고 채팅 가능으로 본다.
        val chat = endpoints.isEmpty() || CHAT_ENDPOINT in endpoints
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
            vision = m.obj("architecture")?.arr("input_modalities")?.any { it.isJsonPrimitive && it.asString == "image" } ?: true,
            usage = if (chat) "" else endpoints.first().substringAfter("/v1/"),
            sampling = m.get("supported_parameters") == null ||
                m.items("supported_parameters").any { it.isJsonPrimitive && it.asString == "temperature" },
            restricted = needsApproval(m.str("description").orEmpty()),
            expires = m.str("expiration_date").orEmpty().take(10),
            created = m.dbl("created")?.toLong() ?: 0,
            priceRules = pricing?.items("overrides").orEmpty().filter { it.isJsonObject }.mapNotNull {
                val rule = it.asJsonObject
                PriceRule(
                    minTokens = rule.count("min_prompt_tokens") ?: 0,
                    days = rule.items("utc_days").filter { day -> day.isJsonPrimitive }.map { day -> day.asString.lowercase() },
                    start = rule.int("utc_start"),
                    end = rule.int("utc_end"),
                    prompt = rule.money("prompt") ?: return@mapNotNull null,
                    completion = rule.money("completion") ?: return@mapNotNull null,
                )
            },
            reasoning = m.obj("reasoning")?.let(::reasoningSupport),
        )
    }.distinctBy { it.id }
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

private fun JsonElement?.present(): JsonElement? = this?.takeIf { !it.isJsonNull }
internal fun JsonObject.obj(key: String): JsonObject? = get(key).present()?.takeIf { it.isJsonObject }?.asJsonObject
internal fun JsonObject.arr(key: String): JsonArray? = get(key).present()?.takeIf { it.isJsonArray }?.asJsonArray
internal fun JsonObject.items(key: String): List<JsonElement> = arr(key)?.toList().orEmpty()
internal fun JsonObject.str(key: String): String? =
    get(key).present()?.takeIf { it.isJsonPrimitive }?.asString
/** NaN과 무한대는 계산을 망가뜨리고 JSON으로 다시 저장할 수도 없어 값이 없는 것으로 본다. */
internal fun JsonObject.dbl(key: String): Double? = str(key)?.toDoubleOrNull()?.takeIf { it.isFinite() }
internal fun JsonObject.int(key: String): Int? = dbl(key)?.toInt()

/** 금액과 가격. 음수를 받으면 사용액이 줄어 한도가 무너지므로 값이 없는 것으로 본다. */
internal fun JsonObject.money(key: String): Double? = dbl(key)?.takeIf { it >= 0 }

/** 토큰 수처럼 음수일 수 없는 정수 */
internal fun JsonObject.count(key: String): Int? = int(key)?.takeIf { it >= 0 }
