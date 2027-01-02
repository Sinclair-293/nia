package com.nodus.app.logic

import com.nodus.app.tr

/** 글에서 찾은 비밀 값의 종류. 값 자체는 담지 않는다. */
enum class SecretKind(private val ko: String, private val en: String, internal val mark: String) {
    PRIVATE_KEY("개인키", "Private key", "[REDACTED PRIVATE KEY]"),
    OPENROUTER("OpenRouter 키 (sk-or-)", "OpenRouter key (sk-or-)", "[REDACTED OPENROUTER KEY]"),
    ANTHROPIC("Anthropic 키 (sk-ant-)", "Anthropic key (sk-ant-)", "[REDACTED ANTHROPIC KEY]"),
    OPENAI("OpenAI 형식의 키 (sk-, sk-proj-)", "OpenAI-style key (sk-, sk-proj-)", "[REDACTED OPENAI KEY]"),
    GITHUB("GitHub 토큰 (ghp_, github_pat_)", "GitHub token (ghp_, github_pat_)", "[REDACTED GITHUB TOKEN]"),
    AWS("AWS 액세스 키 (AKIA)", "AWS access key (AKIA)", "[REDACTED AWS KEY]"),
    ASSIGNMENT("password= 같은 대입문", "Assignment such as password=", "[REDACTED]");

    val label: String get() = tr(ko, en)
}

/** 보내기 전에 기기 안에서 하는 비밀 검사. 형식이 정해진 값만 찾으므로 모든 비밀을 찾지는 못한다. */
object Secrets {
    /** 끝나는 줄이 잘려 나갔으면 글의 끝까지를 키로 본다. */
    private val keyBlock = Regex("""-----BEGIN [A-Z0-9 ]{0,40}PRIVATE KEY(?: BLOCK)?-----(?:[\s\S]*?-----END [A-Z0-9 ]{0,40}PRIVATE KEY(?: BLOCK)?-----|[\s\S]*)""")
    private val keyEnd = Regex("""-----END [A-Z0-9 ]{0,40}PRIVATE KEY(?: BLOCK)?-----""")

    /** 기기의 정규식 엔진(ICU)은 {8,}처럼 세면서 되풀이하다가 35만 자쯤에서 스택이 넘쳐 예외를 던진다. 그래서 {8}과 *로 나눈다. */
    private val tokens = listOf(
        SecretKind.OPENROUTER to Regex("""(?<![A-Za-z0-9])sk-or-[A-Za-z0-9_-]{8}[A-Za-z0-9_-]*"""),
        SecretKind.ANTHROPIC to Regex("""(?<![A-Za-z0-9])sk-ant-[A-Za-z0-9_-]{8}[A-Za-z0-9_-]*"""),
        // DeepSeek처럼 같은 형식을 쓰는 곳의 키도 찾는다. sk-로 시작하는 CSS 이름을 빼려고 20자 이상이고 숫자가 있는 것만 본다.
        SecretKind.OPENAI to Regex("""(?<![A-Za-z0-9])sk-(?:(?:proj|svcacct|admin|None)-(?=[A-Za-z_-]{0,100}[0-9])[A-Za-z0-9_-]{20}[A-Za-z0-9_-]*|(?=[A-Za-z]{0,100}[0-9])[A-Za-z0-9]{20}[A-Za-z0-9]*)"""),
        SecretKind.GITHUB to Regex("""(?<![A-Za-z0-9])(?:gh[pousr]_[A-Za-z0-9]{10}[A-Za-z0-9]*|github_pat_[A-Za-z0-9_]{10}[A-Za-z0-9_]*)"""),
        SecretKind.AWS to Regex("""(?<![A-Za-z0-9])AKIA[A-Z0-9]{12}[A-Z0-9]*"""),
    )

    /**
     * 값이 1번이나 2번 그룹에 들어간다. 1번은 따옴표로 감싼 값이다.
     * 비교(==)는 대입이 아니고, token_count처럼 비밀이 아닌 이름은 뺀다.
     */
    private val assignment = Regex(
        """(?:password|passwd|passphrase|pwd|secret|api[_-]?key|access[_-]?key|private[_-]?key|token)(?!s|[_-]?(?:count|len|length|size|limit|type|name|field|file|path|url)\b)[A-Za-z0-9_-]{0,40}""" +
            """["']?\]?[ \t]{0,8}(?::=|=>|=(?!=)|:(?!:))[ \t]{0,8}(?:["'`]([^"'`\r\n]{1,400})["'`]|([^\s"'`&;,|<>(){}\[\]]{3,400}+)(?![(\[]))""",
        RegexOption.IGNORE_CASE,
    )

    /** 값이 아니라 값이 들어올 자리이거나 이미 가린 것 */
    private val placeholder = Regex("""(?:[$%].*|\[REDACTED.*|\{+.*|<.*|[*.xX•-]+|null|nil|none|true|false|undefined|\s*)""", RegexOption.IGNORE_CASE)

    /** 코드의 변수나 형 이름. 띄어 쓴 대입문(password = input)에서만 값이 아닌 것으로 본다. */
    private val name = Regex("""[A-Za-z_][A-Za-z_.]*[!?]?""")

    private class Hit(val range: IntRange, val kind: SecretKind)

    fun find(text: String): Set<SecretKind> = hits(text).mapTo(linkedSetOf()) { it.kind }

    /** 찾은 값을 모두 지운 글. 다시 검사해도 나오지 않을 때까지 되풀이한다. */
    fun mask(text: String): String {
        var result = text
        repeat(MAX_PASSES) {
            val found = hits(result)
            if (found.isEmpty()) return result
            val source = result
            result = buildString {
                var from = 0
                for (hit in found.sortedBy { it.range.first }) {
                    if (hit.range.last < from) continue
                    append(source, from, maxOf(from, hit.range.first))
                    append(hit.kind.mark)
                    from = hit.range.last + 1
                }
                append(source, from, source.length)
            }
        }
        return if (hits(result).isEmpty()) result else SecretKind.ASSIGNMENT.mark
    }

    /**
     * 앞을 잘라 낸 글. 자른 자리에 걸린 비밀은 앞부분이 없어 알아볼 수 없으므로, 잘린 줄은 버린다.
     * 줄이 너무 길면 띄어쓴 곳까지, 그것도 없으면 키에 쓰지 않는 문자까지만 버린다.
     */
    fun afterCut(text: String): String {
        val start = text.take(MAX_CUT)
        val end = start.indexOf('\n').takeIf { it >= 0 }
            ?: start.indexOfFirst(Char::isWhitespace).takeIf { it >= 0 }
            ?: start.indexOfFirst { !it.isLetterOrDigit() && it !in "_-+/=." }
        return text.substring(end + 1)
    }

    /** 뒤를 잘라 낸 글. [afterCut]과 같은 이유로, 뒷부분이 잘려 나간 줄은 버린다. */
    fun beforeCut(text: String): String {
        val skipped = (text.length - MAX_CUT).coerceAtLeast(0)
        val end = text.substring(skipped)
        val cut = end.lastIndexOf('\n').takeIf { it >= 0 }
            ?: end.indexOfLast(Char::isWhitespace).takeIf { it >= 0 }
            ?: end.indexOfLast { !it.isLetterOrDigit() && it !in "_-+/=." }
        return if (cut < 0) text else text.substring(0, skipped + cut + 1)
    }

    private fun hits(text: String): List<Hit> = buildList {
        keyBlock.findAll(text).forEach { add(Hit(it.range, SecretKind.PRIVATE_KEY)) }
        // 긴 출력은 가운데를 잘라 내므로 시작하는 줄 없이 키의 뒷부분만 남을 수 있다.
        keyEnd.findAll(text).forEach { end ->
            if (none { end.range.first in it.range }) add(Hit(tailStart(text, end.range.first)..end.range.last, SecretKind.PRIVATE_KEY))
        }
        for ((kind, regex) in tokens) regex.findAll(text).forEach { add(Hit(it.range, kind)) }
        assignment.findAll(text).forEach { match ->
            val quoted = match.groups[1]
            val value = quoted ?: match.groups[2] ?: return@forEach
            val code = quoted == null && text[value.range.first - 1].isWhitespace() && name.matches(value.value)
            // 셸의 PWD=/home/user는 비밀번호가 아니라 현재 폴더다.
            val folder = value.value.startsWith("/") && match.value.startsWith("pwd", ignoreCase = true)
            if (!code && !folder && !placeholder.matches(value.value)) add(Hit(value.range, SecretKind.ASSIGNMENT))
        }
    }

    /** 끝나는 줄 바로 위로 이어지는 Base64 줄의 처음 */
    private fun tailStart(text: String, end: Int): Int {
        var start = text.lastIndexOf('\n', end) + 1
        var lines = 0
        while (start > 0) {
            val above = text.lastIndexOf('\n', start - 2) + 1
            val line = text.substring(above, start)
            if (!isKeyLine(line, if (lines == 0) 1 else 16)) break
            start = above
            lines++
        }
        return start
    }

    /** 기기의 정규식 엔진은 긴 줄에서 한 글자씩 되풀이하는 식을 만나면 멈출 수 있어 직접 센다. */
    private fun isKeyLine(line: String, min: Int): Boolean {
        val body = line.trim { it.isWhitespace() || it in ">|\"',\\" }
        return body.length >= min && body.all { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it in "+/=" }
    }

    private const val MAX_PASSES = 5
    private const val MAX_CUT = 1024
}
