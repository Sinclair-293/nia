package com.nodus.app.state

import com.nodus.app.data.Asset
import com.nodus.app.data.Correction
import com.nodus.app.data.Fact
import com.nodus.app.data.Parallel
import com.nodus.app.data.ServerMap
import com.nodus.app.data.SshServer
import com.nodus.app.logic.Evidence
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 도는 병렬 작업 하나가 서버에 대해 알아낸 것. 서버 지도에 남기거나, 남기지 않는 작업이면 끝날 때까지만 들고 있는다.
 * @param shell 조각이 명령을 실행하는 길. 임시 대화의 것이면 지도에 남기지 않는다.
 */
class ServerKnowledge(private val config: SettingsState, private val maps: ServerMap, private val record: WorkRecord, private val shell: WorkerShell) {
    private val server: SshServer get() = shell.server

    /** 알아낸 것을 서버 지도에 남기는지. 도는 동안 설정을 바꾸면 그때부터 바뀐다. */
    private val kept: Boolean get() = shell.record && config.settings.parallelMap

    /** 지도에 남기지 않는 것. 작업이 끝나면 쓰지 않는다. */
    private var scratch = emptyList<Asset>()

    /** 자산마다 어느 조각이 무엇이라고 알렸는지. 서로 다르게 알린 것을 Planner에게 보여 준다. */
    var reports = emptyMap<String, List<Evidence.Report>>()
        private set

    /** [piece]번째 조각이 알린 구성을 적는다. */
    fun learn(piece: Int, assets: List<Asset>) {
        if (kept) maps.add(server, assets) else scratch = Evidence.merge(scratch, assets, ServerMap.MAX)
        reports = Evidence.report(reports, piece, assets)
    }

    /** 지금 서버에 대해 알고 있는 것. 최근 것이 앞이다. */
    fun known(work: Parallel): List<Asset> {
        val all = Evidence.merge(if (config.settings.parallelMap) maps.of(server) else emptyList(), scratch.reversed(), ServerMap.MAX)
        return if (shell.record) all else Evidence.correct(all, work.fixes)
    }

    /** Planner가 바로잡은 것을 알고 있던 것에도 적용한다. */
    suspend fun correct(fixes: List<Correction>) {
        reports = Evidence.settled(reports, fixes)
        if (shell.record) maps.correct(server, fixes)
        scratch = Evidence.correct(scratch, fixes)
        remember()
    }

    /**
     * 지금까지의 발견과 사실을 서버 지도에 적고, 틀린 것으로 드러난 것은 지도에서 뺀다.
     * @param last 마지막 답변에만 있어 [Parallel.facts]에는 없는 사실
     */
    suspend fun remember(last: List<Fact> = emptyList()) {
        if (!kept) return
        while (true) {
            val now = record.read() ?: return
            val known = maps.of(server)
            val (wrong, notes) = withContext(Dispatchers.Default) {
                Evidence.disproved(now) to Evidence.anchored(now.copy(facts = now.facts + last), known, System.currentTimeMillis())
            }
            // 만드는 사이 판정이 나왔으면 틀린 것을 되살릴 수 있으므로 다시 만든다. 여기부터 적을 때까지는 다른 코루틴이 끼어들지 않는다.
            val latest = record.read() ?: return
            if (latest.findings != now.findings || latest.fixes != now.fixes) continue
            maps.correct(server, wrong)
            maps.add(server, notes)
            return
        }
    }
}
