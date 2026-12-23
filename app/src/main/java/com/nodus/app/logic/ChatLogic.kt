package com.nodus.app.logic

import com.nodus.app.data.AppSettings
import com.nodus.app.data.UsageRecord
import com.nodus.app.tr
import java.util.Locale

object RefusalDetector {
    private const val MAX_LENGTH = 500
    private const val HEAD_LENGTH = 200

    private val patterns = listOf(
        "i cannot assist", "i can't assist", "i cannot help with", "i can't help with",
        "i'm unable to assist", "i am unable to assist", "i'm not able to help", "i won't be able to help",
        "i apologize, but i cannot", "i apologize, but i can't",
        "i'm sorry, but i can't", "i'm sorry, but i cannot", "i’m sorry, but i can’t",
        "죄송하지만 해당 요청에는", "죄송하지만 도와드릴 수", "죄송하지만 요청하신",
        "도와드릴 수 없습니다", "도움을 드릴 수 없습니다", "도와드리기 어렵습니다",
        "답변드릴 수 없습니다", "답변을 제공할 수 없습니다",
    )

    /** 짧고, 코드가 없고, 앞부분에 전형적인 거절 표현이 있을 때만 거절로 본다. */
    fun isRefusal(text: String, finishReason: String?): Boolean {
        val body = text.trim()
        if (finishReason == "content_filter" || finishReason == "refusal") return true
        if (body.isEmpty() || body.length > MAX_LENGTH || body.contains("```")) return false
        val head = body.take(HEAD_LENGTH).lowercase(Locale.ROOT).replace('’', '\'')
        return patterns.any { head.contains(it.replace('’', '\'')) }
    }
}

object Budget {
    /** 날짜가 바뀌었으면 일일 사용량만 0으로 되돌린다. */
    fun rollover(usage: UsageRecord, today: String): UsageRecord =
        if (usage.date == today) usage else usage.copy(date = today, today = 0.0)

    fun add(usage: UsageRecord, today: String, cost: Double): UsageRecord =
        rollover(usage, today).let { it.copy(today = it.today + cost, total = it.total + cost) }

    /** 한도까지 남은 금액. 잠금이 꺼져 있거나 한도가 모두 0이면 null이다. */
    fun remaining(settings: AppSettings, usage: UsageRecord, today: String): Double? {
        if (!settings.budgetLock) return null
        val current = rollover(usage, today)
        return listOfNotNull(
            (settings.dailyLimit - current.today).takeIf { settings.dailyLimit > 0 },
            (settings.totalLimit - current.total).takeIf { settings.totalLimit > 0 },
        ).minOrNull()
    }

    /** 도달한 한도 금액을 돌려준다. 전송해도 되면 null이다. */
    fun reachedLimit(settings: AppSettings, usage: UsageRecord, today: String): Double? {
        if (!settings.budgetLock) return null
        val current = rollover(usage, today)
        return when {
            settings.dailyLimit > 0 && current.today >= settings.dailyLimit -> settings.dailyLimit
            settings.totalLimit > 0 && current.total >= settings.totalLimit -> settings.totalLimit
            else -> null
        }
    }
}

/** 1달러 미만은 반올림으로 값이 달라 보이지 않게 네 자리까지 표시한다. */
fun formatUsd(value: Double): String = when {
    value < 0 -> "-" + formatUsd(-value)
    value > 0 && value < 0.0001 -> "<$0.0001"
    value > 0 && value < 1 -> String.format(Locale.US, "$%.4f", value)
    else -> String.format(Locale.US, "$%.2f", value)
}

private val memoryCommand =
    Regex("""^/(?:기억해|memory)(?:\s+(.*))?$""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

/** 메모리 명령이 아니면 null, 명령이지만 내용이 없으면 빈 문자열이다. */
fun parseMemoryCommand(input: String): String? =
    memoryCommand.matchEntire(input.trim())?.let { it.groupValues[1].trim() }

fun makeTitle(firstMessage: String): String {
    if (ErrorAnalysis.matches(firstMessage)) return tr("에러 분석", "Error analysis")
    // 제목은 잠겨도 보이므로 명령을 넣지 않는다.
    if (firstMessage.startsWith(Ssh.PREFIX)) return tr("SSH 실행 결과", "SSH output")
    val line = firstMessage.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: return tr("새 대화", "New chat")
    return if (line.length > 32) takeWhole(line, 32) + "…" else line
}

/** 앞에서 [limit]자를 자른다. 이모지처럼 두 글자로 저장되는 문자를 반으로 가르지 않는다. */
fun takeWhole(text: String, limit: Int): String =
    text.take(if (limit in 1..<text.length && text[limit - 1].isHighSurrogate()) limit - 1 else limit)
