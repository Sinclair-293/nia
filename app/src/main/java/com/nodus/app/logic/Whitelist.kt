package com.nodus.app.logic

import com.nodus.app.data.AppSettings
import com.nodus.app.data.WhitelistMode
import com.nodus.app.tr
import java.math.BigInteger

/**
 * SSH로 실행하는 네트워크 명령(nmap, curl 등)이 건드릴 대상을 허용 목록과 견준다.
 * 앱이 강제로 막는 벽이 아니라 사용자가 켜고 끄는 보조 장치다(기본 OFF).
 *
 * 명령을 실행하지 않고 글만 보므로 모두 찾지는 못한다. 파일에 적힌 대상(-iL), 스크립트 안의 연결, 명령 치환의 결과, 점이 없는 이름은 보지 못한다.
 * 확실하지 않은 것으로 정상 명령을 막는 쪽보다, 잡아내지 못하는 쪽을 택한다.
 */
object Whitelist {
    /**
     * 도구 하나의 인자를 읽는 법
     * @property valued 다음 단어를 값으로 받지만 대상은 아닌 옵션
     * @property targets 값이 접속할 대상인 옵션
     * @property glued 뒤에 붙은 글만 값으로 받는 옵션(mysql -p비밀번호)
     * @property positionals 옵션이 아닌 인자를 읽는 법
     */
    private class Tool(valued: String = "", targets: String = "", glued: String = "", val positionals: Positionals = Positionals.HOSTS) {
        val valued = valued.split(' ').toSet()
        val targets = targets.split(' ').toSet()
        val glued = glued.split(' ').toSet()
    }

    /** RANGES는 10.0.0.0/24나 10.0.0.1-20도 대상으로 읽고, REMOTE는 host:path 모양만, FIRST는 첫 인자만(나머지는 서버에서 실행할 명령) 대상으로 본다. */
    private enum class Positionals { HOSTS, RANGES, REMOTE, FIRST, SOCAT, NONE }

    private const val SSH_VALUED = "-b -c -D -E -e -F -I -i -L -l -m -O -o -p -P -Q -R -S -w -B"
    private const val WEB_VALUED = "-w --wordlist -o --output -H --header --headers -t --threads -x --extensions -s -b -c -a -U -P -m --method -mc -fc -fs -fw -fl -ms -ml -mr -p -d --data -rate -X --timeout"

    private val tools: Map<String, Tool> = buildMap {
        fun add(names: String, tool: Tool) = names.split(' ').forEach { put(it, tool) }
        add("nmap", Tool("-p -oN -oX -oG -oA -oS -iL -e -S -D -g -T --script --script-args --script-args-file --exclude --excludefile --dns-servers --min-rate --max-rate --top-ports --source-port --data --data-string --data-length --ttl --mtu --host-timeout --max-retries --version-intensity --datadir --stylesheet --proxies --scan-delay --max-scan-delay --min-parallelism --max-parallelism --min-hostgroup --max-hostgroup --min-rtt-timeout --max-rtt-timeout --initial-rtt-timeout --port-ratio --spoof-mac --ip-options", glued = "-P", positionals = Positionals.RANGES))
        add("masscan", Tool("-p --ports --rate --max-rate -oX -oJ -oG -oL -oB -c --conf -e --adapter --adapter-ip --adapter-port --router-mac --source-ip --source-port -iL --exclude --excludefile --wait --shard --seed --retries", targets = "--range", positionals = Positionals.RANGES))
        add("zmap", Tool("-p --target-port -r --rate -o --output-file -B --bandwidth -n --max-targets -N --max-results -b --blocklist-file -w --allowlist-file -i --interface -M --probe-module -O --output-module -f -t -c -T -s -S -G -P", positionals = Positionals.RANGES))
        add("fping", Tool("-c -C -i -p -t -r -f -S -I -b -B -H -M -O -Q -x", positionals = Positionals.RANGES))
        add("nc ncat netcat", Tool("-p -w -i -q -s -e -c -X -I -O -T -V -m -o -g -G -P --exec --sh-exec --lua-exec --proxy-type --proxy-auth --source --source-port --wait --delay --idle-timeout --output --hex-dump --max-conns --ssl-cert --ssl-key --allow --deny", targets = "-x --proxy"))
        add("socat", Tool("-b -d -L -T -t -lf -lp -W", positionals = Positionals.SOCAT))
        add("telnet ftp tftp", Tool("-l -n -e -b -X -c -m -P -s"))
        add("ssh", Tool(SSH_VALUED, targets = "-J -W", positionals = Positionals.FIRST))
        add("sftp", Tool(SSH_VALUED, targets = "-J"))
        add("scp", Tool(SSH_VALUED, targets = "-J", positionals = Positionals.REMOTE))
        add("rsync", Tool("-e --rsh --exclude --include --exclude-from --include-from --files-from --password-file --log-file --log-file-format -f --filter --bwlimit --port -T --temp-dir --rsync-path -B --block-size -M --timeout --contimeout --chmod --chown --out-format --compare-dest --copy-dest --link-dest --backup-dir --suffix --partial-dir --max-size --min-size", positionals = Positionals.REMOTE))
        add("curl", Tool("-d --data --data-raw --data-binary --data-ascii --data-urlencode --json -F --form --form-string -H --header --proxy-header -A --user-agent -e --referer -b --cookie -c --cookie-jar -u --user -U --proxy-user --oauth2-bearer -X --request --request-target -w --write-out -T --upload-file -o --output --output-dir -m --max-time --connect-timeout -K --config -E --cert --cert-type --key --key-type --pass --cacert --capath --pinnedpubkey --resolve --connect-to -r --range -C --continue-at --retry --retry-delay --retry-max-time --limit-rate --interface --local-port -D --dump-header -Y -y -z --time-cond -t -P -Q --quote --max-redirs --max-filesize --ciphers --tls13-ciphers --tls-max --curves --proto --proto-redir --proto-default --dns-servers --noproxy --trace --trace-ascii --stderr --aws-sigv4 --variable --unix-socket --abstract-unix-socket --doh-url --keepalive-time --url-query --rate --parallel-max --etag-save --etag-compare --netrc-file --login-options --mail-from --mail-rcpt --service-name", targets = "--url -x --proxy --preproxy --socks4 --socks4a --socks5 --socks5-hostname"))
        add("wget", Tool("-O --output-document -o --output-file -a --append-output -P --directory-prefix -i --input-file -U --user-agent -e --execute --header --post-data --post-file --body-data --body-file --method --user --password --http-user --http-password -T --timeout --connect-timeout --read-timeout -t --tries -w --wait --waitretry -A --accept -R --reject -D --domains --exclude-domains -I -X -l --level -Q --quota --load-cookies --save-cookies --referer --limit-rate --ca-certificate --ca-directory --certificate --private-key -B --base --accept-regex --reject-regex --cut-dirs --default-page --secure-protocol --bind-address"))
        add("ping ping6 arping", Tool("-c -i -I -s -t -T -W -w -M -Q -S -l -m -p"))
        add("hping3", Tool("-c --count -i --interval -I --interface -s --baseport -p --destport -d --data -E --file -a --spoof -t --ttl -w --win -M --setseq -L --setack -N --id -g --fragoff -m --mtu -o --tos -C --icmptype -K --icmpcode -e --sign"))
        add("traceroute traceroute6 tracepath", Tool("-m -p -q -w -i -s -f -z -g -N -M -t -l -O"))
        add("mtr", Tool("-c -i -o -P -s -m -f -a -F -L -Z -G -B -Q --report-cycles --interval --order --port --psize --max-ttl --first-ttl --address"))
        add("dig", Tool("-p -t -c -b -f -k -y"))
        add("host nslookup", Tool("-t -c -R -W -N -m"))
        add("whois", Tool("-p", targets = "-h --host"))
        add("nikto", Tool("-p -port -o -output -Format -Tuning -T -id -useragent -timeout -maxtime -Plugins -Display -evasion -root -vhost -config -Pause -until", targets = "-h -host -url -useproxy"))
        add("hydra", Tool("-l -L -p -P -C -s -t -T -w -W -c -o -b -e -x -M -m -U"))
        add("medusa", Tool("-H -u -U -p -P -C -O -e -M -m -n -t -T -g -r -c -v -w -Z", targets = "-h"))
        add("sqlmap", Tool("--data --cookie --cookie-del --dbms --level --risk -p -D -T -C -U --technique --threads --user-agent -A --referer --host -H --header --headers -r -m -l -g -c -v --method --proxy-cred --proxy-type --output-dir --tamper --prefix --suffix --string --not-string --regexp --code --time-sec --union-cols --union-char --dump-format --start --stop --file-read --file-write --file-dest --sql-query --sql-file --os-cmd --os --auth-type --auth-cred --delay --timeout --retries --crawl --param-del --skip --param-exclude --safe-freq --test-filter --test-skip -s -t", targets = "-u --url --proxy --second-url", positionals = Positionals.NONE))
        add("gobuster", Tool("$WEB_VALUED --status-codes -r --resolver --cookies --username --password --useragent --delay --wildcard", targets = "-u --url --proxy --domain -do", positionals = Positionals.NONE))
        add("ffuf", Tool("$WEB_VALUED -request -request-proto -of -od -mode -recursion-depth -maxtime -acc -e -ic -mt -ft -fr", targets = "-u -replay-proxy", positionals = Positionals.NONE))
        add("feroxbuster", Tool("$WEB_VALUED --depth -n --status-codes --filter-status -C -S -W -N --filter-size --rate-limit --scan-limit -L --user-agent --cookies --query -Q --time-limit", targets = "-u --url --proxy --replay-proxy", positionals = Positionals.NONE))
        add("dirb", Tool("-a -c -H -o -p -P -u -U -X -x -z -M -N -E"))
        add("wfuzz", Tool("-w -z -H -d -b -c -t -s -f -o -X -R -M -e --hc --hl --hw --hh --sc --sl --sw --sh --hs --ss --filter --prefilter", targets = "-u -p"))
        add("wpscan", Tool("-o --output -f --format -e --enumerate -U --usernames -P --passwords --api-token -t --max-threads --user-agent --ua --throttle --request-timeout --connect-timeout --cookie-string --cookie-jar --plugins-detection --detection-mode --http-auth --wp-content-dir --headers", targets = "--url --proxy", positionals = Positionals.NONE))
        add("whatweb", Tool("-a --aggression -U --user-agent -H --header -c --cookie -u --user -i --input-file -p --plugins -t --max-threads --log-brief --log-verbose --log-json --log-xml --open-timeout --read-timeout --wait -g --grep", targets = "--proxy", positionals = Positionals.RANGES))
        add("amass", Tool("-o -oA -dir -w -wm -df -config -timeout -max-dns-queries -rf -nf -if -bl -blf -p -scripts", targets = "-d -r", positionals = Positionals.NONE))
        add("sslscan", Tool("--xml --pk --certs --pkpass --sni-name --timeout --sleep --connect-timeout"))
        add("sslyze", Tool("--json_out --targets_in --starttls --sni --cert --key --keyform --pass --mozilla_config", targets = "--https_tunnel"))
        add("testssl.sh testssl", Tool("--file -iL --mode --warnings --logfile -oL --jsonfile -oJ --csvfile -oC --htmlfile -oH --openssl --ip --starttls -t --severity --color --nodns --xmpphost --socket-timeout --openssl-timeout --basicauth --reqheader", targets = "--proxy --mx"))
        add("mysql mysqldump mariadb", Tool("-u --user -P --port -e --execute -D --database -S --socket --defaults-file --defaults-extra-file --default-character-set --protocol --ssl-ca --ssl-cert --ssl-key --result-file -r", targets = "-h --host", glued = "-p", positionals = Positionals.NONE))
        add("psql", Tool("-U --username -d --dbname -c --command -f --file -p --port -v --set -o --output -F -R -P -L -T", targets = "-h --host"))
        add("mongo mongosh", Tool("--port -u --username -p --password --eval --authenticationDatabase --tlsCAFile --tlsCertificateKeyFile", targets = "--host"))
        add("redis-cli", Tool("-p -s -a -n -r -i -d -D --user --pass --cacert --cert --key --eval --rdb --pipe-timeout --tls-ciphers -t", targets = "-h -u", positionals = Positionals.NONE))
        add("smbclient", Tool("-U --user -c --command -W --workgroup -p --port -m --max-protocol -D --directory -T -A --authentication-file -t --timeout -O -b -s -d -n -i", targets = "-L --list -I --ip-address"))
        add("showmount", Tool())
        add("snmpwalk snmpget snmpbulkwalk", Tool("-c -v -O -t -r -l -u -a -A -x -X -n -m -M -C -E -e"))
        add("openssl", Tool(targets = "-connect -host -proxy", positionals = Positionals.NONE))
    }

    /** 대상 인자를 검사할 네트워크 도구. 경로의 마지막 부분(basename)으로 비교한다. */
    val TOOLS: Set<String> get() = tools.keys

    /**
     * 다른 명령을 실행해 주는 명령
     * @property valued 다음 단어를 값으로 받는 옵션
     * @property skipped 실행할 명령 앞에 오는 인자의 수(timeout의 시간, flock의 파일)
     */
    private class Wrapper(valued: String = "", val skipped: Int = 0) {
        val valued = valued.split(' ').toSet()
    }

    private val wrappers = mapOf(
        "sudo" to Wrapper("-u -g -h -p -C -T -r -t -U -D -R --user --group --host --prompt --close-from --command-timeout --role --type --other-user --chdir --chroot"),
        "doas" to Wrapper("-u -C"), "pkexec" to Wrapper("--user"), "env" to Wrapper("-u -C --unset --chdir"),
        "nice" to Wrapper("-n --adjustment"), "ionice" to Wrapper("-c -n --class --classdata"), "stdbuf" to Wrapper("-i -o -e --input --output --error"),
        "timeout" to Wrapper("-s -k --signal --kill-after", skipped = 1), "flock" to Wrapper("-w -E --wait --timeout --conflict-exit-code", skipped = 1),
        "time" to Wrapper("-f -o --format --output"), "nohup" to Wrapper(), "setsid" to Wrapper(), "command" to Wrapper(), "exec" to Wrapper("-a"), "builtin" to Wrapper(),
        "watch" to Wrapper("-n --interval"), "xargs" to Wrapper("-I -n -P -L -d -a -s -E --max-args --max-procs --delimiter --arg-file --replace"),
        "strace" to Wrapper("-e -o -s -p -P -a -E -u"), "ltrace" to Wrapper("-e -o -s -p -a -n -u -l"),
        "proxychains" to Wrapper("-f"), "proxychains4" to Wrapper("-f"), "torsocks" to Wrapper(), "unbuffer" to Wrapper(),
    )

    /** 셸 문법에서 명령 앞에 오는 말과, 뒤에 대입이 오는 말 */
    private val keywords = setOf("do", "then", "else", "if", "elif", "while", "until", "!", "{", "export", "local", "readonly", "declare", "typeset")

    /** 대상처럼 보여도 파일일 가능성이 큰 확장자. 주소(http://…)가 아니면 이런 것은 대상으로 세지 않는다. */
    private val FILE_EXT = setOf(
        "txt", "log", "sh", "py", "rb", "pl", "js", "ts", "json", "xml", "yaml", "yml", "csv", "tsv",
        "conf", "cfg", "ini", "pem", "key", "crt", "cer", "cert", "csr", "der", "pub", "md", "html", "htm", "php",
        "out", "bin", "so", "a", "o", "c", "cpp", "cc", "h", "hpp", "gz", "tgz", "zip", "tar", "db", "sql", "lst",
        "nmap", "gnmap", "pcap", "pcapng", "pdf", "png", "jpg", "jpeg", "gif", "svg", "elf", "exe", "dll", "deb", "rpm", "req", "nse", "rules", "sock",
    )

    private val assignment = Regex("""^([A-Za-z_][A-Za-z0-9_]*)=(.*)$""", RegexOption.DOT_MATCHES_ALL)
    private val scheme = Regex("""^[A-Za-z][A-Za-z0-9+.-]*://""")
    private val hostName = Regex("""^[\p{L}\p{N}_-]+(?:\.[\p{L}\p{N}_-]+)*$""")
    private val socatAddress = Regex("""^(?:tcp|udp|sctp|dccp|openssl|ssl|socks4a?|socks5|proxy)[46]?(?:-connect|-sendto|-datagram)?:(\[[^]]+]|[^:,]+)""", RegexOption.IGNORE_CASE)

    /** 한 명령에서 변수가 가질 수 있다고 보는 값의 수. 넘으면 앞의 것만 본다. */
    private const val MAX_VALUES = 64
    private const val MAX_LENGTH = 8_000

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
        val entries = (allowed + listOfNotNull(serverHost)).mapNotNull(::entry)
        val spans = join(ALWAYS + entries.mapNotNull { it.span })
        val names = entries.mapNotNull { it.name } + "localhost"
        return Reader().targets(ShellWords.commands(command)).filterNot { target ->
            if (target.span != null) spans.any { target.span in it } else names.any { target.name == it || target.name.endsWith(".$it") }
        }.map { it.name }.distinct()
    }

    // ---- 허용 목록 읽기 ----

    /** 허용 목록 한 줄. 주소(범위)면 [span]이, 도메인이면 [name]이 있다. */
    internal class Entry(val text: String, val name: String?, val span: Span?)

    /** http://, 포트, 앞의 *.는 떼고 읽는다. 읽을 수 없으면 null이다. */
    internal fun entry(line: String): Entry? {
        val text = line.trim().lowercase()
        span(text)?.let { return Entry(text, null, it) }
        val host = authority(text.removePrefix("*.")) ?: return null
        val one = span(host)
        return if (one != null) Entry(host, null, one) else Entry(host, host, null)
    }

    // ---- 명령에서 대상 찾기 ----

    /** @property name 화면에 보여 줄 대상 */
    private class Target(val name: String, val span: Span?)

    private class Reader {
        private val out = mutableListOf<Target>()
        private val variables = mutableMapOf<String, List<String>>()

        fun targets(commands: List<List<String>>): List<Target> {
            commands.forEach { read(it, 0) }
            return out
        }

        /** 같은 명령에서 대입한 변수를 값으로 바꾼다. 값이 여럿이면(for) 저마다 하나씩 만든다. */
        private fun filled(word: String): List<String> {
            val name = ShellWords.variable.find(word) ?: return listOf(word)
            val values = variables[name.groupValues[1]] ?: return listOf(word)
            // x=$x$x처럼 되풀이해 끝없이 길어지는 값은 풀지 않는다.
            return values.take(MAX_VALUES).map { word.replace(name.value, it) }.filter { it.length <= MAX_LENGTH }
        }

        private fun again(text: String, depth: Int) = ShellWords.commands(text, depth + 1).forEach { read(it, depth + 1) }

        private fun read(raw: List<String>, depth: Int) {
            if (depth > ShellWords.MAX_DEPTH) return
            if (raw.size > 3 && raw[0] == "for" && raw[2] == "in") {
                variables[raw[1]] = raw.drop(3).flatMap(::filled)
                return
            }
            var i = 0
            while (i < raw.size) {
                val set = assignment.matchEntire(raw[i])
                val name = base(raw[i])
                val wrapper = wrappers[name]
                when {
                    set != null -> {
                        // 띄어쓰기로 나눈 값은 따옴표 없이 쓰면 여러 단어가 된다.
                        variables[set.groupValues[1]] = filled(set.groupValues[2]).flatMap { it.split(' ', '\n') }.filter { it.isNotEmpty() }
                        i++
                    }
                    raw[i] in keywords -> i++
                    wrapper != null -> i = after(raw, i + 1, wrapper)
                    else -> break
                }
            }
            if (i >= raw.size) return
            // flock 파일 -c '명령', bash -c '명령', su -c '명령'
            val command = base(filled(raw[i]).firstOrNull() ?: return)
            if (ShellWords.isShell(command) || command == "su" || raw[i] == "-c") {
                val at = (i until raw.size).firstOrNull { raw[it].startsWith("-") && !raw[it].startsWith("--") && 'c' in raw[it] } ?: return
                raw.drop(at + 1).firstOrNull { !it.startsWith("-") }?.let { again(plain(it), depth) }
                return
            }
            val rest = raw.drop(i + 1).flatMap(::filled)
            if (command == "eval") return again(rest.joinToString(" "), depth)
            val tool = tools[command] ?: return
            val left = arguments(command, tool, rest)
            if (tool.positionals == Positionals.FIRST && left.isNotEmpty()) again(left.joinToString(" "), depth)
        }

        /** 안쪽 셸이 풀 변수를 $이름으로 되돌린다. */
        private fun plain(word: String) = ShellWords.variable.replace(word) { "\${${it.groupValues[1]}}" }

        /** 래퍼의 옵션과 인자를 지나 실제 명령이 있는 자리 */
        private fun after(words: List<String>, from: Int, wrapper: Wrapper): Int {
            var i = from
            var skipped = 0
            while (i < words.size) {
                val word = words[i]
                when {
                    word == "--" -> return i + 1 + (wrapper.skipped - skipped)
                    word.length > 1 && word.startsWith("-") -> {
                        if (skipped > 0 && word == "-c") return i
                        i += if (option(word, wrapper.valued)?.second == null && option(word, wrapper.valued) != null) 2 else 1
                    }
                    skipped < wrapper.skipped -> {
                        skipped++
                        i++
                    }
                    else -> return i
                }
            }
            return i
        }

        /**
         * [word]에서 값을 받는 옵션과, 같은 단어에 붙어 있는 값. 값이 다음 단어에 있으면 값이 null이다.
         * -sVp 80처럼 여러 옵션을 붙여 쓴 것도 읽는다. 값을 받는 옵션이 없으면 null이다.
         */
        private fun option(word: String, valued: Set<String>, glued: Set<String> = emptySet()): Pair<String, String?>? {
            val sign = word.indexOf('=')
            if (sign > 0 && word.substring(0, sign) in valued) return word.substring(0, sign) to word.substring(sign + 1)
            if (word in valued) return word to null
            if (word.startsWith("--")) return null
            for (k in 1 until word.length) {
                val flag = "-${word[k]}"
                if (flag in glued) return null
                if (flag in valued) return flag to word.substring(k + 1).ifEmpty { null }
            }
            return null
        }

        /** @return 첫 대상 뒤에 남은 단어들(ssh 서버 뒤의 명령) */
        private fun arguments(command: String, tool: Tool, words: List<String>): List<String> {
            val valued = tool.valued + tool.targets
            var literal = false
            var i = 0
            while (i < words.size) {
                val word = words[i++]
                if (!literal && word == "--") {
                    literal = true
                    continue
                }
                if (!literal && word.length > 1 && word.startsWith("-")) {
                    // 무작위 주소를 훑는 옵션이다.
                    if (command == "nmap" && word == "-iR") {
                        i++
                        out += Target("nmap -iR", Span.ALL)
                        continue
                    }
                    val (flag, attached) = option(word, valued, tool.glued) ?: continue
                    val value = attached ?: words.getOrNull(i++) ?: continue
                    if (flag in tool.targets) value.split(',').forEach { host(it, known = command == "openssl" || command == "ssh" || command == "sftp" || command == "scp") }
                    continue
                }
                when (tool.positionals) {
                    Positionals.HOSTS -> host(word.trimStart('/').takeIf { command == "smbclient" } ?: word)
                    Positionals.RANGES -> if (!ranges(word)) host(word)
                    Positionals.REMOTE -> if (':' in word.substringBefore('/') || scheme.containsMatchIn(word)) host(word)
                    Positionals.SOCAT -> socatAddress.find(word)?.let { host(it.groupValues[1]) }
                    Positionals.FIRST -> {
                        host(word)
                        return words.drop(i)
                    }
                    Positionals.NONE -> Unit
                }
            }
            return emptyList()
        }

        /** 주소의 범위면 더하고 true. nmap의 10.0.0-3.1,5와 masscan의 10.0.0.1-10.0.0.9도 읽는다. */
        private fun ranges(word: String): Boolean {
            if (scheme.containsMatchIn(word)) return false
            val parts = word.split(',')
            val whole = if (parts.size > 1 && parts.all { part -> part.count { it == '.' } >= 3 }) parts else listOf(word)
            val spans = whole.map { it to (span(it) ?: octets(it)) }
            if (spans.any { it.second == null }) {
                // example.com/24는 그 주소의 둘레까지 훑으므로, 도메인이 허용 목록에 있어도 목록 안이라고 볼 수 없다.
                val bits = word.substringAfter('/', "").toIntOrNull()
                if (bits == null || bits >= 32 || !looksLikeHost(word.substringBefore('/').lowercase())) return false
                out += Target(word.lowercase(), Span.ALL)
                return true
            }
            spans.forEach { (text, span) -> out += Target(text.lowercase(), span) }
            return true
        }

        /** @param known 자리로 보아 대상인 것이 확실해, 점이 없는 이름이나 파일처럼 보이는 이름도 대상으로 볼지 */
        private fun host(word: String, known: Boolean = false) {
            val sure = known || scheme.containsMatchIn(word)
            val name = authority(word) ?: return
            val span = span(name)
            if (span != null) out += Target(name, span)
            else if (sure || looksLikeHost(name)) out += Target(name, null)
        }
    }

    private fun base(token: String): String = token.substringAfterLast('/').lowercase()

    /** 주소나 user@host:port에서 호스트만 소문자로 뽑는다. 이름으로 쓸 수 없는 글자가 있으면 null. */
    private fun authority(raw: String): String? {
        // 경로에 든 @를 아이디의 끝으로 보지 않게 경로부터 뗀다.
        val t = scheme.replaceFirst(raw.trim(), "").takeWhile { it != '/' && it != '?' && it != '#' && it != '\\' }.substringAfterLast('@').lowercase()
        if (t.startsWith("[")) return t.substring(1).substringBefore(']').takeIf { span(it) != null }
        if (span(t) != null) return t
        val host = (if (t.count { it == ':' } == 1) t.substringBefore(':') else t).trim('.')
        // 도메인 이름은 253자를 넘을 수 없다. 기기의 정규식 엔진은 아주 긴 글에서 예외를 던질 수 있어 먼저 거른다.
        return host.takeIf { it.length <= 253 && hostName.matches(it) }
    }

    private fun looksLikeHost(t: String): Boolean {
        if ('.' !in t || t.length > 253 || !hostName.matches(t)) return false
        val tld = t.substringAfterLast('.')
        // 끝이 글자(2자 이상)여야 도메인으로 본다. 1.2.3 같은 버전 번호와 파일 이름을 거른다.
        return tld.length >= 2 && (tld.all { it.isLetter() } || tld.startsWith("xn--")) && tld !in FILE_EXT
    }

    // ---- 주소의 범위 ----

    /** [lo]부터 [hi]까지의 주소. IPv4와 IPv6은 섞이지 않는다. */
    internal class Span(val v6: Boolean, val lo: BigInteger, val hi: BigInteger) {
        operator fun contains(other: Span) = v6 == other.v6 && lo <= other.lo && other.hi <= hi

        companion object {
            val ALL = Span(false, BigInteger.ZERO, BigInteger.ONE.shiftLeft(32) - BigInteger.ONE)
        }
    }

    /** 목록과 상관없이 늘 허용하는 대상(자기 자신) */
    private val ALWAYS = listOf("127.0.0.0/8", "0.0.0.0", "::1", "::").mapNotNull(::span)

    /** 겹치거나 이어진 범위를 합친다. 목록의 여러 줄에 걸친 범위도 안에 든 것으로 본다. */
    private fun join(spans: List<Span>): List<Span> = spans.sortedWith(compareBy({ it.v6 }, { it.lo })).fold(emptyList()) { done, next ->
        val last = done.lastOrNull()
        if (last == null || last.v6 != next.v6 || next.lo > last.hi + BigInteger.ONE) done + next
        else done.dropLast(1) + Span(last.v6, last.lo, maxOf(last.hi, next.hi))
    }

    /** 주소 하나나 CIDR. 아니면 null. */
    internal fun span(text: String): Span? {
        val address = text.substringBefore('/')
        val v6 = ':' in address
        val value = (if (v6) ipv6(address.substringBefore('%')) else ipv4(address)) ?: return null
        val size = if (v6) 128 else 32
        val bits = if ('/' in text) text.substringAfter('/').takeIf { it.isNotEmpty() && it.all(Char::isDigit) }?.toIntOrNull()?.takeIf { it <= size } ?: return null else size
        val lo = value.shiftRight(size - bits).shiftLeft(size - bits)
        return Span(v6, lo, lo + BigInteger.ONE.shiftLeft(size - bits) - BigInteger.ONE)
    }

    /** 옥텟마다 범위나 목록을 적은 것, 또는 주소 둘을 -로 이은 것. 모든 주소를 품는 가장 좁은 범위를 준다. */
    private fun octets(text: String): Span? {
        val ends = text.split('-')
        if (ends.size == 2) {
            val (lo, hi) = ends.map(::ipv4)
            if (lo != null && hi != null) return Span(false, minOf(lo, hi), maxOf(lo, hi))
        }
        val parts = text.split('.')
        if (parts.size != 4) return null
        val sides = parts.map { part ->
            val numbers = part.split(',').flatMap { piece ->
                if (piece == "*" || piece == "-") return@flatMap listOf(0, 255)
                val sides = piece.split('-')
                if (sides.size > 2) return null
                sides.mapIndexed { i, side -> if (side.isEmpty()) (if (i == 0) 0 else 255) else side.toIntOrNull()?.takeIf { it in 0..255 } ?: return null }
            }
            numbers.min() to numbers.max()
        }
        fun value(numbers: List<Int>) = numbers.fold(BigInteger.ZERO) { all, n -> all.shiftLeft(8) + n.toBigInteger() }
        return Span(false, value(sides.map { it.first }), value(sides.map { it.second }))
    }

    private fun ipv4(text: String): BigInteger? {
        val parts = text.split('.')
        if (parts.size != 4 || parts.any { p -> p.isEmpty() || p.length > 3 || !p.all { it in '0'..'9' } || p.toInt() > 255 }) return null
        return parts.fold(BigInteger.ZERO) { all, p -> all.shiftLeft(8) + p.toInt().toBigInteger() }
    }

    private fun ipv6(text: String): BigInteger? {
        val halves = text.split("::")
        if (halves.size > 2) return null
        fun groups(half: String): List<Int>? = if (half.isEmpty()) emptyList() else half.split(':').let { parts ->
            parts.flatMapIndexed { i, part ->
                val tail = if (i == parts.lastIndex && '.' in part) ipv4(part)?.toLong() ?: return null else null
                if (tail != null) listOf((tail shr 16).toInt(), (tail and 0xFFFF).toInt())
                else listOf(part.takeIf { it.length in 1..4 && it.all { c -> c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F' } }?.toInt(16) ?: return null)
            }
        }
        val head = groups(halves[0]) ?: return null
        val tail = if (halves.size == 2) groups(halves[1]) ?: return null else emptyList()
        val gap = 8 - head.size - tail.size
        if (halves.size == 2 && gap < 1 || halves.size == 1 && gap != 0) return null
        return (head + List(gap) { 0 } + tail).fold(BigInteger.ZERO) { all, n -> all.shiftLeft(16) + n.toBigInteger() }
    }
}
