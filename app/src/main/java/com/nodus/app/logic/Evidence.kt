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
            "FINDING: one sentence with the exact value and place | EVIDENCE: one line copied exactly from a command's output | ASSET: kind and name of the server part it is about. " +
            "The app compares the evidence with your real output, so never retype it from memory or print it yourself. " +
            "Report the parts of the server you come to know, one line each: ASSET: kind | name | kind and name of what it belongs to | short note. For example: ASSET: port | 80/tcp | service nginx | open to all addresses. " +
            "Record the server's entry points the way an attacker sees the attack surface: a port reachable beyond localhost, a web path or parameter, a login or an upload point. In the note say how exposed it is, such as which addresses can reach it. "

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

    /** 한 줄을, 무엇에 대한 것인지 밝힌 부분을 뺀 글과 그 이름으로 나눈다. 밝히지 않았으면 이름이 비어 있다. */
    fun anchor(line: String): Pair<String, String> {
        val mark = anchorMark.find(line) ?: return line to ""
        val end = line.indexOf('|', mark.range.last + 1).let { if (it < 0) line.length else it }
        return line.removeRange(mark.range.first, end).trimEnd('|', ' ', '*') to clean(line.substring(mark.range.last + 1, end), MAX_NAME)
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
        val (line, asset) = anchor(match.groupValues[1])
        val parts = line.split(evidence, limit = 2)
        val text = clean(parts[0], MAX_TEXT).trimEnd('|', ' ')
        val quote = quoted(parts.getOrNull(1))
        if (text.isEmpty()) null else Finding(piece, text, quote, supports(quote, turns), asset = asset)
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
            if (!supports(quoted(anchor(match.groupValues[3]).first.split(evidence, limit = 2).getOrNull(1)), turns)) continue
            all[place] = all[place].copy(verdict = Verdict.valueOf(match.groupValues[2]))
        }
        return all
    }

    /**
     * 답변에 적힌 서버의 구성. 다음 작업에도 보내므로 비밀로 보이는 값을 가린다.
     * 발견과 사실은 앱이 확인하고 적는 것이라, 모델이 그 종류로 적은 것은 받지 않는다.
     */
    fun assets(answer: String, now: Long): List<Asset> = lines(assetLine, Secrets.mask(answer)).mapNotNull { match ->
        val parts = match.groupValues[1].split('|').map { clean(it, MAX_NAME) }
        if (parts.size < 2 || parts[0].isEmpty() || parts[1].isEmpty() || parts[0].lowercase() in NOTES) null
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
        finding.verdict == Verdict.CONFIRMED -> CONFIRMED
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

    /** 자산이 아니라 자산에 대해 알아낸 것의 종류 */
    const val FINDING = "finding"
    const val FACT = "fact"
    private val NOTES = setOf(FINDING, FACT)

    /** 앱이 발견과 사실에 적는 상태. 모델에 보내는 글이라 영어다. */
    const val CONFIRMED = "confirmed by a separate re-check"
    const val SEEN = "seen in real output, not re-checked"
    const val REPORTED = "reported by a worker, not checked"

    /** [old]에 [new]를 더한다. 종류와 이름이 같으면 나중 것으로 바꾼다. 최근 것이 앞이다. [max]를 넘으면 [fit]으로 남길 것을 고른다. */
    fun merge(old: List<Asset>, new: List<Asset>, max: Int): List<Asset> {
        fun key(asset: Asset) = asset.kind.lowercase() to asset.name.lowercase()
        val before = old.associateBy(::key)
        val fresh = new.reversed().distinctBy(::key).map { asset ->
            val known = before[key(asset)] ?: return@map asset
            asset.copy(parent = asset.parent.ifEmpty { known.parent }, note = asset.note.ifEmpty { known.note })
        }
        val all = (fresh + old).distinctBy(::key)
        if (all.size <= max) return all
        val kept = fit(all, max, max / KEPT_SHARE) { 1 }
        return all.filter(kept::contains)
    }

    /**
     * [max] 안에 들어갈 것을 고른다. 자산, 발견, 사실의 순서로, 저마다 최근 것부터 담는다.
     * 자산이 많아도 알아낸 것이 밀려나지 않게 발견과 사실에는 저마다 [reserved]만큼을 먼저 준다. 남은 자리는 자산이 쓴다.
     */
    private fun fit(assets: List<Asset>, max: Int, reserved: Int, size: (Asset) -> Int): Set<Asset> {
        val kept = mutableSetOf<Asset>()
        var left = max
        fun fill(from: List<Asset>, limit: Int) {
            var room = minOf(limit, left)
            from.forEach {
                if (it in kept || size(it) > room) return@forEach
                kept += it
                room -= size(it)
                left -= size(it)
            }
        }
        listOf(FINDING, FACT).forEach { kind -> fill(assets.filter { it.kind == kind }, reserved) }
        fill(assets.sortedBy(::rank), left)
        return kept
    }

    /** 지도에 남길 때와 Planner에게 보일 때, 발견과 사실에 저마다 먼저 주는 몫 */
    private const val KEPT_SHARE = 6
    private const val SHOWN_SHARE = 4

    /** 다 보이지 못했다고 알리는 줄에 남겨 두는 글자 수. 지도가 아주 짧으면 알리지 않는다. */
    private const val OMITTED_ROOM = 100

    private fun rank(asset: Asset) = when (asset.kind) {
        FACT -> 2
        FINDING -> 1
        else -> 0
    }

    /** 지도에서 Planner가 고친 것을 바꾸고, 거둬들인 것을 뺀다. */
    fun correct(assets: List<Asset>, fixes: List<Correction>): List<Asset> = assets.mapNotNull { asset ->
        val fix = fixes.lastOrNull { it.kind == Correction.Kind.ASSET && it.wrong.equals(label(asset), ignoreCase = true) } ?: return@mapNotNull asset
        if (fix.text.isEmpty()) null else asset.copy(note = fix.text.take(MAX_NAME))
    }

    /**
     * 지도에 남길 발견과 사실. 비밀로 보이는 값은 가린다.
     * 발견은 근거가 실제 출력에 있었던 것만, 사실은 [assets]에 있는 것에 대한 것만 남긴다. 나머지 사실은 작업 안에서만 쓰는 메모다.
     */
    fun anchored(work: Parallel, assets: List<Asset>, now: Long): List<Asset> {
        val facts = work.facts.indices.filter { Fixes.of(work.fixes, Correction.Kind.FACT, it) == null }.mapNotNull { i ->
            find(work.facts[i].asset, assets)?.let { Asset(FACT, noteName(work.facts[i].text), label(it), REPORTED, now) }
        }
        val findings = work.findings.indices.filter { holds(work, it) }.map { i ->
            val finding = work.findings[i]
            val place = find(finding.asset, assets) ?: mentioned(finding, assets)
            Asset(FINDING, noteName(finding.text), place?.let(::label).orEmpty(), if (finding.verdict == Verdict.CONFIRMED) CONFIRMED else SEEN, now)
        }
        // Planner가 지도에서 거둬들인 것을 되살리지 않는다.
        return correct(facts + findings, work.fixes)
    }

    /** 이번 작업에서 틀린 것으로 드러나 지도에서 뺄 발견과 사실 */
    fun disproved(work: Parallel): List<Correction> =
        (work.findings.indices.filter { wrong(work, it) }.map { "$FINDING ${noteName(work.findings[it].text)}" } +
            work.facts.indices.filter { Fixes.of(work.fixes, Correction.Kind.FACT, it) != null }.map { "$FACT ${noteName(work.facts[it].text)}" })
            .map { Correction(Correction.Kind.ASSET, wrong = it) }

    /** 자산 하나를 두고 어느 조각이 무엇이라고 적었는지. 나중에 적은 것이 뒤다. */
    data class Report(val piece: Int, val name: String, val note: String)

    /** [piece]가 알린 것을 더한다. 같은 조각이 고쳐 적은 것이면 나중 말만 남긴다. */
    fun report(reports: Map<String, List<Report>>, piece: Int, assets: List<Asset>): Map<String, List<Report>> = assets.filter { it.note.isNotEmpty() }.fold(reports) { all, asset ->
        val name = label(asset)
        val key = name.lowercase()
        all + (key to all[key].orEmpty().filter { it.piece != piece } + Report(piece, name, asset.note))
    }

    /** Planner가 바로잡은 자산은 더 묻지 않는다. */
    fun settled(reports: Map<String, List<Report>>, fixes: List<Correction>): Map<String, List<Report>> =
        reports - fixes.filter { it.kind == Correction.Kind.ASSET }.map { it.wrong.lowercase() }.toSet()

    /** 마지막에 적은 말이 다른 조각의 말과 다르고, 편드는 조각도 없는 자산들. Planner에게 보낼 줄이다. */
    fun clashes(reports: Map<String, List<Report>>): List<String> = reports.values.mapNotNull { said ->
        val last = said.lastOrNull() ?: return@mapNotNull null
        val others = said.filter { it.piece != last.piece }
        val other = others.lastOrNull() ?: return@mapNotNull null
        if (others.any { agree(it.note, last.note) }) null
        else "- ${last.name}: task ${other.piece + 1} said \"${other.note}\"; task ${last.piece + 1} later said \"${last.note}\"\n"
    }.takeLast(MAX_CLASHES)

    /** 한쪽이 다른 쪽을 더 자세히 적은 것이면 같은 말로 본다. */
    private fun agree(a: String, b: String): Boolean {
        fun words(text: String) = text.lowercase().split(Regex("[^\\p{L}\\p{N}._/-]+")).filter { it.isNotEmpty() }.toSet()
        val (x, y) = words(a) to words(b)
        return x.containsAll(y) || y.containsAll(x)
    }

    /** 전에 한 작업이 남긴 것. 이번 작업의 발견과 사실은 Planner에게 따로 보내므로 뺀다. */
    fun earlier(assets: List<Asset>, work: Parallel): List<Asset> {
        val own = work.findings.mapTo(mutableSetOf()) { FINDING to noteName(it.text) }
        work.facts.mapTo(own) { FACT to noteName(it.text) }
        return assets.filter { it.kind to it.name !in own }
    }

    private fun noteName(text: String) = clean(Secrets.mask(text), MAX_NAME)

    /** [name]이 가리키는 자산. 종류까지 맞는 것을 먼저 찾고, 없으면 이름만 같은 것을 찾는다. */
    private fun find(name: String, assets: List<Asset>): Asset? {
        if (name.isEmpty()) return null
        val parts = assets.filter { it.kind !in NOTES }
        return parts.firstOrNull { label(it).equals(name, ignoreCase = true) } ?: parts.firstOrNull { it.name.equals(name, ignoreCase = true) }
    }

    /** 발견이나 그 근거에 이름이 나오는 자산. 여럿이면 이름이 가장 긴 것이다. */
    private fun mentioned(finding: Finding, assets: List<Asset>): Asset? =
        assets.filter { it.kind !in NOTES && it.name.length >= MIN_NAME && (mentions(finding.text, it.name) || mentions(finding.quote, it.name)) }.maxByOrNull { it.name.length }

    /** 8080/tcp에 든 80/tcp처럼 다른 이름의 일부인 것은 세지 않는다. 한글은 조사일 수 있어 붙어 있어도 된다. */
    private fun mentions(text: String, name: String): Boolean {
        fun joined(at: Int) = text.getOrNull(at)?.let { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' } == true
        return generateSequence(text.indexOf(name, ignoreCase = true)) { text.indexOf(name, it + 1, ignoreCase = true) }
            .takeWhile { it >= 0 }.any { !joined(it - 1) && !joined(it + name.length) }
    }

    private fun wrong(work: Parallel, i: Int) = work.findings[i].verdict == Verdict.REFUTED || Fixes.of(work.fixes, Correction.Kind.FINDING, i) != null

    private fun holds(work: Parallel, i: Int) = !wrong(work, i) && (work.findings[i].proven || work.findings[i].verdict == Verdict.CONFIRMED)

    /** 이보다 짧은 이름은 다른 말의 일부일 수 있어 잇지 않는다. */
    private const val MIN_NAME = 3
    private const val MAX_CLASHES = 10

    /** Planner가 지도의 것을 가리킬 때 쓰는 이름 */
    fun label(asset: Asset) = "${asset.kind} ${asset.name}"

    /** Planner에게 보여 줄 지도. 자산, 발견, 사실의 순서로 [max]자까지 담고, 다 담지 못하면 빠진 수를 알린다. */
    fun map(assets: List<Asset>, max: Int): String {
        val sorted = assets.sortedBy(::rank)
        if (sorted.sumOf { mapLine(it).length } <= max) return sorted.joinToString("", transform = ::mapLine)
        val room = if (max < OMITTED_ROOM * 10) 0 else OMITTED_ROOM
        val shown = fit(assets, max - room, (max - room) / SHOWN_SHARE) { mapLine(it).length }
        val (kept, omitted) = sorted.partition(shown::contains)
        val counts = omitted.groupingBy(::rank).eachCount()
        val note = if (room == 0) "" else "(not shown, no room: ${counts[0] ?: 0} parts, ${counts[1] ?: 0} findings, ${counts[2] ?: 0} facts)\n"
        return kept.joinToString("", transform = ::mapLine) + note
    }

    private fun mapLine(asset: Asset) =
        "- ${label(asset)}" + (if (asset.parent.isEmpty()) "" else " (in ${asset.parent})") + (if (asset.note.isEmpty()) "" else ": ${asset.note}") + "\n"

    /** 속한 것의 아래로 들여 쓴 순서. 속한 것이 목록에 없거나 서로를 가리키면 맨 위에 둔다. */
    fun tree(assets: List<Asset>): List<Pair<Int, Asset>> {
        val parts = assets.filter { it.kind !in NOTES }
        val labels = parts.associateBy { label(it).lowercase() }
        val names = parts.groupBy { it.name.lowercase() }
        // 종류까지 적은 것을 먼저 찾는다. 이름만 적었으면 자신이 아닌 것 가운데서 고른다.
        val parents = assets.associateWith { asset ->
            val name = asset.parent.lowercase()
            labels[name]?.takeIf { it != asset } ?: names[name]?.firstOrNull { it != asset }
        }
        val children = assets.groupBy(parents::get)
        val placed = mutableSetOf<Asset>()
        val rows = mutableListOf<Pair<Int, Asset>>()
        fun add(asset: Asset, depth: Int) {
            if (!placed.add(asset)) return
            rows += depth to asset
            children[asset].orEmpty().forEach { add(it, minOf(depth + 1, MAX_DEPTH)) }
        }
        children[null].orEmpty().forEach { add(it, 0) }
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
