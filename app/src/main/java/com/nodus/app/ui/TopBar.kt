package com.nodus.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.nodus.app.ChatViewModel
import com.nodus.app.Screen
import com.nodus.app.data.PresetMode
import com.nodus.app.logic.formatUsd
import com.nodus.app.tr

@Composable
fun TopBar(vm: ChatViewModel, onMenu: () -> Unit) {
    BoxWithConstraints(Modifier.background(Palette.Background).statusBarsPadding()) {
        // 태블릿도 Artifacts를 옆에 열면 좁아지므로 기기가 아니라 실제 폭으로 정한다.
        val oneLine = maxWidth >= ONE_LINE_WIDTH * LocalDensity.current.fontScale.coerceAtLeast(1f)
        val phone = LocalLayout.current == Layout.PHONE
        val modelWidth = when {
            !oneLine -> if (phone) (maxWidth - Space.l * 2) * LONG else Width.side
            // 모델 이름이 길어도 모드 이름과 잔액이 보일 자리를 남긴다.
            phone -> Width.name
            else -> (maxWidth - 600.dp).coerceIn(Width.name * LONG, Width.side)
        }
        // 좁거나 글씨가 크면 앱 이름보다 잔액을 먼저 보인다.
        val named = maxWidth - Width.name >= Width.name * LocalDensity.current.fontScale
        if (oneLine) TitleRow(vm, onMenu, named) { QuickRow(vm, modelWidth, Modifier.weight(1f).padding(horizontal = Space.m)) }
        else Column {
            TitleRow(vm, onMenu, named)
            QuickRow(vm, modelWidth, Modifier.fillMaxWidth().padding(start = Space.l, end = Space.l, bottom = Space.m))
        }
    }
}

/** 제목 줄에 모델과 모드 버튼까지 들어가는 폭 */
private val ONE_LINE_WIDTH = 690.dp

@Composable
private fun TitleRow(vm: ChatViewModel, onMenu: () -> Unit, named: Boolean, middle: (@Composable RowScope.() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().height(Space.bar).padding(horizontal = Space.s), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onMenu, Modifier.size(Touch.full)) { Icon(Glyphs.Menu, tr("대화 목록", "Chat list"), Modifier.size(Space.xl)) }
        if (named) Text(
            "Caerbannog",
            Modifier.padding(horizontal = Space.s, vertical = Space.m),
            fontSize = TextSize.title,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
        middle?.invoke(this)
        BalanceText(vm, twoLines = middle == null, if (middle == null) Modifier.weight(1f) else Modifier)
        IconButton(vm.github::openSheet, Modifier.size(Touch.full)) {
            Icon(Glyphs.AccountTree, "GitHub", Modifier.size(Space.xl))
        }
        IconButton({ vm.screen = Screen.SETTINGS }, Modifier.size(Touch.full)) {
            Icon(Glyphs.Settings, tr("설정", "Settings"), Modifier.size(Space.xl))
        }
    }
}

/** 잔액과 오늘 쓴 금액. 누르면 다시 조회한다. 좁은 화면에서는 글씨를 줄이는 대신 두 줄로 나눈다. */
@Composable
private fun BalanceText(vm: ChatViewModel, twoLines: Boolean, modifier: Modifier) {
    val balance = vm.balance
    val between = if (twoLines) "\n" else " / "
    Text(
        when {
            balance == null -> "$ -"
            balance.isKeyLimit -> tr("한도 ${formatUsd(balance.remaining)}", "Limit ${formatUsd(balance.remaining)}")
            else -> formatUsd(balance.remaining)
        } + between + tr("오늘 ${formatUsd(vm.usage.today)}", "Today ${formatUsd(vm.usage.today)}"),
        modifier.clickable(onClick = vm::refreshBalance).padding(horizontal = Space.m, vertical = Space.m),
        fontFamily = JetBrainsMono,
        // 좁은 화면이나 큰 글씨에서 금액이 잘리지 않게 줄인다.
        autoSize = TextAutoSize.StepBased(7.sp, TextSize.small, 0.5.sp),
        maxLines = if (twoLines) 2 else 1,
        // 크기가 바뀌므로 줄 높이도 글자 크기에 견준다.
        lineHeight = if (twoLines) 1.em.tight else TextUnit.Unspecified,
        textAlign = TextAlign.End,
        color = if (vm.balanceError != null || balance != null && balance.remaining <= 0) Palette.Error else Palette.Faint,
    )
}

@Composable
private fun QuickRow(vm: ChatViewModel, modelWidth: Dp, modifier: Modifier) {
    Row(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(Space.s),
    ) {
        // 폭이 모자라면 모델 이름보다 모드 이름을 먼저 줄인다.
        Box(Modifier.widthIn(max = modelWidth)) {
            var open by remember { mutableStateOf(false) }
            QuickChip(vm.settings.primaryModel.substringAfter('/').ifEmpty { tr("모델 선택", "Select model") }, tr("모델 전환", "Switch model"), strong = true) { open = true }
            ModelDropdown(vm, open, vm.settings.primaryModel, { open = false }) { vm.selectModel(it) }
        }
        ModeChip(vm, Modifier.weight(1f, fill = false))
    }
}

@Composable
private fun ModeChip(vm: ChatViewModel, modifier: Modifier) {
    Box(modifier) {
        var open by remember { mutableStateOf(false) }
        QuickChip(PresetMode.of(vm.settings.mode).label, tr("모드 전환", "Switch mode")) { open = true }
        Menu(open, { open = false }) {
            PresetMode.entries.forEach { mode ->
                val background = if (mode.name == vm.settings.mode) Palette.Selected else Color.Transparent
                MenuItem(mode.label, Modifier.background(background)) {
                    vm.updateSettings { it.copy(mode = mode.name) }
                    open = false
                }
            }
        }
    }
}

@Composable
private fun QuickChip(
    text: String,
    description: String,
    strong: Boolean = false,
    onClick: () -> Unit,
) {
    Surface(onClick = onClick, color = Palette.Raised, shape = ControlShape) {
        Row(Modifier.padding(start = Space.m, end = Space.s, top = Space.m, bottom = Space.m), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text,
                Modifier.weight(1f, fill = false),
                fontSize = TextSize.body,
                lineHeight = TextSize.body.reading,
                fontWeight = if (strong) FontWeight.SemiBold else FontWeight.Normal,
                color = if (strong) Palette.Text else Palette.Muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(Glyphs.ArrowDropDown, description, Modifier.size(Space.xl), tint = Palette.Faint)
        }
    }
}
