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

    /** 셸에 그대로 넣어도 되는 주소와 도메인 */
    private val firewallHost = Regex("^[A-Za-z0-9][A-Za-z0-9._:/-]{0,254}$|^::[0-9A-Fa-f:./]*$")

    /** 허용 목록 한 줄을 방화벽에 넣을 모양으로 바꾼다. http://와 포트는 떼고, 읽을 수 없으면 null이다. */
    private fun firewallEntry(line: String): Whitelist.Entry? {
        val entry = Whitelist.entry(line) ?: return null
        if (entry.name == null) return entry.takeIf { firewallHost.matches(it.text) }
        val name = runCatching { java.net.IDN.toASCII(entry.name) }.getOrNull() ?: return null
        return Whitelist.Entry(name, name, null).takeIf { firewallHost.matches(name) }
    }

    /** 방화벽 명령에 넣지 못하는 허용 목록의 줄들 */
    fun firewallSkipped(allow: List<String>): List<String> = allow.filter { firewallEntry(it) == null }

    private fun firewallUnit(account: String) = "nodus-firewall-$account"

    /**
     * [account] 계정의 바깥 연결을 [allow]과 서버 자신(loopback), 서버가 쓰는 DNS로만 제한하는 명령.
     * 앱은 실행하지 않고, 사용자가 서버에 한 번 붙여 넣는다. systemd와 iptables가 있는 서버용이다.
     *
     * root만 고칠 수 있는 스크립트를 만들고, 부팅할 때마다 systemd가 다시 건다. iptables-persistent를 쓰지 않는 것은
     * Ubuntu에서 ufw와 함께 설치할 수 없어 쓰던 방화벽이 지워지기 때문이다. 규칙은 다른 방화벽이 먼저 허용하지 않게 OUTPUT의 맨 앞에 둔다.
     * 도메인은 걸 때마다 한 번 해석한다. [account]에 sudo가 있으면 우회할 수 있다.
     */
    fun firewall(account: String, allow: List<String>): String {
        val entries = allow.mapNotNull(::firewallEntry)
        val (names, addresses) = entries.partition { it.name != null }
        val (v6, v4) = addresses.partition { it.span?.v6 == true }
        fun List<Whitelist.Entry>.words() = map { it.text }.distinct().joinToString(" ")
        val unit = firewallUnit(account)
        return """(set -e
S=sudo; [ "$(id -u)" = 0 ] && S=env
${'$'}S tee /usr/local/sbin/$unit >/dev/null <<'NODUS'
#!/bin/bash
set -eu
PATH=/usr/sbin:/usr/bin:/sbin:/bin
id=$(id -u -- "$account")
C="NODUS_${'$'}id"
V4="${v4.words()}"
V6="${v6.words()}"
for n in ${names.words()}; do
  found=$(getent ahosts "${'$'}n" | awk '{print $1}' | sort -u) || true
  [ -n "${'$'}found" ] || echo "nodus: ${'$'}n not resolved" >&2
  for ip in ${'$'}found; do case "${'$'}ip" in *:*) V6="${'$'}V6 ${'$'}ip" ;; *) V4="${'$'}V4 ${'$'}ip" ;; esac; done
done
D4=""; D6=""
for ip in $(awk '$1=="nameserver"{print $2}' /etc/resolv.conf); do case "${'$'}ip" in *:*) D6="${'$'}D6 ${'$'}{ip%%%*}" ;; *) D4="${'$'}D4 ${'$'}ip" ;; esac; done
apply() {
  "$1" -w -N "${'$'}C" 2>/dev/null || "$1" -w -F "${'$'}C"
  "$1" -w -A "${'$'}C" -o lo -j ACCEPT
  "$1" -w -A "${'$'}C" -m conntrack --ctstate ESTABLISHED,RELATED -j ACCEPT
  for ip in $3; do for p in udp tcp; do "$1" -w -A "${'$'}C" -d "${'$'}ip" -p "${'$'}p" --dport 53 -j ACCEPT; done; done
  for ip in $2; do "$1" -w -A "${'$'}C" -d "${'$'}ip" -j ACCEPT; done
  "$1" -w -A "${'$'}C" -j REJECT
  while "$1" -w -D OUTPUT -m owner --uid-owner "${'$'}id" -j "${'$'}C" 2>/dev/null; do :; done
  "$1" -w -I OUTPUT 1 -m owner --uid-owner "${'$'}id" -j "${'$'}C"
}
apply iptables "${'$'}V4" "${'$'}D4"
if ip6tables -w -S OUTPUT >/dev/null 2>&1; then apply ip6tables "${'$'}V6" "${'$'}D6"; fi
NODUS
${'$'}S chmod 755 /usr/local/sbin/$unit
${'$'}S tee /etc/systemd/system/$unit.service >/dev/null <<'NODUS'
[Unit]
Description=Nodus outbound limit for $account
Wants=network-online.target
After=network-online.target nss-lookup.target ufw.service firewalld.service nftables.service netfilter-persistent.service
[Service]
Type=oneshot
RemainAfterExit=yes
ExecStart=/usr/local/sbin/$unit
[Install]
WantedBy=multi-user.target
NODUS
${'$'}S systemctl daemon-reload
${'$'}S systemctl enable $unit
${'$'}S systemctl restart $unit
${'$'}S iptables -w -S OUTPUT | grep NODUS_)"""
    }

    /** [firewall]이 만든 규칙과 파일을 지우는 명령. */
    fun firewallUndo(account: String): String {
        val unit = firewallUnit(account)
        return """(S=sudo; [ "$(id -u)" = 0 ] && S=env
id=$(id -u -- "$account") || exit 1
${'$'}S systemctl disable --now $unit
for t in iptables ip6tables; do
  while ${'$'}S ${'$'}t -w -D OUTPUT -m owner --uid-owner "${'$'}id" -j "NODUS_${'$'}id" 2>/dev/null; do :; done
  ${'$'}S ${'$'}t -w -F "NODUS_${'$'}id" 2>/dev/null; ${'$'}S ${'$'}t -w -X "NODUS_${'$'}id" 2>/dev/null
done
${'$'}S rm -f /usr/local/sbin/$unit /etc/systemd/system/$unit.service
${'$'}S systemctl daemon-reload)"""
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
pt=unknown; lp=unknown
listen() { for f in /proc/net/tcp /proc/net/tcp6; do [ -r "${'$'}f" ] && awk -v w="${'$'}1" "\${'$'}4==\"0A\"{split(\${'$'}2,a,\":\"); h=a[1]; l=(length(h)==8&&substr(h,7)==\"7F\")||h==\"00000000000000000000000001000000\"||(substr(h,1,24)==\"0000000000000000FFFF0000\"&&substr(h,31)==\"7F\"); if(l==w)print a[2]}" "${'$'}f"; done | while read -r h; do printf "%d\n" "0x${'$'}h"; done | sort -un | tr "\n" "," | sed "s/,${'$'}//"; }
if [ -r /proc/net/tcp ]; then
  pt=${'$'}(listen 0); [ -z "${'$'}pt" ] && pt=none
  lp=${'$'}(listen 1); [ -z "${'$'}lp" ] && lp=none
fi
pm=none; for t in apt-get dnf pacman; do command -v "${'$'}t" >/dev/null 2>&1 && pm="${'$'}t" && break; done
up=unknown; se=unknown
if [ "${'$'}pm" = "apt-get" ] && ls /var/lib/apt/lists/*_Packages* >/dev/null 2>&1; then
  a=${'$'}(timeout 20 apt-get -s upgrade 2>/dev/null)
  if [ -n "${'$'}a" ]; then up=${'$'}(printf "%s\n" "${'$'}a" | grep -c "^Inst"); se=${'$'}(printf "%s\n" "${'$'}a" | grep "^Inst" | grep -ic security); fi
fi
rl=unknown; pa=unknown; sover=0
sc=/etc/ssh/sshd_config
if [ -r "${'$'}sc" ]; then
  main=${'$'}(sed "/^[[:space:]]*[Mm][Aa][Tt][Cc][Hh][[:space:]]/,\${'$'}d" "${'$'}sc")
  rl=${'$'}(printf "%s\n" "${'$'}main" | grep -iE "^[[:space:]]*PermitRootLogin[[:space:]]" | head -n1 | awk "{print tolower(\${'$'}2)}"); [ -z "${'$'}rl" ] && rl=default
  pa=${'$'}(printf "%s\n" "${'$'}main" | grep -iE "^[[:space:]]*PasswordAuthentication[[:space:]]" | head -n1 | awk "{print tolower(\${'$'}2)}"); [ -z "${'$'}pa" ] && pa=default
  ls /etc/ssh/sshd_config.d/*.conf >/dev/null 2>&1 && sover=1
fi
su=${'$'}({ getent group sudo; getent group wheel; } 2>/dev/null | awk -F: "{print \${'$'}4}" | tr "," "\n" | grep -c .)
[ -z "${'$'}su" ] && su=unknown
fl=unknown
if command -v lastb >/dev/null 2>&1 && [ -r /var/log/btmp ]; then fl=${'$'}(lastb -n 200 2>/dev/null | grep -cE "^[A-Za-z]"); fi
echo "${Ssh.READY} os=${'$'}os osver=${'$'}ov uid=${'$'}uid ports=${'$'}pt local=${'$'}lp pm=${'$'}pm upd=${'$'}up sec=${'$'}se rootlogin=${'$'}rl passauth=${'$'}pa sshd_over=${'$'}sover sudoers=${'$'}su failed=${'$'}fl"
' </dev/null"""

    /**
     * 보안 점검 결과. 읽지 못한 항목은 null 또는 빈 값이다. 앱이 정해진 명령만 돌린 것이라 AI가 끼어들지 않는다.
     * @property root 점검이 서버에서 root로 돌았는지. root면 더 많은 항목을 읽는다.
     * @property ports 다른 기기에서 닿을 수 있는 주소로 수신 대기 중인 TCP 포트
     * @property localPorts 서버 자신(loopback)에서만 닿는 TCP 포트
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
        val localPorts: List<Int>,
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
        fun ports(key: String) = known(key).orEmpty().split(',').mapNotNull { it.toIntOrNull() }
        return Security(
            os = v["os"].orEmpty().ifBlank { "unknown" },
            osVersion = v["osver"].orEmpty().ifBlank { "unknown" },
            root = v["uid"] == "0",
            ports = ports("ports"),
            localPorts = ports("local").filterNot { it in ports("ports") },
            portsKnown = known("ports") != null,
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
