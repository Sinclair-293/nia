package com.nia.studio.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nia.studio.ChatViewModel
import com.nia.studio.PickerTarget
import com.nia.studio.data.ModelInfo
import com.nia.studio.logic.contextLabel
import com.nia.studio.logic.priceLabel
import com.nia.studio.logic.searchModels

@Composable
fun ModelPickerScreen(vm: ChatViewModel) {
    val close = { vm.pickerTarget = null }
    BackHandler(onBack = close)
    var query by remember { mutableStateOf("") }
    val results = remember(vm.catalog, query) { searchModels(vm.catalog, query) }
    val fallback = vm.pickerTarget == PickerTarget.FALLBACK
    val selected = if (fallback) vm.settings.fallbackModel else vm.settings.primaryModel
    val list = rememberLazyListState()
    LaunchedEffect(query) { list.scrollToItem(0) }

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(close) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "뒤로") }
                Text(if (fallback) "예비 모델 선택" else "모델 선택", Modifier.weight(1f), fontSize = 18.sp)
                IconButton(vm::refreshModels, enabled = !vm.loadingModels) { Icon(Icons.Default.Refresh, "목록 새로고침") }
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                placeholder = { Text("검색 (예: claude, gpt mini, free)") },
                singleLine = true,
                trailingIcon = {
                    if (query.isNotEmpty()) IconButton({ query = "" }) { Icon(Icons.Default.Close, "검색어 지우기") }
                },
            )
            Text(
                if (vm.loadingModels && vm.catalog.isEmpty()) "목록을 불러오는 중"
                else "전체 ${vm.catalog.size}개 중 ${results.size}개",
                Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                fontSize = 12.sp,
                color = Palette.Muted,
            )
            vm.modelsError?.let {
                Text("목록을 새로 받지 못했습니다. $it", Modifier.padding(horizontal = 12.dp), color = Palette.Error, fontSize = 12.sp)
            }
            HorizontalDivider()
            LazyColumn(Modifier.fillMaxSize(), state = list) {
                val typed = query.trim()
                if ('/' in typed && vm.catalog.none { it.id == typed }) {
                    item {
                        Text(
                            "'$typed' 직접 사용",
                            Modifier.fillMaxWidth().clickable { vm.selectModel(typed) }.padding(12.dp),
                            color = Palette.Blue,
                        )
                        HorizontalDivider()
                    }
                }
                items(results, key = { it.id }) { ModelRow(it, it.id == selected) { vm.selectModel(it.id) } }
            }
        }
    }
}

@Composable
private fun ModelRow(model: ModelInfo, selected: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(if (selected) Palette.Selected else Color.Transparent)
            .clickable(enabled = model.chat, onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(model.name, fontSize = 14.sp, color = if (model.chat) Palette.Text else Palette.Muted)
        Text(model.id, fontSize = 12.sp, color = Palette.Muted)
        val context = if (model.contextLength > 0) " · 컨텍스트 ${contextLabel(model.contextLength)}" else ""
        Text(
            if (model.chat) priceLabel(model) + context else "채팅 불가 (${model.usage} 전용)",
            fontSize = 12.sp,
            color = Palette.Muted,
        )
    }
    HorizontalDivider()
}
