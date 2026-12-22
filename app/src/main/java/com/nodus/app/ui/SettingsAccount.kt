package com.nodus.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.key
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nodus.app.ChatViewModel
import com.nodus.app.logic.DataPolicy
import com.nodus.app.logic.formatUsd
import com.nodus.app.logic.policy
import com.nodus.app.net.Provider

@Composable
fun OpenRouterKeySection(vm: ChatViewModel) {
    val s = vm.settings
    var changingKey by remember { mutableStateOf(false) }
    Section("API 키") {
        if (s.apiKey.isBlank() || changingKey) {
            ApiKeyForm(vm, onSaved = { changingKey = false })
        } else {
            Text("등록됨 …${s.apiKey.takeLast(4)}", fontFamily = JetBrainsMono, fontSize = 14.sp)
        }
        if (s.apiKey.isNotBlank()) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SoftButton({ changingKey = !changingKey }) { Text(if (changingKey) "취소" else "변경") }
                SoftButton(vm::removeApiKey) { Text("삭제") }
            }
        }
    }
}

@Composable
fun ProviderKeysSection(vm: ChatViewModel) {
    Section("승인 모델용 API 키") {
        Hint("Mythos·Cyber 모델은 제공사의 승인을 받은 조직만 쓸 수 있습니다. 승인받은 조직의 API 키를 등록하면 모델 목록의 잠금이 풀리고, OpenRouter를 거치지 않고 제공사에 직접 연결합니다. 다른 모델은 계속 OpenRouter 키로 연결합니다.")
        Provider.entries.forEach { ProviderKeyForm(vm, it) }
        Hint("요금은 제공사가 청구 · 사용액은 토큰 수와 목록 가격으로 계산한 추정치 · 대화는 그 제공사에만 전송하므로 다른 회사 모델로 자동 전환하거나 AI로 압축하지 않음 · 웹 검색 미지원")
    }
}

@Composable
fun DataPolicySection(vm: ChatViewModel) {
    val policy = vm.settings.policy
    val openPrivacy = rememberAccountPage("privacy")
    Section("대화 데이터 보호") {
        Choices {
            DataPolicy.entries.forEach { item ->
                Choice(policy == item, { vm.updateSettings { it.copy(dataPolicy = item.name) } }, item.label)
            }
        }
        Hint(
            when (policy) {
                DataPolicy.ANY -> "제공사에 따라 대화를 보관하거나 학습에 쓸 수 있습니다. 공개해도 되는 내용에만 쓰세요."
                DataPolicy.NO_TRAINING -> "대화를 모아 학습에 쓸 수 있는 제공사로는 보내지 않습니다. 학습 외의 목적으로는 보관할 수 있습니다. 무료 모델은 못 쓰는 경우가 많습니다."
                DataPolicy.NO_RETENTION -> "답변한 뒤 대화를 보관하지 않는 제공사로만 보냅니다. 악용 방지용으로만 보관하는 곳은 포함됩니다. " +
                    "그런 곳도 빼려면 OpenRouter 계정 설정에서 'ZDR only'를 고르세요."
            },
        )
        Hint("조건에 맞는 제공사가 없으면 보내지 않고 오류로 알립니다. 제공사의 정책은 OpenRouter가 분류한 정보를 따릅니다.")
        Hint("웹 검색과 유료 PDF OCR을 맡는 회사, 위에 등록한 Anthropic·OpenAI 키로 직접 연결하는 모델에는 적용되지 않습니다.")
        SoftButton(openPrivacy) { Text("OpenRouter 계정 설정") }
    }
}

@Composable
fun CreditsSection(vm: ChatViewModel) {
    val openTopUp = rememberTopUp()
    Section("선불 크레딧") {
        Column {
            Hint(if (vm.balance?.isKeyLimit == true) "키 한도 잔여" else "잔액")
            Text(
                vm.balance?.let { formatUsd(it.remaining) } ?: "확인 안 됨",
                fontFamily = JetBrainsMono,
                fontWeight = FontWeight.Medium,
                fontSize = 22.sp,
                lineHeight = 30.sp,
                color = if (vm.balance?.let { it.remaining <= 0 } == true) Palette.Error else Palette.Text,
            )
        }
        vm.balanceError?.let { ErrorText("잔액 조회 실패: $it" + if (vm.balance != null) " (마지막으로 확인한 잔액 표시)" else "") }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SoftButton(vm::refreshBalance) { Text("새로고침") }
            SoftButton(openTopUp) { Text("충전") }
        }
        Hint("잔액에 맞춰 답변 길이 자동 제한 · 부족하면 전송 차단")
    }
}

@Composable
fun LimitsSection(vm: ChatViewModel) {
    val s = vm.settings
    Section("사용 한도") {
        Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            listOf("오늘 사용" to vm.usage.today, "누적 사용" to vm.usage.total).forEach { (label, amount) ->
                Column {
                    Hint(label)
                    Text(formatUsd(amount), fontFamily = JetBrainsMono, fontWeight = FontWeight.Medium, fontSize = 18.sp, lineHeight = 26.sp)
                }
            }
        }
        Toggle(
            "한도 잠금",
            "한도 도달 시 전송 차단 · 남은 한도에 맞춰 답변 길이 제한",
            s.budgetLock,
        ) { v -> vm.updateSettings { it.copy(budgetLock = v) } }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            NumberField("일일 한도 ($)", s.dailyLimit.toString(), Modifier.weight(1f)) { text ->
                parseLimit(text)?.let { v -> vm.updateSettings { it.copy(dailyLimit = v) } } != null
            }
            NumberField("누적 한도 ($)", s.totalLimit.toString(), Modifier.weight(1f)) { text ->
                parseLimit(text)?.let { v -> vm.updateSettings { it.copy(totalLimit = v) } } != null
            }
        }
        Hint("이 앱에서 쓴 금액 기준 · 0은 제한 없음 · 일일 사용량은 자정에 초기화")
        Choices {
            SoftButton(vm::resetTodayUsage) { Text("오늘 사용량 초기화") }
            SoftButton(vm::resetTotalUsage) { Text("누적 사용량 초기화") }
        }
    }
}

/** 키를 OpenRouter에 확인한 뒤에만 저장한다. */
@Composable
fun ApiKeyForm(vm: ChatViewModel, onSaved: () -> Unit = {}) {
    var key by remember { mutableStateOf("") }
    DisposableEffect(vm) { onDispose(vm::clearKeyError) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Field(
            value = key,
            onValueChange = { key = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("OpenRouter API 키") },
            placeholder = { Text("sk-or-...") },
            singleLine = true,
            isError = vm.keyError != null,
            supportingText = vm.keyError?.let { { Text(it) } },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        )
        PrimaryButton({ vm.saveApiKey(key, onSaved) }, enabled = key.isNotBlank() && !vm.checkingKey) {
            Text(if (vm.checkingKey) "확인 중" else "키 확인 후 저장")
        }
    }
}

@Composable
private fun ProviderKeyForm(vm: ChatViewModel, provider: Provider) {
    val saved = provider.key(vm.settings)
    var changing by remember { mutableStateOf(false) }
    var key by remember { mutableStateOf("") }
    val error = vm.providerError?.takeIf { it.first == provider }?.second
    DisposableEffect(vm) { onDispose(vm::clearProviderError) }
    if (saved.isEmpty() || changing) {
        Field(
            value = key,
            onValueChange = { key = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("${provider.label} API 키 (${provider.models})") },
            placeholder = { Text(provider.keyHint) },
            singleLine = true,
            isError = error != null,
            supportingText = error?.let { { Text(it) } },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        )
    } else {
        Text("${provider.label} 등록됨 …${saved.takeLast(4)}", fontFamily = JetBrainsMono, fontSize = 14.sp)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (saved.isEmpty() || changing) {
            SoftButton({
                vm.saveProviderKey(provider, key) {
                    key = ""
                    changing = false
                }
            }, enabled = key.isNotBlank() && vm.checkingProvider == null) {
                Text(if (vm.checkingProvider == provider) "확인 중" else "${provider.label} 키 확인 후 저장")
            }
        }
        if (saved.isNotEmpty()) {
            SoftButton({ changing = !changing }) { Text(if (changing) "취소" else "변경") }
            SoftButton({
                changing = false
                vm.removeProviderKey(provider)
            }) { Text("삭제") }
        }
    }
}

private fun parseLimit(text: String): Double? = text.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }
