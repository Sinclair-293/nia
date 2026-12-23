package com.nodus.app.net

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.nodus.app.data.Citation
import com.nodus.app.data.ModelInfo
import com.nodus.app.logic.NoRetentionModels
import com.nodus.app.tr
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/** isKeyLimit=true이면 계정 잔액이 아니라 이 API 키에 걸린 한도의 잔여액이다. */
data class Balance(val remaining: Double, val isKeyLimit: Boolean)

/** 생성 하나의 요금. [total] 중 [ownKey]는 자체 키(BYOK)로 제공사가 청구하는 금액이다. */
data class GenerationCost(val total: Double, val ownKey: Double)

class OpenRouterClient(baseUrl: String = "https://openrouter.ai/api/v1/") {
    private val base = baseUrl.toHttpUrl()
    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .dispatcher(manyStreams())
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
        // 첫 조각이 오기 전에 중단해도 요금을 조회할 수 있게 한다.
        response.header("X-Generation-Id")?.let { if (!emit(StreamEvent.Meta(it, ""))) return }
        val source = response.body?.source() ?: throw IOException(tr("응답 본문이 비어 있습니다.", "The response body is empty."))
        var finished = false
        var refused = false
        var metaSent = false
        // 상태 코드가 200이어도 SSE가 아니라 오류 JSON이 올 수 있어, 첫 데이터가 오기 전의 글을 모아 둔다.
        val other = StringBuilder()
        var streamed = false
        while (true) {
            val line = try {
                source.readUtf8Line()
            } catch (e: IOException) {
                if (finished) null else throw e // 답변은 다 받았다. 연결이 조용히 닫힌 것과 똑같이 본다.
            } ?: break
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
            delta?.str("refusal")?.takeIf { it.isNotEmpty() }?.let {
                refused = true
                if (!emit(StreamEvent.Text(it))) return
            }
            delta?.arr("annotations")?.forEach { item ->
                val cite = item.takeIf { it.isJsonObject }?.asJsonObject?.obj("url_citation") ?: return@forEach
                val url = cite.str("url") ?: return@forEach
                emit(StreamEvent.Cite(Citation(cite.str("title") ?: url, url)))
            }
            if (choice != null && (choice.has("error") || choice.str("finish_reason") == "error")) {
                throw errorIn(choice) ?: ApiException(0, tr("모델 제공사에서 오류가 발생했습니다.", "The model provider reported an error."))
            }
            choice?.str("finish_reason")?.let {
                // 모델이 검색을 요청했다는 뜻일 뿐이고 답변은 그 뒤에 온다.
                finished = it != TOOL_CALLS
                if (!emit(StreamEvent.Finish(if (refused) "refusal" else it))) return
            }
            chunk.obj("usage")?.let {
                val reasoning = it.obj("completion_tokens_details")?.count("reasoning_tokens") ?: 0
                val prompt = it.obj("prompt_tokens_details")
                // cost는 OpenRouter 크레딧에서 나간 금액이라 제공사가 자체 키에 청구한 금액이 빠져 있다.
                val ownKey = if (it.str("is_byok") == "true") it.obj("cost_details")?.money("upstream_inference_cost") ?: 0.0 else 0.0
                val usage = StreamEvent.Usage(
                    it.money("cost")?.plus(ownKey), it.count("completion_tokens"), it.count("prompt_tokens"), reasoning,
                    prompt?.count("cached_tokens"), prompt?.count("cache_write_tokens"), ownKey,
                )
                if (!emit(usage)) return
            }
        }
        if (finished) return
        if (streamed || other.isBlank()) throw IOException(tr("응답이 끝나기 전에 연결이 끊겼습니다.", "The connection was lost before the response finished."))
        throw runCatching { JsonParser.parseString(other.toString()).asJsonObject }.getOrNull()?.let(::errorIn)
            ?: IOException(tr(
                "서버가 답변이 아닌 다른 형식의 응답을 보냈습니다. 네트워크의 로그인 페이지나 프록시를 확인하세요.",
                "The server sent something other than an answer. Check for a network login page or a proxy.",
            ))
    }

    /** 키가 유효하지 않으면 ApiException(401)을 던진다. */
    suspend fun checkKey(apiKey: String): Unit = withContext(Dispatchers.IO) { getData(apiKey, "key") }

    /** OpenRouter의 모든 모델. 로그인 없이 조회할 수 있다. */
    suspend fun models(): List<ModelInfo> = withContext(Dispatchers.IO) {
        val url = base.newBuilder().addPathSegment("models").addQueryParameter("output_modalities", "all").build()
        parseModels(getPublic(url)).ifEmpty { throw IOException(tr("모델 목록 응답 형식이 다릅니다.", "Unexpected format in the model list response.")) }
    }

    /** 대화를 보관하지 않는 제공사가 있는 모델. 로그인 없이 조회할 수 있다. */
    suspend fun noRetentionModels(): NoRetentionModels = withContext(Dispatchers.IO) {
        val url = base.newBuilder().addPathSegments("endpoints/zdr").build()
        parseNoRetention(getPublic(url)).ifEmpty { throw IOException(tr(
            "보관 정책 응답 형식이 다릅니다.",
            "Unexpected format in the retention policy response.",
        )) }
    }

    private fun getPublic(url: HttpUrl): String = http.newCall(Request.Builder().url(url).build()).execute().use { response ->
        val text = response.body?.string().orEmpty()
        if (!response.isSuccessful) throw apiError(response.code, text)
        text
    }

    /**
     * 계정 잔액(/credits)을 조회한다. 키 권한 때문에 401/403이면 /key의 키 한도 잔여액을 쓰고,
     * 키에 한도가 없으면 원래 오류를 던진다.
     */
    suspend fun balance(apiKey: String): Balance = withContext(Dispatchers.IO) {
        try {
            val data = getData(apiKey, "credits")
            val total = data.dbl("total_credits") ?: throw IOException(tr("잔액 응답 형식이 다릅니다.", "Unexpected format in the balance response."))
            // 지급받은 크레딧은 구입한 크레딧에 들어 있지 않다. 일부 모델에만 쓸 수 있기도 하지만 그 판단은 서버에 맡긴다.
            val granted = (data.dbl("grant_credits") ?: 0.0) - (data.dbl("grant_usage") ?: 0.0)
            Balance(total - (data.dbl("total_usage") ?: 0.0) + granted.coerceAtLeast(0.0), isKeyLimit = false)
        } catch (e: ApiException) {
            if (e.code != 401 && e.code != 403) throw e
            val left = runCatching { getData(apiKey, "key").dbl("limit_remaining") }.getOrNull() ?: throw e
            Balance(left, isKeyLimit = true)
        }
    }

    /** 중단된 요청처럼 usage 청크를 받지 못한 생성의 비용. 아직 알 수 없으면 null이다. */
    suspend fun generationCost(apiKey: String, id: String): GenerationCost? = withContext(Dispatchers.IO) {
        try {
            val data = getData(apiKey, "generation", id)
            val ownKey = if (data.str("is_byok") == "true") data.money("upstream_inference_cost") ?: 0.0 else 0.0
            data.money("total_cost")?.let { GenerationCost(it + ownKey, ownKey) }
        } catch (_: IOException) {
            null
        }
    }

    private fun getData(apiKey: String, path: String, id: String? = null): JsonObject =
        http.newCall(request(apiKey, path, id).get().build()).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw apiError(response.code, text)
            runCatching { JsonParser.parseString(text).asJsonObject }.getOrNull()?.obj("data")
                ?: throw IOException(tr("응답 형식이 다릅니다.", "Unexpected response format."))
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
