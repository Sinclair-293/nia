package com.nodus.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import com.nodus.app.ChatViewModel
import com.nodus.app.data.ChatMessage
import com.nodus.app.data.Correction
import com.nodus.app.data.Criteria
import com.nodus.app.data.Goal
import com.nodus.app.data.MergeReport
import com.nodus.app.data.Parallel
import com.nodus.app.data.Piece
import com.nodus.app.data.Role
import com.nodus.app.data.Verdict
import com.nodus.app.logic.Fixes
import com.nodus.app.logic.Netcat
import com.nodus.app.logic.Ssh
import com.nodus.app.logic.contextLabel
import com.nodus.app.logic.formatUsd
import com.nodus.app.logic.parseSegments
import com.nodus.app.logic.showsSsh
import com.nodus.app.logic.telemetry
import com.nodus.app.tr

@Composable
fun ParallelTitle(work: Parallel, modifier: Modifier) =
    Text(tr("병렬 작업 · 조각 ${work.pieces.size}개", "Parallel work · ${work.pieces.size} parts"), modifier, fontSize = TextSize.small, fontWeight = FontWeight.SemiBold, color = Palette.Text)

/** 먼저 끝나야 하는 조각 */
internal fun afterText(piece: Piece) = piece.after.joinToString { "${it + 1}" }.let { tr("조각 $it 다음에 시작", "Starts after part $it") }

/** @param judged 이뤘는지까지 보여 줄지 */
@Composable
internal fun Goals(goals: List<Goal>, judged: Boolean, modifier: Modifier = Modifier) = Column(modifier, verticalArrangement = Arrangement.spacedBy(Space.s)) {
    Text(tr("목표", "Goals"), fontSize = TextSize.body, fontWeight = FontWeight.SemiBold, color = Palette.Text)
    goals.forEachIndexed { i, goal ->
        Text("${i + 1}. ${goal.text}", fontSize = TextSize.body, lineHeight = TextSize.body.reading)
        if (judged) Meta(
            if (goal.met) goal.evidence.joinToString { "${it + 1}" }.let { tr("Planner가 달성으로 판단 · 근거 조각 $it", "The planner says it is met · based on part $it") }
            else tr("아직 확인되지 않음", "Not confirmed yet"),
            strong = goal.met,
        )
    }
}

/** 조각마다의 상태와 원본 결과, 실패했을 때 할 수 있는 일, 쓴 호출과 시간 */
@Composable
fun ParallelCard(vm: ChatViewModel, message: ChatMessage, work: Parallel, streaming: Boolean, isLast: Boolean) {
    val failed = work.pieces.count { it.failed }
    if (work.planned) Goals(work.goals, judged = true, Modifier.padding(horizontal = Space.l))
    Column(Modifier.padding(horizontal = Space.l), verticalArrangement = Arrangement.spacedBy(Space.m)) {
        work.pieces.forEachIndexed { i, piece -> PieceRow(vm, i, piece) }
    }
    val inset = Modifier.padding(horizontal = Space.l)
    work.hints.forEach { Hint(tr("더한 지시: $it", "Added: $it"), inset) }
    if (work.facts.isNotEmpty()) Facts(vm, work, inset)
    if (work.findings.isNotEmpty()) Findings(vm, work, inset)
    if (work.fixes.isNotEmpty()) Corrections(vm, work, inset)
    if (streaming) {
        val state = if (work.refining) tr("새 일을 다듬는 중", "Refining the new tasks")
        else if (work.report != null) tr("원본과 다른 곳을 고치는 중", "Correcting what differs from the originals")
        else if (work.planning) tr("결과를 보고 다음 일을 계획하는 중", "Planning the next tasks from the results")
        else if (work.pieces.all { it.done }) tr("합치는 중", "Merging") else tr(
            "조각 ${work.pieces.count { it.done }}/${work.pieces.size} 끝남",
            "${work.pieces.count { it.done }} of ${work.pieces.size} parts finished",
        )
        return Column(inset, verticalArrangement = Arrangement.spacedBy(Space.s)) {
            PlannerNote(work)
            RefinerNote(work, work.pieces)
            if (vm.canHint(message)) HintField(vm, message, work)
            Meta(state, strong = true)
            if (vm.reconnecting) Meta(tr("연결이 끊겨 다시 연결하는 중", "Connection lost, reconnecting"))
            tokensText(work)?.let { Meta(tr("지금까지 토큰 $it", "$it tokens so far")) }
        }
    }
    Column(inset, verticalArrangement = Arrangement.spacedBy(Space.s)) {
        PlannerNote(work)
        RefinerNote(work, work.pieces)
    }
    if (work.capped) Hint(tr(
        "토큰 한도에 닿아 하던 일을 정리했습니다. 이어서 하면 한도만큼 더 씁니다. 한도는 설정의 병렬 작업에서 바꿉니다.",
        "The token limit was reached, so the work was wrapped up. Continuing uses up to that many more. Change the limit under Parallel work in Settings.",
    ), inset)
    work.merge?.error?.let {
        if (it == ChatMessage.STOPPED) Hint(tr("합치기를 중단해 결과를 이어 붙였습니다.", "Merging was stopped, so the results are joined as they are."), inset)
        else ErrorText(tr("합치지 못해 결과를 그대로 이어 붙였습니다. $it", "Merging failed, so the results are joined as they are. $it"), inset)
    }
    if (work.merged) {
        work.report?.let { MergeReportText(it, work.planned, inset) }
    }
    if (isLast && !vm.busy) {
        val good = work.pieces.count { it.ok }
        // 합치지 못한 모델에 다시 맡기지 않아도 되게 여기서 바꿀 수 있다.
        var merger by remember(message.id, work.merger) { mutableStateOf(work.merger) }
        if (!work.merged && good >= 2) Column(inset) {
            Meta(tr("합칠 모델", "Model to merge with"))
            PieceModel(vm, merger) { merger = it }
        }
        Column(Modifier.padding(horizontal = Space.l)) {
            Choices {
                if (work.planned) SoftButton({ vm.retryParallel(message) }, enabled = !vm.preparing) { Text(
                    if (failed > 0) tr("못 끝낸 조각 ${failed}개부터 이어서 하기", "Continue with $failed unfinished part(s)") else tr("이어서 계획하기", "Keep planning"),
                ) }
                else if (failed > 0) SoftButton({ vm.retryParallel(message) }, enabled = !vm.preparing) { Text(tr("실패한 조각 ${failed}개 다시 실행", "Run $failed failed part(s) again")) }
                if (!work.merged && good >= 2) SoftButton({ vm.mergeParallel(message, merger) }, enabled = !vm.preparing) { Text(
                    if (failed > 0) tr("있는 결과로 합치기 (호출 1~2개)", "Merge what is there (1–2 calls)") else tr("합치기 (호출 1~2개)", "Merge (1–2 calls)"),
                ) }
            }
        }
    }
    Meta(summary(work), inset, maxLines = 4)
}

/** 도는 작업에 지시를 더하는 칸 */
@Composable
private fun HintField(vm: ChatViewModel, message: ChatMessage, work: Parallel) {
    var text by rememberSaveable(message.id) { mutableStateOf("") }
    if (work.hints.size < Parallel.MAX_HINTS) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.m)) {
        Field(text, { text = it.take(Parallel.MAX_HINT) }, Modifier.weight(1f), placeholder = { Text(tr("도는 중에 지시 더하기", "Add an instruction")) })
        SoftButton({ if (vm.hintParallel(message, text)) text = "" }, enabled = text.isNotBlank()) { Text(tr("보내기", "Send")) }
    }
}

/** 조각들이 일하는 도중에 서로 알린 사실. 명령의 출력에서 나온 것이라 SSH가 잠기면 가린다. */
@Composable
private fun Facts(vm: ChatViewModel, work: Parallel, modifier: Modifier) {
    var open by remember { mutableStateOf(false) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Space.s)) {
        TextAction(tr("서로 알린 사실 ${work.facts.size}개 ${if (open) "접기" else "펼치기"}", "${if (open) "Hide" else "Show"} ${work.facts.size} shared fact(s)")) { open = !open }
        if (!open) return@Column
        if (vm.sshCovered) return@Column LockedBlock(vm)
        work.facts.forEach { Text("[${it.piece + 1}] ${it.text}", fontSize = TextSize.body, lineHeight = TextSize.body.reading) }
    }
}

/** Planner가 결과를 종합하다 바로잡은 것. 고치기 전의 글도 함께 보인다. SSH가 잠기면 가린다. */
@Composable
private fun Corrections(vm: ChatViewModel, work: Parallel, modifier: Modifier) {
    var open by remember { mutableStateOf(false) }
    val fixes = Fixes.latest(work.fixes)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Space.s)) {
        TextAction(tr("Planner가 바로잡은 정보 ${fixes.size}개 ${if (open) "접기" else "펼치기"}", "${if (open) "Hide" else "Show"} ${fixes.size} correction(s) by the planner")) { open = !open }
        if (!open) return@Column
        if (vm.sshCovered) return@Column LockedBlock(vm)
        fixes.forEach { fix ->
            Text(fix.wrong, fontSize = TextSize.body, lineHeight = TextSize.body.reading, color = Palette.Muted, textDecoration = if (fix.kind == Correction.Kind.TASK) null else TextDecoration.LineThrough)
            Text(fix.text.ifEmpty { tr("틀린 정보로 보고 뺐습니다.", "Withdrawn as wrong.") }, fontSize = TextSize.body, lineHeight = TextSize.body.reading)
            Meta(tr("근거 조각 ", "Evidence: part ") + fix.evidence.joinToString { "${it + 1}" })
        }
    }
}

/** 조각들이 찾은 것과, 앱이 근거를 대조하고 다른 조각이 재검증한 결과. SSH가 잠기면 가린다. */
@Composable
private fun Findings(vm: ChatViewModel, work: Parallel, modifier: Modifier) {
    var open by remember { mutableStateOf(false) }
    val confirmed = work.findings.count { it.verdict == Verdict.CONFIRMED }
    val refuted = work.findings.count { it.verdict == Verdict.REFUTED }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Space.s)) {
        TextAction(tr(
            "발견 ${work.findings.size}개 · 재검증됨 $confirmed · 틀림 $refuted ${if (open) "접기" else "펼치기"}",
            "${if (open) "Hide" else "Show"} ${work.findings.size} finding(s) · $confirmed confirmed · $refuted refuted",
        )) { open = !open }
        if (!open) return@Column
        if (vm.sshCovered) return@Column LockedBlock(vm)
        work.findings.forEachIndexed { i, finding ->
            Text("[${finding.piece + 1}] ${finding.text}", fontSize = TextSize.body, lineHeight = TextSize.body.reading)
            if (finding.quote.isNotEmpty()) Text(finding.quote, fontFamily = JetBrainsMono, fontSize = TextSize.small, lineHeight = TextSize.small.reading, color = Palette.Muted)
            when {
                Fixes.of(work.fixes, Correction.Kind.FINDING, i) != null -> ErrorText(tr("Planner가 틀린 것으로 보고 바로잡음", "Corrected by the planner"))
                finding.verdict == Verdict.REFUTED -> ErrorText(tr("재검증에서 틀린 것으로 나옴", "Refuted by the re-check"))
                finding.verdict == Verdict.CONFIRMED -> Meta(tr("다른 조각이 재검증함", "Confirmed by another part"), strong = true)
                finding.proven -> Meta(tr("근거가 실제 출력에 있음 · 재검증 안 됨", "Evidence is in the real output · not re-checked"))
                else -> ErrorText(tr("근거가 실제 출력에 없음", "Evidence is not in the real output"))
            }
        }
    }
}

/** Planner가 마지막으로 정한 것과 그 이유. 계획을 받지 못했으면 그 이유를 알린다. */
@Composable
private fun PlannerNote(work: Parallel) {
    val last = work.plans.lastOrNull { it.content.isNotEmpty() || it.error != null } ?: return
    val error = last.error
    if (error == null) Hint(tr("Planner: ${last.content}", "Planner: ${last.content}"))
    else if (error != ChatMessage.STOPPED) ErrorText(tr("다시 계획하지 못해 새 일을 더하지 않았습니다. $error", "Could not plan again, so no new tasks were added. $error"))
}

/** Refiner가 다듬은 일의 수와, 시작하지 않고 돌려보낸 일. 다듬지 못했으면 그 이유를 알린다. */
@Composable
internal fun RefinerNote(work: Parallel, pieces: List<Piece>) {
    if (work.refines.isEmpty()) return
    val refined = pieces.count { it.asked.isNotEmpty() }
    if (refined > 0) Hint(tr("Refiner: 일 ${refined}개를 다듬음", "Refiner: refined $refined task(s)"))
    work.refines.flatMap { it.content.lines() }.filter { it.isNotBlank() }.forEach { Hint(tr("Planner에게 돌려보냄 · $it", "Sent back to the planner · $it")) }
    val error = work.refines.last().error ?: return
    if (error != ChatMessage.STOPPED) ErrorText(tr("다듬지 못해 Planner가 적은 그대로 맡겼습니다. $error", "Could not refine, so the planner's tasks were used as they are. $error"))
}

/** Refiner가 정한 판정 기준 */
@Composable
internal fun CriteriaText(criteria: Criteria, modifier: Modifier = Modifier) {
    if (criteria.isEmpty) return
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Space.xxs)) {
        listOf(tr("성공", "Success") to criteria.success, tr("실패", "Failure") to criteria.failure, tr("멈출 때", "Stop when") to criteria.stop)
            .filter { it.second.isNotEmpty() }.forEach { (name, text) -> Hint("$name: $text") }
    }
}

/** 합친 글을 원본과 대조한 결과. 이상이 없어도 무엇까지 확인했는지 적는다. */
@Composable
private fun MergeReportText(report: MergeReport, planned: Boolean, modifier: Modifier) {
    if (report.lost > 0) ErrorText(tr(
        "합치면서 값이나 코드 ${report.lost}개가 빠져, 원본을 답변 끝에 그대로 붙였습니다.",
        "${report.lost} value(s) or pieces of code were left out while merging, so the originals are copied at the end of the answer.",
    ), modifier)
    if (report.added.isNotEmpty()) ErrorText(tr(
        "어느 조각에도 없는 값: ${listed(report.added)}. 지어냈거나 계산한 값일 수 있습니다.",
        "In none of the parts: ${listed(report.added)}. These may be made up or calculated.",
    ), modifier)
    if (report.misplaced.isNotEmpty()) ErrorText(tr(
        "출처가 다른 값 (표시된 조각 → 실제 조각): ${listed(report.misplaced)}",
        "Cited to the wrong part (cited → actual): ${listed(report.misplaced)}",
    ), modifier)
    if (report.uncited.isNotEmpty()) ErrorText(tr(
        "합친 글에 조각 ${report.uncited.joinToString()}의 출처 표시가 없습니다. 내용이 빠졌을 수 있으니 위의 원본을 확인하세요.",
        "The merged answer never cites part ${report.uncited.joinToString()}. Something may be missing, so check the original above.",
    ), modifier)
    if (report == MergeReport()) Hint(if (planned) tr(
        "합친 글의 주소, 명령 같은 값이 조각의 결과에 있는 것을 확인했습니다. 빠진 내용과 문장의 뜻은 확인하지 못하니 위의 원본도 보세요.",
        "Values such as addresses in the merged answer were found in the parts' results. Omissions and the meaning of sentences are not checked, so see the originals above too.",
    ) else tr(
        "숫자, 주소, 명령, 코드를 원본과 대조해 이상이 없습니다. 문장의 뜻은 확인하지 못합니다.",
        "Numbers, addresses, commands, and code match the originals. The meaning of sentences is not checked.",
    ), modifier)
}

private fun listed(items: List<String>) = items.take(8).joinToString() + if (items.size > 8) tr(" 외 ${items.size - 8}개", " and ${items.size - 8} more") else ""

/** 쓴 토큰. 토큰을 세지 않던 버전에서 한 작업은 0이므로 적지 않는다. */
internal fun tokensText(work: Parallel): String? = work.tokens.takeIf { it > 0 }?.let { contextLabel(it.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()) }

private fun summary(work: Parallel): String {
    val pieceTime = work.pieces.sumOf { it.seconds }
    val tokens = tokensText(work)
    return tr(
        "요청 ${work.requests}번${if (work.plans.isEmpty()) "" else " (다시 계획 ${work.plans.size}번)"}${if (work.refines.isEmpty()) "" else " (다듬기 ${work.refines.size}번)"} · 동시 ${if (work.limit >= Parallel.MAX_PLANNED) "제한 없음" else "${work.limit}개까지"} · 걸린 시간 ${secondsText(work.seconds)} (조각 시간의 합 ${secondsText(pieceTime)})${if (tokens == null) "" else " · 토큰 $tokens"} · ${formatUsd(work.cost)}",
        "${work.requests} requests${if (work.plans.isEmpty()) "" else " (${work.plans.size} for planning)"}${if (work.refines.isEmpty()) "" else " (${work.refines.size} for refining)"} · ${if (work.limit >= Parallel.MAX_PLANNED) "no limit" else "up to ${work.limit}"} at a time · took ${secondsText(work.seconds)} (parts add up to ${secondsText(pieceTime)})${if (tokens == null) "" else " · $tokens tokens"} · ${formatUsd(work.cost)}",
    )
}

@Composable
private fun PieceRow(vm: ChatViewModel, index: Int, piece: Piece) {
    var open by remember { mutableStateOf(false) }
    val error = piece.answer.error
    val stopped = error == ChatMessage.STOPPED
    val command = piece.turns.lastOrNull()?.takeIf { !piece.done && piece.answer.content.isEmpty() }
    val state = when {
        command != null && Netcat.interrupted(command.content, "") != null -> tr("명령 실행 중", "Running a command")
        command != null -> tr("결과를 읽는 중", "Reading the output")
        piece.ok -> tr("완료", "Done")
        piece.skipped -> tr("필요 없어져 뺌", "Dropped")
        piece.done && stopped -> tr("중단됨", "Stopped")
        piece.done -> tr("실패", "Failed")
        piece.started -> tr("실행 중 · ${piece.answer.content.length}자", "Running · ${piece.answer.content.length} chars")
        piece.after.isNotEmpty() -> afterText(piece)
        else -> tr("차례 기다림", "Waiting")
    }
    Column(Modifier.fillMaxWidth().card(), verticalArrangement = Arrangement.spacedBy(Space.m)) {
        Column(
            Modifier.fillMaxWidth().clickable { open = !open }.padding(horizontal = Space.l, vertical = Space.m),
            verticalArrangement = Arrangement.spacedBy(Space.s),
        ) {
            Text("[${index + 1}] ${piece.title}", fontSize = TextSize.lead, lineHeight = TextSize.lead.reading, fontWeight = FontWeight.Medium, color = Palette.Text)
            val used = if (!piece.started) "" else if (piece.turns.isNotEmpty()) " · " + tr("명령 ${piece.commands}개 · ${secondsText(piece.seconds)}", "${piece.commands} command(s) · ${secondsText(piece.seconds)}")
            else " · " + tr("${secondsText(piece.seconds)} / 제한 ${minutesText(Parallel.TIME_LIMIT)}", "${secondsText(piece.seconds)} of ${minutesText(Parallel.TIME_LIMIT)}")
            Meta("$state$used · ${piece.answer.model.ifEmpty { piece.model }.substringAfter('/')} · ${if (open) tr("접기", "hide") else tr("펼치기", "show")}", maxLines = 2, strong = piece.ok)
            if (piece.done && error != null && !stopped) ErrorText(error)
        }
        if (open) {
            val inset = Modifier.padding(horizontal = Space.l)
            if (piece.retest.isEmpty() || !vm.sshCovered) Hint(piece.task, inset)
            CriteriaText(piece.criteria, inset)
            if (piece.from.isNotEmpty()) Meta(tr("알려진 사실에서 시작한 일", "Started from a reported fact"), inset)
            if (vm.sshCovered && piece.showsSsh) return@Column Box(inset.padding(bottom = Space.m)) { LockedBlock(vm) }
            Turns(vm, piece.turns)
            AnswerText(vm, remember(piece.answer.content) { parseSegments(piece.answer.content) }, inset, request = null)
            Meta(telemetry(piece.answer).orEmpty(), inset.padding(bottom = Space.m))
        }
    }
}

/** 처음에 펼쳐 보일 과정의 수. 수백 개를 한꺼번에 그리면 화면이 멈춘다. */
private const val SHOWN_TURNS = 10

/** 조각이 요청한 명령과 실행 결과. 여기서는 다시 실행할 수 없다. */
@Composable
internal fun Turns(vm: ChatViewModel, turns: List<ChatMessage>) {
    var shown by remember { mutableIntStateOf(SHOWN_TURNS) }
    val hidden = (turns.size - shown).coerceAtLeast(0)
    if (hidden > 0) TextAction(tr("이전 과정 ${hidden}개 더 보기", "Show $hidden earlier step(s)")) { shown += SHOWN_TURNS }
    turns.drop(hidden).forEach { turn ->
        key(turn.id) {
            when {
                turn.role == Role.ASSISTANT -> AnswerText(vm, remember(turn.content) { parseSegments(turn.content) }, Modifier.padding(horizontal = Space.l), request = null)
                turn.content.startsWith(Ssh.PREFIX) -> SshResult(vm, turn, isLast = false)
                else -> Notice(turn)
            }
        }
    }
}
