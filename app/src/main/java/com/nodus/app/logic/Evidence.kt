package com.nodus.app.logic

import com.nodus.app.data.Asset
import com.nodus.app.data.ChatMessage
import com.nodus.app.data.Correction
import com.nodus.app.data.Finding
import com.nodus.app.data.Parallel
import com.nodus.app.data.Piece
import com.nodus.app.data.Role
import com.nodus.app.data.Verdict

/**
 * 명령을 실행하는 Worker가 찾은 것과 그 근거.
 * 모델이 확인했다고 말하는 것만으로는 믿지 않고, 옮겨 적은 근거가 실제 출력에 있는지 앱이 대조한다. 그런 다음 다른 Worker가 직접 다시 확인한다.
 */
object Evidence {
    /** Worker에게 주는 규칙 */
    const val RULE =
        "Report each thing you found that matters for the goals on its own line, once you have seen the output that proves it: " +
            "FINDING: one sentence with the exact value and place | EVIDENCE: one line copied exactly from a command's output | ASSET: the name of the server part it is about. " +
            "The app compares the evidence with your real output, so never retype it from memory or print it yourself. The ASSET part is optional but helps; use the same name you report below. " +
            "Report the parts of the server you come to know, one line each, from the widest to the narrowest so they link up: ASSET: kind | name | what it belongs to | short note. For example: ASSET: service | nginx | | web server, then ASSET: port | 80/tcp | nginx | open to all addresses. "

    /** 재검증하는 Worker에게 맡기는 일의 앞부분 */
    private const val RETEST =
        "Check findings of another worker independently. Assume each may be wrong. For each one, run your own command that would show it to be false if it were false; do not only repeat the claim or read the other worker's files. " +
            "Only read and observe; change nothing on the server. When you have seen the output, answer for each finding on its own line: " +
            "VERDICT: F1 CONFIRMED | EVIDENCE: one line copied exactly from your own command's output. Write REFUTED instead of CONFIRMED when the output contradicts it, and UNCLEAR when you cannot tell. " +
            "Do not report new findings.\n\nFindings:\n"

    private const val MAX_TEXT = 400
    private const val MAX_QUOTE = 300
    private const val MAX_NAME = 120

    /** 이보다 짧은 글은 우연히도 출력에 있을 수 있어 근거로 보지 않는다. */
    private const val MIN_QUOTE = 4

    /** 재검증하는 조각 하나가 맡는 발견의 수 */
    private const val PER_RETEST = 10

    private val fence = Regex("```[\\s\\S]*?(?:```|$)")
    private val findingLine = Regex("(?m)^[ \\t>*-]*FINDING:[ \\t*]*(\\S.*)$")
    private val assetLine = Regex("(?m)^[ \\t>*-]*ASSET:[ \\t*]*(\\S.*)$")
    private val verdictLine = Regex("(?m)^[ \\t>*-]*VERDICT:[ \\t*]*F(\\d{1,4})[ \\t*:]*(CONFIRMED|REFUTED)\\b(.*)$")
    private val evidence = Regex("\\|[ \\t*]*EVIDENCE:[ \\t*]*")
    private val anchorMark = Regex("\\|[ \\t*]*ASSET:[ \\t*]*")

    /** 발견 줄을 본문, 근거, 자산 앵커로 나눈다. EVIDENCE와 ASSET은 어느 순서로 와도 된다. */
    private fun split(line: String): Triple<String, String, String> {
        val anchorAt = anchorMark.find(line)
        val anchor = anchorAt?.let { clean(line.substring(it.range.last + 1).substringBefore('|'), MAX_NAME) }.orEmpty()
        val rest = if (anchorAt == null) line else line.removeRange(anchorAt.range.first, line.indexOf('|', anchorAt.range.last).let { if (it < 0) line.length else it })
        val parts = rest.split(evidence, limit = 2)
        return Triple(clean(parts[0], MAX_TEXT).trimEnd('|', ' '), quoted(parts.getOrNull(1)), anchor)
    }

    // ---- 근거 대조 ----

    /**
     * [quote]가 [turns]에서 실행한 명령의 출력에 있는지. 띄어쓰기만 다른 것은 같게 본다.
     * 명령에도 적혀 있으면 echo처럼 스스로 출력한 것일 수 있으므로 근거로 보지 않는다.
     */
    fun supports(quote: String, turns: List<ChatMessage>): Boolean {
        val wanted = squeeze(quote)
        if (wanted.count { !it.isWhitespace() } < MIN_QUOTE) return false
        return turns.any { turn ->
            if (turn.role != Role.NOTICE || !turn.content.startsWith(Ssh.PREFIX)) return@any false
            val (command, output) = Ssh.split(turn.content)
            wanted in squeeze(output) && wanted !in squeeze(command)
        }
    }

    // ---- Worker의 답변 읽기 ----

    private fun lines(pattern: Regex, answer: String) = pattern.findAll(answer.replace(fence, "\n"))

    private fun quoted(rest: String?) = rest.orEmpty().trim().trim('`', '"', '*', ' ').take(MAX_QUOTE)

    /**
     * 답변에 적힌 발견들
     * @param turns 그 조각이 지금까지 실행한 과정
     */
    fun findings(answer: String, piece: Int, turns: List<ChatMessage>): List<Finding> = lines(findingLine, answer).mapNotNull { match ->
        val (text, quote, anchor) = split(match.groupValues[1])
        if (text.isEmpty()) null else Finding(piece, text, quote, supports(quote, turns), asset = anchor)
    }.toList()

    /** [known]에 [new]를 더한다. 이미 있는 것은, 근거가 이번에 처음 맞았을 때만 바꾼다. */
    fun join(known: List<Finding>, new: List<Finding>): List<Finding> {
        val all = known.toMutableList()
        for (finding in new) {
            val place = all.indexOfFirst { same(it.text) == same(finding.text) }
            if (place < 0) {
                if (all.size < Parallel.MAX_FINDINGS) all += finding
            } else if (finding.proven && !all[place].proven && all[place].piece == finding.piece) all[place] = all[place].copy(quote = finding.quote, proven = true)
        }
        return all
    }

    /** [judged]의 판정 가운데 [ids]의 것만 [known]에 옮긴다. */
    fun judge(known: List<Finding>, judged: List<Finding>, ids: List<Int>): List<Finding> =
        known.mapIndexed { i, finding -> if (i in ids) finding.copy(verdict = judged.getOrNull(i)?.verdict ?: finding.verdict) else finding }

    /** 재검증한 조각의 답변에서 판정을 읽어 [known]에 적는다. 맡은 발견이고 근거가 스스로 실행한 명령의 출력에 있을 때만 받아들인다. */
    fun verdicts(answer: String, piece: Piece, turns: List<ChatMessage>, known: List<Finding>): List<Finding> {
        val all = known.toMutableList()
        for (match in lines(verdictLine, answer)) {
            val place = match.groupValues[1].toInt() - 1
            if (place !in piece.retest || place !in all.indices) continue
            if (!supports(quoted(match.groupValues[3].split(evidence, limit = 2).getOrNull(1)), turns)) continue
            all[place] = all[place].copy(verdict = Verdict.valueOf(match.groupValues[2]))
        }
        return all
    }

    /** 답변에 적힌 서버의 구성. 다음 작업에도 보내므로 비밀로 보이는 값을 가린다. */
    fun assets(answer: String, now: Long): List<Asset> = lines(assetLine, Secrets.mask(answer)).mapNotNull { match ->
        val parts = match.groupValues[1].split('|').map { clean(it, MAX_NAME) }
        if (parts.size < 2 || parts[0].isEmpty() || parts[1].isEmpty()) null
        else Asset(parts[0].lowercase(), parts[1], parts.getOrElse(2) { "" }.takeIf { it != "-" }.orEmpty(), parts.getOrElse(3) { "" }, now)
    }.toList()

    // ---- 재검증 ----

    /** 끝난 조각들이 찾았지만 아직 아무도 다시 확인하지 않는 발견을, 찾은 조각마다 한 묶음씩 준다. */
    fun waiting(work: Parallel): List<List<Int>> {
        val taken = work.pieces.flatMapTo(mutableSetOf()) { it.retest }
        return work.findings.indices.filter { i ->
            val finding = work.findings[i]
            i !in taken && finding.verdict == Verdict.NONE && work.pieces.getOrNull(finding.piece)?.done == true
        }.groupBy { work.findings[it].piece }.values.flatMap { it.chunked(PER_RETEST) }
    }

    /** 발견 [ids]를 다시 확인하는 조각 */
    fun retest(work: Parallel, ids: List<Int>, title: String, model: String): Piece = Piece(
        title = title,
        task = RETEST + ids.joinToString("\n") { i ->
            val finding = work.findings[i]
            "F${i + 1}: ${Secrets.mask(finding.text)}\n" + when {
                finding.quote.isEmpty() -> "  The worker gave no evidence."
                finding.proven -> "  Evidence it gave: ${Secrets.mask(finding.quote)}"
                else -> "  Evidence it gave, which was NOT found in its output: ${Secrets.mask(finding.quote)}"
            }
        },
        model = model,
        retest = ids,
    )

    // ---- 다른 AI에게 알리기 ----

    /** 발견의 상태. 모델에 보내는 글이라 영어다. */
    private fun state(finding: Finding, fix: Correction?) = when {
        fix != null -> if (fix.text.isEmpty()) "WRONG, withdrawn by the planner" else "WRONG, the planner corrected it to: ${fix.text}"
        finding.verdict == Verdict.CONFIRMED -> "confirmed by a separate re-check"
        finding.verdict == Verdict.REFUTED -> "REFUTED by a separate re-check"
        finding.proven -> "evidence found in the real output, not re-checked"
        else -> "UNPROVEN: evidence not found in the real output"
    }

    /** [shown]인 것을 최근 것부터 [max]자까지. 순서는 찾은 대로 둔다. */
    fun list(findings: List<Finding>, max: Int, fixes: List<Correction> = emptyList(), shown: (Int) -> Boolean = { true }): String {
        var left = max
        return findings.withIndex().filter { shown(it.index) }.map { (i, finding) -> "- F${i + 1} [task ${finding.piece + 1}; ${state(finding, Fixes.of(fixes, Correction.Kind.FINDING, i))}] ${finding.text}\n" }
            .takeLastWhile { line -> (left - line.length).also { left = it } >= 0 }.joinToString("")
    }

    /** 그 조각이 찾은 것이 모두 틀린 것으로 드러났는지. 그러면 목표를 이룬 근거로 쓰지 않는다. */
    fun discredited(work: Parallel, piece: Int): Boolean {
        val own = work.findings.indices.filter { work.findings[it].piece == piece }
        return own.isNotEmpty() && own.all { wrong(work, it) }
    }

    /** 틀린 것으로 드러난 근거를 목표에서 뺀다. 남은 근거가 없으면 이룬 것으로 보지 않는다. */
    fun recheckGoals(work: Parallel): Parallel = work.copy(goals = work.goals.map { goal ->
        val left = goal.evidence.filterNot { discredited(work, it) }
        if (left.size == goal.evidence.size) goal else goal.copy(met = goal.met && left.isNotEmpty(), evidence = left)
    })

    // ---- 서버 지도 ----

    /** [old]에 [new]를 더한다. 종류와 이름이 같으면 나중 것으로 바꾼다. 최근 것이 앞이다. */
    fun merge(old: List<Asset>, new: List<Asset>, max: Int): List<Asset> {
        fun key(asset: Asset) = asset.kind.lowercase() to asset.name.lowercase()
        val before = old.associateBy(::key)
        val fresh = new.reversed().distinctBy(::key).map { asset ->
            val known = before[key(asset)] ?: return@map asset
            asset.copy(parent = asset.parent.ifEmpty { known.parent }, note = asset.note.ifEmpty { known.note })
        }
        return (fresh + old).distinctBy(::key).take(max)
    }

    /** 지도에서 Planner가 고친 것을 바꾸고, 거둬들인 것을 뺀다. */
    fun correct(assets: List<Asset>, fixes: List<Correction>): List<Asset> = assets.mapNotNull { asset ->
        val fix = fixes.lastOrNull { it.kind == Correction.Kind.ASSET && it.wrong.equals(label(asset), ignoreCase = true) } ?: return@mapNotNull asset
        if (fix.text.isEmpty()) null else asset.copy(note = fix.text.take(MAX_NAME))
    }

    /**
     * 작업이 끝난 뒤 지도에 남길 발견. 이름이 나오는 것 아래에 둔다.
     * 근거가 실제 출력에 있었던 것만 남기고, 비밀로 보이는 값은 가린다.
     */
    fun anchored(work: Parallel, assets: List<Asset>, now: Long): List<Asset> = work.findings.indices.filter { holds(work, it) }.map { i ->
        val finding = work.findings[i]
        Asset(FINDING, findingName(finding), parentOf(finding, assets), if (finding.verdict == Verdict.CONFIRMED) "confirmed by a separate re-check" else "seen in real output, not re-checked", now)
    }

    /** 이번 작업에서 틀린 것으로 드러나 지도에서 뺄 발견 */
    fun disproved(work: Parallel): List<Correction> = work.findings.indices.filter { wrong(work, it) }
        .map { Correction(Correction.Kind.ASSET, wrong = "$FINDING ${findingName(work.findings[it])}") }

    private fun findingName(finding: Finding) = clean(Secrets.mask(finding.text), MAX_NAME)

    /** 발견이 속한 자산의 이름. Worker가 밝힌 앵커를 먼저 보고, 없으면 본문·근거에 나오는 자산 이름 가운데 가장 긴 것을 쓴다. */
    private fun parentOf(finding: Finding, assets: List<Asset>): String {
        val named = assets.filter { it.kind != FINDING }
        if (finding.asset.isNotEmpty()) named.firstOrNull { it.name.equals(finding.asset, ignoreCase = true) }?.let { return it.name }
        return named.filter { it.name.length >= MIN_NAME && (finding.text.contains(it.name, ignoreCase = true) || finding.quote.contains(it.name, ignoreCase = true)) }
            .maxByOrNull { it.name.length }?.name.orEmpty()
    }

    private fun wrong(work: Parallel, i: Int) = work.findings[i].verdict == Verdict.REFUTED || Fixes.of(work.fixes, Correction.Kind.FINDING, i) != null

    private fun holds(work: Parallel, i: Int) = !wrong(work, i) && (work.findings[i].proven || work.findings[i].verdict == Verdict.CONFIRMED)

    private const val FINDING = "finding"

    /** 이보다 짧은 이름은 다른 말의 일부일 수 있어 잇지 않는다. */
    private const val MIN_NAME = 3

    /** Planner가 지도의 것을 가리킬 때 쓰는 이름 */
    fun label(asset: Asset) = "${asset.kind} ${asset.name}"

    /** Planner에게 보여 줄 지도. 최근 것부터 [max]자까지 담는다. */
    fun map(assets: List<Asset>, max: Int): String {
        var left = max
        return assets.map { asset ->
            "- ${label(asset)}" + (if (asset.parent.isEmpty()) "" else " (in ${asset.parent})") + (if (asset.note.isEmpty()) "" else ": ${asset.note}") + "\n"
        }.takeWhile { line -> (left - line.length).also { left = it } >= 0 }.joinToString("")
    }

    /** 속한 것의 아래로 들여 쓴 순서. 속한 것이 목록에 없거나 서로를 가리키면 맨 위에 둔다. */
    fun tree(assets: List<Asset>): List<Pair<Int, Asset>> {
        val children = assets.groupBy { it.parent.lowercase() }
        val names = assets.mapTo(mutableSetOf()) { it.name.lowercase() }
        val placed = mutableSetOf<Asset>()
        val rows = mutableListOf<Pair<Int, Asset>>()
        fun add(asset: Asset, depth: Int) {
            if (!placed.add(asset)) return
            rows += depth to asset
            children[asset.name.lowercase()].orEmpty().forEach { add(it, minOf(depth + 1, MAX_DEPTH)) }
        }
        assets.filter { it.parent.isEmpty() || it.parent.lowercase() !in names }.forEach { add(it, 0) }
        assets.forEach { add(it, 0) }
        return rows
    }

    private const val MAX_DEPTH = 4

    // ---- 읽기 ----

    /** 서버의 출력에서 온 글일 수 있으므로 한 줄로 만들고 보이지 않는 문자를 뺀다. */
    private fun clean(text: String, max: Int) = squeeze(text.filterNot { it.isISOControl() && !it.isWhitespace() || Character.getType(it) == Character.FORMAT.toInt() }).trim('*', '`', ' ').take(max)

    private fun squeeze(text: String) = text.replace(Regex("\\s+"), " ").trim()

    private fun same(text: String) = text.lowercase().filterNot(Char::isWhitespace)
}
