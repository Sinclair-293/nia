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
import com.nodus.app.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 동작이 바뀌어 정보가 가는 곳이 달라지면 함께 고친다. */
private val privacy get() = listOf(
    tr("개발자에게 보내는 정보", "Information sent to the developer") to tr(
        "없습니다. 앱에 자체 서버가 없어 대화, 첨부 파일, API 키가 개발자에게 전달되지 않습니다.",
        "None. The app has no server of its own, so your chats, attachments, and API keys never reach the developer.",
    ),
    tr("AI 답변", "AI answers") to tr(
        "대화, 첨부 파일, 시스템 프롬프트, 메모리·맞춤 설정을 OpenRouter와 그 뒤의 모델 제공사에 보냅니다. ",
        "Your chats, attachments, system prompt, and memory & personalization are sent to OpenRouter and the model provider behind it. ",
    ) +
        tr(
            "Anthropic·OpenAI 키를 등록하면 해당 모델은 그 회사에 직접 보냅니다. 설정에서 AI 서버를 등록하면 그 서버의 모델을 쓸 때 적어 둔 주소로만 직접 보냅니다. 보관 기간과 학습 이용 여부는 각 회사의 정책을 따릅니다.",
            "If you register an Anthropic or OpenAI key, those models are reached directly at that company. If you register an AI server in Settings, using its models sends your chats only to the address you entered. Retention periods and use for training follow each company's policy.",
        ),
    tr("대화 데이터 보호", "Chat data protection") to tr(
        "기본값은 '학습 차단'이며, 설정에서 대화를 보관하지 않는 제공사로만 보내게 할 수 있습니다. OpenRouter를 거치는 답변과 프롬프트 압축에 적용되고, ",
        "The default is No training, and in Settings you can choose to send chats only to providers that do not retain them. This applies to answers and prompt compression that go through OpenRouter, ",
    ) +
        tr(
            "웹 검색, 직접 연결한 Anthropic·OpenAI 모델과 등록한 AI 서버에는 적용되지 않습니다.",
            "but not to web search or directly connected Anthropic and OpenAI models and your registered AI servers.",
        ),
    "OCR" to tr("사진은 기기 안에서만 처리합니다.", "Photos are processed only on your device."),
    tr("진단 정보", "Diagnostics") to tr(
        "앱에 넣은 Google ML Kit의 진단 정보 전송과 WebView의 사용 통계 수집을 꺼 두었습니다. 웹 미리보기가 비정상 종료됐을 때의 보고는 ",
        "Diagnostics from the built-in Google ML Kit and WebView usage statistics are turned off. Reports about a crash of the web preview ",
    ) +
        tr(
            "앱이 끌 수 없으며, 기기 설정에서 진단 데이터 공유에 동의한 경우에만 Google에 전송됩니다.",
            "cannot be turned off by the app, and are sent to Google only if you agreed to share diagnostic data in your device settings.",
        ),
    tr("유해 사이트 검사", "Safe Browsing") to tr(
        "웹 미리보기는 Android WebView의 세이프 브라우징으로 접속하는 주소가 위험한지 검사합니다. 이때 주소에서 계산한 해시값의 일부가 Google에 전송될 수 있습니다.",
        "The web preview uses Android WebView's Safe Browsing to check whether an address is dangerous. Part of a hash of the address may be sent to Google.",
    ),
    tr("병렬 작업", "Parallel work") to tr(
        "켜고 병렬 버튼을 눌렀을 때만, 대화의 일부와 첨부 파일을 조각을 맡은 모델들에 나눠 보냅니다. 나눌 수 있는지 판단하는 모델에는 최근 대화의 앞부분도 보냅니다. 조각마다 다른 회사의 모델을 고르면 그 회사에도 전달됩니다. '명령 자동 실행'도 켜져 있으면 조각을 맡은 AI들이 본인 서버에서 명령을 스스로 실행하고 그 출력을 각자의 모델에 보냅니다. ",
        "Only when it is on and you tap the parallel button, parts of the chat and attachments are sent to the models that handle each part. The model that decides whether to split also gets excerpts of recent messages. If you choose models from different companies, each of them receives its part. If 'Run commands automatically' is also on, the AIs handling the parts run commands on your server on their own and send the output to their models. ",
    ) + tr(
        "'결과를 보고 이어서 계획'을 켜면 조각들의 결과를 계획하는 모델과 다른 조각의 모델에도 보냅니다. '일을 다듬어서 맡기기'까지 켜면 요청의 앞부분, 지금까지의 사실과 발견, 새 일과 그 바탕이 된 결과의 일부를 다듬는 모델에도 보냅니다. 이때 비밀로 보이는 값은 찾은 것만 가립니다. '서버 지도 기억'도 켜져 있으면 조각들이 알아낸 서비스, 포트, 파일, 발견, 사실을 이 기기에 남기고 다음 작업의 계획하는 모델에 보냅니다.",
        "If 'Keep planning from the results' is on, the results of the parts are also sent to the planning model and to the models of other parts. With 'Refine tasks first' on, the start of your request, the facts and findings so far, and the new tasks with excerpts of the results they build on also go to the refining model. Secrets that are found are masked first. If 'Remember the server map' is also on, the services, ports, files, findings, and facts from the parts are kept on this device and sent to the planning model of the next job.",
    ),
    tr("웹 검색", "Web search") to tr(
        "켰을 때만 검색합니다. 검색어가 OpenRouter를 거쳐 검색 회사(Exa 또는 모델 제공사의 검색)에 전달됩니다. '결과를 보고 이어서 계획'하는 병렬 작업과 명령을 실행하는 병렬 작업에서는 AI가 읽으려는 문서의 주소도 전달되고, 이 문서는 휴대폰이 아니라 OpenRouter나 Exa가 엽니다.",
        "Searches only when turned on. Search queries go through OpenRouter to a search company (Exa or the model provider's own search). In parallel work that keeps planning or runs commands, the addresses of documents the AI wants to read are sent too; OpenRouter or Exa opens them, not your phone.",
    ),
    "GitHub" to tr(
        "연동했을 때만, 요청한 파일 읽기와 커밋을 위해 GitHub에 연결합니다.",
        "Connects to GitHub only if you set it up, to read the files you request and to commit.",
    ),
    "SSH" to tr(
        "설정에서 켜고 서버를 등록했을 때만 접속합니다. 허락한 명령을 본인 서버에 암호화해 보내고, 결과는 'AI에게 보내기'를 눌렀을 때 OpenRouter와 모델 제공사에 보냅니다. '명령 자동 실행'을 켜면 AI가 낸 명령을 위험한 것까지 허락 없이 실행하고 결과도 바로 보냅니다. ",
        "Connects only if you turn it on in Settings and register a server. Commands you approve are sent to your own server over an encrypted connection, and their output goes to OpenRouter and the model provider when you tap a button that sends it to the AI. If you turn on 'Run commands automatically', every command from the AI, dangerous ones included, runs without your approval and its output is sent right away. ",
    ) +
        tr(
            "접속할 때 지문이나 기기 잠금을 확인합니다('SSH 잠그지 않음'을 켜면 확인하지 않음). 서버 주소, 아이디, 호스트 키는 암호화해 저장하고 비밀번호는 저장하지 않습니다. ",
            "Connecting requires your fingerprint or device lock (not if you turn on 'Never lock SSH'). The server address, username, and host key are stored encrypted, and the password is never stored. ",
        ) +
        tr(
            "실행한 시각, 서버, 명령, 종료 코드는 기기 안에만 기록하며 언제든 지울 수 있습니다. 자세한 내용은 설정의 SSH에 있습니다.",
            "The time, server, command, and exit code of each run are logged only on this device, and you can delete them at any time. Details are under SSH in Settings.",
        ),
    tr("CVE 조회", "CVE lookup") to tr(
        "'조회'를 눌렀을 때만, 붙여 넣은 패키지의 이름과 버전을 휴대폰이 Google이 운영하는 osv.dev에 직접 보냅니다. AI 제공사에는 'AI에게 물어보기'로 만든 질문을 보낼 때만 전달됩니다.",
        "Only when you tap 'Scan', your phone sends the names and versions of the packages you pasted directly to osv.dev, which Google runs. They reach the AI provider only when you send a question made with 'Ask the AI'.",
    ),
    tr("보내기 전 비밀 검사", "Secret check before sending") to tr(
        "AI에게 보낼 메시지, 명령 출력, 텍스트 첨부에 개인키, API 키, 비밀번호 대입문이 있는지 기기 안에서 검사하고 있으면 묻습니다. 모든 비밀을 찾지는 못하며 이미지, 메모리, 시스템 프롬프트는 검사하지 않습니다.",
        "Messages, command output, and text attachments going to the AI are checked on this device for private keys, API keys, and password assignments, and you are asked if any are found. The check cannot find every secret and does not cover images, memory, or the system prompt.",
    ),
    tr("/nc와 미리보기", "/nc and previews") to tr(
        "/nc는 입력한 주소로 암호화 없이 연결합니다. 웹 미리보기의 코드는 인터넷에 접속할 수 있으므로 실행하기 전에 확인하세요.",
        "/nc connects to the address you enter without encryption. Code in the web preview can access the internet, so check it before you run it.",
    ),
    tr("기기에 저장하는 정보", "Information stored on the device") to tr(
        "대화, 첨부 파일, 설정은 다른 앱이 읽을 수 없는 앱 전용 공간에 저장합니다. API 키, GitHub 토큰, SSH 서버 정보는 암호화합니다. ",
        "Chats, attachments, and settings are stored in the app's private storage, which other apps cannot read. API keys, the GitHub token, and SSH server details are encrypted. ",
    ) +
        tr("백업 파일에는 키가 없지만 대화는 암호화되지 않습니다.", "Backup files contain no keys, but the chats in them are not encrypted."),
    tr("삭제", "Deletion") to tr(
        "대화는 목록에서 삭제할 수 있고, 앱을 삭제하면 앱 전용 공간의 정보가 모두 지워집니다. 내보낸 파일과 제공사에 보낸 내용은 남을 수 있습니다.",
        "You can delete chats from the list, and uninstalling the app erases everything in its private storage. Exported files and content already sent to providers may remain.",
    ),
)

@Composable
fun AboutScreen(vm: ChatViewModel) {
    val context = LocalContext.current
    FullScreen(tr("개인정보·오픈소스 라이선스", "Privacy & open-source licenses"), { vm.screen = Screen.SETTINGS }, second = { Licenses() }) {
        val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName }
        Hint("Nodus $version")
        Section(tr("개인정보", "Privacy")) {
            privacy.forEach { (title, text) ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(title, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Hint(text)
                }
            }
        }
    }
}

@Composable
private fun Licenses() {
    val context = LocalContext.current
    val notices by produceState(emptyList<Notice>()) { value = loadNotices(context) }
    Section(tr("오픈소스 라이선스", "Open-source licenses")) {
        Hint(tr("이름을 누르면 전문이 표시됩니다.", "Tap a name to see the full text."))
        Column { notices.forEach { NoticeRow(it) } }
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
