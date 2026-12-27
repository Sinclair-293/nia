package com.nodus.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nodus.app.ChatViewModel
import com.nodus.app.state.SecretGuard
import com.nodus.app.tr

/** 보내려는 내용에 비밀로 보이는 것이 있을 때 묻는 창. 종류와 있는 곳만 알리고 값은 보여 주지 않는다. */
@Composable
fun SecretDialog(vm: ChatViewModel, question: SecretGuard.Question) = AlertDialog(
    onDismissRequest = vm::cancelSecrets,
    modifier = Modifier.wideDialog(),
    properties = WideDialog,
    shape = DialogShape,
    title = { Text(tr("비밀로 보이는 값이 있습니다", "This looks like it contains secrets")) },
    text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            question.found.forEach { (place, kinds) -> ErrorText("· $place: ${kinds.joinToString { it.label }}") }
            Text(tr(
                "아직 보내지 않았습니다. 그대로 보내면 OpenRouter와 모델 제공사(등록한 AI 서버의 모델이면 그 서버)에 전달되며 되돌릴 수 없습니다.",
                "Nothing has been sent yet. If you send it as is, it goes to OpenRouter and the model provider (or to your registered AI server, for its models) and cannot be taken back.",
            ))
            Hint(if (question.onlyRequest) tr(
                "가리면 지금 보내는 요청에서만 가리고, 대화에 저장된 내용은 그대로 둡니다. 모든 비밀을 찾지는 못하며 이미지, 메모리, 시스템 프롬프트는 검사하지 않습니다.",
                "Masking applies only to the requests being sent now, and what is saved in the chat stays as it is. This check cannot find every secret and does not cover images, memory, or the system prompt.",
            ) else tr(
                "가리면 대화에도 가린 채로 저장되고 원래 값은 남지 않습니다. 모든 비밀을 찾지는 못하며 이미지, 메모리, 시스템 프롬프트는 검사하지 않습니다.",
                "If you mask it, the chat keeps the masked version and the original value is gone. This check cannot find every secret and does not cover images, memory, or the system prompt.",
            ))
        }
    },
    confirmButton = {
        Choices {
            TextButton(vm::cancelSecrets) { Text(tr("취소", "Cancel")) }
            TextButton({ vm.answerSecrets(question, mask = false) }) { Text(tr("그대로 보내기", "Send as is"), color = Palette.Error) }
            PrimaryButton({ vm.answerSecrets(question, mask = true) }) { Text(tr("가리고 보내기", "Mask and send")) }
        }
    },
)
