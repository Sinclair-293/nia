package com.nodus.app.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.FontWeight
import com.nodus.app.ChatViewModel
import com.nodus.app.data.Parallel
import com.nodus.app.data.ParallelPreset
import com.nodus.app.logic.SearchMode
import com.nodus.app.logic.WebSearch
import com.nodus.app.logic.contextLabel
import com.nodus.app.logic.find
import com.nodus.app.logic.searchMode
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
        PresetChoice(vm)
        PlannerOptions(vm)
        PieceModels(vm)
        RoleModels(vm)
        TokenLimits(vm)
        BackgroundStatus()
        OtherCompanies(vm, (0..<s.modelSlots).map(s::pieceModel) + s.judgeModel + s.mergeModel + listOfNotNull(s.refineModel.takeIf { s.parallelPlan && s.parallelRefine }))
    }
}

/** 자원 사용을 한 번에 정하는 프리셋. 아래의 값을 직접 고치면 '직접'으로 바뀐다. */
@Composable
private fun PresetChoice(vm: ChatViewModel) {
    val s = vm.settings
    Text(tr("병렬 프리셋", "Parallel preset"), fontSize = TextSize.lead, fontWeight = FontWeight.Medium)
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
}

/** Planner가 이끌게 할지와, 그때만 쓰는 기능들 */
@Composable
private fun PlannerOptions(vm: ChatViewModel) {
    val s = vm.settings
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
}

/** 동시에 실행할 조각의 수와, 조각을 맡을 모델들 */
@Composable
private fun PieceModels(vm: ChatViewModel) {
    val s = vm.settings
    Text(tr("동시에 실행할 조각", "Parts at the same time"), fontSize = TextSize.lead, fontWeight = FontWeight.Medium)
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
    ModelProblem(vm, s.pieceModel)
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
}

/** 계획, 다듬기, 합치기를 맡을 모델 */
@Composable
private fun RoleModels(vm: ChatViewModel) {
    val s = vm.settings
    val single = !s.unlimited && s.modelSlots == 1 // 조각을 맡을 모델이 하나뿐인지
    ModelRow(vm, if (s.parallelPlan) tr("계획할 모델 (Planner)", "Model that plans (planner)") else tr("나눌 수 있는지 판단할 모델", "Model that decides whether to split"), s.judgeModel, keyOnly = true) { id -> vm.updateSettings { it.copy(parallelJudge = id) } }
    ModelProblem(vm, s.judgeModel)
    if (s.parallelJudge.isEmpty()) Hint(if (single) tr("조각을 맡을 모델과 같습니다.", "Same as the model for the parts.") else tr("조각 1 담당 모델과 같습니다.", "Same as the model for part 1."))
    else TextAction(if (single) tr("조각 모델과 같게", "Same as the parts") else tr("조각 1과 같게", "Same as part 1")) { vm.updateSettings { it.copy(parallelJudge = "") } }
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
            ModelProblem(vm, s.refineModel)
            if (s.parallelRefiner.isEmpty()) Hint(tr("계획할 모델과 같습니다. Planner보다 성능이 좋은 모델을 고르면 효과가 큽니다.", "Same as the model that plans. It helps most when it is stronger than the planner."))
            else TextAction(tr("Refiner를 계획할 모델과 같게", "Use the planning model as refiner")) { vm.updateSettings { it.copy(parallelRefiner = "") } }
        }
    }
    if (!s.parallelPlan) Toggle(tr("합치지 않고 이어 붙이기", "Join without merging"), tr(
        "조각이 모두 성공하면 AI로 다시 쓰지 않고 답을 순서대로 이어 붙입니다. 호출이 1~2번 줄어 빠르지만, 조각끼리 겹치거나 어긋난 내용은 걸러지지 않습니다. 끝난 뒤에도 합칠 수 있습니다.",
        "When every part succeeds, their answers are joined in order instead of being rewritten by an AI. This saves 1–2 calls and is faster, but overlaps and conflicts between parts are not caught. You can still merge afterwards.",
    ), s.parallelJoin) { on -> vm.updateSettings { it.copy(parallelJoin = on) } }
    ModelRow(vm, tr("결과를 모아 합칠 모델", "Model that merges the results"), s.mergeModel, keyOnly = true) { id -> vm.updateSettings { it.copy(parallelMerge = id) } }
    ModelProblem(vm, s.mergeModel)
    if (s.parallelMerge.isEmpty()) Hint(if (s.parallelPlan) tr("계획할 모델과 같습니다.", "Same as the model that plans.") else tr("판단하는 모델과 같습니다.", "Same as the model that decides."))
    else TextAction(if (s.parallelPlan) tr("계획할 모델과 같게", "Same as the planning model") else tr("판단 모델과 같게", "Same as the deciding model")) { vm.updateSettings { it.copy(parallelMerge = "") } }
    Hint(tr(
        "합치는 AI에게는 채팅 페르소나 대신 원본과 대조하며 합치는 검수자 역할을 줍니다.",
        "The merging AI gets the role of a reviewer who checks against the originals, instead of your chat persona.",
    ))
}

/** 작업, 조각, 요청마다 쓸 토큰의 한도. 0이면 제한하지 않는다. */
@Composable
private fun TokenLimits(vm: ChatViewModel) {
    val s = vm.settings
    Text(tr("작업 하나에 쓸 토큰", "Tokens for one job"), fontSize = TextSize.lead, fontWeight = FontWeight.Medium)
    TokenChoices(Parallel.TOKEN_LIMITS, s.parallelTokens, tr("제한 없음", "No limit")) { n -> vm.updateSettings { it.copy(parallelTokens = n, parallelPreset = ParallelPreset.MANUAL.name) } }
    Hint(tr(
        "보낸 것과 받은 것을 합친 수입니다. 한도에 가까워지면 실행 중인 명령은 끝까지 두고, 새 일을 시작하지 않은 채 지금까지의 결과를 정리해 합칩니다. 마무리하면서 조금 넘을 수 있습니다. 이어서 하면 처음부터 다시 셉니다.",
        "Counts both what is sent and what is received. Near the limit, running commands are left to finish, no new work starts, and the results so far are merged. Finishing up can go slightly over. Continuing a job starts a new count.",
    ))
    Text(tr("조각 하나에 쓸 토큰", "Tokens for one part"), fontSize = TextSize.lead, fontWeight = FontWeight.Medium)
    TokenChoices(Parallel.PIECE_LIMITS, s.parallelPiece, tr("제한 없음", "No limit")) { n -> vm.updateSettings { it.copy(parallelPiece = n, parallelPreset = ParallelPreset.MANUAL.name) } }
    Hint(tr(
        "명령을 실행하는 조각 하나가 토큰을 혼자 다 쓰지 않게 합니다. 가까워지면 명령을 그만두고 지금까지의 결과로 답합니다.",
        "Keeps one part that runs commands from using everything. Near the limit it stops running commands and answers with what it has.",
    ))
    Text(tr("요청 하나에 보낼 과정", "History sent with each request"), fontSize = TextSize.lead, fontWeight = FontWeight.Medium)
    TokenChoices(Parallel.REQUEST_SIZES, s.parallelRequest, tr("모델 한도까지", "Up to the model's limit")) { n -> vm.updateSettings { it.copy(parallelRequest = n, parallelPreset = ParallelPreset.MANUAL.name) } }
    Hint(tr(
        "명령을 실행하는 조각은 요청마다 앞의 과정을 다시 보냅니다. 이 토큰 수를 넘으면 오래된 출력부터 줄입니다. 작을수록 싸지만 앞의 내용을 잊기 쉽습니다.",
        "Parts that run commands resend their earlier steps with every request. Above this many tokens, the oldest output is shortened first. Smaller is cheaper but forgets more.",
    ))
}

@Composable
private fun TokenChoices(sizes: List<Int>, chosen: Int, zero: String, onSelect: (Int) -> Unit) = Choices {
    sizes.forEach { n -> Choice(chosen == n, { onSelect(n) }, if (n == 0) zero else contextLabel(n)) }
}

/** 두 번째 조각부터의 모델. [index]는 0부터 센 조각의 번호다. */
@Composable
private fun ExtraModel(vm: ChatViewModel, index: Int) {
    fun set(id: String) = vm.updateSettings { s ->
        s.copy(parallelMore = List(maxOf(s.parallelMore.size, index)) { if (it == index - 1) id else s.parallelMore.getOrNull(it).orEmpty() })
    }
    val model = vm.settings.pieceModel(index)
    ModelRow(vm, tr("조각 ${index + 1} 담당 모델", "Model for part ${index + 1}"), model, keyOnly = true, ::set)
    ModelProblem(vm, model)
    if (vm.settings.parallelMore.getOrNull(index - 1).isNullOrEmpty()) Hint(tr("조각 1 담당 모델과 같습니다.", "Same as the model for part 1."))
    else TextAction(tr("조각 1과 같게", "Same as part 1")) { set("") }
}

@Composable
internal fun ModelProblem(vm: ChatViewModel, model: String) {
    vm.parallelProblem(model)?.let { ErrorText(it) }
}

/** 대화가 가는 곳. 직접 연결이면 그 제공사나 등록한 AI 서버, 아니면 OpenRouter를 거친 모델의 회사다. */
private fun destination(vm: ChatViewModel, model: String) = vm.directProvider(model)?.label ?: "OpenRouter · ${model.substringBefore('/')}"

/** 채팅에 쓰는 모델과 다른 회사에도 대화 일부가 가면 알린다. */
@Composable
internal fun OtherCompanies(vm: ChatViewModel, models: List<String>) {
    val usual = destination(vm, vm.settings.primaryModel)
    val others = models.map { destination(vm, it) }.distinct() - usual
    if (others.isNotEmpty()) ErrorText(tr(
        "대화의 일부를 채팅 모델과 다른 곳에도 보냅니다: ${others.joinToString()}",
        "Parts of the chat also go to places other than your chat model: ${others.joinToString()}",
    ))
}

internal fun minutesText(seconds: Int) = tr("${seconds / 60}분", "${seconds / 60} min")

internal fun secondsText(seconds: Double) =
    if (seconds < 60) tr(String.format(Locale.US, "%.0f초", seconds), String.format(Locale.US, "%.0f s", seconds))
    else tr("${seconds.toInt() / 60}분 ${seconds.toInt() % 60}초", "${seconds.toInt() / 60} min ${seconds.toInt() % 60} s")
