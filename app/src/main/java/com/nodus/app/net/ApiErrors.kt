package com.nodus.app.net

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.nodus.app.tr
import java.io.IOException
import okhttp3.Request

/** @property limit OpenRouter가 알려 준, 요청을 막은 한도의 이름. 없으면 빈 글이다. */
class ApiException(val code: Int, message: String, val limit: String = "") : IOException(message)

internal fun apiError(code: Int, body: String): ApiException {
    // Google은 오류를 배열에 담아 보내기도 한다.
    val error = runCatching { JsonParser.parseString(body).let { if (it.isJsonArray) it.asJsonArray.first() else it }.asJsonObject }.getOrNull()?.let(::errorIn)
    return ApiException(code, error?.message ?: body.take(200).ifBlank { tr("알 수 없는 오류", "Unknown error") }, error?.limit.orEmpty())
}

/** "error" 항목을 읽는다. 객체가 보통이지만 글자만 오기도 하고, code가 숫자가 아니면 0으로 둔다. */
internal fun errorIn(json: JsonObject): ApiException? {
    json.str("error")?.let { return ApiException(0, it) }
    val error = json.obj("error") ?: return null
    val message = error.str("message") ?: tr("알 수 없는 오류", "Unknown error")
    val metadata = error.obj("metadata")
    // Google은 어느 한도에 걸렸는지(분당인지 하루인지)를 따로 적는다.
    val quota = error.items("details").filter { it.isJsonObject }.flatMap { it.asJsonObject.items("violations") }
        .firstNotNullOfOrNull { it.takeIf { v -> v.isJsonObject }?.asJsonObject?.str("quotaId") }
    val detail = metadata?.str("raw")?.take(300) ?: quota?.takeIf { it !in message }
    return ApiException(error.int("code") ?: 0, if (detail == null) message else "$message ($detail)", metadata?.str("limit_source").orEmpty())
}

/** 등록을 지운 서버의 모델로 보내려 했을 때 */
internal fun goneEndpoint() = ApiException(0, tr(
    "이 모델의 AI 서버 등록이 없어 보내지 않았습니다. 설정에서 다른 모델을 고르거나 서버를 다시 등록하세요.",
    "Not sent because this model's AI server is no longer registered. Choose another model or register the server again in Settings.",
))

/** 복사할 때 섞여 든 한글이나 보이지 않는 문자는 HTTP 헤더에 넣을 수 없어 OkHttp가 IllegalArgumentException을 던진다. */
internal fun checkToken(token: String) {
    if (token.any { it !in '!'..'~' }) throw ApiException(401, tr(
        "키에 쓸 수 없는 문자가 섞여 있습니다. 다시 복사하세요.",
        "The key contains characters that are not allowed. Copy it again.",
    ))
}

internal fun Request.Builder.bearer(token: String): Request.Builder {
    checkToken(token)
    return header("Authorization", "Bearer $token")
}
