package com.nodus.app.logic

/**
 * 셸 명령을 단순 명령들의 단어로 나눈다. 따옴표, 줄 잇기, 주석, 리다이렉션, 히어독, 명령 치환을 알아본다.
 * 실행하지 않고 글만 보므로 변수의 값이나 치환한 결과는 알 수 없다. 같은 명령에서 대입한 변수만 [variable]로 표시해 남긴다.
 */
internal object ShellWords {
    /** 너무 깊게 감싼 명령은 더 들어가지 않는다. */
    const val MAX_DEPTH = 8

    /** 변수가 있던 자리. 셸에서 쓸 수 없는 제어 문자로 감싸 보통 글과 섞이지 않게 한다. */
    private const val OPEN = '\u0001'
    private const val CLOSE = '\u0002'
    val variable = Regex("$OPEN([A-Za-z_][A-Za-z0-9_]*)$CLOSE")

    /** bash가 스스로 여는 연결: > /dev/tcp/주소/포트 */
    private val device = Regex("^/dev/(?:tcp|udp)/([^/]+)/")

    private val shells = setOf("bash", "sh", "zsh", "dash", "ksh", "ash")
    fun isShell(word: String) = word.substringAfterLast('/') in shells

    /** 나온 순서대로의 단순 명령들. 치환 안의 명령은 그것을 쓰는 명령보다 앞에 온다. */
    fun commands(text: String, depth: Int = 0): List<List<String>> = if (depth > MAX_DEPTH) emptyList() else Reader(text, depth).read()

    private class Heredoc(val end: String, val tabs: Boolean)

    private class Reader(private val s: String, private val depth: Int) {
        private val out = mutableListOf<List<String>>()
        private var words = mutableListOf<String>()
        private val word = StringBuilder()
        private var open = false // 빈 따옴표도 단어다.
        private var redirect = false
        private var heredoc: Boolean? = null // 다음 단어가 히어독의 끝 표시면, 앞의 탭을 떼는지
        private val waiting = mutableListOf<Heredoc>()
        private var i = 0

        fun read(): List<List<String>> {
            while (i < s.length) step(s[i])
            endCommand()
            return out
        }

        private fun step(c: Char) {
            val next = s.getOrNull(i + 1)
            when {
                c == '\\' -> {
                    if (next != null && next != '\n') put(next)
                    i += 2
                }
                c == '\'' -> {
                    val end = s.indexOf('\'', i + 1).let { if (it < 0) s.length else it }
                    open = true
                    word.append(s, i + 1, end)
                    i = end + 1
                }
                c == '"' -> quoted()
                c == '$' || c == '`' -> expand()
                (c == '<' || c == '>') && next == '(' -> {
                    i++
                    nested()
                    put('-')
                }
                c == '\n' -> {
                    endCommand()
                    i++
                    bodies()
                }
                c == '&' && next == '>' -> {
                    endWord()
                    i++
                }
                c == '<' || c == '>' -> operator()
                c == ';' || c == '|' || c == '&' || c == '(' || c == ')' -> {
                    endCommand()
                    i++
                }
                c.isWhitespace() -> {
                    endWord()
                    i++
                }
                c == '#' && !open -> i = s.indexOf('\n', i).let { if (it < 0) s.length else it }
                else -> {
                    put(c)
                    i++
                }
            }
        }

        private fun put(c: Char) {
            open = true
            word.append(c)
        }

        private fun quoted() {
            open = true
            i++
            while (i < s.length && s[i] != '"') when (val c = s[i]) {
                '\\' -> {
                    val next = s.getOrNull(i + 1)
                    if (next != null && next != '\n') {
                        if (next !in "$`\"\\") word.append(c)
                        word.append(next)
                    }
                    i += 2
                }
                '$', '`' -> expand()
                else -> {
                    word.append(c)
                    i++
                }
            }
            i++
        }

        /** 변수는 이름을 남기고, 명령 치환은 그 안의 명령을 따로 읽는다. 셈($((…)))은 건너뛴다. */
        private fun expand() {
            open = true
            if (s[i] == '`') {
                val end = s.indexOf('`', i + 1).let { if (it < 0) s.length else it }
                out += commands(s.substring(i + 1, end), depth + 1)
                i = end + 1
                word.append('$')
                return
            }
            val next = s.getOrNull(i + 1)
            when {
                next == '(' -> {
                    i++
                    if (s.getOrNull(i + 1) == '(') i = closing(i) + 1 else nested()
                    word.append('$')
                }
                next == '\'' || next == '"' -> i++ // $'…'의 이스케이프는 풀지 않는다.
                next == '{' -> {
                    val end = s.indexOf('}', i).let { if (it < 0) s.length else it }
                    name(s.substring(i + 2, end).takeWhile { it.isLetterOrDigit() || it == '_' })
                    i = end + 1
                }
                next != null && (next.isLetter() || next == '_') -> {
                    val end = (i + 1 until s.length).firstOrNull { !s[it].isLetterOrDigit() && s[it] != '_' } ?: s.length
                    name(s.substring(i + 1, end))
                    i = end
                }
                else -> {
                    word.append('$')
                    i++
                }
            }
        }

        private fun name(name: String) {
            if (name.isEmpty()) word.append('$') else word.append(OPEN).append(name).append(CLOSE)
        }

        /** 괄호가 열린 자리에서 그 안의 명령을 읽고 닫힌 다음으로 간다. */
        private fun nested() {
            val end = closing(i)
            out += commands(s.substring(i + 1, end), depth + 1)
            i = end + 1
        }

        /** [from]의 괄호와 짝이 되는 자리. 따옴표 안의 괄호는 세지 않는다. */
        private fun closing(from: Int): Int {
            var level = 0
            var at = from
            while (at < s.length) {
                when (s[at]) {
                    '\\' -> at++
                    '\'' -> at = s.indexOf('\'', at + 1).let { if (it < 0) s.length else it }
                    '(' -> level++
                    ')' -> if (--level == 0) return at
                }
                at++
            }
            return s.length
        }

        private fun operator() {
            // 2>처럼 바로 앞에 붙은 숫자는 인자가 아니다.
            if (open && word.all(Char::isDigit)) {
                word.clear()
                open = false
            }
            endWord()
            val start = i
            while (i < s.length && i - start < 3 && (s[i] == '<' || s[i] == '>' || i > start && (s[i] == '&' || s[i] == '|'))) i++
            if (s.substring(start, i) == "<<") {
                val tabs = s.getOrNull(i) == '-'
                if (tabs) i++
                heredoc = tabs
            } else redirect = true
        }

        private fun endWord() {
            if (!open) return
            val text = word.toString()
            word.clear()
            open = false
            val tabs = heredoc
            when {
                tabs != null -> {
                    waiting += Heredoc(text, tabs)
                    heredoc = null
                }
                redirect -> {
                    redirect = false
                    device.find(text)?.let { out += listOf("nc", it.groupValues[1]) }
                }
                else -> words += text
            }
        }

        private fun endCommand() {
            endWord()
            redirect = false
            heredoc = null
            if (words.isNotEmpty()) out += words
            words = mutableListOf()
        }

        /** 히어독의 본문은 명령이 아니다. 셸에 넘기는 것이면 명령으로 읽는다. */
        private fun bodies() {
            for (doc in waiting) {
                val body = StringBuilder()
                while (i < s.length) {
                    val end = s.indexOf('\n', i).let { if (it < 0) s.length else it }
                    val line = s.substring(i, end).let { if (doc.tabs) it.trimStart('\t') else it }
                    i = minOf(end + 1, s.length)
                    if (line == doc.end) break
                    body.append(line).append('\n')
                }
                if (out.lastOrNull()?.any(::isShell) == true) out += commands(body.toString(), depth + 1)
            }
            waiting.clear()
        }
    }
}
