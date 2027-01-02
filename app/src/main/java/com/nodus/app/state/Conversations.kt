package com.nodus.app.state

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nodus.app.data.ChatMessage
import com.nodus.app.data.ChatSession
import com.nodus.app.data.Role
import com.nodus.app.data.SessionStore
import com.nodus.app.logic.Netcat
import com.nodus.app.logic.Pieces
import com.nodus.app.logic.find
import com.nodus.app.logic.makeTitle
import com.nodus.app.tr
import kotlinx.coroutines.flow.StateFlow

/** 갈라진 대화의 제목 뒤에 붙는 표시. 제목은 만들 때의 언어로 남는다. */
private val branchSuffixes = listOf(" (분기)", " (branch)")

private fun suffixOf(title: String) = branchSuffixes.firstOrNull(title::endsWith).orEmpty()

/** 대화 목록과 지금 보고 있는 대화. 임시 대화가 아니면 바뀔 때마다 파일에 저장한다. */
class Conversations(private val store: SessionStore, private val defaultModel: () -> String) {
    /** 최근 수정 순. 아직 메시지가 없는 새 대화는 포함하지 않는다. */
    var list by mutableStateOf<List<ChatSession>>(emptyList())
        private set
    private var draft by mutableStateOf(ChatSession())
    var currentId by mutableStateOf(draft.id)
        private set
    val current: ChatSession by derivedStateOf { find(currentId) ?: draft }

    /** 읽지 못한 대화 파일이 있었는지 */
    val damaged: Boolean get() = store.damaged

    /** 저장하지 못한 대화가 있는지 */
    val unsaved: StateFlow<Boolean> get() = store.unsaved

    fun retrySaving() = store.retry()

    /** 미뤄 둔 저장을 지금 한다. */
    fun flush() = store.flush()

    /** 어느 대화에든 붙어 있는 첨부 파일의 ID */
    val attachmentIds: Set<String>
        get() = (list + draft).flatMap { it.attachments }.map { it.id }.toSet()

    suspend fun load() {
        val loaded = store.loadAll().map(::markInterrupted)
        list = (list + loaded).distinctBy { it.id }.sortedByDescending { it.updatedAt }
    }

    fun find(id: String): ChatSession? = list.firstOrNull { it.id == id }

    fun messages(id: String): List<ChatMessage> = find(id)?.messages.orEmpty()

    fun open(id: String) {
        currentId = id
    }

    /** 아직 목록에 없는 대화를 연다. 첫 메시지를 보내면 목록에 들어간다. */
    fun start(session: ChatSession) {
        draft = session
        currentId = session.id
    }

    fun append(sessionId: String, message: ChatMessage) {
        val base = find(sessionId) ?: draft.takeIf { it.id == sessionId }?.copy(model = defaultModel()) ?: return
        val titled = if (message.role == Role.USER && base.messages.none { it.role == Role.USER }) {
            val suffix = suffixOf(base.title)
            base.copy(title = makeTitle(message.original.ifEmpty { message.content }) + suffix)
        } else {
            base
        }
        moveToFront(titled.copy(messages = titled.messages + message, updatedAt = System.currentTimeMillis()))
        persist(sessionId)
    }

    /** 지금 대화에 앱의 안내를 적는다. AI에게는 보내지 않는다. */
    fun addNotice(text: String) = append(current.id, ChatMessage(role = Role.NOTICE, content = text))

    /** 목록의 맨 앞에 둔다. 아직 목록에 없는 대화면 넣는다. */
    fun moveToFront(session: ChatSession) {
        list = listOf(session) + list.filterNot { it.id == session.id }
    }

    fun update(id: String, change: (ChatSession) -> ChatSession) {
        list = list.map { if (it.id == id) change(it) else it }
        if (draft.id == id && draft.messages.isNotEmpty()) draft = change(draft)
    }

    fun replaceMessage(sessionId: String, messageId: String, change: (ChatMessage) -> ChatMessage) = update(sessionId) { session ->
        session.copy(messages = session.messages.map { it.update(messageId, change) }, updatedAt = System.currentTimeMillis())
    }

    /** 갈래마다 같은 답변이 들어 있을 수 있어 그 답변이 있는 모든 대화에서 바꾼다. */
    fun replaceEverywhere(messageId: String, change: (ChatMessage) -> ChatMessage) {
        (list + draft).filter { s -> s.messages.any { it.has(messageId) } }.forEach { s ->
            replaceMessage(s.id, messageId, change)
            persist(s.id)
        }
    }

    fun persist(id: String) {
        find(id)?.takeIf { !it.temporary }?.let(store::save)
    }

    fun rename(id: String, title: String) {
        val name = title.trim().ifEmpty { return }
        update(id) { it.copy(title = name) }
        persist(id)
    }

    fun togglePin(id: String) {
        update(id) { it.copy(pinned = !it.pinned) }
        persist(id)
    }

    /** 목록에서만 뺀다. 임시 대화처럼 파일이 없을 때 쓴다. */
    fun remove(id: String) {
        list = list.filterNot { it.id == id }
    }

    fun delete(id: String) {
        remove(id)
        store.delete(id)
    }

    /** 백업에서 읽은 대화를 넣는다. ID가 같은 대화는 바뀐다. */
    fun merge(incoming: List<ChatSession>) {
        list = (incoming + list).distinctBy { it.id }.sortedByDescending { it.updatedAt }
        incoming.forEach(store::save)
    }

    /**
     * 지금 대화를 [index]번째 메시지 앞까지로 되돌린다.
     * 뒤에 답변이나 다른 기록이 있으면 원래 대화를 두고 새 갈래를 열고, 잃을 내용이 없으면 그 자리에서 잘라 낸다.
     * @return 원래 대화를 남겨 두고 갈래를 열었는지
     */
    fun branchBefore(index: Int): Boolean {
        val session = current
        val kept = session.messages.take(index)
        val stored = find(session.id) != null
        // 임시 대화는 원래 대화를 남겨 둘 곳이 없으므로 항상 그 자리에서 잘라 낸다.
        val answered = !session.temporary && session.messages.drop(index + 1).any { it.content.isNotBlank() }
        when {
            stored && answered -> start(session.branch(kept))
            kept.isEmpty() -> {
                if (stored) delete(session.id)
                start(session.branch(kept))
            }
            stored -> {
                update(session.id) { it.copy(messages = kept, updatedAt = System.currentTimeMillis()) }
                persist(session.id)
            }
            else -> draft = draft.copy(messages = kept)
        }
        return stored && answered
    }

    private fun ChatSession.branch(kept: List<ChatMessage>) =
        ChatSession(title = title.removeSuffix(suffixOf(title)) + tr(" (분기)", " (branch)"), messages = kept, temporary = temporary)

    /** 생성을 마친 답변에는 토큰 수나 오류가 있다. 내용 없이 거절된 답변만 비용밖에 없을 수 있다. */
    private fun markInterrupted(session: ChatSession) = session.copy(
        messages = session.messages.map {
            if (it.parallel != null) return@map Pieces.settle(it, tr("앱이 종료되어 중단되었습니다.", "Interrupted because the app was closed."))
            if (it.role == Role.ASSISTANT && it.content.isBlank() && it.error == null && it.versions.isNotEmpty()) return@map it.withoutBlank()
            val cut = it.role == Role.ASSISTANT && it.error == null && it.outputTokens == null &&
                (it.cost == null || it.content.isNotBlank())
            val nc = if (it.role == Role.NOTICE) {
                Netcat.interrupted(it.content, tr("오류: 앱이 종료되어 연결 중단", "Error: Connection interrupted because the app was closed"))
            } else {
                null
            }
            when {
                cut -> it.copy(error = tr("앱이 종료되어 답변이 중단되었습니다.", "The app was closed and the answer was interrupted."))
                nc != null -> it.copy(content = nc)
                else -> it
            }
        },
    )
}

/** 답변이 비어 있으면 [shown]이나 마지막 버전을 다시 보인다. 가려 둔 채 두면 다음 질문에 이전 답변이 빠진다. */
internal fun ChatMessage.withoutBlank(shown: String? = null): ChatMessage {
    if (content.isNotBlank() || versions.isEmpty()) return this
    return ChatMessage.of(versions, versions.indexOfFirst { it.id == shown }.takeIf { it >= 0 } ?: versions.lastIndex)
}
