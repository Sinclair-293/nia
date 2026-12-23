package com.nodus.app.ui

import android.content.Intent
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.nodus.app.ChatViewModel
import com.nodus.app.Screen
import com.nodus.app.data.LockRules
import com.nodus.app.logic.SSH_BLOCK
import com.nodus.app.logic.Ssh
import com.nodus.app.state.AppLock
import com.nodus.app.tr

/** 언제 잠글지와 화면 캡처를 막을지. 느슨하게 바꾸면 인증을 요구한다. */
@Composable
fun LockSection(vm: ChatViewModel) {
    val rules = vm.lock.rules
    var warning by remember { mutableStateOf(false) }
    Section(tr("잠금·화면 보호", "Lock & screen protection")) {
        if (vm.settings.sshEnabled || rules.wholeApp) {
            Text(tr("앱을 벗어났을 때", "After leaving the app"), fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Choices {
                LockRules.LEAVE.forEach { seconds ->
                    Choice(rules.leaveSeconds == seconds, { vm.changeLock { it.copy(leaveSeconds = seconds) } }, after(seconds))
                }
            }
            Text(tr("쓰지 않을 때", "When not in use"), fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Choices {
                LockRules.IDLE.forEach { seconds ->
                    Choice(rules.idleSeconds == seconds, { vm.changeLock { it.copy(idleSeconds = seconds) } }, after(seconds))
                }
            }
            Hint(tr(
                "둘 중 먼저 지난 시간에 잠그며, 기기의 화면이 꺼지면 바로 잠급니다. 잠기면 SSH 연결을 끊습니다. 실행 중인 명령은 끝난 뒤에 끊습니다. SSH 잠금은 명령과 결과만 가리고 AI의 답변은 가리지 않습니다. 느슨하게 바꾸려면 인증이 필요합니다.",
                "Locks at whichever comes first, and right away when the device's screen turns off. Locking closes the SSH connection, after any running command finishes. The SSH lock hides commands and results, not the AI's answers. Loosening these settings requires verification.",
            ))
        }
        if (vm.settings.sshEnabled) {
            Toggle(tr("SSH 잠그지 않음", "Never lock SSH"), tr(
                "인증 없이 서버에 접속합니다. 명령을 허락받는 방식은 바뀌지 않습니다.",
                "Connects to the server without verification. How commands are approved does not change.",
            ), rules.sshNever) { on -> if (on) warning = true else vm.changeLock { it.copy(sshNever = false) } }
            if (rules.sshNever) ErrorText(tr("잠금 꺼짐", "Lock is off"))
        }
        Toggle(tr("앱 전체 잠금", "Lock the whole app"), tr(
            "앱을 열 때 인증을 요구하고 대화까지 가립니다. 화면만 가리며, 저장된 대화를 암호화하지는 않습니다.",
            "Asks for verification when you open the app and hides your chats too. This covers the screen only and does not encrypt saved chats.",
        ), rules.wholeApp) { on -> vm.changeLock { it.copy(wholeApp = on) } }
        Toggle(tr("화면 캡처 차단", "Block screen capture"), tr(
            "키 입력 화면과 SSH 내용이 있는 화면의 캡처와 녹화를 막습니다. 다른 기기로 찍는 것은 막지 못합니다.",
            "Blocks screenshots and recording on screens with keys or SSH content. It cannot stop someone photographing the screen.",
        ), rules.blockCapture) { on -> vm.changeLock { it.copy(blockCapture = on) } }
    }
    if (warning && !vm.covered) NeverLockDialog(vm) { warning = false }
}

private fun after(seconds: Int) = if (seconds == 0) tr("즉시", "Right away") else tr("${seconds / 60}분 뒤", "${seconds / 60} min")

@Composable
private fun NeverLockDialog(vm: ChatViewModel, onDismiss: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    modifier = Modifier.wideDialog(),
    properties = secretDialog(vm),
    shape = DialogShape,
    title = { Text(tr("SSH를 잠그지 않을까요?", "Never lock SSH?")) },
    text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ErrorText(tr(
                "잠금 풀린 기기를 든 사람은 누구나 서버에서 명령을 실행할 수 있습니다.",
                "Anyone holding this device while it is unlocked can run commands on your server.",
            ))
            ErrorText(tr(
                "SSH 키도 인증 없이 쓸 수 있는 키로 바뀝니다. 이 기기에서 앱의 권한을 빼앗은 프로그램도 그 키로 접속할 수 있습니다.",
                "The SSH key is also replaced with one that works without verification. A program that takes over this app on the device could connect with it too.",
            ))
            Hint(tr(
                "켜려면 인증이 필요하고, 다음에 접속할 때 키를 바꾸느라 한 번 더 인증합니다.",
                "Turning this on requires verification, and you verify once more the next time you connect, when the key is replaced.",
            ))
        }
    },
    confirmButton = {
        RiskButtons(tr("이해했고 잠그지 않음", "I understand, never lock"), onDismiss) {
            onDismiss()
            vm.changeLock { it.copy(sshNever = true) }
        }
    },
)

/** 화면 잠금이 없는 기기에서 SSH 대신 보여 주는 안내 */
@Composable
fun NoScreenLock() {
    val context = LocalContext.current
    val fail = LocalFail.current
    ErrorText(AppLock.noScreenLock())
    Hint(tr(
        "화면 잠금 없이 쓰려면 아래 '잠금·화면 보호'에서 'SSH 잠그지 않음'의 위험에 동의해야 합니다.",
        "To use SSH without a screen lock, you must accept the risk of 'Never lock SSH' under 'Lock & screen protection' below.",
    ))
    SoftButton({
        runCatching { context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS)) }
            .onFailure { fail(tr("시스템 설정을 열 수 없습니다.", "Could not open system settings.")) }
    }) { Text(tr("화면 잠금 설정 열기", "Open screen lock settings")) }
}

/** 잠긴 동안 SSH 명령과 결과 자리에 보이는 것 */
@Composable
fun LockedBlock(vm: ChatViewModel) = Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    Hint(tr("SSH 잠김 · 명령과 결과를 가렸습니다.", "SSH is locked · commands and results are hidden."))
    SoftButton(vm::unlock) { Text(tr("인증하고 보기", "Verify to show")) }
}

/** 앱 전체를 덮는 잠금 화면. 열려 있던 창까지 가리도록 가장 위에 새 창으로도 띄운다. */
@Composable
fun LockScreen(vm: ChatViewModel) {
    val activity = LocalActivity.current
    val leave: () -> Unit = { activity?.moveTaskToBack(true) }
    BackHandler(onBack = leave)
    LockFace(vm)
    Dialog(leave, DialogProperties(dismissOnClickOutside = false, usePlatformDefaultWidth = false, decorFitsSystemWindows = false, securePolicy = securePolicy(vm))) {
        LockFace(vm)
    }
    // 잠길 때마다 앱이 화면에 나온 뒤 한 번은 스스로 묻는다. 취소하면 버튼을 누를 때까지 기다린다.
    var shown by remember { mutableStateOf(false) }
    LifecycleResumeEffect(vm) {
        shown = true
        onPauseOrDispose {}
    }
    LaunchedEffect(shown) { if (shown) vm.unlock() }
}

@Composable
private fun LockFace(vm: ChatViewModel) = Box(
    Modifier.fillMaxSize().background(Palette.Background).pointerInput(Unit) {},
    contentAlignment = Alignment.Center,
) {
    Column(Modifier.padding(24.dp), Arrangement.spacedBy(18.dp), Alignment.CenterHorizontally) {
        Icon(Icons.Rounded.Lock, null, tint = Palette.Muted)
        Text(tr("Nodus 잠김", "Nodus is locked"), fontSize = 18.sp, color = Palette.Text)
        PrimaryButton(vm::unlock) { Text(tr("잠금 해제", "Unlock")) }
    }
}

/**
 * 키 입력 화면이나 SSH 내용이 보이는 동안 화면 캡처를 막는다. 최근 앱 목록의 미리보기도 비워진다.
 * 대화상자는 창이 따로라서 [securePolicy]로 각각 막는다.
 */
@Composable
fun CaptureGuard(vm: ChatViewModel) {
    val window = LocalActivity.current?.window ?: return
    val messages = vm.current.messages
    val hasSsh = remember(messages) { messages.any { message ->
        message.content.startsWith(Ssh.PREFIX) || SSH_BLOCK in message.content || message.parallel?.pieces.orEmpty().any { it.showsSsh }
    } }
    val hide = vm.lock.rules.blockCapture && (
        hasSsh || vm.lock.appCovered || vm.keyMissing || vm.screen == Screen.SETTINGS || vm.screen == Screen.SSH_LOG ||
            vm.approval != null || vm.github.sheetOpen
        )
    SideEffect {
        if (hide) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
}
