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

private const val STRINGS = """"(?:\\.|[^"\\\n])*"|'(?:\\.|[^'\\\n])*'"""
private const val REST =
    """|(?<num>\b(?:0[xX][0-9a-fA-F]+|\d+(?:\.\d+)?)\b)|(?<kw>\b(?:$KEYWORDS)\b)|(?<fn>\b[A-Za-z_]\w*(?=\())"""

private val slashStyle = Regex("""(?<com>//[^\n]*|/\*[\s\S]*?(?:\*/|\z)|<!--[\s\S]*?(?:-->|\z))|(?<str>$STRINGS|`[^`]*`)$REST""")
private val hashStyle = Regex("""(?<com>#[^\n]*)|(?<str>$STRINGS)$REST""")
private val asmStyle = Regex("""(?<com>[;#][^\n]*)|(?<str>$STRINGS)$REST""")

private val hashLanguages = setOf("python", "py", "bash", "sh", "shell", "zsh", "ruby", "rb", "yaml", "yml", "toml", "gdb", "makefile")
private val asmLanguages = setOf("asm", "nasm", "assembly", "x86asm", "s")

/** 정규식 기반의 가벼운 강조. 언어별 문법을 완전히 해석하지는 않는다. */
fun highlight(code: String, language: String): AnnotatedString {
    val regex = when (language) {
        in hashLanguages -> hashStyle
        in asmLanguages -> asmStyle
        "", "text", "txt", "plaintext", "markdown", "md", "console", "output" -> return AnnotatedString(code)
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
