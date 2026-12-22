package com.nodus.app.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.nodus.app.ChatViewModel
import com.nodus.app.Screen
import com.nodus.app.data.PdfEngine
import com.nodus.app.data.PresetMode
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(vm: ChatViewModel) {
    FullScreen("설정", { vm.screen = Screen.CHAT }) {
        OpenRouterKeySection(vm)
        ProviderKeysSection(vm)
        DataPolicySection(vm)
        CreditsSection(vm)
        Section("GitHub 연동") { GitHubForm(vm) }
        ModelsSection(vm)
        NotificationsSection(vm)
        ReasoningSection(vm)
        CachingSection(vm)
        LimitsSection(vm)
        WebSearchSection(vm)
        AnswerQualitySection(vm)
        PdfSection(vm)
        SoftButton({ vm.screen = Screen.MEMORY }, Modifier.fillMaxWidth()) { Text("메모리·맞춤 설정") }
        SystemPromptSection(vm)
        SoftButton({ vm.screen = Screen.ABOUT }, Modifier.fillMaxWidth()) { Text("개인정보·오픈소스 라이선스") }
    }
}

@Composable
private fun NotificationsSection(vm: ChatViewModel) {
    val s = vm.settings
    Section("알림") {
        val fail = LocalFail.current
        val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) vm.updateSettings { it.copy(notifyDone = true) }
            else fail("알림 권한이 꺼져 있습니다. 시스템 설정에서 Nodus의 알림을 허용하세요.")
        }
        Toggle("답변 완료 알림", "다른 앱을 쓰는 동안 답변이 끝나면 알림 · 답변 내용은 표시하지 않음", s.notifyDone) { on ->
            if (on) permission.launch(Manifest.permission.POST_NOTIFICATIONS) else vm.updateSettings { it.copy(notifyDone = false) }
        }
    }
}

@Composable
private fun PdfSection(vm: ChatViewModel) {
    val s = vm.settings
    Section("PDF 처리") {
        Choices {
            PdfEngine.entries.forEach { item ->
                Choice(s.pdfEngine == item.name, { vm.updateSettings { it.copy(pdfEngine = item.name) } }, item.label)
            }
        }
        Hint("자동: PDF를 직접 읽지 못하는 모델은 유료 OCR 사용 (1,000쪽당 $2). 스캔한 PDF는 무료 텍스트 추출로 읽을 수 없습니다.")
    }
}

@Composable
private fun SystemPromptSection(vm: ChatViewModel) {
    val s = vm.settings
    Section("시스템 프롬프트") {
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
            label = { Text("${mode.label} 기본 프롬프트") },
            supportingText = { Text("비워 두면 내장 프롬프트 사용") },
            minLines = 5,
            maxLines = 14,
        )
        if (mode.name in s.promptOverrides) {
            SoftButton({ vm.updateSettings { it.copy(promptOverrides = it.promptOverrides - mode.name) } }) {
                Text("내장 프롬프트로 복원")
            }
        }
    }
}
