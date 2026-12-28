package com.nodus.app.state

import com.nodus.app.data.ChatMessage
import com.nodus.app.data.Piece
import java.util.UUID
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 조각 하나를 끝까지 실행하고 결과를 기록에 적는다. */
class PieceRunner(private val tools: ParallelTools) {
    /**
     * @param shell 조각이 명령을 스스로 실행할 길. 없으면 답변만 받는다.
     * @param board 다른 조각과 주고받는 곳. Planner가 이끄는 작업에만 있다.
     */
    suspend fun run(record: WorkRecord, index: Int, request: ModelCall.Request, shell: WorkerShell?, board: PieceBoard? = null) {
        val start = System.nanoTime()
        fun change(edit: (Piece) -> Piece) = record.change { work ->
            work.copy(pieces = work.pieces.mapIndexed { i, piece -> if (i == index) edit(piece).copy(seconds = secondsSince(start)) else piece })
        }
        suspend fun send(request: ModelCall.Request): ChatMessage {
            val id = UUID.randomUUID().toString()
            return tools.call.run(id, request, { record.countRequest() }, { record.late(id, it) }) { received -> change { it.copy(answer = received) } }
                .also { record.countTokens(it, request) }
        }
        /** 요청이 몰려 거절당하면, 사용자가 조각에 고른 다른 모델이 이어받는다. 이어서 계획하는 작업에서만 한다. */
        suspend fun ask(request: ModelCall.Request): ChatMessage {
            if (board == null) return send(request)
            fun next(tried: Set<String>): ModelCall.Request? = tools.alternatives(request.model).filter { it !in tried }.firstNotNullOfOrNull { standIn(request, it) }
            var now = if (tools.call.isResting(request.model)) next(setOf(request.model)) ?: request else request
            val tried = mutableSetOf(now.model)
            while (true) {
                val answer = send(now.copy(others = { next(tried) != null }))
                if (answer.error == null || answer.content.isNotBlank() || !tools.call.isResting(now.model)) return answer
                now = next(tried) ?: return answer
                tried += now.model
            }
        }
        change { it.copy(started = true) }
        val answer = if (shell == null) ask(request) else {
            val worker = ShellWorker(tools, request, index, record.messageId, shell, board, ::ask, ::change) { next -> record.tight(next).also { if (it) record.cap() } }
            coroutineScope {
                // 출력이 없는 명령을 기다리는 동안에도 걸린 시간이 멈춰 보이지 않게 한다.
                val clock = launch {
                    while (true) {
                        delay(1000)
                        change { it }
                    }
                }
                try {
                    worker.run(record.read()?.pieces?.getOrNull(index)?.turns.orEmpty()) {
                        record.persist() // 앱이 종료돼도 실행한 명령과 결과는 남긴다.
                    }
                } finally {
                    clock.cancel()
                }
            }
        }
        change { it.copy(answer = answer, done = true) }
        // 앱이 종료돼도 끝난 조각은 남긴다.
        record.persist()
    }

    /** [request]를 [model]이 대신 받을 수 있으면 그 요청. 읽지 못하는 첨부가 있거나 길이나 돈이 모자라면 null이다. */
    private fun standIn(request: ModelCall.Request, model: String): ModelCall.Request? {
        val room = tools.catalog.find(model)?.contextLength?.takeIf { it > 0 }
        if (room != null && request.history.sumOf(::messageTokens) > room * READABLE) return null
        return tools.check.quietPlan(request.history, model, request.settings, request.share)?.let { request.copy(model = model, plan = it) }
    }
}
