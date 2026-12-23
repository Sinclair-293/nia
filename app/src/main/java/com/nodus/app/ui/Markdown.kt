package com.nodus.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.nodus.app.logic.linkText
import com.nodus.app.logic.revealHidden
import com.nodus.app.logic.renderMath

private sealed interface Block {
    data class Heading(val level: Int, val text: String) : Block
    data class Item(val depth: Int, val marker: String, val text: String) : Block
    data class Quote(val text: String) : Block
    data class Paragraph(val text: String) : Block
    data class Table(val rows: List<List<String>>) : Block
    data object Rule : Block
}

// 화면을 그릴 때 돌아가므로, 비정상적으로 긴 답변에도 시간이 제곱으로 늘지 않게 쓴다.
private val heading = Regex("""^\s{0,3}(#{1,6})\s+(\S.*)$""")
private val listItem = Regex("""^(\s*)([-*+]|\d+[.)])\s+(.*)$""")
private val rule = Regex("""^\s*(?:-{3,}|\*{3,}|_{3,})\s*$""")
private val separatorCell = Regex(""":?-+:?""")
private val inline =
    Regex(
        """`([^`\n]+)`|\*\*(\*.+?\*|.+?)\*\*|(?<![*\w])\*([^*\s][^*\n]*)\*(?![*\w])""" +
            """|\[([^\[\]\n]+)\]\((https?://(?:[^\s()]+|\([^\s()]*\)){1,64}+)(?:\s+"[^"\n]*")?\)|~~(.+?)~~|(https?://[^\s<>()\[\]"'`*가-힣]+)""",
    )

private fun cells(line: String) = line.trim().removePrefix("|").removeSuffix("|")
    .split(Regex("""(?<!\\)\|""")).map { it.trim().replace("\\|", "|") }

internal fun isTableSeparator(line: String) =
    line.trim().removePrefix("|").removeSuffix("|").split('|').all { separatorCell.matches(it.trim()) }

/** 제목 뒤에 붙은 닫는 #을 뺀다. */
internal fun headingText(text: String): String {
    val open = text.trimEnd('#')
    return if (open.length < text.length && open.isNotBlank() && open.last().isWhitespace()) open.trimEnd() else text
}

/** Compose는 약 26만 px보다 넓은 것을 그리지 못하고 앱을 끝낸다. 칸이 이보다 많은 표는 원래 글로 보여 준다. */
private const val MAX_COLUMNS = 100

private fun parseBlocks(text: String): List<Block> {
    val lines = text.split("\n")
    val out = mutableListOf<Block>()
    val paragraph = mutableListOf<String>()
    fun flush() {
        if (paragraph.isNotEmpty()) out += Block.Paragraph(paragraph.joinToString("\n"))
        paragraph.clear()
    }
    var i = 0
    while (i < lines.size) {
        val line = lines[i]
        val next = lines.getOrNull(i + 1)
        val head = heading.matchEntire(line.trimEnd())
        val item = listItem.matchEntire(line)
        when {
            line.isBlank() -> flush()
            line.contains('|') && next != null && next.contains('|') && isTableSeparator(next) -> {
                flush()
                val first = i
                val rows = mutableListOf(cells(line))
                i += 2
                while (i < lines.size && lines[i].contains('|')) rows += cells(lines[i++])
                out += if (rows.all { it.size <= MAX_COLUMNS }) Block.Table(rows) else Block.Paragraph(lines.subList(first, i).joinToString("\n"))
                continue
            }
            head != null -> {
                flush()
                out += Block.Heading(head.groupValues[1].length, headingText(head.groupValues[2]))
            }
            rule.matches(line) -> {
                flush()
                out += Block.Rule
            }
            item != null -> {
                flush()
                val (indent, marker, body) = item.destructured
                out += Block.Item(indent.length / 2, if (marker[0].isDigit()) marker else "•", body)
            }
            line.trimStart().startsWith(">") -> {
                flush()
                out += Block.Quote(line.trimStart().removePrefix(">").trim())
            }
            else -> paragraph += line
        }
        i++
    }
    flush()
    return out
}

/** 기기의 정규식 엔진(ICU)이 감당하지 못하는 글이면 앱을 끝내지 않고 꾸미지 않은 글로 보여 준다. */
internal fun inlineText(text: String): AnnotatedString = try {
    styledText(text)
} catch (_: StackOverflowError) {
    AnnotatedString(text)
} catch (_: RuntimeException) {
    AnnotatedString(text)
}

private fun styledText(text: String): AnnotatedString = buildAnnotatedString {
    var last = 0
    for (match in inline.findAll(text)) {
        append(text.substring(last, match.range.first))
        val (code, bold, italic, label, url, struck, bare) = match.destructured
        when {
            code.isNotEmpty() -> withStyle(
                SpanStyle(fontFamily = JetBrainsMono, fontSize = 0.93.em, color = Palette.Variable, background = Palette.Button),
            ) { append(revealHidden(code)) }
            bold.isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(inlineText(bold)) }
            italic.isNotEmpty() -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(italic) }
            struck.isNotEmpty() -> withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) { append(inlineText(struck)) }
            bare.isNotEmpty() -> {
                // 문장 끝의 마침표나 쉼표는 주소가 아니다.
                val address = bare.trimEnd('.', ',', ';', ':', '!', '?')
                withLink(LinkAnnotation.Url(address, linkStyle)) { append(address) }
                append(bare.removePrefix(address))
            }
            else -> withLink(LinkAnnotation.Url(url, linkStyle)) { append(linkText(label, url)) }
        }
        last = match.range.last + 1
    }
    append(text.substring(last))
}

private val linkStyle =
    TextLinkStyles(SpanStyle(color = Palette.Highlight, textDecoration = TextDecoration.Underline))

@Composable
fun MarkdownText(text: String) {
    val blocks = remember(text) { parseBlocks(renderMath(text)) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        blocks.forEach { block ->
            when (block) {
                is Block.Heading -> Body(
                    block.text,
                    size = when (block.level) {
                        1 -> 18
                        2 -> 17
                        3 -> 15
                        else -> 14
                    },
                    weight = FontWeight.SemiBold,
                )
                is Block.Item -> Row(Modifier.padding(start = (block.depth.coerceAtMost(6) * 18).dp)) {
                    Text(block.marker, Modifier.padding(end = 8.dp), fontSize = 14.sp, lineHeight = 22.sp, color = Palette.Highlight)
                    Body(block.text)
                }
                is Block.Quote -> Row(Modifier.height(IntrinsicSize.Min)) {
                    Column(Modifier.width(3.dp).fillMaxHeight().background(Palette.Disabled)) {}
                    Column(Modifier.padding(start = 12.dp)) { Body(block.text) }
                }
                is Block.Paragraph -> Body(block.text)
                is Block.Table -> MarkdownTable(block.rows)
                Block.Rule -> HorizontalDivider(Modifier.padding(vertical = 6.dp))
            }
        }
    }
}

@Composable
private fun Body(text: String, size: Int = 14, weight: FontWeight? = null) {
    val styled = remember(text) { inlineText(text) }
    Text(styled, fontSize = size.sp, lineHeight = (size * 1.55).sp, fontWeight = weight)
}

@Composable
private fun MarkdownTable(rows: List<List<String>>) {
    val columns = rows.maxOf { it.size }
    val widths = remember(rows) {
        List(columns) { c ->
            val longest = rows.maxOf { row -> row.getOrElse(c) { "" }.sumOf { ch -> if (ch.code < 128) 8 else 14 } }
            (longest + 32).coerceIn(64, 260)
        }
    }
    Column(Modifier.horizontalScroll(rememberScrollState()).card()) {
        rows.forEachIndexed { index, row ->
            if (index > 1) HorizontalDivider(Modifier.width(widths.sum().dp))
            Row(Modifier.background(if (index == 0) Palette.Raised else Color.Transparent)) {
                widths.forEachIndexed { c, width ->
                    Column(Modifier.width(width.dp).padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Body(row.getOrElse(c) { "" }, size = 13, weight = if (index == 0) FontWeight.SemiBold else null)
                    }
                }
            }
        }
    }
}
