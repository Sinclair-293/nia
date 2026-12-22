package com.nia.studio.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString

private const val KEYWORDS =
    "abstract|and|as|async|await|auto|bool|boolean|break|case|catch|char|class|const|constexpr|continue|def|default|" +
        "del|delete|do|double|elif|else|enum|except|export|extends|extern|false|False|finally|float|fn|for|from|fun|" +
        "function|global|goto|if|implements|import|in|inline|int|interface|is|lambda|let|long|match|mut|namespace|new|" +
        "nil|None|not|null|NULL|object|or|override|package|pass|private|protected|pub|public|raise|register|return|" +
        "short|signed|sizeof|static|struct|super|suspend|switch|template|this|throw|true|True|try|typedef|typeof|" +
        "union|unsigned|use|using|val|var|virtual|void|volatile|when|where|while|with|yield"

// 되돌아가지 않는 수량자(*+)를 써서 수만 자짜리 문자열에서도 스택을 쓰지 않는다.
private const val STRINGS = """"[^"\\\n]*+(?:\\.[^"\\\n]*+)*+"|'[^'\\\n]*+(?:\\.[^'\\\n]*+)*+'"""

/** 0x가 없는 주소. 8자리 이상이고 숫자가 하나는 있어야 deadline 같은 단어와 섞이지 않는다. */
private const val ADDRESS = """\b(?=[a-fA-F]*\d)[0-9a-fA-F]{8,16}\b"""
private const val HEX = """\b0[xX][0-9a-fA-F]+[uUlL]*\b"""
private const val REST =
    """|(?<num>$HEX|$ADDRESS|\b\d+(?:\.\d+)?(?:[eE][+-]?\d+)?[uUlLfF]*\b)|(?<kw>\b(?:$KEYWORDS)\b)|(?<fn>\b[A-Za-z_]\w*(?=\s?\())"""

private const val MNEMONICS =
    "mov(?:abs|zx|sx|sxd|aps|ups|dqa|dqu|sd|ss|z|s|k|n)?[bwlq]?|cmov[a-z]{1,3}|lea[lq]?|push[lqf]?|pop[lqf]?|" +
        "call[q]?|ret[q]?|leave[q]?|enter|j(?:mp|n?[abceglopsz]|n?[abgl]e|p[eo]|[er]?cxz)[q]?|add[bwlq]?|sub[bwlq]?|" +
        "i?mul[bwlq]?|i?div[bwlq]?|inc|dec|neg|not|and[bwlq]?|x?or[bwlq]?|sh[lr]|sa[lr]|ro[lr]|cmp[bwlq]?|test[bwlq]?|" +
        "set[a-z]{1,3}|c[dq]qe?|cltq|cwde|cdqe|xchg|cmpxchg|rep[nz]*e?|movs[bwdq]|stos[bwdq]|scas[bwdq]|lods[bwdq]|" +
        "syscall|sysenter|int3?|hlt|nop[wl]?|endbr(?:32|64)|ud2|cpuid|rdtsc|lock|bnd|notrack|pxor|" +
        "ldp|stp|ldr[bh]?|str[bh]?|adrp?|blr?|br|cbn?z|tbn?z|svc|b\\.[a-z]{2}|" +
        "section|segment|global|extern|bits|default|equ|times|d[bwdq]|res[bwdq]|byte|word|dword|qword|ptr"

private val slashStyle = Regex("""(?<com>//[^\n]*|/\*[\s\S]*?(?:\*/|\z)|<!--[\s\S]*?(?:-->|\z))|(?<str>$STRINGS|`[^`]*`)$REST""")
private val hashStyle = Regex("""(?<com>#[^\n]*)|(?<str>$STRINGS)$REST""")

/** objdump, GDB 출력과 NASM/GAS 소스. 심볼(<main+4>, main:)을 함수로, 명령어를 키워드로 본다. */
private val asmStyle = Regex(
    """(?<com>[;#][^\n]*)|(?<str>$STRINGS)|""" +
        """(?<num>$HEX|$ADDRESS|^[ \t]*[0-9a-fA-F]+(?=:)|\b\d[0-9a-fA-F]*h?\b|\b(?!d[bdq]\b)[0-9a-f]{2}\b(?=[ \t]+[0-9a-f]{2}\b|[ \t]{2,}))|""" +
        """(?<kw>(?<![<\w.%])(?:$MNEMONICS)\b(?![:>@+]))|""" +
        """(?<fn>(?<=<)[A-Za-z_.][\w.$@]*|^[ \t]*[A-Za-z_.][\w.$]*(?=:))""",
    RegexOption.MULTILINE,
)

/** 언어를 알 수 없는 블록과 터미널 출력에서는 주소만 강조한다. */
private val plainStyle = Regex("""(?<com>(?!))|(?<str>(?!))|(?<num>$HEX|$ADDRESS)|(?<kw>(?!))|(?<fn>(?<=<)[A-Za-z_]\w*(?=(?:@plt)?(?:\+\w+)?>))""")

private val hashLanguages = setOf("python", "py", "python3", "bash", "sh", "shell", "zsh", "ruby", "rb", "yaml", "yml", "toml", "makefile")
private val asmLanguages = setOf("asm", "nasm", "gas", "assembly", "x86asm", "armasm", "s", "gdb", "objdump", "disassembly")

/** 이보다 긴 코드는 화면이 멈추지 않도록 강조하지 않는다. */
private const val MAX_HIGHLIGHT = 100_000

/** 정규식 기반의 가벼운 강조. 언어별 문법을 완전히 해석하지는 않는다. */
fun highlight(code: String, language: String): AnnotatedString {
    if (code.length > MAX_HIGHLIGHT) return AnnotatedString(code)
    return try {
        colorize(code, language)
    } catch (_: StackOverflowError) {
        AnnotatedString(code) // 정규식 엔진이 감당하지 못하는 코드도 색 없이 보여준다.
    }
}

/** 강조한 코드를 줄 단위로 나눈다. 구간이 겹치지 않고 순서대로 있으므로 한 번만 훑는다. */
fun highlightLines(code: String, language: String): List<AnnotatedString> {
    val spans = highlight(code, language).spanStyles
    var start = 0
    var first = 0
    return code.split("\n").map { line ->
        val end = start + line.length
        while (first < spans.size && spans[first].end <= start) first++
        buildAnnotatedString {
            append(line)
            var i = first
            while (i < spans.size && spans[i].start < end) {
                val span = spans[i++]
                addStyle(span.item, maxOf(span.start, start) - start, minOf(span.end, end) - start)
            }
        }.also { start = end + 1 }
    }
}

private fun colorize(code: String, language: String): AnnotatedString {
    val regex = when (language) {
        in hashLanguages -> hashStyle
        in asmLanguages -> asmStyle
        "", "text", "txt", "plaintext", "markdown", "md", "console", "output" -> plainStyle
        else -> slashStyle
    }
    return buildAnnotatedString {
        append(code)
        for (match in regex.findAll(code)) {
            val color: Color = when {
                match.groups[1] != null -> Palette.Comment
                match.groups[2] != null -> Palette.StringLiteral
                match.groups[3] != null -> Palette.Number
                match.groups[4] != null -> Palette.Keyword
                else -> Palette.Function
            }
            addStyle(SpanStyle(color = color), match.range.first, match.range.last + 1)
        }
    }
}
