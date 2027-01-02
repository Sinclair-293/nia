package com.nodus.app.net

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.nodus.app.Outside
import com.nodus.app.data.ModelInfo
import com.nodus.app.logic.NoRetentionModels
import com.nodus.app.logic.isEndpointModel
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

/** isKeyLimit=true이면 계정 잔액이 아니라 이 API 키에 걸린 한도의 잔여액이다. */
data class Balance(val remaining: Double, val isKeyLimit: Boolean)

/** 생성 하나의 요금. [total] 중 [ownKey]는 자체 키(BYOK)로 제공사가 청구하는 금액이다. */
data class GenerationCost(val total: Double, val ownKey: Double)

class OpenRouterClient(baseUrl: String = Outside.urls.openRouter) {
    private val base = baseUrl.toHttpUrl()
    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .dispatcher(manyStreams())
        .followSslRedirects(false)
        .build()

    fun stream(apiKey: String, body: JsonObject): Flow<StreamEvent> = eventStream(
        http,
        request = {
            // 등록한 서버를 지웠어도 그 서버로 보내려던 대화가 이쪽으로 오면 안 된다.
            if ((listOfNotNull(body.str("model")) + body.items("models").map { it.asString }).any(::isEndpointModel)) throw goneEndpoint()
            request(apiKey, "chat/completions")
                .header("Accept", "text/event-stream")
                .post(body.toString().toRequestBody("application/json".toMediaType()))
                .build()
        },
        read = { response, emit -> readChat(response, emit) },
    )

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
}
