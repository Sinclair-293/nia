package com.nia.studio.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nia.studio.logic.FakeSystemLog
import kotlin.random.Random
import kotlinx.coroutines.delay

private const val MAX_LINES = 200
private const val BAR_WIDTH = 24

/** 화면 어디든 길게 누르면 돌아간다. 뒤로 가기는 채팅을 드러내지 않고 앱을 홈으로 내린다. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun StealthScreen(onExit: () -> Unit, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val focus = LocalFocusManager.current
    val source = remember { FakeSystemLog() }
    var lines by remember { mutableStateOf(source.boot() + List(40) { source.next() }) }
    var loads by remember { mutableStateOf(listOf(12, 34, 7, 21)) }

    LaunchedEffect(Unit) {
        focus.clearFocus() // 키보드를 내린다.
        while (true) {
            delay(Random.nextLong(350, 1400))
            lines = (lines + source.next()).takeLast(MAX_LINES)
            loads = source.cpuLoads(loads)
        }
    }

    Column(
        Modifier.fillMaxSize().background(Palette.Code)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
                onLongClick = onExit,
            )
            .safeDrawingPadding().padding(6.dp),
    ) {
        LogLine("root@localhost:~# top -b | head; dmesg -w", Palette.Text)
        loads.forEachIndexed { index, load ->
            val filled = load * BAR_WIDTH / 100
            LogLine("CPU$index [${"|".repeat(filled)}${" ".repeat(BAR_WIDTH - filled)}] ${load.toString().padStart(3)}%", LOG_GREEN)
        }
        LogLine("Tasks: 214 total, 1 running, 213 sleeping, 0 stopped, 0 zombie", Palette.Muted)
        LogLine("", Palette.Muted)
        // 최신 줄이 항상 아래에 보이도록 뒤집어 배치한다.
        LazyColumn(Modifier.fillMaxWidth().weight(1f), reverseLayout = true, userScrollEnabled = false) {
            itemsIndexed(lines.asReversed()) { _, line -> LogLine(line, Palette.Muted) }
        }
    }
}

private val LOG_GREEN = Color(0xFF3FB950)

@Composable
private fun LogLine(text: String, color: Color) =
    Text(text, color = color, fontFamily = FontFamily.Monospace, fontSize = 10.sp, lineHeight = 13.sp)
