package com.nia.studio.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DrawerDefaults
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nia.studio.AlertAction
import com.nia.studio.ChatViewModel
import com.nia.studio.Screen
import com.nia.studio.data.ChatSession
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

@Composable
fun rememberCopy(): (String) -> Unit {
    val context = LocalContext.current
    return remember(context) {
        { text ->
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            // 복사 완료 알림은 시스템이 직접 띄운다. 약 50만 자가 넘으면 프로세스 간 전송 한도(1MB)에 걸려 예외가 난다.
            try {
                clipboard.setPrimaryClip(ClipData.newPlainText("api_connection", text))
            } catch (_: RuntimeException) {
                Toast.makeText(context, "너무 길어 복사할 수 없습니다. 파일로 저장하세요.", Toast.LENGTH_SHORT).show()
            }
        }
    }
}

/** 크레딧은 OpenRouter 웹에서만 충전할 수 있다. */
@Composable
fun rememberTopUp(): () -> Unit {
    val context = LocalContext.current
    return remember(context) {
        {
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://openrouter.ai/settings/credits")))
            }.onFailure { Toast.makeText(context, "브라우저를 열 수 없습니다", Toast.LENGTH_SHORT).show() }
        }
    }
}

@Composable
fun NiaApp(vm: ChatViewModel) {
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
                ModalDrawerSheet(Modifier.border(1.dp, Palette.Border, DrawerDefaults.shape)) { if (!wide) HistoryDrawer(vm, closeDrawer) }
            },
        ) {
            Row(Modifier.fillMaxSize().padding(end = if (wide && artifact != null) pane else 0.dp)) {
                if (wide && sidebar && artifact == null) {
                    Surface(Modifier.width(280.dp).fillMaxHeight(), color = Palette.Background) {
                        Box(Modifier.systemBarsPadding()) { HistoryDrawer(vm, close = {}) }
                    }
                    VerticalDivider()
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

    // 같은 창 위에 전체 화면으로 덮는다. Surface가 아래 화면으로 가는 터치를 막는다.
    when (vm.screen) {
        Screen.CHAT -> Unit
        Screen.SETTINGS -> SettingsScreen(vm)
        Screen.MEMORY -> MemoryScreen(vm)
    }

    val openTopUp = rememberTopUp()
    if (vm.stealth) {
        val activity = LocalActivity.current
        StealthScreen(onExit = { vm.stealth = false }, onBack = { activity?.moveTaskToBack(true) })
        return // 경고창이 위장 화면 위에 뜨지 않게 한다. 원래 화면으로 돌아가면 표시된다.
    }
    if (vm.github.sheetOpen) GitHubSheet(vm)
    vm.github.push?.let { PushDialog(vm, it) }
    vm.alert?.let { alert ->
        AlertDialog(
            onDismissRequest = { vm.alert = null },
            modifier = Modifier.dialogBorder(),
            confirmButton = { TextButton({ vm.alert = null }) { Text("확인") } },
            dismissButton = {
                when (alert.action) {
                    AlertAction.NONE -> Unit
                    AlertAction.SETTINGS -> if (vm.screen != Screen.SETTINGS) {
                        TextButton({
                            vm.alert = null
                            vm.closeArtifact()
                            vm.screen = Screen.SETTINGS
                        }) { Text("설정 열기") }
                    }
                    AlertAction.TOP_UP -> TextButton({
                        vm.alert = null
                        openTopUp()
                    }) { Text("충전 페이지 열기") }
                }
            },
            text = { Text(alert.message) },
        )
    }
}

@Composable
private fun HistoryDrawer(vm: ChatViewModel, close: () -> Unit) {
    var deleting by remember { mutableStateOf<ChatSession?>(null) }
    val exportJson = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) {
        if (it != null) vm.exportBackup(it, markdown = false)
    }
    val exportMarkdown = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/markdown")) {
        if (it != null) vm.exportBackup(it, markdown = true)
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) vm.importBackup(it)
    }
    val time = remember { SimpleDateFormat("M/d HH:mm", Locale.KOREA) }

    Column(Modifier.padding(8.dp)) {
        Button(
            onClick = {
                vm.newChat()
                close()
            },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(4.dp),
            colors = filledColors(),
        ) {
            Icon(Icons.Rounded.Add, null)
            Text("새 대화 시작", Modifier.padding(start = 6.dp))
        }
        LazyColumn(Modifier.weight(1f).padding(vertical = 4.dp)) {
            if (vm.sessions.isEmpty()) {
                item { Text("저장된 대화가 없습니다.", Modifier.padding(12.dp), color = Palette.Muted) }
            }
            items(vm.sessions, key = { it.id }) { session ->
                Surface(
                    color = if (session.id == vm.current.id) Palette.Selected else Color.Transparent,
                ) {
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            vm.openSession(session.id)
                            close()
                        }.padding(start = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                            Text(session.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
                            Text(
                                "${time.format(Date(session.updatedAt))} · ${session.model.substringAfter('/')}",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontSize = 11.sp,
                                color = Palette.Muted,
                            )
                        }
                        IconButton({ deleting = session }) {
                            Icon(Icons.Rounded.Delete, "대화 삭제", tint = Palette.Muted)
                        }
                    }
                }
            }
        }
        HorizontalDivider()
        Text("전체 백업 내보내기", Modifier.padding(top = 8.dp, start = 12.dp), fontSize = 12.sp, color = Palette.Muted)
        Row {
            TextButton({ exportJson.launch("nia-backup.json") }) { Text("JSON") }
            TextButton({ exportMarkdown.launch("nia-backup.md") }) { Text("Markdown") }
        }
        // 파일 관리자마다 JSON의 MIME 타입을 다르게 보고하므로 모든 파일을 허용하고 내용으로 검증한다.
        TextButton({ import.launch(arrayOf("*/*")) }) { Text("백업 불러오기 (JSON)") }
    }

    deleting?.let { session ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            modifier = Modifier.dialogBorder(),
            title = { Text("대화를 삭제할까요?") },
            text = { Text("\"${session.title}\" 대화가 영구 삭제됩니다.") },
            confirmButton = {
                TextButton({
                    vm.deleteSession(session.id)
                    deleting = null
                }) { Text("삭제", color = Palette.Error) }
            },
            dismissButton = { TextButton({ deleting = null }) { Text("취소") } },
        )
    }
}
