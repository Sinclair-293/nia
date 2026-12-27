package com.nodus.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.key
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nodus.app.ChatViewModel
import com.nodus.app.Screen
import com.nodus.app.data.Role
import com.nodus.app.logic.Netcat
import com.nodus.app.logic.Ssh
import com.nodus.app.tr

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
            if (vm.keyMissing) {
                ApiKeyForm(vm)
                TextButton({ vm.screen = Screen.SETTINGS }) { Text(tr("내 PC·Hugging Face·Google 등 다른 AI 서버 쓰기", "Use another AI server (your PC, Hugging Face, Google)")) }
            }
            if (session.temporary) {
                Text(tr(
                    "임시 대화 · 저장되지 않으며 다른 대화로 이동하면 삭제됩니다.",
                    "Temporary chat · not saved, and deleted when you switch to another chat.",
                ), fontSize = 13.sp, lineHeight = 20.sp, color = Palette.Muted)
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
            when {
                message.role != Role.ASSISTANT && message.content.startsWith(Ssh.PREFIX) -> SshResult(vm, message, isLast)
                message.role == Role.USER -> UserBubble(vm, message, onBranch = if (vm.busy || vm.preparing) null else ({ vm.branchFrom(message) }))
                message.role == Role.ASSISTANT -> AssistantMessage(
                    vm = vm,
                    message = message,
                    streaming = isLast && vm.streamingSessionId == session.id,
                    isLast = isLast,
                )
                else -> if (message.content.startsWith(Netcat.PREFIX)) TerminalBox(message.content) else Notice(message)
            }
        }
        // 자동 스크롤이 마지막 메시지의 끝에 닿게 하는 표식. 불러온 메시지의 ID는 어떤 글이든 될 수 있어 key를 글자로 두지 않는다.
        item(key = 0) { Box(Modifier.size(1.dp)) }
    }
}
