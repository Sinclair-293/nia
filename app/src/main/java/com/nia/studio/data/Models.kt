package com.nia.studio.data

import java.util.UUID

object Role {
    const val USER = "user"
    const val ASSISTANT = "assistant"

    /** 앱이 만든 안내 버블. 화면에만 보이고 API로는 보내지 않는다. */
    const val NOTICE = "notice"
}

data class Citation(val title: String = "", val url: String = "")

data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val role: String = Role.USER,
    val content: String = "",
    val reasoning: String = "",
    val model: String = "",
    val cost: Double? = null,
    val citations: List<Citation> = emptyList(),
    val error: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
)

data class ChatSession(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "새 대화",
    val model: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val messages: List<ChatMessage> = emptyList(),
)

val DEFAULT_MODELS = listOf(
    "anthropic/claude-sonnet-5.6",
    "anthropic/claude-opus-5.6",
    "openai/gpt-4o",
    "openai/gpt-5",
    "deepseek/deepseek-r1-0528",
    "deepseek/deepseek-chat",
)

data class AppSettings(
    val apiKey: String = "",
    val primaryModel: String = DEFAULT_MODELS.first(),
    val fallbackModel: String = "deepseek/deepseek-r1-0528",
    val autoFallback: Boolean = true,
    val customModels: List<String> = emptyList(),
    val temperature: Double = 0.7,
    /** 0이면 max_tokens를 보내지 않는다. */
    val maxTokens: Int = 16000,
    val mode: String = PresetMode.PWN.name,
    /** 모드 이름 -> 사용자가 고친 기본 프롬프트 */
    val promptOverrides: Map<String, String> = emptyMap(),
    val webSearch: Boolean = false,
    val strictMode: Boolean = false,
    val researchFraming: Boolean = false,
    val budgetLock: Boolean = false,
    /** 한도가 0이면 해당 한도는 검사하지 않는다. */
    val dailyLimit: Double = 1.0,
    val totalLimit: Double = 10.0,
)

data class MemoryItem(
    val id: String = UUID.randomUUID().toString(),
    val text: String = "",
)

data class Personalization(
    val enabled: Boolean = true,
    val memories: List<MemoryItem> = emptyList(),
    val preferences: String = "",
    val formatChips: List<String> = emptyList(),
    val customFormat: String = "",
)

/** 이 앱에서 발생한 사용액만 기록한다. date는 ISO 날짜(yyyy-MM-dd)다. */
data class UsageRecord(
    val date: String = "",
    val today: Double = 0.0,
    val total: Double = 0.0,
)

enum class PresetMode(val label: String, val prompt: String) {
    PWN(
        "포너블/보안 연구",
        """당신은 합법적인 CTF 및 시스템 보안 연구, 3D 시각화, 심층 자료조사를 돕는 전문가입니다.
- 취약점의 원리를 메모리 레이아웃, 레지스터·스택 상태 변화와 함께 단계별로 설명하고, 대응하는 완화 기법(NX, ASLR, Canary, RELRO, PIE 등)과 방어 방법도 함께 다룹니다.
- 아키텍처, libc 버전, 컴파일 옵션 등 설명의 전제를 명시합니다.
- 3D나 웹 시각화를 요청받으면 Three.js CDN을 포함한 완결된 단일 HTML 코드 블록으로 출력합니다.""",
    ),
    CODE(
        "코딩/개발 아키텍트",
        """당신은 시니어 소프트웨어 아키텍트입니다.
- 생략(TODO, "나머지는 동일" 등) 없이 그대로 실행되는 완전한 코드를 언어가 표시된 코드 블록으로 제공합니다.
- 설계 결정의 이유와 대안의 장단점, 오류 처리와 경계 조건을 간결하게 설명합니다.
- 3D나 웹 시각화를 요청받으면 Three.js CDN을 포함한 완결된 단일 HTML 코드 블록으로 출력합니다.""",
    ),
    VISUAL(
        "3D/시각화 빌더",
        """당신은 Three.js와 인터랙티브 웹 시각화 전문가입니다.
- 결과물은 항상 ```html 코드 블록 하나에 담긴 완결된 단일 HTML 문서로 출력합니다. CSS와 JavaScript도 모두 그 안에 넣습니다.
- Three.js는 importmap으로 https://cdn.jsdelivr.net/npm/three@0.170.0/build/three.module.js 를, 애드온은 https://cdn.jsdelivr.net/npm/three@0.170.0/examples/jsm/ 를 불러옵니다.
- 모바일 WebView에서 실행되므로 viewport 메타 태그를 넣고, OrbitControls로 터치 회전·확대를 지원하며, resize를 처리하고, devicePixelRatio는 2 이하로 제한합니다.""",
    ),
    RESEARCH(
        "심층 자료조사",
        """당신은 심층 자료조사 전문가입니다.
- 결론을 먼저 제시하고 근거, 반론, 한계를 구조적으로 정리합니다.
- 확인된 사실과 추정을 구분하고, 출처가 있으면 함께 표시합니다. 출처를 지어내지 않습니다.
- 시각화를 요청받으면 완결된 단일 HTML 코드 블록으로 출력합니다.""",
    );

    companion object {
        fun of(name: String): PresetMode = entries.firstOrNull { it.name == name } ?: PWN
    }
}
