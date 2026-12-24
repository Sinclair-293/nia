package com.nodus.app.logic

import com.nodus.app.tr

/**
 * 명령에서 흔히 위험한 부분을 찾아 이유를 알려 주는 보조 경고. 셸은 같은 일을 수없이 다른 모양으로 쓸 수 있어
 * 모두 찾을 수 없다. 비어 있어도 안전하다는 뜻이 아니며, 화면에서도 그렇게 말하지 않는다.
 */
object Danger {
    private class Rule(val found: (String) -> Boolean, private val ko: String, private val en: String) {
        constructor(pattern: Regex, ko: String, en: String) : this(pattern::containsMatchIn, ko, en)

        val reason: String get() = tr(ko, en)
    }

    private const val SHELL = """(?<![\w.-])(?:(?:ba|z|da|k|c|tc|fi|a)?sh|python[\d.]*|perl|ruby|node|php)\b"""

    private val download = Regex("""(?<![\w.-])(?:curl|wget)(?![\w-])""")
    private val pipeToShell = Regex("""\|[ \t\n]*(?:(?:[\w./]*/)?(?:sudo|exec|nohup|xargs|env)(?:[ \t]+[^ \t\n|;]+){0,4}?[ \t]+)?(?:[\w./]*/)?$SHELL""")
    private val runner = Regex("""$SHELL|(?<![\w.-])(?:eval|source|\.)[ \t]""")
    private val nestedDownload = Regex("""(?:<\(|\$\(|`)[ \t]*(?:curl|wget)(?![\w-])""")
    private val nestedRunner = Regex("""(?:$SHELL|(?<![\w.-])(?:eval|source|\.)[ \t])[^;|\n]*?(?:<\(|\$\(|`)""")
    private val decode = Regex("""(?<![\w.-])(?:base(?:64|32)[ \t]+(?:-[\w=-]+[ \t]+){0,3}?(?:-\w*[dD]|--decode)|xxd[ \t]+-\w*r)""")

    /** curl … | sh 또는 sh -c "$(curl …)". 정규식 하나로 찾으면 일부러 길게 쓴 명령에서 화면이 멈추므로 나눠서 찾는다. */
    private fun runsDownload(command: String): Boolean =
        command.split(';').any { part -> download.find(part)?.let { pipeToShell.find(part, it.range.last) } != null } ||
            command.split(';', '|').any { part -> runner.find(part)?.let { nestedDownload.find(part, it.range.last) } != null }

    /** echo … | base64 -d | sh, eval "$(echo … | base64 -d)" */
    private fun runsDecoded(command: String): Boolean = command.split(';').any { part ->
        val at = decode.find(part)?.range ?: return@any false
        pipeToShell.find(part, at.last) != null || nestedRunner.find(part)?.let { it.range.first < at.first } == true
    }

    private val rules = listOf(
        Rule(
            Regex("""(?<![\w.-])find[ \t][^;|\n]*[ \t]-delete(?![\w-])|(?<![\w.-])rm[ \t](?:[^;&|\n]*[ \t])?(?:-[A-Za-z]*[rR][A-Za-z]*|--recursive)(?![\w-])"""),
            "rm -r·find -delete: 폴더를 통째로 지웁니다. 휴지통이 없어 되살릴 수 없습니다.",
            "rm -r / find -delete: deletes whole folders. There is no trash, so they cannot be restored.",
        ),
        Rule(
            Regex("""(?<![\w.-])(?:sudo|doas|pkexec)(?![\w.-])"""),
            "sudo: 관리자(root) 권한으로 실행해 서버 전체를 바꿀 수 있습니다.",
            "sudo: runs as administrator (root) and can change the whole server.",
        ),
        Rule(
            ::runsDownload,
            "curl·wget을 셸로 전달: 인터넷에서 받은 내용을 확인하지 않고 바로 실행합니다.",
            "curl/wget into a shell: runs whatever is downloaded from the internet without checking it.",
        ),
        Rule(
            ::runsDecoded,
            "감춘 명령 실행(base64 -d 등): 암호처럼 바꿔 적은 글을 풀어 바로 실행합니다. 무엇이 실행되는지 화면에서 확인할 수 없습니다.",
            "Hidden command (base64 -d and similar): decodes scrambled text and runs it at once. You cannot see on this screen what will run.",
        ),
        Rule(
            Regex("""authorized_keys|(?<![\w.-])ssh-copy-id(?![\w-])"""),
            "authorized_keys: 서버에 접속할 수 있는 사람을 바꾸는 파일입니다. 다른 사람이 들어오거나 내가 못 들어갈 수 있습니다.",
            "authorized_keys: controls who can log in to the server. It could let someone else in or lock you out.",
        ),
        Rule(
            Regex("""(?<![\w.-])dd[ \t]+(?:[^;|&\n]*[ \t])?(?:if|of)=|(?<![\w-])mkfs(?:\.\w+)?(?![\w-])|(?<![\w.-])(?:fdisk|parted|wipefs|shred)(?![\w.-])|>[ \t]*/dev/(?:sd|hd|vd|xvd|nvme|mmcblk|disk|mapper)"""),
            "디스크 쓰기(dd, mkfs 등): 대상을 잘못 고르면 디스크의 내용이 모두 사라집니다.",
            "Disk write (dd, mkfs, and similar): choosing the wrong target erases the whole disk.",
        ),
        Rule(
            Regex("""[\u0370-\u052F\u0590-\u08FF\uFF01-\uFF5E]"""),
            "영문과 모양이 비슷하거나 순서가 뒤바뀌어 보이는 다른 나라 문자가 있습니다. 보이는 것과 다른 명령일 수 있습니다.",
            "Contains foreign letters that look like Latin ones or are displayed in a different order. The command may not be what it looks like.",
        ),
    )

    private val joined = Regex("""\\\n""")
    private val quoting = Regex("""["'\\]""")

    /** 줄을 이어 쓰거나 따옴표를 끼워 넣어(r''m) 모양만 바꾼 것도 찾는다. */
    fun reasons(command: String): List<String> {
        if (Ssh.problem(command) != null) return emptyList() // 어차피 실행할 수 없고, 아주 긴 글은 검사에 오래 걸린다.
        val line = joined.replace(command, " ")
        val forms = listOf(line, quoting.replace(joined.replace(command, ""), ""))
        return rules.filter { rule -> forms.any(rule.found) }.map { it.reason }
    }
}
