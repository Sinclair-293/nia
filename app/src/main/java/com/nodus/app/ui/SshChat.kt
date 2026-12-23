package com.nodus.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nodus.app.ChatViewModel
import com.nodus.app.Screen
import com.nodus.app.data.ChatMessage
import com.nodus.app.data.Role
import com.nodus.app.logic.Netcat
import com.nodus.app.logic.Segment
import com.nodus.app.logic.Ssh
import com.nodus.app.logic.revealHidden
import com.nodus.app.tr
import kotlinx.coroutines.delay

private const val ARM_DELAY = 600L

/**
 * AI가 실행을 요청한 명령. 누르기 전에는 아무것도 실행하지 않는다.
 * 가로로 가려지는 부분이 없도록 줄을 바꿔 전부 보여 주고, 버튼은 명령의 끝을 지나야 나오게 아래에 둔다.
 * @param ready 답변을 다 받아 명령이 더 바뀌지 않는지
 */
@Composable
fun SshRequest(vm: ChatViewModel, block: Segment.Code, ready: Boolean) {
    val copy = rememberCopy()
    val command = remember(block) { block.code.trim() }
    val problem = remember(command) { Ssh.problem(command) }
    val server = vm.settings.ssh
    // 답변이 끝나는 순간 다른 곳을 누르던 손가락이 새로 나타난 버튼에 닿지 않게 잠깐 막는다.
    var armed by remember { mutableStateOf(false) }
    LaunchedEffect(ready) {
        if (ready) delay(ARM_DELAY)
        armed = ready
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp).card()) {
        CardHeader(tr("SSH 실행 요청", "SSH request")) { TextAction(tr("복사", "Copy")) { copy(command) } }
        Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (server != null) Meta("${Ssh.target(server)} ~/${Ssh.FOLDER}", maxLines = 3)
            Text(
                remember(command) { revealHidden(command) },
                fontFamily = JetBrainsMono,
                fontSize = LocalLayout.current.codeSize,
                lineHeight = LocalLayout.current.codeLine,
            )
            when {
                server == null -> SoftButton({ vm.screen = Screen.SETTINGS }) { Text(tr("서버 등록하기", "Register a server")) }
                !ready -> Unit
                problem != null -> ErrorText(problem)
                else -> {
                    ErrorText(tr(
                        "누르면 서버에서 실제로 실행되며 되돌릴 수 없습니다. 출력에 비밀 값이 있으면 AI에게도 전달됩니다.",
                        "Tapping runs this on your server for real, and it cannot be undone. Any secrets in the output also go to the AI.",
                    ))
                    Choices {
                        PrimaryButton({ vm.runSsh(command, ask = true) }, enabled = armed && !vm.busy) { Text(tr("실행하고 AI에게 보내기", "Run and send to AI")) }
                        SoftButton({ vm.runSsh(command, ask = false) }, enabled = armed && !vm.busy) { Text(tr("실행만", "Run only")) }
                    }
                }
            }
        }
    }
}

private const val SHOWN_LINES = 300

/** 실행 결과. 아직 보내지 않은 마지막 결과는 여기서 AI에게 보낼 수 있다. */
@Composable
fun SshResult(vm: ChatViewModel, message: ChatMessage, isLast: Boolean) {
    // 수만 줄을 글상자 하나에 그리면 화면이 멈추므로 가운데를 접는다. 복사하면 전부 복사된다.
    // 접속 오류는 해결 방법까지 읽을 수 있게 따로 떼어 줄을 바꿔 보여 준다.
    val error = remember(message.content) { message.content.substringAfterLast('\n').takeIf(Ssh::isError) }
    val shown = remember(message.content) {
        val text = if (error != null) message.content.substringBeforeLast('\n') else message.content
        val lines = text.split("\n")
        if (lines.size <= SHOWN_LINES) text else {
            val hidden = lines.size - SHOWN_LINES
            (lines.take(SHOWN_LINES / 2) + tr("(화면에서 ${hidden}줄 생략 · AI에게는 전송)", "($hidden lines not shown here, but sent to the AI)") + lines.takeLast(SHOWN_LINES / 2))
                .joinToString("\n")
        }
    }
    val finished = message.role == Role.NOTICE && !message.content.endsWith(Netcat.RUNNING)
    TerminalBox(shown, "SSH", copied = message.content) {
        if (error != null) Box(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp)) { ErrorText(error) }
        if (isLast && finished && vm.settings.sshEnabled) TextAction(tr("AI에게 보내기", "Send to AI"), enabled = !vm.busy) { vm.sendSshResult(message.id) }
    }
}
