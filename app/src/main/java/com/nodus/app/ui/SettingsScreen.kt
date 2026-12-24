package com.nodus.app.ui

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.nodus.app.AppLanguage
import com.nodus.app.ChatViewModel
import com.nodus.app.Screen
import com.nodus.app.data.PdfEngine
import com.nodus.app.data.PresetMode
import com.nodus.app.tr

@Composable
fun SettingsScreen(vm: ChatViewModel) {
    FullScreen(tr("설정", "Settings"), { vm.screen = Screen.CHAT }, second = { AnswerSettings(vm) }) {
        LanguageSection(vm)
        OpenRouterKeySection(vm)
        ProviderKeysSection(vm)
        DataPolicySection(vm)
        CreditsSection(vm)
        Section(tr("GitHub 연동", "GitHub")) { GitHubForm(vm) }
        SshSection(vm)
        Section(tr("CVE 조회 (OSV)", "CVE lookup (OSV)")) {
            Hint(tr(
                "pip·npm 등 패키지의 알려진 취약점을 폰이 osv.dev에 직접 조회합니다. 패키지 목록은 AI 제공사로 가지 않습니다.",
                "Your phone queries osv.dev directly for known vulnerabilities in pip/npm and other packages. The package list does not go to the AI provider.",
            ))
            SoftButton({ vm.screen = Screen.CVE }, Modifier.fillMaxWidth()) { Text(tr("CVE 조회 열기", "Open CVE lookup")) }
        }
        LockSection(vm)
        DangerSection(vm)
        ModelsSection(vm)
        NotificationsSection(vm)
    }
}

/** 답변 방식에 관한 설정 */
@Composable
private fun AnswerSettings(vm: ChatViewModel) {
    ReasoningSection(vm)
    CachingSection(vm)
    LimitsSection(vm)
    WebSearchSection(vm)
    AnswerQualitySection(vm)
    ParallelSection(vm)
    PdfSection(vm)
    SoftButton({ vm.screen = Screen.MEMORY }, Modifier.fillMaxWidth()) { Text(tr("메모리·맞춤 설정", "Memory & personalization")) }
    SystemPromptSection(vm)
    SoftButton({ vm.screen = Screen.ABOUT }, Modifier.fillMaxWidth()) { Text(tr("개인정보·오픈소스 라이선스", "Privacy & open-source licenses")) }
}

/** 읽지 못하는 언어로 바꿨을 때도 찾을 수 있게 맨 위에 두고 제목에 두 언어를 함께 적는다. */
@Composable
private fun LanguageSection(vm: ChatViewModel) {
    val chosen = AppLanguage.of(vm.settings.language)
    Section("언어 · Language") {
        Choices {
            AppLanguage.entries.forEach { item ->
                Choice(item == chosen, { vm.updateSettings { it.copy(language = item.name) } }, item.label)
            }
        }
        Hint(tr(
            "화면과 AI 답변에 적용 · 이미 만든 대화는 바뀌지 않음",
            "Applies to the app · AI answers follow the language you write in · existing chats stay as they are",
        ))
    }
}

@Composable
private fun NotificationsSection(vm: ChatViewModel) {
    val s = vm.settings
    val context = LocalContext.current
    // 시스템 설정에서 알림을 끄면 켜져 있어도 오지 않으므로, 돌아올 때마다 확인해 실제 상태를 보여 준다.
    var allowed by remember { mutableStateOf(notificationsAllowed(context)) }
    LifecycleResumeEffect(context) {
        allowed = notificationsAllowed(context)
        onPauseOrDispose {}
    }
    Section(tr("알림", "Notifications")) {
        val fail = LocalFail.current
        val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            allowed = notificationsAllowed(context)
            if (granted) vm.updateSettings { it.copy(notifyDone = true) }
            else fail(tr(
                "알림 권한이 꺼져 있습니다. 시스템 설정에서 Nodus의 알림을 허용하세요.",
                "Notifications are turned off. Allow notifications for Nodus in system settings.",
            ))
        }
        Toggle(tr("답변 완료 알림", "Notify when an answer is ready"), tr(
            "다른 앱을 쓰는 동안 답변이 끝나면 알림 · 답변 내용은 표시하지 않음",
            "Notifies you when an answer finishes while you use another app · the answer itself is not shown",
        ), s.notifyDone && allowed) { on ->
            if (on) permission.launch(Manifest.permission.POST_NOTIFICATIONS) else vm.updateSettings { it.copy(notifyDone = false) }
        }
    }
}

private fun notificationsAllowed(context: Context) = context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()

@Composable
private fun PdfSection(vm: ChatViewModel) {
    val s = vm.settings
    Section(tr("PDF 처리", "PDF handling")) {
        Choices {
            PdfEngine.entries.forEach { item ->
                Choice(s.pdfEngine == item.name, { vm.updateSettings { it.copy(pdfEngine = item.name) } }, item.label)
            }
        }
        Hint(tr(
            "자동: PDF를 직접 읽지 못하는 모델은 유료 OCR 사용 (1,000쪽당 $2). 스캔한 PDF는 무료 텍스트 추출로 읽을 수 없습니다.",
            "Auto: models that cannot read PDFs directly use paid OCR ($2 per 1,000 pages). Free text extraction cannot read scanned PDFs.",
        ))
    }
}

@Composable
private fun SystemPromptSection(vm: ChatViewModel) {
    val s = vm.settings
    Section(tr("시스템 프롬프트", "System prompt")) {
        val mode = PresetMode.of(s.mode)
        Choices {
            PresetMode.entries.forEach { item ->
                Choice(item == mode, { vm.updateSettings { it.copy(mode = item.name) } }, item.label)
            }
        }
        Field(
            value = s.promptOverrides[mode.name] ?: mode.prompt,
            onValueChange = { v -> vm.updateSettings { it.copy(promptOverrides = it.promptOverrides + (mode.name to v)) } },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(tr("${mode.label} 기본 프롬프트", "${mode.label} default prompt")) },
            supportingText = { Text(tr("비워 두면 내장 프롬프트 사용 · 토큰 절약을 위해 영어로 전송, 답변은 한국어", "Leave empty to use the built-in prompt")) },
            minLines = 5,
            maxLines = 14,
        )
        if (mode.name in s.promptOverrides) {
            SoftButton({ vm.updateSettings { it.copy(promptOverrides = it.promptOverrides - mode.name) } }) {
                Text(tr("내장 프롬프트로 복원", "Restore built-in prompt"))
            }
        }
    }
}
