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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import com.nodus.app.ChatViewModel
import com.nodus.app.tr

/** AI가 낸 명령을 묻지 않고 실행하는 고급 사용자용 설정. 켤 때마다 위험을 보여 주고 동의와 인증을 받는다. */
@Composable
fun DangerSection(vm: ChatViewModel) {
    val ready = vm.settings.activeSsh != null
    val on = ready && vm.lock.rules.autoRun
    var warning by remember { mutableStateOf(false) }
    Section(tr("매우 위험", "Very dangerous"), Palette.Error) {
        Toggle(tr("명령 자동 실행", "Run commands automatically"), tr(
            "고급 사용자용 · AI가 낸 명령을 위험한 것까지 묻지 않고, 시간 제한 없이 서버에서 실행하고 출력을 AI에게 보냅니다.",
            "For advanced users · Runs every command from the AI on your server without asking or a time limit, dangerous ones included, and sends the output to the AI.",
        ), on, enabled = ready) { if (it) warning = true else vm.changeLock { rules -> rules.copy(autoRun = false) } }
        if (!ready) Hint(tr(
            "위의 'SSH 원격 디버깅'을 켜고 본인 서버를 등록하면 켤 수 있습니다.",
            "To turn this on, first turn on 'SSH remote debugging' above and register your own server.",
        ))
        if (on) ErrorText(tr(
            "매우 위험 · 파일을 지우는 명령도 확인 없이 실행됩니다.",
            "Very dangerous · commands that delete files also run without confirmation.",
        ))
    }
    if (warning && ready && !vm.covered) AutoRunDialog(vm) { warning = false }
}

@Composable
private fun AutoRunDialog(vm: ChatViewModel, onDismiss: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    modifier = Modifier.wideDialog(),
    properties = secretDialog(vm),
    shape = DialogShape,
    title = { Text(tr("매우 위험 · 묻지 않고 명령을 실행할까요?", "Very dangerous · run commands without asking?"), color = Palette.Error) },
    text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(tr("고급 사용자용 설정입니다.", "This setting is for advanced users."))
            ErrorText(tr(
                "AI가 낸 명령이 확인 없이 서버에서 바로 실행됩니다. rm -r로 파일을 모두 지우거나, sudo로 관리자 권한을 쓰거나, 인터넷에서 받은 프로그램을 돌리는 명령도 마찬가지입니다.",
                "Commands from the AI run on your server right away with no check by you. That includes commands that delete everything with rm -r, use administrator rights with sudo, or run programs downloaded from the internet.",
            ))
            ErrorText(tr(
                "AI는 자주 틀리고, 한 번 실행한 명령은 되돌릴 수 없습니다. 서버가 망가질 수 있습니다.",
                "The AI is often wrong, and a command cannot be undone. It can break the server.",
            ))
            ErrorText(tr(
                "웹 검색 결과, 첨부 파일, 명령의 출력에 숨은 글이 AI를 속여 공격자가 원하는 명령을 실행하게 할 수 있습니다(프롬프트 인젝션).",
                "Text hidden in web search results, attachments, or command output can trick the AI into running what an attacker wants (prompt injection).",
            ))
            ErrorText(tr(
                "명령은 이 계정이 볼 수 있는 모든 파일에 닿고, 출력은 묻지 않고 AI 회사에 전달됩니다. 비밀로 보이는 값이 있을 때만 먼저 묻습니다.",
                "Commands can reach every file this account can, and the output goes to the AI company without asking. You are asked first only when it seems to contain secrets.",
            ))
            ErrorText(tr(
                "횟수와 시간 제한 없이 이어서 실행합니다. 연결이 끊기면 실행하던 명령은 서버에 남아 계속 돌 수 있습니다. 명령마다 AI를 다시 불러 요금이 계속 나가므로, 멈추지 않으면 잔액이나 사용 한도까지 쓸 수 있습니다.",
                "There is no limit on how many commands run in a row or how long they take. If the connection drops, a running command can stay on the server and keep going. Each one calls the AI again and costs money, so unless you stop it, it can use up your balance or usage limit.",
            ))
            ErrorText(tr(
                "병렬 작업에서는 여러 AI가 동시에 각자 명령을 실행합니다.",
                "In parallel work, several AIs run their own commands at the same time.",
            ))
            Text(tr("지워져도 되는 가상 머신과 권한이 적은 계정에서만 쓰세요.", "Use it only with a virtual machine you can afford to lose and an account with few permissions."))
            Hint(tr(
                "설정이나 다른 앱을 보고 있어도 계속 실행합니다. 채팅 화면에서는 화면이 저절로 꺼지지 않습니다. 중단 버튼을 누르면 멈춥니다. SSH가 잠기면 다음 명령 앞에서 기다렸다가 인증한 뒤 이어지며, 'SSH 잠그지 않음'이면 기다리지 않습니다. 켜려면 인증이 필요하고, SSH를 끄거나 서버를 삭제하면 함께 꺼집니다.",
                "It keeps running while you use Settings or another app. In the chat, the screen stays on. The stop button stops it. If SSH locks, it waits before the next command and continues after you verify; with 'Never lock SSH' it does not wait. Turning it on requires verification, and turning off SSH or deleting the server turns it off too.",
            ))
        }
    },
    confirmButton = {
        RiskButtons(tr("위험을 알고 자동 실행", "I accept the danger, run automatically"), onDismiss) {
            onDismiss()
            vm.changeLock { it.copy(autoRun = true) }
        }
    },
)

/** 자동 실행이 켜져 있는 동안 채팅 화면에 계속 보이는 경고. 여기서 바로 끌 수 있다. */
@Composable
fun AutoRunBanner(vm: ChatViewModel) {
    if (!vm.lock.rules.autoRun || vm.settings.activeSsh == null) return
    // 이어서 실행하는 동안 화면이 저절로 꺼지면 잠기면서 멈춘다. 잠겨서 인증을 기다릴 때는 켜 두지 않는다.
    val view = LocalView.current
    val awake = vm.busy && !vm.lock.locked
    DisposableEffect(view, awake) {
        view.keepScreenOn = awake
        onDispose { view.keepScreenOn = false }
    }
    Row(
        Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp).background(Palette.Raised, ControlShape).padding(start = 14.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ErrorText(
            tr("매우 위험 · 모든 SSH 명령 자동 실행 중", "Very dangerous · all SSH commands run automatically"),
            Modifier.weight(1f).padding(vertical = 8.dp),
        )
        TextAction(tr("끄기", "Turn off"), color = Palette.Text) { vm.changeLock { it.copy(autoRun = false) } }
    }
}
