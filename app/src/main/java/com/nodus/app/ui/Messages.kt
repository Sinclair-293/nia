package com.nodus.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.KeyboardDoubleArrowUp
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nodus.app.ChatViewModel
import com.nodus.app.data.Attachment
import com.nodus.app.data.ChatMessage
import com.nodus.app.logic.SSH_BLOCK
import com.nodus.app.logic.Segment
import com.nodus.app.logic.formatSize
import com.nodus.app.logic.formatUsd
import com.nodus.app.logic.hiddenCount
import com.nodus.app.logic.parseSegments
import com.nodus.app.logic.revealHidden
import com.nodus.app.logic.showsSsh
import com.nodus.app.logic.telemetry
import com.nodus.app.tr

@Composable
fun UserBubble(vm: ChatViewModel, message: ChatMessage, onBranch: (() -> Unit)?) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
            Surface(
                Modifier.widthIn(max = minOf(this@BoxWithConstraints.maxWidth * 0.9f, 640.dp)),
                color = Palette.Accent,
                contentColor = Palette.OnAccent,
                shape = RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp, bottomStart = 14.dp, bottomEnd = 4.dp),
            ) {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                    message.attachments.filter { it.isImage }.forEach {
                        Thumbnail(vm, it, Modifier.padding(bottom = 6.dp).heightIn(max = 220.dp).clip(ControlShape))
                    }
                    message.attachments.forEach { Text("${it.name} · ${formatSize(it.size)}", Modifier.padding(bottom = 4.dp), fontFamily = JetBrainsMono, fontSize = 11.sp) }
                    var showOriginal by remember { mutableStateOf(false) }
                    if (message.original.isNotEmpty()) {
                        Text(
                            if (showOriginal) tr("원문 · 압축본 보기", "Original · show compressed") else tr("압축본 · 원문 보기", "Compressed · show original"),
                            Modifier.clickable { showOriginal = !showOriginal }.padding(vertical = 4.dp),
                            fontSize = 11.sp,
                        )
                    }
                    val shown = if (showOriginal) message.original else message.content
                    if (shown.isNotEmpty()) {
                        SelectionContainer { Text(shown, fontSize = 14.sp, lineHeight = 21.sp) }
                    }
                }
            }
            Box(
                Modifier.size(LocalLayout.current.touch + 8.dp, 32.dp)
                    .clickable(enabled = onBranch != null, onClickLabel = tr("수정/분기", "Edit/branch")) { onBranch?.invoke() },
                Alignment.CenterEnd,
            ) {
                Icon(
                    Icons.AutoMirrored.Rounded.CallSplit,
                    tr("수정/분기", "Edit/branch"),
                    Modifier.padding(end = 4.dp).size(16.dp),
                    tint = if (onBranch != null) Palette.Faint else Palette.Disabled,
                )
            }
        }
    }
}

/** 앱이 만든 시스템 메시지. 주소와 바이트 열이 맞춰 보이도록 고정폭으로 쓴다. */
@Composable
fun Notice(message: ChatMessage) {
    val shown = remember(message.content) { markProblems(message.content, lastLineOnly = false) }
    SelectionContainer {
        Text(
            shown,
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            fontFamily = JetBrainsMono,
            fontSize = 12.sp,
            lineHeight = 18.sp,
            color = Palette.Muted,
        )
    }
}

@Composable
fun AssistantMessage(vm: ChatViewModel, message: ChatMessage, streaming: Boolean, isLast: Boolean) {
    val segments = remember(message.content) { parseSegments(message.content) }
    Surface(Modifier.fillMaxWidth(), color = Palette.Background, contentColor = Palette.Text) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val inset = Modifier.padding(horizontal = 16.dp)
            val work = message.parallel
            if (work == null) ModelName(message.model, inset, 12.sp) else ParallelTitle(work, inset)
            if (message.reasoning.isNotEmpty()) Reasoning(message.reasoning)
            // 조각을 다시 실행하는 동안에는 지난번에 이어 붙인 글을 보이지 않는다.
            if (work == null || !streaming || work.merge != null) {
                // 합친 글에서는 명령을 실행할 수 없다. 여러 조각의 명령이 허락 없이 섞이지 않게 한다.
                val request: (@Composable (Segment.Code) -> Unit)? = if (work != null) null else ({ SshRequest(vm, it, ready = it.closed && !streaming) })
                // 실패한 조각의 글에는 실행하지 못한 명령이 그대로 들어 있을 수 있다.
                if (work != null && vm.sshCovered && SSH_BLOCK in message.content) Box(inset) { LockedBlock(vm) }
                else AnswerText(vm, segments, inset, request)
            }
            if (work != null) ParallelCard(vm, message, work, streaming, isLast)
            if (message.citations.isNotEmpty()) {
                Box(inset) {
                    MarkdownText(
                        tr("**출처**\n", "**Sources**\n") + message.citations.joinToString("\n") {
                            "- [${it.title.replace(Regex("[\\[\\]\n]"), " ")}](${it.url.replace(")", "%29")})"
                        },
                    )
                }
            }
            message.error?.let {
                // 직접 멈춘 것은 문제가 아니므로 빨간색으로 알리지 않는다.
                if (it == ChatMessage.STOPPED) Text(tr(it, "Stopped"), inset, color = Palette.Faint, fontSize = 13.sp) else ErrorText(it, inset)
            }
            if (streaming) {
                LinearProgressIndicator(Modifier.fillMaxWidth().height(1.dp), trackColor = Palette.Border)
            } else {
                if (work == null) telemetry(message)?.let { Meta(it, inset) }
                AnswerActions(vm, message, isLast && !vm.busy)
            }
        }
    }
}

/**
 * 글과 코드
 * @param request SSH 실행 요청을 그리는 방법. null이면 실행 버튼 없이 다른 코드처럼 보여 준다.
 */
@Composable
fun AnswerText(vm: ChatViewModel, segments: List<Segment>, inset: Modifier, request: (@Composable (Segment.Code) -> Unit)?) = segments.forEach { segment ->
    when (segment) {
        is Segment.Text -> SelectionContainer(inset) { MarkdownText(segment.text) }
        is Segment.Code -> if (request != null && segment.language == SSH_BLOCK && (vm.settings.sshEnabled || vm.sshCovered)) request(segment) else CodeCard(segment, vm::openArtifact)
    }
}

/** @param editable 마지막 답변이고 쉬는 중이라 다시 답하게 할 수 있는지 */
@Composable
private fun AnswerActions(vm: ChatViewModel, message: ChatMessage, editable: Boolean) {
    val copy = rememberCopy()
    val share = rememberShare()
    val written = message.content.isNotBlank()
    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (written) {
            SmallIcon(Icons.Rounded.ContentCopy, tr("답변 복사", "Copy answer")) { vm.revealSsh(message.showsSsh) { copy(message.content) } }
            SmallIcon(Icons.Rounded.Share, tr("답변 공유", "Share answer")) { vm.revealSsh(message.showsSsh) { share(message.content) } }
        }
        if (editable) {
            SmallIcon(Icons.Rounded.Refresh, tr("다시 생성", "Regenerate"), onClick = vm::regenerate)
            EscalateButton(vm)
        }
        Spacer(Modifier.weight(1f))
        val pages = message.versions.size + 1
        if (pages > 1) {
            val at = message.versionIndex
            SmallIcon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, tr(
                "이전 답변",
                "Previous answer",
            ), enabled = at > 0 && !vm.busy) { vm.showVersion(message, at - 1) }
            Meta("${at + 1}/$pages", strong = true)
            SmallIcon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, tr("다음 답변", "Next answer"), enabled = at < pages - 1 && !vm.busy) {
                vm.showVersion(message, at + 1)
            }
        }
    }
    if (editable && written && message.error != null && message.parallel == null) {
        Box(Modifier.padding(horizontal = 6.dp)) { TextAction(tr("이어서 생성", "Continue"), onClick = vm::continueAnswer) }
    }
}

/** 상위 모델에 검토를 맡기거나, 이번 한 번만 쓸 모델을 고른다. */
@Composable
private fun EscalateButton(vm: ChatViewModel) {
    var open by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf(false) }
    Box {
        SmallIcon(Icons.Rounded.KeyboardDoubleArrowUp, tr("에스컬레이션", "Escalate")) { open = true }
        Menu(open, { open = false }) {
            val target = vm.settings.escalationModel
            if (target.isNotBlank()) {
                val problem = vm.escalationProblem(target)
                DropdownMenuItem(
                    {
                        Column(Modifier.padding(vertical = 8.dp)) {
                            Text(tr("에스컬레이션", "Escalate"), fontSize = 14.sp)
                            Meta(target.substringAfter('/'))
                            if (problem != null) {
                                ErrorText(problem)
                            } else {
                                val effort = vm.escalationEffort(target)?.let { tr("추론 $it", "reasoning $it") }
                                val cost = vm.escalationCost(target)?.let { tr("입력 약 ${formatUsd(it)}", "input about ${formatUsd(it)}") }
                                val pdf = tr("PDF 제외", "excl. PDF").takeIf { cost != null && vm.current.attachments.any { it.isPdf } }
                                listOfNotNull(effort, cost, pdf).takeIf { it.isNotEmpty() }?.let { Meta(it.joinToString(" · ")) }
                            }
                        }
                    },
                    {
                        open = false
                        vm.escalate(target)
                    },
                    enabled = problem == null,
                )
            }
            DropdownMenuItem(
                { Text(tr("모델 직접 선택", "Choose a model"), fontSize = 14.sp) },
                {
                    open = false
                    choosing = true
                },
                Modifier.height(48.dp),
            )
        }
        ModelDropdown(vm, choosing, "", { choosing = false }, onSelect = vm::escalate)
    }
}

@Composable
private fun Reasoning(text: String) {
    var open by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp).card().clickable { open = !open }.padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Meta(tr("추론 과정 · ${text.length}자 · ${if (open) "접기" else "펼치기"}", "Reasoning · ${text.length} chars · ${if (open) "hide" else "show"}"))
        if (open) Text(text, fontSize = 13.sp, lineHeight = 20.sp, color = Palette.Muted)
    }
}

private const val CARD_LINES = 40

@Composable
private fun CodeCard(code: Segment.Code, onOpen: (Segment.Code) -> Unit) {
    val copy = rememberCopy()
    val (preview, total) = remember(code) {
        val lines = code.code.split("\n")
        // 받는 중에는 마지막 줄들을, 다 받은 뒤에는 앞부분을 보여준다.
        val shown = if (code.closed) lines.take(CARD_LINES) else lines.takeLast(CARD_LINES)
        highlight(expandTabs(revealHidden(shown.joinToString("\n")), code.language), code.language) to lines.size
    }
    val hidden = remember(code) { hiddenCount(code.code) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp).card()) {
        CardHeader(code.language.ifEmpty { "code" }, if (total > CARD_LINES) tr(
            "${total}줄 중 ${CARD_LINES}줄",
            "$CARD_LINES of $total lines",
        ) else "") {
            TextAction(tr("복사", "Copy")) { copy(code.code) }
            TextAction(tr("Artifacts 열기", "Open in Artifacts"), enabled = code.closed) { onOpen(code) }
        }
        if (hidden > 0) HiddenWarning(hidden, Modifier.padding(start = 14.dp, end = 14.dp, bottom = 8.dp))
        Text(
            preview,
            Modifier.horizontalScroll(rememberScrollState()).padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
            fontFamily = JetBrainsMono,
            fontSize = LocalLayout.current.codeSize,
            lineHeight = LocalLayout.current.codeLine,
            softWrap = false,
        )
    }
}

/** 보이지 않는 문자가 섞인 코드에 붙이는 경고 */
@Composable
fun HiddenWarning(count: Int, modifier: Modifier = Modifier) =
    ErrorText(tr(
        "보이지 않는 문자 ${count}개가 섞여 있습니다. 눈에 보이는 것과 다르게 동작할 수 있으니 실행하거나 복사하기 전에 확인하세요.",
        "Hidden characters found: $count. This code may not do what it appears to do, so check it before you run or copy it.",
    ), modifier)

/** /nc나 SSH의 결과. 열이 맞도록 줄을 바꾸지 않고 가로로 스크롤한다. */
@Composable
fun TerminalBox(text: String, title: String = "TCP", copied: String = text, footer: @Composable () -> Unit = {}) {
    val copy = rememberCopy()
    val shown = remember(text) { markProblems(text, lastLineOnly = true) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp).card()) {
        CardHeader(title) { TextAction(tr("복사", "Copy")) { copy(copied) } }
        SelectionContainer {
            Text(
                shown,
                Modifier.horizontalScroll(rememberScrollState()).padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                fontFamily = JetBrainsMono,
                fontSize = LocalLayout.current.codeSize,
                lineHeight = LocalLayout.current.codeLine,
                softWrap = false,
            )
        }
        footer()
    }
}

/** 이름은 왼쪽에, 동작은 오른쪽에 두는 카드의 머리 */
@Composable
fun CardHeader(title: String, note: String = "", actions: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, fontFamily = JetBrainsMono, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = Palette.Muted, maxLines = 1)
        Meta(note, Modifier.weight(1f).padding(start = 8.dp))
        actions()
    }

/** "오류:"나 "Error:"로 시작하는 줄을 빨간색으로 바꾼다. TCP 결과에서는 서버가 보낸 글이 섞이지 않게 상태를 적은 마지막 줄만 본다. */
private fun markProblems(text: String, lastLineOnly: Boolean): AnnotatedString = buildAnnotatedString {
    val lines = text.split("\n")
    lines.forEachIndexed { index, line ->
        val problem = (line.startsWith("오류:") || line.startsWith("Error:")) && (!lastLineOnly || index == lines.lastIndex)
        if (problem) withStyle(SpanStyle(color = Palette.Error, fontWeight = FontWeight.Medium)) { append(line) } else append(line)
        if (index < lines.lastIndex) append("\n")
    }
}

@Composable
fun Thumbnail(vm: ChatViewModel, file: Attachment, modifier: Modifier) {
    val image by produceState<ImageBitmap?>(null, file.id) { value = vm.thumbnail(file)?.asImageBitmap() }
    image?.let { Image(it, file.name, modifier) }
}
