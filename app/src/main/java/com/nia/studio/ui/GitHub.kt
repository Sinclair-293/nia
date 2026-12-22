package com.nia.studio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.nia.studio.ChatViewModel
import com.nia.studio.PushDraft
import com.nia.studio.Screen
import com.nia.studio.logic.lineCount
import com.nia.studio.logic.normalizeRepo
import com.nia.studio.logic.searchPaths

private val buttonShape = RoundedCornerShape(4.dp)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GitHubSheet(vm: ChatViewModel) {
    val github = vm.github
    val s = vm.settings
    val sheetShape = RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp)
    ModalBottomSheet(
        onDismissRequest = github::closeSheet,
        modifier = Modifier.border(1.dp, Palette.Border, sheetShape),
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = sheetShape,
        containerColor = Palette.Background,
        dragHandle = null,
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.85f).imePadding().padding(horizontal = 8.dp)) {
            if (!github.configured) {
                Text("설정에서 GitHub 토큰과 저장소를 먼저 입력하세요.", Modifier.padding(vertical = 12.dp), fontSize = 13.sp)
                Button({
                    github.closeSheet()
                    vm.screen = Screen.SETTINGS
                }, shape = buttonShape, colors = filledColors()) { Text("설정 열기") }
                return@ModalBottomSheet
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${s.githubRepo} @ ${s.githubBranch}",
                    Modifier.weight(1f),
                    fontFamily = JetBrainsMono,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (github.loading) Text("불러오는 중", fontSize = 11.sp, color = Palette.Muted)
                SmallIcon(Icons.Rounded.Refresh, "파일 목록 새로고침", enabled = !github.loading, onClick = github::refresh)
            }
            var query by remember { mutableStateOf("") }
            val results = remember(github.paths, query) { searchPaths(github.paths, query) }
            CompactTextField(
                query,
                { query = it },
                "파일 검색 (${results.size}/${github.paths.size})",
                Modifier.fillMaxWidth().padding(bottom = 4.dp),
                singleLine = true,
            )
            github.error?.let { Text(it, Modifier.padding(vertical = 4.dp), color = Palette.Error, fontSize = 12.sp) }
            if (github.truncated) {
                Text(
                    "저장소가 커서 일부 파일만 보입니다. 없는 파일은 전체 경로를 입력해 여세요.",
                    Modifier.padding(vertical = 4.dp),
                    fontSize = 11.sp,
                    color = Palette.Muted,
                )
            }
            HorizontalDivider()
            LazyColumn(Modifier.weight(1f)) {
                val typed = query.trim()
                if (github.truncated && typed.isNotEmpty() && typed !in github.paths) {
                    item(key = "typed:$typed") { RepoRow(vm, typed) }
                }
                if (results.isEmpty() && !github.loading && github.error == null) {
                    item {
                        Text(
                            if (github.paths.isEmpty()) "파일이 없습니다." else "검색 결과가 없습니다.",
                            Modifier.padding(8.dp),
                            fontSize = 12.sp,
                            color = Palette.Muted,
                        )
                    }
                }
                items(results, key = { it }) { RepoRow(vm, it) }
            }
        }
    }
}

/** 누르면 바로 읽어 오고, 다 읽으면 두 동작을 고를 수 있다. */
@Composable
private fun RepoRow(vm: ChatViewModel, path: String) {
    val github = vm.github
    val selected = github.selected == path
    Column(Modifier.fillMaxWidth().background(if (selected) Palette.Selected else Color.Transparent)) {
        Column(
            Modifier.fillMaxWidth().clickable { github.select(if (selected) null else path) }.padding(horizontal = 6.dp, vertical = 6.dp),
        ) {
            Text(path.substringAfterLast('/'), fontSize = 13.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if ('/' in path) {
                Text(
                    path.substringBeforeLast('/'),
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.StartEllipsis,
                    color = Palette.Muted,
                )
            }
        }
        if (!selected) return@Column
        val file = github.file
        val error = github.fileError
        Text(
            when {
                error != null -> error
                file != null -> "${lineCount(file.text)}줄 · sha ${file.link.sha.take(7)}"
                else -> "읽는 중"
            },
            Modifier.padding(horizontal = 6.dp),
            fontFamily = JetBrainsMono,
            fontSize = 11.sp,
            color = if (error != null) Palette.Error else Palette.Muted,
        )
        if (error == null) {
            Row(Modifier.padding(horizontal = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button({ file?.let(vm::openRepoFile) }, enabled = file != null, shape = buttonShape, colors = filledColors()) {
                    Text("Artifacts에서 열기", fontSize = 12.sp, maxLines = 1)
                }
                OutlinedButton(
                    { file?.let(vm::askAboutRepoFile) },
                    Modifier.weight(1f, fill = false),
                    enabled = file != null && !vm.attaching,
                    shape = buttonShape,
                ) { Text("이 파일 컨텍스트로 AI 질문", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
    }
}

@Composable
fun PushDialog(vm: ChatViewModel, draft: PushDraft) {
    val github = vm.github
    val question = draft.question
    AlertDialog(
        onDismissRequest = github::cancelPush,
        // 기본 너비는 폰에서 긴 경로를 보기에 좁다.
        modifier = Modifier.padding(horizontal = 12.dp).widthIn(max = 520.dp).fillMaxWidth().dialogBorder(),
        properties = DialogProperties(usePlatformDefaultWidth = false),
        shape = RoundedCornerShape(6.dp),
        title = { Text("GitHub Push", fontSize = 16.sp) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("${draft.repo} @ ${draft.branch}", fontFamily = JetBrainsMono, fontSize = 12.sp)
                // 저장소에서 연 파일은 sha가 그 경로에 묶여 있어 바꿀 수 없다.
                val fixed = draft.artifact.link != null
                DialogField(if (fixed) "파일 경로 (고정)" else "파일 경로", draft.path, draft::changePath, draft.busy || fixed, singleLine = true)
                DialogField("커밋 메시지", draft.message, { draft.message = it }, draft.busy, singleLine = false)
                question?.let { Text(it, fontSize = 13.sp, color = Palette.Error) }
                draft.error?.let { Text(it, fontSize = 13.sp, color = Palette.Error) }
                if (draft.conflict) {
                    TextButton({ github.discardForLatest(vm::replaceWithLatest) }, enabled = !draft.busy) {
                        Text("내 수정본을 버리고 최신 파일 열기")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(github::confirmPush, enabled = !draft.busy) {
                Text(
                    if (draft.busy) "푸시 중" else if (question != null) "덮어쓰기" else "커밋 및 푸시",
                    color = if (question != null && !draft.busy) Palette.Error else Color.Unspecified,
                )
            }
        },
        dismissButton = { TextButton(github::cancelPush, enabled = !draft.busy) { Text("취소") } },
    )
}

@Composable
private fun DialogField(label: String, value: String, onChange: (String) -> Unit, readOnly: Boolean, singleLine: Boolean) {
    Column {
        Text(label, fontSize = 11.sp, color = Palette.Muted)
        CompactTextField(
            value,
            onChange,
            "",
            Modifier.fillMaxWidth().semantics { contentDescription = label },
            singleLine = singleLine,
            readOnly = readOnly,
        )
    }
}

@Composable
fun GitHubForm(vm: ChatViewModel) {
    val s = vm.settings
    val github = vm.github
    var token by remember { mutableStateOf("") }
    var repo by remember { mutableStateOf(s.githubRepo) }
    var branch by remember { mutableStateOf(s.githubBranch) }
    var invalid by remember { mutableStateOf<String?>(null) }
    val hasToken = s.githubToken.isNotBlank()

    OutlinedTextField(
        token,
        { token = it },
        Modifier.fillMaxWidth(),
        label = { Text(if (hasToken) "토큰 등록됨 (…${s.githubToken.takeLast(4)}) · 바꿀 때만 입력" else "Personal Access Token") },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(repo, { repo = it }, Modifier.weight(3f), label = { Text("저장소 (owner/repo)") }, singleLine = true)
        OutlinedTextField(branch, { branch = it }, Modifier.weight(2f), label = { Text("브랜치") }, singleLine = true)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton({
            val name = normalizeRepo(repo)
            invalid = when {
                !hasToken && token.isBlank() -> "토큰을 입력하세요."
                name == null -> "저장소를 owner/repo 형식으로 입력하세요."
                else -> null
            }
            if (invalid == null && name != null) {
                repo = name
                branch = branch.trim().ifEmpty { "main" }
                vm.saveGitHub(token.trim().ifEmpty { s.githubToken }, name, branch)
                token = ""
            }
        }, enabled = !github.loading) { Text("저장 및 연결 확인") }
        if (hasToken) OutlinedButton({ vm.saveGitHub("", s.githubRepo, s.githubBranch) }) { Text("토큰 삭제") }
    }
    val error = invalid ?: github.error
    when {
        error != null -> Text(error, color = Palette.Error, fontSize = 12.sp)
        github.loading -> Text("확인 중", fontSize = 12.sp, color = Palette.Muted)
        github.loadedFrom != null -> Text("연결됨 · 파일 ${github.paths.size}개", fontSize = 12.sp, color = Palette.Muted)
    }
    Text(
        "토큰은 이 저장소 하나만 선택한 fine-grained 토큰에 Contents: Read and write 권한만 주는 것이 안전합니다. 이 기기의 앱 저장소에만 저장됩니다.",
        fontSize = 12.sp,
        lineHeight = 17.sp,
        color = Palette.Muted,
    )
}
