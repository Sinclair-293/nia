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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nodus.app.ChatViewModel
import com.nodus.app.data.ChatMessage
import com.nodus.app.data.Correction
import com.nodus.app.data.Criteria
import com.nodus.app.data.Goal
import com.nodus.app.data.MergeReport
import com.nodus.app.data.Parallel
import com.nodus.app.data.ParallelPreset
import com.nodus.app.data.Piece
import com.nodus.app.data.Role
import com.nodus.app.data.Verdict
import com.nodus.app.data.SshServer
import com.nodus.app.logic.Fixes
import com.nodus.app.logic.Netcat
import com.nodus.app.logic.SearchMode
import com.nodus.app.logic.Ssh
import com.nodus.app.logic.WebSearch
import com.nodus.app.logic.contextLabel
import com.nodus.app.logic.find
import com.nodus.app.logic.formatUsd
import com.nodus.app.logic.isEndpointModel
import com.nodus.app.logic.isFree
import com.nodus.app.logic.parseSegments
import com.nodus.app.logic.searchMode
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
        // 자원 사용을 한 번에 정하는 프리셋. 아래 값을 직접 고치면 '직접'으로 바뀐다.
        Text(tr("병렬 프리셋", "Parallel preset"), fontSize = 15.sp, fontWeight = FontWeight.Medium)
        Choices {
            ParallelPreset.entries.forEach { p ->
                Choice(s.parallelPresetMode == p, { vm.updateSettings { it.withParallelPreset(p) } }, p.label)
            }
        }
        Hint(when (s.parallelPresetMode) {
            ParallelPreset.ECONOMY -> tr(
                "비용을 아낍니다. Planner를 끄고 한 번에 2개까지, 작업당 100k·조각당 50k 토큰으로 제한합니다.",
                "Keeps costs low. Turns the planner off, runs up to 2 at a time, and caps tokens at 100k per job and 50k per part.",
            )
            ParallelPreset.FULL -> tr(
                "성능을 최대로 합니다. Planner가 결과를 보고 일을 계속 더하고, 시작할 수 있는 조각을 모두 동시에 실행하며, 토큰 제한을 없앱니다. 요금이 크게 늘 수 있습니다.",
                "Maximum performance. The planner keeps adding work from the results, every part that can start runs at once, and token limits are lifted. Costs can rise a lot.",
            )
            ParallelPreset.MANUAL -> tr("아래 값을 직접 정합니다.", "Set the values below yourself.")
        })
        Toggle(tr("결과를 보고 이어서 계획", "Keep planning from the results"), tr(
            "AI Planner가 목표를 세워 일을 나누고, 결과가 나올 때마다 다음 일을 더하거나 뺍니다. 앞의 결과가 필요한 일도 순서를 정해 맡기고, Worker들이 알아낸 것을 서로 나눕니다. 요청이 훨씬 많이 나갑니다.",
            "An AI planner sets goals, splits the work, and adds or drops tasks as results come in. Tasks that need earlier results are run in order, and workers share what they find. This makes many more requests.",
        ), s.parallelPlan) { on -> vm.updateSettings { it.copy(parallelPlan = on, parallelPreset = ParallelPreset.MANUAL.name) } }
        if (s.parallelPlan) {
            Toggle(tr("찾은 것을 다른 AI가 재검증", "Have another AI re-check findings"), tr(
                "명령을 실행하는 조각이 찾은 것을, 끝난 뒤 다른 조각이 직접 명령을 실행해 다시 확인합니다. 모델을 여럿 고르면 찾은 것과 다른 모델에 맡깁니다. 요청이 더 듭니다.",
                "After a part that runs commands finishes, another part checks what it found by running its own commands. If you chose several models, a different one is used. Takes more requests.",
            ), s.parallelRetest) { on -> vm.updateSettings { it.copy(parallelRetest = on) } }
            Toggle(tr("웹 검색과 문서 읽기", "Search the web and read documents"), tr(
                "Worker가 필요할 때 웹을 검색하고, 공식 문서와 PDF 논문을 열어 읽습니다. 요청 하나에 검색 ${WebSearch.MAX_SEARCHES}번, 문서 ${WebSearch.MAX_PAGES}개까지이고 검색 요금과 읽은 만큼의 토큰이 더 듭니다. 채팅의 웹 검색도 함께 켜지고 꺼집니다.",
                "Workers search the web when needed and open official docs and PDF papers to read them. Up to ${WebSearch.MAX_SEARCHES} searches and ${WebSearch.MAX_PAGES} documents per request; searches and the tokens read are billed. This also turns web search in chat on and off.",
            ), s.searchMode != SearchMode.OFF) { on -> vm.updateSettings { it.copy(webSearch = (if (on) SearchMode.AUTO else SearchMode.OFF).name) } }
            val blind = if (s.searchMode == SearchMode.OFF) emptyList() else (0 until s.modelSlots).map(s::pieceModel).distinct().filter { it.isNotEmpty() && !vm.reachesWeb(it) }
            if (blind.isNotEmpty()) Hint(tr("웹을 쓸 수 없는 조각 모델: ${blind.joinToString()}", "Part models that cannot use the web: ${blind.joinToString()}"))
            Toggle(tr("서버 지도 기억", "Remember the server map"), tr(
                "조각들이 알아낸 서비스, 포트, 파일, 발견, 사실을 이 기기에 남겨 다음 작업의 Planner에게 보냅니다. 임시 대화의 것은 남기지 않습니다. 등록한 서버 아래에서 보고 지울 수 있습니다.",
                "Keeps the services, ports, files, findings, and facts from parts on this device and sends them to the planner of the next job. Nothing is kept from temporary chats. View or erase it under your server.",
            ), s.parallelMap) { on -> vm.updateSettings { it.copy(parallelMap = on) } }
        }
        Text(tr("동시에 실행할 조각", "Parts at the same time"), fontSize = 15.sp, fontWeight = FontWeight.Medium)
        Choices {
            if (s.parallelPlan) Choice(s.parallelAll, { vm.updateSettings { it.copy(parallelAll = true, parallelPreset = ParallelPreset.MANUAL.name) } }, tr("제한 없음", "No limit"))
            (1..Parallel.MAX).forEach { n -> Choice(!s.unlimited && s.parallelLimit == n, { vm.updateSettings { it.copy(parallelLimit = n, parallelAll = false, parallelPreset = ParallelPreset.MANUAL.name) } }, "$n") }
        }
        if (s.unlimited) Hint(tr(
            "시작할 수 있는 조각을 모두 동시에 실행합니다(작업 하나에 ${Parallel.MAX_PLANNED}개까지). 잔액이 적으면 그에 맞춰 줄입니다. 무료 모델은 분당 20번까지라 자주 기다리게 됩니다.",
            "Runs every part that can start at the same time (up to ${Parallel.MAX_PLANNED} per job), and fewer if your balance is low. Free models allow 20 calls a minute, so they will often have to wait.",
        ))
        // 수가 정해져 있지 않으면 고른 모델 다음 칸을 하나 더 보여 줘 계속 더할 수 있게 한다.
        val slots = if (s.unlimited) (s.modelSlots + 1).coerceAtMost(Parallel.MAX) else s.modelSlots
        ModelRow(vm, if (slots == 1) tr("조각을 맡을 모델", "Model for the parts") else tr("조각 1 담당 모델", "Model for part 1"), s.pieceModel, keyOnly = true) { id ->
            vm.updateSettings { it.copy(parallelModel = id) }
        }
        Problem(vm, s.pieceModel)
        if (s.parallelModel.isEmpty()) Hint(tr("지금 채팅에 쓰는 모델을 따라갑니다.", "Follows the model used in chat."))
        else TextAction(tr("채팅 모델과 같게", "Same as the chat model")) { vm.updateSettings { it.copy(parallelModel = "") } }
        (1..<slots).forEach { i -> key(i) { ExtraModel(vm, i) } }
        if (s.unlimited) Hint(tr(
            "고른 모델들이 돌아가며 조각을 맡습니다. 실행하기 전에 조각마다 바꿀 수 있습니다.",
            "The models you choose take turns with the parts. You can change each part before it runs.",
        ))
        else if (slots > 1) Hint(tr(
            "조각이 ${slots}개보다 많으면 조각 1의 모델부터 다시 돌아가며 맡깁니다. 실행하기 전에 조각마다 바꿀 수 있습니다.",
            "If there are more than $slots parts, the models are used again starting from part 1. You can change each part before it runs.",
        ))
        ModelRow(vm, if (s.parallelPlan) tr("계획할 모델 (Planner)", "Model that plans (planner)") else tr("나눌 수 있는지 판단할 모델", "Model that decides whether to split"), s.judgeModel, keyOnly = true) { id -> vm.updateSettings { it.copy(parallelJudge = id) } }
        Problem(vm, s.judgeModel)
        if (s.parallelJudge.isEmpty()) Hint(if (slots == 1) tr("조각을 맡을 모델과 같습니다.", "Same as the model for the parts.") else tr("조각 1 담당 모델과 같습니다.", "Same as the model for part 1."))
        else TextAction(if (slots == 1) tr("조각 모델과 같게", "Same as the parts") else tr("조각 1과 같게", "Same as part 1")) { vm.updateSettings { it.copy(parallelJudge = "") } }
        Hint(tr(
            "답을 끝까지 받아야 시작할 수 있어, 추론 강도를 조절할 수 있는 모델이면 채팅 설정보다 약하게 부릅니다.",
            "Nothing starts until this answer is complete, so models with adjustable reasoning are called with less of it than in chat.",
        ))
        if (s.parallelPlan) {
            Toggle(tr("일을 다듬어서 맡기기 (Refiner)", "Refine tasks first (refiner)"), tr(
                "Planner가 정한 새 일을 다른 AI가 구체적인 순서와 성공·실패 기준으로 다듬어 Worker에게 줍니다. 근거가 틀렸거나 겹치는 일은 이유와 함께 Planner에게 돌려보냅니다. 새 일이 생길 때마다 요청이 1번 더 나갑니다.",
                "Another AI turns the planner's new tasks into concrete steps with success and failure criteria before workers get them, and sends back tasks that rest on wrong information or repeat others. Adds 1 request each time new tasks appear.",
            ), s.parallelRefine) { on -> vm.updateSettings { it.copy(parallelRefine = on) } }
            if (s.parallelRefine) {
                ModelRow(vm, tr("다듬을 모델 (Refiner)", "Model that refines (refiner)"), s.refineModel, keyOnly = true) { id -> vm.updateSettings { it.copy(parallelRefiner = id) } }
                Problem(vm, s.refineModel)
                if (s.parallelRefiner.isEmpty()) Hint(tr("계획할 모델과 같습니다. Planner보다 성능이 좋은 모델을 고르면 효과가 큽니다.", "Same as the model that plans. It helps most when it is stronger than the planner."))
                else TextAction(tr("Refiner를 계획할 모델과 같게", "Use the planning model as refiner")) { vm.updateSettings { it.copy(parallelRefiner = "") } }
            }
        }
        if (!s.parallelPlan) Toggle(tr("합치지 않고 이어 붙이기", "Join without merging"), tr(
            "조각이 모두 성공하면 AI로 다시 쓰지 않고 답을 순서대로 이어 붙입니다. 호출이 1~2번 줄어 빠르지만, 조각끼리 겹치거나 어긋난 내용은 걸러지지 않습니다. 끝난 뒤에도 합칠 수 있습니다.",
            "When every part succeeds, their answers are joined in order instead of being rewritten by an AI. This saves 1–2 calls and is faster, but overlaps and conflicts between parts are not caught. You can still merge afterwards.",
        ), s.parallelJoin) { on -> vm.updateSettings { it.copy(parallelJoin = on) } }
        ModelRow(vm, tr("결과를 모아 합칠 모델", "Model that merges the results"), s.mergeModel, keyOnly = true) { id -> vm.updateSettings { it.copy(parallelMerge = id) } }
        Problem(vm, s.mergeModel)
        if (s.parallelMerge.isEmpty()) Hint(if (s.parallelPlan) tr("계획할 모델과 같습니다.", "Same as the model that plans.") else tr("판단하는 모델과 같습니다.", "Same as the model that decides."))
        else TextAction(if (s.parallelPlan) tr("계획할 모델과 같게", "Same as the planning model") else tr("판단 모델과 같게", "Same as the deciding model")) { vm.updateSettings { it.copy(parallelMerge = "") } }
        Hint(tr(
            "합치는 AI에게는 채팅 페르소나 대신 원본과 대조하며 합치는 검수자 역할을 줍니다.",
            "The merging AI gets the role of a reviewer who checks against the originals, instead of your chat persona.",
        ))
        Text(tr("작업 하나에 쓸 토큰", "Tokens for one job"), fontSize = 15.sp, fontWeight = FontWeight.Medium)
        Choices {
            Parallel.TOKEN_LIMITS.forEach { n ->
                Choice(s.parallelTokens == n, { vm.updateSettings { it.copy(parallelTokens = n, parallelPreset = ParallelPreset.MANUAL.name) } }, if (n == 0) tr("제한 없음", "No limit") else contextLabel(n))
            }
        }
        Hint(tr(
            "보낸 것과 받은 것을 합친 수입니다. 한도에 가까워지면 실행 중인 명령은 끝까지 두고, 새 일을 시작하지 않은 채 지금까지의 결과를 정리해 합칩니다. 마무리하면서 조금 넘을 수 있습니다. 이어서 하면 처음부터 다시 셉니다.",
            "Counts both what is sent and what is received. Near the limit, running commands are left to finish, no new work starts, and the results so far are merged. Finishing up can go slightly over. Continuing a job starts a new count.",
        ))
        Text(tr("조각 하나에 쓸 토큰", "Tokens for one part"), fontSize = 15.sp, fontWeight = FontWeight.Medium)
        Choices {
            Parallel.PIECE_LIMITS.forEach { n ->
                Choice(s.parallelPiece == n, { vm.updateSettings { it.copy(parallelPiece = n, parallelPreset = ParallelPreset.MANUAL.name) } }, if (n == 0) tr("제한 없음", "No limit") else contextLabel(n))
            }
        }
        Hint(tr(
            "명령을 실행하는 조각 하나가 토큰을 혼자 다 쓰지 않게 합니다. 가까워지면 명령을 그만두고 지금까지의 결과로 답합니다.",
            "Keeps one part that runs commands from using everything. Near the limit it stops running commands and answers with what it has.",
        ))
        Text(tr("요청 하나에 보낼 과정", "History sent with each request"), fontSize = 15.sp, fontWeight = FontWeight.Medium)
        Choices {
            Parallel.REQUEST_SIZES.forEach { n ->
                Choice(s.parallelRequest == n, { vm.updateSettings { it.copy(parallelRequest = n, parallelPreset = ParallelPreset.MANUAL.name) } }, if (n == 0) tr("모델 한도까지", "Up to the model's limit") else contextLabel(n))
            }
        }
        Hint(tr(
            "명령을 실행하는 조각은 요청마다 앞의 과정을 다시 보냅니다. 이 토큰 수를 넘으면 오래된 출력부터 줄입니다. 작을수록 싸지만 앞의 내용을 잊기 쉽습니다.",
            "Parts that run commands resend their earlier steps with every request. Above this many tokens, the oldest output is shortened first. Smaller is cheaper but forgets more.",
        ))
        BackgroundStatus()
        OtherCompanies(vm, (0..<s.modelSlots).map(s::pieceModel) + s.judgeModel + s.mergeModel + listOfNotNull(s.refineModel.takeIf { s.parallelPlan && s.parallelRefine }))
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

/** 대화가 가는 곳. 직접 연결이면 그 제공사나 등록한 AI 서버, 아니면 OpenRouter를 거친 모델의 회사다. */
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
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                if (draft.question != null) {
                    if (draft.reason.isNotEmpty()) Hint(tr("AI의 판단: ${draft.reason}", "The AI's reason: ${draft.reason}"))
                    if (!draft.planned) Text(tr(
                        "판단이 틀릴 수 있습니다. 한 조각이 다른 조각의 결과를 써야 하면 '순차로 처리'를 고르세요.",
                        "This decision can be wrong. If one part needs another part's result, choose 'As one request'.",
                    ), fontSize = 13.sp, lineHeight = 20.sp)
                }
                if (draft.planned) {
                    Goals(draft.goals, judged = false)
                    if (draft.question != null) RefinerNote(draft.judged, draft.pieces)
                    if (draft.question == null) Text(
                        if (draft.pieces.isEmpty()) tr("지금까지의 결과를 Planner에게 보내 다음 일을 정합니다.", "The results so far are sent to the planner, which decides what to do next.")
                        else tr("끝내지 못한 조각을 다시 실행하고, 그 결과를 보고 이어서 계획합니다.", "Unfinished parts run again, and planning continues from their results."),
                        fontSize = 13.sp, lineHeight = 20.sp,
                    )
                }
                draft.server?.let { ShellWarning(it, if (!draft.planned) draft.pieces.size else if (unlimited) Parallel.MAX_PLANNED else limit, draft.planned) }
                draft.pieces.forEachIndexed { i, piece ->
                    Column(Modifier.fillMaxWidth().card().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("${draft.indexes[i] + 1}. ${piece.title}", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Palette.Text)
                        if (piece.after.isNotEmpty()) Meta(afterText(piece))
                        Hint(piece.task)
                        CriteriaText(piece.criteria)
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
                if (draft.planned) Text(tr(
                    "호출 수는 정해져 있지 않습니다. 결과를 보고 Planner가 조각을 모두 ${Parallel.MAX_PLANNED}개까지 늘릴 수 있습니다. 새 조각은 설정에서 고른 모델이 맡습니다. ${if (unlimited) "시작할 수 있는 조각은 모두 동시에 실행하고" else "동시에 ${limit}개까지"}, 호출마다 최대 ${minutes(Parallel.TIME_LIMIT)}입니다. 요금이나 하루 한도가 걱정되면 지켜보다가 중단하세요.",
                    "The number of calls is not fixed. The planner can add parts from the results, up to ${Parallel.MAX_PLANNED} in all. New parts use the models chosen in Settings. ${if (unlimited) "Every part that can start runs at the same time" else "Up to $limit at a time"}, at most ${minutes(Parallel.TIME_LIMIT)} per call. If cost or a daily limit worries you, watch it and stop it when you want.",
                ), fontSize = 13.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)
                else if (vm.settings.parallelJoin) Text(tr(
                    "호출 ${draft.pieces.size}개${if (draft.server != null) " 이상이" else "가"} 나갑니다. 모두 성공하면 합치지 않고 이어 붙입니다. 동시에 ${limit}개까지, 호출마다 최대 ${minutes(Parallel.TIME_LIMIT)}입니다.",
                    "This makes ${if (draft.server != null) "at least " else ""}${draft.pieces.size} calls. If all succeed, the results are joined without merging. Up to $limit at a time, at most ${minutes(Parallel.TIME_LIMIT)} each.",
                ), fontSize = 13.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)
                else Text(tr(
                    "호출 ${draft.calls - 1}개${if (draft.server != null) " 이상이" else "가"} 나갑니다 (조각 ${draft.pieces.size} + 합치기 1). 합친 글이 원본과 다르면 고치는 호출이 1개 더 나갑니다. 동시에 ${limit}개까지, 호출마다 최대 ${minutes(Parallel.TIME_LIMIT)}입니다.",
                    "This makes ${if (draft.server != null) "at least " else ""}${draft.calls - 1} calls (${draft.pieces.size} for parts + 1 to merge), and 1 more to correct the merged answer if it differs from the originals. Up to $limit at a time, at most ${minutes(Parallel.TIME_LIMIT)} each.",
                ), fontSize = 13.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)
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
private fun ShellWarning(server: SshServer, count: Int, planned: Boolean) = Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
private fun PieceModel(vm: ChatViewModel, model: String, onSelect: (String) -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    ModelName(model, Modifier.weight(1f), 13.sp)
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

@Composable
fun ParallelTitle(work: Parallel, modifier: Modifier) =
    Text(tr("병렬 작업 · 조각 ${work.pieces.size}개", "Parallel work · ${work.pieces.size} parts"), modifier, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Palette.Text)

/** 먼저 끝나야 하는 조각 */
private fun afterText(piece: Piece) = piece.after.joinToString { "${it + 1}" }.let { tr("조각 $it 다음에 시작", "Starts after part $it") }

/** @param judged 이뤘는지까지 보여 줄지 */
@Composable
private fun Goals(goals: List<Goal>, judged: Boolean, modifier: Modifier = Modifier) = Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
    Text(tr("목표", "Goals"), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Palette.Text)
    goals.forEachIndexed { i, goal ->
        Text("${i + 1}. ${goal.text}", fontSize = 13.sp, lineHeight = 20.sp)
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
    if (work.planned) Goals(work.goals, judged = true, Modifier.padding(horizontal = 16.dp))
    Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        work.pieces.forEachIndexed { i, piece -> PieceRow(vm, i, piece) }
    }
    val inset = Modifier.padding(horizontal = 16.dp)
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
        return Column(inset, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            PlannerNote(work)
            RefinerNote(work, work.pieces)
            if (vm.canHint(message)) HintField(vm, message, work)
            Meta(state, strong = true)
            if (vm.reconnecting) Meta(tr("연결이 끊겨 다시 연결하는 중", "Connection lost, reconnecting"))
            tokens(work)?.let { Meta(tr("지금까지 토큰 $it", "$it tokens so far")) }
        }
    }
    Column(inset, verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
        Column(Modifier.padding(horizontal = 12.dp)) {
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
    if (work.hints.size < Parallel.MAX_HINTS) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Field(text, { text = it.take(Parallel.MAX_HINT) }, Modifier.weight(1f), placeholder = { Text(tr("도는 중에 지시 더하기", "Add an instruction")) })
        SoftButton({ if (vm.hintParallel(message, text)) text = "" }, enabled = text.isNotBlank()) { Text(tr("보내기", "Send")) }
    }
}

/** 조각들이 일하는 도중에 서로 알린 사실. 명령의 출력에서 나온 것이라 SSH가 잠기면 가린다. */
@Composable
private fun Facts(vm: ChatViewModel, work: Parallel, modifier: Modifier) {
    var open by remember { mutableStateOf(false) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        TextAction(tr("서로 알린 사실 ${work.facts.size}개 ${if (open) "접기" else "펼치기"}", "${if (open) "Hide" else "Show"} ${work.facts.size} shared fact(s)")) { open = !open }
        if (!open) return@Column
        if (vm.sshCovered) return@Column LockedBlock(vm)
        work.facts.forEach { Text("[${it.piece + 1}] ${it.text}", fontSize = 13.sp, lineHeight = 20.sp) }
    }
}

/** Planner가 결과를 종합하다 바로잡은 것. 고치기 전의 글도 함께 보인다. SSH가 잠기면 가린다. */
@Composable
private fun Corrections(vm: ChatViewModel, work: Parallel, modifier: Modifier) {
    var open by remember { mutableStateOf(false) }
    val fixes = Fixes.latest(work.fixes)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        TextAction(tr("Planner가 바로잡은 정보 ${fixes.size}개 ${if (open) "접기" else "펼치기"}", "${if (open) "Hide" else "Show"} ${fixes.size} correction(s) by the planner")) { open = !open }
        if (!open) return@Column
        if (vm.sshCovered) return@Column LockedBlock(vm)
        fixes.forEach { fix ->
            Text(fix.wrong, fontSize = 13.sp, lineHeight = 20.sp, color = Palette.Muted, textDecoration = if (fix.kind == Correction.Kind.TASK) null else TextDecoration.LineThrough)
            Text(fix.text.ifEmpty { tr("틀린 정보로 보고 뺐습니다.", "Withdrawn as wrong.") }, fontSize = 13.sp, lineHeight = 20.sp)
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
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        TextAction(tr(
            "발견 ${work.findings.size}개 · 재검증됨 $confirmed · 틀림 $refuted ${if (open) "접기" else "펼치기"}",
            "${if (open) "Hide" else "Show"} ${work.findings.size} finding(s) · $confirmed confirmed · $refuted refuted",
        )) { open = !open }
        if (!open) return@Column
        if (vm.sshCovered) return@Column LockedBlock(vm)
        work.findings.forEachIndexed { i, finding ->
            Text("[${finding.piece + 1}] ${finding.text}", fontSize = 13.sp, lineHeight = 20.sp)
            if (finding.quote.isNotEmpty()) Text(finding.quote, fontFamily = JetBrainsMono, fontSize = 11.sp, lineHeight = 16.sp, color = Palette.Muted)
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
private fun RefinerNote(work: Parallel, pieces: List<Piece>) {
    if (work.refines.isEmpty()) return
    val refined = pieces.count { it.asked.isNotEmpty() }
    if (refined > 0) Hint(tr("Refiner: 일 ${refined}개를 다듬음", "Refiner: refined $refined task(s)"))
    work.refines.flatMap { it.content.lines() }.filter { it.isNotBlank() }.forEach { Hint(tr("Planner에게 돌려보냄 · $it", "Sent back to the planner · $it")) }
    val error = work.refines.last().error ?: return
    if (error != ChatMessage.STOPPED) ErrorText(tr("다듬지 못해 Planner가 적은 그대로 맡겼습니다. $error", "Could not refine, so the planner's tasks were used as they are. $error"))
}

/** Refiner가 정한 판정 기준 */
@Composable
private fun CriteriaText(criteria: Criteria, modifier: Modifier = Modifier) {
    if (criteria.isEmpty) return
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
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
private fun tokens(work: Parallel): String? = work.tokens.takeIf { it > 0 }?.let { contextLabel(it.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()) }

private fun summary(work: Parallel): String {
    val pieceTime = work.pieces.sumOf { it.seconds }
    val tokens = tokens(work)
    return tr(
        "요청 ${work.requests}번${if (work.plans.isEmpty()) "" else " (다시 계획 ${work.plans.size}번)"}${if (work.refines.isEmpty()) "" else " (다듬기 ${work.refines.size}번)"} · 동시 ${if (work.limit >= Parallel.MAX_PLANNED) "제한 없음" else "${work.limit}개까지"} · 걸린 시간 ${time(work.seconds)} (조각 시간의 합 ${time(pieceTime)})${if (tokens == null) "" else " · 토큰 $tokens"} · ${formatUsd(work.cost)}",
        "${work.requests} requests${if (work.plans.isEmpty()) "" else " (${work.plans.size} for planning)"}${if (work.refines.isEmpty()) "" else " (${work.refines.size} for refining)"} · ${if (work.limit >= Parallel.MAX_PLANNED) "no limit" else "up to ${work.limit}"} at a time · took ${time(work.seconds)} (parts add up to ${time(pieceTime)})${if (tokens == null) "" else " · $tokens tokens"} · ${formatUsd(work.cost)}",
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
    Column(Modifier.fillMaxWidth().card(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(
            Modifier.fillMaxWidth().clickable { open = !open }.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("[${index + 1}] ${piece.title}", fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, color = Palette.Text)
            val used = if (!piece.started) "" else if (piece.turns.isNotEmpty()) " · " + tr("명령 ${piece.commands}개 · ${time(piece.seconds)}", "${piece.commands} command(s) · ${time(piece.seconds)}")
            else " · " + tr("${time(piece.seconds)} / 제한 ${minutes(Parallel.TIME_LIMIT)}", "${time(piece.seconds)} of ${minutes(Parallel.TIME_LIMIT)}")
            Meta("$state$used · ${piece.answer.model.ifEmpty { piece.model }.substringAfter('/')} · ${if (open) tr("접기", "hide") else tr("펼치기", "show")}", maxLines = 2, strong = piece.ok)
            if (piece.done && error != null && !stopped) ErrorText(error)
        }
        if (open) {
            val inset = Modifier.padding(horizontal = 14.dp)
            if (piece.retest.isEmpty() || !vm.sshCovered) Hint(piece.task, inset)
            CriteriaText(piece.criteria, inset)
            if (piece.from.isNotEmpty()) Meta(tr("알려진 사실에서 시작한 일", "Started from a reported fact"), inset)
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
