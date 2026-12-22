package com.nodus.app.net

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.nodus.app.tr
import java.io.IOException
import okhttp3.Request

/** @property limit OpenRouter가 알려 준, 요청을 막은 한도의 이름. 없으면 빈 글이다. */
class ApiException(val code: Int, message: String, val limit: String = "") : IOException(message)

internal fun apiError(code: Int, body: String): ApiException {
    val error = runCatching { JsonParser.parseString(body).asJsonObject }.getOrNull()?.let(::errorIn)
    return ApiException(code, error?.message ?: body.take(200).ifBlank { tr("알 수 없는 오류", "Unknown error") }, error?.limit.orEmpty())
}

/** "error" 항목을 읽는다. 객체가 보통이지만 글자만 오기도 하고, code가 숫자가 아니면 0으로 둔다. */
internal fun errorIn(json: JsonObject): ApiException? {
    json.str("error")?.let { return ApiException(0, it) }
    val error = json.obj("error") ?: return null
    val message = error.str("message") ?: tr("알 수 없는 오류", "Unknown error")
    val metadata = error.obj("metadata")
    val detail = metadata?.str("raw")?.take(300)
    return ApiException(error.int("code") ?: 0, if (detail == null) message else "$message ($detail)", metadata?.str("limit_source").orEmpty())
}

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
