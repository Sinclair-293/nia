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
import com.nodus.app.tr

@Composable
fun OpenRouterKeySection(vm: ChatViewModel) {
    val s = vm.settings
    var changingKey by remember { mutableStateOf(false) }
    Section(tr("API 키", "API key")) {
        if (s.apiKey.isBlank() || changingKey) {
            ApiKeyForm(vm, onSaved = { changingKey = false })
        } else {
            Text(tr("등록됨 …${s.apiKey.takeLast(4)}", "Registered …${s.apiKey.takeLast(4)}"), fontFamily = JetBrainsMono, fontSize = 14.sp)
        }
        if (s.apiKey.isNotBlank()) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SoftButton({ changingKey = !changingKey }) { Text(if (changingKey) tr("취소", "Cancel") else tr("변경", "Change")) }
                SoftButton(vm::removeApiKey) { Text(tr("삭제", "Delete")) }
            }
        }
    }
}

@Composable
fun ProviderKeysSection(vm: ChatViewModel) {
    Section(tr("승인 모델용 API 키", "API keys for approved models")) {
        Hint(tr(
            "Mythos·Cyber 모델은 제공사의 승인을 받은 조직만 쓸 수 있습니다. 승인받은 조직의 API 키를 등록하면 모델 목록의 잠금이 풀리고, OpenRouter를 거치지 않고 제공사에 직접 연결합니다. 다른 모델은 계속 OpenRouter 키로 연결합니다.",
            "Mythos and Cyber models are available only to organizations approved by the provider. Registering an approved organization's API key unlocks them in the model list and connects directly to the provider without going through OpenRouter. Other models keep using your OpenRouter key.",
        ))
        Provider.entries.forEach { ProviderKeyForm(vm, it) }
        Hint(tr(
            "요금은 제공사가 청구 · 사용액은 토큰 수와 목록 가격으로 계산한 추정치 · 대화는 그 제공사에만 전송하므로 다른 회사 모델로 자동 전환하거나 AI로 압축하지 않음 · 웹 검색 미지원",
            "Billed by the provider · usage is estimated from token counts and list prices · chats go only to that provider, so there is no automatic switch to another company's model and no AI compression · web search not supported",
        ))
    }
}

@Composable
fun DataPolicySection(vm: ChatViewModel) {
    val policy = vm.settings.policy
    val openPrivacy = rememberAccountPage("privacy")
    Section(tr("대화 데이터 보호", "Chat data protection")) {
        Choices {
            DataPolicy.entries.forEach { item ->
                Choice(policy == item, { vm.updateSettings { it.copy(dataPolicy = item.name) } }, item.label)
            }
        }
        Hint(
            when (policy) {
                DataPolicy.ANY -> tr(
                    "제공사에 따라 대화를 보관하거나 학습에 쓸 수 있습니다. 공개해도 되는 내용에만 쓰세요.",
                    "Some providers may retain your chats or use them for training. Use this only for content you could make public.",
                )
                DataPolicy.NO_TRAINING -> tr(
                    "대화를 모아 학습에 쓸 수 있는 제공사로는 보내지 않습니다. 학습 외의 목적으로는 보관할 수 있습니다. 무료 모델은 못 쓰는 경우가 많습니다.",
                    "Chats are not sent to providers that may collect them for training. They may still be retained for other purposes. Free models are often unavailable.",
                )
                DataPolicy.NO_RETENTION -> tr(
                    "답변한 뒤 대화를 보관하지 않는 제공사로만 보냅니다. 악용 방지용으로만 보관하는 곳은 포함됩니다. ",
                    "Chats are sent only to providers that do not retain them after answering. Providers that retain them only for abuse prevention are included. ",
                ) +
                    tr(
                        "그런 곳도 빼려면 OpenRouter 계정 설정에서 'ZDR only'를 고르세요.",
                        "To exclude those too, choose 'ZDR only' in your OpenRouter account settings.",
                    ) +
                    tr(
                        " OpenRouter는 모든 요청에서 아동 성착취물을 검사하며, 의심되는 내용은 이 설정과 상관없이 보관할 수 있습니다.",
                        " OpenRouter screens every request for child sexual abuse material and may retain suspected content regardless of this setting.",
                    )
            },
        )
        Hint(tr(
            "조건에 맞는 제공사가 없으면 보내지 않고 오류로 알립니다. 제공사의 정책은 OpenRouter가 분류한 정보를 따릅니다.",
            "If no provider qualifies, nothing is sent and an error is shown. Provider policies are as classified by OpenRouter.",
        ))
        Hint(tr(
            "웹 검색과 유료 PDF OCR을 맡는 회사, 위에 등록한 Anthropic·OpenAI 키로 직접 연결하는 모델에는 적용되지 않습니다.",
            "This does not apply to the companies that handle web search and paid PDF OCR, or to models connected directly with the Anthropic or OpenAI keys above.",
        ))
        SoftButton(openPrivacy) { Text(tr("OpenRouter 계정 설정", "OpenRouter account settings")) }
    }
}

@Composable
fun CreditsSection(vm: ChatViewModel) {
    val openTopUp = rememberTopUp()
    Section(tr("선불 크레딧", "Prepaid credit")) {
        Column {
            Hint(if (vm.balance?.isKeyLimit == true) tr("키 한도 잔여", "Key limit left") else tr("잔액", "Balance"))
            Text(
                vm.balance?.let { formatUsd(it.remaining) } ?: tr("확인 안 됨", "Not checked"),
                fontFamily = JetBrainsMono,
                fontWeight = FontWeight.Medium,
                fontSize = 22.sp,
                lineHeight = 30.sp,
                color = if (vm.balance?.let { it.remaining <= 0 } == true) Palette.Error else Palette.Text,
            )
        }
        vm.balanceError?.let { ErrorText(tr("잔액 조회 실패: $it", "Could not check the balance: $it") + if (vm.balance != null) tr(
            " (마지막으로 확인한 잔액 표시)",
            " (showing the last known balance)",
        ) else "") }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SoftButton(vm::refreshBalance) { Text(tr("새로고침", "Refresh")) }
            SoftButton(openTopUp) { Text(tr("충전", "Top up")) }
        }
        Hint(tr("잔액에 맞춰 답변 길이 자동 제한 · 부족하면 전송 차단", "Answer length is limited to fit your balance · sending is blocked if it is too low"))
    }
}

@Composable
fun LimitsSection(vm: ChatViewModel) {
    val s = vm.settings
    Section(tr("사용 한도", "Usage limits")) {
        Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            listOf(tr("오늘 사용", "Used today") to vm.usage.today, tr("누적 사용", "Used in total") to vm.usage.total).forEach { (label, amount) ->
                Column {
                    Hint(label)
                    Text(formatUsd(amount), fontFamily = JetBrainsMono, fontWeight = FontWeight.Medium, fontSize = 18.sp, lineHeight = 26.sp)
                }
            }
        }
        Toggle(
            tr("한도 잠금", "Limit lock"),
            tr("한도 도달 시 전송 차단 · 남은 한도에 맞춰 답변 길이 제한", "Blocks sending when a limit is reached · limits answer length to what is left"),
            s.budgetLock,
        ) { v -> vm.updateSettings { it.copy(budgetLock = v) } }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            NumberField(tr("일일 한도 ($)", "Daily limit ($)"), s.dailyLimit.toString(), Modifier.weight(1f)) { text ->
                parseLimit(text)?.let { v -> vm.updateSettings { it.copy(dailyLimit = v) } } != null
            }
            NumberField(tr("누적 한도 ($)", "Total limit ($)"), s.totalLimit.toString(), Modifier.weight(1f)) { text ->
                parseLimit(text)?.let { v -> vm.updateSettings { it.copy(totalLimit = v) } } != null
            }
        }
        Hint(tr("이 앱에서 쓴 금액 기준 · 0은 제한 없음 · 일일 사용량은 자정에 초기화", "Counts spending in this app only · 0 means no limit · daily usage resets at midnight"))
        Choices {
            SoftButton(vm::resetTodayUsage) { Text(tr("오늘 사용량 초기화", "Reset today's usage")) }
            SoftButton(vm::resetTotalUsage) { Text(tr("누적 사용량 초기화", "Reset total usage")) }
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
            label = { Text(tr("OpenRouter API 키", "OpenRouter API key")) },
            placeholder = { Text("sk-or-...") },
            singleLine = true,
            isError = vm.keyError != null,
            supportingText = vm.keyError?.let { { Text(it) } },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        )
        PrimaryButton({ vm.saveApiKey(key, onSaved) }, enabled = key.isNotBlank() && !vm.checkingKey) {
            Text(if (vm.checkingKey) tr("확인 중", "Checking") else tr("키 확인 후 저장", "Check and save key"))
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
            label = { Text(tr("${provider.label} API 키 (${provider.models})", "${provider.label} API key (${provider.models})")) },
            placeholder = { Text(provider.keyHint) },
            singleLine = true,
            isError = error != null,
            supportingText = error?.let { { Text(it) } },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        )
    } else {
        Text(tr(
            "${provider.label} 등록됨 …${saved.takeLast(4)}",
            "${provider.label} registered …${saved.takeLast(4)}",
        ), fontFamily = JetBrainsMono, fontSize = 14.sp)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (saved.isEmpty() || changing) {
            SoftButton({
                vm.saveProviderKey(provider, key) {
                    key = ""
                    changing = false
                }
            }, enabled = key.isNotBlank() && vm.checkingProvider == null) {
                Text(if (vm.checkingProvider == provider) tr(
                    "확인 중",
                    "Checking",
                ) else tr("${provider.label} 키 확인 후 저장", "Check and save ${provider.label} key"))
            }
        }
        if (saved.isNotEmpty()) {
            SoftButton({ changing = !changing }) { Text(if (changing) tr("취소", "Cancel") else tr("변경", "Change")) }
            SoftButton({
                changing = false
                vm.removeProviderKey(provider)
            }) { Text(tr("삭제", "Delete")) }
        }
    }
}

private fun parseLimit(text: String): Double? = text.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }
