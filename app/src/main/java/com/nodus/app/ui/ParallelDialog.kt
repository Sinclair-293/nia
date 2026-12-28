package com.nodus.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import com.nodus.app.ChatViewModel
import com.nodus.app.data.Parallel
import com.nodus.app.data.Piece
import com.nodus.app.data.SshServer
import com.nodus.app.logic.SearchMode
import com.nodus.app.logic.Ssh
import com.nodus.app.logic.contextLabel
import com.nodus.app.logic.find
import com.nodus.app.logic.isEndpointModel
import com.nodus.app.logic.isFree
import com.nodus.app.logic.searchMode
import com.nodus.app.logic.showsSsh
import com.nodus.app.state.ParallelDraft
import com.nodus.app.tr

/** 스스로 실행한 명령의 수 */
internal val Piece.commands: Int get() = turns.count { it.content.startsWith(Ssh.PREFIX) }

/** 조각들을 보내기 전에 무엇을 몇 번 보내는지 보여 주고 고르게 한다. */
@Composable
fun ParallelDialog(vm: ChatViewModel, draft: ParallelDraft) {
    val limit = vm.settings.parallelLimit.coerceIn(1, Parallel.MAX)
    val unlimited = draft.planned && vm.settings.unlimited
    val merger = draft.merger
    val ready = !vm.preparing && (draft.pieces.map { it.model } + merger).all { vm.parallelProblem(it) == null }
    AlertDialog(
        onDismissRequest = vm::cancelParallel,
        modifier = Modifier.wideDialog(),
        properties = WideDialog,
        shape = DialogShape,
        title = { Text(
            if (draft.planned) if (draft.question != null) tr("이 계획으로 시작할까요?", "Start with this plan?") else tr("이어서 계획할까요?", "Keep planning?")
            else if (draft.question != null) tr("${draft.pieces.size}개로 나눠 동시에 처리할까요?", "Split into ${draft.pieces.size} parts and run them together?")
            else tr("실패한 조각 ${draft.pieces.size}개를 다시 실행할까요?", "Run ${draft.pieces.size} failed part(s) again?"),
        ) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.l)) {
                if (draft.question != null) {
                    if (draft.reason.isNotEmpty()) Hint(tr("AI의 판단: ${draft.reason}", "The AI's reason: ${draft.reason}"))
                    if (!draft.planned) Text(tr(
                        "판단이 틀릴 수 있습니다. 한 조각이 다른 조각의 결과를 써야 하면 '순차로 처리'를 고르세요.",
                        "This decision can be wrong. If one part needs another part's result, choose 'As one request'.",
                    ), fontSize = TextSize.body, lineHeight = TextSize.body.reading)
                }
                if (draft.planned) {
                    Goals(draft.goals, judged = false)
                    if (draft.question != null) RefinerNote(draft.judged, draft.pieces)
                    if (draft.question == null) Text(
                        if (draft.pieces.isEmpty()) tr("지금까지의 결과를 Planner에게 보내 다음 일을 정합니다.", "The results so far are sent to the planner, which decides what to do next.")
                        else tr("끝내지 못한 조각을 다시 실행하고, 그 결과를 보고 이어서 계획합니다.", "Unfinished parts run again, and planning continues from their results."),
                        fontSize = TextSize.body, lineHeight = TextSize.body.reading,
                    )
                }
                draft.server?.let { ShellWarning(it, if (!draft.planned) draft.pieces.size else if (unlimited) Parallel.MAX_PLANNED else limit, draft.planned) }
                draft.pieces.forEachIndexed { i, piece ->
                    Column(Modifier.fillMaxWidth().card().padding(Space.l), verticalArrangement = Arrangement.spacedBy(Space.s)) {
                        Text("${draft.indexes[i] + 1}. ${piece.title}", fontSize = TextSize.lead, fontWeight = FontWeight.SemiBold, color = Palette.Text)
                        if (piece.after.isNotEmpty()) Meta(afterText(piece))
                        Hint(piece.task)
                        CriteriaText(piece.criteria)
                        Meta(context(vm, draft, piece), maxLines = 6)
                        val ran = piece.commands
                        if (ran > 0) Meta(tr("명령 ${ran}개를 실행한 데서 이어서 합니다", "Continues after the $ran command(s) already run"), maxLines = 2)
                        PieceModel(vm, piece.model) { draft.pieces[i] = piece.copy(model = it) }
                        ModelProblem(vm, piece.model)
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(Space.s)) {
                    Meta(tr("결과 합치기", "Merging the results"))
                    PieceModel(vm, merger) { draft.merger = it }
                    ModelProblem(vm, merger)
                }
                if (draft.planned) Text(tr(
                    "호출 수는 정해져 있지 않습니다. 결과를 보고 Planner가 조각을 모두 ${Parallel.MAX_PLANNED}개까지 늘릴 수 있습니다. 새 조각은 설정에서 고른 모델이 맡습니다. ${if (unlimited) "시작할 수 있는 조각은 모두 동시에 실행하고" else "동시에 ${limit}개까지"}, 호출마다 최대 ${minutesText(Parallel.TIME_LIMIT)}입니다. 요금이나 하루 한도가 걱정되면 지켜보다가 중단하세요.",
                    "The number of calls is not fixed. The planner can add parts from the results, up to ${Parallel.MAX_PLANNED} in all. New parts use the models chosen in Settings. ${if (unlimited) "Every part that can start runs at the same time" else "Up to $limit at a time"}, at most ${minutesText(Parallel.TIME_LIMIT)} per call. If cost or a daily limit worries you, watch it and stop it when you want.",
                ), fontSize = TextSize.body, lineHeight = TextSize.body.reading, fontWeight = FontWeight.Medium)
                else if (vm.settings.parallelJoin) Text(tr(
                    "호출 ${draft.pieces.size}개${if (draft.server != null) " 이상이" else "가"} 나갑니다. 모두 성공하면 합치지 않고 이어 붙입니다. 동시에 ${limit}개까지, 호출마다 최대 ${minutesText(Parallel.TIME_LIMIT)}입니다.",
                    "This makes ${if (draft.server != null) "at least " else ""}${draft.pieces.size} calls. If all succeed, the results are joined without merging. Up to $limit at a time, at most ${minutesText(Parallel.TIME_LIMIT)} each.",
                ), fontSize = TextSize.body, lineHeight = TextSize.body.reading, fontWeight = FontWeight.Medium)
                else Text(tr(
                    "호출 ${draft.calls - 1}개${if (draft.server != null) " 이상이" else "가"} 나갑니다 (조각 ${draft.pieces.size} + 합치기 1). 합친 글이 원본과 다르면 고치는 호출이 1개 더 나갑니다. 동시에 ${limit}개까지, 호출마다 최대 ${minutesText(Parallel.TIME_LIMIT)}입니다.",
                    "This makes ${if (draft.server != null) "at least " else ""}${draft.calls - 1} calls (${draft.pieces.size} for parts + 1 to merge), and 1 more to correct the merged answer if it differs from the originals. Up to $limit at a time, at most ${minutesText(Parallel.TIME_LIMIT)} each.",
                ), fontSize = TextSize.body, lineHeight = TextSize.body.reading, fontWeight = FontWeight.Medium)
                if (draft.planned && vm.settings.searchMode != SearchMode.OFF) Meta(tr("필요하면 웹을 검색하고 문서를 읽음", "Searches the web and reads documents when needed"), maxLines = 2)
                val tokens = vm.settings.parallelTokens
                if (tokens > 0) Meta(tr("토큰 한도 ${contextLabel(tokens)} · 가까워지면 새 일을 멈추고 마무리", "Token limit ${contextLabel(tokens)} · wraps up when close"), maxLines = 2)
                if (draft.pieces.any { !isEndpointModel(it.model) && vm.catalog.find(it.model)?.isFree == true }) Hint(tr(
                    "OpenRouter의 무료 모델은 분당 20번, 하루 50번(크레딧을 10달러 이상 샀으면 1,000번)까지 부를 수 있어 일부 조각이 거절될 수 있습니다.",
                    "OpenRouter limits free models to 20 calls a minute and 50 a day (1,000 if you have bought at least \$10 of credits), so some parts may be turned down.",
                ))
                OtherCompanies(vm, draft.pieces.map { it.model } + merger)
            }
        },
        confirmButton = {
            Choices {
                TextButton(vm::cancelParallel) { Text(tr("취소", "Cancel")) }
                if (draft.question != null) TextButton({ vm.runAsOne(draft) }, enabled = !vm.preparing) { Text(tr("순차로 처리", "As one request")) }
                PrimaryButton({ vm.runParallel(draft) }, enabled = ready) {
                    Text(if (draft.server != null) tr("위험을 알고 실행", "Run anyway") else if (draft.planned) tr("시작", "Start") else if (draft.question != null) tr("병렬 실행", "Run in parallel") else tr("다시 실행", "Run again"))
                }
            }
        },
    )
}

/** 조각들이 명령을 스스로 실행할 때의 경고. 자동 실행을 켤 때 동의했더라도 여러 개가 한꺼번에 도는 것은 다시 알린다. */
@Composable
private fun ShellWarning(server: SshServer, count: Int, planned: Boolean) = Column(verticalArrangement = Arrangement.spacedBy(Space.s)) {
    if (planned) ErrorText(tr(
        "매우 위험 · AI가 스스로 일을 늘려 가며, 한 번에 ${count}개까지 묻지 않고 서버에서 명령을 실행합니다. 이 서버만 다루라고 지시하지만 앱이 막지는 않습니다. 횟수 제한이 없고 명령마다 요금이 듭니다.",
        "Very dangerous · AIs keep adding work for themselves, and up to $count at a time run commands on your server without asking. They are told to stay on this server, but the app does not block commands. There is no limit, and each command costs money.",
    )) else ErrorText(tr(
        "매우 위험 · AI ${count}개가 서로 모른 채 각자 묻지 않고 서버에서 명령을 실행합니다. 횟수 제한이 없고 명령마다 요금이 듭니다.",
        "Very dangerous · $count AIs run commands on your server without asking, and none of them knows what the others do. There is no limit, and each command costs money.",
    ))
    Meta("${Ssh.target(server)} ~/${Ssh.FOLDER}", maxLines = 3)
}

@Composable
internal fun PieceModel(vm: ChatViewModel, model: String, onSelect: (String) -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    ModelName(model, Modifier.weight(1f), TextSize.body)
    Box {
        var open by remember { mutableStateOf(false) }
        TextAction(tr("모델 변경", "Change model")) { open = true }
        ModelDropdown(vm, open, model, { open = false }, keyOnly = true, onSelect = onSelect)
    }
}

/** 이 조각에만 함께 보내는 대화와 파일 */
private fun context(vm: ChatViewModel, draft: ParallelDraft, piece: Piece): String {
    val messages = vm.current.messages + listOfNotNull(draft.question)
    val quoted = piece.messages.mapNotNull { id -> messages.firstOrNull { it.id == id } }
        .map { if (vm.sshCovered && it.showsSsh) tr("잠긴 SSH 내용", "locked SSH content") else "\"${it.content.trim().replace('\n', ' ').take(30)}…\"" }
    val files = messages.flatMap { it.attachments }.filter { it.id in piece.files }.map { it.name }.distinct()
    val all = quoted + files
    return if (all.isEmpty()) tr("함께 보내는 대화 없음", "No earlier messages are sent") else tr("함께 보냄: ${all.joinToString()}", "Also sent: ${all.joinToString()}")
}
