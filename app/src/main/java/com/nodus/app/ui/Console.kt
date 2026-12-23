package com.nodus.app.ui

import android.content.Context
import android.view.View
import android.webkit.WebView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.google.gson.Gson
import com.google.gson.JsonParser
import com.nodus.app.Language
import com.nodus.app.logic.consoleOrigin
import com.nodus.app.logic.consoleRuntime
import com.nodus.app.logic.takeWhole
import com.nodus.app.net.int
import com.nodus.app.net.str
import com.nodus.app.state.ArtifactState
import com.nodus.app.tr

data class ConsoleLine(val text: String, val isError: Boolean)

/** assets/console.html을 띄운 보이지 않는 WebView에 코드를 넘기고 출력을 받는다. */
class ConsoleRunner(context: Context, private val storageKey: String) {
    private val page = context.assets.open("console.html").use { it.readBytes().toString(Charsets.UTF_8) }
    private val gson = Gson()
    private var webView: WebView? = null
    private var loaded = false
    private var queued: String? = null
    private var runId = 0
    private var unavailable = false
    private var received = 0

    val lines = mutableStateListOf<ConsoleLine>()
    var status by mutableStateOf("")
        private set
    var running by mutableStateOf(false)
        private set
    /** 마지막 실행이 오류로 끝났는지. 경고나 stderr 출력만으로는 오류로 보지 않는다. */
    var failed by mutableStateOf(false)
        private set
    var lastCode by mutableStateOf<String?>(null)
        private set

    /** 렌더러가 죽으면 값을 올려 WebView를 새로 만들게 한다. 0이면 아직 필요 없다. */
    var generation by mutableIntStateOf(0)
        private set

    val errorLog: String get() = lines.filter { it.isError }.joinToString("\n") { it.text }

    fun start(runtime: String, code: String) {
        runId++
        lines.clear()
        received = 0
        lastCode = code
        running = true
        failed = false
        status = tr("준비 중", "Preparing")
        execute("run($runId, ${gson.toJson(runtime)}, ${gson.toJson(code)}, ${Language.english})")
        if (generation == 0 || unavailable) generation++
        unavailable = false
    }

    fun stop() {
        runId++
        execute("stop()")
        running = false
        status = tr("중단됨", "Stopped")
    }

    private fun execute(script: String) {
        val view = webView
        if (view != null && loaded) view.evaluateJavascript(script, null) else queued = script
    }

    fun create(context: Context): View = sandboxOrBlank(context, onFail = ::fail) {
        loaded = false
        createSandbox(
            context,
            page,
            consoleOrigin(storageKey),
            dialogs = { false }, // 코드가 도는 Worker에는 대화상자가 없다.
            onConsole = { receive(it.message()) },
            onLoaded = { view ->
                loaded = true
                queued?.let { view.evaluateJavascript(it, null) }
                queued = null
            },
            onGone = {
                webView = null
                loaded = false
                if (running) finish(tr(
                    "실행이 강제 종료되었습니다. 무한 루프나 메모리 초과가 원인일 수 있습니다.",
                    "The program was forcibly stopped. An infinite loop or running out of memory may be the cause.",
                ))
                generation++
            },
        ).also { webView = it }
    }

    private fun fail() {
        unavailable = true
        finish(tr(
            "Android System WebView를 사용할 수 없습니다. Play 스토어에서 업데이트하거나 사용 설정 후 다시 실행하세요.",
            "Android System WebView is not available. Update or enable it in the Play Store, then run again.",
        ))
    }

    fun release(view: View) {
        if (webView === view) webView = null
        (view as? WebView)?.destroy()
    }

    internal fun receive(message: String) {
        if (!message.startsWith(PREFIX)) return
        val data = runCatching { JsonParser.parseString(message.removePrefix(PREFIX)).asJsonObject }.getOrNull() ?: return
        // 중단했거나 새로 시작한 뒤에 도착한 이전 실행의 출력은 버린다.
        // 실행한 코드가 형식을 꾸며 보낼 수 있으므로 타입을 확인하는 도우미로 읽는다.
        if (data.int("id") != runId || !running) return
        val text = data.str("text").orEmpty()
        when (data.str("type")) {
            "out" -> print(text, false)
            "err" -> print(text, true)
            "status" -> status = if (text == "loading") tr(
                "Python 로딩 중 (수 초 소요)",
                "Loading Python (takes a few seconds)",
            ) else tr("실행 중", "Running")
            "done" -> finish(failed = text == "failed")
        }
    }

    /** console.html도 출력량을 제한하지만, 실행한 코드가 그것을 거치지 않고 보낼 수 있어 여기서 다시 막는다. */
    private fun print(text: String, isError: Boolean) {
        if (received >= MAX_OUTPUT) return
        val part = takeWhole(text, MAX_OUTPUT - received)
        received += part.length + 1
        lines += ConsoleLine(part, isError)
    }

    private fun finish(error: String? = null, failed: Boolean = true) {
        if (error != null) lines += ConsoleLine(error, true)
        running = false
        this.failed = failed
        status = if (failed) tr("오류 발생", "Error occurred") else tr("완료", "Done")
    }

    private companion object {
        const val PREFIX = "@console"

        /** console.html의 한도에 생략 안내까지 들어가는 크기 */
        const val MAX_OUTPUT = 250_000
    }
}

/** 탭을 옮겨도 실행이 이어지도록 Artifacts 화면이 열려 있는 동안 유지한다. */
@Composable
fun ConsoleHost(runner: ConsoleRunner) {
    if (runner.generation == 0) return
    key(runner.generation) {
        AndroidView(factory = runner::create, modifier = Modifier.size(1.dp), onRelease = runner::release)
    }
}

@Composable
fun ConsoleTab(state: ArtifactState, runner: ConsoleRunner, onAnalyze: (String) -> Unit) {
    val runtime = consoleRuntime(state.language)
    if (runtime == null) {
        Box(Modifier.fillMaxSize().padding(24.dp), Alignment.Center) {
            Text(
                tr(
                    "콘솔 지원 언어: Python, JavaScript\nC, 어셈블리는 저장 후 Termux나 PC에서 컴파일하세요.",
                    "The console supports Python and JavaScript.\nFor C and assembly, save the file and compile it in Termux or on a PC.",
                ),
                textAlign = TextAlign.Center,
                fontSize = 13.sp,
                color = Palette.Muted,
            )
        }
        return
    }
    // 탭을 열 때 코드가 마지막 실행과 다르면 최신 코드로 다시 실행한다.
    LaunchedEffect(state) { if (runner.lastCode != state.code) runner.start(runtime, state.code) }

    val list = rememberLazyListState()
    LaunchedEffect(runner.lines.size) { if (runner.lines.isNotEmpty()) list.scrollToItem(runner.lines.lastIndex) }

    Column(Modifier.fillMaxSize().background(Palette.Background)) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                runner.status,
                Modifier.weight(1f),
                fontSize = 12.sp,
                color = if (runner.failed) Palette.Error else Palette.Muted,
            )
            if (runner.running) {
                TextAction(tr("중단", "Stop"), color = Palette.Error, onClick = runner::stop)
            } else {
                TextAction(tr("다시 실행", "Run again")) { runner.start(runtime, state.code) }
            }
        }
        if (runner.lines.any { it.isError }) {
            PrimaryButton({ onAnalyze(runner.errorLog) }, Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 10.dp)) {
                Text(tr("AI로 에러 분석", "Analyze error with AI"))
            }
        }
        SelectionContainer {
            LazyColumn(
                Modifier.fillMaxSize().padding(start = 12.dp, end = 12.dp, bottom = 12.dp).card(),
                state = list,
                contentPadding = PaddingValues(14.dp),
            ) {
                itemsIndexed(runner.lines) { _, line ->
                    Text(
                        line.text,
                        color = if (line.isError) Palette.Error else Palette.Text,
                        fontFamily = JetBrainsMono,
                        fontSize = LocalLayout.current.codeSize,
                        lineHeight = LocalLayout.current.codeLine,
                    )
                }
            }
        }
    }
}
