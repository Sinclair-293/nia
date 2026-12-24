package com.nodus.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.key
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nodus.app.ChatViewModel
import com.nodus.app.data.Backup
import com.nodus.app.data.ChatSession
import com.nodus.app.logic.hasSsh
import com.nodus.app.logic.searchSessions
import com.nodus.app.logic.searchSnippet
import com.nodus.app.tr
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 대화 목록. 폰에서는 서랍으로, 넓은 화면에서는 왼쪽에 보인다. */
@Composable
fun HistoryPanel(vm: ChatViewModel, close: () -> Unit) {
    var deleting by remember { mutableStateOf<ChatSession?>(null) }
    var renaming by remember { mutableStateOf<ChatSession?>(null) }
    var query by remember { mutableStateOf("") }
    // 답변을 받는 동안 목록이 계속 바뀌므로 본문 검색은 다른 스레드에서 한다.
    val found by produceState(vm.sessions, vm.sessions, query, vm.sshCovered) {
        val all = vm.sessions
        val hideSsh = vm.sshCovered
        val matched = if (query.isBlank()) all else withContext(Dispatchers.Default) { searchSessions(all, query, hideSsh) }
        value = matched.sortedByDescending { it.pinned }
    }

    Column(Modifier.padding(horizontal = 14.dp, vertical = 16.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PrimaryButton(
                onClick = {
                    vm.newChat()
                    close()
                },
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Rounded.Add, null, Modifier.size(20.dp))
                Text(tr("새 대화", "New chat"), Modifier.padding(start = 8.dp))
            }
            SoftButton({
                vm.newChat(temporary = true)
                close()
            }) { Text(tr("임시 대화", "Temporary")) }
        }
        CompactTextField(query, { query = it }, tr("대화 검색", "Search chats"), Modifier.fillMaxWidth().padding(top = 10.dp), singleLine = true)
        LazyColumn(Modifier.weight(1f).padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (found.isEmpty()) {
                item { Text(if (query.isBlank()) tr(
                    "저장된 대화 없음",
                    "No saved chats",
                ) else tr("검색 결과 없음", "No results"), Modifier.padding(12.dp), color = Palette.Muted) }
            }
            items(found, key = { it.id }) { session ->
                SessionRow(
                    session,
                    query,
                    hideSsh = vm.sshCovered,
                    selected = session.id == vm.current.id,
                    onOpen = {
                        vm.openSession(session.id)
                        close()
                    },
                ) { SessionMenu(vm, session, onRename = { renaming = session }, onDelete = { deleting = session }) }
            }
        }
        HorizontalDivider()
        BackupButtons(vm)
    }

    renaming?.let { session ->
        EditDialog(tr("이름 변경", "Rename"), session.title, { renaming = null }, { vm.renameSession(session.id, it) }) { value, onChange ->
            CompactTextField(value, onChange, tr("대화 이름", "Chat name"), Modifier.fillMaxWidth(), singleLine = true, color = Palette.Button)
        }
    }
    deleting?.let { session -> DeleteDialog(session.title, { deleting = null }) { vm.deleteSession(session.id) } }
}

/**
 * @param query 검색 중이면 제목 아래에 찾은 부분을 보여 준다.
 * @param hideSsh 잠겨 있어 찾은 부분에 SSH 명령과 출력을 보이면 안 되는지
 */
@Composable
private fun SessionRow(session: ChatSession, query: String, hideSsh: Boolean, selected: Boolean, onOpen: () -> Unit, menu: @Composable () -> Unit) {
    val time = remember { SimpleDateFormat("M/d HH:mm", Locale.KOREA) }
    Surface(color = if (selected) Palette.Selected else Color.Transparent, shape = ControlShape) {
        Row(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                val snippet = remember(session.id, query, hideSsh) { if (query.isBlank()) null else searchSnippet(session, query, hideSsh) }
                Text(session.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                snippet?.let { Text(it, fontSize = 12.sp, lineHeight = 17.sp, maxLines = 2, color = Palette.Muted) }
                Meta(
                    (if (session.temporary) tr(
                        "임시 · ",
                        "Temporary · ",
                    ) else "") + "${time.format(Date(session.updatedAt))} · ${session.model.substringAfter('/')}",
                    strong = selected,
                )
            }
            if (session.pinned) Icon(Icons.Rounded.PushPin, tr("고정됨", "Pinned"), Modifier.size(14.dp), tint = Palette.Highlight)
            menu()
        }
    }
}

@Composable
private fun SessionMenu(vm: ChatViewModel, session: ChatSession, onRename: () -> Unit, onDelete: () -> Unit) {
    val share = rememberShare()
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton({ open = true }) {
            Icon(Icons.Rounded.MoreVert, tr("대화 메뉴", "Chat menu"), Modifier.size(20.dp), tint = Palette.Faint)
        }
        Menu(open, { open = false }) {
            @Composable
            fun entry(label: String, color: Color = Palette.Text, action: () -> Unit) = MenuItem(label, color = color) {
                open = false
                action()
            }
            if (!session.temporary) entry(if (session.pinned) tr("고정 해제", "Unpin") else tr("고정", "Pin")) { vm.togglePin(session.id) }
            entry(tr("이름 변경", "Rename"), action = onRename)
            entry(tr("공유", "Share")) { vm.revealSsh(session.hasSsh) { share(Backup.exportMarkdown(listOf(session))) } }
            entry(tr("삭제", "Delete"), Palette.Error, onDelete)
        }
    }
}

@Composable
private fun BackupButtons(vm: ChatViewModel) {
    val exportJson = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) {
        if (it != null) vm.exportBackup(it, markdown = false)
    }
    val exportMarkdown = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/markdown")) {
        if (it != null) vm.exportBackup(it, markdown = true)
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) vm.importBackup(it)
    }
    fun export(launch: () -> Unit) = vm.revealSsh(vm.sessions.any { it.hasSsh }, launch)
    Text(tr("전체 백업", "Back up all"), Modifier.padding(top = 14.dp, start = 12.dp), fontSize = 12.sp, color = Palette.Faint)
    Row {
        TextButton({ export { exportJson.launch("nodus-backup.json") } }) { Text(tr("JSON 저장", "Save JSON")) }
        TextButton({ export { exportMarkdown.launch("nodus-backup.md") } }) { Text(tr("Markdown 저장", "Save Markdown")) }
    }
    // 파일 관리자마다 JSON의 MIME 타입을 다르게 보고하므로 모든 파일을 허용하고 내용으로 검증한다.
    TextButton({ import.launch(arrayOf("*/*")) }) { Text(tr("JSON 백업 불러오기", "Import JSON backup")) }
}

@Composable
private fun DeleteDialog(title: String, onDismiss: () -> Unit, onDelete: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    modifier = Modifier.dialogBorder(),
    shape = DialogShape,
    title = { Text(tr("대화를 삭제할까요?", "Delete this chat?")) },
    text = { Text(tr("\"$title\" 대화는 삭제 후 복구할 수 없습니다.", "\"$title\" cannot be recovered after it is deleted.")) },
    confirmButton = {
        TextButton({
            onDelete()
            onDismiss()
        }) { Text(tr("삭제", "Delete"), color = Palette.Error) }
    },
    dismissButton = { TextButton(onDismiss) { Text(tr("취소", "Cancel")) } },
)
