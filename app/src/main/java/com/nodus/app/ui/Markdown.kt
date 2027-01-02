package com.nodus.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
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
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import com.nodus.app.logic.linkText
import com.nodus.app.logic.renderMath
import com.nodus.app.logic.revealHidden

private sealed interface Block {
    data class Heading(val level: Int, val text: String) : Block
    data class Item(val depth: Int, val marker: String, val text: String) : Block
    data class Quote(val text: String) : Block
    data class Paragraph(val text: String) : Block
    data class Table(val rows: List<List<String>>) : Block
    data object Rule : Block
}

// 화면을 그릴 때 돌아가므로, 비정상적으로 긴 답변에도 시간이 제곱으로 늘지 않게 쓴다.
// 고장 난 모델은 '-'나 공백을 끝없이 쓰기도 한다. 기기의 정규식 엔진(ICU)은 수십만 번 되풀이하는 글에서 예외를 던지므로 줄의 종류는 직접 가린다.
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

/** 제목이면 단계와 글 */
internal fun headingOf(line: String): Pair<Int, String>? {
    val content = line.trimStart()
    val level = content.takeWhile { it == '#' }.length
    if (line.length - content.length > 3 || level !in 1..6 || content.getOrNull(level)?.isWhitespace() != true) return null
    return content.drop(level).trim().ifEmpty { return null }.let { level to headingText(it) }
}

/** 목록의 한 줄이면 앞의 기호나 번호와 글 */
internal fun listItemOf(line: String): Pair<String, String>? {
    val content = line.trimStart()
    val digits = content.takeWhile { it in '0'..'9' }.length
    val length = digits + 1
    if (digits > 9) return null // 표준 Markdown(CommonMark)의 한도
    if (content.getOrNull(digits)?.let { it in if (digits == 0) "-*+" else ".)" } != true || content.getOrNull(length)?.isWhitespace() != true) return null
    return content.take(length) to content.drop(length).trimStart()
}

/** 같은 기호만 세 개 이상 있는 가로줄인지 */
internal fun isRule(line: String): Boolean {
    val mark = line.trim()
    return mark.length >= 3 && mark[0] in "-*_" && mark.all { it == mark[0] }
}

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
        val content = line.trimStart()
        val head = headingOf(line)
        val item = listItemOf(line)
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
                out += Block.Heading(head.first, head.second)
            }
            isRule(line) -> {
                flush()
                out += Block.Rule
            }
            item != null -> {
                flush()
                val (marker, body) = item
                out += Block.Item((line.length - content.length) / 2, if (marker[0].isDigit()) marker else "•", body)
            }
            content.startsWith(">") -> {
                flush()
                out += Block.Quote(content.removePrefix(">").trim())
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
    Column(verticalArrangement = Arrangement.spacedBy(Space.m)) {
        blocks.forEach { block ->
            when (block) {
                is Block.Heading -> Body(
                    block.text,
                    size = when (block.level) {
                        1 -> TextSize.head
                        2 -> TextSize.title
                        else -> TextSize.lead
                    },
                    weight = FontWeight.SemiBold,
                )
                is Block.Item -> Row(Modifier.padding(start = Space.xl * block.depth.coerceAtMost(6))) {
                    Text(block.marker, Modifier.padding(end = Space.m), fontSize = TextSize.lead, lineHeight = TextSize.lead.reading, color = Palette.Highlight)
                    Body(block.text)
                }
                // 세로줄의 높이를 글에 맞춰 정하면(IntrinsicSize) 약 26만 px보다 긴 인용문에서 Compose가 앱을 끝내므로 뒤에 그린다.
                is Block.Quote -> Column(Modifier.drawBehind { drawRect(Palette.Disabled, size = Size(Space.xs.toPx(), size.height)) }.padding(start = Space.l)) {
                    Body(block.text)
                }
                is Block.Paragraph -> Body(block.text)
                is Block.Table -> MarkdownTable(block.rows)
                Block.Rule -> HorizontalDivider(Modifier.padding(vertical = Space.s))
            }
        }
    }
}

/** 띄어쓰기 없이 이어지는 글은 길이의 제곱에 비례해 줄을 나누므로, 이보다 긴 글은 나눠 그린다. */
private const val MAX_TEXT = 8000

/** 되도록 줄이나 낱말이 끝나는 곳에서 나눈다. 이어 붙이면 원래 글이다. */
internal fun textChunks(text: String): List<String> {
    if (text.length <= MAX_TEXT) return listOf(text)
    val chunks = mutableListOf<String>()
    var start = 0
    while (text.length - start > MAX_TEXT) {
        val limit = start + MAX_TEXT
        val line = text.lastIndexOf('\n', limit - 1)
        val space = text.lastIndexOf(' ', limit - 1)
        val end = when {
            line > start + MAX_TEXT / 2 -> line + 1
            space > start + MAX_TEXT / 2 -> space + 1
            text[limit - 1].isHighSurrogate() -> limit - 1
            else -> limit
        }
        chunks += text.substring(start, end)
        start = end
    }
    return chunks + text.substring(start)
}

@Composable
private fun Body(text: String, size: TextUnit = TextSize.lead, weight: FontWeight? = null) {
    val styled = remember(text) { textChunks(text).map { inlineText(it.removeSuffix("\n")) } }
    Column {
        styled.forEach { Text(it, fontSize = size, lineHeight = size.reading, fontWeight = weight) }
    }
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
                    Column(Modifier.width(width.dp).padding(horizontal = Space.l, vertical = Space.m)) {
                        Body(row.getOrElse(c) { "" }, size = TextSize.body, weight = if (index == 0) FontWeight.SemiBold else null)
                    }
                }
            }
        }
    }
}
