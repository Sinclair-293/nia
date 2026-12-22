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

@Composable
fun MemoryScreen(vm: ChatViewModel) {
    val p = vm.personalization
    var newItem by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<MemoryItem?>(null) }
    var showPrompt by remember { mutableStateOf(false) }

    FullScreen("메모리·맞춤 설정", { vm.screen = Screen.CHAT }) {
        Toggle(
            "메모리·맞춤 설정 적용",
            "모든 대화의 시스템 프롬프트에 아래 내용 포함",
            p.enabled,
        ) { v -> vm.updatePersonalization { it.copy(enabled = v) } }

        Section("장기 메모리") {
            p.memories.forEach { item ->
                Surface(color = Palette.Raised, contentColor = Palette.Text, shape = ControlShape) {
                    Row(Modifier.fillMaxWidth().padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(item.text, Modifier.weight(1f).padding(vertical = 10.dp), fontSize = 14.sp)
                        IconButton({ editing = item }) { Icon(Icons.Rounded.Edit, "수정") }
                        IconButton({
                            vm.updatePersonalization { it.copy(memories = it.memories.filterNot { m -> m.id == item.id }) }
                        }) { Icon(Icons.Rounded.Delete, "삭제") }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Field(
                    value = newItem,
                    onValueChange = { newItem = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("기억할 내용") },
                )
                PrimaryButton(
                    onClick = {
                        vm.updatePersonalization { it.copy(memories = it.memories + MemoryItem(text = newItem.trim())) }
                        newItem = ""
                    },
                    enabled = newItem.isNotBlank(),
                    modifier = Modifier.padding(start = 10.dp),
                ) { Text("추가") }
            }
        }

        Section("선호 사항") {
            Field(
                value = p.preferences,
                onValueChange = { v -> vm.updatePersonalization { it.copy(preferences = v) } },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("수준, 목적, 제약사항") },
                minLines = 3,
            )
        }

        Section("답변 형식") {
            Choices {
                FORMAT_CHIPS.keys.forEach { chip ->
                    val selected = chip in p.formatChips
                    Choice(
                        selected = selected,
                        onClick = {
                            vm.updatePersonalization {
                                it.copy(formatChips = if (selected) it.formatChips - chip else it.formatChips + chip)
                            }
                        },
                        label = chip,
                    )
                }
            }
            Field(
                value = p.customFormat,
                onValueChange = { v -> vm.updatePersonalization { it.copy(customFormat = v) } },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("추가 규칙") },
                minLines = 2,
            )
        }

        TextButton({ showPrompt = !showPrompt }) { Text(if (showPrompt) "최종 프롬프트 숨기기" else "최종 프롬프트 보기") }
        if (showPrompt) Hint(PromptBuilder.build(vm.settings, p))
    }

    editing?.let { item ->
        val save = { text: String ->
            vm.updatePersonalization {
                it.copy(memories = it.memories.map { m -> if (m.id == item.id) m.copy(text = text.trim()) else m })
            }
        }
        EditDialog("메모리 수정", item.text, { editing = null }, save) { value, onChange ->
            Field(value, onChange, Modifier.fillMaxWidth())
        }
    }
}
