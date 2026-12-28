package com.nodus.app.state

import com.nodus.app.data.ChatMessage
import com.nodus.app.data.Parallel
import com.nodus.app.data.Role
import com.nodus.app.data.SshServer
import com.nodus.app.data.Verdict
import com.nodus.app.logic.Planner
import com.nodus.app.logic.PromptBuilder
import com.nodus.app.logic.Splitter
import com.nodus.app.tr
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 처음 계획할 때 보내는 서버 지도의 길이 */
private const val START_MAP_CHARS = 8000

/** 병렬 버튼을 눌렀을 때, 요청을 나눌 수 있는지 모델에 묻고 답을 읽는다. */
class PlanJudge(private val tools: ParallelTools, private val refiner: TaskRefiner) {
    /**
     * 판단할 요청. 보낼 수 없으면 이유를 알리고 null을 돌려준다.
     * @param server 조각이 명령을 스스로 실행할 서버. 실행하지 않으면 null이다.
     * @param planned 한 번 나누고 끝내지 않고 Planner가 이끌게 할지
     */
    suspend fun judgeRequest(messages: List<ChatMessage>, server: SshServer?, planned: Boolean): ModelCall.Request? {
        val settings = tools.judgeSettings(careful = planned)
        val shell = server != null
        val known = if (planned && server != null && tools.config.settings.parallelMap) Planner.mapNote(tools.maps.of(server), START_MAP_CHARS) else ""
        val message = ChatMessage(role = Role.USER, content = known.ifEmpty { null }?.plus("\n").orEmpty() + withContext(Dispatchers.IO) { Splitter.transcript(messages, tools.files::read) })
        val plan = tools.check.plan(listOf(message), listOf(settings.judgeModel), settings) ?: return null
        val prompt = when {
            planned -> Planner.START_PROMPT + "\n\n" + Planner.room(settings.workers) + (if (shell) "\n\n" + Planner.SHELL_NOTE else "") + tools.webNote() + tools.refineNote()
            else -> if (shell) Splitter.PROMPT + "\n\n" + Splitter.SHELL_NOTE else Splitter.PROMPT
        }
        return ModelCall.Request(settings.judgeModel, PromptBuilder.withLanguage(prompt), listOf(message), settings, plan, JUDGE_SECONDS)
    }

    /**
     * @param server 조각이 명령을 스스로 실행할 서버
     * @return 판단과 그 호출의 기록. 응답을 받지 못했으면 나누지 않는 것으로 본다. Planner의 계획이면 기록에 목표가 있다.
     */
    suspend fun judge(messages: List<ChatMessage>, request: ModelCall.Request, planned: Boolean, server: SshServer?): Pair<Splitter.Verdict, Parallel> {
        var requests = 0
        val began = System.nanoTime()
        val answer = tools.call.run(UUID.randomUUID().toString(), request, onSend = { requests++ }, onLate = {})
        val record = Parallel(judge = answer.copy(content = "", reasoning = ""), requests = requests, seconds = secondsSince(began), tokens = spentTokens(answer, request))
        val error = answer.error
        if (error != null) return Splitter.Verdict.Single(tr("판단하지 못했습니다. $error", "The decision failed. $error")) to record
        if (!planned) return withContext(Dispatchers.Default) { Splitter.parse(answer.content, messages) } to record
        val start = withContext(Dispatchers.Default) { Planner.start(answer.content, messages) }
        return when {
            start == null -> Splitter.Verdict.Single(tr("계획을 읽을 수 없습니다.", "The plan could not be read.")) to record
            start.pieces.isEmpty() -> Splitter.Verdict.Single(start.reason.ifEmpty { tr("나눌 필요가 없는 작업입니다.", "The task does not need to be split.") }) to record
            else -> {
                val plan = record.copy(goals = start.goals, todo = start.todo)
                if (!tools.config.settings.parallelRefine) return Splitter.Verdict.Split(start.reason, start.pieces) to plan
                val known = if (server != null && tools.config.settings.parallelMap) tools.maps.of(server) else emptyList()
                var used = 0L
                val (refined, note) = refiner.refine(messages, plan, start.pieces, known, server != null, mayReturn = true) { ask ->
                    tools.call.run(UUID.randomUUID().toString(), ask, onSend = { requests++ }, onLate = {}).also { used = spentTokens(it, ask) }
                }
                Splitter.Verdict.Split(start.reason, refined.pieces) to
                    plan.copy(refines = listOf(note), returned = refined.returned, requests = requests, seconds = secondsSince(began), tokens = plan.tokens + used)
            }
        }
    }
}
