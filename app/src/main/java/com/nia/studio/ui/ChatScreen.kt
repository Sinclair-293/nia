package com.nia.studio.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nia.studio.ChatViewModel
import com.nia.studio.data.ChatMessage
import com.nia.studio.data.Role
import com.nia.studio.logic.Segment
import com.nia.studio.logic.formatSize
import com.nia.studio.logic.formatUsd
import com.nia.studio.logic.parseSegments
import com.nia.studio.logic.telemetry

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
        Column(Modifier.fillMaxSize().padding(padding).padding(8.dp)) {
            if (vm.settings.apiKey.isBlank()) ApiKeyForm(vm)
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
        contentPadding = PaddingValues(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        items(messages, key = { it.id }) { message ->
            val isLast = message.id == last.id
            when (message.role) {
                Role.USER -> UserBubble(message)
                Role.ASSISTANT -> AssistantMessage(
                    message = message,
                    streaming = isLast && vm.streamingSessionId == session.id,
                    onOpen = vm::openArtifact,
                    onRetry = if (isLast && !vm.busy) vm::regenerate else null,
                )
                else -> Notice(message)
            }
        }
        // 자동 스크롤이 마지막 메시지의 끝에 닿게 하는 표식
        item(key = "end") { Box(Modifier.size(1.dp)) }
    }
}

@Composable
private fun UserBubble(message: ChatMessage) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 4.dp), Alignment.CenterEnd) {
        Surface(
            Modifier.widthIn(max = minOf(maxWidth * 0.9f, 640.dp)),
            color = Palette.UserBubble,
            contentColor = Color.White,
            shape = RoundedCornerShape(6.dp),
        ) {
            Column(Modifier.padding(horizontal = 8.dp, vertical = 5.dp)) {
                message.attachments.forEach { Text("첨부: ${it.name} (${formatSize(it.size)})", fontSize = 11.sp) }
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
                    SelectionContainer { Text(shown, fontSize = 14.sp, lineHeight = 19.sp) }
                }
            }
        }
    }
}

/** 앱이 만든 시스템 메시지. 주소와 바이트 열이 맞춰 보이도록 고정폭으로 쓴다. */
@Composable
private fun Notice(message: ChatMessage) {
    SelectionContainer {
        Text(
            message.content,
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp),
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            color = Palette.Muted,
        )
    }
}

@Composable
private fun AssistantMessage(
    message: ChatMessage,
    streaming: Boolean,
    onOpen: (Segment.Code) -> Unit,
    onRetry: (() -> Unit)?,
) {
    val segments = remember(message.content) { parseSegments(message.content) }
    val copy = rememberCopy()
    Surface(Modifier.fillMaxWidth(), color = Palette.Surface, contentColor = Palette.Text) {
        Column(Modifier.padding(vertical = 5.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val inset = Modifier.padding(horizontal = 6.dp)
            Text(message.model, inset, fontSize = 11.sp, lineHeight = 13.sp, color = Palette.Muted)
            if (message.reasoning.isNotEmpty()) Reasoning(message.reasoning)
            segments.forEach { segment ->
                when (segment) {
                    is Segment.Text -> SelectionContainer(inset) { MarkdownText(segment.text) }
                    is Segment.Code -> CodeCard(segment, onOpen)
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
            message.error?.let { Text(it, inset, color = Palette.Error, fontSize = 12.sp) }
            if (streaming) {
                LinearProgressIndicator(Modifier.fillMaxWidth().height(1.dp))
            } else {
                Row(Modifier.fillMaxWidth().padding(end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    SmallIcon(Icons.Rounded.ContentCopy, "답변 복사") { copy(message.content) }
                    if (onRetry != null) SmallIcon(Icons.Rounded.Refresh, "다시 생성", onClick = onRetry)
                    telemetry(message)?.let {
                        Text(
                            it,
                            Modifier.weight(1f),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            maxLines = 1,
                            textAlign = TextAlign.End,
                            color = Palette.Muted,
                        )
                    }
                }
            }
        }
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
    Column(Modifier.fillMaxWidth().clickable { open = !open }.padding(horizontal = 6.dp, vertical = 3.dp)) {
        Text("추론 과정 (${text.length}자) ${if (open) "접기" else "펼치기"}", fontSize = 11.sp, color = Palette.Muted)
        if (open) Text(text, fontSize = 12.sp, lineHeight = 16.sp, color = Palette.Muted)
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
        highlight(shown.joinToString("\n"), code.language) to lines.size
    }
    Column(Modifier.fillMaxWidth().background(Palette.Code).border(1.dp, Palette.Border)) {
        Row(Modifier.fillMaxWidth().padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            val note = if (total > CARD_LINES) " · 전체 ${total}줄 중 ${CARD_LINES}줄" else ""
            Text(
                code.language.ifEmpty { "code" } + note,
                Modifier.weight(1f),
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                color = Palette.Muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            TextAction("복사") { copy(code.code) }
            TextAction("Artifacts 열기", enabled = code.closed) { onOpen(code) }
        }
        HorizontalDivider(thickness = 1.dp, color = Palette.Raised)
        Text(
            preview,
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 4.dp),
            fontFamily = FontFamily.Monospace,
            fontSize = LocalLayout.current.codeSize,
            lineHeight = LocalLayout.current.codeLine,
            softWrap = false,
        )
    }
}

@Composable
fun TextAction(text: String, enabled: Boolean = true, color: Color = Palette.Blue, onClick: () -> Unit) = Text(
    text,
    Modifier.clickable(enabled = enabled, onClick = onClick).padding(horizontal = 8.dp, vertical = 8.dp),
    fontSize = LocalLayout.current.actionSize,
    lineHeight = LocalLayout.current.actionSize * 1.2f,
    maxLines = 1,
    color = if (enabled) color else Palette.Muted,
)

@Composable
private fun Composer(vm: ChatViewModel) {
    val streaming = vm.busy
    // 여러 형식(.c, .py 등)의 MIME 타입이 기기마다 달라 모두 열어 두고 내용으로 판별한다.
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) {
        if (it != null) vm.attach(it)
    }
    Column(
        Modifier.background(Palette.Background)
            .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars)),
    ) {
        HorizontalDivider()
        if (vm.pending.isNotEmpty() || vm.attaching) {
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(start = 6.dp, top = 4.dp, end = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                vm.pending.forEach { file ->
                    Surface(color = Palette.Surface, border = BorderStroke(1.dp, Palette.Border), shape = RoundedCornerShape(4.dp)) {
                        Row(Modifier.padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("${file.name} (${formatSize(file.size)})", fontSize = 11.sp, maxLines = 1)
                            SmallIcon(Icons.Rounded.Close, "${file.name} 첨부 삭제") { vm.detach(file) }
                        }
                    }
                }
                if (vm.attaching) Text("파일 읽는 중", fontSize = 11.sp, color = Palette.Muted)
            }
        }
        CompactTextField(
            vm.input,
            { vm.input = it },
            "메시지, /hex, /offset, /기억해",
            readOnly = vm.compressing, // 압축 중에 고친 글이 전송 후 사라지지 않게 한다.
            modifier = Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 4.dp).onPreviewKeyEvent {
                // 태블릿 키보드: Ctrl+Enter로 보낸다.
                val hit = it.type == KeyEventType.KeyDown && it.isCtrlPressed && it.key == Key.Enter
                if (hit) vm.send()
                hit
            },
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            SmallIcon(Icons.Rounded.AttachFile, "파일 첨부", enabled = !vm.attaching) { picker.launch("*/*") }
            val web = vm.settings.webSearch
            SmallIcon(Icons.Rounded.TravelExplore, if (web) "웹 검색 켜짐" else "웹 검색 꺼짐", if (web) Palette.Blue else Palette.Muted) {
                vm.updateSettings { it.copy(webSearch = !it.webSearch) }
            }
            val price = vm.primaryInfo?.promptPrice?.let { " · ${formatUsd(it * vm.requestTokens)}" }.orEmpty()
            // 폰에서는 예상 비용이 잘리지 않도록 글자 수를 뺀다.
            val length = if (LocalLayout.current == Layout.PHONE) "" else "${vm.input.length}자 · 전송 "
            val pdf = if (vm.pending.any { it.isPdf }) " (PDF 제외)" else ""
            Text(
                if (vm.compressing) "압축 중" else if (streaming) "" else "${length}약 ${vm.requestTokens}토큰$price$pdf",
                Modifier.weight(1f).padding(horizontal = 4.dp),
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = Palette.Muted,
            )
            if (!streaming) {
                val typed = vm.input.isNotBlank() && !vm.attaching
                TextAction("에러 분석", typed, onClick = vm::analyzeInput)
                TextAction("압축 전송", typed, onClick = vm::compressAndSend)
            }
            if (streaming) {
                SmallIcon(Icons.Rounded.Stop, "중단", Palette.Error, onClick = vm::stop)
            } else {
                val ready = !vm.attaching && (vm.input.isNotBlank() || vm.pending.isNotEmpty())
                SmallIcon(Icons.AutoMirrored.Rounded.Send, "전송", Palette.Blue, ready, vm::send)
            }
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
) {
    BasicTextField(
        value = value,
        onValueChange = onChange,
        modifier = modifier,
        textStyle = TextStyle(color = Palette.Text, fontSize = 14.sp, lineHeight = 19.sp),
        cursorBrush = SolidColor(Palette.Blue),
        singleLine = singleLine,
        readOnly = readOnly,
        maxLines = if (singleLine) 1 else 6,
        decorationBox = { field ->
            Box(
                Modifier.background(Palette.Surface, RoundedCornerShape(4.dp))
                    .border(1.dp, Palette.Border, RoundedCornerShape(4.dp)).padding(horizontal = 8.dp, vertical = 8.dp),
            ) {
                if (value.isEmpty()) Text(placeholder, fontSize = 14.sp, lineHeight = 19.sp, maxLines = 1, color = Palette.Muted)
                field()
            }
        },
    )
}

/** 키를 OpenRouter에 확인한 뒤에만 저장한다. */
@Composable
fun ApiKeyForm(vm: ChatViewModel, onSaved: () -> Unit = {}) {
    var key by remember { mutableStateOf("") }
    val before = remember { vm.settings.apiKey }
    LaunchedEffect(vm.settings.apiKey) { if (vm.settings.apiKey != before) onSaved() }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedTextField(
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
        Button({ vm.saveApiKey(key) }, enabled = key.isNotBlank() && !vm.checkingKey, shape = RoundedCornerShape(4.dp)) {
            Text(if (vm.checkingKey) "확인 중" else "확인 후 저장")
        }
    }
}
