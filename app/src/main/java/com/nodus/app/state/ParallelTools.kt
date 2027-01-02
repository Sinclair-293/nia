package com.nodus.app.state

import com.nodus.app.data.AttachmentStore
import com.nodus.app.data.ServerMap
import com.nodus.app.logic.ReasoningEffort
import com.nodus.app.logic.Refiner
import com.nodus.app.logic.SearchMode
import com.nodus.app.logic.WebSearch
import com.nodus.app.logic.isFree
import com.nodus.app.logic.quickEffort
import com.nodus.app.logic.searchMode
import kotlinx.coroutines.sync.Mutex

/** 붐벼서 거절당하면 다시 보내는 횟수. 여러 단계가 이어지는 작업이 한 번의 거절로 끊기지 않게 한다. */
internal const val RETRIES = 5

/** 판단, 계획, 다듬기 호출의 제한 시간(초) */
internal const val JUDGE_SECONDS = 180
private const val JUDGE_TOKENS = 16_000

/** 처음으로 다시 계획할 때 드는 토큰의 어림값. 그 뒤로는 바로 앞의 계획에 든 만큼으로 본다. */
internal const val PLAN_TOKENS = 8000

/** 병렬 작업을 나눠 맡은 클래스들이 함께 쓰는 것과, 호출마다 쓸 설정 */
class ParallelTools(
    val config: SettingsState,
    val chats: Conversations,
    val files: AttachmentStore,
    val composer: ComposerState,
    val check: SendCheck,
    val secrets: SecretGuard,
    val catalog: ModelCatalog,
    val call: ModelCall,
    val maps: ServerMap,
) {
    /** 한 번에 한 조각의 출력만 검사하고 묻는다. 창이 겹치면 나중 것은 묻지도 못하고 취소된다. */
    val checking = Mutex()

    /** 판단만 하는 호출에는 웹 검색과 SSH, 답변 형식을 넣지 않는다. */
    fun judgeSettings(careful: Boolean, model: String = config.settings.judgeModel) = plain().let {
        val effort = quickEffort(catalog.find(model), ReasoningEffort.of(it.reasoningEffort), careful)
        it.copy(temperature = 0.0, strictMode = false, maxTokens = JUDGE_TOKENS, reasoningEffort = effort.name)
    }

    fun plain() = config.settings.copy(webSearch = "OFF", sshEnabled = false)

    /**
     * 조각에 쓸 설정
     * @param tools 웹 검색을 켜면 조각이 스스로 검색하고 문서를 읽는지. 그러면 질문마다 검색하는 방식은 쓰지 않는다.
     *   명령을 실행하는 조각에서는 출력을 보낼 때마다 그 출력으로 검색하게 된다.
     */
    fun workerSettings(shell: Boolean, tools: Boolean) = config.settings.copy(sshEnabled = shell).let { if (tools || !call.canPaySearch) it.copy(webSearch = SearchMode.OFF.name) else it }

    val webOn: Boolean get() = config.settings.searchMode != SearchMode.OFF

    /** Planner의 지침에 덧붙일, 조각이 웹을 쓸 수 있다는 말. 쓸 수 없으면 비어 있다. */
    fun webNote(): String {
        val s = config.settings
        return if (webOn && (0 until s.modelSlots).any { call.reachesWeb(s.pieceModel(it)) }) "\n\n" + WebSearch.PLAN_NOTE else ""
    }

    /** Planner의 지침에 덧붙일, 맡긴 일을 Refiner가 다듬는다는 말 */
    fun refineNote() = if (config.settings.parallelRefine) "\n\n" + Refiner.PLAN_NOTE else ""

    /** [model] 대신 쓸 수 있는, 사용자가 조각에 고른 다른 모델. 무료 모델을 유료 모델로 바꿔 돈이 들게 하지는 않는다. */
    fun alternatives(model: String): List<String> {
        val settings = config.settings
        val free = catalog.find(model)?.isFree == true
        return (0..<settings.modelSlots).map(settings::pieceModel).distinct().filter { other ->
            other != model && !call.isResting(other) && catalog.find(other)?.chat != false && (!free || catalog.find(other)?.isFree == true)
        }
    }
}
