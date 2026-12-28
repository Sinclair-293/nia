package com.nodus.app.data

import com.nodus.app.tr
import java.util.UUID

data class AppSettings(
    val apiKey: String = "",
    val primaryModel: String = "anthropic/claude-sonnet-5.6",
    val fallbackModel: String = "deepseek/deepseek-r1-0528",
    val autoFallback: Boolean = true,
    /** 답변이 부족할 때 다시 검토를 맡길 상위 모델 */
    val escalationModel: String = "anthropic/claude-opus-5.6",
    /** 앱이 화면에 없을 때 답변이 끝나면 알림을 띄운다. */
    val notifyDone: Boolean = false,
    val temperature: Double = 0.7,
    /** ReasoningEffort 이름 */
    val reasoningEffort: String = "AUTO",
    /** 최근에 고른 모델. 드롭다운 맨 위에 보여준다. */
    val recentModels: List<String> = emptyList(),
    /** 답변 길이 상한. 0이면 모델과 크레딧이 허용하는 만큼 쓴다. */
    val maxTokens: Int = 16000,
    val mode: String = PresetMode.PWN.name,
    /** 모드 이름 -> 사용자가 고친 기본 프롬프트 */
    val promptOverrides: Map<String, String> = emptyMap(),
    /** SearchMode 이름 */
    val webSearch: String = "OFF",
    val strictMode: Boolean = false,
    val researchFraming: Boolean = false,
    /** CachePolicy 이름 */
    val promptCache: String = "AUTO",
    val budgetLock: Boolean = false,
    /** 한도가 0이면 해당 한도는 검사하지 않는다. */
    val dailyLimit: Double = 1.0,
    val totalLimit: Double = 10.0,
    val githubToken: String = "",
    /** 승인받은 사용자가 제공사에 직접 연결할 때 쓰는 키 */
    val anthropicKey: String = "",
    val openAiKey: String = "",
    /** 사용자가 등록한 다른 AI 서버들. 주소와 키가 들어 있어 암호화해 저장한다. */
    val endpoints: List<Endpoint> = emptyList(),
    /** owner/repo */
    val githubRepo: String = "",
    val githubBranch: String = "main",
    /** DataPolicy 이름 */
    val dataPolicy: String = "NO_TRAINING",
    /** AppLanguage 이름 */
    val language: String = "AUTO",
    /** 위험과 개인정보 안내에 동의하고 켰는지 */
    val sshEnabled: Boolean = false,
    val ssh: SshServer? = null,
    /** 병렬 작업 버튼을 쓸지 */
    val parallel: Boolean = false,
    /** 결과가 나올 때마다 Planner가 다음 일을 이어서 계획할지 */
    val parallelPlan: Boolean = false,
    /** 동시에 실행할 조각 수 */
    val parallelLimit: Int = 3,
    /** 이어서 계획하는 작업이면 [parallelLimit]과 상관없이 할 수 있는 조각을 모두 동시에 실행할지 */
    val parallelAll: Boolean = true,
    /** 첫 번째 조각을 맡길 모델. 비어 있으면 주력 모델이다. */
    val parallelModel: String = "",
    /** 두 번째 조각부터 차례로 맡길 모델. 없거나 비어 있으면 첫 번째와 같다. */
    val parallelMore: List<String> = emptyList(),
    /** 나눌 수 있는지 판단할 모델. 비어 있으면 조각과 같다. */
    val parallelJudge: String = "",
    /** Planner가 맡길 일을 Worker에게 주기 전에 다듬을지와, 다듬을 모델. 모델이 비어 있으면 계획하는 모델과 같다. */
    val parallelRefine: Boolean = false,
    val parallelRefiner: String = "",
    /** 결과를 합칠 모델. 비어 있으면 판단하는 모델과 같다. */
    val parallelMerge: String = "",
    /** 한 번만 나눈 작업이면, 모두 성공했을 때 AI로 합치지 않고 이어 붙인 채로 끝낼지 */
    val parallelJoin: Boolean = false,
    /** 병렬 작업 하나에 쓸 토큰. 넘기 전에 새 일을 멈추고 마무리한다. 0이면 제한이 없다. */
    val parallelTokens: Int = 0,
    /** 명령을 스스로 실행하는 조각 하나에 쓸 토큰. 넘기 전에 명령을 그만두고 답하게 한다. 0이면 제한이 없다. */
    val parallelPiece: Int = 0,
    /** 이어서 계획하는 작업에서, 조각이 찾은 것을 다른 조각이 직접 다시 확인할지 */
    val parallelRetest: Boolean = true,
    /** 조각들이 알아낸 서버의 구성을 기기에 남겨 다음 작업에 쓸지 */
    val parallelMap: Boolean = true,
    /** 명령을 스스로 실행하는 조각이 요청 하나에 담아 보낼 토큰. 넘으면 오래된 과정을 줄인다. 0이면 모델이 읽을 수 있는 만큼이다. */
    val parallelRequest: Int = 80_000,
    /** SSH 네트워크 명령이 건드릴 수 있는 대상을 제한하는 방식. WhitelistMode 이름. 기본은 OFF(제한 없음). */
    val sshWhitelistMode: String = WhitelistMode.OFF.name,
    /** 허용할 IP·도메인·CIDR 목록. 등록한 서버와 localhost는 목록과 상관없이 늘 허용한다. */
    val sshWhitelist: List<String> = emptyList(),
    /** 병렬 작업의 자원 사용 프리셋. ParallelPreset 이름. 기본은 MANUAL(값을 건드리지 않고 직접 설정). */
    val parallelPreset: String = ParallelPreset.MANUAL.name,
) {
    /** 할 수 있는 조각을 모두 동시에 실행하는지 */
    val unlimited: Boolean get() = parallelPlan && parallelAll

    /** 동시에 실행할 조각의 최대 개수 */
    val workers: Int get() = if (unlimited) Parallel.MAX_PLANNED else parallelLimit.coerceIn(1, Parallel.MAX)

    /** 돌아가며 조각을 맡을 모델의 수. 동시에 실행할 수가 정해져 있지 않으면 고른 모델까지다. */
    val modelSlots: Int get() =
        if (unlimited) (parallelMore.indexOfLast { it.isNotBlank() } + 2).coerceAtMost(Parallel.MAX) else parallelLimit.coerceIn(1, Parallel.MAX)

    val pieceModel: String get() = parallelModel.trim().ifEmpty { primaryModel.trim() }

    /** [index]번째(0부터) 조각을 맡길 모델. 조각이 모델보다 많으면 처음부터 다시 돌아가며 맡긴다. */
    fun pieceModel(index: Int): String =
        parallelMore.getOrNull(index % modelSlots - 1).orEmpty().trim().ifEmpty { pieceModel }

    val judgeModel: String get() = parallelJudge.trim().ifEmpty { pieceModel }
    val refineModel: String get() = parallelRefiner.trim().ifEmpty { judgeModel }
    val mergeModel: String get() = parallelMerge.trim().ifEmpty { judgeModel }

    /** 켜져 있고 등록한 서버도 있으면 그 서버 */
    val activeSsh: SshServer? get() = ssh?.takeIf { sshEnabled }

    /** 허용 목록을 적용하는 방식. 저장된 이름이 깨졌으면 OFF로 본다. */
    val whitelistMode: WhitelistMode get() = runCatching { WhitelistMode.valueOf(sshWhitelistMode) }.getOrDefault(WhitelistMode.OFF)

    /** 지금 고른 병렬 프리셋. 저장된 이름이 깨졌으면 MANUAL로 본다. */
    val parallelPresetMode: ParallelPreset get() = runCatching { ParallelPreset.valueOf(parallelPreset) }.getOrDefault(ParallelPreset.MANUAL)

    /**
     * 병렬 프리셋을 적용한 설정. MANUAL은 이름만 바꾸고 값은 그대로 둔다(직접 설정 유지).
     * 절약은 토큰·동시 실행을 보수적으로 낮추고 Planner를 끈다. 풀파워는 ARTEX식으로 Planner를 켜고
     * 동시 실행과 토큰 제한을 모두 푼다. 모델 선택과 재검증·웹 검색 같은 품질 토글은 건드리지 않는다.
     */
    fun withParallelPreset(preset: ParallelPreset): AppSettings = when (preset) {
        ParallelPreset.MANUAL -> copy(parallelPreset = preset.name)
        ParallelPreset.ECONOMY -> copy(
            parallelPreset = preset.name,
            parallelPlan = false,
            parallelAll = false,
            parallelLimit = 2,
            parallelTokens = 100_000,
            parallelPiece = 50_000,
            parallelRequest = 40_000,
        )
        ParallelPreset.FULL -> copy(
            parallelPreset = preset.name,
            parallelPlan = true,
            parallelAll = true,
            parallelTokens = 0,
            parallelPiece = 0,
            parallelRequest = 0,
        )
    }
}

/**
 * SSH 네트워크 명령(nmap, curl 등)이 건드릴 수 있는 대상을 허용 목록으로 제한하는 방식.
 * 앱이 강제로 막는 벽이 아니라 사용자가 켜고 끄는 설정이다. 기본은 OFF.
 */
enum class WhitelistMode(private val ko: String, private val en: String) {
    OFF("끄기", "Off"),
    WARN("경고만", "Warn only"),
    BLOCK("전체 차단", "Block");

    val label: String get() = tr(ko, en)
}

/** 병렬 작업의 자원 사용 프리셋. ECONOMY·FULL은 토큰과 동시 실행 값을 한 번에 세팅하고, MANUAL은 사용자가 직접 설정한다. */
enum class ParallelPreset(private val ko: String, private val en: String) {
    ECONOMY("절약", "Economy"),
    FULL("풀파워", "Full power"),
    MANUAL("직접", "Manual");

    val label: String get() = tr(ko, en)
}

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
