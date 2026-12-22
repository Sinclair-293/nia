package com.nodus.app.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.KeyboardDoubleArrowUp
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nodus.app.ChatViewModel
import com.nodus.app.data.Attachment
import com.nodus.app.data.ChatMessage
import com.nodus.app.data.Role
import com.nodus.app.logic.Netcat
import com.nodus.app.logic.Segment
import com.nodus.app.logic.formatSize
import com.nodus.app.logic.formatUsd
import com.nodus.app.logic.parseSegments
import com.nodus.app.logic.rate
import com.nodus.app.logic.telemetry

@Composable
fun ChatScreen(vm: ChatViewModel, onMenu: () -> Unit) {
    Scaffold(
        // S24+ 가로에서는 카메라 구멍과 내비게이션 바가 화면 옆쪽에 온다.
        Modifier.background(Palette.Background).windowInsetsPadding(
            WindowInsets.displayCutout.union(WindowInsets.navigationBars).only(WindowInsetsSides.Horizontal),
        ),
        topBar = { TopBar(vm, onMenu) },
        bottomBar = { Composer(vm) },
        contentWindowInsets = WindowInsets(0),
    ) { padding ->
        MessageList(vm, padding)
    }
}

@Composable
private fun MessageList(vm: ChatViewModel, padding: PaddingValues) {
    val session = vm.current
    val messages = session.messages
    if (messages.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(padding).padding(16.dp)) {
            if (vm.settings.apiKey.isBlank()) ApiKeyForm(vm)
            if (session.temporary) {
                Text("임시 대화 · 저장되지 않으며 다른 대화로 이동하면 삭제됩니다.", fontSize = 13.sp, lineHeight = 20.sp, color = Palette.Muted)
            }
        }
        return
    }

    val list = remember(session.id) { LazyListState() }
    var follow by remember(session.id) { mutableStateOf(true) }
    val last = messages.last()

    // 사용자가 직접 스크롤하면 자동 따라가기를 멈추고, 맨 아래로 돌아오면 다시 켠다.
    LaunchedEffect(list) {
        list.interactionSource.interactions.collect { if (it is DragInteraction.Start) follow = false }
    }
    LaunchedEffect(list) {
        snapshotFlow { list.isScrollInProgress }.collect { if (!it && !list.canScrollForward) follow = true }
    }
    LaunchedEffect(session.id, messages.size) {
        if (last.role != Role.NOTICE) follow = true
        list.scrollToItem(messages.size)
    }
    LaunchedEffect(last.content.length, last.reasoning.length, last.error, last.outputTokens) {
        if (follow) list.scrollToItem(messages.size)
    }

    LazyColumn(
        Modifier.fillMaxSize().padding(padding),
        state = list,
        contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(messages, key = { it.id }) { message ->
            val isLast = message.id == last.id
            when (message.role) {
                Role.USER -> UserBubble(vm, message, onBranch = if (vm.busy || vm.preparing) null else ({ vm.branchFrom(message) }))
                Role.ASSISTANT -> AssistantMessage(
                    vm = vm,
                    message = message,
                    streaming = isLast && vm.streamingSessionId == session.id,
                    isLast = isLast,
                )
                else -> if (message.content.startsWith(Netcat.PREFIX)) TerminalBox(message.content) else Notice(message)
            }
        }
        // 자동 스크롤이 마지막 메시지의 끝에 닿게 하는 표식
        item(key = "end") { Box(Modifier.size(1.dp)) }
    }
}

@Composable
private fun UserBubble(vm: ChatViewModel, message: ChatMessage, onBranch: (() -> Unit)?) {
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
                            if (showOriginal) "원문 · 압축본 보기" else "압축본 · 원문 보기",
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
                    .clickable(enabled = onBranch != null, onClickLabel = "수정/분기") { onBranch?.invoke() },
                Alignment.CenterEnd,
            ) {
                Icon(
                    Icons.AutoMirrored.Rounded.CallSplit,
                    "수정/분기",
                    Modifier.padding(end = 4.dp).size(16.dp),
                    tint = if (onBranch != null) Palette.Faint else Palette.Disabled,
                )
            }
        }
    }
}

@Composable
private fun Thumbnail(vm: ChatViewModel, file: Attachment, modifier: Modifier) {
    val image by produceState<ImageBitmap?>(null, file.id) { value = vm.thumbnail(file)?.asImageBitmap() }
    image?.let { Image(it, file.name, modifier) }
}

/** /nc의 결과. 열이 맞도록 줄을 바꾸지 않고 가로로 스크롤한다. */
@Composable
private fun TerminalBox(text: String) {
    val copy = rememberCopy()
    val shown = remember(text) { markProblems(text, lastLineOnly = true) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp).card()) {
        CardHeader("TCP") { TextAction("복사") { copy(text) } }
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
    }
}

/** 이름은 왼쪽에, 동작은 오른쪽에 두는 카드의 머리 */
@Composable
private fun CardHeader(title: String, note: String = "", actions: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, fontFamily = JetBrainsMono, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = Palette.Muted, maxLines = 1)
        Meta(note, Modifier.weight(1f).padding(start = 8.dp))
        actions()
    }

/** "오류:"로 시작하는 줄을 빨간색으로 바꾼다. TCP 결과에서는 서버가 보낸 글이 섞이지 않게 상태를 적은 마지막 줄만 본다. */
private fun markProblems(text: String, lastLineOnly: Boolean): AnnotatedString = buildAnnotatedString {
    val lines = text.split("\n")
    lines.forEachIndexed { index, line ->
        val problem = line.startsWith("오류:") && (!lastLineOnly || index == lines.lastIndex)
        if (problem) withStyle(SpanStyle(color = Palette.Error, fontWeight = FontWeight.Medium)) { append(line) } else append(line)
        if (index < lines.lastIndex) append("\n")
    }
}

/** 앱이 만든 시스템 메시지. 주소와 바이트 열이 맞춰 보이도록 고정폭으로 쓴다. */
@Composable
private fun Notice(message: ChatMessage) {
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
private fun AssistantMessage(vm: ChatViewModel, message: ChatMessage, streaming: Boolean, isLast: Boolean) {
    val segments = remember(message.content) { parseSegments(message.content) }
    Surface(Modifier.fillMaxWidth(), color = Palette.Background, contentColor = Palette.Text) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val inset = Modifier.padding(horizontal = 16.dp)
            ModelName(message.model, inset, 12.sp)
            if (message.reasoning.isNotEmpty()) Reasoning(message.reasoning)
            segments.forEach { segment ->
                when (segment) {
                    is Segment.Text -> SelectionContainer(inset) { MarkdownText(segment.text) }
                    is Segment.Code -> CodeCard(segment, vm::openArtifact)
                }
            }
            if (message.citations.isNotEmpty()) {
                Box(inset) {
                    MarkdownText(
                        "**출처**\n" + message.citations.joinToString("\n") {
                            "- [${it.title.replace(Regex("[\\[\\]\n]"), " ")}](${it.url.replace(")", "%29")})"
                        },
                    )
                }
            }
            message.error?.let {
                // 직접 멈춘 것은 문제가 아니므로 빨간색으로 알리지 않는다.
                if (it == ChatMessage.STOPPED) Text(it, inset, color = Palette.Faint, fontSize = 13.sp) else ErrorText(it, inset)
            }
            if (streaming) {
                LinearProgressIndicator(Modifier.fillMaxWidth().height(1.dp), trackColor = Palette.Border)
            } else {
                telemetry(message)?.let { Meta(it, inset) }
                AnswerActions(vm, message, isLast && !vm.busy)
            }
        }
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
            SmallIcon(Icons.Rounded.ContentCopy, "답변 복사") { copy(message.content) }
            SmallIcon(Icons.Rounded.Share, "답변 공유") { share(message.content) }
            val speaking = vm.speakingId == message.id
            SmallIcon(
                if (speaking) Icons.Rounded.Stop else Icons.AutoMirrored.Rounded.VolumeUp,
                if (speaking) "읽기 중지" else "소리 내어 읽기",
                if (speaking) Palette.Highlight else Palette.Muted,
            ) { vm.toggleSpeaking(message) }
        }
        if (editable) {
            SmallIcon(Icons.Rounded.Refresh, "다시 생성", onClick = vm::regenerate)
            EscalateButton(vm)
        }
        Spacer(Modifier.weight(1f))
        val pages = message.versions.size + 1
        if (pages > 1) {
            val at = message.versionIndex
            SmallIcon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "이전 답변", enabled = at > 0 && !vm.busy) { vm.showVersion(message, at - 1) }
            Meta("${at + 1}/$pages", strong = true)
            SmallIcon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "다음 답변", enabled = at < pages - 1 && !vm.busy) {
                vm.showVersion(message, at + 1)
            }
        }
    }
    if (editable && written && message.error != null) {
        Box(Modifier.padding(horizontal = 6.dp)) { TextAction("이어서 생성", onClick = vm::continueAnswer) }
    }
}

/** 상위 모델에 검토를 맡기거나, 이번 한 번만 쓸 모델을 고른다. */
@Composable
private fun EscalateButton(vm: ChatViewModel) {
    var open by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf(false) }
    Box {
        SmallIcon(Icons.Rounded.KeyboardDoubleArrowUp, "다른 모델로 검토") { open = true }
        Menu(open, { open = false }) {
            val target = vm.settings.escalationModel
            if (target.isNotBlank()) {
                DropdownMenuItem(
                    {
                        Column(Modifier.padding(vertical = 8.dp)) {
                            Text("상위 모델로 검토", fontSize = 14.sp)
                            Meta(target.substringAfter('/') + vm.escalationCost(target)?.let { " · 입력 약 ${formatUsd(it)}" }.orEmpty())
                        }
                    },
                    {
                        open = false
                        vm.escalate(target)
                    },
                )
            }
            DropdownMenuItem(
                { Text("모델 직접 선택", fontSize = 14.sp) },
                {
                    open = false
                    choosing = true
                },
                Modifier.height(48.dp),
            )
        }
        ModelDropdown(vm, choosing, "", { choosing = false }, vm::escalate)
    }
}

@Composable
fun SmallIcon(
    icon: ImageVector,
    description: String,
    tint: Color = Palette.Muted,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val layout = LocalLayout.current
    IconButton(onClick, Modifier.size(layout.touch), enabled = enabled) {
        Icon(icon, description, Modifier.size(layout.icon), tint = if (enabled) tint else Palette.Disabled)
    }
}

@Composable
private fun Reasoning(text: String) {
    var open by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp).card().clickable { open = !open }.padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Meta("추론 과정 · ${text.length}자 · ${if (open) "접기" else "펼치기"}")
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
        highlight(expandTabs(shown.joinToString("\n"), code.language), code.language) to lines.size
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp).card()) {
        CardHeader(code.language.ifEmpty { "code" }, if (total > CARD_LINES) "${total}줄 중 ${CARD_LINES}줄" else "") {
            TextAction("복사") { copy(code.code) }
            TextAction("Artifacts 열기", enabled = code.closed) { onOpen(code) }
        }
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

@Composable
fun TextAction(text: String, enabled: Boolean = true, color: Color = Palette.Highlight, onClick: () -> Unit) = Text(
    text,
    Modifier.clip(ControlShape).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 10.dp, vertical = 11.dp),
    fontWeight = FontWeight.Medium,
    fontSize = LocalLayout.current.actionSize,
    lineHeight = LocalLayout.current.actionSize * 1.2f,
    maxLines = 1,
    color = if (enabled) color else Palette.Disabled,
)

/** 다음 요청의 입력 토큰과 입력 비용. 답변 비용은 길이를 미리 알 수 없어 넣지 않는다. */
@Composable
private fun Estimate(vm: ChatViewModel, modifier: Modifier) {
    val tokens = vm.requestTokens
    val price = vm.primaryInfo?.rate(tokens)?.let { " · ${formatUsd(it.first * tokens)}" }.orEmpty()
    val missing = listOfNotNull("PDF".takeIf { vm.hasPdf }, "검색".takeIf { vm.settings.webSearch })
    Meta(
        when {
            vm.compressing -> "압축 중"
            vm.ncSessionId != null -> "TCP 연결 중"
            vm.busy -> "답변 수신 중"
            else -> "${vm.input.length}자 · 입력 약 ${tokens}토큰$price" + if (missing.isEmpty()) "" else " (${missing.joinToString()} 제외)"
        },
        modifier,
    )
}

/** 카메라 앱에 파일 하나의 쓰기 권한을 직접 준다. 시스템이 대신 주던 동작은 앞으로 없어질 예정이다. */
private object CapturePhoto : ActivityResultContracts.TakePicture() {
    override fun createIntent(context: Context, input: Uri): Intent = super.createIntent(context, input).apply {
        clipData = ClipData.newRawUri("", input)
        addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}

/** 사진 속 글자를 기기 안에서 읽어 입력창에 넣는다. 카메라 앱에 맡기므로 카메라 권한이 필요 없다. */
@Composable
private fun ScanButton(vm: ChatViewModel) {
    val fail = LocalFail.current
    var open by remember { mutableStateOf(false) }
    val camera = rememberLauncherForActivityResult(CapturePhoto) { taken ->
        if (taken) vm.scanText(vm.cameraTarget(), captured = true) else vm.cancelPhoto()
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) {
        if (it != null) vm.scanText(it, captured = false)
    }
    fun start(launch: () -> Unit) {
        open = false
        try {
            launch()
        } catch (_: ActivityNotFoundException) {
            fail("실행할 수 있는 앱이 없습니다.")
        }
    }
    Box {
        SmallIcon(Icons.Rounded.DocumentScanner, "OCR 스캔", enabled = !vm.preparing && !vm.compressing) { open = true }
        Menu(open, { open = false }) {
            DropdownMenuItem({ Text("카메라로 촬영", fontSize = 14.sp) }, { start { camera.launch(vm.cameraTarget()) } }, Modifier.height(48.dp))
            DropdownMenuItem(
                { Text("갤러리에서 선택", fontSize = 14.sp) },
                { start { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) } },
                Modifier.height(48.dp),
            )
        }
    }
}

/** 휴대전화의 음성 인식 앱에 맡기므로 마이크 권한이 필요 없다. 음성이 처리되는 곳은 그 앱의 설정을 따른다. */
@Composable
private fun VoiceButton(vm: ChatViewModel) {
    val fail = LocalFail.current
    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val heard = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
        if (heard.isNotBlank()) vm.input = if (vm.input.isBlank()) heard else vm.input.trimEnd() + " " + heard
    }
    SmallIcon(Icons.Rounded.Mic, "음성 입력", enabled = !vm.preparing && !vm.compressing) {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        try {
            voice.launch(intent)
        } catch (_: ActivityNotFoundException) {
            fail("음성 인식 앱이 없습니다. Google 앱을 설치하거나 키보드의 마이크를 사용하세요.")
        }
    }
}

@Composable
private fun Composer(vm: ChatViewModel) {
    val streaming = vm.busy
    // 여러 형식(.c, .py 등)의 MIME 타입이 기기마다 달라 모두 열어 두고 내용으로 판별한다.
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) {
        vm.attach(it)
    }
    Column(
        Modifier.background(Palette.Background)
            .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars)),
    ) {
        if (vm.pending.isNotEmpty() || vm.preparing) {
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(start = 12.dp, top = 8.dp, end = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                vm.pending.forEach { file ->
                    Surface(color = Palette.Raised, shape = ControlShape) {
                        Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (file.isImage) Thumbnail(vm, file, Modifier.padding(end = 8.dp).size(28.dp).clip(RoundedCornerShape(4.dp)))
                            Text(file.name, fontSize = 13.sp, maxLines = 1)
                            Meta(formatSize(file.size), Modifier.padding(start = 8.dp))
                            SmallIcon(Icons.Rounded.Close, "${file.name} 첨부 삭제") { vm.detach(file) }
                        }
                    }
                }
                if (vm.attaching) Text("파일 읽는 중", fontSize = 12.sp, color = Palette.Muted)
                if (vm.scanning) Text("사진에서 글자 읽는 중", fontSize = 12.sp, color = Palette.Muted)
            }
        }
        if (vm.pending.any { it.isImage } && vm.primaryInfo?.vision == false) {
            ErrorText("현재 모델은 이미지를 읽지 못합니다. 다른 모델을 선택하세요.", Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp))
        }
        if (LocalLayout.current == Layout.PHONE) Estimate(vm, Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp))
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            CompactTextField(
                vm.input,
                { vm.input = it },
                "enter",
                readOnly = vm.compressing || vm.scanning, // 압축 중에 고친 글이 전송 후 사라지지 않게 한다.
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).semantics { contentDescription = "메시지" }.onPreviewKeyEvent {
                    // 태블릿 키보드: Ctrl+Enter로 보낸다.
                    val hit = it.type == KeyEventType.KeyDown && it.isCtrlPressed && it.key == Key.Enter
                    if (hit) vm.send()
                    hit
                },
            )
            if (streaming) {
                MainButton(Icons.Rounded.Stop, "중단", Palette.Danger, onClick = vm::stop)
            } else {
                val ready = !vm.preparing && (vm.input.isNotBlank() || vm.pending.isNotEmpty())
                MainButton(Icons.AutoMirrored.Rounded.Send, "전송", Palette.Accent, ready, vm::send)
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            SmallIcon(Icons.Rounded.AttachFile, "파일 첨부", enabled = !vm.preparing) { picker.launch("*/*") }
            ScanButton(vm)
            VoiceButton(vm)
            val web = vm.settings.webSearch
            SmallIcon(Icons.Rounded.TravelExplore, if (web) "웹 검색 켜짐" else "웹 검색 꺼짐", if (web) Palette.Highlight else Palette.Muted) {
                vm.updateSettings { it.copy(webSearch = !it.webSearch) }
            }
            // 폰에서는 버튼 옆에 다 들어가지 않아 입력창 위에 따로 보여 준다.
            if (LocalLayout.current == Layout.PHONE) Spacer(Modifier.weight(1f)) else Estimate(vm, Modifier.weight(1f).padding(horizontal = 12.dp))
            if (!streaming) {
                val typed = vm.input.isNotBlank() && !vm.preparing
                TextAction("에러 분석", typed, onClick = vm::analyzeInput)
                TextAction("압축 전송", typed, onClick = vm::compressAndSend)
            }
        }
    }
}

/** 엄지로 누르기 쉬운 크기의 전송/중단 버튼. */
@Composable
private fun MainButton(icon: ImageVector, description: String, color: Color, enabled: Boolean = true, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.size(56.dp, 48.dp),
        enabled = enabled,
        color = if (enabled) color else Palette.Raised,
        shape = CardShape,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, description, Modifier.size(26.dp), tint = if (enabled) Palette.OnAccent else Palette.Disabled)
        }
    }
}

/** OutlinedTextField의 큰 최소 높이와 안쪽 여백을 줄인 입력칸. */
@Composable
fun CompactTextField(
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    singleLine: Boolean = false,
    readOnly: Boolean = false,
    mono: Boolean = false,
    color: Color = Palette.Raised,
) {
    // 앱이 글을 넣었을 때(분기, OCR, 코드 첨부) 이어서 쓸 수 있게 커서를 끝에 둔다.
    var state by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    val field = if (state.text == value) state else TextFieldValue(value, TextRange(value.length))
    BasicTextField(
        value = field,
        onValueChange = {
            state = it
            if (it.text != value) onChange(it.text)
        },
        modifier = modifier,
        textStyle = TextStyle(
            color = Palette.Text,
            fontFamily = if (mono) JetBrainsMono else Pretendard,
            fontSize = if (mono) 13.sp else 15.sp,
            lineHeight = 21.sp,
            fontFeatureSettings = "tnum",
        ),
        cursorBrush = SolidColor(Palette.Highlight),
        singleLine = singleLine,
        readOnly = readOnly,
        maxLines = if (singleLine) 1 else 6,
        decorationBox = { content ->
            Box(
                Modifier.background(color, CardShape).padding(horizontal = 14.dp, vertical = 12.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (value.isEmpty()) Text(placeholder, fontSize = 14.sp, lineHeight = 21.sp, maxLines = 1, color = Palette.Faint)
                content()
            }
        },
    )
}

/** 키를 OpenRouter에 확인한 뒤에만 저장한다. */
@Composable
fun ApiKeyForm(vm: ChatViewModel, onSaved: () -> Unit = {}) {
    var key by remember { mutableStateOf("") }
    DisposableEffect(vm) { onDispose(vm::clearKeyError) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Field(
            value = key,
            onValueChange = { key = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("OpenRouter API 키") },
            placeholder = { Text("sk-or-...") },
            singleLine = true,
            isError = vm.keyError != null,
            supportingText = vm.keyError?.let { { Text(it) } },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        )
        PrimaryButton({ vm.saveApiKey(key, onSaved) }, enabled = key.isNotBlank() && !vm.checkingKey) {
            Text(if (vm.checkingKey) "확인 중" else "키 확인 후 저장")
        }
    }
}
