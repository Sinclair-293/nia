package com.nia.studio.data

import java.util.UUID

object Role {
    const val USER = "user"
    const val ASSISTANT = "assistant"

    /** 앱이 만든 안내 버블. 화면에만 보이고 API로는 보내지 않는다. */
    const val NOTICE = "notice"
}

data class Citation(val title: String = "", val url: String = "")

/** 파일 내용은 filesDir/attachments/<id>에 있고 여기에는 정보만 둔다. */
data class Attachment(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val isPdf: Boolean = false,
    val size: Long = 0,
    /** 텍스트 파일의 추정 토큰 수. PDF는 처리 전까지 알 수 없어 0이다. */
    val tokens: Int = 0,
    /** GitHub에서 읽은 파일이면 저장소 안의 경로와 읽은 버전. */
    val repoPath: String = "",
    val repoSha: String = "",
)

data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val role: String = Role.USER,
    val content: String = "",
    /** 압축해서 보냈을 때의 원문. 화면에만 쓰고 API로는 보내지 않는다. */
    val original: String = "",
    val reasoning: String = "",
    val model: String = "",
    val cost: Double? = null,
    /** 생성 토큰 수. outputEstimated이면 서버 값이 없어 글자 수로 추정한 값이다. */
    val outputTokens: Int? = null,
    val outputEstimated: Boolean = false,
    /** 서버가 센 입력 토큰 수. 시스템 프롬프트와 이전 대화를 모두 포함한다. */
    val promptTokens: Int? = null,
    /** 출력 토큰 중 추론에 쓰인 수. 본문을 받는 속도를 계산할 때 뺀다. */
    val hiddenTokens: Int = 0,
    /** 첫 토큰부터 마지막 토큰까지 걸린 시간(초). */
    val seconds: Double? = null,
    val citations: List<Citation> = emptyList(),
    val attachments: List<Attachment> = emptyList(),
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

data class AppSettings(
    val apiKey: String = "",
    val primaryModel: String = "anthropic/claude-sonnet-5.6",
    val fallbackModel: String = "deepseek/deepseek-r1-0528",
    val autoFallback: Boolean = true,
    val temperature: Double = 0.7,
    /** 최근에 고른 모델. 드롭다운 맨 위에 보여준다. */
    val recentModels: List<String> = emptyList(),
    /** 답변 길이 상한. 0이면 모델과 크레딧이 허용하는 만큼 쓴다. */
    val maxTokens: Int = 16000,
    val mode: String = PresetMode.PWN.name,
    /** 모드 이름 -> 사용자가 고친 기본 프롬프트 */
    val promptOverrides: Map<String, String> = emptyMap(),
    val webSearch: Boolean = false,
    val strictMode: Boolean = false,
    val researchFraming: Boolean = false,
    val pdfEngine: String = PdfEngine.AUTO.name,
    val budgetLock: Boolean = false,
    /** 한도가 0이면 해당 한도는 검사하지 않는다. */
    val dailyLimit: Double = 1.0,
    val totalLimit: Double = 10.0,
    val githubToken: String = "",
    /** owner/repo */
    val githubRepo: String = "",
    val githubBranch: String = "main",
)

/** slug가 비어 있으면 OpenRouter 기본 동작(모델 자체 지원, 없으면 유료 OCR)을 따른다. */
enum class PdfEngine(val slug: String, val label: String) {
    AUTO("", "자동"),
    TEXT("cloudflare-ai", "무료 텍스트 추출"),
    OCR("mistral-ocr", "OCR (유료)");

    companion object {
        fun of(name: String): PdfEngine = entries.firstOrNull { it.name == name } ?: AUTO
    }
}

/** 조건에 맞을 때 기본 가격을 대신하는 가격. 시각은 UTC 기준 HHMM이고, 조건이 없으면 null이나 빈 목록이다. */
data class PriceRule(
    val minTokens: Int = 0,
    val days: List<String> = emptyList(),
    val start: Int? = null,
    val end: Int? = null,
    val prompt: Double = 0.0,
    val completion: Double = 0.0,
)

/** 모델별로 서버의 실제 입력 토큰 수를 앱이 센 값으로 나눈 비율. */
data class TokenCalibration(val ratios: Map<String, Double> = emptyMap())

/** 가격은 토큰당 달러다. 라우터처럼 가격이 정해지지 않은 모델은 null이다. */
data class ModelInfo(
    val id: String = "",
    val name: String = "",
    val contextLength: Int = 0,
    val promptPrice: Double? = null,
    val completionPrice: Double? = null,
    val maxOutput: Int? = null,
    val chat: Boolean = true,
    /** 채팅용이 아닐 때 보여줄 용도. 예: images, embeddings */
    val usage: String = "",
    val sampling: Boolean = true,
    /** 제공사가 승인한 조직의 자체 키가 있어야만 쓸 수 있는 모델 */
    val restricted: Boolean = false,
    /** 서비스 종료 예정일(yyyy-MM-dd). 없으면 비어 있다. */
    val expires: String = "",
    /** OpenRouter에 등록된 시각(유닉스 초). 모르면 0이다. */
    val created: Long = 0,
    /** 입력 길이나 시간대에 따라 달라지는 가격 */
    val priceRules: List<PriceRule> = emptyList(),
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
