package com.nodus.app.net

import com.nodus.app.data.Citation
import com.nodus.app.tr
import java.io.IOException
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/** 모델이 도구를 쓰려고 멈췄다는 종료 사유. 서버가 도구를 실행하고 이어서 답한다. */
const val TOOL_CALLS = "tool_calls"

sealed interface StreamEvent {
    /** 생성 ID와 실제로 응답한 모델. */
    data class Meta(val id: String, val model: String) : StreamEvent
    data class Text(val delta: String) : StreamEvent
    data class Reasoning(val delta: String) : StreamEvent
    data class Cite(val citation: Citation) : StreamEvent
    data class Finish(val reason: String) : StreamEvent
    /** @property cost 모두 더한 요금. 그중 [ownKeyCost]는 OpenRouter 계정에 연결한 자체 키(BYOK)로 제공사가 청구하는 금액이다. */
    data class Usage(
        val cost: Double?,
        val outputTokens: Int?,
        val promptTokens: Int? = null,
        val reasoningTokens: Int = 0,
        /** 입력 중 캐시에서 읽은 토큰과 캐시에 저장한 토큰. 모르면 null이다. */
        val cachedTokens: Int? = null,
        val writtenTokens: Int? = null,
        val ownKeyCost: Double = 0.0,
    ) : StreamEvent
}

/** OkHttp는 한 서버에 동시에 5개까지만 보내고 나머지는 말없이 줄을 세운다. 조각 40개와 Planner, 잔액 조회가 함께 나갈 수 있게 늘린다. */
internal fun manyStreams() = Dispatcher().apply { maxRequestsPerHost = 48 }

/** 요청을 보내고 응답을 [use]로 읽는다. 취소하면 응답을 기다리지 않고 바로 연결을 끊는다. */
internal suspend fun <T> Call.read(use: (Response) -> T): T = suspendCancellableCoroutine { result ->
    result.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) = result.resumeWithException(e)
        override fun onResponse(call: Call, response: Response) = result.resumeWith(runCatching { response.use(use) })
    })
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
                fail(IOException(tr("응답을 해석할 수 없습니다.", "Could not parse the response."), e))
            }
        }
    })
    awaitClose { call.cancel() }
}
