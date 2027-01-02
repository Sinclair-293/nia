package com.nodus.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.key
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import com.nodus.app.ChatViewModel
import com.nodus.app.Screen
import com.nodus.app.logic.lineCount
import com.nodus.app.logic.normalizeRepo
import com.nodus.app.logic.searchPaths
import com.nodus.app.plural
import com.nodus.app.state.PushDraft
import com.nodus.app.tr

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GitHubSheet(vm: ChatViewModel) {
    val github = vm.github
    val s = vm.settings
    val sheetShape = RoundedCornerShape(topStart = Space.xl, topEnd = Space.xl)
    ModalBottomSheet(
        onDismissRequest = github::closeSheet,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = sheetShape,
        containerColor = Palette.Surface,
        dragHandle = null,
        properties = ModalBottomSheetProperties(securePolicy = securePolicy(vm)),
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(MOST).imePadding().padding(start = Space.l, end = Space.l, top = Space.l)) {
            if (!github.configured) {
                ErrorText(tr("GitHub 토큰과 저장소를 먼저 설정하세요.", "Set your GitHub token and repository first."), Modifier.padding(vertical = Space.l))
                PrimaryButton({
                    github.closeSheet()
                    vm.screen = Screen.SETTINGS
                }) { Text(tr("설정 열기", "Open Settings")) }
                return@ModalBottomSheet
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    ModelName(s.githubRepo, size = TextSize.lead)
                    Meta(if (github.loading) tr("불러오는 중", "Loading") else s.githubBranch)
                }
                SmallIcon(Glyphs.Refresh, tr("파일 목록 새로고침", "Refresh file list"), enabled = !github.loading, onClick = github::refresh)
            }
            var query by remember { mutableStateOf("") }
            val results = remember(github.paths, query) { searchPaths(github.paths, query) }
            CompactTextField(
                query,
                { query = it },
                tr("파일 검색 (${results.size}/${github.paths.size})", "Search files (${results.size}/${github.paths.size})"),
                Modifier.fillMaxWidth().padding(vertical = Space.m),
                singleLine = true,
            )
            github.error?.let { ErrorText(it, Modifier.padding(vertical = Space.s)) }
            if (github.truncated) {
                Text(
                    tr(
                        "저장소가 커서 일부 파일만 표시됩니다. 목록에 없으면 전체 경로를 입력하세요.",
                        "The repository is large, so only some files are shown. If a file is missing, enter its full path.",
                    ),
                    Modifier.padding(vertical = Space.s),
                    fontSize = TextSize.small,
                    color = Palette.Muted,
                )
            }
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = Space.l)) {
                val typed = query.trim()
                if (github.truncated && typed.isNotEmpty() && typed !in github.paths) {
                    // 저장소의 경로는 어떤 글이든 될 수 있어 key를 글자로 두지 않는다.
                    item(key = 0) { RepoRow(vm, typed) }
                }
                if (results.isEmpty() && !github.loading && github.error == null) {
                    item {
                        Text(
                            if (github.paths.isEmpty()) tr("파일 없음", "No files") else tr("검색 결과 없음", "No results"),
                            Modifier.padding(Space.l),
                            fontSize = TextSize.body,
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
    Column(Modifier.fillMaxWidth().clip(ControlShape).background(if (selected) Palette.Selected else Color.Transparent)) {
        Column(
            Modifier.fillMaxWidth().clickable { github.select(if (selected) null else path) }.padding(horizontal = Space.l, vertical = Space.m),
            verticalArrangement = Arrangement.spacedBy(Space.xxs),
        ) {
            Text(path.substringAfterLast('/'), fontFamily = JetBrainsMono, fontWeight = FontWeight.Medium, fontSize = TextSize.body, lineHeight = TextSize.body.tight, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if ('/' in path) {
                Text(
                    path.substringBeforeLast('/'),
                    fontFamily = JetBrainsMono,
                    fontSize = TextSize.small,
                    lineHeight = TextSize.small.tight,
                    maxLines = 1,
                    overflow = TextOverflow.StartEllipsis,
                    color = if (selected) Palette.Muted else Palette.Faint,
                )
            }
        }
        if (!selected) return@Column
        val file = github.file
        val error = github.fileError
        val inset = Modifier.padding(horizontal = Space.l)
        if (error != null) ErrorText(error, inset.padding(bottom = Space.l))
        else Meta(file?.let { tr(
            "${lineCount(it.text)}줄 · sha ${it.link.sha.take(7)}",
            "${plural(lineCount(it.text), "line")} · sha ${it.link.sha.take(7)}",
        ) } ?: tr("읽는 중", "Reading"), inset, strong = true)
        if (error == null) {
            Row(inset.padding(vertical = Space.m), horizontalArrangement = Arrangement.spacedBy(Space.m)) {
                PrimaryButton({ file?.let(vm::openRepoFile) }, enabled = file != null) {
                    Text(tr("Artifacts에서 열기", "Open in Artifacts"), fontSize = TextSize.body, maxLines = 1)
                }
                SoftButton(
                    { file?.let(vm::askAboutRepoFile) },
                    Modifier.weight(1f, fill = false),
                    enabled = file != null && !vm.attaching,
                ) { Text(tr("이 파일로 AI 질문", "Ask AI about this file"), fontSize = TextSize.body, maxLines = 1, overflow = TextOverflow.Ellipsis) }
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
        modifier = Modifier.wideDialog(),
        properties = WideDialog,
        shape = DialogShape,
        title = { Text("GitHub Push") },
        text = {
            // S24+ 가로 화면에서는 다 들어가지 않는다. 스크롤이 없으면 덮어쓰기 경고가 눌려 보이지 않는다.
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.l)) {
                // 덮어쓰기 확인과 오류는 스크롤하지 않아도 먼저 보이게 위에 둔다.
                question?.let { ErrorText(it) }
                draft.error?.let { ErrorText(it) }
                Text("${draft.repo} @ ${draft.branch}", fontFamily = JetBrainsMono, fontSize = TextSize.small)
                // 저장소에서 연 파일은 sha가 그 경로에 묶여 있어 바꿀 수 없다.
                val fixed = draft.artifact.link != null
                DialogField(if (fixed) tr("파일 경로 (고정)", "File path (fixed)") else tr(
                    "파일 경로",
                    "File path",
                ), draft.path, draft::changePath, draft.busy || fixed, singleLine = true)
                DialogField(tr("커밋 메시지", "Commit message"), draft.message, { draft.message = it }, draft.busy, singleLine = false)
                if (draft.conflict) {
                    TextButton({ github.discardForLatest(vm::replaceWithLatest) }, enabled = !draft.busy) {
                        Text(tr("수정본을 버리고 최신 파일 열기", "Discard edits and open the latest file"))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(github::confirmPush, enabled = !draft.busy) {
                Text(
                    if (draft.busy) tr("푸시 중", "Pushing") else if (question != null) tr("덮어쓰기", "Overwrite") else tr("커밋 및 푸시", "Commit and push"),
                    color = if (question != null && !draft.busy) Palette.Error else Color.Unspecified,
                )
            }
        },
        dismissButton = { TextButton(github::cancelPush, enabled = !draft.busy) { Text(tr("취소", "Cancel")) } },
    )
}

@Composable
private fun DialogField(label: String, value: String, onChange: (String) -> Unit, readOnly: Boolean, singleLine: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(Space.s)) {
        Text(label, fontSize = TextSize.small, color = Palette.Muted)
        CompactTextField(
            value,
            onChange,
            "",
            Modifier.fillMaxWidth().semantics { contentDescription = label },
            singleLine = singleLine,
            readOnly = readOnly,
            mono = true,
            color = Palette.Button,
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

    Field(
        token,
        { token = it },
        Modifier.fillMaxWidth(),
        label = { Text(if (hasToken) tr(
            "토큰 등록됨 (…${s.githubToken.takeLast(4)}) · 변경 시에만 입력",
            "Token …${s.githubToken.takeLast(4)} · enter to change",
        ) else "Personal Access Token") },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        // 비밀번호 칸으로 알려야 키보드가 토큰을 학습하거나 추천 단어로 보이지 않는다.
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(Space.m)) {
        Field(repo, { repo = it }, Modifier.weight(LONG), label = { Text(tr("저장소 (owner/repo)", "owner/repo")) }, singleLine = true)
        Field(branch, { branch = it }, Modifier.weight(SHORT), label = { Text(tr("브랜치", "Branch")) }, singleLine = true)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(Space.m)) {
        SoftButton({
            val name = normalizeRepo(repo)
            invalid = when {
                !hasToken && token.isBlank() -> tr("토큰을 입력하세요.", "Enter a token.")
                name == null -> tr("저장소는 owner/repo 형식으로 입력하세요.", "Enter the repository as owner/repo.")
                else -> null
            }
            if (invalid == null && name != null) {
                repo = name
                branch = branch.trim().ifEmpty { "main" }
                vm.saveGitHub(token.trim().ifEmpty { s.githubToken }, name, branch)
                token = ""
            }
        }, enabled = !github.loading) { Text(tr("저장 및 연결 확인", "Save and test")) }
        if (hasToken) SoftButton({ vm.saveGitHub("", s.githubRepo, s.githubBranch) }) { Text(tr("토큰 삭제", "Delete token")) }
    }
    val error = invalid ?: github.error
    when {
        error != null -> ErrorText(error)
        github.loading -> Text(tr("확인 중", "Checking"), fontSize = TextSize.small, color = Palette.Muted)
        github.loadedFrom != null -> Meta(tr("연결됨 · 파일 ${github.paths.size}개", "Connected · ${plural(github.paths.size, "file")}"), strong = true)
    }
    Text(
        tr(
            "fine-grained 토큰에 이 저장소 하나와 Contents: Read and write 권한만 부여하는 것을 권장합니다. 토큰은 이 기기에만 저장됩니다.",
            "We recommend a fine-grained token limited to this one repository with only the Contents: Read and write permission. The token is stored only on this device.",
        ),
        fontSize = TextSize.small,
        lineHeight = TextSize.small.reading,
        color = Palette.Faint,
    )
}
