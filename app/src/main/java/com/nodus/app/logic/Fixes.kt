package com.nodus.app.logic

import com.google.gson.JsonObject
import com.nodus.app.data.Asset
import com.nodus.app.data.Correction
import com.nodus.app.data.Correction.Kind
import com.nodus.app.data.Parallel
import com.nodus.app.data.Piece
import com.nodus.app.data.Role

/**
 * Planner가 결과들을 종합하다 틀린 정보를 바로잡는 일.
 * Planner도 틀릴 수 있으므로, 끝난 조각을 근거로 들고 고친 값이 그 조각의 결과나 출력, 또는 고치는 글에 있을 때만 받아들인다.
 */
object Fixes {
    /** Planner의 지시에 넣는 규칙 */
    const val RULE =
        "- When finished tasks show that a reported fact, a finding, a task's result, or a line about the server is wrong, correct it in \"fix\". Name it by \"fact\", \"finding\", or \"task\" with its number, or by \"asset\" with its kind and name as shown. " +
            "Put the right statement in \"text\", or leave it empty to withdraw the claim, and put the numbers of the finished tasks that prove it in \"evidence\". " +
            "The app rejects a fix whose values are not in those tasks' results. If nothing proves it yet, add a task that checks it instead. All workers get your fixes and the final answer follows them."

    const val FORMAT = "\"fix\":[{\"fact\":2,\"text\":\"the right statement\",\"evidence\":[4]}]"

    private const val MAX_TEXT = 400
    private const val MAX_WRONG = 200

    /** [kind]의 [place]번째 것을 고친 기록. 여러 번 고쳤으면 마지막 것이다. */
    fun of(fixes: List<Correction>, kind: Kind, place: Int): Correction? = fixes.lastOrNull { it.kind == kind && it.place == place }

    /** Planner의 대답 하나에 든 정정 하나를 읽는다. 가리키는 것이 없거나 근거가 모자라면 null이다. */
    fun read(o: JsonObject, work: Parallel, assets: List<Asset>, places: (JsonObject, String) -> List<Int>?): Correction? {
        val (kind, place, wrong) = target(o, work, assets) ?: return null
        val text = (o.get("text")?.takeIf { it.isJsonPrimitive }?.asString ?: return null).let(::oneLine).take(MAX_TEXT)
        val evidence = places(o, "evidence").orEmpty().distinct().filter { i ->
            work.pieces.getOrNull(i)?.ok == true && !(kind == Kind.TASK && i == place) && !Evidence.discredited(work, i)
        }
        if (evidence.isEmpty() || MergeCheck.invented(text, evidence.flatMap { seen(work.pieces[it]) } + wrong + if (kind == Kind.TASK) work.pieces[place].answer.content else "").isNotEmpty()) return null
        val fix = Correction(kind, place, oneLine(wrong).take(MAX_WRONG), text, evidence)
        val same = work.fixes.lastOrNull { it.kind == kind && it.place == place && it.wrong == fix.wrong }
        return fix.takeIf { same?.text != text }
    }

    private fun target(o: JsonObject, work: Parallel, assets: List<Asset>): Triple<Kind, Int, String>? {
        fun place(key: String) = o.get(key)?.takeIf { it.isJsonPrimitive }?.asString?.trim()?.trimStart('F', 'f', '#')?.toIntOrNull()?.minus(1)
        place("fact")?.let { i -> return work.facts.getOrNull(i)?.let { Triple(Kind.FACT, i, it.text) } }
        place("finding")?.let { i -> return work.findings.getOrNull(i)?.let { Triple(Kind.FINDING, i, it.text) } }
        place("task")?.let { i -> return work.pieces.getOrNull(i)?.takeIf { it.ok }?.let { Triple(Kind.TASK, i, it.title) } }
        val name = o.get("asset")?.takeIf { it.isJsonPrimitive }?.asString?.trim() ?: return null
        return assets.firstOrNull { Evidence.label(it).equals(name, ignoreCase = true) }?.let { Triple(Kind.ASSET, -1, Evidence.label(it)) }
    }

    /** 그 조각이 답하고 본 것. 스스로 적은 명령은 근거가 아니다. */
    private fun seen(piece: Piece): List<String> =
        piece.turns.filter { it.role == Role.NOTICE && it.content.startsWith(Ssh.PREFIX) }.map { Ssh.split(it.content).second } + piece.answer.content

    /** 고친 것을 알리는 글. 모델에 보내는 글이라 영어다. */
    fun lines(fixes: List<Correction>): String = fixes.joinToString("") { fix ->
        val what = when (fix.kind) {
            Kind.FACT -> "Reported fact \"${fix.wrong}\""
            Kind.FINDING -> "Finding \"${fix.wrong}\""
            Kind.TASK -> "Part of the result of task ${fix.place + 1}, ${fix.wrong},"
            Kind.ASSET -> "What was known about \"${fix.wrong}\""
        }
        "- $what is wrong. ${if (fix.text.isEmpty()) "It is withdrawn." else "Right: ${fix.text}"} (shown by task ${fix.evidence.joinToString { "${it + 1}" }})\n"
    }

    /** 같은 것을 여러 번 고쳤으면 마지막 것만 남긴다. */
    fun latest(fixes: List<Correction>): List<Correction> = fixes.reversed().distinctBy { Triple(it.kind, it.place, if (it.place < 0) it.wrong else "") }.reversed()

    private fun oneLine(text: String) = text.replace(Regex("\\s+"), " ").trim()
}
