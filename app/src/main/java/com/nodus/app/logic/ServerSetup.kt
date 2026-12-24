package com.nodus.app.logic

import com.nodus.app.tr
import java.time.LocalDate

/** 서버를 준비하는 명령과, 준비된 정도를 읽는 규칙 */
object ServerSetup {
    /** 서버에서 관리자 권한이 없는 계정으로 만들 때의 이름 */
    const val ACCOUNT_COMMAND = "sudo useradd -m -s /bin/bash nodus && sudo passwd nodus"

    /** Tailscale SSH를 끈다. 켜져 있으면 Tailscale 주소의 22번 포트를 가져가 이 앱이 등록한 키를 쓰지 않는다. */
    const val NO_TAILSCALE_SSH = "sudo tailscale set --ssh=false"

    /** 앱에 적을 값이 든 줄의 앞 */
    private const val RESULT = "NODUS"

    /**
     * 서버의 터미널에 한 번 붙여 넣으면 sshd와 gdb를 설치하고 앱에 적을 값을 보여 준다. 이미 있는 것은 그대로 둔다.
     * sudo가 비밀번호를 물을 때 뒤의 줄이 비밀번호로 들어가지 않게 괄호로 묶는다. 셸은 괄호가 닫힐 때까지 읽은 뒤에 실행한다.
     * zsh는 터미널에서 #를 주석으로 보지 않으므로 주석을 넣지 않는다.
     * @param tailscale 밖에서도 접속할 수 있게 Tailscale을 설치하고 그 주소를 쓸지
     */
    fun command(tailscale: Boolean): String {
        val curl = if (tailscale) " curl" else ""
        val address = if (tailscale) "tailscale ip -4" else """ip -4 route get 1.1.1.1 | sed -n "s/.* src \([0-9.]*\).*/\1/p""""
        return buildString {
            appendLine("(set -e")
            appendLine("""S=sudo; if [ "$(id -u)" = 0 ]; then S=env; fi""")
            appendLine("if command -v apt-get >/dev/null; then")
            appendLine("  \$S apt-get update || true")
            appendLine("  \$S apt-get install -y openssh-server gdb$curl")
            appendLine("  \$S systemctl enable --now ssh")
            appendLine("elif command -v dnf >/dev/null; then")
            appendLine("  \$S dnf install -y openssh-server gdb$curl")
            appendLine("  \$S systemctl enable --now sshd")
            appendLine("elif command -v pacman >/dev/null; then")
            appendLine("  \$S pacman -S --needed --noconfirm openssh gdb$curl")
            appendLine("  \$S systemctl enable --now sshd")
            appendLine("else echo \"apt, dnf, pacman: not found\"; exit 1; fi")
            if (tailscale) {
                appendLine("command -v tailscale >/dev/null || curl -fsSL https://tailscale.com/install.sh | sh")
                appendLine("tailscale status >/dev/null 2>&1 || \$S tailscale up")
            }
            appendLine("for k in ecdsa rsa; do ssh-keygen -lf /etc/ssh/ssh_host_\${k}_key.pub || true; done")
            append("echo \"$RESULT $(id -un)@$($address)\")")
        }
    }

    // ---- 붙여 넣은 주소 ----

    /** @property port 적혀 있지 않으면 null이다. */
    data class Address(val user: String, val host: String, val port: String?)

    private val pasted = Regex("""(?:$RESULT\s+|ssh\s+|ssh://)?([^\s@:/]+)@(?:\[([0-9A-Fa-f:.]+)]|([^\s@:/\[\]]+))(?::(\d{1,5}))?/?""")

    /** "nodus@100.64.0.1"처럼 아이디까지 든 글을 나눈다. 그런 글이 아니면 null이다. */
    fun address(text: String): Address? = pasted.matchEntire(text.trim())?.destructured?.let { (user, v6, host, port) ->
        Address(user, v6.ifEmpty { host }, port.ifEmpty { null })
    }

    // ---- 서버 점검 ----

    /** 디버깅에 자주 쓰는 도구와 그것이 든 패키지. 순서는 apt, dnf, pacman이다. */
    private val tools = linkedMapOf(
        "gdb" to listOf("gdb", "gdb", "gdb"),
        "gcc" to listOf("gcc", "gcc", "gcc"),
        "objdump" to listOf("binutils", "binutils", "binutils"),
        "file" to listOf("file", "file", "file"),
        "strace" to listOf("strace", "strace", "strace"),
        "ltrace" to listOf("ltrace", "ltrace", "ltrace"),
        "python3" to listOf("python3", "python3", "python"),
        "tmux" to listOf("tmux", "tmux", "tmux"),
    )
    private val installers = linkedMapOf(
        "apt" to "sudo apt-get install -y",
        "dnf" to "sudo dnf install -y",
        "pacman" to "sudo pacman -S --needed",
    )

    /**
     * 읽기만 하는 점검. 결과를 [Ssh.READY] 뒤에 한 줄로 출력한다.
     * 이 기기의 키 만료일이 없으면(만료를 껐으면) 다른 기기의 것을 읽지 않게 --peers=false로 묻는다.
     */
    val CHECK_SCRIPT =
        """exec bash --norc -c 'm=; for t in ${tools.keys.joinToString(" ")}; do command -v ${'$'}t >/dev/null || m=${'$'}m,${'$'}t; done; """ +
            """p=; for t in apt-get dnf pacman; do command -v ${'$'}t >/dev/null && p=${'$'}t && break; done; """ +
            """f=${'$'}(df -Pk "${'$'}HOME" 2>/dev/null | awk "NR==2{print \${'$'}4}"); u=${'$'}(du -sk "${'$'}HOME/${Ssh.FOLDER}" 2>/dev/null | cut -f1); """ +
            """s=no; k=; if command -v tailscale >/dev/null; then s=off; if timeout 5 tailscale status >/dev/null 2>&1; then s=on; """ +
            """k=${'$'}(timeout 5 tailscale status --json --peers=false 2>/dev/null | sed -n "s/^ *.KeyExpiry.: *.\([0-9-]*\)T.*/\1/p" | head -n1); fi; fi; """ +
            """echo "${Ssh.READY} uid=${'$'}(id -u) missing=${'$'}m pm=${'$'}p free=${'$'}f used=${'$'}u tailscale=${'$'}s expiry=${'$'}k"' </dev/null"""

    /**
     * @property missing 없는 도구
     * @property install 없는 도구를 설치하는 명령. 패키지 관리자를 모르면 null이다.
     * @property freeKb 계정의 폴더에 남은 공간
     * @property usedKb ~/nodus가 쓰는 공간
     * @property tailscale 켜져 있으면 true, 설치만 되어 있으면 false, 없으면 null
     * @property expiry Tailscale 키가 만료되는 날. 만료를 껐거나 알 수 없으면 null이다.
     */
    data class Checkup(val root: Boolean, val missing: List<String>, val install: String?, val freeKb: Long?, val usedKb: Long?, val tailscale: Boolean?, val expiry: LocalDate?)

    fun checkup(line: String): Checkup {
        val values = line.split(' ').mapNotNull { part -> part.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
        val missing = values["missing"].orEmpty().split(',').filter { it in tools }
        val manager = values["pm"].orEmpty().removeSuffix("-get")
        val packages = installers.keys.indexOf(manager).takeIf { it >= 0 }?.let { i -> missing.map { tools.getValue(it)[i] } }
        return Checkup(
            root = values["uid"] == "0",
            missing = missing,
            install = packages?.takeIf { it.isNotEmpty() }?.let { "${installers.getValue(manager)} ${it.joinToString(" ")}" },
            freeKb = values["free"]?.toLongOrNull(),
            usedKb = values["used"]?.toLongOrNull(),
            tailscale = when (values["tailscale"]) {
                "on" -> true
                "off" -> false
                else -> null
            },
            expiry = values["expiry"]?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
        )
    }

    fun size(kb: Long): String = when {
        kb >= 1L shl 20 -> String.format(java.util.Locale.US, "%.1fGB", kb / (1 shl 20).toDouble())
        kb >= 1 shl 10 -> "${kb shr 10}MB"
        else -> "${kb}KB"
    }
}

/** Tailscale 주소인지 가리는 규칙 */
object Tailnet {
    const val APP = "com.tailscale.ipn"

    /** Tailscale이 기기에 주는 주소. 공식 소스의 net/tsaddr에 있는 100.64.0.0/10과 fd7a:115c:a1e0::/48이다. */
    fun isAddress(host: String): Boolean {
        val name = host.lowercase().substringBefore('%')
        if (name.endsWith(".ts.net") || name.endsWith(".ts.net.")) return true
        if (name.startsWith("fd7a:115c:a1e0:")) return true
        val parts = name.split('.').map { it.toIntOrNull() ?: return false }
        return parts.size == 4 && parts.all { it in 0..255 } && parts[0] == 100 && parts[1] in 64..127
    }

    /** 이 기기의 Tailscale이 꺼져 있어 닿지 못했을 때의 말 */
    fun offMessage(): String = tr(
        "이 기기의 Tailscale이 꺼져 있습니다. 켠 뒤 다시 시도하세요.",
        "Tailscale is off on this device. Turn it on and try again.",
    )
}
