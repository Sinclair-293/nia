package com.nodus.app.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nodus.app.ChatViewModel
import com.nodus.app.Screen
import com.nodus.app.data.MemoryItem
import com.nodus.app.logic.FORMAT_CHIPS
import com.nodus.app.logic.PromptBuilder
import com.nodus.app.logic.Secrets
import com.nodus.app.tr

@Composable
fun MemoryScreen(vm: ChatViewModel) {
    val p = vm.personalization
    var newItem by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<MemoryItem?>(null) }

    FullScreen(tr("메모리·맞춤 설정", "Memory & personalization"), { vm.screen = Screen.CHAT }, second = { FormatSettings(vm) }) {
        Toggle(
            tr("메모리·맞춤 설정 적용", "Use memory & personalization"),
            tr("모든 대화의 시스템 프롬프트에 아래 내용 포함", "Adds the content below to the system prompt of every chat"),
            p.enabled,
        ) { v -> vm.updatePersonalization { it.copy(enabled = v) } }
        val secrets = remember(p) { Secrets.find((p.memories.map { it.text } + p.preferences + p.customFormat).joinToString("\n")) }
        if (secrets.isNotEmpty()) ErrorText(tr(
            "비밀로 보이는 값이 있습니다: ${secrets.joinToString { it.label }}. 이 화면의 내용은 묻지 않고 질문마다 AI에게 전송되니 지우세요.",
            "This looks like it contains a secret: ${secrets.joinToString { it.label }}. Everything here is sent to the AI with every question without asking, so remove it.",
        ))

        Section(tr("장기 메모리", "Long-term memory")) {
            p.memories.forEach { item ->
                Surface(color = Palette.Raised, contentColor = Palette.Text, shape = ControlShape) {
                    Row(Modifier.fillMaxWidth().padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(item.text, Modifier.weight(1f).padding(vertical = 10.dp), fontSize = 14.sp)
                        IconButton({ editing = item }) { Icon(Icons.Rounded.Edit, tr("수정", "Edit")) }
                        IconButton({
                            vm.updatePersonalization { it.copy(memories = it.memories.filterNot { m -> m.id == item.id }) }
                        }) { Icon(Icons.Rounded.Delete, tr("삭제", "Delete")) }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Field(
                    value = newItem,
                    onValueChange = { newItem = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text(tr("기억할 내용", "Something to remember")) },
                )
                PrimaryButton(
                    onClick = {
                        vm.updatePersonalization { it.copy(memories = it.memories + MemoryItem(text = newItem.trim())) }
                        newItem = ""
                    },
                    enabled = newItem.isNotBlank(),
                    modifier = Modifier.padding(start = 10.dp),
                ) { Text(tr("추가", "Add")) }
            }
        }
    }

    editing?.let { item ->
        val save = { text: String ->
            vm.updatePersonalization {
                it.copy(memories = it.memories.map { m -> if (m.id == item.id) m.copy(text = text.trim()) else m })
            }
        }
        EditDialog(tr("메모리 수정", "Edit memory"), item.text, { editing = null }, save) { value, onChange ->
            Field(value, onChange, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun FormatSettings(vm: ChatViewModel) {
    val p = vm.personalization
    var showPrompt by remember { mutableStateOf(false) }

    Section(tr("선호 사항", "Preferences")) {
        Field(
            value = p.preferences,
            onValueChange = { v -> vm.updatePersonalization { it.copy(preferences = v) } },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text(tr("수준, 목적, 제약사항", "Your level, goals, and constraints")) },
            minLines = 3,
        )
    }

    Section(tr("답변 형식", "Answer format")) {
        Choices {
            FORMAT_CHIPS.forEach { chip ->
                val selected = chip.id in p.formatChips
                Choice(
                    selected = selected,
                    onClick = {
                        vm.updatePersonalization {
                            it.copy(formatChips = if (selected) it.formatChips - chip.id else it.formatChips + chip.id)
                        }
                    },
                    label = chip.label,
                )
            }
        }
        Field(
            value = p.customFormat,
            onValueChange = { v -> vm.updatePersonalization { it.copy(customFormat = v) } },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text(tr("추가 규칙", "Additional rules")) },
            minLines = 2,
        )
    }

    TextButton({ showPrompt = !showPrompt }) { Text(if (showPrompt) tr(
        "최종 프롬프트 숨기기",
        "Hide final prompt",
    ) else tr("최종 프롬프트 보기", "Show final prompt")) }
    if (showPrompt) Hint(PromptBuilder.build(vm.settings, p, vm.lock.rules.autoRun))
}
