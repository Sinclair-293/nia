package com.nodus.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.input.key.key
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import com.nodus.app.ChatViewModel
import com.nodus.app.data.ModelInfo
import com.nodus.app.logic.DataPolicy
import com.nodus.app.logic.contextLabel
import com.nodus.app.logic.find
import com.nodus.app.logic.isEndpointModel
import com.nodus.app.logic.policy
import com.nodus.app.logic.priceLabel
import com.nodus.app.logic.searchModels
import com.nodus.app.net.Provider
import com.nodus.app.plural
import com.nodus.app.tr
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 회사 이름은 흐리게, 모델 이름은 또렷하게 쓴다. */
@Composable
fun ModelName(id: String, modifier: Modifier = Modifier, size: TextUnit = TextSize.lead, enabled: Boolean = true) {
    val vendor = id.substringBefore('/', "")
    Text(
        buildAnnotatedString {
            if (vendor.isNotEmpty()) withStyle(SpanStyle(color = Palette.Faint, fontWeight = FontWeight.Normal)) { append("$vendor/") }
            append(id.removePrefix("$vendor/"))
        },
        modifier,
        color = if (enabled) Palette.Text else Palette.Faint,
        fontSize = size,
        lineHeight = size.tight,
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
    keyOnly: Boolean = false,
    search: String = "",
    onSelect: (String) -> Unit,
) {
    Menu(expanded, onDismiss) {
        val window = LocalWindow.current
        val width = minOf(Width.dialog, window.width - Space.xl * 2)
        var query by remember { mutableStateOf(search) }
        val results = remember(vm.catalog, query, vm.newestFirst) { searchModels(if (keyOnly) vm.catalog.filter { vm.usable(it) && vm.hasKey(it.id) } else vm.catalog, query, vm.newestFirst) }
        // `이름`과 `이름:online`을 둘 다 골랐으면 같은 모델이 두 번 나온다.
        val recent = remember(vm.catalog) { vm.settings.recentModels.mapNotNull { vm.catalog.find(it) }.distinctBy { it.id }.filter { !keyOnly || vm.usable(it) && vm.hasKey(it.id) } }
        val list = rememberLazyListState()
        LaunchedEffect(query, vm.newestFirst) { list.scrollToItem(0) }
        val pick: (String) -> Unit = {
            onSelect(it)
            onDismiss()
        }
        Row(Modifier.width(width).padding(start = Space.l, end = Space.s, top = Space.s), verticalAlignment = Alignment.CenterVertically) {
            CompactTextField(query, { query = it }, tr(
                "모델 검색 (${results.size}/${vm.catalog.size})",
                "Search models (${results.size}/${vm.catalog.size})",
            ), Modifier.weight(1f), singleLine = true, color = Palette.Button)
            IconButton({ vm.refreshModels(manual = true) }, Modifier.size(Touch.full), enabled = !vm.loadingModels) {
                Icon(Glyphs.Refresh, tr("목록 새로고침", "Refresh list"), Modifier.size(Space.xl))
            }
        }
        Row(Modifier.width(width).padding(start = Space.l, end = Space.s), verticalAlignment = Alignment.CenterVertically) {
            Meta(modelsStatus(vm), Modifier.weight(1f))
            TextAction(if (vm.newestFirst) tr("기본순 정렬", "Default order") else tr("최신순 정렬", "Newest first")) { vm.newestFirst = !vm.newestFirst }
        }
        vm.modelsError?.let {
            ErrorText(tr("목록 갱신 실패: $it", "Could not update the list: $it"), Modifier.width(width).padding(horizontal = Space.l, vertical = Space.m))
        }
        // DropdownMenu는 자식의 고유 크기를 재는데 LazyColumn은 이를 지원하지 않아 크기를 고정한다.
        Box(Modifier.size(width, window.height * if (window.width > window.height) LONG else SHORT)) {
            LazyColumn(state = list) {
                val typed = query.trim()
                val known = vm.modelInfo(typed)
                // 등록한 AI 서버의 모델은 목록에 없는 이름도 정보가 나온다.
                val offer = if (isEndpointModel(typed)) known != null && results.none { it.id == typed }
                else '/' in typed && (!keyOnly || vm.hasKey(typed)) && (known == null || known.special || known.chat && !vm.usable(known))
                if (offer) {
                    item {
                        Text(
                            tr("'$typed' 직접 사용", "Use '$typed' as is"),
                            Modifier.fillMaxWidth().clickable { pick(typed) }.padding(horizontal = Space.l, vertical = Space.l),
                            color = Palette.Highlight,
                            fontSize = TextSize.body,
                        )
                    }
                }
                if (query.isBlank() && recent.isNotEmpty()) {
                    item { GroupLabel(tr("최근 사용", "Recent")) }
                    items(recent, key = { "recent:${it.id}" }) { ModelRow(vm, it, it.id == selected) { pick(it.id) } }
                    item { GroupLabel(tr("전체", "All")) }
                }
                if (results.isEmpty() && vm.catalog.isNotEmpty()) {
                    item { Hint(tr(
                        "검색 결과 없음 · 채팅용이 아닌 모델은 표시하지 않습니다.",
                        "No results · models that are not for chat are not shown.",
                    ), Modifier.padding(horizontal = Space.l, vertical = Space.l)) }
                }
                items(results, key = { it.id }) { ModelRow(vm, it, it.id == selected, showDate = vm.newestFirst) { pick(it.id) } }
            }
        }
    }
}

@Composable
private fun ModelRow(vm: ChatViewModel, model: ModelInfo, selected: Boolean, showDate: Boolean = false, onClick: () -> Unit) {
    val usable = vm.usable(model)
    Column(
        Modifier.fillMaxWidth().background(if (selected) Palette.Selected else Color.Transparent)
            .clickable(enabled = usable, onClick = onClick).padding(horizontal = Space.l, vertical = Space.m),
        verticalArrangement = Arrangement.spacedBy(Space.xs),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                ModelName(model.id, Modifier.weight(1f, fill = false), enabled = usable)
                if (!usable) {
                    Icon(Glyphs.Lock, tr("사용 불가", "Not available"), Modifier.padding(start = Space.s).size(Space.l), tint = Palette.Faint)
                }
            }
            if (usable && model.contextLength > 0) {
                Meta(contextLabel(model.contextLength), Modifier.padding(start = Space.l), strong = selected)
            }
        }
        val date = if (showDate && model.created > 0) registeredOn(model) else null
        val detail = when {
            !usable -> listOf(tr(
                "승인된 조직의 자체 키 필요",
                "Requires an approved organization's own key",
            ) + if (Provider.of(model.id, true) != null) tr(" · 설정에서 등록", " · register it in Settings") else "")
            else -> listOfNotNull(
                priceLabel(model),
                (vm.directProvider(model.id) as? Provider)?.let { tr("${it.label} 키", "${it.label} key") },
                tr("악용 방지용 보관 있음", "Retained for abuse prevention").takeIf { model.safetyRetention && vm.settings.policy == DataPolicy.NO_RETENTION },
                tr("변동 요금", "Variable pricing").takeIf { model.priceRules.isNotEmpty() },
            )
        }
        Meta((listOfNotNull(date) + detail).joinToString(" · "), maxLines = 2, strong = selected)
        if (usable && vm.againstPolicy(model.id)) ErrorText(tr("대화를 보관하지 않는 제공사 없음", "No provider without chat retention"))
        if (usable && model.expires.isNotEmpty()) ErrorText(tr("${model.expires} 종료 예정", "Ends ${model.expires}"))
    }
}

@Composable
private fun GroupLabel(text: String) =
    Text(text, Modifier.padding(start = Space.l, top = Space.l, bottom = Space.s), fontSize = TextSize.small, fontWeight = FontWeight.SemiBold, color = Palette.Highlight)

fun modelsStatus(vm: ChatViewModel): String = when {
    vm.loadingModels -> tr("불러오는 중", "Loading")
    vm.modelsUpdatedAt == 0L -> tr("모델 ${vm.catalog.size}개", plural(vm.catalog.size, "model"))
    else -> tr(
        "${vm.catalog.size}개 · ",
        "${vm.catalog.size} · updated ",
    ) + SimpleDateFormat("M/d HH:mm", Locale.KOREA).format(Date(vm.modelsUpdatedAt)) + tr(" 갱신", "")
}

private fun registeredOn(model: ModelInfo) = SimpleDateFormat("yy-MM-dd", Locale.KOREA).format(Date(model.created * 1000))
