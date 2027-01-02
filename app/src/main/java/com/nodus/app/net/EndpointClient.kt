package com.nodus.app.net

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import com.nodus.app.data.Endpoint
import com.nodus.app.data.EndpointModel
import com.nodus.app.logic.EndpointRules
import com.nodus.app.logic.modelId
import com.nodus.app.tr
import java.io.IOException
import java.net.InetAddress
import java.net.Proxy
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

object EndpointRequest {
    /** [ChatRequest]가 만든 본문에서 OpenAI 방식의 서버가 모두 아는 항목만 남긴다. */
    fun from(endpoint: Endpoint, body: JsonObject): JsonObject = JsonObject().apply {
        addProperty("model", endpoint.modelId(body.str("model").orEmpty()))
        add("messages", messages(body.items("messages").map { it.asJsonObject }))
        addProperty("stream", true)
        // 켜지 않으면 토큰 수를 알려 주지 않는다.
        add(STREAM_OPTIONS, JsonObject().apply { addProperty("include_usage", true) })
        for (name in listOf("temperature", "top_p", MAX_TOKENS)) body.get(name)?.let { add(name, it) }
        body.obj("reasoning")?.str("effort")?.let { addProperty(EFFORT, it) }
    }

    /**
     * 글만 있는 메시지는 배열이 아닌 글로 보낸다. 배열을 받지 못하는 모델이 있다.
     * 사용자와 AI가 번갈아 말해야 하는 모델도 있어, 같은 쪽의 글이 이어지면 합친다.
     */
    private fun messages(all: List<JsonObject>): JsonArray {
        val merged = mutableListOf<Pair<String, JsonElement>>()
        for (message in all) {
            val role = message.str("role").orEmpty()
            val content = flat(message.get("content"))
            val last = merged.lastOrNull()
            when {
                content.isJsonPrimitive && content.asString.isBlank() -> {}
                last != null && last.first == role && last.second.isJsonPrimitive && content.isJsonPrimitive ->
                    merged[merged.lastIndex] = role to JsonPrimitive(last.second.asString + "\n\n" + content.asString)
                else -> merged += role to content
            }
        }
        return JsonArray().apply {
            merged.forEach { (role, content) ->
                add(JsonObject().apply {
                    addProperty("role", role)
                    add("content", content)
                })
            }
        }
    }

    private fun flat(content: JsonElement): JsonElement {
        if (!content.isJsonArray) return content
        val parts = content.asJsonArray.map { it.asJsonObject }
        return if (parts.any { it.str("type") != "text" }) content
        else JsonPrimitive(parts.joinToString("\n\n") { it.str("text").orEmpty() })
    }

    const val STREAM_OPTIONS = "stream_options"
    const val MAX_TOKENS = "max_tokens"
    const val EFFORT = "reasoning_effort"
}

/** 서버가 모델 목록이 아닌 것을 보냈을 때 */
class NoModelList : IOException(tr("모델 목록 응답 형식이 다릅니다.", "Unexpected format in the model list response."))

/** 사용자가 등록한 서버에 OpenAI 방식으로 연결한다. */
class EndpointClient {
    private val secure = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.MINUTES) // 집의 PC는 모델을 올리고 긴 글을 읽는 데만 몇 분이 걸린다.
        .writeTimeout(120, TimeUnit.SECONDS)
        .dispatcher(manyStreams())
        // 다른 주소로 넘어가면 확인한 규칙이 소용없어진다.
        .followRedirects(false)
        .build()

    /** 암호화하지 않는 연결. 인터넷으로 나가지 않는 주소에만 쓴다. */
    private val plain = secure.newBuilder().proxy(Proxy.NO_PROXY).dns(PrivateDns).build()

    /** 서버가 거부한 요청 항목. 보낼 때마다 거부당하면 요청이 두 배로 나간다. */
    private val refused = ConcurrentHashMap<String, Set<String>>()

    /** @param slug 화면에 표시할 모델 이름 */
    fun stream(endpoint: Endpoint, slug: String, body: JsonObject): Flow<StreamEvent> = flow {
        while (true) {
            val known = refused[slug].orEmpty()
            val sent = trim(body, known)
            var started = false
            try {
                eventStream(
                    client(endpoint),
                    request = {
                        request(endpoint, "chat/completions")
                            .header("Accept", "text/event-stream")
                            .post(sent.toString().toRequestBody("application/json".toMediaType()))
                            .build()
                    },
                    read = { response, emit -> readChat(response, emit, slug) },
                ).collect {
                    started = true
                    emit(it)
                }
                return@flow
            } catch (e: ApiException) {
                val item = if (started) null else rejected(e, sent)
                if (item == null || item in known) throw e
                refused.merge(slug, setOf(item), Set<String>::plus)
            }
        }
    }

    /** 오류가 가리키는, 빼거나 바꾸면 될 항목. 그런 오류가 아니면 null이다. */
    private fun rejected(e: ApiException, sent: JsonObject): String? {
        if (e.code != 400 && e.code != 422) return null
        fun says(pattern: String) = Regex(pattern, RegexOption.IGNORE_CASE).containsMatchIn(e.message.orEmpty())
        return when {
            sent.has(EndpointRequest.MAX_TOKENS) && says("(?:unsupported|not supported|instead).*$NEW_MAX_TOKENS|$NEW_MAX_TOKENS.*instead") -> EndpointRequest.MAX_TOKENS
            sent.has(EndpointRequest.STREAM_OPTIONS) && says("stream_options|include_usage") -> EndpointRequest.STREAM_OPTIONS
            sent.has(EndpointRequest.EFFORT) && says("reasoning|effort|think") -> effort(sent)
            sent.has("temperature") && says("temperature|top_p|sampling") -> "temperature"
            else -> null
        }
    }

    /** 끄기만 거부하고 다른 강도는 받는 모델이 있어 강도마다 따로 기억한다. */
    private fun effort(body: JsonObject) = "${EndpointRequest.EFFORT}=${body.str(EndpointRequest.EFFORT)}"

    private fun trim(body: JsonObject, refused: Set<String>): JsonObject = body.deepCopy().apply {
        if (EndpointRequest.STREAM_OPTIONS in refused) remove(EndpointRequest.STREAM_OPTIONS)
        if (effort(this) in refused) remove(EndpointRequest.EFFORT)
        if ("temperature" in refused) {
            remove("temperature")
            remove("top_p")
        }
        // 길이 제한은 비용을 지키는 것이라 빼지 않고 새 이름으로 바꾼다.
        if (EndpointRequest.MAX_TOKENS in refused) remove(EndpointRequest.MAX_TOKENS)?.let { add(NEW_MAX_TOKENS, it) }
    }

    /** 서버의 모델 목록. 키가 틀리면 ApiException(401이나 403)을 던진다. */
    suspend fun models(endpoint: Endpoint): List<EndpointModel> = withContext(Dispatchers.IO) {
        client(endpoint).newCall(request(endpoint, "models").get().build()).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw apiError(response.code, text)
            parseEndpointModels(text) ?: throw NoModelList()
        }
    }

    private fun client(endpoint: Endpoint) = if (endpoint.url.startsWith("https://")) secure else plain

    private fun request(endpoint: Endpoint, path: String): Request.Builder {
        val url: HttpUrl = "${endpoint.url}/$path".toHttpUrlOrNull() ?: throw ApiException(0, tr("주소가 올바르지 않습니다.", "The address is not valid."))
        // 숫자로 적은 주소는 DNS에 묻지 않으므로 여기서 확인한다.
        if (!url.isHttps) EndpointRules.literal(url.host)?.let { if (!EndpointRules.isPrivate(it)) throw exposed() }
        val builder = Request.Builder().url(url)
        val key = endpoint.key.trim()
        return if (key.isEmpty()) builder else builder.bearer(key)
    }

    private object PrivateDns : Dns {
        override fun lookup(hostname: String): List<InetAddress> =
            Dns.SYSTEM.lookup(hostname).also { found -> if (!found.all(EndpointRules::isPrivate)) throw exposed() }
    }

    private companion object {
        const val NEW_MAX_TOKENS = "max_completion_tokens"

        fun exposed() = ApiException(0, tr(
            "인터넷으로 나가는 주소라 http로는 보내지 않습니다. 대화와 키가 암호화되지 않습니다. https 주소를 쓰거나 같은 Wi-Fi, Tailscale의 주소로 연결하세요.",
            "Not sent over http because this address goes out to the internet, where your chat and key would not be encrypted. Use an https address, or one on the same Wi-Fi or Tailscale.",
        ))
    }
}

/** 서버마다 다른 모델 목록을 읽는다. 목록이 아니면 null이다. 채팅에 쓸 수 없는 모델은 뺀다. */
internal fun parseEndpointModels(json: String): List<EndpointModel>? {
    val root = runCatching { JsonParser.parseString(json) }.getOrNull() ?: return null
    val items = when {
        root.isJsonArray -> root.asJsonArray.toList()
        root.isJsonObject -> (root.asJsonObject.arr("data") ?: root.asJsonObject.arr("models") ?: return null).toList()
        else -> return null
    }
    return items.filter { it.isJsonObject }.mapNotNull { item ->
        val m = item.asJsonObject
        // Google은 이름 앞에 models/를 붙인다.
        val id = m.str("id")?.removePrefix("models/")?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        val kinds = m.obj("architecture")
        val outputs = kinds?.arr("output_modalities")?.map { it.toString() }
        if (!EndpointRules.isChat(id) || outputs != null && outputs.none { "text" in it }) return@mapNotNull null
        val offers = m.items("providers").filter { it.isJsonObject }.mapNotNull { it.asJsonObject.count("context_length") }
        EndpointModel(
            id = id,
            context = listOf("context_length", "context_window", "max_model_len", "max_context_length").firstNotNullOfOrNull { m.count(it)?.takeIf { size -> size > 0 } }
                ?: offers.maxOrNull() ?: 0,
            vision = kinds?.arr("input_modalities")?.any { "image" in it.toString() } ?: true,
            promptPrice = m.obj("pricing")?.money("prompt"),
            completionPrice = m.obj("pricing")?.money("completion"),
            created = m.dbl("created")?.toLong()?.takeIf { it > 0 } ?: 0,
        )
    }.distinctBy { it.id }
}
