package com.nodus.app.ui

import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nodus.app.ChatViewModel
import com.nodus.app.Screen
import com.nodus.app.data.PresetMode
import com.nodus.app.logic.formatUsd
import com.nodus.app.logic.priceLabel
import com.nodus.app.logic.rouletteCandidates
import com.nodus.app.tr
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun TopBar(vm: ChatViewModel, onMenu: () -> Unit) {
    BoxWithConstraints(Modifier.background(Palette.Background).statusBarsPadding()) {
        // 태블릿도 Artifacts를 옆에 열면 좁아지므로 기기가 아니라 실제 폭으로 정한다.
        val oneLine = maxWidth >= ONE_LINE_WIDTH * LocalDensity.current.fontScale.coerceAtLeast(1f)
        val phone = LocalLayout.current == Layout.PHONE
        if (oneLine) {
            // 모델 이름이 길어도 모드 이름과 잔액이 보일 자리를 남긴다.
            val modelWidth = if (phone) 200.dp else (maxWidth - 600.dp).coerceIn(160.dp, 360.dp)
            TitleRow(vm, onMenu) { QuickRow(vm, modelWidth, Modifier.weight(1f).padding(horizontal = 8.dp)) }
        } else Column {
            TitleRow(vm, onMenu)
            QuickRow(vm, if (phone) 200.dp else 360.dp, Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 10.dp))
        }
    }
}

/** 제목 줄에 모델, 모드, 룰렛 버튼까지 들어가는 폭 */
private val ONE_LINE_WIDTH = 690.dp

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TitleRow(vm: ChatViewModel, onMenu: () -> Unit, middle: (@Composable RowScope.() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onMenu, Modifier.size(44.dp)) { Icon(Icons.Rounded.Menu, tr("대화 목록", "Chat list"), Modifier.size(20.dp)) }
        Text(
            "Nodus",
            Modifier.combinedClickable(onLongClickLabel = tr(
                "시계 화면으로 가리기",
                "Hide behind a clock screen",
            ), onLongClick = { vm.stealth = true }) {}.padding(horizontal = 4.dp, vertical = 10.dp),
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
        middle?.invoke(this)
        BalanceText(vm, if (middle == null) Modifier.weight(1f) else Modifier)
        IconButton(vm.github::openSheet, Modifier.size(44.dp)) {
            Icon(Icons.Rounded.AccountTree, "GitHub", Modifier.size(20.dp))
        }
        IconButton({ vm.screen = Screen.SETTINGS }, Modifier.size(44.dp)) {
            Icon(Icons.Rounded.Settings, tr("설정", "Settings"), Modifier.size(20.dp))
        }
    }
}

/** 잔액과 오늘 쓴 금액. 누르면 다시 조회한다. */
@Composable
private fun BalanceText(vm: ChatViewModel, modifier: Modifier) {
    val balance = vm.balance
    Text(
        when {
            balance == null -> "$ - / "
            balance.isKeyLimit -> tr("한도 ${formatUsd(balance.remaining)}/", "Limit ${formatUsd(balance.remaining)}/")
            else -> "${formatUsd(balance.remaining)} / "
        } + tr("오늘 ${formatUsd(vm.usage.today)}", "Today ${formatUsd(vm.usage.today)}"),
        modifier.clickable(onClick = vm::refreshBalance).padding(horizontal = 8.dp, vertical = 10.dp),
        fontFamily = JetBrainsMono,
        // 좁은 화면이나 큰 글씨에서 금액이 잘리지 않게 줄인다.
        autoSize = TextAutoSize.StepBased(7.sp, 11.sp, 0.5.sp),
        maxLines = 1,
        textAlign = TextAlign.End,
        color = if (vm.balanceError != null || balance != null && balance.remaining <= 0) Palette.Error else Palette.Faint,
    )
}

@Composable
private fun QuickRow(vm: ChatViewModel, modelWidth: Dp, modifier: Modifier) {
    // 룰렛이 도는 동안 모델 칩에 보여 줄 이름
    var spinning by remember { mutableStateOf<String?>(null) }
    Row(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // 폭이 모자라면 모델 이름보다 모드 이름을 먼저 줄인다.
        Box(Modifier.widthIn(max = modelWidth)) {
            var open by remember { mutableStateOf(false) }
            val name = spinning ?: vm.settings.primaryModel
            QuickChip(name.substringAfter('/').ifEmpty { tr("모델 선택", "Select model") }, tr("모델 전환", "Switch model"), strong = true) { open = true }
            ModelDropdown(vm, open, vm.settings.primaryModel, { open = false }) { vm.selectModel(it) }
        }
        ModeChip(vm, Modifier.weight(1f, fill = false))
        RouletteChip(vm, { spinning != null }) { spinning = it }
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

private const val SPIN_STEPS = 20

/** @param onSpin 도는 동안 보여 줄 모델 이름. 멈추면 null을 준다. */
@Composable
private fun RouletteChip(vm: ChatViewModel, spinning: () -> Boolean, onSpin: (String?) -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    QuickChip("roulette", tr("모델 룰렛", "Model roulette"), Icons.Rounded.Casino) {
        val candidates = rouletteCandidates(vm.catalog.filterNot { vm.againstPolicy(it.id) }, vm.settings.primaryModel)
        if (spinning() || candidates.isEmpty()) return@QuickChip
        scope.launch {
            val picked = candidates.random()
            try {
                repeat(SPIN_STEPS) { step ->
                    onSpin(candidates.random().id)
                    delay(40L + step * step) // 갈수록 느려진다.
                }
                vm.selectModel(picked.id)
            } finally {
                onSpin(null)
            }
            if (!vm.covered) Toast.makeText(context, "${picked.id}\n${priceLabel(picked)}", Toast.LENGTH_LONG).show()
        }
    }
}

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
