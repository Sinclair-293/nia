package com.nodus.app.logic

import com.nodus.app.data.AppSettings
import com.nodus.app.data.ChatSession
import com.nodus.app.tr

/** 다른 모델에 이전 답변의 검토를 맡기거나, 끊긴 답변을 이어 쓰게 하는 지시. 대화에는 남기지 않고 요청에만 넣는다. */
object FollowUp {
    val ESCALATE: String get() =
        tr(
            "위 답변은 다른 모델이 썼고 부족하거나 틀렸을 수 있다. 근거와 계산을 처음부터 직접 검증한 뒤, 내 원래 질문에 대한 완결된 답변을 새로 써라. ",
            "The answer above was written by another model and may be incomplete or wrong. Verify its reasoning and calculations yourself from the beginning, then write a new, complete answer to my original question. ",
        ) +
            tr(
                "이전 답변에 틀린 점이 있으면 맨 앞에 무엇이 왜 틀렸는지 짧게 밝히고, 맞는 내용은 그대로 살려라.",
                "If the previous answer has mistakes, briefly state first what was wrong and why, and keep what was correct.",
            )

    /**
     * 검토에만 쓰는 설정. 자동으로 두면 상위 모델도 중간 강도로만 추론할 수 있어 '높음' 이상으로 올린다.
     * 추론 토큰도 응답 상한에 들어가므로, 답변이 잘리지 않게 상한을 두 배로 늘린다.
     */
    fun reviewSettings(settings: AppSettings): AppSettings = settings.copy(
        reasoningEffort = maxOf(ReasoningEffort.of(settings.reasoningEffort), ReasoningEffort.HIGH).name,
        maxTokens = settings.maxTokens.coerceIn(0, Int.MAX_VALUE / 2) * 2,
    )

    val CONTINUE: String get() =
        tr(
            "답변이 중간에 끊겼다. 끊긴 바로 다음 글자부터 이어서 써라. 이미 쓴 내용을 반복하거나 안내 문구를 붙이지 말고, ",
            "Your answer was cut off. Continue from the very next character. Do not repeat what you already wrote or add any remarks, ",
        ) +
            tr(
                "코드 블록 안에서 끊겼으면 여는 펜스를 다시 쓰지 말고 코드를 이어라.",
                "and if it was cut off inside a code block, continue the code without writing the opening fence again.",
            )

    private val reopened = Regex("""^\s*```[A-Za-z][\w+#-]*[ \t]*\n""")

    /** 지시를 어기고 코드 블록을 다시 연 모델이 많다. 이미 열려 있는 블록이면 그 줄을 빼고 잇는다. */
    fun join(before: String, more: String): String {
        val open = (parseSegments(before).lastOrNull() as? Segment.Code)?.closed == false
        return before + if (open) reopened.replace(more, "") else more
    }
}

private val modelDate = Regex("""\d{4}(?:\d{2}){0,2}""")

/**
 * 서버가 알려 준 모델이 요청한 모델인지. 서버는 날짜를 붙이거나(gpt-4o-2024-08-06) 단어 순서를 바꾼 이름
 * (claude-5.6-opus-20261201)을 돌려주기도 한다.
 */
fun sameModel(served: String, asked: String): Boolean {
    fun parts(slug: String) = slug.trim().substringBefore(':').split('/', '-')
    val extra = parts(served).toMutableList()
    if (!parts(asked).all { extra.remove(it) }) return false
    return extra.isEmpty() || modelDate.matches(extra.joinToString(""))
}

/** 대화 제목이나 내용에 모든 검색어가 들어 있는 대화 */
fun searchSessions(sessions: List<ChatSession>, query: String): List<ChatSession> {
    val words = query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    return sessions.filter { session ->
        words.all { word -> session.title.contains(word, true) || session.messages.any { it.content.contains(word, true) } }
    }
}

/** 검색어가 나온 부분의 앞뒤. 제목에만 있으면 null이다. */
fun searchSnippet(session: ChatSession, query: String): String? {
    val word = query.trim().split(Regex("\\s+")).firstOrNull { it.isNotEmpty() && !session.title.contains(it, true) } ?: return null
    val text = session.messages.firstOrNull { it.content.contains(word, true) }?.content ?: return null
    val at = text.indexOf(word, ignoreCase = true)
    return text.substring((at - 12).coerceAtLeast(0), (at + word.length + 40).coerceAtMost(text.length)).replace('\n', ' ').trim()
}
