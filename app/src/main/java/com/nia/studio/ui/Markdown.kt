package com.nia.studio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private sealed interface Block {
    data class Heading(val level: Int, val text: String) : Block
    data class Item(val depth: Int, val marker: String, val text: String) : Block
    data class Quote(val text: String) : Block
    data class Paragraph(val text: String) : Block
    data class Table(val rows: List<List<String>>) : Block
    data object Rule : Block
}

private val heading = Regex("""^\s{0,3}(#{1,6})\s+(.+?)\s*#*$""")
private val listItem = Regex("""^(\s*)([-*+]|\d+[.)])\s+(.*)$""")
private val rule = Regex("""^\s*(?:-{3,}|\*{3,}|_{3,})\s*$""")
private val tableSeparator = Regex("""^\s*\|?\s*:?-+:?\s*(?:\|\s*:?-+:?\s*)*\|?\s*$""")
private val inline =
    Regex("""`([^`\n]+)`|\*\*(.+?)\*\*|(?<![*\w])\*([^*\s][^*\n]*)\*(?![*\w])|\[([^\]\n]+)\]\((https?://[^\s)]+)\)""")

private fun cells(line: String) = line.trim().removePrefix("|").removeSuffix("|")
    .split(Regex("""(?<!\\)\|""")).map { it.trim().replace("\\|", "|") }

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
        val head = heading.matchEntire(line)
        val item = listItem.matchEntire(line)
        when {
            line.isBlank() -> flush()
            line.contains('|') && next != null && next.contains('|') && tableSeparator.matches(next) -> {
                flush()
                val rows = mutableListOf(cells(line))
                i += 2
                while (i < lines.size && lines[i].contains('|')) rows += cells(lines[i++])
                out += Block.Table(rows)
                continue
            }
            head != null -> {
                flush()
                out += Block.Heading(head.groupValues[1].length, head.groupValues[2])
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

private fun inlineText(text: String): AnnotatedString = buildAnnotatedString {
    var last = 0
    for (match in inline.findAll(text)) {
        append(text.substring(last, match.range.first))
        val (code, bold, italic, label, url) = match.destructured
        when {
            code.isNotEmpty() -> withStyle(
                SpanStyle(fontFamily = FontFamily.Monospace, background = Palette.Border, color = Palette.StringLiteral),
            ) { append(code) }
            bold.isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(inlineText(bold)) }
            italic.isNotEmpty() -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(italic) }
            else -> withLink(LinkAnnotation.Url(url, linkStyle)) { append(label) }
        }
        last = match.range.last + 1
    }
    append(text.substring(last))
}

private val linkStyle =
    TextLinkStyles(SpanStyle(color = Palette.Blue, textDecoration = TextDecoration.Underline))

@Composable
fun MarkdownText(text: String) {
    val blocks = remember(text) { parseBlocks(text) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        blocks.forEach { block ->
            when (block) {
                is Block.Heading -> Body(
                    block.text,
                    size = when (block.level) {
                        1 -> 21
                        2 -> 19
                        3 -> 17
                        else -> 15
                    },
                    weight = FontWeight.Bold,
                )
                is Block.Item -> Row(Modifier.padding(start = (block.depth.coerceAtMost(6) * 14).dp)) {
                    Text(block.marker, Modifier.padding(end = 6.dp), fontSize = 15.sp, color = Palette.Blue)
                    Body(block.text)
                }
                is Block.Quote -> Row(Modifier.height(IntrinsicSize.Min)) {
                    Column(Modifier.width(3.dp).fillMaxHeight().background(Palette.Border)) {}
                    Column(Modifier.padding(start = 8.dp)) { Body(block.text) }
                }
                is Block.Paragraph -> Body(block.text)
                is Block.Table -> MarkdownTable(block.rows)
                Block.Rule -> HorizontalDivider(Modifier.padding(vertical = 4.dp))
            }
        }
    }
}

@Composable
private fun Body(text: String, size: Int = 15, weight: FontWeight? = null) {
    val styled = remember(text) { inlineText(text) }
    Text(styled, fontSize = size.sp, lineHeight = (size * 1.5).sp, fontWeight = weight)
}

@Composable
private fun MarkdownTable(rows: List<List<String>>) {
    val columns = rows.maxOf { it.size }
    val widths = remember(rows) {
        List(columns) { c ->
            val longest = rows.maxOf { row -> row.getOrElse(c) { "" }.sumOf { ch -> if (ch.code < 128) 8 else 14 } }
            (longest + 20).coerceIn(56, 240)
        }
    }
    Column(Modifier.horizontalScroll(rememberScrollState()).border(1.dp, Palette.Border)) {
        rows.forEachIndexed { index, row ->
            Row(
                Modifier.height(IntrinsicSize.Min)
                    .background(if (index == 0) Palette.Raised else Palette.Background),
            ) {
                widths.forEachIndexed { c, width ->
                    Column(
                        Modifier.width(width.dp).fillMaxHeight().border(0.5.dp, Palette.Border)
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                    ) {
                        Body(row.getOrElse(c) { "" }, size = 13, weight = if (index == 0) FontWeight.Bold else null)
                    }
                }
            }
        }
    }
}
