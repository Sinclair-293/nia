package com.nia.studio.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.webkit.ConsoleMessage
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.nia.studio.logic.ArtifactPreview
import com.nia.studio.logic.Segment

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArtifactScreen(artifact: Segment.Code, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val document = remember(artifact) { ArtifactPreview.document(artifact.language, artifact.code) }
    var tab by remember(artifact) { mutableIntStateOf(if (document != null) 1 else 0) }
    var reload by remember(artifact) { mutableIntStateOf(0) }
    val copy = rememberCopy()

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, "닫기") }
                Text("Artifacts · ${artifact.language.ifEmpty { "text" }}", Modifier.weight(1f))
                if (tab == 1 && document != null) {
                    IconButton(onClick = { reload++ }) { Icon(Icons.Rounded.Refresh, "다시 실행") }
                }
                IconButton(onClick = { copy(artifact.code) }) { Icon(Icons.Rounded.ContentCopy, "코드 복사") }
            }
            PrimaryTabRow(selectedTabIndex = tab) {
                Tab(tab == 0, { tab = 0 }, text = { Text("코드 보기 (Code)") })
                Tab(tab == 1, { tab = 1 }, text = { Text("3D/웹 미리보기 (Preview)") })
            }
            when {
                tab == 0 -> CodeView(artifact)
                document != null -> key(reload) { WebPreview(document) }
                else -> Box(Modifier.fillMaxSize().padding(32.dp), Alignment.Center) {
                    Text(
                        "이 코드는 미리보기를 지원하지 않습니다.\nHTML, SVG, JavaScript(Three.js) 코드만 실행할 수 있습니다.",
                        textAlign = TextAlign.Center,
                        color = Palette.Muted,
                    )
                }
            }
        }
    }
}

@Composable
private fun CodeView(artifact: Segment.Code) {
    val lines = remember(artifact) {
        val styled = highlight(artifact.code, artifact.language)
        var start = 0
        artifact.code.split("\n").map { line ->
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
                        Modifier.width(40.dp).padding(end = 8.dp),
                        color = Palette.Muted,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        textAlign = TextAlign.End,
                    )
                    Text(
                        line,
                        Modifier.padding(end = 16.dp),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

/**
 * AI가 만든 신뢰할 수 없는 코드를 실행하므로 앱 데이터에 닿을 통로를 두지 않는다:
 * addJavascriptInterface를 쓰지 않고, 파일/콘텐츠 접근을 끄고, 실제로 존재하지 않는 출처에서 실행한다.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun WebPreview(document: String) {
    val errors = remember { mutableStateListOf<String>() }
    var crashed by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        if (crashed) {
            Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                Text("미리보기 프로세스가 종료되었습니다. 새로고침으로 다시 실행하세요.", color = Palette.Error)
            }
        } else {
            AndroidView(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                factory = { context ->
                    WebView(context).apply {
                        setBackgroundColor(AndroidColor.rgb(0x0D, 0x11, 0x17))
                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            allowFileAccess = false
                            allowContentAccess = false
                            useWideViewPort = true
                            loadWithOverviewMode = true
                            mediaPlaybackRequiresUserGesture = true
                        }
                        webChromeClient = object : WebChromeClient() {
                            override fun onConsoleMessage(message: ConsoleMessage): Boolean {
                                if (message.messageLevel() == ConsoleMessage.MessageLevel.ERROR && errors.size < 20) {
                                    errors += "${message.message()} (줄 ${message.lineNumber()})"
                                }
                                return true
                            }
                        }
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                if (!request.isForMainFrame) return false
                                // 사용자가 직접 누른 웹 링크만 외부 브라우저로 넘기고 나머지 이동은 막는다.
                                if (request.hasGesture() && request.url.scheme in setOf("http", "https")) {
                                    runCatching { view.context.startActivity(Intent(Intent.ACTION_VIEW, request.url)) }
                                }
                                return true
                            }

                            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                                crashed = true
                                return true // false를 돌려주면 앱 프로세스까지 종료된다.
                            }
                        }
                        loadDataWithBaseURL("https://artifact.invalid/", document, "text/html", "utf-8", null)
                    }
                },
                onRelease = { it.destroy() },
            )
        }
        if (errors.isNotEmpty()) {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 120.dp).background(Palette.Surface)
                    .verticalScroll(rememberScrollState()).padding(8.dp),
            ) {
                errors.forEach {
                    Text(it, color = Palette.Error, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                }
            }
        }
    }
}
