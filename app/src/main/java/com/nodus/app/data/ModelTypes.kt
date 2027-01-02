package com.nodus.app.data

/** 조건에 맞을 때 기본 가격을 대신하는 가격. 입력이 minTokens를 넘어야 적용된다. 시각은 UTC 기준 HHMM이고, 조건이 없으면 0이나 null, 빈 목록이다. */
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
    /** 채팅으로 쓸 수 있는지. 채팅 API가 없거나 그림·음성·영상을 만드는 모델은 쓸 수 없다. */
    val chat: Boolean = true,
    /** 채팅 API는 받지만 도구 호출이나 코드 병합처럼 정해진 작업만 하는 모델 */
    val special: Boolean = false,
    val sampling: Boolean = true,
    /** 제공사가 승인한 조직의 자체 키가 있어야만 쓸 수 있는 모델 */
    val restricted: Boolean = false,
    /** 서비스 종료 예정일(yyyy-MM-dd). 없으면 비어 있다. */
    val expires: String = "",
    /** OpenRouter에 등록된 시각(유닉스 초). 모르면 0이다. */
    val created: Long = 0,
    /** 입력 길이나 시간대에 따라 달라지는 가격 */
    val priceRules: List<PriceRule> = emptyList(),
    /** 추론 모델이 아니거나 모르면 null이다. */
    val reasoning: ReasoningSupport? = null,
    /** 이미지를 입력으로 받는지. 모르면 막지 않는다. */
    val vision: Boolean = true,
    /** 캐시에서 읽을 때와 캐시에 저장할 때의 입력 가격. 모르면 null이다. */
    val cacheReadPrice: Double? = null,
    val cacheWritePrice: Double? = null,
    /** 도구 호출을 지원하는지. 모르면 지원하지 않는 것으로 본다. */
    val tools: Boolean = false,
    /** 대화를 보관하지 않는 제공사가 있는지. 모르면 null이다. */
    val noRetention: Boolean? = null,
    /** 그런 제공사가 모두 악용 방지용으로는 보관할 수 있는지 */
    val safetyRetention: Boolean = false,
)

/**
 * 사용자가 등록한, OpenAI 방식의 채팅 API를 받는 서버. 이름은 모델을 가리키는 데 쓰므로 바꿀 수 없다.
 * @property url `/v1`처럼 `chat/completions`가 붙을 자리까지의 주소
 * @property key 없어도 되는 서버면 비어 있다.
 * @property free 요금이 나오지 않는 곳이라고 사용자가 표시했는지
 * @property models 서버가 알려 준 모델
 * @property typed 사용자가 직접 적은 모델 이름
 */
data class Endpoint(
    val name: String = "",
    val url: String = "",
    val key: String = "",
    val free: Boolean = false,
    val models: List<EndpointModel> = emptyList(),
    val typed: List<String> = emptyList(),
)

/** 서버가 알려 주지 않은 값은 0이나 null로 둔다. 이미지를 읽는지는 모르면 막지 않는다. */
data class EndpointModel(
    val id: String = "",
    val context: Int = 0,
    val vision: Boolean = true,
    val promptPrice: Double? = null,
    val completionPrice: Double? = null,
    val created: Long = 0,
)

/** efforts가 비어 있으면 강도를 고를 수 없는 모델이다. mandatory면 추론을 끌 수 없다. */
data class ReasoningSupport(
    val efforts: List<String> = emptyList(),
    val mandatory: Boolean = false,
    val defaultEffort: String = "",
)

/** 이 앱에서 발생한 사용액만 기록한다. date는 ISO 날짜(yyyy-MM-dd)다. */
data class UsageRecord(
    val date: String = "",
    val today: Double = 0.0,
    val total: Double = 0.0,
)

/** 요금을 아직 모르는 생성의 ID와 요청이 끝난 시각(밀리초). */
data class UnsettledCosts(val since: Map<String, Long> = emptyMap())
