package com.nodus.app.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nodus.app.Alert
import com.nodus.app.AlertAction
import com.nodus.app.ChatViewModel
import com.nodus.app.Screen
import com.nodus.app.tr
import kotlinx.coroutines.launch

@Composable
fun NodusApp(vm: ChatViewModel) {
    val fail = remember(vm) { { message: String -> vm.alert = Alert(message) } }
    CompositionLocalProvider(LocalFail provides fail) {
        Workspace(vm)
        // 같은 창 위에 전체 화면으로 덮는다. Surface가 아래 화면으로 가는 터치를 막는다.
        when (vm.screen) {
            Screen.CHAT -> Unit
            Screen.SETTINGS -> SettingsScreen(vm)
            Screen.MEMORY -> MemoryScreen(vm)
            Screen.ABOUT -> AboutScreen(vm)
            Screen.SSH_LOG -> SshLogScreen(vm)
        }
        // 창과 경고가 위장 화면이나 잠금 화면 위에 뜨지 않게 한다. 원래 화면으로 돌아가면 표시된다.
        when {
            vm.stealth -> Stealth(vm)
            vm.lock.appCovered -> LockScreen(vm)
            else -> Dialogs(vm)
        }
        CaptureGuard(vm)
    }
}

/** 대화 목록, 채팅, Artifacts를 화면 크기에 맞게 놓는다. */
@Composable
private fun Workspace(vm: ChatViewModel) {
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val closeDrawer: () -> Unit = { scope.launch { drawer.close() } }

    val wide = LocalLayout.current == Layout.WIDE
    var sidebar by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(wide) { if (wide) drawer.snapTo(DrawerValue.Closed) }

    // 넓은 화면에서는 Artifacts가 오른쪽 절반을 쓰고 채팅은 왼쪽에 남는다.
    // 회전해도 편집 위치와 콘솔이 유지되도록 두 경우에 같은 컴포저블을 쓰고 크기만 바꾼다.
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val artifact = vm.artifact
        val pane = if (wide) maxWidth / 2 else maxWidth
        ModalNavigationDrawer(
            drawerState = drawer,
            gesturesEnabled = !wide,
            drawerContent = {
                ModalDrawerSheet { if (!wide) HistoryPanel(vm, closeDrawer) }
            },
        ) {
            Row(Modifier.fillMaxSize().padding(end = if (wide && artifact != null) pane else 0.dp)) {
                if (wide && sidebar && artifact == null) {
                    Surface(Modifier.width(300.dp).fillMaxHeight(), color = Palette.Surface) {
                        Box(Modifier.systemBarsPadding()) { HistoryPanel(vm, close = {}) }
                    }
                }
                Box(Modifier.weight(1f)) {
                    ChatScreen(vm, onMenu = {
                        if (!wide) scope.launch { drawer.open() }
                        else if (artifact != null) {
                            vm.closeArtifact()
                            sidebar = true
                        } else sidebar = !sidebar
                    })
                }
            }
        }
        BackHandler(enabled = drawer.isOpen, onBack = closeDrawer)
        if (artifact != null) {
            Row(Modifier.align(Alignment.CenterEnd).width(pane).fillMaxHeight()) {
                VerticalDivider(thickness = if (wide) 1.dp else 0.dp)
                ArtifactScreen(vm, artifact)
            }
        }
    }
}

@Composable
private fun Stealth(vm: ChatViewModel) {
    val activity = LocalActivity.current
    StealthScreen(showHint = !vm.stealthRestored, onExit = { vm.stealth = false }, onBack = { activity?.moveTaskToBack(true) })
}

@Composable
private fun Dialogs(vm: ChatViewModel) {
    if (vm.github.sheetOpen) GitHubSheet(vm)
    vm.github.push?.let { PushDialog(vm, it) }
    vm.approval?.let { ApprovalDialog(vm, it) }
    vm.parallelDraft?.let { ParallelDialog(vm, it) }
    vm.secretQuestion?.let { SecretDialog(vm, it) }
    vm.alert?.let { AlertBox(vm, it) }
}

@Composable
private fun AlertBox(vm: ChatViewModel, alert: Alert) {
    val openTopUp = rememberTopUp()
    AlertDialog(
        onDismissRequest = { vm.alert = null },
        modifier = Modifier.dialogBorder(),
        shape = DialogShape,
        confirmButton = { TextButton({ vm.alert = null }) { Text(tr("확인", "OK")) } },
        dismissButton = {
            when (alert.action) {
                AlertAction.NONE -> Unit
                AlertAction.SETTINGS -> if (vm.screen != Screen.SETTINGS) {
                    TextButton({
                        vm.alert = null
                        vm.closeArtifact()
                        vm.screen = Screen.SETTINGS
                    }) { Text(tr("설정 열기", "Open Settings")) }
                }
                AlertAction.TOP_UP -> TextButton({
                    vm.alert = null
                    openTopUp()
                }) { Text(tr("충전 페이지 열기", "Open top-up page")) }
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (alert.isError) ErrorText(alert.message) else Text(alert.message)
            }
        },
    )
}
