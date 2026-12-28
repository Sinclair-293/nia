package com.nodus.app.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import com.nodus.app.ChatViewModel
import com.nodus.app.logic.CommandHint
import com.nodus.app.logic.SearchMode
import com.nodus.app.logic.commandHints
import com.nodus.app.logic.formatSize
import com.nodus.app.logic.formatUsd
import com.nodus.app.logic.rate
import com.nodus.app.logic.searchMode
import com.nodus.app.tr
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun Composer(vm: ChatViewModel) {
    Column(
        Modifier.background(Palette.Background)
            .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars)),
    ) {
        if (vm.pending.isNotEmpty() || vm.preparing) PendingFiles(vm)
        if (vm.pending.any { it.isImage } && vm.primaryInfo?.vision == false) {
            ErrorText(tr(
                "현재 모델은 이미지를 읽지 못합니다. 다른 모델을 선택하세요.",
                "The current model cannot read images. Choose another model.",
            ), Modifier.padding(start = Space.l, end = Space.l, top = Space.m))
        }
        AutoRunBanner(vm)
        val fixed = vm.compressing || vm.judging || vm.scanning // 압축 중에 고친 글이 전송 후 사라지지 않게 한다.
        val hints = if (fixed) emptyList() else commandHints(vm.input, sshReady = vm.settings.activeSsh != null)
        // 명령은 AI에게 보내지 않으므로, 고르는 동안에는 예상 요금 자리를 목록에 내준다.
        if (LocalLayout.current == Layout.PHONE && hints.isEmpty()) Estimate(vm, Modifier.fillMaxWidth().padding(start = Space.l, end = Space.l, top = Space.m))
        // 폰을 눕히고 키보드까지 열면 남는 높이가 거의 없다. weight를 주면 입력창과 버튼이 먼저 자리를 잡는다.
        if (hints.isNotEmpty()) CommandHints(hints, Modifier.weight(1f, fill = false)) { vm.input = it.name + " " }
        Row(
            Modifier.fillMaxWidth().padding(start = Space.l, end = Space.l, top = Space.m),
            horizontalArrangement = Arrangement.spacedBy(Space.m),
            verticalAlignment = Alignment.Bottom,
        ) {
            CompactTextField(
                vm.input,
                { vm.input = it },
                "enter",
                readOnly = fixed,
                modifier = Modifier.weight(1f).heightIn(min = Touch.full).semantics { contentDescription = tr("메시지", "Message") }.onPreviewKeyEvent {
                    // 태블릿 키보드: Ctrl+Enter로 보낸다.
                    val hit = it.type == KeyEventType.KeyDown && it.isCtrlPressed && it.key == Key.Enter
                    if (hit) vm.send()
                    hit
                },
            )
            if (vm.busy) {
                MainButton(Glyphs.Stop, tr("중단", "Stop"), Palette.Danger, onClick = vm::stop)
            } else {
                val ready = !vm.preparing && (vm.input.isNotBlank() || vm.pending.isNotEmpty())
                MainButton(Glyphs.Send, tr("전송", "Send"), Palette.Accent, ready, vm::send)
            }
        }
        ToolRow(vm)
    }
}

/** /로 시작하는 글을 치면 쓸 수 있는 명령과 쓰는 법을 보여 준다. 누르면 이름이 입력창에 들어가고, 실행은 사용자가 전송으로 한다. */
@Composable
private fun CommandHints(hints: List<CommandHint>, modifier: Modifier, onPick: (CommandHint) -> Unit) {
    val short = LocalConfiguration.current.screenHeightDp < 480
    Column(modifier.fillMaxWidth().padding(start = Space.l, end = Space.l, top = Space.m).card().heightIn(max = Width.side).verticalScroll(rememberScrollState())) {
        hints.forEach { hint ->
            Column(
                Modifier.fillMaxWidth().clickable { onPick(hint) }.padding(horizontal = Space.l, vertical = if (short) Space.s else Space.m),
                verticalArrangement = Arrangement.spacedBy(Space.xxs),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(Space.m), verticalAlignment = Alignment.CenterVertically) {
                    Text(hint.name, fontFamily = JetBrainsMono, fontSize = TextSize.lead, lineHeight = TextSize.lead.reading, color = Palette.Highlight)
                    Text(hint.usage, fontSize = TextSize.body, lineHeight = TextSize.body.tight, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Palette.Text)
                    if (short) HintText(hint)
                }
                if (!short) HintText(hint)
            }
        }
    }
}

@Composable
private fun HintText(hint: CommandHint) = Text(hint.description, fontSize = TextSize.small, lineHeight = TextSize.small.reading, color = Palette.Muted)

/** 보내기 전의 첨부 파일과 읽는 중인 파일 */
@Composable
private fun PendingFiles(vm: ChatViewModel) {
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(start = Space.l, top = Space.m, end = Space.l),
        horizontalArrangement = Arrangement.spacedBy(Space.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        vm.pending.forEach { file ->
            Surface(color = Palette.Raised, shape = ControlShape) {
                Row(Modifier.padding(start = Space.l), verticalAlignment = Alignment.CenterVertically) {
                    if (file.isImage) Thumbnail(vm, file, Modifier.padding(end = Space.m).size(Space.xxl).clip(RoundedCornerShape(Space.s)))
                    Text(file.name, fontSize = TextSize.body, maxLines = 1)
                    Meta(formatSize(file.size), Modifier.padding(start = Space.m))
                    SmallIcon(Glyphs.Close, tr("${file.name} 첨부 삭제", "Remove ${file.name}"), enabled = !vm.sending) { vm.detach(file) }
                }
            }
        }
        if (vm.attaching) {
            Text(tr("파일 읽는 중", "Reading file"), fontSize = TextSize.small, color = Palette.Muted)
            SmallIcon(Glyphs.Close, tr("파일 읽기 취소", "Stop reading the file"), onClick = vm::cancelAttach)
        }
        if (vm.scanning) Text(tr("사진에서 글자 읽는 중", "Reading text from photo"), fontSize = TextSize.small, color = Palette.Muted)
    }
}

/** 입력창 아래의 버튼 줄 */
@Composable
private fun ToolRow(vm: ChatViewModel) {
    // 여러 형식(.c, .py 등)의 MIME 타입이 기기마다 달라 모두 열어 두고 내용으로 판별한다.
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) {
        vm.attach(it)
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = Space.s, vertical = Space.xxs), verticalAlignment = Alignment.CenterVertically) {
        SmallIcon(Glyphs.AttachFile, tr("파일 첨부", "Attach file"), enabled = !vm.preparing) { picker.launch("*/*") }
        ScanButton(vm)
        SearchButton(vm)
        // 폰에서는 버튼 옆에 다 들어가지 않아 입력창 위에 따로 보여 준다.
        if (LocalLayout.current == Layout.PHONE) Spacer(Modifier.weight(1f)) else Estimate(vm, Modifier.weight(1f).padding(horizontal = Space.l))
        if (!vm.busy) {
            val typed = vm.input.isNotBlank() && !vm.preparing
            TextAction(tr("에러 분석", "Analyze error"), typed, onClick = vm::analyzeInput)
            TextAction(tr("압축 전송", "Compress & send"), typed, onClick = vm::compressAndSend)
            if (vm.settings.parallel) SmallIcon(Glyphs.AltRoute, tr("병렬 작업", "Parallel"), enabled = typed, onClick = vm::splitAndSend)
        }
    }
}

/** [since]부터 지난 시간. 답이 올 때까지 달라지는 것이 없어 멈춘 것처럼 보이지 않게 한다. */
@Composable
private fun waited(since: Long): String {
    var seconds by remember(since) { mutableStateOf((SystemClock.elapsedRealtime() - since) / 1000) }
    LaunchedEffect(since) {
        while (true) {
            delay(1000)
            seconds = (SystemClock.elapsedRealtime() - since) / 1000
        }
    }
    return tr(" · ${seconds}초", " · ${seconds} s")
}

/** 다음 요청의 입력 토큰과 입력 비용. 답변 비용은 길이를 미리 알 수 없어 넣지 않는다. */
@Composable
private fun Estimate(vm: ChatViewModel, modifier: Modifier) {
    val tokens = vm.requestTokens
    val price = vm.primaryInfo?.rate(tokens)?.let { " · ${formatUsd(it.first * tokens)}" }.orEmpty()
    val missing = listOfNotNull(tr("검색", "search").takeIf { vm.settings.searchMode != SearchMode.OFF })
    Meta(
        when {
            vm.compressing -> tr("압축 중", "Compressing")
            vm.judging && vm.settings.parallelPlan -> tr("계획하는 중", "Planning") + waited(vm.judgingSince)
            vm.judging -> tr("나눌 수 있는지 판단 중", "Checking if it can be split") + waited(vm.judgingSince)
            vm.ncSessionId != null -> tr("TCP 연결 중", "Running /nc")
            vm.sshSessionId != null -> tr("SSH 명령 실행 중", "Running over SSH")
            vm.busy -> tr("답변 수신 중", "Receiving answer")
            else -> tr(
                "${vm.input.length}자 · 입력 약 ${tokens}토큰$price",
                "${vm.input.length} ch · ~$tokens tok$price",
            ) + if (missing.isEmpty()) "" else tr(
                " (${missing.joinToString()} 제외)",
                " (+${missing.joinToString()})",
            )
        },
        modifier,
    )
}

/** 카메라 앱에 파일 하나의 쓰기 권한을 직접 준다. 시스템이 대신 주던 동작은 앞으로 없어질 예정이다. */
private object CapturePhoto : ActivityResultContracts.TakePicture() {
    override fun createIntent(context: Context, input: Uri): Intent = super.createIntent(context, input).apply {
        clipData = ClipData.newRawUri("", input)
        addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}

/** 사진 속 글자를 기기 안에서 읽어 입력창에 넣는다. 카메라 앱에 맡기므로 카메라 권한이 필요 없다. */
@Composable
private fun ScanButton(vm: ChatViewModel) {
    val fail = LocalFail.current
    var open by remember { mutableStateOf(false) }
    val camera = rememberLauncherForActivityResult(CapturePhoto) { taken ->
        if (taken) vm.scanText(vm.cameraTarget(), captured = true) else vm.cancelPhoto()
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) {
        if (it != null) vm.scanText(it, captured = false)
    }
    fun start(launch: () -> Unit) {
        open = false
        try {
            launch()
        } catch (_: ActivityNotFoundException) {
            fail(tr("실행할 수 있는 앱이 없습니다.", "No app can handle this."))
        }
    }
    Box {
        SmallIcon(Glyphs.DocumentScanner, tr("OCR 스캔", "OCR scan"), enabled = !vm.preparing && !vm.compressing) { open = true }
        Menu(open, { open = false }) {
            DropdownMenuItem({ Text(tr(
                "카메라로 촬영",
                "Take a photo",
            ), fontSize = TextSize.lead) }, { start { camera.launch(vm.cameraTarget()) } }, Modifier.height(Touch.full))
            DropdownMenuItem(
                { Text(tr("갤러리에서 선택", "Choose from gallery"), fontSize = TextSize.lead) },
                { start { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) } },
                Modifier.height(Touch.full),
            )
        }
    }
}

/** 자동과 항상은 비용이 달라, 아이콘 아래에 지금 상태를 적는다. */
@Composable
private fun SearchButton(vm: ChatViewModel) {
    val mode = vm.settings.searchMode
    val on = mode != SearchMode.OFF
    var open by remember { mutableStateOf(false) }
    Box {
        SmallIcon(Glyphs.TravelExplore, tr(
            "웹 검색 ${mode.label}",
            "Web search: ${mode.label}",
        ), if (on) Palette.Highlight else Palette.Muted) { open = true }
        if (on) {
            Text(
                mode.label,
                Modifier.align(Alignment.BottomCenter).clearAndSetSemantics {},
                fontSize = TextSize.badge,
                lineHeight = TextSize.badge.tight,
                color = Palette.Highlight,
            )
        }
        Menu(open, { open = false }) {
            SearchMode.entries.forEach { item ->
                DropdownMenuItem(
                    {
                        Column(Modifier.padding(vertical = Space.m), verticalArrangement = Arrangement.spacedBy(Space.xxs)) {
                            Text(tr("웹 검색 ${item.label}", "Web search: ${item.label}"), fontSize = TextSize.lead)
                            Text(item.description, fontSize = TextSize.small, lineHeight = TextSize.small.reading, color = Palette.Muted)
                        }
                    },
                    {
                        open = false
                        vm.updateSettings { it.copy(webSearch = item.name) }
                    },
                    Modifier.background(if (item == mode) Palette.Selected else Color.Transparent),
                )
            }
        }
    }
}

/** 엄지로 누르기 쉬운 크기의 전송/중단 버튼. */
@Composable
private fun MainButton(icon: ImageVector, description: String, color: Color, enabled: Boolean = true, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.size(Space.bar, Touch.full),
        enabled = enabled,
        color = if (enabled) color else Palette.Raised,
        shape = CardShape,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, description, Modifier.size(Space.xl), tint = if (enabled) Palette.OnAccent else Palette.Disabled)
        }
    }
}
