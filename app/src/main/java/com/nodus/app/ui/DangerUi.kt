package com.nodus.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nodus.app.ChatViewModel
import com.nodus.app.tr

/** AI가 낸 명령을 묻지 않고 실행하는 설정. 켤 때마다 위험을 보여 주고 동의와 인증을 받는다. */
@Composable
fun DangerSection(vm: ChatViewModel) {
    if (vm.settings.activeSsh == null) return
    val rules = vm.lock.rules
    var warning by remember { mutableStateOf<Boolean?>(null) }
    Section(tr("매우 위험", "Very dangerous"), Palette.Error) {
        Toggle(tr("명령 자동 실행", "Run commands automatically"), tr(
            "AI가 낸 명령을 묻지 않고 서버에서 실행하고 출력을 AI에게 보냅니다.",
            "Runs commands from the AI on your server without asking and sends the output to the AI.",
        ) + if (rules.autoDanger) "" else tr(" 위험해 보이는 명령은 계속 묻습니다.", " Commands that look dangerous still ask."), rules.autoRun) { on -> if (on) warning = false else vm.changeLock { it.copy(autoRun = false) } }
        if (rules.autoRun) {
            ErrorText(tr("매우 위험 · AI가 허락 없이 서버에서 명령을 실행합니다.", "Very dangerous · the AI runs commands on your server without your approval."))
            Toggle(tr("위험한 명령도 묻지 않음", "Do not ask for dangerous commands either"), tr(
                "매우 위험 · rm -r, sudo, dd 같은 명령까지 바로 실행합니다. 되돌릴 수 없습니다.",
                "Very dangerous · even commands such as rm -r, sudo, and dd run right away. This cannot be undone.",
            ), rules.autoDanger) { on -> if (on) warning = true else vm.changeLock { it.copy(autoDanger = false) } }
            if (rules.autoDanger) ErrorText(tr("매우 위험 · 파일을 지우는 명령도 확인 없이 실행됩니다.", "Very dangerous · commands that delete files also run without confirmation."))
        }
    }
    warning?.let { if (!vm.covered) AutoRunDialog(vm, danger = it) { warning = null } }
}

/** @param danger 위험한 명령까지 묻지 않는 설정인지 */
@Composable
private fun AutoRunDialog(vm: ChatViewModel, danger: Boolean, onDismiss: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    modifier = Modifier.wideDialog(),
    properties = secretDialog(vm),
    shape = DialogShape,
    title = {
        Text(
            if (danger) tr("매우 위험 · 위험한 명령도 묻지 않을까요?", "Very dangerous · stop asking even for dangerous commands?")
            else tr("매우 위험 · 묻지 않고 명령을 실행할까요?", "Very dangerous · run commands without asking?"),
            color = Palette.Error,
        )
    },
    text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (danger) ErrorText(tr(
                "파일을 모두 지우거나, 관리자 권한을 쓰거나, 인터넷에서 받은 프로그램을 돌리는 명령도 바로 실행됩니다. 서버가 망가져도 되돌릴 수 없습니다.",
                "Commands that delete everything, use administrator rights, or run programs downloaded from the internet run right away. If they break the server, it cannot be undone.",
            )) else ErrorText(tr(
                "AI가 낸 명령이 확인 없이 서버에서 바로 실행됩니다. AI는 자주 틀리고, 한 번 실행한 명령은 되돌릴 수 없습니다.",
                "Commands from the AI run on your server right away with no check by you. The AI is often wrong, and a command cannot be undone.",
            ))
            ErrorText(tr(
                "웹 검색 결과, 첨부 파일, 명령의 출력에 숨은 글이 AI를 속여 공격자가 원하는 명령을 실행하게 할 수 있습니다(프롬프트 인젝션).",
                "Text hidden in web search results, attachments, or command output can trick the AI into running what an attacker wants (prompt injection).",
            ))
            ErrorText(tr(
                "명령은 이 계정이 볼 수 있는 모든 파일에 닿고, 출력은 묻지 않고 AI 회사에 전달됩니다. 비밀로 보이는 값이 있을 때만 먼저 묻습니다.",
                "Commands can reach every file this account can, and the output goes to the AI company without asking. You are asked first only when it seems to contain secrets.",
            ))
            if (!danger) ErrorText(tr(
                "위험한 명령을 모두 알아보지는 못합니다. 찾지 못한 위험한 명령은 묻지 않고 실행됩니다.",
                "Not every dangerous command can be recognized. One that is missed runs without asking.",
            ))
            Text(tr("지워져도 되는 가상 머신과 권한이 적은 계정에서만 쓰세요.", "Use it only with a virtual machine you can afford to lose and an account with few permissions."))
            Hint(tr(
                "채팅 화면을 보고 있을 때만, 한 번에 최대 5번까지 이어서 실행합니다. 중단 버튼을 누르면 바로 멈춥니다. 켜려면 인증이 필요하고, SSH를 끄거나 서버를 삭제하면 함께 꺼집니다.",
                "It runs only while you are viewing the chat, up to 5 commands in a row. The stop button stops it at once. Turning it on requires verification, and turning off SSH or deleting the server turns it off too.",
            ))
        }
    },
    confirmButton = {
        RiskButtons(
            if (danger) tr("위험을 알고 묻지 않게 함", "I accept the danger, never ask") else tr("위험을 알고 자동 실행", "I accept the danger, run automatically"),
            onDismiss,
        ) {
            onDismiss()
            vm.changeLock { if (danger) it.copy(autoDanger = true) else it.copy(autoRun = true) }
        }
    },
)

/** 자동 실행이 켜져 있는 동안 채팅 화면에 계속 보이는 경고. 여기서 바로 끌 수 있다. */
@Composable
fun AutoRunBanner(vm: ChatViewModel) {
    val rules = vm.lock.rules
    if (!rules.autoRun || vm.settings.activeSsh == null) return
    Row(
        Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp).background(Palette.Raised, ControlShape).padding(start = 14.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ErrorText(
            if (rules.autoDanger) tr("매우 위험 · 모든 SSH 명령 자동 실행 중", "Very dangerous · all SSH commands run automatically")
            else tr("매우 위험 · SSH 명령 자동 실행 중", "Very dangerous · SSH commands run automatically"),
            Modifier.weight(1f).padding(vertical = 8.dp),
        )
        TextAction(tr("끄기", "Turn off"), color = Palette.Text) { vm.changeLock { it.copy(autoRun = false) } }
    }
}
