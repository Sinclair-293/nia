package com.nodus.app.state

import com.nodus.app.Alert
import com.nodus.app.AlertAction
import com.nodus.app.data.AppSettings
import com.nodus.app.data.ChatMessage
import com.nodus.app.data.Role
import com.nodus.app.logic.FollowUp
import com.nodus.app.logic.PromptCache
import com.nodus.app.logic.SearchMode
import com.nodus.app.logic.SpendPlanner
import com.nodus.app.logic.find
import com.nodus.app.logic.formatSize
import com.nodus.app.logic.formatUsd
import com.nodus.app.logic.isEndpointModel
import com.nodus.app.logic.rate
import com.nodus.app.logic.searchMode
import com.nodus.app.net.goneEndpoint
import com.nodus.app.tr

private const val MAX_REQUEST_ATTACHMENT_BYTES = 20L * 1024 * 1024

/** 보내기 전에 키, 모델, 첨부, 비용을 확인한다. */
class SendCheck(
    private val config: SettingsState,
    private val catalog: ModelCatalog,
    private val spending: Spending,
    private val tokens: TokenMeter,
    private val alert: (Alert) -> Unit,
) {
    /**
     * 보낼 수 있으면 요청 계획을, 막아야 하면 이유를 알리고 null을 돌려준다.
     * @param settings 요청에 실제로 쓸 설정
     * @param share 같은 돈을 나눠 쓸 요청 수. 동시에 보내는 요청들의 합계가 잔액과 한도를 넘지 않게 한다.
     */
    fun plan(history: List<ChatMessage>, models: List<String>, settings: AppSettings = config.settings, share: Int = 1): SpendPlanner.Plan.Send? {
        val problem = setupProblem(models.first(), settings) ?: contentProblem(history, models.first()) ?: limitProblem(models.first())
        if (problem != null) {
            alert(problem)
            return null
        }
        return affordable(history, models, settings, share)
    }

    /** 돈을 [share]개로 나눠도 답변을 [output]토큰까지, 또는 원하는 만큼 받을 수 있는지. 알리지 않고 답만 준다. */
    fun fits(history: List<ChatMessage>, model: String, settings: AppSettings, share: Int, output: Int): Boolean {
        val plan = spend(history, listOf(model), settings, share) as? SpendPlanner.Plan.Send ?: return false
        return !plan.limited || (plan.maxTokens ?: output) >= output
    }

    /** [plan]과 같지만 보낼 수 없어도 알리지 않는다. 다른 모델이 이어받을 수 있는지 볼 때 쓴다. */
    fun quietPlan(history: List<ChatMessage>, model: String, settings: AppSettings, share: Int): SpendPlanner.Plan.Send? {
        if (setupProblem(model, settings) != null || contentProblem(history, model) != null || limitProblem(model) != null) return null
        return spend(history, listOf(model), settings, share) as? SpendPlanner.Plan.Send
    }

    private fun setupProblem(model: String, settings: AppSettings): Alert? {
        val direct = catalog.directProvider(model)
        return when {
            catalog.isGone(model) -> Alert(goneEndpoint().message.orEmpty(), AlertAction.SETTINGS)
            direct == null && config.settings.apiKey.isBlank() -> Alert(tr(
                "OpenRouter API 키를 먼저 등록하세요.",
                "Register your OpenRouter API key first.",
            ), AlertAction.SETTINGS)
            model.isBlank() -> Alert(tr("모델을 먼저 선택하세요.", "Select a model first."), AlertAction.SETTINGS)
            catalog.find(model)?.chat == false ->
                Alert(tr(
                    "$model 모델은 채팅용이 아니어서 쓸 수 없습니다. 다른 모델을 선택하세요.",
                    "$model is not a chat model and cannot be used. Choose another model.",
                ), AlertAction.SETTINGS)
            direct != null && settings.searchMode != SearchMode.OFF ->
                Alert(tr(
                    "${direct.label}에 직접 연결하는 모델은 웹 검색을 지원하지 않습니다. 웹 검색을 끄고 다시 보내세요.",
                    "Models connected directly to ${direct.label} do not support web search. Turn off web search and send again.",
                ))
            else -> null
        }
    }

    private fun contentProblem(history: List<ChatMessage>, model: String): Alert? {
        // 지난 질문의 이미지는 빼고 보낼 수 있지만, 지금 묻는 이미지가 빠지면 답이 틀린다.
        val question = history.lastOrNull { it.role == Role.USER && it.content != FollowUp.ESCALATE && it.content != FollowUp.CONTINUE }
        if (question != null && question.attachments.any { it.isImage } && !catalog.readsImages(model)) {
            return Alert(tr("$model 모델은 이미지를 읽지 못합니다. 이미지를 지원하는 모델을 선택하세요.", "$model cannot read images. Choose a model that supports images."))
        }
        if (history.sumOf { m -> m.attachments.sumOf { it.size } } > MAX_REQUEST_ATTACHMENT_BYTES) {
            return Alert(tr(
                "대화의 첨부 파일 합계가 ${formatSize(MAX_REQUEST_ATTACHMENT_BYTES)}를 초과했습니다. 새 대화를 시작하세요.",
                "The attachments in this chat exceed ${formatSize(MAX_REQUEST_ATTACHMENT_BYTES)} in total. Start a new chat.",
            ))
        }
        return null
    }

    private fun limitProblem(model: String): Alert? {
        spending.reachedLimit?.let {
            return Alert(
                tr(
                    "설정한 사용 한도(${formatUsd(it)})에 도달했습니다. 설정에서 한도를 늘리거나 사용량을 초기화하세요.",
                    "You have reached your usage limit (${formatUsd(it)}). Raise the limit or reset the usage in Settings.",
                ),
                AlertAction.SETTINGS,
            )
        }
        // 제공사는 금액을 알려 주지 않으므로, 목록에 가격이 없으면 얼마를 썼는지 셀 수 없어 한도도 지킬 수 없다.
        if (catalog.directProvider(model) != null && spending.limitLeft != null && catalog.find(model)?.rate(0) == null) {
            if (isEndpointModel(model)) return Alert(tr(
                "$model 모델은 요금을 알 수 없어 사용 한도를 적용할 수 없습니다. 요금이 나오지 않는 곳이면 설정의 'AI 서버'에서 '요금 없음'을 켜고, 아니면 한도 잠금을 끄세요.",
                "The price of $model is unknown, so the usage limit cannot be applied. If it is free, turn on 'No charge' under AI servers in Settings. Otherwise turn off Limit lock.",
            ), AlertAction.SETTINGS)
            return Alert(
                tr("$model 모델은 목록에 가격이 없어 사용 한도를 적용할 수 없습니다. ", "$model has no price in the list, so the usage limit cannot be applied. ") +
                    tr(
                        "모델 목록을 새로고침하거나, 한도 없이 쓰려면 설정에서 한도 잠금을 끄세요.",
                        "Refresh the model list, or turn off Limit lock in Settings to use it without a limit.",
                    ),
                AlertAction.SETTINGS,
            )
        }
        return null
    }

    // 직접 연결한 요청의 요금은 제공사가 청구하므로 OpenRouter 잔액과 무관하다.
    private fun balanceFor(model: String): Double? = if (catalog.directProvider(model) != null) null else spending.balance?.remaining

    /** 잔액과 한도에 맞춰 답변 길이를 정한다. */
    private fun spend(history: List<ChatMessage>, models: List<String>, settings: AppSettings, share: Int): SpendPlanner.Plan {
        val direct = catalog.directProvider(models.first()) != null
        val left = balanceFor(models.first())
        val limitLeft = spending.limitLeft
        val routed = if (direct) models.take(1) else models.filter { catalog.directProvider(it) == null }
        val inputFactor = if (PromptCache.supports(settings, models.first())) PromptCache.WRITE_FACTOR else 1.0
        val input = tokens.estimate(models.first(), history)
        fun plan(available: Double?) =
            SpendPlanner.planRoute(settings.maxTokens, routed.map(catalog::find), input, available?.div(share), inputFactor, limitLeft?.div(share))

        val plan = plan(listOfNotNull(left, limitLeft).minOrNull())
        // 조회에 실패해 옛 잔액만 안다면 그사이 충전했을 수 있으므로 막지 않고 서버의 판단에 맡긴다.
        return if (plan is SpendPlanner.Plan.Insufficient && spending.balanceError != null) plan(limitLeft) else plan
    }

    /** [spend]의 계획. 보낼 수 없으면 이유를 알리고 null을 돌려준다. */
    private fun affordable(history: List<ChatMessage>, models: List<String>, settings: AppSettings, share: Int): SpendPlanner.Plan.Send? {
        val plan = spend(history, models, settings, share)
        if (plan is SpendPlanner.Plan.Send) return plan
        val left = balanceFor(models.first())
        val limitLeft = spending.limitLeft
        if (share > 1) {
            alert(Alert(tr(
                "호출 ${share}개에 나눠 쓰기에는 잔액이나 남은 사용 한도가 부족합니다. 순차로 처리하거나 더 저렴한 모델을 고르세요.",
                "Your balance or remaining usage limit is not enough to share among $share calls. Run it as one request or choose cheaper models.",
            )))
            return null
        }
        if (limitLeft != null && (left == null || limitLeft < left || spending.balanceError != null)) {
            alert(Alert(tr(
                "남은 사용 한도(${formatUsd(limitLeft)})로는 전송할 수 없습니다.",
                "Your remaining usage limit (${formatUsd(limitLeft)}) is not enough to send this.",
            ), AlertAction.SETTINGS))
            return null
        }
        spending.refreshBalance()
        val shown = formatUsd(left ?: 0.0)
        alert(
            if (spending.balance?.isKeyLimit == true) {
                Alert(tr(
                    "API 키 한도가 부족합니다 (잔여 $shown). OpenRouter 키 설정에서 한도를 늘리세요.",
                    "Your API key's limit is not enough ($shown left). Raise it in the OpenRouter key settings.",
                ))
            } else {
                Alert(tr(
                    "선불 크레딧이 부족합니다 (잔액 $shown). 충전하거나 더 저렴한 모델을 선택하세요.",
                    "Not enough prepaid credit (balance $shown). Top up or choose a cheaper model.",
                ), AlertAction.TOP_UP)
            },
        )
        return null
    }
}
