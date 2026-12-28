package com.nodus.app.state

import com.nodus.app.data.Asset
import com.nodus.app.data.ChatMessage
import com.nodus.app.data.Parallel
import com.nodus.app.data.Piece
import com.nodus.app.data.Role
import com.nodus.app.logic.Planner
import com.nodus.app.logic.PromptBuilder
import com.nodus.app.logic.Refiner
import com.nodus.app.logic.Secrets
import com.nodus.app.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Planner가 정한 새 일을 Worker에게 주기 전에 구체적인 순서와 판정 기준으로 다듬는다. */
class TaskRefiner(private val tools: ParallelTools) {
    /**
     * 새 일들을 Refiner에게 한 번에 보내 다듬는다. 보내지 못했거나 읽을 수 없으면 Planner가 적은 그대로 쓴다.
     * @param work 새 일을 더하기 전의 작업
     * @param tasks 새 일. 이미 있는 조각 뒤에 온다.
     * @param retries 사용자가 보고 있지 않을 때 [ModelCall.Request.retries]
     * @param mayReturn 돌려보낼 수 있는지. 돌려보낸 바로 다음 계획은 다시 돌려보내지 않아, 둘이 끝없이 주고받지 않게 한다.
     * @return 시작할 일과, 그 호출의 기록. 기록의 content에는 돌려보낸 일을, error에는 다듬지 못한 이유를 적는다.
     */
    suspend fun refine(
        messages: List<ChatMessage>,
        work: Parallel,
        tasks: List<Piece>,
        assets: List<Asset>,
        shell: Boolean,
        mayReturn: Boolean,
        retries: Int = 0,
        send: suspend (ModelCall.Request) -> ChatMessage,
    ): Pair<Refiner.Result, ChatMessage> {
        val asIs = Refiner.Result(tasks)
        val model = tools.config.settings.refineModel
        val settings = tools.judgeSettings(careful = true, model)
        val text = withContext(Dispatchers.Default) { Secrets.mask(Refiner.request(messages.last().content, work, tasks, assets)) }
        val message = ChatMessage(role = Role.USER, content = text)
        val plan = tools.check.quietPlan(listOf(message), model, settings, share = 1)
            ?: return asIs to ChatMessage(role = Role.ASSISTANT, model = model, error = tr("다듬을 모델에 보낼 수 없습니다. 키, 잔액, 사용 한도, 모델이 읽을 수 있는 길이를 확인하세요.", "The refining model could not be used. Check its key, your balance and usage limit, and how much it can read."))
        val prompt = listOfNotNull(Refiner.PROMPT, Refiner.RETURN_RULE.takeIf { mayReturn }, if (shell) Refiner.SHELL_NOTE else Refiner.TEXT_NOTE).joinToString("\n\n")
        val answer = send(ModelCall.Request(model, PromptBuilder.withLanguage(prompt), listOf(message), settings, plan, JUDGE_SECONDS, retries = retries))
        val note = answer.copy(content = "", reasoning = "")
        if (answer.error != null) return asIs to note
        val room = Planner.room(work.pieces)
        val result = withContext(Dispatchers.Default) { Refiner.read(answer.content, tasks, work.pieces.size, room, mayReturn, mustStart = work.pieces.isEmpty(), given = text) }
            ?: return asIs to note.copy(error = tr("다듬은 내용을 읽을 수 없습니다.", "The refined tasks could not be read."))
        return result to note.copy(content = result.returned.joinToString("\n"))
    }
}
