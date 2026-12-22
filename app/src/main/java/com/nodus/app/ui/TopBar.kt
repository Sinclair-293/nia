package com.nodus.app.ui

import android.widget.Toast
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nodus.app.ChatViewModel
import com.nodus.app.Screen
import com.nodus.app.data.ModelInfo
import com.nodus.app.data.PresetMode
import com.nodus.app.logic.contextLabel
import com.nodus.app.logic.find
import com.nodus.app.logic.formatUsd
import com.nodus.app.logic.priceLabel
import com.nodus.app.logic.rouletteCandidates
import com.nodus.app.logic.searchModels
import com.nodus.app.net.Provider
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TopBar(vm: ChatViewModel, onMenu: () -> Unit) {
    Column(Modifier.background(Palette.Background).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onMenu, Modifier.size(44.dp)) { Icon(Icons.Rounded.Menu, "대화 목록", Modifier.size(20.dp)) }
            Text(
                "Nodus",
                Modifier.combinedClickable(onLongClickLabel = "시계 화면으로 가리기", onLongClick = { vm.stealth = true }) {}.padding(horizontal = 4.dp, vertical = 10.dp),
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
            val balance = vm.balance
            Text(
                when {
                    balance == null -> "$ - / "
                    balance.isKeyLimit -> "한도 ${formatUsd(balance.remaining)}/"
                    else -> "${formatUsd(balance.remaining)} / "
                } + "오늘 ${formatUsd(vm.usage.today)}",
                Modifier.weight(1f).clickable(onClick = vm::refreshBalance).padding(horizontal = 8.dp, vertical = 10.dp),
                fontFamily = JetBrainsMono,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End,
                color = if (vm.balanceError != null || balance != null && balance.remaining <= 0) Palette.Error else Palette.Faint,
            )
            IconButton(vm.github::openSheet, Modifier.size(44.dp)) {
                Icon(Icons.Rounded.AccountTree, "GitHub", Modifier.size(20.dp))
            }
            IconButton({ vm.screen = Screen.SETTINGS }, Modifier.size(44.dp)) {
                Icon(Icons.Rounded.Settings, "설정", Modifier.size(20.dp))
            }
        }
        // 룰렛이 도는 동안 모델 칩에 보여 줄 이름
        var spinning by remember { mutableStateOf<String?>(null) }
        val scope = rememberCoroutineScope()
        val context = LocalContext.current
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // 폭이 모자라면 모델 이름보다 모드 이름을 먼저 줄인다.
            Box(Modifier.widthIn(max = if (LocalLayout.current == Layout.PHONE) 200.dp else 360.dp)) {
                var open by remember { mutableStateOf(false) }
                val name = spinning ?: vm.settings.primaryModel
                QuickChip(name.substringAfter('/').ifEmpty { "모델 선택" }, "모델 전환", strong = true) { open = true }
                ModelDropdown(vm, open, vm.settings.primaryModel, { open = false }) { vm.selectModel(it) }
            }
            Box(Modifier.weight(1f, fill = false)) {
                var open by remember { mutableStateOf(false) }
                QuickChip(PresetMode.of(vm.settings.mode).label, "모드 전환") { open = true }
                Menu(open, { open = false }) {
                    PresetMode.entries.forEach { mode ->
                        DropdownMenuItem(
                            text = { Text(mode.label, fontSize = 14.sp) },
                            onClick = {
                                vm.updateSettings { it.copy(mode = mode.name) }
                                open = false
                            },
                            modifier = Modifier.height(48.dp)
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
                    if (!vm.stealth) Toast.makeText(context, "${picked.id}\n${priceLabel(picked)}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }
}

private const val SPIN_STEPS = 20

@Composable
private fun QuickChip(
    text: String,
    description: String,
    icon: ImageVector = Icons.Rounded.ArrowDropDown,
    strong: Boolean = false,
    onClick: () -> Unit,
) {
    Surface(onClick = onClick, color = Palette.Raised, shape = ControlShape) {
        Row(Modifier.padding(start = 11.dp, end = 5.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text,
                Modifier.weight(1f, fill = false),
                fontSize = 13.sp,
                lineHeight = 18.sp,
                fontWeight = if (strong) FontWeight.SemiBold else FontWeight.Normal,
                color = if (strong) Palette.Text else Palette.Muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(icon, description, Modifier.padding(horizontal = if (icon == Icons.Rounded.ArrowDropDown) 0.dp else 3.dp).size(18.dp), tint = Palette.Faint)
        }
    }
}

/** 회사 이름은 흐리게, 모델 이름은 또렷하게 쓴다. */
@Composable
fun ModelName(id: String, modifier: Modifier = Modifier, size: TextUnit = 14.sp, enabled: Boolean = true) {
    val vendor = id.substringBefore('/', "")
    Text(
        buildAnnotatedString {
            if (vendor.isNotEmpty()) withStyle(SpanStyle(color = Palette.Faint, fontWeight = FontWeight.Normal)) { append("$vendor/") }
            append(id.removePrefix("$vendor/"))
        },
        modifier,
        color = if (enabled) Palette.Text else Palette.Faint,
        fontSize = size,
        lineHeight = size * 1.4f,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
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
    Menu(expanded, onDismiss) {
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
        Row(Modifier.width(width).padding(start = 12.dp, end = 6.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            CompactTextField(query, { query = it }, "모델 검색 (${results.size}/${vm.catalog.size})", Modifier.weight(1f), singleLine = true, color = Palette.Button)
            IconButton({ vm.refreshModels(manual = true) }, Modifier.size(44.dp), enabled = !vm.loadingModels) {
                Icon(Icons.Rounded.Refresh, "목록 새로고침", Modifier.size(18.dp))
            }
        }
        Row(Modifier.width(width).padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Meta(modelsStatus(vm), Modifier.weight(1f))
            TextAction(if (vm.newestFirst) "기본순 정렬" else "최신순 정렬") { vm.newestFirst = !vm.newestFirst }
        }
        vm.modelsError?.let {
            ErrorText("목록 갱신 실패: $it", Modifier.width(width).padding(horizontal = 16.dp, vertical = 8.dp))
        }
        // DropdownMenu는 자식의 고유 크기를 재는데 LazyColumn은 이를 지원하지 않아 크기를 고정한다.
        Box(Modifier.size(width, if (phone) 320.dp else 480.dp)) {
            LazyColumn(state = list) {
                val typed = query.trim()
                if ('/' in typed && vm.catalog.none { it.id == typed && vm.usable(it) }) {
                    item {
                        Text(
                            "'$typed' 직접 사용",
                            Modifier.fillMaxWidth().clickable { pick(typed) }.padding(horizontal = 16.dp, vertical = 12.dp),
                            color = Palette.Highlight,
                            fontSize = 13.sp,
                        )
                    }
                }
                if (query.isBlank() && recent.isNotEmpty()) {
                    item { GroupLabel("최근 사용") }
                    items(recent, key = { "recent:${it.id}" }) { ModelRow(vm, it, it.id == selected) { pick(it.id) } }
                    item { GroupLabel("전체") }
                }
                items(results, key = { it.id }) { ModelRow(vm, it, it.id == selected, showDate = vm.newestFirst) { pick(it.id) } }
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
    Text(text, Modifier.padding(start = 16.dp, top = 12.dp, bottom = 6.dp), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Palette.Highlight)

@Composable
private fun ModelRow(vm: ChatViewModel, model: ModelInfo, selected: Boolean, showDate: Boolean = false, onClick: () -> Unit) {
    val usable = vm.usable(model)
    Column(
        Modifier.fillMaxWidth().background(if (selected) Palette.Selected else Color.Transparent)
            .clickable(enabled = usable, onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                ModelName(model.id, Modifier.weight(1f, fill = false), enabled = usable)
                if (!usable) {
                    Icon(Icons.Rounded.Lock, "사용 불가", Modifier.padding(start = 6.dp).size(13.dp), tint = Palette.Faint)
                }
            }
            if (usable && model.contextLength > 0) {
                Meta(contextLabel(model.contextLength), Modifier.padding(start = 12.dp), strong = selected)
            }
        }
        val date = if (showDate && model.created > 0) registeredOn(model) else null
        val detail = when {
            !model.chat -> listOf("채팅 불가 (${model.usage} 전용)")
            !usable -> listOf("승인된 조직의 자체 키 필요" + if (Provider.of(model.id, true) != null) " · 설정에서 등록" else "")
            else -> listOfNotNull(
                priceLabel(model),
                vm.directProvider(model.id)?.let { "${it.label} 키" },
                "변동 요금".takeIf { model.priceRules.isNotEmpty() },
            )
        }
        Meta((listOfNotNull(date) + detail).joinToString(" · "), maxLines = 2, strong = selected)
        if (usable && model.expires.isNotEmpty()) ErrorText("${model.expires} 종료 예정")
    }
}
