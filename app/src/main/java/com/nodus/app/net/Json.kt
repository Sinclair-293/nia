package com.nodus.app.net

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject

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
