package com.nodus.app.state

import com.nodus.app.data.ChatMessage
import com.nodus.app.data.Parallel
import com.nodus.app.data.Role
import com.nodus.app.logic.MergeCheck
import com.nodus.app.logic.Pieces
import com.nodus.app.logic.PromptBuilder
import com.nodus.app.logic.Secrets
import com.nodus.app.logic.SpendPlanner
import com.nodus.app.tr
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 조각들의 결과를 글 하나로 합치고, 합친 글을 원본과 대조한다. */
class ResultMerger(private val tools: ParallelTools) {
    /** 결과를 하나로 합친다. 보낼 수 없거나 실패하면 이어 붙인 글이 그대로 남는다. */
    suspend fun merge(record: WorkRecord) {
        val work = record.read() ?: return
        val question = record.asked().lastOrNull() ?: return
        // 도는 동안 더한 지시도 요청의 일부다. 이미 가린 글이다.
        val asked = question.content + if (work.hints.isEmpty()) "" else work.hints.joinToString("\n", "\n\n[Added later by the user]\n") { "- $it" }
        val message = withContext(Dispatchers.Default) { ChatMessage(role = Role.USER, content = Pieces.mergeRequest(asked, work.pieces, work.goals, work.findings, work.fixes)) }
        // 긴 요청은 잘라서 보내므로, 자르기 전에 가린 것으로 다시 만든다.
        suspend fun masked() = withContext(Dispatchers.Default) {
            message.copy(content = Secrets.mask(Pieces.mergeRequest(Secrets.mask(asked), work.pieces, work.goals, work.findings, work.fixes)))
        }
        // Planner가 이끄는 작업은 조각끼리 주고받을 때처럼 묻지 않고 가린다.
        val safe = if (work.planned) masked() else {
            val checked = tools.secrets.checkAll(listOf(tr("합칠 결과", "Results to merge") to message))?.single() ?: return
            if (checked == message) message else masked()
        }
        // 합친 글은 조각들을 모두 담아야 하므로 답변 길이를 결과의 합계보다 짧게 두지 않는다.
        val written = work.pieces.sumOf { it.answer.outputTokens ?: 0 }
        val settings = tools.plain().let { if (it.maxTokens == 0 || work.planned) it else it.copy(maxTokens = maxOf(it.maxTokens, written + written / 5)) }
        val model = work.merger.ifEmpty { settings.mergeModel }
        val plan: SpendPlanner.Plan.Send = tools.check.plan(listOf(safe), listOf(model), settings) ?: return
        val id = UUID.randomUUID().toString()
        val request = ModelCall.Request(model, PromptBuilder.withLanguage(if (work.planned) Pieces.PLANNED_MERGE_PROMPT else Pieces.MERGE_PROMPT), listOf(safe), settings, plan, Parallel.TIME_LIMIT, retries = if (work.planned) RETRIES else 0)
        fun keep(answer: ChatMessage) = record.changeMessage {
            it.copy(content = answer.content, parallel = it.parallel?.copy(merge = answer))
        }
        val first = tools.call.run(id, request, { record.countRequest() }, { record.late(id, it) }, ::keep)
        record.countTokens(first, request)
        keep(first)
        if (record.read()?.merged != true) return

        // 결과를 가리고 보냈으면 가린 글과 대조한다. 가린 값을 빠진 것으로 보고 되살리면 안 된다.
        val pieces = if (safe == message) work.pieces else withContext(Dispatchers.Default) { work.pieces.map { it.copy(answer = it.answer.copy(content = Secrets.mask(it.answer.content))) } }
        // 고친 값과 발견의 근거는 조각의 답변에 없고 출력에만 있을 수 있다.
        val checked = work.findings.joinToString("\n") { it.text + "\n" + it.quote } + "\n" + work.fixes.joinToString("\n") { it.text }
        suspend fun compare(answer: ChatMessage) = withContext(Dispatchers.Default) { MergeCheck.check(answer.content, pieces, asked, all = !work.planned, checked) }
        fun accept(answer: ChatMessage, result: MergeCheck.Result, unused: ChatMessage?) = record.changeMessage {
            // 대조하는 사이 뒤늦게 확인된 비용을 잃지 않게 적어 둔 것을 쓴다.
            fun cost(of: ChatMessage) = listOfNotNull(it.parallel?.merge, it.parallel?.repair).firstOrNull { saved -> saved.id == of.id }?.cost ?: of.cost
            val whole = answer.copy(content = Pieces.closed(answer.content) + MergeCheck.appendix(result, pieces), cost = cost(answer))
            val spare = unused?.let { other -> other.copy(content = "", reasoning = "", cost = cost(other)) }
            it.copy(content = whole.content, parallel = it.parallel?.copy(merge = whole, repair = spare, report = result.report))
        }
        val before = compare(first)
        accept(first, before, null)
        if (before.problems == 0) return
        record.persist()

        // 다른 점을 알려 주고 한 번만 고치게 한다. 나아지지 않으면 처음 글을 둔다.
        val fix = withContext(Dispatchers.Default) {
            val sent = Secrets.find(safe.content)
            if (Secrets.find(first.content).any { it !in sent }) null
            else ChatMessage(role = Role.USER, content = MergeCheck.fixRequest(safe.content, first.content, before))
        } ?: return
        val fixPlan = tools.check.plan(listOf(fix), listOf(model), settings) ?: return
        val fixId = UUID.randomUUID().toString()
        val fixing = request.copy(history = listOf(fix), plan = fixPlan)
        val fixed = tools.call.run(fixId, fixing, { record.countRequest() }, { record.late(fixId, it) }) { received ->
            record.change { it.copy(repair = received.copy(content = "", reasoning = "")) }
        }
        record.countTokens(fixed, fixing)
        // 고친 곳만 짧게 답한 글을 전체 대신 쓰지 않는다.
        val whole = fixed.error == null && fixed.content.length * 2 >= first.content.length
        val after = if (whole) compare(fixed) else null
        if (after != null && after.problems < before.problems) accept(fixed, after, unused = first)
    }
}
