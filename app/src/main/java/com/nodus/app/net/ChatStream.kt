package com.nodus.app.net

import com.google.gson.JsonParser
import com.nodus.app.data.Citation
import com.nodus.app.tr
import java.io.IOException
import okhttp3.Response

private const val MAX_ERROR_BODY = 64 * 1024

/** 추론을 따로 보내지 않는 서버는 답변 맨 앞의 <think>…</think>에 추론을 적는다. 답변에 섞이지 않게 나눈다. */
internal class ThinkTags {
    private enum class At { START, THINKING, GAP, TEXT }

    private var at = At.START
    private val held = StringBuilder()

    fun split(text: String): List<StreamEvent> {
        if (at == At.TEXT) return listOf(StreamEvent.Text(text))
        if (at == At.GAP) return answer(text)
        held.append(text)
        val out = mutableListOf<StreamEvent>()
        if (at == At.START) {
            val start = held.trimStart()
            when {
                start.startsWith(OPEN) -> {
                    held.delete(0, held.indexOf(OPEN) + OPEN.length)
                    at = At.THINKING
                }
                // 태그가 조각조각 나뉘어 오는 중일 수 있다.
                OPEN.startsWith(start) -> return emptyList()
                else -> return listOf(StreamEvent.Text(flush())).also { at = At.TEXT }
            }
        }
        val end = held.indexOf(CLOSE)
        if (end >= 0) {
            if (end > 0) out += StreamEvent.Reasoning(held.substring(0, end))
            held.delete(0, end + CLOSE.length)
            at = At.GAP
            return out + answer(flush())
        }
        // 닫는 태그의 앞부분일 수 있는 끝만 남긴다.
        val keep = (minOf(CLOSE.length - 1, held.length) downTo 1).firstOrNull { held.endsWith(CLOSE.take(it)) } ?: 0
        val ready = held.substring(0, held.length - keep)
        held.delete(0, ready.length)
        if (ready.isNotEmpty()) out += StreamEvent.Reasoning(ready)
        return out
    }

    /** 생각과 답 사이의 빈 줄은 버린다. 여러 조각으로 나뉘어 오기도 한다. */
    private fun answer(text: String): List<StreamEvent> {
        val start = text.trimStart()
        if (start.isEmpty()) return emptyList()
        at = At.TEXT
        return listOf(StreamEvent.Text(start))
    }

    /** 답변이 끝났을 때 아직 내보내지 않은 글 */
    fun rest(): StreamEvent? {
        if (held.isEmpty()) return null
        return if (at == At.THINKING) StreamEvent.Reasoning(flush()) else StreamEvent.Text(flush())
    }

    private fun flush() = held.toString().also { held.clear() }

    private companion object {
        const val OPEN = "<think>"
        const val CLOSE = "</think>"
    }
}

/**
 * chat/completions의 스트림을 읽는다. OpenRouter와, 같은 방식을 쓰는 다른 서버가 함께 쓴다.
 * @param slug 직접 등록한 서버면 화면에 표시할 모델 이름. 그런 서버는 생성 ID를 빼거나 추론을 다른 이름으로 보내기도 한다.
 */
internal fun readChat(response: Response, emit: (StreamEvent) -> Boolean, slug: String? = null) {
    if (!response.isSuccessful) throw apiError(response.code, response.body?.string().orEmpty())
    // 첫 조각이 오기 전에 중단해도 요금을 조회할 수 있게 한다.
    response.header("X-Generation-Id")?.let { if (!emit(StreamEvent.Meta(it, ""))) return }
    val source = response.body?.source() ?: throw IOException(tr("응답 본문이 비어 있습니다.", "The response body is empty."))
    var finished = false
    var refused = false
    var metaSent = false
    val thinking = if (slug != null) ThinkTags() else null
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
            val id = chunk.str("id") ?: slug
            if (id != null) {
                metaSent = true
                if (!emit(StreamEvent.Meta(id, slug ?: chunk.str("model").orEmpty()))) return
            }
        }
        val choice = chunk.arr("choices")?.firstOrNull()?.takeIf { it.isJsonObject }?.asJsonObject
        val delta = choice?.obj("delta")
        val thought = delta?.str("reasoning")?.ifEmpty { null } ?: delta?.takeIf { slug != null }?.str("reasoning_content")
        if (!thought.isNullOrEmpty() && !emit(StreamEvent.Reasoning(thought))) return
        delta?.str("content")?.takeIf { it.isNotEmpty() }?.let { text ->
            if (thinking == null) {
                if (!emit(StreamEvent.Text(text))) return
            } else thinking.split(text).forEach { if (!emit(it)) return }
        }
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
            thinking?.rest()?.let { left -> if (!emit(left)) return }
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
