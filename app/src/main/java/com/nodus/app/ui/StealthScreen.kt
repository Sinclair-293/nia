package com.nodus.app.ui

import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay

private const val HINT_MS = 3000L

/**
 * 채팅을 가리는 시계. 화면 어디든 길게 누르면 돌아간다. 뒤로 가기는 채팅을 드러내지 않고 앱을 홈으로 내린다.
 *
 * @param showHint 끄는 방법을 잠깐 보여 줄지
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun StealthScreen(showHint: Boolean, onExit: () -> Unit, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val focus = LocalFocusManager.current
    val context = LocalContext.current
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    var hint by remember { mutableStateOf(showHint) }

    LaunchedEffect(Unit) {
        focus.clearFocus() // 키보드를 내린다.
        while (true) {
            delay(1000 - System.currentTimeMillis() % 1000)
            now = LocalDateTime.now()
        }
    }
    LaunchedEffect(Unit) {
        delay(HINT_MS)
        hint = false
    }

    BoxWithConstraints(
        Modifier.fillMaxSize().background(Palette.Background)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
                onLongClickLabel = "채팅으로 돌아가기",
                onLongClick = onExit,
            )
            .safeDrawingPadding(),
        contentAlignment = Alignment.Center,
    ) {
        // 글자 크기 설정이 커도 화면 밖으로 나가지 않게 창 크기에서 정한다.
        val height = minOf(maxWidth * 0.28f, maxHeight * 0.4f, 200.dp)
        val size = with(LocalDensity.current) { height.toSp() }
        val clock = clockText(now, DateFormat.is24HourFormat(context))
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(clock.date, color = Palette.Muted, fontSize = 18.sp, lineHeight = 26.sp)
            Text(clock.time, color = Palette.Text, fontSize = size, lineHeight = size * 1.2f, maxLines = 1, softWrap = false)
        }
        if (hint) {
            Text(
                "화면을 길게 누르면 돌아갑니다.",
                Modifier.align(Alignment.BottomCenter).padding(bottom = 32.dp),
                color = Palette.Faint,
                fontSize = 13.sp,
            )
        }
    }
}

internal class ClockText(val date: String, val time: String)

internal fun clockText(now: LocalDateTime, is24Hour: Boolean): ClockText {
    fun format(pattern: String) = now.format(DateTimeFormatter.ofPattern(pattern, Locale.KOREAN))
    return if (is24Hour) ClockText(format("M월 d일 EEEE"), format("HH:mm")) else ClockText(format("M월 d일 EEEE a"), format("h:mm"))
}
