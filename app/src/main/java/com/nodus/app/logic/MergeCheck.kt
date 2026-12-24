package com.nodus.app.logic

import com.nodus.app.data.MergeReport
import com.nodus.app.data.Piece
import com.nodus.app.tr

/**
 * 합친 글을 조각들의 원본과 대조한다. 모델에 맡기지 않고 앱이 직접 비교한다.
 * 값(주소, 숫자, CVE, 플래그, 해시), 명령, 코드의 줄처럼 한 글자만 달라도 틀리는 것만 본다. 뜻이 같은지는 알 수 없다.
 */
object MergeCheck {
    /** @property lost 합친 글에 없는 원본. 조각 번호와, 그 조각에서 빠진 줄이나 코드 블록이다. */
    class Result(
        val lost: List<Pair<Int, List<String>>>,
        val lostNames: List<String>,
        val added: List<String>,
        val misplaced: List<String>,
        val uncited: List<Int>,
        /** 실패했다는 말이 합친 글에 없는 조각의 번호 */
        val unmentioned: List<Int>,
    ) {
        val problems: Int get() = lostNames.size + added.size + misplaced.size + uncited.size
        val report: MergeReport get() = MergeReport(lostNames.size, added, misplaced, uncited)
    }

    /**
     * 글에 든 값. 표기가 달라도 같은 값이면 key가 같다(0x48과 72, 1,024와 1024).
     * @property key 비교할 때 쓰는 값
     * @property shown 글에 적힌 그대로
     * @property exact 빠지거나 바뀌면 틀린 것이 분명한 값인지. 한 자리 수는 세는 말에 흔해 넣지 않는다.
     * @property rare 원본에 없으면 지어낸 것으로 의심할 만큼 드문 값인지
     */
    private class Value(val key: String, val shown: String, val exact: Boolean, val rare: Boolean)

    private val citation = Regex("""\[(\d{1,2}(?: ?, ?\d{1,2}){0,7})]""")
    private val listMark = Regex("""^\s{0,20}(?:(?:[-*+>]|#{1,6}|\d{1,3}[.)])\s{1,8}){1,4}""")
    private val named = Regex("""CVE-\d{4}-\d{4,7}|(?<![\\A-Za-z0-9_])[A-Za-z][A-Za-z0-9_]{1,20}\{[^{}\s]{4,200}\}""", RegexOption.IGNORE_CASE)
    private val hash = Regex("""(?<![0-9A-Za-z_])[0-9a-fA-F]{16,128}(?![0-9A-Za-z_])""")
    private val numeric = Regex("""(?<![A-Za-z0-9_.])[0-9][0-9A-Za-z_.,]{0,80}""")
    private val hex = Regex("""^0[xX]([0-9a-fA-F]{1,64})""")
    private val grouped = Regex("""^\d{1,3}(?:,\d{3}){1,8}(?![\d,])""")
    private val plain = Regex("""^\d{1,40}(?:\.\d{1,40}){0,6}""")
    private val unit = Regex("""^[A-Za-z]{0,12}(?:[.,].*)?$""")
    private val inlineCode = Regex("`([^`\n]{1,300})`")
    private val space = Regex("""\s+""")

    /**
     * @param all 원본의 값이 모두 있어야 하는지. 뒤의 조각이 앞의 결과를 고쳐 쓰는 작업이면 빠져도 되므로, 없는 값을 지어냈는지와 출처만 본다.
     * @param checked 결과 말고도 합치는 모델에 준 발견과 정정. 여기 있는 값은 지어낸 것으로 보지 않는다.
     */
    fun check(merged: String, pieces: List<Piece>, request: String, all: Boolean = true, checked: String = ""): Result {
        val segments = parseSegments(merged)
        val prose = segments.filterIsInstance<Segment.Text>().flatMap { it.text.lines() }
        val present = values(merged).mapTo(hashSetOf()) { it.key }
        val flat = squeeze(merged)
        val codeLines = segments.filterIsInstance<Segment.Code>().flatMap { it.code.lines() }.mapTo(hashSetOf()) { it.trimEnd() }

        val names = linkedSetOf<String>()
        val lost = pieces.mapIndexedNotNull { index, piece ->
            if (!piece.ok || !all) return@mapIndexedNotNull null
            val gone = parseSegments(piece.answer.content).flatMap { segment ->
                when (segment) {
                    is Segment.Text -> segment.text.lines().filter { line ->
                        val missing = values(line).filter { it.exact && it.key !in present }.map { it.shown } +
                            commands(line).filter { squeeze(it) !in flat }
                        missing.forEach { names += "[${index + 1}] $it" }
                        missing.isNotEmpty()
                    }.map { it.replace(listMark, "").trim() }
                    is Segment.Code -> {
                        // 들여쓰기가 뜻을 바꾸는 언어가 있어 줄 앞의 공백까지 같은지 본다.
                        val missing = segment.code.lines().map { it.trimEnd() }
                            .filter { it.trim().length >= 4 && it !in codeLines && (it.first().isWhitespace() || squeeze(it) !in flat) }
                        if (missing.isNotEmpty()) names += "[${index + 1}] " + tr("코드 ${missing.size}줄", "${missing.size} line(s) of code") + ": " + missing.first().trim().take(60)
                        if (missing.isEmpty()) emptyList() else listOf(fenced(segment))
                    }
                }
            }.distinct()
            if (gone.isEmpty()) null else index + 1 to gone
        }

        val asked = values(request).mapTo(hashSetOf()) { it.key }
        val given = values(checked).mapTo(hashSetOf()) { it.key }
        val known = pieces.map { piece -> if (piece.ok) values(piece.answer.content).mapTo(hashSetOf()) { it.key } else hashSetOf() }
        val added = linkedSetOf<String>()
        val misplaced = linkedSetOf<String>()
        prose.forEach { line ->
            val cited = cited(line.replace(inlineCode, ""))
            values(line.replace(citation, " ").replace(listMark, "")).filter { it.key !in asked }.forEach { value ->
                val owners = known.indices.filter { value.key in known[it] }.map { it + 1 }
                if (owners.isEmpty()) {
                    if (value.rare && value.key !in given) added += value.shown
                } else if (value.exact && cited.isNotEmpty() && owners.none { it in cited }) {
                    misplaced += "${value.shown}: ${cited.joinToString("") { "[$it]" }} → ${owners.joinToString("") { "[$it]" }}"
                }
            }
        }
        val everywhere = cited(prose.joinToString("\n").replace(inlineCode, ""))
        val (uncited, unmentioned) = pieces.indices.filter { it + 1 !in everywhere && !pieces[it].skipped }.partition { pieces[it].ok }
        return Result(lost, names.toList(), added.toList(), misplaced.toList(), if (all) uncited.map { it + 1 } else emptyList(), unmentioned.map { it + 1 })
    }

    /** [text]에 든 드문 값 가운데 [sources] 어디에도 없는 것. 지어낸 값으로 의심한다. */
    fun invented(text: String, sources: List<String>): List<String> {
        val rare = values(text).filter { it.rare }
        if (rare.isEmpty()) return emptyList()
        val known = sources.flatMapTo(hashSetOf()) { source -> values(source).map { it.key } }
        return rare.filter { it.key !in known }.map { it.shown }
    }

    /** 합치는 모델에 보낼 고칠 점 */
    fun fixRequest(original: String, merged: String, result: Result): String = buildString {
        append(original)
        append("\n\n[Merged answer to correct]\n$merged\n[End of merged answer]\n\n[Problems found by comparing it with the results]\n")
        result.lostNames.take(MAX_LISTED).forEach { append("- Missing or changed: $it\n") }
        result.added.take(MAX_LISTED).forEach { append("- In no result: $it\n") }
        result.misplaced.take(MAX_LISTED).forEach { append("- Wrong citation: $it\n") }
        result.uncited.forEach { append("- Never cited: [$it]\n") }
        append("\nWrite the whole merged answer again with these fixed. Copy missing values, commands, and code exactly from the results. Remove what no result supports.")
    }

    /** 합친 글 끝에 붙일 것. 결과가 없는 조각과, 고쳐도 빠진 원본을 그대로 옮긴 글이다. 없으면 빈 글이다. */
    fun appendix(result: Result, pieces: List<Piece>): String {
        val failed = result.unmentioned.joinToString("") { "\n\n" + tr("[$it] ${pieces[it - 1].title}: 실패해 결과가 없습니다.", "[$it] ${pieces[it - 1].title}: failed, so there is no result.") }
        if (result.lost.isEmpty()) return failed
        val parts = result.lost.map { (number, gone) ->
            "**[$number] ${pieces[number - 1].title}**\n\n" + gone.joinToString("\n\n")
        }
        return "$failed\n\n### " + tr("합치면서 빠진 내용 (원본 그대로)", "Left out while merging (copied from the originals)") + "\n\n" + parts.joinToString("\n\n")
    }

    private const val MAX_LISTED = 60

    private fun cited(text: String): Set<Int> =
        citation.findAll(text).flatMap { it.groupValues[1].split(',') }.mapNotNull { it.trim().toIntOrNull() }.toSet()

    private fun squeeze(text: String) = text.replace(space, " ").trim()

    /** 글 속의 명령. 이름 하나만 적은 것은 다르게 풀어 쓸 수 있어 보지 않는다. */
    private fun commands(line: String) = inlineCode.findAll(line).map { it.groupValues[1] }.filter { ' ' in it.trim() }.toList()

    /** 안에 든 것보다 긴 펜스로 감싼다. */
    private fun fenced(code: Segment.Code): String {
        val longest = Regex("`{3,64}").findAll(code.code).maxOfOrNull { it.value.length } ?: 2
        val fence = "`".repeat(longest + 1)
        return "$fence${code.language}\n${code.code}\n$fence"
    }

    private fun values(text: String): List<Value> = buildList {
        text.lines().forEach { line ->
            val body = line.replace(listMark, "").replace(citation, " ")
            named.findAll(body).forEach { add(Value(if (it.value.startsWith("CVE", true)) it.value.uppercase() else it.value, it.value, exact = true, rare = true)) }
            val unnamed = body.replace(named, " ")
            hash.findAll(unnamed).forEach { add(Value(it.value.lowercase(), it.value, exact = true, rare = true)) }
            val rest = unnamed.replace(hash, " ")
            numeric.findAll(rest).forEach { found ->
                // 2024-12-01이나 x86-64처럼 이름과 날짜의 뒷부분은 값이 아니다.
                val before = found.range.first
                if (before >= 2 && rest[before - 1] == '-' && rest[before - 2].isDigit()) return@forEach
                numbers(found.value).forEach(::add)
            }
        }
    }

    /** 숫자로 시작하는 덩어리 하나에 든 값 */
    private fun numbers(token: String): List<Value> {
        hex.find(token)?.let { found ->
            val digits = found.groupValues[1].trimStart('0').lowercase()
            val small = if (digits.length <= 16) digits.ifEmpty { "0" }.toULong(16) else null
            return listOf(Value(small?.toString() ?: digits, found.value, exact = true, rare = digits.length >= 3))
        }
        if (token.length > 1 && token[1] in "xX") return emptyList()
        grouped.find(token)?.let { found ->
            if (!unit.matches(token.substring(found.value.length))) return emptyList()
            return listOf(Value(found.value.replace(",", "").trimStart('0').ifEmpty { "0" }, found.value, exact = true, rare = true))
        }
        return token.split(',').mapNotNull { part ->
            val found = plain.find(part)?.value ?: return@mapNotNull null
            if (!unit.matches(part.substring(found.length))) return@mapNotNull null
            val key = if ('.' in found) found else found.trimStart('0').ifEmpty { "0" }
            val precise = '.' in found
            Value(key, found, exact = precise || key.length >= 2, rare = precise || key.length >= 3)
        }
    }
}
