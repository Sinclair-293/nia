package com.nodus.app.data

/** Refiner가 정한 판정 기준. 정하지 않은 것은 비어 있다. */
data class Criteria(val success: String = "", val failure: String = "", val stop: String = "") {
    val isEmpty: Boolean get() = success.isEmpty() && failure.isEmpty() && stop.isEmpty()
}

/**
 * 따로 처리하는 조각 하나
 * @property messages 이 조각에만 함께 보낸 이전 메시지의 ID
 * @property files 이 조각에만 함께 보낸 첨부 파일의 ID
 * @property model 이 조각을 맡긴 모델
 * @property turns 명령을 스스로 실행하는 조각이면 [answer]에 이르기까지의 명령 요청과 실행 결과. 결과는 안내 버블로 둔다.
 * @property answer 받은 결과. 실패했으면 error에 이유가 있다.
 * @property started 차례가 되어 요청을 보냈는지
 * @property done 성공이든 실패든 끝났는지
 * @property seconds 요청을 보내고 끝날 때까지 걸린 시간. 차례를 기다린 시간은 넣지 않는다.
 * @property after 먼저 끝나야 하는 조각이 몇 번째인지(0부터). 그 결과를 받아서 시작한다. Planner가 이끄는 작업에만 있다.
 * @property skipped 할 필요가 없어져 시작하지 않고 뺐는지
 * @property from 이 일을 하게 만든 사실이 몇 번째인지(0부터). Planner가 밝힌 것이다.
 * @property retest 다른 조각의 발견을 재검증하는 조각이면 그 발견들이 몇 번째인지(0부터). 앱이 만든다.
 * @property asked Refiner가 다듬기 전에 Planner가 적은 일. 다듬지 않았으면 비어 있다.
 */
data class Piece(
    val title: String = "",
    val task: String = "",
    val messages: List<String> = emptyList(),
    val files: List<String> = emptyList(),
    val model: String = "",
    val turns: List<ChatMessage> = emptyList(),
    val answer: ChatMessage = ChatMessage(role = Role.ASSISTANT),
    val started: Boolean = false,
    val done: Boolean = false,
    val seconds: Double = 0.0,
    val after: List<Int> = emptyList(),
    val skipped: Boolean = false,
    val from: List<Int> = emptyList(),
    val retest: List<Int> = emptyList(),
    val asked: String = "",
    val criteria: Criteria = Criteria(),
) {
    val ok: Boolean get() = done && !skipped && answer.error == null && answer.content.isNotBlank()

    /** 다시 실행할 수 있는, 끝내지 못한 조각인지 */
    val failed: Boolean get() = !ok && !skipped

    val cost: Double get() = (turns + answer).sumOf { it.cost ?: 0.0 }

    fun has(id: String): Boolean = answer.id == id || turns.any { it.id == id }

    fun update(id: String, change: (ChatMessage) -> ChatMessage): Piece = when {
        answer.id == id -> copy(answer = change(answer))
        turns.any { it.id == id } -> copy(turns = turns.map { if (it.id == id) change(it) else it })
        else -> this
    }
}

/**
 * 합친 글을 조각의 원본과 대조한 결과
 * @property lost 합친 글에 없어 원본에서 옮겨 붙인 값과 코드의 수
 * @property added 어느 조각에도 없는 값
 * @property misplaced 출처가 틀린 값
 * @property uncited 출처 표시가 한 번도 없는 조각의 번호
 */
data class MergeReport(
    val lost: Int = 0,
    val added: List<String> = emptyList(),
    val misplaced: List<String> = emptyList(),
    val uncited: List<Int> = emptyList(),
)

/**
 * Planner가 이루려는 목표 하나
 * @property met Planner가 이뤘다고 했고, 근거로 든 조각이 실제로 결과를 냈는지
 * @property evidence 근거가 된 조각이 몇 번째인지(0부터)
 */
data class Goal(val text: String = "", val met: Boolean = false, val evidence: List<Int> = emptyList())

/**
 * 조각이 일하는 도중에 확인해 다른 조각과 Planner에게 바로 알린 사실
 * @property piece 알린 조각의 자리(0부터)
 * @property asset 무엇에 대한 것인지 Worker가 밝힌 이름. 서버 지도에 있는 것이면 그 아래에 남긴다.
 */
data class Fact(val piece: Int = 0, val text: String = "", val asset: String = "")

/** 다른 AI가 같은 것을 직접 다시 확인한 결과. [NONE]이면 아직 확인하지 않았거나 판정하지 못했다. */
enum class Verdict { NONE, CONFIRMED, REFUTED }

/**
 * 조각이 찾아낸 것 하나
 * @property piece 찾은 조각의 자리(0부터)
 * @property quote 근거로 옮겨 적은 출력
 * @property proven [quote]가 그 조각이 실행한 명령의 출력에 그대로 있는지. 모델의 말이 아니라 앱이 대조한 것이다.
 * @property verdict 재검증한 결과. 이것도 근거가 재검증한 조각의 출력에 있을 때만 적는다.
 * @property asset 무엇에 대한 것인지 Worker가 밝힌 이름. 서버 지도에서 그 아래에 둔다.
 */
data class Finding(
    val piece: Int = 0,
    val text: String = "",
    val quote: String = "",
    val proven: Boolean = false,
    val verdict: Verdict = Verdict.NONE,
    val asset: String = "",
)

/**
 * Planner가 결과들을 종합하다 틀린 것을 바로잡은 기록
 * @property kind 무엇을 고쳤는지
 * @property place 고친 것이 몇 번째인지(0부터). 서버 지도의 것이면 -1이다.
 * @property wrong 고치기 전의 글
 * @property text 고친 글. 비어 있으면 틀린 것으로 보고 거둬들인 것이다.
 * @property evidence 틀렸음을 보인 조각의 자리들(0부터)
 */
data class Correction(val kind: Kind = Kind.FACT, val place: Int = -1, val wrong: String = "", val text: String = "", val evidence: List<Int> = emptyList()) {
    enum class Kind { FACT, FINDING, TASK, ASSET }
}

/**
 * 서버에 있는 것 하나. 작업이 끝나도 남아 다음 작업의 Planner가 본다.
 * @property kind 종류. 서비스, 포트, 파일처럼 모델이 정한 말이다.
 * @property parent 이것이 속한 것. 종류와 이름이거나 이름뿐이다. 없으면 비어 있다.
 */
data class Asset(val kind: String = "", val name: String = "", val parent: String = "", val note: String = "", val time: Long = 0)

/**
 * 병렬 작업 한 번의 기록
 * @property limit 동시에 실행한 최대 개수
 * @property judge 나눌 수 있는지 판단한 호출. 비용과 모델만 남긴다.
 * @property merger 결과를 합칠 모델
 * @property merge 결과를 합친 호출. 합치지 않았으면 null이다.
 * @property repair 합친 글을 고친 호출이 있었으면, 두 글 중 쓰지 않은 쪽의 기록. 비용과 모델만 남긴다.
 * @property report 합친 글을 원본과 대조한 결과
 * @property requests 서버에 보낸 요청 수. 옵션이 거부되어 다시 보낸 것도 센다.
 * @property seconds 실제로 흐른 시간
 * @property earlierCost 다시 실행해 바뀐 예전 결과에 든 비용
 * @property goals Planner가 이끄는 작업이면 그 목표. 한 번만 나눈 작업이면 비어 있다.
 * @property plans 결과를 보고 다시 계획한 호출들. content에는 Planner가 밝힌 이유만 남긴다.
 * @property planning 지금 다시 계획하는 중인지
 * @property facts 조각들이 일하는 도중에 알린 사실. 알린 순서대로 뒤에만 더한다.
 * @property findings 조각들이 근거와 함께 찾아낸 것. 알린 순서대로 뒤에만 더한다.
 * @property fixes Planner가 바로잡은 것. 뒤에만 더하고, 같은 것을 다시 고쳤으면 나중 것이 맞다.
 * @property todo Planner가 다음 계획 때 볼 할 일. 계획할 때마다 새로 부르는 모델이 앞의 생각을 이어 가게 한다.
 * @property hints 도는 동안 사용자가 더한 지시
 * @property tokens 지금까지 보내고 받은 토큰. 캐시에서 읽은 것도 센다.
 * @property earlierTokens 마지막으로 시작하거나 이어서 하기 전까지 쓴 토큰. 한도는 그 뒤에 쓴 것만 센다.
 * @property refining 새 일을 다듬는 중인지. [planning]인 동안에만 켜진다.
 * @property refines 새 일을 다듬은 호출들. content에는 돌려보낸 일과 그 이유만 남긴다.
 * @property returned Refiner가 돌려보내 시작하지 않은 일과 그 이유. Planner가 다시 계획할 때 본다.
 * @property capped 토큰 한도에 닿아 새 일을 시작하지 않고 마무리했는지
 */
data class Parallel(
    val pieces: List<Piece> = emptyList(),
    val limit: Int = 1,
    val judge: ChatMessage = ChatMessage(role = Role.ASSISTANT),
    val merger: String = "",
    val merge: ChatMessage? = null,
    val repair: ChatMessage? = null,
    val report: MergeReport? = null,
    val requests: Int = 0,
    val seconds: Double = 0.0,
    val earlierCost: Double = 0.0,
    val goals: List<Goal> = emptyList(),
    val plans: List<ChatMessage> = emptyList(),
    val planning: Boolean = false,
    val facts: List<Fact> = emptyList(),
    val findings: List<Finding> = emptyList(),
    val fixes: List<Correction> = emptyList(),
    val todo: List<String> = emptyList(),
    val hints: List<String> = emptyList(),
    val tokens: Long = 0,
    val earlierTokens: Long = 0,
    val capped: Boolean = false,
    val refining: Boolean = false,
    val refines: List<ChatMessage> = emptyList(),
    val returned: List<String> = emptyList(),
) {
    /** Planner가 결과를 보며 이어서 계획하는 작업인지 */
    val planned: Boolean get() = goals.isNotEmpty()

    /** 합친 글을 끝까지 받았는지 */
    val merged: Boolean get() = merge != null && merge.error == null && merge.content.isNotBlank()

    val cost: Double get() = earlierCost + pieces.sumOf { it.cost } + (listOf(judge) + plans + refines + listOfNotNull(merge, repair)).sumOf { it.cost ?: 0.0 }

    fun has(id: String): Boolean = judge.id == id || merge?.id == id || repair?.id == id || (plans + refines).any { it.id == id } || pieces.any { it.has(id) }

    fun update(id: String, change: (ChatMessage) -> ChatMessage): Parallel = copy(
        pieces = pieces.map { it.update(id, change) },
        judge = if (judge.id == id) change(judge) else judge,
        merge = merge?.let { if (it.id == id) change(it) else it },
        repair = repair?.let { if (it.id == id) change(it) else it },
        plans = plans.map { if (it.id == id) change(it) else it },
        refines = refines.map { if (it.id == id) change(it) else it },
    )

    /** 합치지 않기로 한 작업이 모두 성공해 이어 붙인 채로 끝났는지 */
    val joined: Boolean get() = !planned && merge == null && pieces.all { it.ok }

    /** 다시 합치기 전에 합친 글을 버린다. 든 비용은 남긴다. */
    fun unmerged(): Parallel = copy(
        merge = null,
        repair = null,
        report = null,
        earlierCost = earlierCost + listOfNotNull(merge, repair).sumOf { it.cost ?: 0.0 },
    )

    companion object {
        const val MIN = 2
        const val MAX = 8

        /** Planner가 이끄는 작업 하나에 담을 수 있는 조각 수. 합칠 때 모두 모델 하나에 보낼 수 있어야 한다. */
        const val MAX_PLANNED = 40

        /** 재검증하는 조각까지 더한 수 */
        const val MAX_PIECES = 80

        /** 작업 하나에 모으는 사실의 수 */
        const val MAX_FACTS = 200

        /** 작업 하나에 모으는 발견의 수 */
        const val MAX_FINDINGS = 100

        /** 작업 하나에서 Planner가 바로잡을 수 있는 수 */
        const val MAX_FIXES = 100

        /** 도는 동안 사용자가 더할 수 있는 지시의 수와 길이 */
        const val MAX_HINTS = 20
        const val MAX_HINT = 2000

        /** 고를 수 있는 작업 하나의 토큰 한도. 0이면 제한이 없다. */
        val TOKEN_LIMITS = listOf(0, 100_000, 300_000, 1_000_000, 3_000_000)

        /** 고를 수 있는 조각 하나의 토큰 한도. 0이면 제한이 없다. */
        val PIECE_LIMITS = listOf(0, 50_000, 100_000, 300_000, 1_000_000)

        /** 고를 수 있는 요청 하나의 길이. 0이면 모델이 읽을 수 있는 만큼이다. */
        val REQUEST_SIZES = listOf(40_000, 80_000, 200_000, 0)

        /** 조각 하나와 합치기에 주는 시간(초) */
        const val TIME_LIMIT = 600
    }
}
