package com.nia.studio.ui

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nia.studio.ChatViewModel
import com.nia.studio.Screen
import com.nia.studio.data.ModelInfo
import com.nia.studio.data.PresetMode
import com.nia.studio.logic.contextLabel
import com.nia.studio.logic.expiryLabel
import com.nia.studio.logic.find
import com.nia.studio.logic.formatUsd
import com.nia.studio.logic.priceLabel
import com.nia.studio.logic.rouletteCandidates
import com.nia.studio.logic.searchModels
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TopBar(vm: ChatViewModel, onMenu: () -> Unit) {
    Column(Modifier.background(Palette.Background).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onMenu, Modifier.size(36.dp, 40.dp)) { Icon(Icons.Rounded.Menu, "대화 목록", Modifier.size(20.dp)) }
            Text(
                "api_connection",
                Modifier.combinedClickable(onClick = {}, onLongClick = { vm.stealth = true }).padding(vertical = 8.dp),
                fontFamily = JetBrainsMono,
                fontSize = 13.sp,
                maxLines = 1,
            )
            val balance = vm.balance
            Text(
                when {
                    balance == null -> "$ - / "
                    balance.isKeyLimit -> "한도 ${formatUsd(balance.remaining)}/"
                    else -> "${formatUsd(balance.remaining)} / "
                } + "오늘 ${formatUsd(vm.usage.today)}",
                Modifier.weight(1f).clickable(onClick = vm::refreshBalance).padding(horizontal = 4.dp, vertical = 8.dp),
                fontFamily = JetBrainsMono,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End,
                color = if (balance != null && balance.remaining <= 0) Palette.Error else Palette.Muted,
            )
            IconButton(vm.github::openSheet, Modifier.size(36.dp, 40.dp)) {
                Icon(Icons.Rounded.AccountTree, "GitHub", Modifier.size(20.dp))
            }
            IconButton({ vm.screen = Screen.SETTINGS }, Modifier.size(36.dp, 40.dp)) {
                Icon(Icons.Rounded.Settings, "설정", Modifier.size(20.dp))
            }
        }
        // 룰렛이 도는 동안 모델 칩에 보여 줄 이름
        var spinning by remember { mutableStateOf<String?>(null) }
        val scope = rememberCoroutineScope()
        val context = LocalContext.current
        Row(
            Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(Modifier.weight(1f, fill = false)) {
                var open by remember { mutableStateOf(false) }
                val name = spinning ?: vm.settings.primaryModel
                QuickChip(name.substringAfter('/').ifEmpty { "모델 선택" }, "모델 전환") { open = true }
                ModelDropdown(vm, open, vm.settings.primaryModel, { open = false }) { vm.selectModel(it) }
            }
            Box {
                var open by remember { mutableStateOf(false) }
                QuickChip(PresetMode.of(vm.settings.mode).label, "모드 전환") { open = true }
                DropdownMenu(open, { open = false }, border = BorderStroke(1.dp, Palette.Border)) {
                    PresetMode.entries.forEach { mode ->
                        DropdownMenuItem(
                            text = { Text(mode.label, fontSize = 13.sp) },
                            onClick = {
                                vm.updateSettings { it.copy(mode = mode.name) }
                                open = false
                            },
                            modifier = Modifier.height(36.dp)
                                .background(if (mode.name == vm.settings.mode) Palette.Selected else Color.Transparent),
                        )
                    }
                }
            }
            QuickChip("roulette", "모델 룰렛", Icons.Rounded.Casino) {
                val candidates = rouletteCandidates(vm.catalog, vm.settings.primaryModel)
                if (spinning != null || candidates.isEmpty()) return@QuickChip
                scope.launch {
                    val picked = candidates.random()
                    try {
                        repeat(SPIN_STEPS) { step ->
                            spinning = candidates.random().id
                            delay(40L + step * step) // 갈수록 느려진다.
                        }
                        vm.selectModel(picked.id)
                    } finally {
                        spinning = null
                    }
                    Toast.makeText(context, "${picked.id}\n${priceLabel(picked)}", Toast.LENGTH_LONG).show()
                }
            }
        }
        HorizontalDivider()
    }
}

private const val SPIN_STEPS = 20

@Composable
private fun QuickChip(
    text: String,
    description: String,
    icon: ImageVector = Icons.Rounded.ArrowDropDown,
    onClick: () -> Unit,
) {
    Surface(onClick = onClick, color = Palette.Background, shape = RoundedCornerShape(4.dp), border = BorderStroke(1.dp, Palette.Border)) {
        Row(Modifier.padding(start = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, Modifier.weight(1f, fill = false), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(icon, description, Modifier.padding(horizontal = if (icon == Icons.Rounded.ArrowDropDown) 0.dp else 4.dp).size(18.dp), tint = Palette.Muted)
        }
    }
}

/** 최근에 고른 모델이 위에, 그 아래로 전체 모델이 나온다. 검색하면 전체에서 찾는다. */
@Composable
fun ModelDropdown(
    vm: ChatViewModel,
    expanded: Boolean,
    selected: String,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit,
) {
    DropdownMenu(expanded, onDismiss, border = BorderStroke(1.dp, Palette.Border)) {
        val phone = LocalLayout.current == Layout.PHONE
        val width = if (phone) 340.dp else 440.dp
        var query by remember { mutableStateOf("") }
        val results = remember(vm.catalog, query, vm.newestFirst) { searchModels(vm.catalog, query, vm.newestFirst) }
        val recent = remember(vm.catalog) { vm.settings.recentModels.mapNotNull { vm.catalog.find(it) } }
        val list = rememberLazyListState()
        LaunchedEffect(query, vm.newestFirst) { list.scrollToItem(0) }
        val pick: (String) -> Unit = {
            onSelect(it)
            onDismiss()
        }
        Row(Modifier.width(width).padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            CompactTextField(query, { query = it }, "모델 검색 (${results.size}/${vm.catalog.size})", Modifier.weight(1f), singleLine = true)
            IconButton({ vm.refreshModels(manual = true) }, Modifier.size(36.dp), enabled = !vm.loadingModels) {
                Icon(Icons.Rounded.Refresh, "목록 새로고침", Modifier.size(18.dp))
            }
        }
        Row(Modifier.width(width).padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(modelsStatus(vm), Modifier.weight(1f), fontSize = 11.sp, maxLines = 1, color = Palette.Muted)
            TextAction(if (vm.newestFirst) "기본순으로" else "최신순으로") { vm.newestFirst = !vm.newestFirst }
        }
        vm.modelsError?.let {
            Text("목록 갱신 실패. $it", Modifier.width(width).padding(8.dp), color = Palette.Error, fontSize = 11.sp)
        }
        // DropdownMenu는 자식의 고유 크기를 재는데 LazyColumn은 이를 지원하지 않아 크기를 고정한다.
        Box(Modifier.size(width, if (phone) 320.dp else 480.dp)) {
            LazyColumn(state = list) {
                val typed = query.trim()
                if ('/' in typed && vm.catalog.none { it.id == typed && !it.restricted }) {
                    item {
                        Text(
                            "'$typed' 직접 사용",
                            Modifier.fillMaxWidth().clickable { pick(typed) }.padding(8.dp),
                            color = Palette.Highlight,
                            fontSize = 12.sp,
                        )
                    }
                }
                if (query.isBlank() && recent.isNotEmpty()) {
                    item { GroupLabel("최근 사용") }
                    items(recent, key = { "recent:${it.id}" }) { ModelRow(it, it.id == selected) { pick(it.id) } }
                    item { GroupLabel("전체") }
                }
                items(results, key = { it.id }) { ModelRow(it, it.id == selected, showDate = vm.newestFirst) { pick(it.id) } }
            }
        }
    }
}

fun modelsStatus(vm: ChatViewModel): String = when {
    vm.loadingModels -> "불러오는 중"
    vm.modelsUpdatedAt == 0L -> "모델 ${vm.catalog.size}개"
    else -> "${vm.catalog.size}개 · " + SimpleDateFormat("M/d HH:mm", Locale.KOREA).format(Date(vm.modelsUpdatedAt)) + " 갱신"
}

private fun registeredOn(model: ModelInfo) = SimpleDateFormat("yy-MM-dd", Locale.KOREA).format(Date(model.created * 1000))

@Composable
private fun GroupLabel(text: String) =
    Text(text, Modifier.padding(start = 8.dp, top = 6.dp, bottom = 2.dp), fontSize = 11.sp, color = Palette.Highlight)

@Composable
private fun ModelRow(model: ModelInfo, selected: Boolean, showDate: Boolean = false, onClick: () -> Unit) {
    val usable = model.chat && !model.restricted
    Column(
        Modifier.fillMaxWidth().background(if (selected) Palette.Selected else Color.Transparent)
            .clickable(enabled = usable, onClick = onClick).padding(horizontal = 8.dp, vertical = 5.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                model.id,
                Modifier.weight(1f, fill = false),
                fontSize = 13.sp,
                lineHeight = 16.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (usable) Palette.Text else Palette.Muted,
            )
            if (!usable) {
                Icon(Icons.Rounded.Lock, "사용 불가", Modifier.padding(start = 4.dp).size(13.dp), tint = Palette.Muted)
            }
        }
        val context = if (model.contextLength > 0) " · ${contextLabel(model.contextLength)}" else ""
        Text(
            when {
                !model.chat -> "채팅 불가 (${model.usage} 전용)"
                model.restricted -> "승인된 조직의 자체 키 필요"
                else -> expiryLabel(model) + priceLabel(model) + (if (model.priceRules.isEmpty()) "" else " · 변동 요금") + context
            }.let { if (showDate && model.created > 0) "${registeredOn(model)} · $it" else it },
            fontSize = 11.sp,
            lineHeight = 14.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            color = Palette.Muted,
        )
    }
}
