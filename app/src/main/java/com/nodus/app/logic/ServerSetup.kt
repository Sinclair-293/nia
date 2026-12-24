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

    // ---- 방화벽 생성 (옵션, 방법 2) ----

    /** 셸 문장에 그대로 들어가므로, 이 글자만으로 된 계정 이름에만 방화벽 명령을 만든다. */
    val accountName = Regex("^[A-Za-z0-9._-]{1,32}$")

    /** 허용 목록 항목 가운데 셸에 안전한 IP·도메인·CIDR만. 다른 글자가 섞인 항목은 버린다. */
    private val firewallHost = Regex("^[A-Za-z0-9._:/-]{1,255}$")

    /**
     * [account] 계정의 바깥 연결을 [allow]과 서버 자신(loopback), DNS로만 제한하는 iptables 명령.
     * 앱은 실행하지 않고, 사용자가 서버에 한 번 붙여 넣는다. Ubuntu·Debian(apt), IPv4 기준이다.
     * 도메인은 붙여 넣는 시점에 한 번 해석하므로, 주소가 바뀌거나 목록을 고치면 다시 붙여 넣어야 한다.
     * 재부팅해도 남도록 netfilter-persistent로 저장한다. [account]에 sudo가 있으면 우회할 수 있다.
     */
    fun firewall(account: String, allow: List<String>): String {
        val hosts = allow.map { it.trim() }.filter { firewallHost.matches(it) }
        return buildString {
            appendLine("(set -e")
            appendLine("U=$account")
            appendLine("""S=sudo; [ "${'$'}(id -u)" = 0 ] && S=env""")
            appendLine("""${'$'}S iptables -N NODUS_OUT 2>/dev/null || ${'$'}S iptables -F NODUS_OUT""")
            appendLine("""${'$'}S iptables -A NODUS_OUT -o lo -j ACCEPT""")
            appendLine("""${'$'}S iptables -A NODUS_OUT -m conntrack --ctstate ESTABLISHED,RELATED -j ACCEPT""")
            appendLine("""${'$'}S iptables -A NODUS_OUT -p udp --dport 53 -j ACCEPT""")
            appendLine("""${'$'}S iptables -A NODUS_OUT -p tcp --dport 53 -j ACCEPT""")
            if (hosts.isNotEmpty()) {
                appendLine("for h in ${hosts.joinToString(" ")}; do")
                appendLine("""  case "${'$'}h" in""")
                appendLine("""    *[a-zA-Z]*) for ip in ${'$'}(getent ahostsv4 "${'$'}h" | awk '{print ${'$'}1}' | sort -u); do ${'$'}S iptables -A NODUS_OUT -d "${'$'}ip" -j ACCEPT; done ;;""")
                appendLine("""    *) ${'$'}S iptables -A NODUS_OUT -d "${'$'}h" -j ACCEPT ;;""")
                appendLine("  esac")
                appendLine("done")
            }
            appendLine("""${'$'}S iptables -A NODUS_OUT -j REJECT""")
            appendLine("""${'$'}S iptables -C OUTPUT -m owner --uid-owner "${'$'}U" -j NODUS_OUT 2>/dev/null || ${'$'}S iptables -A OUTPUT -m owner --uid-owner "${'$'}U" -j NODUS_OUT""")
            appendLine("""${'$'}S DEBIAN_FRONTEND=noninteractive apt-get install -y iptables-persistent netfilter-persistent""")
            append("""${'$'}S netfilter-persistent save)""")
        }
    }

    /** [firewall]이 만든 규칙을 지우는 명령. */
    fun firewallUndo(account: String): String = buildString {
        appendLine("""(S=sudo; [ "${'$'}(id -u)" = 0 ] && S=env""")
        appendLine("""${'$'}S iptables -D OUTPUT -m owner --uid-owner $account -j NODUS_OUT 2>/dev/null || true""")
        appendLine("""${'$'}S iptables -F NODUS_OUT 2>/dev/null || true""")
        appendLine("""${'$'}S iptables -X NODUS_OUT 2>/dev/null || true""")
        append("""${'$'}S netfilter-persistent save 2>/dev/null || true)""")
    }

    // ---- 보안 점검 ----

    /**
     * 읽기만 하는 보안 점검. 아무것도 바꾸지 않고, sudo나 비밀번호를 쓰지 않는다.
     * 결과를 [Ssh.READY] 뒤에 한 줄로 출력한다. 권한이 없어 읽지 못하는 항목은 unknown으로 둔다.
     * 느린 apt는 timeout으로 묶어 멈추지 않게 하고, 열린 TCP 포트는 도구에 기대지 않고 /proc에서 직접 읽는다.
     */
    val SECURITY_SCRIPT =
        """exec bash --norc -c '
os=${'$'}(sed -n "s/^ID=//p" /etc/os-release 2>/dev/null | tr -d "\"" | head -n1); [ -z "${'$'}os" ] && os=unknown
ov=${'$'}(sed -n "s/^VERSION_ID=//p" /etc/os-release 2>/dev/null | tr -d "\"" | head -n1); [ -z "${'$'}ov" ] && ov=unknown
uid=${'$'}(id -u)
pt=unknown; pn=unknown
if [ -r /proc/net/tcp ]; then
  pt=${'$'}({ for f in /proc/net/tcp /proc/net/tcp6; do [ -r "${'$'}f" ] && awk "\${'$'}4==\"0A\"{split(\${'$'}2,a,\":\"); print a[2]}" "${'$'}f"; done; } | while read -r h; do printf "%d\n" "0x${'$'}h" 2>/dev/null; done | sort -un | tr "\n" "," | sed "s/,${'$'}//")
  [ -z "${'$'}pt" ] && pt=none
  pn=${'$'}(printf "%s" "${'$'}pt" | awk -F, "{print (\${'$'}1==\"none\")?0:NF}")
fi
pm=none; for t in apt-get dnf pacman; do command -v "${'$'}t" >/dev/null 2>&1 && pm="${'$'}t" && break; done
up=unknown; se=unknown
if [ "${'$'}pm" = "apt-get" ]; then
  a=${'$'}(timeout 20 apt-get -s upgrade 2>/dev/null)
  if [ -n "${'$'}a" ]; then up=${'$'}(printf "%s\n" "${'$'}a" | grep -c "^Inst"); se=${'$'}(printf "%s\n" "${'$'}a" | grep "^Inst" | grep -ic security); fi
fi
rl=unknown; pa=unknown; sover=0
sc=/etc/ssh/sshd_config
if [ -r "${'$'}sc" ]; then
  rl=${'$'}(grep -iE "^[[:space:]]*PermitRootLogin[[:space:]]" "${'$'}sc" 2>/dev/null | head -n1 | awk "{print tolower(\${'$'}2)}"); [ -z "${'$'}rl" ] && rl=default
  pa=${'$'}(grep -iE "^[[:space:]]*PasswordAuthentication[[:space:]]" "${'$'}sc" 2>/dev/null | head -n1 | awk "{print tolower(\${'$'}2)}"); [ -z "${'$'}pa" ] && pa=default
  ls /etc/ssh/sshd_config.d/*.conf >/dev/null 2>&1 && sover=1
fi
su=${'$'}({ getent group sudo; getent group wheel; } 2>/dev/null | awk -F: "{print \${'$'}4}" | tr "," "\n" | grep -c .)
[ -z "${'$'}su" ] && su=unknown
fl=unknown
if command -v lastb >/dev/null 2>&1 && [ -r /var/log/btmp ]; then fl=${'$'}(lastb -n 200 2>/dev/null | grep -cE "^[A-Za-z]"); fi
echo "${Ssh.READY} os=${'$'}os osver=${'$'}ov uid=${'$'}uid ports=${'$'}pt portn=${'$'}pn pm=${'$'}pm upd=${'$'}up sec=${'$'}se rootlogin=${'$'}rl passauth=${'$'}pa sshd_over=${'$'}sover sudoers=${'$'}su failed=${'$'}fl"
' </dev/null"""

    /**
     * 보안 점검 결과. 읽지 못한 항목은 null 또는 빈 값이다. 앱이 정해진 명령만 돌린 것이라 AI가 끼어들지 않는다.
     * @property root 점검이 서버에서 root로 돌았는지. root면 더 많은 항목을 읽는다.
     * @property ports 수신 대기 중인 TCP 포트
     * @property portsKnown 포트를 읽을 수 있었는지
     * @property updates 밀린 업데이트 수. 모르면 null
     * @property securityUpdates 그중 보안 업데이트로 보이는 수. 모르면 null
     * @property rootLogin sshd_config의 PermitRootLogin 값(소문자). 설정에 없으면 "default", 못 읽었으면 null
     * @property passwordAuth PasswordAuthentication 값. 설정에 없으면 "default", 못 읽었으면 null
     * @property sshdOverrides sshd_config.d에 .conf가 있어 파일만으로는 실제 값이 확실치 않은지
     * @property sudoers sudo/wheel 그룹에 든 계정 수. 모르면 null
     * @property failedLogins 로그에 남은 실패 로그인 수(최대 200). 보통 root만 읽어 모르면 null
     */
    data class Security(
        val os: String,
        val osVersion: String,
        val root: Boolean,
        val ports: List<Int>,
        val portsKnown: Boolean,
        val updates: Int?,
        val securityUpdates: Int?,
        val rootLogin: String?,
        val passwordAuth: String?,
        val sshdOverrides: Boolean,
        val sudoers: Int?,
        val failedLogins: Int?,
        val pm: String,
    )

    fun security(line: String): Security {
        val v = line.split(' ').mapNotNull { part -> part.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
        fun known(key: String): String? = v[key]?.takeIf { it != "unknown" }
        val ports = v["ports"]
        return Security(
            os = v["os"].orEmpty().ifBlank { "unknown" },
            osVersion = v["osver"].orEmpty().ifBlank { "unknown" },
            root = v["uid"] == "0",
            ports = if (ports == null || ports == "unknown" || ports == "none") emptyList() else ports.split(',').mapNotNull { it.toIntOrNull() },
            portsKnown = ports != null && ports != "unknown",
            updates = known("upd")?.toIntOrNull(),
            securityUpdates = known("sec")?.toIntOrNull(),
            rootLogin = known("rootlogin"),
            passwordAuth = known("passauth"),
            sshdOverrides = v["sshd_over"] == "1",
            sudoers = known("sudoers")?.toIntOrNull(),
            failedLogins = known("failed")?.toIntOrNull(),
            pm = v["pm"].orEmpty().ifBlank { "none" },
        )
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
