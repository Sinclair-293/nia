package com.nodus.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString

/** 흐름을 바꾸거나 모듈을 가져오는 예약어 */
private const val CONTROL =
    "await|break|case|catch|continue|default|do|elif|else|except|export|finally|for|from|goto|if|import|match|package|" +
        "raise|return|switch|throw|try|using|when|while|with|yield"

private const val TYPES =
    "auto|bool|boolean|byte|char|double|float|int|long|short|signed|unsigned|void|" +
        "s?size_t|u?int(?:8|16|32|64|ptr)_t|FILE|str|bytes"

private const val KEYWORDS =
    "abstract|and|as|async|class|const|constexpr|def|del|delete|enum|extends|extern|fn|fun|function|global|" +
        "implements|in|inline|interface|is|lambda|let|mut|namespace|new|not|object|or|override|pass|private|" +
        "protected|pub|public|register|sizeof|static|struct|super|suspend|template|typedef|typeof|union|use|val|" +
        "var|virtual|volatile|where"

private const val LITERALS = "false|False|nil|None|null|NULL|nullptr|true|True|undefined"

// 되돌아가지 않는 수량자(*+)를 써서 수만 자짜리 문자열에서도 스택을 쓰지 않는다.
private const val STRINGS = """"[^"\\\n]*+(?:\\.[^"\\\n]*+)*+"|'[^'\\\n]*+(?:\\.[^'\\\n]*+)*+'"""

/** 파이썬의 여러 줄 문자열. 닫히지 않았으면 끝까지 문자열로 본다. */
private const val DOCSTRINGS = "\"\"\"[\\s\\S]*?(?:\"\"\"|\\z)|'''[\\s\\S]*?(?:'''|\\z)"

/** 0x가 없는 주소. 8자리 이상이고 숫자가 하나는 있어야 deadline 같은 단어와 섞이지 않는다. */
private const val ADDRESS = """\b(?=[a-fA-F]*\d)[0-9a-fA-F]{8,16}\b"""
private const val HEX = """\b0[xX][0-9a-fA-F]+[uUlL]*\b"""
private const val NUMBERS = """$HEX|$ADDRESS|\b\d+(?:\.\d+)?(?:[eE][+-]?\d+)?[uUlLfF]*\b"""

/** 앞에 있는 규칙이 먼저 적용된다. pattern에는 번호가 붙는 그룹을 쓰지 않는다. */
private class Rules(vararg val list: Pair<String, Color>) {
    val regex = Regex(list.joinToString("|") { "(${it.first})" }, RegexOption.MULTILINE)
}

private val words = arrayOf(
    NUMBERS to Palette.Number,
    """\b(?:$CONTROL)\b""" to Palette.Control,
    """\b(?:$TYPES)\b""" to Palette.Type,
    """\b(?:$KEYWORDS)\b""" to Palette.Keyword,
    """\b(?:$LITERALS)\b""" to Palette.Literal,
    """\b[A-Za-z_]\w*(?=\s?\()""" to Palette.Function,
    """\b[A-Z]\w*[a-z]\w*\b""" to Palette.Type,
    """\b[A-Za-z_]\w*\b""" to Palette.Variable,
)

private const val MNEMONICS =
    "mov(?:abs|zx|sx|sxd|aps|ups|dqa|dqu|sd|ss|z|s|k|n)?[bwlq]?|cmov[a-z]{1,3}|lea[lq]?|push[lqf]?|pop[lqf]?|" +
        "call[q]?|ret[q]?|leave[q]?|enter|j(?:mp|n?[abceglopsz]|n?[abgl]e|p[eo]|[er]?cxz)[q]?|add[bwlq]?|sub[bwlq]?|" +
        "i?mul[bwlq]?|i?div[bwlq]?|inc|dec|neg|not|and[bwlq]?|x?or[bwlq]?|sh[lr]|sa[lr]|ro[lr]|cmp[bwlq]?|test[bwlq]?|" +
        "set[a-z]{1,3}|c[dq]qe?|cltq|cwde|cdqe|xchg|cmpxchg|rep[nz]*e?|movs[bwdq]|stos[bwdq]|scas[bwdq]|lods[bwdq]|" +
        "syscall|sysenter|int3?|hlt|nop[wl]?|endbr(?:32|64)|ud2|cpuid|rdtsc|lock|bnd|notrack|pxor|" +
        "ldp|stp|ldr[bh]?|str[bh]?|adrp?|blr?|br|cbn?z|tbn?z|svc|b\\.[a-z]{2}|" +
        "section|segment|global|extern|bits|default|equ|times|d[bwdq]|res[bwdq]|byte|word|dword|qword|ptr"

private const val BLOCK_COMMENT = """/\*[\s\S]*?(?:\*/|\z)|<!--[\s\S]*?(?:-->|\z)"""

private val slashStyle = Rules(
    """//[^\n]*|$BLOCK_COMMENT""" to Palette.Comment,
    "$STRINGS|`[^`]*`" to Palette.Literal,
    """^[ \t]*#[ \t]*[a-z]+\b""" to Palette.Control, // C 전처리기
    *words,
)
private val hashStyle = Rules("""#[^\n]*""" to Palette.Comment, "$DOCSTRINGS|$STRINGS" to Palette.Literal, *words)

/** HTML과 XML. 안에 든 스크립트와 스타일은 일반 코드처럼 본다. */
private val markupStyle = Rules(
    BLOCK_COMMENT to Palette.Comment,
    "$STRINGS|`[^`]*`" to Palette.Literal,
    """(?:(?<=<)|(?<=</))[A-Za-z][\w:-]*""" to Palette.Type,
    """\b[A-Za-z][\w:-]*(?==["'])""" to Palette.Attribute,
    *words,
)

/** objdump, GDB 출력과 NASM/GAS 소스. 심볼(<main+4>, main:)을 함수로, 명령어를 키워드로 본다. */
private val asmStyle = Rules(
    """[;#][^\n]*""" to Palette.Comment,
    STRINGS to Palette.Literal,
    """$HEX|$ADDRESS|^[ \t]*[0-9a-fA-F]+(?=:)|\b\d[0-9a-fA-F]*h?\b|\b(?!d[bdq]\b)[0-9a-f]{2}\b(?=[ \t]+[0-9a-f]{2}\b|[ \t]{2,})""" to
        Palette.Number,
    """(?<![<\w.%])(?:$MNEMONICS)\b(?![:>@+])""" to Palette.Keyword,
    """(?<=<)[A-Za-z_.][\w.$@]*|^[ \t]*[A-Za-z_.][\w.$]*(?=:)""" to Palette.Function,
    """\b[A-Za-z_]\w*\b""" to Palette.Variable,
)

/** 언어를 알 수 없는 블록과 터미널 출력에서는 주소와 심볼만 강조한다. */
private val plainStyle = Rules(
    "$HEX|$ADDRESS" to Palette.Number,
    """(?<=<)[A-Za-z_]\w*(?=(?:@plt)?(?:\+\w+)?>)""" to Palette.Function,
)

private val hashLanguages = setOf("python", "py", "python3", "bash", "sh", "shell", "zsh", "ruby", "rb", "yaml", "yml", "toml", "makefile")
private val markupLanguages = setOf("html", "htm", "xml", "svg", "vue")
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
    val rules = when (language) {
        in hashLanguages -> hashStyle
        in asmLanguages -> asmStyle
        in markupLanguages -> markupStyle
        "", "text", "txt", "plaintext", "markdown", "md", "console", "output" -> plainStyle
        else -> slashStyle
    }
    return buildAnnotatedString {
        append(code)
        for (match in rules.regex.findAll(code)) {
            val rule = rules.list.indices.first { match.groups[it + 1] != null }
            addStyle(SpanStyle(color = rules.list[rule].second), match.range.first, match.range.last + 1)
        }
    }
}
