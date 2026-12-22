package com.nodus.app.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nodus.app.ChatViewModel
import com.nodus.app.logic.SearchMode
import com.nodus.app.logic.formatSize
import com.nodus.app.logic.formatUsd
import com.nodus.app.logic.rate
import com.nodus.app.logic.searchMode
import kotlinx.coroutines.launch

@Composable
fun Composer(vm: ChatViewModel) {
    Column(
        Modifier.background(Palette.Background)
            .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars)),
    ) {
        if (vm.pending.isNotEmpty() || vm.preparing) PendingFiles(vm)
        if (vm.pending.any { it.isImage } && vm.primaryInfo?.vision == false) {
            ErrorText("현재 모델은 이미지를 읽지 못합니다. 다른 모델을 선택하세요.", Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp))
        }
        if (LocalLayout.current == Layout.PHONE) Estimate(vm, Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp))
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            CompactTextField(
                vm.input,
                { vm.input = it },
                "enter",
                readOnly = vm.compressing || vm.scanning, // 압축 중에 고친 글이 전송 후 사라지지 않게 한다.
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).semantics { contentDescription = "메시지" }.onPreviewKeyEvent {
                    // 태블릿 키보드: Ctrl+Enter로 보낸다.
                    val hit = it.type == KeyEventType.KeyDown && it.isCtrlPressed && it.key == Key.Enter
                    if (hit) vm.send()
                    hit
                },
            )
            if (vm.busy) {
                MainButton(Icons.Rounded.Stop, "중단", Palette.Danger, onClick = vm::stop)
            } else {
                val ready = !vm.preparing && (vm.input.isNotBlank() || vm.pending.isNotEmpty())
                MainButton(Icons.AutoMirrored.Rounded.Send, "전송", Palette.Accent, ready, vm::send)
            }
        }
        ToolRow(vm)
    }
}

/** 보내기 전의 첨부 파일과 읽는 중인 파일 */
@Composable
private fun PendingFiles(vm: ChatViewModel) {
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(start = 12.dp, top = 8.dp, end = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        vm.pending.forEach { file ->
            Surface(color = Palette.Raised, shape = ControlShape) {
                Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (file.isImage) Thumbnail(vm, file, Modifier.padding(end = 8.dp).size(28.dp).clip(RoundedCornerShape(4.dp)))
                    Text(file.name, fontSize = 13.sp, maxLines = 1)
                    Meta(formatSize(file.size), Modifier.padding(start = 8.dp))
                    SmallIcon(Icons.Rounded.Close, "${file.name} 첨부 삭제") { vm.detach(file) }
                }
            }
        }
        if (vm.attaching) Text("파일 읽는 중", fontSize = 12.sp, color = Palette.Muted)
        if (vm.scanning) Text("사진에서 글자 읽는 중", fontSize = 12.sp, color = Palette.Muted)
    }
}

/** 입력창 아래의 버튼 줄 */
@Composable
private fun ToolRow(vm: ChatViewModel) {
    // 여러 형식(.c, .py 등)의 MIME 타입이 기기마다 달라 모두 열어 두고 내용으로 판별한다.
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) {
        vm.attach(it)
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        SmallIcon(Icons.Rounded.AttachFile, "파일 첨부", enabled = !vm.preparing) { picker.launch("*/*") }
        ScanButton(vm)
        VoiceButton(vm)
        SearchButton(vm)
        // 폰에서는 버튼 옆에 다 들어가지 않아 입력창 위에 따로 보여 준다.
        if (LocalLayout.current == Layout.PHONE) Spacer(Modifier.weight(1f)) else Estimate(vm, Modifier.weight(1f).padding(horizontal = 12.dp))
        if (!vm.busy) {
            val typed = vm.input.isNotBlank() && !vm.preparing
            TextAction("에러 분석", typed, onClick = vm::analyzeInput)
            TextAction("압축 전송", typed, onClick = vm::compressAndSend)
        }
    }
}

/** 다음 요청의 입력 토큰과 입력 비용. 답변 비용은 길이를 미리 알 수 없어 넣지 않는다. */
@Composable
private fun Estimate(vm: ChatViewModel, modifier: Modifier) {
    val tokens = vm.requestTokens
    val price = vm.primaryInfo?.rate(tokens)?.let { " · ${formatUsd(it.first * tokens)}" }.orEmpty()
    val missing = listOfNotNull("PDF".takeIf { vm.hasPdf }, "검색".takeIf { vm.settings.searchMode != SearchMode.OFF })
    Meta(
        when {
            vm.compressing -> "압축 중"
            vm.ncSessionId != null -> "TCP 연결 중"
            vm.busy -> "답변 수신 중"
            else -> "${vm.input.length}자 · 입력 약 ${tokens}토큰$price" + if (missing.isEmpty()) "" else " (${missing.joinToString()} 제외)"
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
            fail("실행할 수 있는 앱이 없습니다.")
        }
    }
    Box {
        SmallIcon(Icons.Rounded.DocumentScanner, "OCR 스캔", enabled = !vm.preparing && !vm.compressing) { open = true }
        Menu(open, { open = false }) {
            DropdownMenuItem({ Text("카메라로 촬영", fontSize = 14.sp) }, { start { camera.launch(vm.cameraTarget()) } }, Modifier.height(48.dp))
            DropdownMenuItem(
                { Text("갤러리에서 선택", fontSize = 14.sp) },
                { start { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) } },
                Modifier.height(48.dp),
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
        SmallIcon(Icons.Rounded.TravelExplore, "웹 검색 ${mode.label}", if (on) Palette.Highlight else Palette.Muted) { open = true }
        if (on) {
            Text(
                mode.label,
                Modifier.align(Alignment.BottomCenter).clearAndSetSemantics {},
                fontSize = 9.sp,
                lineHeight = 10.sp,
                color = Palette.Highlight,
            )
        }
        Menu(open, { open = false }) {
            SearchMode.entries.forEach { item ->
                DropdownMenuItem(
                    {
                        Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("웹 검색 ${item.label}", fontSize = 14.sp)
                            Text(item.description, fontSize = 12.sp, lineHeight = 16.sp, color = Palette.Muted)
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

/** 휴대전화의 음성 인식 앱에 맡기므로 마이크 권한이 필요 없다. 음성이 처리되는 곳은 그 앱의 설정을 따른다. */
@Composable
private fun VoiceButton(vm: ChatViewModel) {
    val fail = LocalFail.current
    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val heard = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
        if (heard.isNotBlank()) vm.input = if (vm.input.isBlank()) heard else vm.input.trimEnd() + " " + heard
    }
    SmallIcon(Icons.Rounded.Mic, "음성 입력", enabled = !vm.preparing && !vm.compressing) {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        try {
            voice.launch(intent)
        } catch (_: ActivityNotFoundException) {
            fail("음성 인식 앱이 없습니다. Google 앱을 설치하거나 키보드의 마이크를 사용하세요.")
        }
    }
}

/** 엄지로 누르기 쉬운 크기의 전송/중단 버튼. */
@Composable
private fun MainButton(icon: ImageVector, description: String, color: Color, enabled: Boolean = true, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.size(56.dp, 48.dp),
        enabled = enabled,
        color = if (enabled) color else Palette.Raised,
        shape = CardShape,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, description, Modifier.size(26.dp), tint = if (enabled) Palette.OnAccent else Palette.Disabled)
        }
    }
}
