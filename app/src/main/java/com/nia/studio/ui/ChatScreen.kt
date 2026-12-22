package com.nia.studio.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AddComment
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nia.studio.ChatViewModel
import com.nia.studio.PickerTarget
import com.nia.studio.Screen
import com.nia.studio.data.ChatMessage
import com.nia.studio.data.PresetMode
import com.nia.studio.data.Role
import com.nia.studio.logic.Segment
import com.nia.studio.logic.formatSize
import com.nia.studio.logic.formatUsd
import com.nia.studio.logic.parseSegments

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(vm: ChatViewModel, onMenu: () -> Unit) {
    Scaffold(
        topBar = {
            Column(Modifier.background(Palette.Sidebar)) {
                TopAppBar(
                    title = {
                        Text(vm.current.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 16.sp)
                    },
                    navigationIcon = { IconButton(onMenu) { Icon(Icons.Default.Menu, "대화 목록") } },
                    actions = {
                        IconButton(vm::newChat) { Icon(Icons.Default.AddComment, "새 대화") }
                        IconButton({ vm.screen = Screen.MEMORY }) { Icon(Icons.Default.Psychology, "메모리 및 맞춤 설정") }
                        IconButton({ vm.screen = Screen.SETTINGS }) { Icon(Icons.Default.Settings, "설정") }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Palette.Sidebar),
                )
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton({ vm.pickerTarget = PickerTarget.PRIMARY }, Modifier.weight(1f, fill = false)) {
                        Text(
                            vm.settings.primaryModel.ifEmpty { "모델 선택" },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontSize = 12.sp,
                        )
                    }
                    val balance = vm.balance
                    val left = when {
                        balance == null -> "잔액: -"
                        balance.isKeyLimit -> "키 한도 잔여: ${formatUsd(balance.remaining)}"
                        else -> "잔액: ${formatUsd(balance.remaining)}"
                    }
                    Text(
                        "$left | 오늘: ${formatUsd(vm.usage.today)}",
                        Modifier.clickable(onClick = vm::refreshBalance).padding(8.dp),
                        fontSize = 12.sp,
                        maxLines = 1,
                        color = if (balance != null && balance.remaining <= 0) Palette.Error else Palette.Text,
                    )
                }
            }
        },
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
    LaunchedEffect(last.content.length, last.reasoning.length, last.error) {
        if (follow) list.scrollToItem(messages.size)
    }

    LazyColumn(
        Modifier.fillMaxSize().padding(padding),
        state = list,
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(messages, key = { it.id }) { message ->
            val streaming = vm.streamingSessionId == session.id && message.id == last.id
            when (message.role) {
                Role.USER -> UserMessage(message)
                Role.ASSISTANT -> AssistantMessage(
                    message = message,
                    streaming = streaming,
                    onOpen = { vm.artifact = it },
                    onRetry = if (message.id == last.id && vm.streamingSessionId == null) vm::regenerate else null,
                )
                else -> Notice(message)
            }
        }
        // 자동 스크롤이 마지막 메시지의 끝에 닿게 하는 표식
        item(key = "end") { Box(Modifier.size(1.dp)) }
    }
}

@Composable
private fun UserMessage(message: ChatMessage) {
    Surface(Modifier.fillMaxWidth(), color = Palette.Raised, contentColor = Palette.Text) {
        Column(Modifier.padding(12.dp)) {
            message.attachments.forEach {
                Text("첨부: ${it.name} (${formatSize(it.size)})", fontSize = 12.sp, color = Palette.Muted)
            }
            if (message.content.isNotEmpty()) {
                SelectionContainer { Text(message.content, fontSize = 15.sp) }
            }
        }
    }
}

@Composable
private fun Notice(message: ChatMessage) = Text(message.content, fontSize = 13.sp, color = Palette.Muted)

@Composable
private fun AssistantMessage(
    message: ChatMessage,
    streaming: Boolean,
    onOpen: (Segment.Code) -> Unit,
    onRetry: (() -> Unit)?,
) {
    val segments = remember(message.content) { parseSegments(message.content) }
    val copy = rememberCopy()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(message.model, fontSize = 11.sp, color = Palette.Muted)
        if (message.reasoning.isNotEmpty()) Reasoning(message.reasoning)
        segments.forEach { segment ->
            when (segment) {
                is Segment.Text -> SelectionContainer { MarkdownText(segment.text) }
                is Segment.Code -> CodeCard(segment, onOpen)
            }
        }
        if (message.citations.isNotEmpty()) {
            MarkdownText(
                "**출처**\n" + message.citations.joinToString("\n") {
                    "- [${it.title.replace(Regex("[\\[\\]\n]"), " ")}](${it.url.replace(")", "%29")})"
                },
            )
        }
        message.error?.let { Text(it, color = Palette.Error, fontSize = 13.sp) }
        if (streaming) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton({ copy(message.content) }, Modifier.size(36.dp)) {
                    Icon(Icons.Default.ContentCopy, "답변 복사", Modifier.size(16.dp), tint = Palette.Muted)
                }
                if (onRetry != null) {
                    IconButton(onRetry, Modifier.size(36.dp)) {
                        Icon(Icons.Default.Refresh, "다시 생성", Modifier.size(16.dp), tint = Palette.Muted)
                    }
                }
                message.cost?.let { Text(formatUsd(it), fontSize = 11.sp, color = Palette.Muted) }
            }
        }
    }
}

@Composable
private fun Reasoning(text: String) {
    var open by remember { mutableStateOf(false) }
    Surface(color = Palette.Sidebar) {
        Column(Modifier.fillMaxWidth().clickable { open = !open }.padding(8.dp)) {
            Text("추론 과정 (${text.length}자) ${if (open) "접기" else "펼치기"}", fontSize = 12.sp, color = Palette.Muted)
            if (open) Text(text, Modifier.padding(top = 6.dp), fontSize = 13.sp, color = Palette.Muted)
        }
    }
}

private const val CARD_LINES = 14

@Composable
private fun CodeCard(code: Segment.Code, onOpen: (Segment.Code) -> Unit) {
    val copy = rememberCopy()
    val preview = remember(code) {
        val lines = code.code.split("\n")
        // 받는 중에는 마지막 줄들을, 다 받은 뒤에는 앞부분을 보여준다.
        val shown = if (code.closed) lines.take(CARD_LINES) else lines.takeLast(CARD_LINES)
        highlight(shown.joinToString("\n"), code.language) to lines.size
    }
    Surface(color = Palette.Sidebar, border = BorderStroke(1.dp, Palette.Border)) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().padding(start = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    code.language.ifEmpty { "code" },
                    Modifier.weight(1f),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    color = Palette.Muted,
                    maxLines = 1,
                )
                TextButton({ copy(code.code) }) { Text("복사", fontSize = 12.sp) }
                TextButton({ onOpen(code) }, enabled = code.closed) { Text("Artifacts 열기", fontSize = 12.sp) }
            }
            Text(
                preview.first,
                Modifier.horizontalScroll(rememberScrollState()).padding(12.dp),
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                softWrap = false,
            )
            if (preview.second > CARD_LINES) {
                Text(
                    "전체 ${preview.second}줄 중 ${CARD_LINES}줄 표시",
                    Modifier.padding(start = 12.dp, bottom = 8.dp),
                    fontSize = 11.sp,
                    color = Palette.Muted,
                )
            }
        }
    }
}

@Composable
private fun Composer(vm: ChatViewModel) {
    val streaming = vm.streamingSessionId != null
    // 여러 형식(.c, .py 등)의 MIME 타입이 기기마다 달라 모두 열어 두고 내용으로 판별한다.
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) {
        if (it != null) vm.attach(it)
    }
    Column(
        Modifier.background(Palette.Sidebar)
            .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
            .padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = vm.settings.webSearch,
                onClick = { vm.updateSettings { it.copy(webSearch = !it.webSearch) } },
                label = { Text("웹 검색") },
            )
            PresetMode.entries.forEach { mode ->
                FilterChip(
                    selected = vm.settings.mode == mode.name,
                    onClick = { vm.updateSettings { it.copy(mode = mode.name) } },
                    label = { Text(mode.label) },
                )
            }
        }
        if (vm.pending.isNotEmpty() || vm.attaching) {
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                vm.pending.forEach { file ->
                    InputChip(
                        selected = false,
                        onClick = {},
                        label = { Text("${file.name} (${formatSize(file.size)})") },
                        trailingIcon = {
                            IconButton({ vm.detach(file) }, Modifier.size(24.dp)) {
                                Icon(Icons.Default.Close, "${file.name} 첨부 삭제", Modifier.size(16.dp))
                            }
                        },
                    )
                }
                if (vm.attaching) Text("파일 읽는 중", fontSize = 12.sp, color = Palette.Muted)
            }
        }
        Row(verticalAlignment = Alignment.Bottom) {
            IconButton({ picker.launch("*/*") }, Modifier.padding(bottom = 4.dp), enabled = !vm.attaching) {
                Icon(Icons.Default.AttachFile, "파일 첨부")
            }
            OutlinedTextField(
                value = vm.input,
                onValueChange = { vm.input = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("메시지 입력") },
                maxLines = 6,
            )
            FilledIconButton(
                onClick = { if (streaming) vm.stop() else vm.send() },
                enabled = streaming || (!vm.attaching && (vm.input.isNotBlank() || vm.pending.isNotEmpty())),
                modifier = Modifier.padding(start = 8.dp, bottom = 4.dp).size(48.dp),
            ) {
                if (streaming) Icon(Icons.Default.Stop, "중단") else Icon(Icons.AutoMirrored.Filled.Send, "전송")
            }
        }
        if (!streaming) {
            val price = vm.primaryInfo?.promptPrice?.let { " · 입력 비용 약 ${formatUsd(it * vm.requestTokens)}" }.orEmpty()
            val pdf = if (vm.pending.any { it.isPdf }) " (PDF 제외)" else ""
            Text(
                "${vm.input.length}자 · 대화 포함 약 ${vm.requestTokens}토큰$price$pdf",
                Modifier.padding(vertical = 4.dp),
                fontSize = 11.sp,
                color = Palette.Muted,
            )
        }
    }
}

/** 키를 OpenRouter에 확인한 뒤에만 저장한다. */
@Composable
fun ApiKeyForm(vm: ChatViewModel, onSaved: () -> Unit = {}) {
    var key by remember { mutableStateOf("") }
    val before = remember { vm.settings.apiKey }
    LaunchedEffect(vm.settings.apiKey) { if (vm.settings.apiKey != before) onSaved() }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
        Button({ vm.saveApiKey(key) }, enabled = key.isNotBlank() && !vm.checkingKey) {
            Text(if (vm.checkingKey) "확인 중" else "확인 후 저장")
        }
    }
}
