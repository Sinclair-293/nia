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
    Text(tr("어디서 접속하나요?", "Where will you connect from?"), fontSize = TextSize.lead, fontWeight = FontWeight.Medium)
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
private fun Step(title: String, content: @Composable () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(Space.m)) {
    Text(title, fontSize = TextSize.lead, fontWeight = FontWeight.Medium, color = Palette.Text)
    content()
}

/** 서버에서 실행할 명령. 앱은 실행하지 않는다. */
@Composable
internal fun Command(command: String, share: Boolean = false) {
    val copy = rememberCopy()
    val send = rememberShare()
    SelectionContainer {
        Text(command, Modifier.horizontalScroll(rememberScrollState()), fontFamily = JetBrainsMono, fontSize = TextSize.small, lineHeight = TextSize.small.reading, color = Palette.Muted, softWrap = false)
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
fun CheckupResult(result: ServerSetup.Checkup, throughTailscale: Boolean) = Column(verticalArrangement = Arrangement.spacedBy(Space.m)) {
    if (result.missing.isEmpty()) Hint(tr("디버깅에 쓰는 도구가 모두 있습니다.", "All the debugging tools are installed."))
    else {
        Text(tr("없는 도구: ${result.missing.joinToString()}", "Missing tools: ${result.missing.joinToString()}"), fontSize = TextSize.body)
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

/** 보안 점검 한 줄의 심각도. 설계대로 세 상태만 쓴다. */
private enum class Level { RISK, OK, UNKNOWN }

@Composable
private fun Finding(level: Level, text: String) {
    val tag = when (level) {
        Level.RISK -> tr("[위험] ", "[RISK] ")
        Level.OK -> tr("[확인] ", "[OK] ")
        Level.UNKNOWN -> tr("[모름] ", "[UNKNOWN] ")
    }
    val color = when (level) {
        Level.RISK -> Palette.Error
        Level.OK -> Palette.Highlight
        Level.UNKNOWN -> Palette.Faint
    }
    Text(tag + text, fontSize = TextSize.body, lineHeight = TextSize.body.reading, color = color)
}

/**
 * 앱이 정해진 읽기 전용 명령으로 한 보안(공격 표면) 점검 결과. AI를 거치지 않고 실행 기록에도 남지 않는다.
 * 레드팀 관점에서 본인 서버의 약점을 찾는 용도다. [위험]/[확인]/[모름] 세 상태로 보여 준다.
 * @param onAsk "AI에게 물어보기"를 누르면 방어 관점의 질문을 입력창에 넣는다(보낼 때 비로소 AI 제공사로 간다).
 */
@Composable
fun SecurityResult(result: ServerSetup.Security, onAsk: (String) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(Space.s)) {
    if (result.os != "unknown") Meta(tr("서버: ${result.os} ${result.osVersion}", "Server: ${result.os} ${result.osVersion}"))
    if (!result.root) Hint(tr(
        "일반 계정으로 점검해 일부 항목(실패 로그인 등)은 읽지 못할 수 있습니다.",
        "Checked as a non-root account, so some items (such as failed logins) may be unreadable.",
    ))

    // 밀린 보안 업데이트 = 배포판이 CVE를 백포트로 고친 것 (CVE-A, 백포트까지 반영돼 정확)
    when (val n = result.securityUpdates) {
        null -> Finding(Level.UNKNOWN, tr("밀린 보안 업데이트를 확인하지 못했습니다(apt 캐시 없음 또는 권한).", "Could not check for pending security updates (no apt cache or no permission)."))
        0 -> Finding(Level.OK, tr("밀린 보안 업데이트가 없습니다.", "No pending security updates."))
        else -> Finding(Level.RISK, tr("보안 업데이트 ${n}개가 밀려 있습니다. 배포판이 CVE를 백포트로 고친 것들입니다.", "$n security updates are pending — these are CVE fixes the distro has backported."))
    }
    if (result.securityUpdates != null || result.updates != null) Hint(tr("마지막 apt 업데이트 시점 기준입니다.", "Based on the last time apt refreshed its package lists."))

    // 열린 포트 = 공격 표면
    when {
        !result.portsKnown -> Finding(Level.UNKNOWN, tr("열린 포트를 읽지 못했습니다.", "Could not read open ports."))
        result.ports.isEmpty() -> Finding(Level.OK, tr("밖에서 닿을 수 있는 TCP 포트가 없습니다.", "No TCP ports are reachable from outside the server."))
        else -> Finding(Level.OK, tr("바깥을 향해 열린 TCP 포트(공격 표면): ${result.ports.joinToString(", ")}", "TCP ports open to the outside (attack surface): ${result.ports.joinToString(", ")}"))
    }
    if (result.localPorts.isNotEmpty()) Hint(tr("서버 안에서만 닿는 포트: ${result.localPorts.joinToString(", ")}", "Ports reachable only from the server itself: ${result.localPorts.joinToString(", ")}"))

    // SSH 설정: 파일을 못 읽으면 한 줄로, 읽으면 비밀번호/ root 로그인을 각각
    if (result.passwordAuth == null && result.rootLogin == null && !result.sshdOverrides) {
        Finding(Level.UNKNOWN, tr("SSH 설정(sshd_config)을 읽지 못했습니다.", "Could not read the SSH config (sshd_config)."))
    } else {
        val note = tr(" (sshd_config.d가 값을 덮을 수 있어 서버에서 sshd -T로 확인 필요)", " (sshd_config.d may override this; verify with sshd -T on the server)")
        // 비밀번호 SSH 로그인
        when {
            result.passwordAuth == "no" && !result.sshdOverrides -> Finding(Level.OK, tr("비밀번호 SSH 로그인이 꺼져 있습니다.", "Password SSH login is disabled."))
            result.passwordAuth == "no" -> Finding(Level.UNKNOWN, tr("비밀번호 SSH 로그인이 파일 기준으로는 꺼져 있습니다.", "Password SSH login is off per the main config file.") + note)
            result.passwordAuth == "yes" -> Finding(Level.RISK, tr("비밀번호 SSH 로그인이 켜져 있습니다. 무차별 대입 공격 표면입니다.", "Password SSH login is enabled — a brute-force attack surface.") + (if (result.sshdOverrides) note else ""))
            else -> Finding(Level.UNKNOWN, tr("비밀번호 SSH 로그인이 설정에 없어 배포판 기본(보통 켜짐)을 따릅니다. sshd -T로 확인하세요.", "Password SSH login is unset, so it follows the distro default (usually on). Verify with sshd -T."))
        }
        // root 직접 로그인
        when {
            result.rootLogin == "yes" && result.passwordAuth == "no" -> Finding(Level.RISK, tr("root가 직접 SSH 로그인할 수 있습니다. 비밀번호 로그인은 꺼져 있어 키가 필요합니다.", "root can log in directly over SSH. Password login is off, so a key is needed.") + (if (result.sshdOverrides) note else ""))
            result.rootLogin == "yes" -> Finding(Level.RISK, tr("root가 비밀번호로도 직접 SSH 로그인할 수 있습니다.", "root can log in directly over SSH, password included.") + (if (result.sshdOverrides) note else ""))
            result.rootLogin == "no" && !result.sshdOverrides -> Finding(Level.OK, tr("root 직접 SSH 로그인이 꺼져 있습니다.", "Direct root SSH login is disabled."))
            result.rootLogin in setOf("prohibit-password", "without-password", "forced-commands-only") && !result.sshdOverrides ->
                Finding(Level.OK, tr("root는 키로만 로그인할 수 있습니다(비밀번호 불가).", "root can log in by key only (no password)."))
            result.rootLogin == "default" && !result.sshdOverrides -> Finding(Level.OK, tr("root 로그인이 설정에 없어 기본값(키만 허용)을 따릅니다.", "root login is unset, so it follows the default (key only)."))
            result.rootLogin != null -> Finding(Level.UNKNOWN, tr("root 로그인은 파일 기준 '${result.rootLogin}'입니다.", "Root login is '${result.rootLogin}' per the main config file.") + note)
        }
    }

    // sudo 권한 계정
    result.sudoers?.let { Finding(Level.OK, tr("sudo/wheel 그룹 계정 ${it}개.", "$it account(s) in the sudo/wheel group.")) }
        ?: Finding(Level.UNKNOWN, tr("sudo 권한 계정을 확인하지 못했습니다.", "Could not check accounts with sudo."))

    // 실패 로그인
    result.failedLogins?.let { Finding(Level.OK, tr("로그에 남은 실패 로그인 ${it}건(최대 200).", "$it failed login(s) in the log (up to 200).")) }
        ?: Finding(Level.UNKNOWN, tr("실패 로그인 기록은 보통 root만 읽습니다.", "Failed-login records are usually readable only by root."))

    Hint(tr(
        "이 점검은 앱이 정해진 읽기 전용 명령으로 한 것이며, AI를 거치지 않고 실행 기록에도 남지 않습니다.",
        "This check runs fixed read-only commands in the app — it does not go through the AI and is not written to the command log.",
    ))
    SoftButton({ onAsk(securityQuestion(result)) }) { Text(tr("AI에게 물어보기", "Ask the AI")) }
}

/** 방어(레드팀) 관점의 질문. 보낼 때 비로소 AI 제공사로 가므로, 본인 서버의 약점을 찾아 고치려는 뜻을 분명히 적는다. */
private fun securityQuestion(r: ServerSetup.Security): String {
    fun yn(value: String?, on: String): String = when (value) {
        null -> tr("확인 못 함", "unknown")
        "yes" -> on
        "no" -> tr("꺼짐", "off")
        "default" -> tr("설정 없음(기본값)", "unset (default)")
        else -> value
    }
    val lines = buildString {
        appendLine(tr("- OS: ${r.os} ${r.osVersion}", "- OS: ${r.os} ${r.osVersion}"))
        appendLine(tr("- 밀린 보안 업데이트: ${r.securityUpdates?.toString() ?: "확인 못 함"}", "- Pending security updates: ${r.securityUpdates?.toString() ?: "unknown"}"))
        appendLine(tr(
            "- 바깥을 향해 열린 TCP 포트: ${if (!r.portsKnown) "확인 못 함" else r.ports.takeIf { it.isNotEmpty() }?.joinToString(", ") ?: "없음"}",
            "- TCP ports open to the outside: ${if (!r.portsKnown) "unknown" else r.ports.takeIf { it.isNotEmpty() }?.joinToString(", ") ?: "none"}",
        ))
        if (r.localPorts.isNotEmpty()) appendLine(tr("- 서버 안에서만 닿는 TCP 포트: ${r.localPorts.joinToString(", ")}", "- TCP ports reachable only from the server itself: ${r.localPorts.joinToString(", ")}"))
        appendLine(tr("- 비밀번호 SSH 로그인: ${yn(r.passwordAuth, "켜짐")}", "- Password SSH login: ${yn(r.passwordAuth, "on")}"))
        appendLine(tr("- root 직접 로그인: ${yn(r.rootLogin, "켜짐")}", "- Direct root login: ${yn(r.rootLogin, "on")}"))
        appendLine(tr("- sudo/wheel 계정 수: ${r.sudoers?.toString() ?: "확인 못 함"}", "- Accounts in sudo/wheel: ${r.sudoers?.toString() ?: "unknown"}"))
        append(tr("- 로그의 실패 로그인: ${r.failedLogins?.toString() ?: "확인 못 함"}", "- Failed logins in log: ${r.failedLogins?.toString() ?: "unknown"}"))
    }
    return tr(
        "제가 소유한 리눅스 서버를 레드팀 관점에서 방어하려고 읽기 전용으로 점검한 결과입니다. 아래 각 항목이 공격 표면에서 어떤 약점이 될 수 있는지, 위험하면 어떻게 고치는지 알려 주세요. 뚫어 달라는 게 아니라 약점을 찾아 고치려는 겁니다.\n\n$lines",
        "This is a read-only check of my own Linux server, done to defend it from a red-team viewpoint. For each item below, explain how it could be a weakness in the attack surface and, if risky, how to fix it. I am not asking you to break in — I want to find and fix weaknesses.\n\n$lines",
    )
}
