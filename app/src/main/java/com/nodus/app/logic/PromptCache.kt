package com.nodus.app.logic

import com.nodus.app.data.AppSettings
import com.nodus.app.data.ChatMessage
import com.nodus.app.data.Role
import com.nodus.app.tr

/** 이전 대화를 제공사의 캐시에 저장할 때. */
enum class CachePolicy(private val ko: String, private val en: String) {
    OFF("끔", "Off"),
    AUTO("자동", "Auto"),
    ALWAYS("항상", "Always");

    val label: String get() = tr(ko, en)

    companion object {
        fun of(name: String): CachePolicy = entries.firstOrNull { it.name == name } ?: AUTO
    }
}

/**
 * 매번 다시 보내는 이전 대화를 제공사가 잠시 기억하게 해 입력 요금을 줄인다. 저장할 때는 1.25배, 읽을 때는 0.1배 이하를 낸다.
 * Claude는 요청에 표시를 넣어야 저장한다. GPT, Gemini, DeepSeek 등은 표시가 없어도 제공사가 알아서 한다.
 */
object PromptCache {
    /** 마지막으로 쓴 뒤 캐시가 남아 있는 시간. 요청을 보낸 때부터 센다. */
    const val LIFETIME_MS = 5 * 60 * 1000L

    /** 저장할 때 입력 가격에 곱해지는 값 */
    const val WRITE_FACTOR = 1.25

    /** 캐시 표시를 넣을 수 있는 요청인지. 질문마다 검색하면 요청마다 다른 결과가 끼어들어 저장해도 다시 읽지 못한다. */
    fun supports(settings: AppSettings, model: String): Boolean =
        CachePolicy.of(settings.promptCache) != CachePolicy.OFF && settings.searchMode != SearchMode.ALWAYS &&
            model.trim().removePrefix("~").startsWith("anthropic/")

    /**
     * 자동이면 같은 모델의 직전 답변에 이어서 빠르게 물을 때만 저장한다. 띄엄띄엄 물으면 저장 요금만 더 내기 때문이다.
     * @param earlier 이 대화의 이전 메시지
     */
    fun use(settings: AppSettings, model: String, earlier: List<ChatMessage>, now: Long): Boolean {
        if (!supports(settings, model)) return false
        if (CachePolicy.of(settings.promptCache) == CachePolicy.ALWAYS) return true
        val last = earlier.filter { it.role == Role.ASSISTANT }.maxByOrNull { it.createdAt } ?: return false
        return sameModel(last.model, model) && now - last.createdAt in 0 until LIFETIME_MS
    }
}
