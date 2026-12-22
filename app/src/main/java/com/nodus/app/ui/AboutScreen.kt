package com.nodus.app.ui

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nodus.app.ChatViewModel
import com.nodus.app.Screen
import com.nodus.app.logic.Notice
import com.nodus.app.logic.parseNotices
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 동작이 바뀌어 정보가 가는 곳이 달라지면 함께 고친다. */
private val privacy = listOf(
    "개발자에게 보내는 정보" to "없습니다. 앱에 자체 서버가 없어 대화, 첨부 파일, API 키가 개발자에게 전달되지 않습니다.",
    "AI 답변" to "대화, 첨부 파일, 시스템 프롬프트, 메모리·맞춤 설정을 OpenRouter와 그 뒤의 모델 제공사에 보냅니다. " +
        "Anthropic·OpenAI 키를 등록하면 해당 모델은 그 회사에 직접 보냅니다. 보관 기간과 학습 이용 여부는 각 회사의 정책을 따릅니다.",
    "대화 데이터 보호" to "기본값은 '학습 차단'이며, 설정에서 대화를 보관하지 않는 제공사로만 보내게 할 수 있습니다. OpenRouter를 거치는 답변과 프롬프트 압축에 적용되고, " +
        "웹 검색, 유료 PDF OCR, 직접 연결한 Anthropic·OpenAI 모델에는 적용되지 않습니다.",
    "OCR" to "사진은 기기 안에서만 처리합니다.",
    "진단 정보" to "앱에 넣은 Google ML Kit의 진단 정보 전송과 WebView의 사용 통계 수집을 꺼 두었습니다. 웹 미리보기나 콘솔이 비정상 종료됐을 때의 보고는 " +
        "앱이 끌 수 없으며, 기기 설정에서 진단 데이터 공유에 동의한 경우에만 Google에 전송됩니다.",
    "웹 검색" to "켰을 때만 검색합니다. 검색어가 OpenRouter를 거쳐 검색 회사(Exa 또는 모델 제공사의 검색)에 전달됩니다.",
    "음성" to "음성 입력과 소리 내어 읽기는 기기에 설치된 음성 앱이 처리하며, 그 앱의 정책을 따릅니다.",
    "GitHub" to "연동했을 때만, 요청한 파일 읽기와 커밋을 위해 GitHub에 연결합니다.",
    "/nc와 미리보기" to "/nc는 입력한 주소로 암호화 없이 연결합니다. 웹 미리보기와 콘솔의 코드는 인터넷에 접속할 수 있으므로 실행하기 전에 확인하세요.",
    "기기에 저장하는 정보" to "대화, 첨부 파일, 설정은 다른 앱이 읽을 수 없는 앱 전용 공간에 저장합니다. API 키와 GitHub 토큰은 암호화합니다. " +
        "백업 파일에는 키가 없지만 대화는 암호화되지 않습니다.",
    "삭제" to "대화는 목록에서 삭제할 수 있고, 앱을 삭제하면 앱 전용 공간의 정보가 모두 지워집니다. 내보낸 파일과 제공사에 보낸 내용은 남을 수 있습니다.",
)

@Composable
fun AboutScreen(vm: ChatViewModel) {
    val context = LocalContext.current
    FullScreen("개인정보·오픈소스 라이선스", { vm.screen = Screen.SETTINGS }) {
        val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName }
        Hint("Nodus $version")
        Section("개인정보") {
            privacy.forEach { (title, text) ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(title, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Hint(text)
                }
            }
        }
        val notices by produceState(emptyList<Notice>()) { value = loadNotices(context) }
        Section("오픈소스 라이선스") {
            Hint("이름을 누르면 전문이 표시됩니다.")
            Column { notices.forEach { NoticeRow(it) } }
        }
    }
}

private suspend fun loadNotices(context: Context): List<Notice> = withContext(Dispatchers.IO) {
    parseNotices(context.assets.open("licenses/notices.txt").use { it.readBytes() }.decodeToString())
}

@Composable
private fun NoticeRow(notice: Notice) {
    var open by remember { mutableStateOf(false) }
    Text(
        notice.name,
        Modifier.fillMaxWidth().clickable { open = !open }.padding(vertical = 12.dp),
        fontSize = 13.sp,
        color = if (open) Palette.Highlight else Palette.Text,
    )
    // 수만 자를 글상자 하나에 넣으면 화면이 멈추므로 나눠 그린다.
    if (open) notice.parts.forEach { Hint(it) }
}
