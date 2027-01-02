package com.nodus.app.state

import com.nodus.app.data.ChatMessage
import com.nodus.app.data.Parallel
import com.nodus.app.logic.Evidence
import com.nodus.app.logic.Planner
import com.nodus.app.logic.Secrets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 조각 하나가 일하는 도중에 다른 조각, Planner와 주고받는 곳
 * @param index 이 조각의 자리(0부터)
 * @param start 조각에게 보낸 글을 만들 때의 상태. 거기 든 것은 다시 알리지 않는다.
 * @param knowledge 서버에 대해 알아낸 것을 적는 곳. 명령을 실행하지 않는 작업이면 없다.
 * @param onFact 새 사실을 알렸을 때 부른다.
 */
class PieceBoard(
    private val record: WorkRecord,
    private val index: Int,
    start: Parallel,
    private val knowledge: ServerKnowledge?,
    private val onFact: () -> Unit,
) {
    private var seen = start.facts.size
    private var heard = start.hints.size
    private var found = start.findings.size
    private var fixed = start.fixes.size
    private val told = start.pieces.indices.filterTo(mutableSetOf()) { start.pieces[it].done }

    /**
     * 답변에 적힌 사실, 발견, 서버의 구성을 모두가 보게 적는다.
     * @param turns 지금까지의 과정. 발견의 근거를 여기 있는 출력과 대조한다.
     * @param last 마지막 답변인지. 결과로 전해지므로 사실은 따로 알리지 않는다.
     */
    suspend fun post(answer: String, turns: List<ChatMessage>, last: Boolean = false) {
        val now = record.read() ?: return
        val piece = now.pieces[index]
        // 출력이 길 수 있어 대조는 화면 스레드에서 하지 않는다. 그사이 목록이 바뀔 수 있으므로 읽은 것만 가져와 지금 목록에 더한다.
        val read = withContext(Dispatchers.Default) {
            if (piece.retest.isEmpty()) Evidence.findings(answer, index, turns) else Evidence.verdicts(answer, piece, turns, now.findings)
        }
        val latest = record.read() ?: return
        val told = Planner.facts(answer, index, latest)
        val facts = if (last) emptyList() else told
        record.change { work ->
            if (piece.retest.isEmpty()) work.copy(facts = work.facts + facts, findings = Evidence.join(work.findings, read))
            else Evidence.recheckGoals(work.copy(facts = work.facts + facts, findings = Evidence.judge(work.findings, read, piece.retest)))
        }
        val changed = record.read()?.findings != latest.findings
        val assets = withContext(Dispatchers.Default) { Evidence.assets(answer, System.currentTimeMillis()) }
        if (assets.isNotEmpty()) knowledge?.learn(index, assets)
        // 작업이 끝나기 전에 멈춰도 남도록 알아낸 즉시 적는다.
        if (changed || told.isNotEmpty()) knowledge?.remember(told - facts.toSet())
        if (facts.isNotEmpty() || read.isNotEmpty() && piece.retest.isEmpty()) onFact()
    }

    /** 지난번에 알린 뒤로 생긴 일 */
    fun news(): String? {
        val now = record.read() ?: return null
        return Planner.news(now, index, seen, told, heard, if (now.pieces[index].retest.isEmpty()) found else now.findings.size, fixed)?.let(Secrets::mask).also {
            seen = now.facts.size
            heard = now.hints.size
            found = now.findings.size
            fixed = now.fixes.size
            told += now.pieces.indices.filter { now.pieces[it].done }
        }
    }

    suspend fun trace(query: String): String? {
        val now = record.read() ?: return null
        return withContext(Dispatchers.Default) { Planner.trace(query, now, index)?.let(Secrets::mask) }
    }
}
