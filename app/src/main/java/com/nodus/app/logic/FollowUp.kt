package com.nodus.app.logic

import com.nodus.app.data.AppSettings
import com.nodus.app.data.ChatSession

/** 다른 모델에 이전 답변의 검토를 맡기거나, 끊긴 답변을 이어 쓰게 하는 지시. 대화에는 남기지 않고 요청에만 넣는다. */
object FollowUp {
    const val ESCALATE =
        "The answer above was written by another model and may be incomplete or wrong. " +
            "Verify its reasoning and calculations yourself from the beginning, then write a new, complete answer to my original question. " +
            "If the previous answer has mistakes, briefly state first what was wrong and why, and keep what was correct."

    /**
     * 검토에만 쓰는 설정. 자동으로 두면 상위 모델도 중간 강도로만 추론할 수 있어 '높음' 이상으로 올린다.
     * 추론 토큰도 응답 상한에 들어가므로, 답변이 잘리지 않게 상한을 두 배로 늘린다.
     */
    fun reviewSettings(settings: AppSettings): AppSettings = settings.copy(
        reasoningEffort = maxOf(ReasoningEffort.of(settings.reasoningEffort), ReasoningEffort.HIGH).name,
        maxTokens = settings.maxTokens.coerceIn(0, Int.MAX_VALUE / 2) * 2,
    )

    const val CONTINUE =
        "Your answer was cut off. Continue from the very next character in the same language. Do not repeat what you already wrote or add any remarks, " +
            "and if it was cut off inside a code block, continue the code without writing the opening fence again."

    private val reopened = Regex("""^```[A-Za-z][\w+#-]*[ \t]*\n""")

    /** 지시를 어기고 코드 블록을 다시 연 모델이 많다. 이미 열려 있는 블록이면 그 줄을 빼고 잇는다. */
    fun join(before: String, more: String): String {
        val open = (parseSegments(before).lastOrNull() as? Segment.Code)?.closed == false
        val again = if (open) reopened.find(more.trimStart()) else null
        return before + if (again != null) more.trimStart().removePrefix(again.value) else more
    }
}

private val modelDate = Regex("""\d{4}(?:\d{2}){0,2}""")

/**
 * 서버가 알려 준 모델이 요청한 모델인지. 서버는 날짜를 붙이거나(gpt-4o-2024-08-06) 단어 순서를 바꾼 이름
 * (claude-5.6-opus-20261201)을 돌려주기도 한다.
 */
fun sameModel(served: String, asked: String): Boolean {
    // 등록한 AI 서버의 모델은 ':' 뒤까지가 이름이고(qwen3:8b), 앱이 그대로 적어 두므로 똑같아야 한다.
    if (isEndpointModel(served) || isEndpointModel(asked)) return served.trim() == asked.trim()
    fun parts(slug: String) = slug.trim().substringBefore(':').split('/', '-')
    val extra = parts(served).toMutableList()
    if (!parts(asked).all { extra.remove(it) }) return false
    return extra.isEmpty() || modelDate.matches(extra.joinToString(""))
}

/** 찾아도 되는 메시지. [hideSsh]면 잠겨서 가려진 SSH 명령과 출력은 뺀다. */
private fun ChatSession.searchable(hideSsh: Boolean) = if (hideSsh) messages.filterNot { it.showsSsh } else messages

/** 대화 제목이나 내용에 모든 검색어가 들어 있는 대화 */
fun searchSessions(sessions: List<ChatSession>, query: String, hideSsh: Boolean = false): List<ChatSession> {
    val words = query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    return sessions.filter { session ->
        val messages = session.searchable(hideSsh)
        words.all { word -> session.title.contains(word, true) || messages.any { it.content.contains(word, true) } }
    }
}

/** 검색어가 나온 부분의 앞뒤. 제목에만 있으면 null이다. */
fun searchSnippet(session: ChatSession, query: String, hideSsh: Boolean = false): String? {
    val word = query.trim().split(Regex("\\s+")).firstOrNull { it.isNotEmpty() && !session.title.contains(it, true) } ?: return null
    val text = session.searchable(hideSsh).firstOrNull { it.content.contains(word, true) }?.content ?: return null
    val at = text.indexOf(word, ignoreCase = true)
    return text.substring((at - 12).coerceAtLeast(0), (at + word.length + 40).coerceAtMost(text.length)).replace('\n', ' ').trim()
}
