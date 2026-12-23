package com.nodus.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import com.nodus.app.logic.canonicalLanguage
import java.util.concurrent.ConcurrentHashMap

/** 색을 나누는 예약어. control은 흐름을 바꾸거나 모듈을 가져오는 말이다. */
private class Words(val control: String, val types: String, val keywords: String) {
    fun plus(control: String = "", types: String = "", keywords: String = "") =
        Words(this.control.and(control), this.types.and(types), this.keywords.and(keywords))

    private fun String.and(more: String) = if (more.isEmpty()) this else "$this|$more"
}

/** 언어를 모르거나 따로 정하지 않은 언어에서 쓰는 예약어 */
private val common = Words(
    "await|break|case|catch|continue|default|do|elif|else|except|export|finally|for|from|goto|if|import|match|package|" +
        "raise|return|switch|throw|try|using|when|while|with|yield",
    "auto|bool|boolean|byte|char|double|float|int|long|short|signed|unsigned|void|" +
        "s?size_t|u?int(?:8|16|32|64|ptr)_t|FILE|str|bytes",
    "abstract|and|as|async|class|const|constexpr|def|del|delete|enum|extends|extern|fn|fun|function|global|" +
        "implements|in|inline|interface|is|lambda|let|mut|namespace|new|not|object|or|override|pass|private|" +
        "protected|pub|public|register|sizeof|static|struct|super|suspend|template|typedef|typeof|union|use|val|" +
        "var|virtual|volatile|where",
)

private val cWords = Words(
    "break|case|continue|default|do|else|for|goto|if|return|switch|while|try|catch|throw|co_(?:await|return|yield)|using|import|export|module",
    "auto|_?[Bb]ool|char(?:8_t|16_t|32_t)?|double|float|int|long|short|signed|unsigned|void|wchar_t|FILE|va_list|" +
        "s?size_t|off_t|pid_t|u?int(?:_fast|_least)?(?:8|16|32|64|ptr|max)_t|ptrdiff_t|__u?int128(?:_t)?|" +
        "BYTE|WORD|DWORD|QWORD|HANDLE|LPVOID",
    "asm|__asm__|__attribute__|alignas|alignof|class|concept|const|consteval|constexpr|constinit|const_cast|decltype|delete|" +
        "dynamic_cast|enum|explicit|extern|final|friend|inline|mutable|namespace|new|noexcept|operator|override|private|" +
        "protected|public|register|reinterpret_cast|requires|restrict|sizeof|static|static_assert|static_cast|struct|" +
        "template|this|thread_local|typedef|typeid|typename|typeof|union|virtual|volatile",
)

private val rustWords = Words(
    "await|break|continue|else|extern|for|if|loop|match|mod|return|use|while|yield",
    "bool|char|str|[iu](?:8|16|32|64|128|size)|f(?:32|64)|Self",
    "as|async|const|crate|dyn|enum|fn|impl|in|let|macro_rules|move|mut|pub|ref|self|static|struct|super|trait|type|union|unsafe|where",
)

private val scriptWords = common.plus(
    "begin|elsif|end|ensure|esac|fi|done|then|unless|until|redo|retry|rescue|next|last|foreach|loop|select|require|include|source|exit|trap",
    "",
    "alias|begin|defmodule|defp|defmacro|echo|export|local|my|our|sub|module|readonly|declare|unset|self|func|proc|set|shift|eval|exec|printf|cd|sudo",
)

private val sqlWords = Words(
    "SELECT|FROM|WHERE|JOIN|LEFT|RIGHT|INNER|OUTER|FULL|CROSS|ON|GROUP|ORDER|BY|HAVING|LIMIT|OFFSET|UNION|ALL|CASE|WHEN|THEN|" +
        "ELSE|END|IF|WHILE|LOOP|RETURN|BEGIN|COMMIT|ROLLBACK|WITH|EXISTS",
    "INT|INTEGER|SMALLINT|BIGINT|TINYINT|SERIAL|NUMERIC|DECIMAL|REAL|FLOAT|DOUBLE|CHAR|VARCHAR2?|TEXT|BLOB|CLOB|BOOLEAN|DATE|TIME|TIMESTAMP|DATETIME|JSONB?|UUID",
    "INSERT|INTO|VALUES|UPDATE|SET|DELETE|CREATE|ALTER|DROP|TRUNCATE|TABLE|VIEW|INDEX|TRIGGER|PROCEDURE|FUNCTION|DATABASE|SCHEMA|" +
        "PRIMARY|FOREIGN|KEY|REFERENCES|UNIQUE|CHECK|DEFAULT|CONSTRAINT|AS|AND|OR|NOT|IN|IS|LIKE|BETWEEN|DISTINCT|ASC|DESC|" +
        "GRANT|REVOKE|DECLARE|EXEC|EXECUTE|USE|CASCADE|OVER|PARTITION",
)

/** 파스칼, 에이다, VHDL, 포트란, 베이직처럼 대소문자를 가리지 않는 언어 */
private val classicWords = Words(
    "BEGIN|BREAK|CALL|CASE|CONTINUE|CYCLE|DO|ELSE|ELSEIF|ELSIF|END|ENDIF|EXCEPT|EXCEPTION|EXIT|FINALLY|FOR|GOTO|IF|IMPORTS?|LOOP|" +
        "NEXT|OF|RAISE|REPEAT|RETURN|SELECT|STOP|THEN|TO|DOWNTO|TRY|CATCH|UNTIL|USES?|WEND|WHEN|WHILE|WITH|LIBRARY|" +
        "ENDFUNCTION|ENDMACRO|ENDFOREACH|FOREACH|INCLUDE",
    "ARRAY|BOOLEAN|BYTE|CHAR|CHARACTER|COMPLEX|DOUBLE|INTEGER|LOGICAL|LONG|NATURAL|POSITIVE|PRECISION|REAL|RECORD|SHORT|SINGLE|" +
        "STD_LOGIC(?:_VECTOR)?|STRING|WORD",
    "ACCESS|ALLOCATABLE|ALLOCATE|AND|ARCHITECTURE|AS|BODY|BYREF|BYVAL|CLASS|COMPONENT|CONST|CONSTANT|CONTAINS|DIM|DIV|ENTITY|FUNCTION|" +
        "GENERIC|IMPLEMENTATION|IMPLICIT|IN|INOUT|INTENT|INTERFACE|IS|LET|MAP|MOD|MODULE|NEW|NONE|NOT|NULL|OR|OUT|PACKAGE|PARAMETER|PORT|" +
        "PRINT|PRIVATE|PROCEDURE|PROCESS|PROGRAM|PROPERTY|PUBLIC|SET|SHARED|SIGNAL|SUB|SUBROUTINE|TYPE|UNIT|VAR|VARIABLE|WRITE|XOR|" +
        "ECHO|SETLOCAL|ENDLOCAL|PAUSE|MACRO|OPTION|MESSAGE|PROJECT",
)

private val functionalWords = Words(
    "case|do|else|elif|exception|for|if|import|include|match|module|of|open|raise|return|then|try|when|while|with|yield|receive|after|" +
        "cond|loop|recur|begin|end|done|require|use|provide|ns",
    "bool|char|float|int|string|unit|list|option|IO|Maybe|Either|i(?:1|8|16|32|64|128)|f(?:32|64)|ptr|half|double|void",
    "and|as|class|data|deriving|def|defn|defmacro|defun|defparameter|defvar|define|declare|external|fn|fun|func|function|functor|" +
        "global|in|infix[lr]?|inherit|instance|lambda|lazy|let|letrec|local|method|mut|mutable|new|newtype|not|or|param|private|quote|" +
        "rec|result|self|set|setq|sig|static|struct|to|type|val|where",
)

private const val LITERALS = "false|False|FALSE|nil|None|null|NULL|nullptr|true|True|TRUE|undefined|NaN"

// 앞에 있는 \의 개수가 짝수인 따옴표에서 닫힌다. (?:[^"\\]|\\.)*처럼 쓰면 기기의 정규식 엔진(ICU)이 글자마다
// 스택을 써서 긴 문자열에서 실패한다. \"에서는 시작하지 않아야 닫히지 않은 문자열을 따옴표마다 다시 훑지 않는다.
private const val DOUBLE_QUOTED = """(?<!\\)"[^\n]*?(?<!\\)(?:\\\\)*+""""
private const val STRINGS = """$DOUBLE_QUOTED|(?<!\\)'[^\n]*?(?<!\\)(?:\\\\)*+'"""

/** 작은따옴표를 다른 뜻으로도 쓰는 언어용. 'a'처럼 글자 하나를 감쌌을 때만 문자로 본다. */
private const val CHARACTER = """'(?:\\[^\n']{1,10}|\\'|[^'\\\n])'"""

/** 여러 줄 문자열. 닫히지 않았으면 끝까지 문자열로 본다. */
private const val TRIPLE_DOUBLE = "\"\"\"[\\s\\S]*?(?:\"\"\"|\\z)"
private const val DOCSTRINGS = "$TRIPLE_DOUBLE|'''[\\s\\S]*?(?:'''|\\z)"
private const val BACKTICKS = "`[^`]*`"

/** 0x가 없는 주소. 8자리 이상이고 숫자가 하나는 있어야 deadline 같은 단어와 섞이지 않는다. */
private const val ADDRESS = """\b(?=[a-fA-F]*\d)[0-9a-fA-F]{8,16}\b"""
private const val HEX = """\b0[xX][0-9a-fA-F_]+(?:[uUlL]+|[iu](?:8|16|32|64|128|size))?\b"""
private const val NUMBERS =
    """$HEX|\b0[bBoO][0-7_]+(?:[uUlL]+|[iu](?:8|16|32|64|128|size))?\b|$ADDRESS|""" +
        """\b\d[\d_]*(?:'\d+)*(?:\.\d[\d_]*)?(?:[eE][+-]?\d+)?(?:[uUlLfFnm]+|[iuf](?:8|16|32|64|128|size))?\b"""

/** 앞에 있는 규칙이 먼저 적용된다. pattern에는 번호가 붙는 그룹을 쓰지 않는다. */
private class Rules(vararg val list: Pair<String, Color>) {
    val regex = Regex(list.joinToString("|") { "(${plainWord(it.first)})" }, RegexOption.MULTILINE)
}

/** \w를 글자 목록으로 풀어 쓴다. ICU는 \w*에서 글자마다 스택을 쓰지만 [A-Za-z0-9_]*에서는 쓰지 않는다. */
private fun plainWord(pattern: String) = buildString {
    var inSet = false
    var i = 0
    while (i < pattern.length) {
        val char = pattern[i++]
        when {
            char == '\\' && pattern[i] == 'w' -> append(if (inSet) "A-Za-z0-9_" else "[A-Za-z0-9_]").also { i++ }
            char == '\\' -> append(char).append(pattern[i++])
            else -> {
                if (char == '[') inSet = true else if (char == ']') inSet = false
                append(char)
            }
        }
    }
}

/**
 * 규칙에 넣을 글. 길이는 그대로 두고 한글 같은 글자만 바꾼다. 엔진마다 한글을 낱말로 보는지가 달라서,
 * 한글로 시작하는 이름은 _로, 코드 뒤에 붙은 조사(main은, 0x10을)는 낱말이 아닌 글자로 통일한다.
 */
private fun maskLetters(code: String): String {
    if (code.all { it < '\u0080' }) return code
    val out = code.toCharArray()
    for (i in out.indices) {
        if (out[i] < '\u0080' || !out[i].isLetter()) continue
        val before = if (i == 0) ' ' else out[i - 1]
        out[i] = if (before == '\u0001' || before != '_' && before.isAsciiWord() || before == '_' && code[i - 1] == '_') '\u0001' else '_'
    }
    return String(out)
}

private fun Char.isAsciiWord() = this == '_' || this in 'a'..'z' || this in 'A'..'Z' || this in '0'..'9'

private val names = arrayOf(
    """\b[A-Za-z_]\w*(?=\s?\()""" to Palette.Function,
    """\b[A-Z]\w*[a-z]\w*\b""" to Palette.Type,
    """\b[A-Za-z_]\w*\b""" to Palette.Variable,
)

private fun wordRules(words: Words, ignoreCase: Boolean = false): Array<Pair<String, Color>> {
    val open = if (ignoreCase) "\\b(?i:" else "\\b(?:"
    return arrayOf(
        NUMBERS to Palette.Number,
        """(?<=\b(?:fn|fun|func|def|sub|proc|function) )[A-Za-z_]\w*""" to Palette.Function,
        "$open${words.control})\\b" to Palette.Control,
        "$open${words.types})\\b" to Palette.Type,
        "$open${words.keywords})\\b" to Palette.Keyword,
        "$open$LITERALS)\\b" to Palette.Literal,
        *names,
    )
}

private const val BLOCK_COMMENT = """/\*[\s\S]*?(?:\*/|\z)|<!--[\s\S]*?(?:-->|\z)"""
private const val SLASH_COMMENT = """//[^\n]*|$BLOCK_COMMENT"""
private const val PREPROCESSOR = """^[ \t]*#[ \t]*[a-z]+\b"""

/** 낱말 안의 #은 주석이 아니다. $#, ${x#y}, a#b */
private const val HASH_COMMENT = """(?<![^\s;])#[^\n]*"""

private fun rules(comment: String, literal: String, words: Words, vararg extra: Pair<String, Color>, ignoreCase: Boolean = false) =
    Rules(comment to Palette.Comment, literal to Palette.Literal, *extra, *wordRules(words, ignoreCase))

private val annotation = """@[A-Za-z_][\w.]*""" to Palette.Attribute

/** $x, ${x}, $1, $? 같은 변수 */
private val sigil = """\$(?:\w+|\{[^}\n]*\}|[?!@*#$])""" to Palette.Attribute

private const val MNEMONICS =
    "mov(?:abs|zx|sx|sxd|aps|ups|dqa|dqu|sd|ss|z|s|k|n)?[bwlq]?|cmov[a-z]{1,3}|lea[lq]?|push[lqf]?|pop[lqf]?|" +
        "call[q]?|ret[q]?|leave[q]?|enter|j(?:mp|n?[abceglopsz]|n?[abgl]e|p[eo]|[er]?cxz)[q]?|add[bwlq]?|sub[bwlq]?|" +
        "i?mul[bwlq]?|i?div[bwlq]?|inc|dec|neg|not|and[bwlq]?|x?or[bwlq]?|sh[lr]|sa[lr]|ro[lr]|cmp[bwlq]?|test[bwlq]?|" +
        "set[a-z]{1,3}|c[dq]qe?|cltq|cwde|cdqe|xchg|cmpxchg|rep[nz]*e?|movs[bwdq]|stos[bwdq]|scas[bwdq]|lods[bwdq]|" +
        "syscall|sysenter|int3?|hlt|nop[wl]?|endbr(?:32|64)|ud2|cpuid|rdtsc|lock|bnd|notrack|pxor|" +
        "ldp|stp|ldr[bh]?|str[bh]?|adrp?|blr?|br|cbn?z|tbn?z|svc|b\\.[a-z]{2}|" +
        "section|segment|global|extern|bits|default|equ|times|d[bwdq]|res[bwdq]|byte|word|dword|qword|ptr"

/** objdump, GDB 출력과 NASM/GAS 소스. 심볼(<main+4>, main:)을 함수로, 명령어를 키워드로 본다. */
private fun asmRules() = Rules(
    // ARM의 [sp, #16]에서 #은 주석이 아니라 상수 표시다.
    """//[^\n]*|/\*[\s\S]*?(?:\*/|\z)|;[^\n]*|(?<![,\[]|[,\[][ \t])#(?![ \t]*(?:include|define|undef|if|ifdef|ifndef|else|endif)\b)[^\n]*|(?<=[ \t])@[ \t][^\n]*""" to
        Palette.Comment,
    STRINGS to Palette.Literal,
    PREPROCESSOR to Palette.Control,
    """[$#]?-?$HEX|$ADDRESS|^[ \t]*[0-9a-fA-F]+(?=:)|[$#]-?\d+\b|\b\d[0-9a-fA-F]*[hH]?\b|\b(?!d[bdq]\b)[0-9a-f]{2}\b(?=[ \t]+[0-9a-f]{2}\b|[ \t]{2,}|[ \t]*\t)""" to
        Palette.Number,
    """(?<=<)[A-Za-z_.][\w.$@]*|^[ \t]*[A-Za-z_.$][\w.$@]*(?=:)|\.L\w+""" to Palette.Function,
    """(?<![\w.])\.[a-z_][\w.]*""" to Palette.Control,
    // 목록에 없는 CPU의 명령어도 자리로 알아본다. 줄의 첫 낱말이거나 레이블, 주소, 기계어 바로 뒤에 온다.
    """(?=[A-Za-z])(?<![\w.])(?:(?<=^[ \t]{0,32})(?!\w+[ \t]*=)|(?<=:[ \t]{1,32}|\b[0-9a-f]{2}[ \t]{1,32}|\b[0-9a-f]{4}[ \t]{1,32}|\b[0-9a-f]{8}[ \t]{1,32}))[A-Za-z][\w.]*""" to
        Palette.Keyword,
    """(?<![<\w.%])(?i:$MNEMONICS)\b(?![:>@+])""" to Palette.Keyword,
    """%?\b[A-Za-z_]\w*\b""" to Palette.Variable,
)

/** HTML과 XML. 안에 든 스크립트와 스타일은 일반 코드처럼 본다. */
private fun markupRules() = Rules(
    BLOCK_COMMENT to Palette.Comment,
    "$STRINGS|$BACKTICKS" to Palette.Literal,
    """(?:(?<=<)|(?<=</))[A-Za-z][\w:-]*""" to Palette.Type,
    """\b[A-Za-z][\w:-]*(?==["'])""" to Palette.Attribute,
    *wordRules(common),
)

private fun rustRules() = rules(
    SLASH_COMMENT,
    // 날 문자열(raw string)은 #의 개수가 같아야 닫힌다. 셋까지 본다.
    """\bb?r"[^"]*"|\bb?r#"[\s\S]*?(?:"#|\z)|\bb?r##"[\s\S]*?(?:"##|\z)|\bb?r###"[\s\S]*?(?:"###|\z)|""" +
        """\b[bc]?"[\s\S]*?(?<!\\)(?:\\\\)*+"|(?<!\\)"[\s\S]*?(?<!\\)(?:\\\\)*+"|$CHARACTER""",
    rustWords,
    """'[A-Za-z_]\w*""" to Palette.Type, // 수명(lifetime)
    """#!?\[[^\]\n]*\]""" to Palette.Attribute,
    """\b[A-Za-z_]\w*!(?=\s?[(\[{])""" to Palette.Function, // 매크로
)

/** 언어를 알 수 없는 블록과 터미널 출력에서는 주소와 심볼만 강조한다. */
private fun plainRules() = Rules(
    "$HEX|$ADDRESS" to Palette.Number,
    """(?<=<)[A-Za-z_]\w*(?=(?:@plt)?(?:\+\w+)?>)""" to Palette.Function,
)

private fun diffRules() = Rules(
    """^(?:diff|index|---|\+\+\+|@@)[^\n]*""" to Palette.Comment,
    """^\+[^\n]*""" to Palette.Literal,
    """^-[^\n]*""" to Palette.Error,
)

/** @param language [canonicalLanguage]가 돌려준 이름 */
private fun rulesFor(language: String): Rules = when (language) {
    "", "text", "markdown", "console" -> plainRules()
    "asm" -> asmRules()
    "rust" -> rustRules()
    "html", "xml", "vue" -> markupRules()
    "diff" -> diffRules()
    "c", "cpp", "objectivec", "cuda", "opencl" ->
        rules(SLASH_COMMENT, "$DOUBLE_QUOTED|$CHARACTER", cWords, PREPROCESSOR to Palette.Control, """@[a-z]+\b""" to Palette.Keyword)
    "python" -> rules("""#[^\n]*""", "$DOCSTRINGS|$STRINGS", common.plus(keywords = "nonlocal|assert|self|cls"), annotation)
    "verilog" -> rules(
        SLASH_COMMENT, DOUBLE_QUOTED,
        common.plus("begin|end|endcase|endmodule|endfunction|forever|initial|posedge|negedge", "wire|reg|logic|integer", "always(?:_ff|_comb)?|assign|input|output|inout|module|parameter|localparam"),
        """\b\d*'[sS]?[bodhBODH][0-9a-fA-FxXzZ_]+""" to Palette.Number,
        """`\w+""" to Palette.Control,
    )
    "css" -> rules(BLOCK_COMMENT, STRINGS, common, """@[a-z-]+""" to Palette.Control, """[\w-]+(?=[ \t]*:[ \t])""" to Palette.Attribute, """#[0-9a-fA-F]{3,8}\b""" to Palette.Number)
    "json" -> rules(SLASH_COMMENT, "(?!$DOUBLE_QUOTED[ \\t]*:)$DOUBLE_QUOTED", common, DOUBLE_QUOTED to Palette.Attribute)
    "php" -> rules("""$SLASH_COMMENT|#(?!\[)[^\n]*""", STRINGS, common.plus("foreach|elseif|include(?:_once)?|require(?:_once)?", "string|array|mixed", "echo|print|trait|final|self|parent"), sigil)
    "bash", "perl", "awk", "tcl", "makefile", "dockerfile", "hcl", "nix", "graphql", "yara" -> rules(
        if (language == "hcl" || language == "nix" || language == "yara") "$HASH_COMMENT|$SLASH_COMMENT" else HASH_COMMENT,
        """(?<!\\)"[\s\S]*?(?<!\\)(?:\\\\)*+"|'[^']*'""",
        if (language == "dockerfile") scriptWords.plus("FROM|RUN|CMD|ENTRYPOINT|COPY|ADD", "", "ARG|ENV|EXPOSE|LABEL|USER|VOLUME|WORKDIR|HEALTHCHECK|SHELL|ONBUILD|AS") else scriptWords,
        sigil,
        """^[A-Za-z_.][\w./-]*(?=:(?!=))""" to Palette.Function, // Makefile의 대상
    )
    "powershell" -> rules("""<#[\s\S]*?(?:#>|\z)|$HASH_COMMENT""", """(?<!`)"[\s\S]*?(?<!`)(?:``)*+"|'[^']*'""", scriptWords.plus("elseif|param|process", "", "filter|throw"), sigil, """\b[A-Za-z]+-[A-Za-z]+\b""" to Palette.Function, ignoreCase = true)
    "yaml", "toml", "ini" -> rules(
        if (language == "ini") """^[ \t]*[;#][^\n]*""" else HASH_COMMENT,
        "$DOCSTRINGS|$DOUBLE_QUOTED|(?<!\\w)'[^'\\n]*'",
        Words("(?!)", "(?!)", "yes|no|on|off"),
        """^[ \t]*\[[^\]\n]*\]+""" to Palette.Type,
        """^[ \t]*(?:- )?[\w.\-/]+(?=[ \t]*[:=])""" to Palette.Attribute,
    )
    "ruby", "elixir", "crystal", "nim", "gdscript", "r", "julia" -> rules(
        if (language == "julia") """#=[\s\S]*?(?:=#|\z)|$HASH_COMMENT""" else HASH_COMMENT,
        "$DOCSTRINGS|$STRINGS",
        scriptWords,
        """(?<![\w:]):[a-z_]\w*""" to Palette.Literal, // 심볼
        """@{1,2}[A-Za-z_]\w*""" to Palette.Attribute,
    )
    "cmake" -> rules("""#[^\n]*""", DOUBLE_QUOTED, classicWords, sigil, ignoreCase = true)
    "sql" -> rules("""--[^\n]*|$BLOCK_COMMENT""", """(?:'[^']*')+|$DOUBLE_QUOTED|$BACKTICKS""", sqlWords, ignoreCase = true)
    "lua" -> rules("""--\[\[[\s\S]*?(?:\]\]|\z)|--[^\n]*""", """$STRINGS|\[\[[\s\S]*?(?:\]\]|\z)""", scriptWords.plus("repeat|elseif"))
    "haskell", "elm" -> rules("""\{-[\s\S]*?(?:-\}|\z)|--[^\n]*""", "$DOUBLE_QUOTED|$CHARACTER", functionalWords, """^[a-z_][\w']*(?=[ \t]*::?[ \t])""" to Palette.Function)
    "ada", "vhdl" -> rules("""--[^\n]*""", "\"[^\"\\n]*\"|$CHARACTER", classicWords, ignoreCase = true)
    "lisp", "scheme", "clojure", "llvm", "wat" -> rules(
        """;[^\n]*|#\|[\s\S]*?(?:\|#|\z)""", """(?<!\\)"[\s\S]*?(?<!\\)(?:\\\\)*+"""", functionalWords,
        """[%@][\w.$-]+""" to Palette.Variable,
        """(?<=\()(?!(?:${functionalWords.control}|${functionalWords.keywords})\b)[A-Za-z_*+!?<>=/-][\w*+!?<>=/.-]*""" to Palette.Function,
    )
    "erlang", "latex", "matlab", "prolog" -> rules(
        """(?<!\\)%[^\n]*""",
        if (language == "latex") """\$[^$\n]*\$""" else if (language == "matlab") """$DOUBLE_QUOTED|(?<![\w)\]}'.])'[^'\n]*'""" else STRINGS,
        if (language == "latex") Words("(?!)", "(?!)", "(?!)") else scriptWords.plus(keywords = "when|of|receive|after|is"),
        """\\(?:[A-Za-z]+\*?|[^A-Za-z\s])""" to Palette.Keyword,
        """(?<=\\(?:begin|end)\{)[^}\n]*""" to Palette.Type,
    )
    "ocaml", "fsharp", "pascal" -> rules(
        """\(\*(?!\))[\s\S]*?(?:\*\)|\z)""" + (if (language == "ocaml") "" else """|//[^\n]*""") + (if (language == "pascal") """|\{[\s\S]*?(?:\}|\z)""" else ""),
        if (language == "pascal") """'[^'\n]*'""" else "$TRIPLE_DOUBLE|$DOUBLE_QUOTED|$CHARACTER",
        if (language == "pascal") classicWords else functionalWords,
        """'[a-z_]\w*""" to Palette.Type,
        ignoreCase = language == "pascal",
    )
    "fortran" -> rules("""![^\n]*""", STRINGS, classicWords, ignoreCase = true)
    "vb" -> rules("""'[^\n]*|^[ \t]*(?i:rem)\b[^\n]*""", "\"[^\"\\n]*\"", classicWords, ignoreCase = true)
    "batch" -> rules("""^[ \t]*@?(?i:rem)\b[^\n]*|^[ \t]*::[^\n]*""", "\"[^\"\\n]*\"", classicWords, """%%?~?\w+%?""" to Palette.Attribute, """^[ \t]*:\w+""" to Palette.Function, ignoreCase = true)
    // C 계열과 모르는 언어. 줄 맨 앞의 "# "은 주석으로 본다.
    else -> rules(
        """$SLASH_COMMENT|^[ \t]*#(?:[ \t!][^\n]*|$)""",
        "$TRIPLE_DOUBLE|$DOUBLE_QUOTED|" + if (language == "javascript" || language == "typescript" || language == "dart" || language == "groovy") "$STRINGS|$BACKTICKS" else "$CHARACTER|$STRINGS|$BACKTICKS",
        common.plus(
            "defer|fallthrough|foreach|guard|loop|orelse|select|unless|until|include|require|then|end|errdefer",
            "[iu](?:8|16|32|64|128|size)|f(?:32|64)|u?int(?:8|16|32|64|128|256)?|string|any|never|number|decimal|rune|error|uint8array",
            "chan|comptime|data|debugger|event|extension|final|func|get|init|instanceof|internal|native|of|open|out|params|protocol|readonly|record|ref|" +
                "sealed|self|set|synchronized|this|trait|transient|type|unsafe|impl|implicit|given|lazy|late|contract|payable|modifier|uniform|varying|syntax|message|service|rpc|repeated",
        ),
        PREPROCESSOR to Palette.Control,
        annotation,
    )
}

private val compiled = ConcurrentHashMap<String, Rules>()

/** 화면을 그리면서 강조할 수 있는 길이 */
private const val MAX_HIGHLIGHT = 100_000

/** 화면 밖에서 미리 강조할 때의 길이. 기기에서 몇 초 안에 끝나는 정도다. */
private const val MAX_BACKGROUND = 1_000_000

/** 정규식 기반의 가벼운 강조. 언어별 문법을 완전히 해석하지는 않는다. */
fun highlight(code: String, language: String, limit: Int = MAX_HIGHLIGHT): AnnotatedString {
    if (code.length > limit) return AnnotatedString(code)
    return colorize(code, language)
}

/** 화면에 보일 코드. 글꼴의 탭 폭은 좁아서 어셈블리의 열이 어긋나므로 공백으로 맞춘다. */
fun expandTabs(code: String, language: String): String {
    if ('\t' !in code) return code
    val width = when (canonicalLanguage(language)) {
        "makefile" -> return code // 골라서 복사했을 때도 탭이 남아야 동작한다.
        "asm", "text", "console", "" -> 8
        else -> 4
    }
    return buildString(code.length + 64) {
        var column = 0
        for (char in code) {
            if (char == '\t') {
                val spaces = width - column % width
                repeat(spaces) { append(' ') }
                column += spaces
            } else {
                append(char)
                column = if (char == '\n') 0 else column + 1
            }
        }
    }
}

/** 강조한 코드를 줄 단위로 나눈다. 긴 코드는 오래 걸리므로 메인 스레드에서 부르지 않는다. 구간이 겹치지 않고 순서대로 있으므로 한 번만 훑는다. */
fun highlightLines(code: String, language: String): List<AnnotatedString> {
    val spans = highlight(code, language, MAX_BACKGROUND).spanStyles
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
    val rules = compiled.getOrPut(canonicalLanguage(language)) { rulesFor(canonicalLanguage(language)) }
    return buildAnnotatedString {
        append(code)
        // 정규식 엔진이 감당하지 못하는 코드가 있으면 앞부분까지만 색을 넣는다.
        // 기기의 엔진(ICU)은 StackOverflowError 대신 RuntimeException을 던질 수 있다.
        try {
            for (match in rules.regex.findAll(maskLetters(code))) {
                val rule = rules.list.indices.first { match.groups[it + 1] != null }
                addStyle(SpanStyle(color = rules.list[rule].second), match.range.first, match.range.last + 1)
            }
        } catch (_: StackOverflowError) {
        } catch (_: RuntimeException) {
        }
    }
}
