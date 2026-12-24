package com.nodus.app.logic

import com.nodus.app.data.AppSettings
import com.nodus.app.data.WhitelistMode
import com.nodus.app.tr

/**
 * SSH로 실행하는 네트워크 명령(nmap, curl 등)이 건드릴 대상을 허용 목록과 견준다.
 * 앱이 강제로 막는 벽이 아니라 사용자가 켜고 끄는 보조 장치다(기본 OFF).
 *
 * 셸을 끝까지 해석하지는 않는다. 흔한 네트워크 도구의 대상 인자를 최선을 다해(best-effort) 뽑아내는 수준이다.
 * 거짓 양성(파일 이름을 대상으로 착각)으로 정상 명령을 막는 쪽보다, 바로 잡아내지 못하는 쪽을 택한다.
 */
object Whitelist {
    /** 대상 인자를 검사할 네트워크 도구. 경로의 마지막 부분(basename)으로 비교한다. */
    val TOOLS = setOf(
        "nmap", "masscan", "zmap", "nc", "ncat", "netcat", "socat", "telnet",
        "ssh", "scp", "sftp", "rsync", "ftp", "tftp",
        "curl", "wget", "ping", "ping6", "fping", "arping", "hping3",
        "traceroute", "traceroute6", "tracepath", "mtr",
        "dig", "host", "nslookup", "whois",
        "nikto", "hydra", "medusa", "sqlmap", "gobuster", "dirb", "feroxbuster", "ffuf", "wfuzz",
        "wpscan", "whatweb", "amass", "sslscan", "sslyze", "testssl.sh",
        "mysql", "psql", "mongo", "redis-cli", "smbclient", "showmount", "snmpwalk", "openssl",
    )

    /** 도구 앞에 올 수 있어 건너뛰는 실행 래퍼 */
    private val WRAPPERS = setOf("sudo", "doas", "nohup", "env", "stdbuf", "nice", "ionice", "setsid", "time", "command")

    /** 목록과 상관없이 늘 허용하는 대상(자기 자신) */
    private val ALWAYS = setOf("localhost", "127.0.0.1", "::1", "0.0.0.0", "::", "0")

    /** 대상처럼 보여도 파일일 가능성이 큰 확장자. 이런 것은 대상으로 세지 않는다. */
    private val FILE_EXT = setOf(
        "txt", "log", "sh", "py", "rb", "pl", "js", "ts", "json", "xml", "yaml", "yml", "csv", "tsv",
        "conf", "cfg", "ini", "pem", "key", "crt", "cer", "pub", "md", "html", "htm", "php",
        "out", "bin", "so", "a", "o", "c", "cpp", "cc", "h", "hpp", "gz", "tgz", "zip", "tar", "db", "sql", "lst",
    )

    private val assignment = Regex("""^[A-Za-z_][A-Za-z0-9_]*=.*$""")
    private val scheme = Regex("""^[A-Za-z][A-Za-z0-9+.-]*://""")

    /** 설정에 따른 허용 목록 밖 대상. OFF면 늘 빈 목록. */
    fun offLimits(command: String, settings: AppSettings): List<String> {
        if (settings.whitelistMode == WhitelistMode.OFF) return emptyList()
        return scan(command, settings.sshWhitelist, settings.activeSsh?.host)
    }

    /** 경고만(WARN) 모드에서 창에 띄울 한 줄 */
    fun warning(hosts: List<String>): String = tr(
        "허용 목록에 없는 대상: ${hosts.joinToString(", ")}",
        "Target not in your allow list: ${hosts.joinToString(", ")}",
    )

    /** 전체 차단(BLOCK) 모드에서 실행을 막았을 때의 안내 */
    fun blocked(hosts: List<String>): String = tr(
        "허용 목록 밖 대상이라 실행하지 않았습니다: ${hosts.joinToString(", ")}. 설정 > SSH > 허용 목록에서 바꿀 수 있습니다.",
        "Not run: target outside your allow list: ${hosts.joinToString(", ")}. Change it in Settings > SSH > Allow list.",
    )

    /** OFF 여부와 상관없이 순수하게 검사한다(테스트·미리보기용). 허용 목록 밖 대상들을 중복 없이 돌려준다. */
    fun scan(command: String, allowed: List<String>, serverHost: String?): List<String> {
        val always = ALWAYS + listOfNotNull(serverHost?.let(::canonical)).filter { it.isNotEmpty() }
        val list = allowed.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        return targets(command)
            .filter { it !in always && !allows(list, it) }
            .distinct()
    }

    /** 네트워크 도구의 대상 인자로 보이는 호스트들(소문자) */
    private fun targets(command: String): List<String> {
        val out = mutableListOf<String>()
        for (segment in simpleCommands(command)) {
            val tokens = tokenize(segment)
            var i = 0
            // 변수 할당과 실행 래퍼를 건너뛴다.
            loop@ while (i < tokens.size) {
                val t = tokens[i]
                if (assignment.matches(t)) { i++; continue }
                when (base(t)) {
                    in WRAPPERS -> { i++; continue@loop }
                    "timeout" -> { // timeout [옵션] <초> 다음이 실제 명령이다.
                        i++
                        while (i < tokens.size && (tokens[i].startsWith("-") || tokens[i].firstOrNull()?.isDigit() == true)) i++
                        continue@loop
                    }
                }
                break
            }
            if (i >= tokens.size || base(tokens[i]) !in TOOLS) continue
            for (j in i + 1 until tokens.size) {
                val tok = tokens[j]
                if (tok.startsWith("-")) continue // 플래그. 플래그 값에 든 호스트까지는 보지 않는다.
                hostOf(tok)?.let { out += it }
            }
        }
        return out
    }

    /** 명령을 흔한 구분자로 단순 명령들로 나눈다. 완전한 셸 파서가 아니다. */
    private fun simpleCommands(command: String): List<String> =
        command.split(Regex("""\n|;|\||&&|\|\||&|\$\(|`|\(|\)|\{|\}""")).map { it.trim() }.filter { it.isNotEmpty() }

    /** 공백으로 토큰을 나누되 따옴표 안의 공백은 유지한다. */
    private fun tokenize(segment: String): List<String> {
        val tokens = mutableListOf<String>()
        val sb = StringBuilder()
        var quote = ' '
        for (c in segment) {
            when {
                quote != ' ' -> if (c == quote) quote = ' ' else sb.append(c)
                c == '\'' || c == '"' -> quote = c
                c.isWhitespace() -> if (sb.isNotEmpty()) { tokens += sb.toString(); sb.clear() }
                else -> sb.append(c)
            }
        }
        if (sb.isNotEmpty()) tokens += sb.toString()
        return tokens
    }

    private fun base(token: String): String = token.substringAfterLast('/').lowercase()

    /** 토큰 하나에서 호스트를 뽑는다. 호스트가 아니면 null. */
    private fun hostOf(raw: String): String? {
        var t = raw.trim().trim('\'', '"')
        if (t.isEmpty()) return null
        if (scheme.containsMatchIn(t)) t = t.substringAfter("://")
        if ('@' in t) t = t.substringAfterLast('@')
        t = t.substringBefore('/').substringBefore('?').substringBefore('#')
        if (t.startsWith("[")) { // [IPv6]:port
            val end = t.indexOf(']')
            return if (end > 1) t.substring(1, end).lowercase() else null
        }
        if (t.count { it == ':' } == 1) t = t.substringBefore(':') // host:port (IPv4/호스트)
        t = t.trim('.').lowercase()
        return if (looksLikeHost(t)) t else null
    }

    private fun looksLikeHost(t: String): Boolean {
        if (t.isEmpty()) return false
        if (isIpv4(t)) return true
        if (t.count { it == ':' } >= 2) return true // IPv6
        if ('.' !in t) return false
        if (!t.all { it.isLetterOrDigit() || it == '.' || it == '-' }) return false
        val tld = t.substringAfterLast('.')
        // 끝이 글자(2자 이상)여야 도메인으로 본다. 1.2.3 같은 버전 번호와 파일 이름을 거른다.
        if (tld.length < 2 || !tld.all { it.isLetter() }) return false
        return tld !in FILE_EXT
    }

    /** 서버 호스트를 비교용으로 다듬는다(대괄호·포트 제거, 소문자). */
    private fun canonical(host: String): String {
        var t = host.trim().trim('[', ']')
        if (t.count { it == ':' } == 1) t = t.substringBefore(':')
        return t.trim('.').lowercase()
    }

    private fun allows(list: List<String>, host: String): Boolean = list.any { match(it, host) }

    private fun match(entry: String, host: String): Boolean = when {
        entry == host -> true
        '/' in entry -> cidrContains(entry, host) // CIDR
        isIpv4(entry) || isIpv4(host) -> false // IP는 정확히 같아야 한다(위에서 처리)
        else -> host == entry || host.endsWith(".$entry") // 도메인과 그 하위 도메인
    }

    private fun isIpv4(s: String): Boolean {
        val parts = s.split('.')
        return parts.size == 4 && parts.all { p -> p.isNotEmpty() && p.length <= 3 && p.all(Char::isDigit) && p.toInt() in 0..255 }
    }

    private fun ipv4ToInt(s: String): Long =
        s.split('.').fold(0L) { acc, p -> (acc shl 8) or p.toLong() }

    /** entry가 "a.b.c.d/n" CIDR이고 host가 그 범위의 IPv4면 true. */
    private fun cidrContains(entry: String, host: String): Boolean {
        val slash = entry.indexOf('/')
        val net = entry.substring(0, slash)
        val bits = entry.substring(slash + 1).toIntOrNull() ?: return false
        if (!isIpv4(net) || !isIpv4(host) || bits !in 0..32) return false
        if (bits == 0) return true
        val mask = (0xFFFFFFFFL shl (32 - bits)) and 0xFFFFFFFFL
        return (ipv4ToInt(net) and mask) == (ipv4ToInt(host) and mask)
    }
}
