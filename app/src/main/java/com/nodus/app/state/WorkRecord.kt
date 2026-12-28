package com.nodus.app.state

import com.nodus.app.data.ChatMessage
import com.nodus.app.data.Parallel
import com.nodus.app.data.Role
import com.nodus.app.logic.TokenBudget

/**
 * 대화에 적힌 병렬 작업 하나. 작업을 맡은 클래스들은 이것으로만 읽고 바꾼다.
 * 여러 코루틴이 번갈아 바꾸므로, 읽어 둔 값을 고쳐 넣지 말고 [change]에서 그때의 값을 고친다.
 * @property messageId 작업이 적힌 답변의 ID
 */
class WorkRecord(private val chats: Conversations, private val config: SettingsState, private val sessionId: String, val messageId: String) {
    /** 지금의 기록. 대화가 지워졌으면 null이다. */
    fun read(): Parallel? = chats.messages(sessionId).firstOrNull { it.id == messageId }?.parallel

    fun change(edit: (Parallel) -> Parallel) = changeMessage { it.copy(parallel = it.parallel?.let(edit)) }

    fun changeMessage(edit: (ChatMessage) -> ChatMessage) = chats.replaceMessage(sessionId, messageId, edit)

    /** 앱이 종료돼도 남도록 파일에 적는다. */
    fun persist() = chats.persist(sessionId)

    /** 병렬 작업을 시킨 요청까지의 대화 */
    fun asked(): List<ChatMessage> {
        val messages = chats.messages(sessionId)
        val before = messages.takeWhile { it.id != messageId }
        return before.take(before.indexOfLast { it.role == Role.USER } + 1)
    }

    // ---- 쓴 것 세기 ----

    fun countRequest() = change { it.copy(requests = it.requests + 1) }

    fun countTokens(answer: ChatMessage, request: ModelCall.Request) = change { it.copy(tokens = it.tokens + spentTokens(answer, request)) }

    /** 응답에 없던 요금을 나중에 알아냈을 때 적는다. 그사이 대화에서 자리가 바뀌었을 수 있어 ID로 찾는다. */
    fun late(id: String, cost: Double) = chats.replaceEverywhere(id) { it.plusCost(cost) }

    // ---- 토큰 한도 ----

    /** 요청을 하나 더 보내면 마무리할 몫이 모자라는지. 도는 동안 설정에서 한도를 바꾸면 그때부터 바꾼 값으로 본다. */
    fun tight(next: Int, running: Collection<Int>? = null): Boolean {
        val work = read() ?: return false
        return TokenBudget.isTight(work, config.settings.parallelTokens, next, running ?: work.pieces.indices.filter { work.pieces[it].started && !work.pieces[it].done })
    }

    /** 토큰 한도 때문에 하지 못한 일이 있다고 적는다. */
    fun cap() = change { it.copy(capped = true) }

    /** 조각을 시작하지 않고 이유를 적는다. */
    fun refuse(index: Int, reason: String) = change { work ->
        work.copy(pieces = work.pieces.mapIndexed { i, piece -> if (i == index) piece.copy(done = true, answer = piece.answer.copy(error = reason)) else piece })
    }
}

/** 호출 하나에 든 토큰 */
internal fun spentTokens(answer: ChatMessage, request: ModelCall.Request) = TokenBudget.of(answer) { request.history.sumOf(::messageTokens) }

/** 요금은 늘기만 하므로, 적어 둔 것과 새로 적을 것 중 큰 쪽에 뒤늦게 알아낸 것까지 들어 있다. */
internal fun fullCost(saved: ChatMessage, new: ChatMessage): Double? = listOfNotNull(saved.cost, new.cost).maxOrNull()

internal fun secondsSince(start: Long) = (System.nanoTime() - start) / 1e9
