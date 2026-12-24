package com.nodus.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nodus.app.ChatViewModel
import com.nodus.app.Screen
import com.nodus.app.data.SshLogEntry
import com.nodus.app.logic.revealCommand
import com.nodus.app.tr
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 이 기기에서 실행한 SSH 명령의 기록 */
@Composable
fun SshLogScreen(vm: ChatViewModel) {
    val close = { vm.screen = Screen.SETTINGS }
    val entries = vm.sshLog.entries
    var clearing by remember { mutableStateOf(false) }
    BackHandler(onBack = close)
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(close) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, tr("뒤로", "Back")) }
                Text(tr("SSH 실행 기록", "SSH command log"), Modifier.weight(1f).padding(start = 4.dp), style = MaterialTheme.typography.titleLarge)
                if (entries.isNotEmpty()) TextAction(tr("모두 지우기", "Delete all"), color = Palette.Error) { clearing = true }
            }
            LazyColumn(
                Modifier.widthIn(max = 720.dp).fillMaxWidth(),
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item {
                    Hint(tr(
                        "이 기기에만 저장하며 최근 1,000개까지 남습니다. 출력은 저장하지 않고, 명령 속의 비밀 값은 찾은 것만 가립니다. 임시 대화의 명령은 기록하지 않습니다. 기록을 지워도 대화에 남은 명령과 출력은 지워지지 않습니다.",
                        "Stored only on this device, up to the latest 1,000. Output is not stored, and only the secrets that were found in commands are masked. Commands from temporary chats are not logged. Deleting the log does not delete commands and output that remain in your chats.",
                    ))
                }
                if (vm.lock.sshCovered) item { LockedBlock(vm) }
                else if (entries.isEmpty()) item { Text(tr("기록이 없습니다.", "Nothing logged yet."), color = Palette.Muted, fontSize = 14.sp) }
                else items(entries, key = { it.id }) { Entry(it) }
            }
        }
    }
    if (clearing && !vm.covered) AlertDialog(
        onDismissRequest = { clearing = false },
        modifier = Modifier.dialogBorder(),
        shape = DialogShape,
        title = { Text(tr("기록을 모두 지울까요?", "Delete the whole log?")) },
        text = { Text(tr("되돌릴 수 없습니다. 서버의 접속 기록은 지워지지 않습니다.", "This cannot be undone. The server's own logs are not affected.")) },
        confirmButton = {
            TextButton({
                clearing = false
                vm.sshLog.clear()
            }) { Text(tr("모두 지우기", "Delete all"), color = Palette.Error) }
        },
        dismissButton = { TextButton({ clearing = false }) { Text(tr("취소", "Cancel")) } },
    )
}

@Composable
private fun Entry(entry: SshLogEntry) = Column(Modifier.fillMaxWidth().card().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
    val time = remember(entry.time) { SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(entry.time)) }
    val code = entry.code?.let { tr("종료 코드 $it", "Exit code $it") } ?: tr("종료 코드 없음 (중단되었거나 실행 중)", "No exit code (stopped or still running)")
    Meta("$time · ${entry.server}", maxLines = 3)
    if (entry.auto) ErrorText(tr("묻지 않고 자동 실행", "Ran automatically without asking"))
    Text(remember(entry.command) { revealCommand(entry.command) }, fontFamily = JetBrainsMono, fontSize = 13.sp, lineHeight = 19.sp, color = Palette.Text)
    Meta(code, maxLines = 2, strong = true)
}
