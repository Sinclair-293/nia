package com.nodus.app.ui

import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nodus.app.ChatViewModel
import com.nodus.app.data.ChatMessage
import com.nodus.app.data.MergeReport
import com.nodus.app.data.Parallel
import com.nodus.app.data.Piece
import com.nodus.app.data.Role
import com.nodus.app.data.SshServer
import com.nodus.app.logic.Netcat
import com.nodus.app.logic.Ssh
import com.nodus.app.logic.find
import com.nodus.app.logic.formatUsd
import com.nodus.app.logic.isFree
import com.nodus.app.logic.parseSegments
import com.nodus.app.logic.showsSsh
import com.nodus.app.logic.telemetry
import com.nodus.app.state.ParallelDraft
import com.nodus.app.tr
import java.util.Locale

@Composable
fun ParallelSection(vm: ChatViewModel) {
    val s = vm.settings
    Section(tr("병렬 작업", "Parallel work")) {
        Toggle(tr("병렬 작업 사용", "Use parallel work"), tr(
            "입력창에 병렬 버튼이 생깁니다. 누르면 서로 독립인 작업인지 AI가 판단하고, 나눈 계획을 확인받은 뒤 동시에 처리합니다. 조각마다 요금이 듭니다.",
            "Adds a parallel button to the message box. When you tap it, the AI checks whether the work splits into independent parts, shows you the plan, and then runs the parts at the same time. Each part is billed.",
        ), s.parallel) { on -> vm.updateSettings { it.copy(parallel = on) } }
        if (!s.parallel) return@Section
        Text(tr("동시에 실행할 조각", "Parts at the same time"), fontSize = 15.sp, fontWeight = FontWeight.Medium)
        Choices {
            (1..Parallel.MAX).forEach { n -> Choice(s.parallelLimit == n, { vm.updateSettings { it.copy(parallelLimit = n) } }, "$n") }
        }
        val slots = s.parallelLimit.coerceIn(1, Parallel.MAX)
        ModelRow(vm, if (slots == 1) tr("조각을 맡을 모델", "Model for the parts") else tr("조각 1 담당 모델", "Model for part 1"), s.pieceModel, keyOnly = true) { id ->
            vm.updateSettings { it.copy(parallelModel = id) }
        }
        Problem(vm, s.pieceModel)
        if (s.parallelModel.isEmpty()) Hint(tr("지금 채팅에 쓰는 모델을 따라갑니다.", "Follows the model used in chat."))
        else TextAction(tr("채팅 모델과 같게", "Same as the chat model")) { vm.updateSettings { it.copy(parallelModel = "") } }
        (1..<slots).forEach { i -> key(i) { ExtraModel(vm, i) } }
        if (slots > 1) Hint(tr(
            "조각이 ${slots}개보다 많으면 조각 1의 모델부터 다시 돌아가며 맡깁니다. 실행하기 전에 조각마다 바꿀 수 있습니다.",
            "If there are more than $slots parts, the models are used again starting from part 1. You can change each part before it runs.",
        ))
        ModelRow(vm, tr("나눌 수 있는지 판단할 모델", "Model that decides whether to split"), s.judgeModel, keyOnly = true) { id -> vm.updateSettings { it.copy(parallelJudge = id) } }
        Problem(vm, s.judgeModel)
        if (s.parallelJudge.isEmpty()) Hint(if (slots == 1) tr("조각을 맡을 모델과 같습니다.", "Same as the model for the parts.") else tr("조각 1 담당 모델과 같습니다.", "Same as the model for part 1."))
        else TextAction(if (slots == 1) tr("조각 모델과 같게", "Same as the parts") else tr("조각 1과 같게", "Same as part 1")) { vm.updateSettings { it.copy(parallelJudge = "") } }
        ModelRow(vm, tr("결과를 모아 합칠 모델", "Model that merges the results"), s.mergeModel, keyOnly = true) { id -> vm.updateSettings { it.copy(parallelMerge = id) } }
        Problem(vm, s.mergeModel)
        if (s.parallelMerge.isEmpty()) Hint(tr("판단하는 모델과 같습니다.", "Same as the model that decides."))
        else TextAction(tr("판단 모델과 같게", "Same as the deciding model")) { vm.updateSettings { it.copy(parallelMerge = "") } }
        Hint(tr(
            "합치는 AI에게는 채팅 페르소나 대신 원본과 대조하며 합치는 검수자 역할을 줍니다.",
            "The merging AI gets the role of a reviewer who checks against the originals, instead of your chat persona.",
        ))
        OtherCompanies(vm, (0..<slots).map(s::pieceModel) + s.judgeModel + s.mergeModel)
    }
}

/** 두 번째 조각부터의 모델. [index]는 0부터 센 조각의 번호다. */
@Composable
private fun ExtraModel(vm: ChatViewModel, index: Int) {
    fun set(id: String) = vm.updateSettings { s ->
        s.copy(parallelMore = List(maxOf(s.parallelMore.size, index)) { if (it == index - 1) id else s.parallelMore.getOrNull(it).orEmpty() })
    }
    val model = vm.settings.pieceModel(index)
    ModelRow(vm, tr("조각 ${index + 1} 담당 모델", "Model for part ${index + 1}"), model, keyOnly = true, ::set)
    Problem(vm, model)
    if (vm.settings.parallelMore.getOrNull(index - 1).isNullOrEmpty()) Hint(tr("조각 1 담당 모델과 같습니다.", "Same as the model for part 1."))
    else TextAction(tr("조각 1과 같게", "Same as part 1")) { set("") }
}

@Composable
private fun Problem(vm: ChatViewModel, model: String) {
    vm.parallelProblem(model)?.let { ErrorText(it) }
}

/** 대화가 가는 회사. 직접 연결이면 그 제공사, 아니면 OpenRouter를 거친 모델의 회사다. */
private fun destination(vm: ChatViewModel, model: String) = vm.directProvider(model)?.label ?: "OpenRouter · ${model.substringBefore('/')}"

/** 채팅에 쓰는 모델과 다른 회사에도 대화 일부가 가면 알린다. */
@Composable
private fun OtherCompanies(vm: ChatViewModel, models: List<String>) {
    val usual = destination(vm, vm.settings.primaryModel)
    val others = models.map { destination(vm, it) }.distinct() - usual
    if (others.isNotEmpty()) ErrorText(tr(
        "대화의 일부를 채팅 모델과 다른 곳에도 보냅니다: ${others.joinToString()}",
        "Parts of the chat also go to places other than your chat model: ${others.joinToString()}",
    ))
}

private fun minutes(seconds: Int) = tr("${seconds / 60}분", "${seconds / 60} min")

private fun time(seconds: Double) =
    if (seconds < 60) tr(String.format(Locale.US, "%.0f초", seconds), String.format(Locale.US, "%.0f s", seconds))
    else tr("${seconds.toInt() / 60}분 ${seconds.toInt() % 60}초", "${seconds.toInt() / 60} min ${seconds.toInt() % 60} s")

/** 스스로 실행한 명령의 수 */
private val Piece.commands: Int get() = turns.count { it.content.startsWith(Ssh.PREFIX) }

/** 조각들을 보내기 전에 무엇을 몇 번 보내는지 보여 주고 고르게 한다. */
@Composable
fun ParallelDialog(vm: ChatViewModel, draft: ParallelDraft) {
    val limit = vm.settings.parallelLimit
    val merger = draft.merger
    val ready = !vm.preparing && (draft.pieces.map { it.model } + merger).all { vm.parallelProblem(it) == null }
    AlertDialog(
        onDismissRequest = vm::cancelParallel,
        modifier = Modifier.wideDialog(),
        properties = WideDialog,
        shape = DialogShape,
        title = { Text(
            if (draft.question != null) tr("${draft.pieces.size}개로 나눠 동시에 처리할까요?", "Split into ${draft.pieces.size} parts and run them together?")
            else tr("실패한 조각 ${draft.pieces.size}개를 다시 실행할까요?", "Run ${draft.pieces.size} failed part(s) again?"),
        ) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                if (draft.question != null) {
                    if (draft.reason.isNotEmpty()) Hint(tr("AI의 판단: ${draft.reason}", "The AI's reason: ${draft.reason}"))
                    Text(tr(
                        "판단이 틀릴 수 있습니다. 한 조각이 다른 조각의 결과를 써야 하면 '순차로 처리'를 고르세요.",
                        "This decision can be wrong. If one part needs another part's result, choose 'As one request'.",
                    ), fontSize = 13.sp, lineHeight = 20.sp)
                }
                draft.server?.let { ShellWarning(it, draft.pieces.size) }
                draft.pieces.forEachIndexed { i, piece ->
                    Column(Modifier.fillMaxWidth().card().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("${draft.indexes[i] + 1}. ${piece.title}", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Palette.Text)
                        Hint(piece.task)
                        Meta(context(vm, draft, piece), maxLines = 6)
                        val ran = piece.commands
                        if (ran > 0) Meta(tr("명령 ${ran}개를 실행한 데서 이어서 합니다", "Continues after the $ran command(s) already run"), maxLines = 2)
                        PieceModel(vm, piece.model) { draft.pieces[i] = piece.copy(model = it) }
                        Problem(vm, piece.model)
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Meta(tr("결과 합치기", "Merging the results"))
                    PieceModel(vm, merger) { draft.merger = it }
                    Problem(vm, merger)
                }
                Text(tr(
                    "호출 ${draft.calls - 1}개${if (draft.server != null) " 이상이" else "가"} 나갑니다 (조각 ${draft.pieces.size} + 합치기 1). 합친 글이 원본과 다르면 고치는 호출이 1개 더 나갑니다. 동시에 ${limit}개까지, 호출마다 최대 ${minutes(Parallel.TIME_LIMIT)}입니다.",
                    "This makes ${if (draft.server != null) "at least " else ""}${draft.calls - 1} calls (${draft.pieces.size} for parts + 1 to merge), and 1 more to correct the merged answer if it differs from the originals. Up to $limit at a time, at most ${minutes(Parallel.TIME_LIMIT)} each.",
                ), fontSize = 13.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)
                if (draft.pieces.any { vm.catalog.find(it.model)?.isFree == true }) Hint(tr(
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
                    Text(if (draft.server != null) tr("위험을 알고 실행", "Run anyway") else if (draft.question != null) tr("병렬 실행", "Run in parallel") else tr("다시 실행", "Run again"))
                }
            }
        },
    )
}

/** 조각들이 명령을 스스로 실행할 때의 경고. 자동 실행을 켤 때 동의했더라도 여러 개가 한꺼번에 도는 것은 다시 알린다. */
@Composable
private fun ShellWarning(server: SshServer, count: Int) = Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    ErrorText(tr(
        "매우 위험 · AI ${count}개가 각자 명령을 정해 묻지 않고 서버에서 실행합니다. 위험한 명령도 마찬가지이고, 서로 하는 일을 모릅니다.",
        "Very dangerous · $count AIs each decide on commands and run them on your server without asking, dangerous ones included, and none of them knows what the others do.",
    ))
    Meta("${Ssh.target(server)} ~/${Ssh.FOLDER}", maxLines = 3)
    ErrorText(tr(
        "횟수 제한이 없고 명령마다 AI를 다시 부르므로, 멈추지 않으면 잔액이나 사용 한도까지 쓸 수 있습니다.",
        "There is no limit on commands and each one calls the AI again, so unless you stop it, it can use up your balance or usage limit.",
    ))
}

@Composable
private fun PieceModel(vm: ChatViewModel, model: String, onSelect: (String) -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    ModelName(model, Modifier.weight(1f), 13.sp)
    Box {
        var open by remember { mutableStateOf(false) }
        TextAction(tr("모델 변경", "Change model")) { open = true }
        ModelDropdown(vm, open, model, { open = false }, keyOnly = true, onSelect)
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

@Composable
fun ParallelTitle(work: Parallel, modifier: Modifier) =
    Text(tr("병렬 작업 · 조각 ${work.pieces.size}개", "Parallel work · ${work.pieces.size} parts"), modifier, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Palette.Text)

/** 조각마다의 상태와 원본 결과, 실패했을 때 할 수 있는 일, 쓴 호출과 시간 */
@Composable
fun ParallelCard(vm: ChatViewModel, message: ChatMessage, work: Parallel, streaming: Boolean, isLast: Boolean) {
    val failed = work.pieces.count { !it.ok }
    Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        work.pieces.forEachIndexed { i, piece -> PieceRow(vm, i, piece) }
    }
    val inset = Modifier.padding(horizontal = 16.dp)
    if (streaming) {
        val state = if (work.report != null) tr("원본과 다른 곳을 고치는 중", "Correcting what differs from the originals")
        else if (work.pieces.all { it.done }) tr("합치는 중", "Merging") else tr(
            "조각 ${work.pieces.count { it.done }}/${work.pieces.size} 끝남",
            "${work.pieces.count { it.done }} of ${work.pieces.size} parts finished",
        )
        return Meta(state, inset, strong = true)
    }
    work.merge?.error?.let {
        if (it == ChatMessage.STOPPED) Hint(tr("합치기를 중단해 결과를 이어 붙였습니다.", "Merging was stopped, so the results are joined as they are."), inset)
        else ErrorText(tr("합치지 못해 결과를 그대로 이어 붙였습니다. $it", "Merging failed, so the results are joined as they are. $it"), inset)
    }
    if (work.merged) {
        work.report?.let { MergeReportText(it, inset) }
    }
    if (isLast && !vm.busy) {
        val good = work.pieces.size - failed
        // 합치지 못한 모델에 다시 맡기지 않아도 되게 여기서 바꿀 수 있다.
        var merger by remember(message.id, work.merger) { mutableStateOf(work.merger) }
        if (!work.merged && good >= 2) Column(inset) {
            Meta(tr("합칠 모델", "Model to merge with"))
            PieceModel(vm, merger) { merger = it }
        }
        Column(Modifier.padding(horizontal = 12.dp)) {
            Choices {
                if (failed > 0) SoftButton({ vm.retryParallel(message) }) { Text(tr("실패한 조각 ${failed}개 다시 실행", "Run $failed failed part(s) again")) }
                if (!work.merged && good >= 2) SoftButton({ vm.mergeParallel(message, merger) }) { Text(
                    if (failed > 0) tr("있는 결과로 합치기 (호출 1~2개)", "Merge what is there (1–2 calls)") else tr("합치기 (호출 1~2개)", "Merge (1–2 calls)"),
                ) }
            }
        }
    }
    Meta(summary(work), inset, maxLines = 4)
}

/** 합친 글을 원본과 대조한 결과. 이상이 없어도 무엇까지 확인했는지 적는다. */
@Composable
private fun MergeReportText(report: MergeReport, modifier: Modifier) {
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
    if (report == MergeReport()) Hint(tr(
        "숫자, 주소, 명령, 코드를 원본과 대조해 이상이 없습니다. 문장의 뜻은 확인하지 못합니다.",
        "Numbers, addresses, commands, and code match the originals. The meaning of sentences is not checked.",
    ), modifier)
}

private fun listed(items: List<String>) = items.take(8).joinToString() + if (items.size > 8) tr(" 외 ${items.size - 8}개", " and ${items.size - 8} more") else ""

private fun summary(work: Parallel): String {
    val pieceTime = work.pieces.sumOf { it.seconds }
    return tr(
        "요청 ${work.requests}번 · 동시 ${work.limit}개까지 · 걸린 시간 ${time(work.seconds)} (조각 시간의 합 ${time(pieceTime)}) · ${formatUsd(work.cost)}",
        "${work.requests} requests · up to ${work.limit} at a time · took ${time(work.seconds)} (parts add up to ${time(pieceTime)}) · ${formatUsd(work.cost)}",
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
        piece.done && stopped -> tr("중단됨", "Stopped")
        piece.done -> tr("실패", "Failed")
        piece.started -> tr("실행 중 · ${piece.answer.content.length}자", "Running · ${piece.answer.content.length} chars")
        else -> tr("차례 기다림", "Waiting")
    }
    Column(Modifier.fillMaxWidth().card(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(
            Modifier.fillMaxWidth().clickable { open = !open }.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("[${index + 1}] ${piece.title}", fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, color = Palette.Text)
            val used = if (!piece.started) "" else if (piece.turns.isNotEmpty()) " · " + tr("명령 ${piece.commands}개 · ${time(piece.seconds)}", "${piece.commands} command(s) · ${time(piece.seconds)}")
            else " · " + tr("${time(piece.seconds)} / 제한 ${minutes(Parallel.TIME_LIMIT)}", "${time(piece.seconds)} of ${minutes(Parallel.TIME_LIMIT)}")
            Meta("$state$used · ${piece.model.substringAfter('/')} · ${if (open) tr("접기", "hide") else tr("펼치기", "show")}", maxLines = 2, strong = piece.ok)
            if (piece.done && error != null && !stopped) ErrorText(error)
        }
        if (open) {
            val inset = Modifier.padding(horizontal = 14.dp)
            Hint(piece.task, inset)
            if (vm.sshCovered && piece.showsSsh) return@Column Box(inset.padding(bottom = 10.dp)) { LockedBlock(vm) }
            Turns(vm, piece.turns)
            AnswerText(vm, remember(piece.answer.content) { parseSegments(piece.answer.content) }, inset, request = null)
            Meta(telemetry(piece.answer).orEmpty(), inset.padding(bottom = 10.dp))
        }
    }
}

/** 처음에 펼쳐 보일 과정의 수. 수백 개를 한꺼번에 그리면 화면이 멈춘다. */
private const val SHOWN_TURNS = 10

/** 조각이 요청한 명령과 실행 결과. 여기서는 다시 실행할 수 없다. */
@Composable
private fun Turns(vm: ChatViewModel, turns: List<ChatMessage>) {
    var shown by remember { mutableIntStateOf(SHOWN_TURNS) }
    val hidden = (turns.size - shown).coerceAtLeast(0)
    if (hidden > 0) TextAction(tr("이전 과정 ${hidden}개 더 보기", "Show $hidden earlier step(s)")) { shown += SHOWN_TURNS }
    turns.drop(hidden).forEach { turn ->
        key(turn.id) {
            when {
                turn.role == Role.ASSISTANT -> AnswerText(vm, remember(turn.content) { parseSegments(turn.content) }, Modifier.padding(horizontal = 14.dp), request = null)
                turn.content.startsWith(Ssh.PREFIX) -> SshResult(vm, turn, isLast = false)
                else -> Notice(turn)
            }
        }
    }
}
