package com.nodus.app.ui

import android.webkit.ConsoleMessage
import android.webkit.WebView
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.nodus.app.ChatViewModel
import com.nodus.app.data.saveToDownloads
import com.nodus.app.logic.ArtifactPreview
import com.nodus.app.logic.artifactFileName
import com.nodus.app.logic.codeLines
import com.nodus.app.logic.hasMachineCode
import com.nodus.app.logic.hiddenCount
import com.nodus.app.logic.revealHidden
import com.nodus.app.logic.sandboxOrigin
import com.nodus.app.logic.takeWhole
import com.nodus.app.state.ArtifactState
import com.nodus.app.tr
import java.time.LocalDateTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class ArtifactTab(private val ko: String, private val en: String) {
    VIEW("코드 보기", "View"),
    EDIT("직접 편집", "Edit"),
    PREVIEW("웹/3D 미리보기", "Web/3D preview"),
    CONSOLE("콘솔 실행", "Console");

    val label: String get() = tr(ko, en)
}

@Composable
fun ArtifactScreen(vm: ChatViewModel, state: ArtifactState) {
    BackHandler(onBack = vm::closeArtifact)
    val document = remember(state.code) { ArtifactPreview.document(state.language, state.code) }
    // AI가 쓴 코드는 인터넷에 연결할 수 있으므로 사용자가 미리보기나 콘솔을 누르기 전에는 실행하지 않는다.
    var tab by remember(state) { mutableStateOf(ArtifactTab.VIEW) }
    var reload by remember(state) { mutableIntStateOf(0) }
    var hideMachineCode by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val runner = remember(state) { ConsoleRunner(context, state.storageKey) }
    val copy = rememberCopy()
    val save = rememberSave()
    val focus = LocalFocusManager.current
    LaunchedEffect(tab) {
        if (tab != ArtifactTab.EDIT) focus.clearFocus()
        if (tab == ArtifactTab.PREVIEW || tab == ArtifactTab.CONSOLE) vm.onSandboxUsed()
    }

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding()) {
            BoxWithConstraints {
                // S24+ 세로 폭에서는 글자 버튼까지 넣으면 제목이 보이지 않아 아래 줄로 내린다.
                val narrow = maxWidth < 480.dp
                val actions: @Composable () -> Unit = {
                    TextAction(tr("채팅에 첨부", "Attach to chat"), onClick = vm::attachArtifactToChat)
                    TextAction("GitHub Push", onClick = vm::pushArtifact)
                }
                Column {
                    Row(Modifier.height(52.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        SmallIcon(Icons.Rounded.Close, tr("닫기", "Close"), onClick = vm::closeArtifact)
                        Text(
                            state.title + if (state.modified) tr(" (수정됨)", " (edited)") else "",
                            Modifier.weight(1f).padding(horizontal = 8.dp),
                            fontFamily = JetBrainsMono,
                            fontWeight = FontWeight.Medium,
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!narrow) actions()
                        if (tab == ArtifactTab.PREVIEW && document != null) {
                            SmallIcon(Icons.Rounded.Refresh, tr("미리보기 새로고침", "Refresh preview")) { reload++ }
                        }
                        SmallIcon(Icons.Rounded.Download, tr("Download 폴더에 저장", "Save to Download folder")) {
                            save(state.link?.name ?: artifactFileName(state.language, LocalDateTime.now()), state.code)
                        }
                        SmallIcon(Icons.Rounded.ContentCopy, tr("코드 복사", "Copy code")) { copy(state.code) }
                    }
                    if (narrow) Row(Modifier.padding(start = 8.dp)) { actions() }
                }
            }
            Row(Modifier.fillMaxWidth()) {
                ArtifactTab.entries.forEach { item ->
                    Column(Modifier.weight(1f).clickable { tab = item }, horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            item.label,
                            Modifier.padding(horizontal = 2.dp, vertical = 12.dp),
                            autoSize = TextAutoSize.StepBased(8.sp, LocalLayout.current.actionSize, 0.5.sp),
                            lineHeight = 16.sp,
                            fontWeight = if (item == tab) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                            color = if (item == tab) Palette.Text else Palette.Faint,
                        )
                        Box(Modifier.fillMaxWidth().height(2.dp).background(if (item == tab) Palette.Highlight else Palette.Background))
                    }
                }
            }
            HorizontalDivider()
            val hidden = remember(state.code) { hiddenCount(state.code) }
            if (hidden > 0) HiddenWarning(hidden, Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
            Box(Modifier.weight(1f)) {
                ConsoleHost(runner)
                when (tab) {
                    ArtifactTab.VIEW -> CodeView(state, hideMachineCode) { hideMachineCode = it }
                    ArtifactTab.EDIT -> CodeEditor(state)
                    ArtifactTab.PREVIEW -> if (document != null) {
                        key(reload, document) { WebPreview(document, state.storageKey, dialogs = { !vm.stealth }) }
                    } else {
                        Box(Modifier.fillMaxSize().padding(24.dp), Alignment.Center) {
                            Text(
                                tr("미리보기 지원 형식: HTML, SVG, JavaScript(Three.js)", "Preview supports HTML, SVG, and JavaScript (Three.js)"),
                                textAlign = TextAlign.Center,
                                fontSize = 13.sp,
                                color = Palette.Muted,
                            )
                        }
                    }
                    ArtifactTab.CONSOLE -> ConsoleTab(state, runner, vm::analyzeArtifactError)
                }
            }
        }
    }
}

@Composable
private fun rememberSave(): (String, String) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val fail = LocalFail.current
    return { name, text ->
        scope.launch(Dispatchers.Main.immediate) {
            try {
                val saved = saveToDownloads(context, name, text)
                Toast.makeText(context, tr("Download/$saved 저장 완료", "Saved to Download/$saved"), Toast.LENGTH_SHORT).show()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(tr("저장 실패: ${e.message}", "Save failed: ${e.message}"))
            }
        }
    }
}

/** 이보다 긴 코드는 색 없이 먼저 보여주고, 색은 화면을 막지 않게 따로 계산해 넣는다. */
private const val COLOR_AT_ONCE = 20_000

@Composable
private fun CodeView(state: ArtifactState, hideMachineCode: Boolean, onHideMachineCode: (Boolean) -> Unit) {
    val hasMachineCode = remember(state.code) { hasMachineCode(state.code) }
    val hide = hasMachineCode && hideMachineCode
    val source = remember(state.code, hide) { codeLines(state.code, hide) }
    val text = remember(source) { expandTabs(revealHidden(source.joinToString("\n") { it.text }), state.language) }
    var lines by remember(text) {
        mutableStateOf(if (text.length <= COLOR_AT_ONCE) highlightLines(text, state.language) else text.split("\n").map(::AnnotatedString))
    }
    LaunchedEffect(text) {
        if (text.length > COLOR_AT_ONCE) lines = withContext(Dispatchers.Default) { highlightLines(text, state.language) }
    }
    Column(Modifier.fillMaxSize().background(Palette.Background)) {
        if (hasMachineCode) {
            Row(Modifier.padding(start = 8.dp)) {
                TextAction(if (hide) tr("기계어 보기", "Show machine code") else tr("기계어 숨기기", "Hide machine code")) { onHideMachineCode(!hide) }
            }
        }
        SelectionContainer {
            LazyColumn(Modifier.fillMaxSize().horizontalScroll(rememberScrollState()).padding(vertical = 10.dp)) {
                itemsIndexed(lines) { index, line ->
                    Row {
                        Text(
                            "${source[index].number}",
                            Modifier.width(48.dp).padding(end = 12.dp),
                            color = Palette.Faint,
                            fontFamily = JetBrainsMono,
                            fontSize = LocalLayout.current.codeSize,
                            lineHeight = LocalLayout.current.codeLine,
                            textAlign = TextAlign.End,
                        )
                        Text(
                            line,
                            Modifier.padding(end = 16.dp),
                            fontFamily = JetBrainsMono,
                            fontSize = LocalLayout.current.codeSize,
                            lineHeight = LocalLayout.current.codeLine,
                            softWrap = false,
                        )
                    }
                }
            }
        }
    }
}

private const val MAX_ERROR_LENGTH = 2_000

@Composable
private fun WebPreview(document: String, storageKey: String, dialogs: () -> Boolean) {
    val errors = remember { mutableStateListOf<String>() }
    var crashed by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        if (crashed) {
            Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                ErrorText(tr(
                    "미리보기가 응답하지 않아 종료되었습니다. 새로고침하면 다시 실행됩니다.",
                    "The preview stopped responding and was closed. Refresh to run it again.",
                ), Modifier.padding(24.dp))
            }
        } else {
            AndroidView(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                factory = { context ->
                    sandboxOrBlank(context, onFail = { crashed = true }) {
                        createSandbox(
                            context,
                            document,
                            sandboxOrigin(storageKey),
                            dialogs,
                            onConsole = { message ->
                                if (message.messageLevel() == ConsoleMessage.MessageLevel.ERROR && errors.size < 20) {
                                    errors += tr(
                                        "${takeWhole(message.message(), MAX_ERROR_LENGTH)} (줄 ${message.lineNumber()})",
                                        "${takeWhole(message.message(), MAX_ERROR_LENGTH)} (line ${message.lineNumber()})",
                                    )
                                }
                            },
                            onGone = { crashed = true },
                        )
                    }
                },
                onRelease = { (it as? WebView)?.destroy() },
            )
        }
        if (errors.isNotEmpty()) {
            HorizontalDivider()
            Column(
                Modifier.fillMaxWidth().heightIn(max = 120.dp).background(Palette.Surface)
                    .verticalScroll(rememberScrollState()).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                errors.forEach {
                    Text(it, color = Palette.Error, fontFamily = JetBrainsMono, fontSize = 11.sp, lineHeight = 16.sp)
                }
            }
        }
    }
}
