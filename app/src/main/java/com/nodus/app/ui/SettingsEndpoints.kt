package com.nodus.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nodus.app.ChatViewModel
import com.nodus.app.data.Endpoint
import com.nodus.app.logic.EndpointPreset
import com.nodus.app.logic.infos
import com.nodus.app.plural
import com.nodus.app.tr

/** 화면에서 새로 등록하는 중임을 나타내는 이름. 실제 이름은 비어 있을 수 없다. */
private const val NEW = ""

@Composable
fun EndpointsSection(vm: ChatViewModel) {
    var form by remember { mutableStateOf<String?>(null) }
    Section(tr("AI 서버 (OpenRouter 외)", "AI servers (other than OpenRouter)")) {
        Hint(tr(
            "내 PC의 Ollama·LM Studio·vLLM, Hugging Face, Google AI Studio, NVIDIA, Groq처럼 OpenAI 방식의 API를 받는 곳을 등록하면 그 모델을 채팅과 병렬 작업에 쓸 수 있습니다. 모델 목록에는 @이름/모델로 나옵니다.",
            "Register any place that accepts the OpenAI-style API, such as Ollama, LM Studio, or vLLM on your PC, Hugging Face, Google AI Studio, NVIDIA, or Groq, and use its models in chats and parallel work. They appear in the model list as @name/model.",
        ))
        vm.settings.endpoints.forEach { endpoint ->
            key(endpoint.name) {
                if (form == endpoint.name) EndpointForm(vm, endpoint) { form = null }
                else EndpointCard(vm, endpoint) { form = endpoint.name }
            }
        }
        if (form == NEW) EndpointForm(vm, null) { form = null }
        else SoftButton({ form = NEW }) { Text(tr("서버 추가", "Add a server")) }
        Hint(tr(
            "대화는 등록한 서버로만 바로 보내고 OpenRouter를 거치지 않습니다 · 웹 검색, AI 압축, '대화 데이터 보호' 설정은 적용되지 않음 · 보관과 학습은 그 서버의 정책을 따름",
            "Chats go straight to the registered server and not through OpenRouter · web search, AI compression, and the Chat data protection setting do not apply · retention and training follow that server's policy",
        ))
    }
}

@Composable
private fun EndpointCard(vm: ChatViewModel, endpoint: Endpoint, onEdit: () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    val count = remember(endpoint) { endpoint.infos().size }
    Column {
        Text("@${endpoint.name}", fontFamily = JetBrainsMono, fontWeight = FontWeight.Medium, fontSize = 15.sp)
        Meta(endpoint.url, maxLines = 2)
        Meta(listOfNotNull(
            tr("모델 ${count}개", plural(count, "model")),
            if (endpoint.key.isEmpty()) tr("키 없음", "no key") else tr("키 …${endpoint.key.takeLast(4)}", "key …${endpoint.key.takeLast(4)}"),
        ).joinToString(" · "))
    }
    Toggle(
        tr("요금 없음", "No charge"),
        tr("요금이 나오지 않는 곳이면 켜세요 · 끄면 사용액에 잡히지 않고, 한도 잠금이 켜져 있을 때 전송 차단", "Turn on if this place does not charge you · when off, its use is not counted, and sending is blocked while Limit lock is on"),
        endpoint.free,
    ) { vm.endpoints.setFree(endpoint.name, it) }
    Choices {
        Box {
            var open by remember { mutableStateOf(false) }
            SoftButton({ open = true }) { Text(tr("주력 모델 고르기", "Choose primary model")) }
            ModelDropdown(vm, open, vm.settings.primaryModel, { open = false }, search = "@${endpoint.name}/") { vm.selectModel(it) }
        }
        SoftButton({ vm.endpoints.refresh(endpoint.name) }, enabled = !vm.endpoints.checking) { Text(tr("모델 새로고침", "Refresh models")) }
        SoftButton(onEdit) { Text(tr("수정", "Edit")) }
        SoftButton({ vm.endpoints.remove(endpoint.name) }) { Text(tr("삭제", "Delete")) }
    }
}

@Composable
private fun EndpointForm(vm: ChatViewModel, old: Endpoint?, onClose: () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    var preset by remember { mutableStateOf(EndpointPreset.OTHER) }
    var name by remember { mutableStateOf(old?.name.orEmpty()) }
    var address by remember { mutableStateOf(old?.url.orEmpty()) }
    var apiKey by remember { mutableStateOf("") }
    var typed by remember { mutableStateOf(old?.typed.orEmpty().joinToString("\n")) }
    var free by remember { mutableStateOf(old?.free ?: false) }
    DisposableEffect(vm) { onDispose(vm.endpoints::clearError) }
    if (old == null) {
        Choices {
            EndpointPreset.entries.forEach { item ->
                Choice(item == preset, {
                    preset = item
                    name = item.slug
                    address = item.url
                    free = item.free
                }, item.label)
            }
        }
        Field(name, { name = it }, Modifier.fillMaxWidth(), label = { Text(tr("이름 (나중에 바꿀 수 없음)", "Name (cannot be changed later)")) }, placeholder = { Text("mypc") }, singleLine = true)
    } else {
        Text("@${old.name}", fontFamily = JetBrainsMono, fontWeight = FontWeight.Medium, fontSize = 15.sp)
    }
    Field(
        value = address,
        onValueChange = { address = it },
        modifier = Modifier.fillMaxWidth(),
        label = { Text(tr("주소", "Address")) },
        placeholder = { Text("https://example.com/v1") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
    )
    if (preset.local || address.trim().startsWith("http://", ignoreCase = true)) Hint(tr(
        "PC의 주소로 바꾸세요. localhost는 이 휴대폰을 가리킵니다. PC에서 다른 기기의 접속을 허용해야 합니다(Ollama는 OLLAMA_HOST=0.0.0.0, LM Studio는 Serve on Local Network). http는 같은 Wi-Fi나 Tailscale 주소에만 보내며, Wi-Fi 안에서는 암호화되지 않고 Tailscale은 암호화됩니다.",
        "Change this to your PC's address. localhost means this phone. The PC has to accept other devices (OLLAMA_HOST=0.0.0.0 for Ollama, Serve on Local Network for LM Studio). http is used only for addresses on the same Wi-Fi or Tailscale; it is not encrypted over Wi-Fi, while Tailscale encrypts it.",
    ))
    if (preset == EndpointPreset.OLLAMA) Hint(tr(
        "Ollama는 VRAM이 24GB보다 적으면 기본으로 약 4,000토큰까지만 읽고, 넘친 앞부분은 알리지 않고 버릴 수 있습니다. 긴 대화나 병렬 작업에는 PC에서 OLLAMA_CONTEXT_LENGTH를 늘리세요.",
        "With less than 24 GB of VRAM, Ollama reads only about 4,000 tokens by default and may drop the earlier part without telling you. For long chats or parallel work, raise OLLAMA_CONTEXT_LENGTH on the PC.",
    ))
    Field(
        value = apiKey,
        onValueChange = { apiKey = it },
        modifier = Modifier.fillMaxWidth(),
        label = { Text(if (old?.key.isNullOrEmpty()) tr("API 키 (필요 없으면 비움)", "API key (leave empty if not needed)") else tr("API 키 (비우면 그대로)", "API key (leave empty to keep)")) },
        placeholder = { Text(preset.keyHint) },
        supportingText = if (old?.key.isNullOrEmpty()) null else ({ Text(tr("다른 서버의 주소로 바꾸면 저장된 키는 지워집니다.", "The saved key is removed if you change to another server's address.")) }),
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
    )
    Field(
        value = typed,
        onValueChange = { typed = it },
        modifier = Modifier.fillMaxWidth(),
        label = { Text(tr("모델 이름 직접 추가 (선택)", "Add model names (optional)")) },
        supportingText = { Text(tr("목록에 없는 모델만 · 한 줄에 하나", "Only for models not in the list · one per line")) },
        maxLines = 6,
    )
    Toggle(tr("요금 없음", "No charge"), tr("내 PC거나 무료로만 쓰는 곳이면 켜세요.", "Turn on for your own PC or a place you use only for free."), free) { free = it }
    vm.endpoints.error?.let { ErrorText(it) }
    Choices {
        PrimaryButton({ vm.endpoints.save(old?.name, name, address, apiKey, free, typed, onClose) }, enabled = address.isNotBlank() && !vm.endpoints.checking) {
            Text(if (vm.endpoints.checking) tr("확인 중", "Checking") else tr("연결 확인 후 저장", "Check connection and save"))
        }
        SoftButton(onClose) { Text(tr("취소", "Cancel")) }
    }
}
