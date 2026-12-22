package com.nia.studio.ui

import android.os.Build
import android.webkit.ConsoleMessage
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.nia.studio.ArtifactState
import com.nia.studio.ChatViewModel
import com.nia.studio.data.saveToDownloads
import com.nia.studio.data.writeText
import com.nia.studio.logic.ArtifactPreview
import com.nia.studio.logic.artifactFileName
import java.time.LocalDateTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private enum class ArtifactTab(val label: String) {
    VIEW("코드 보기"),
    EDIT("직접 편집"),
    PREVIEW("웹/3D 미리보기"),
    CONSOLE("콘솔 실행"),
}

@Composable
fun ArtifactScreen(vm: ChatViewModel, state: ArtifactState) {
    BackHandler(onBack = vm::closeArtifact)
    val document = remember(state.code) { ArtifactPreview.document(state.language, state.code) }
    var tab by remember(state) { mutableStateOf(if (document != null) ArtifactTab.PREVIEW else ArtifactTab.VIEW) }
    var reload by remember(state) { mutableIntStateOf(0) }
    val context = LocalContext.current
    val runner = remember(state) { ConsoleRunner(context) }
    val copy = rememberCopy()
    val save = rememberSave()
    val focus = LocalFocusManager.current
    LaunchedEffect(tab) { if (tab != ArtifactTab.EDIT) focus.clearFocus() }

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding()) {
            Row(Modifier.height(40.dp), verticalAlignment = Alignment.CenterVertically) {
                SmallIcon(Icons.Rounded.Close, "닫기", onClick = vm::closeArtifact)
                Text(
                    state.title + if (state.modified) " (수정됨)" else "",
                    Modifier.weight(1f).padding(start = 4.dp),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                TextAction("채팅에 첨부", onClick = vm::attachArtifactToChat)
                TextAction("GitHub Push", onClick = vm::pushArtifact)
                if (tab == ArtifactTab.PREVIEW && document != null) {
                    SmallIcon(Icons.Rounded.Refresh, "미리보기 새로고침") { reload++ }
                }
                SmallIcon(Icons.Rounded.Download, "Download 폴더에 저장") {
                    save(state.link?.name ?: artifactFileName(state.language, LocalDateTime.now()), state.code)
                }
                SmallIcon(Icons.Rounded.ContentCopy, "코드 복사") { copy(state.code) }
            }
            Row(Modifier.fillMaxWidth()) {
                ArtifactTab.entries.forEach { item ->
                    Column(Modifier.weight(1f).clickable { tab = item }, horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            item.label,
                            Modifier.padding(vertical = 9.dp),
                            fontSize = 11.sp,
                            lineHeight = 14.sp,
                            maxLines = 1,
                            color = if (item == tab) Palette.Text else Palette.Muted,
                        )
                        Box(Modifier.fillMaxWidth().height(2.dp).background(if (item == tab) Palette.Blue else Palette.Background))
                    }
                }
            }
            HorizontalDivider()
            Box(Modifier.weight(1f)) {
                ConsoleHost(runner)
                when (tab) {
                    ArtifactTab.VIEW -> CodeView(state)
                    ArtifactTab.EDIT -> CodeEditor(state)
                    ArtifactTab.PREVIEW -> if (document != null) {
                        key(reload, document) { WebPreview(document) }
                    } else {
                        Box(Modifier.fillMaxSize().padding(24.dp), Alignment.Center) {
                            Text(
                                "HTML, SVG, JavaScript(Three.js) 코드만 미리 볼 수 있습니다.",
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

/** Android 9 이하는 저장소 권한이 필요하므로 대신 저장 위치 선택 창을 띄운다. */
@Composable
private fun rememberSave(): (String, String) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var waiting by remember { mutableStateOf("") }

    fun run(done: String, block: suspend () -> Unit) {
        scope.launch(Dispatchers.Main.immediate) {
            val message = try {
                block()
                done
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                "저장 실패: ${e.message}"
            }
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) {
        if (it != null) run("저장했습니다") { writeText(context, it, waiting) }
    }
    return { name, text ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            run("Download/$name 저장 완료") { saveToDownloads(context, name, text) }
        } else {
            waiting = text
            picker.launch(name)
        }
    }
}

@Composable
private fun CodeView(state: ArtifactState) {
    val lines = remember(state.code) {
        val styled = highlight(state.code, state.language)
        var start = 0
        state.code.split("\n").map { line ->
            styled.subSequence(start, start + line.length).also { start += line.length + 1 }
        }
    }
    SelectionContainer {
        LazyColumn(
            Modifier.fillMaxSize().background(Palette.Code).horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
        ) {
            itemsIndexed(lines) { index, line ->
                Row {
                    Text(
                        "${index + 1}",
                        Modifier.width(40.dp).padding(end = 6.dp),
                        color = Palette.Muted,
                        fontFamily = FontFamily.Monospace,
                        fontSize = LocalLayout.current.codeSize,
                        lineHeight = LocalLayout.current.codeLine,
                        textAlign = TextAlign.End,
                    )
                    Text(
                        line,
                        Modifier.padding(end = 16.dp),
                        fontFamily = FontFamily.Monospace,
                        fontSize = LocalLayout.current.codeSize,
                        lineHeight = LocalLayout.current.codeLine,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

@Composable
private fun WebPreview(document: String) {
    val errors = remember { mutableStateListOf<String>() }
    var crashed by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        if (crashed) {
            Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                Text("미리보기 프로세스가 종료되었습니다. 새로고침으로 다시 실행하세요.", color = Palette.Error, fontSize = 13.sp)
            }
        } else {
            AndroidView(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                factory = { context ->
                    createSandbox(
                        context,
                        document,
                        onConsole = { message ->
                            if (message.messageLevel() == ConsoleMessage.MessageLevel.ERROR && errors.size < 20) {
                                errors += "${message.message()} (줄 ${message.lineNumber()})"
                            }
                        },
                        onGone = { crashed = true },
                    )
                },
                onRelease = { it.destroy() },
            )
        }
        if (errors.isNotEmpty()) {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 120.dp).background(Palette.Surface)
                    .verticalScroll(rememberScrollState()).padding(6.dp),
            ) {
                errors.forEach {
                    Text(it, color = Palette.Error, fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 14.sp)
                }
            }
        }
    }
}
