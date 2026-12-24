package com.nodus.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.nodus.app.logic.ServerSetup
import com.nodus.app.logic.Tailnet
import com.nodus.app.net.TailnetState
import com.nodus.app.tr
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 서버를 처음 등록하기 전에 할 일을, 붙여 넣을 명령 하나와 버튼으로 줄인 안내 */
@Composable
fun ServerGuide() {
    var outside by rememberSaveable { mutableStateOf(true) }
    var more by rememberSaveable { mutableStateOf(false) }
    Text(tr("어디서 접속하나요?", "Where will you connect from?"), fontSize = 14.sp, fontWeight = FontWeight.Medium)
    Choices {
        Choice(outside, { outside = true }, tr("밖에서도 (Tailscale)", "Anywhere (Tailscale)"))
        Choice(!outside, { outside = false }, tr("같은 Wi-Fi에서만", "Same Wi-Fi only"))
    }
    Step(tr("1. 서버의 터미널에 붙여 넣기", "1. Paste this into the server's terminal")) {
        Command(ServerSetup.command(outside), share = true)
        Hint(if (outside) tr(
            "sshd, gdb, Tailscale을 설치하고 켭니다. 로그인 주소가 나오면 브라우저로 열어 로그인하세요. Ubuntu, Debian, Kali, Fedora, Arch에서 쓸 수 있습니다.",
            "Installs and starts sshd, gdb, and Tailscale. When a login link appears, open it in a browser and sign in. Works on Ubuntu, Debian, Kali, Fedora, and Arch.",
        ) else tr(
            "sshd와 gdb를 설치하고 켭니다. Ubuntu, Debian, Kali, Fedora, Arch에서 쓸 수 있습니다.",
            "Installs and starts sshd and gdb. Works on Ubuntu, Debian, Kali, Fedora, and Arch.",
        ))
    }
    if (outside) Step(tr("2. 이 기기에서 Tailscale 켜기", "2. Turn on Tailscale on this device")) {
        TailscaleStatus()
        Hint(tr("서버와 같은 계정으로 로그인하세요.", "Sign in with the same account as the server."))
    }
    Step(tr("${if (outside) 3 else 2}. 나온 값을 아래에 적기", "${if (outside) 3 else 2}. Enter the values below")) {
        Hint(tr(
            "마지막 줄 NODUS 뒤가 '아이디@주소'입니다. 통째로 붙여 넣으면 나눠 적습니다. 비밀번호는 서버 계정의 비밀번호입니다. SHA256으로 시작하는 줄은 다음 화면의 지문과 비교하세요.",
            "After NODUS on the last line comes username@address. Paste all of it into the address box and it is split for you. The password is that of the server account. Compare the SHA256 lines with the fingerprint on the next screen.",
        ))
    }
    TextAction(if (more) tr("잘 안 될 때 접기", "Hide troubleshooting") else tr("잘 안 될 때", "Troubleshooting")) { more = !more }
    if (more) {
        if (outside) Step(tr("Tailscale 주소인데 로그인이 안 됨", "Login fails on a Tailscale address")) {
            Hint(tr("서버에 Tailscale SSH가 켜져 있으면 22번 포트를 가져갑니다. 끄세요.", "Tailscale SSH takes over port 22 when it is on. Turn it off on the server."))
            Command(ServerSetup.NO_TAILSCALE_SSH)
        }
        Step(tr("응답이 없음", "No response")) {
            Hint(tr(
                "서버가 절전 상태인지, 방화벽이 막는지 확인하세요. ufw를 쓰면 아래 명령으로 SSH를 엽니다.",
                "Check whether the server is asleep or a firewall blocks it. If you use ufw, this command opens SSH.",
            ))
            Command("sudo ufw allow ssh")
        }
        Step(tr("root로 등록하고 싶지 않음", "You do not want to register root")) {
            Hint(tr("권한이 적은 전용 계정을 만들어 그 아이디와 비밀번호로 등록하세요.", "Create a dedicated account with few permissions and register with its username and password."))
            Command(ServerSetup.ACCOUNT_COMMAND)
        }
    }
}

@Composable
private fun Step(title: String, content: @Composable () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Text(title, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Palette.Text)
    content()
}

/** 서버에서 실행할 명령. 앱은 실행하지 않는다. */
@Composable
private fun Command(command: String, share: Boolean = false) {
    val copy = rememberCopy()
    val send = rememberShare()
    SelectionContainer {
        Text(command, Modifier.horizontalScroll(rememberScrollState()), fontFamily = JetBrainsMono, fontSize = 11.sp, lineHeight = 16.sp, color = Palette.Muted, softWrap = false)
    }
    Choices {
        SoftButton({ copy(command) }) { Text(tr("명령 복사", "Copy command")) }
        if (share) SoftButton({ send(command) }) { Text(tr("PC로 보내기", "Send to your PC")) }
    }
}

/** 이 기기의 Tailscale 상태와, 앱을 열거나 설치하는 버튼. 돌아올 때마다 다시 본다. */
@Composable
fun TailscaleStatus() {
    val context = LocalContext.current
    val fail = LocalFail.current
    var visits by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        visits++
        onPauseOrDispose {}
    }
    val installed = remember(visits) { launcher(context) != null }
    val connected by produceState<Boolean?>(null, visits) { value = withContext(Dispatchers.IO) { TailnetState.connected() } }
    Meta(
        when {
            connected == true -> tr("이 기기: Tailscale 켜짐", "This device: Tailscale is on")
            !installed -> tr("이 기기: Tailscale 없음", "This device: Tailscale is not installed")
            connected == false -> tr("이 기기: Tailscale 꺼짐", "This device: Tailscale is off")
            else -> tr("이 기기: Tailscale 설치됨", "This device: Tailscale is installed")
        },
        strong = connected == true,
    )
    SoftButton({
        if (!openTailscale(context)) fail(tr("Tailscale이나 스토어를 열 수 없습니다.", "Could not open Tailscale or the store."))
    }) { Text(if (installed) tr("Tailscale 열기", "Open Tailscale") else tr("Tailscale 설치", "Install Tailscale")) }
}

private fun launcher(context: Context) = context.packageManager.getLaunchIntentForPackage(Tailnet.APP)

/** 앱을 열고, 없으면 스토어를 연다. 스토어 앱이 없으면 브라우저로 연다. */
private fun openTailscale(context: Context): Boolean = listOfNotNull(
    launcher(context),
    Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=${Tailnet.APP}")),
    Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=${Tailnet.APP}")),
).any { runCatching { context.startActivity(it) }.isSuccess }

/**
 * 서버를 점검한 결과. 없는 것이 있으면 설치하는 명령을 보여 준다.
 * @param throughTailscale Tailscale 주소로 접속했는지. 그러면 서버가 상태를 알려 주지 않아도 꺼진 것이 아니다.
 */
@Composable
fun CheckupResult(result: ServerSetup.Checkup, throughTailscale: Boolean) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    if (result.missing.isEmpty()) Hint(tr("디버깅에 쓰는 도구가 모두 있습니다.", "All the debugging tools are installed."))
    else {
        Text(tr("없는 도구: ${result.missing.joinToString()}", "Missing tools: ${result.missing.joinToString()}"), fontSize = 13.sp)
        result.install?.let { Command(it) }
    }
    val space = listOfNotNull(
        result.freeKb?.let { tr("남은 공간 ${ServerSetup.size(it)}", "${ServerSetup.size(it)} free") },
        result.usedKb?.let { tr("~/nodus ${ServerSetup.size(it)} 사용", "~/nodus uses ${ServerSetup.size(it)}") },
    )
    if (space.isNotEmpty()) Meta(space.joinToString(" · "), maxLines = 2)
    if (result.freeKb != null && result.freeKb < LOW_KB) ErrorText(tr("남은 공간이 적어 명령이 실패할 수 있습니다.", "Little space is left, so commands may fail."))
    if (result.tailscale == false && !throughTailscale) Hint(tr("서버의 Tailscale이 꺼져 있습니다. 밖에서는 접속할 수 없습니다.", "Tailscale is off on the server, so you cannot connect from outside."))
    result.expiry?.let { day ->
        val left = ChronoUnit.DAYS.between(LocalDate.now(), day)
        val text = tr(
            "서버의 Tailscale 로그인이 ${day}에 만료되며, 그 뒤에는 다시 로그인할 때까지 접속할 수 없습니다. Tailscale 관리 페이지의 Machines에서 이 서버의 키 만료를 끌 수 있습니다.",
            "The server's Tailscale login expires on $day. After that you cannot connect until you sign in again. You can disable key expiry for this server under Machines in the Tailscale admin console.",
        )
        if (left <= SOON_DAYS) ErrorText(text) else Hint(text)
    }
}

private const val LOW_KB = 500L * 1024
private const val SOON_DAYS = 14
