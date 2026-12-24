package com.nodus.app.state

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nodus.app.Alert
import com.nodus.app.data.Attachment
import com.nodus.app.data.AttachmentStore
import com.nodus.app.data.ChatMessage
import com.nodus.app.data.Role
import com.nodus.app.logic.SecretKind
import com.nodus.app.logic.Secrets
import com.nodus.app.logic.Ssh
import com.nodus.app.logic.attachedText
import com.nodus.app.tr
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * AI에게 보내기 전에 비밀 값이 있는지 기기 안에서 검사하고, 있으면 멈춰서 묻는다.
 * 대화는 질문할 때마다 처음부터 다시 전송되므로 예전 메시지도 함께 본다. 찾은 값은 어디에도 적지 않는다.
 */
class SecretGuard(
    private val scope: CoroutineScope,
    private val files: AttachmentStore,
    private val chats: Conversations,
    private val composer: ComposerState,
    private val show: (Alert) -> Unit,
) {
    /**
     * 사용자가 고르기를 기다리는 질문
     * @property found 찾은 곳과 거기 있던 종류
     * @property onlyRequest 가려도 대화에 저장된 내용은 그대로이고 이번 요청에서만 가리는지
     */
    class Question internal constructor(
        val found: List<Pair<String, Set<SecretKind>>>,
        val onlyRequest: Boolean = false,
        internal val cancel: () -> Unit = {},
        internal val answer: (mask: Boolean) -> Unit,
    )

    var question by mutableStateOf<Question?>(null)
        private set
    var checking by mutableStateOf(false)
        private set

    /** 그대로 보내기로 한 메시지의 ID. 앱을 다시 열면 다시 묻는다. */
    private val allowed = mutableSetOf<String>()

    /** 검사해서 아무것도 없던 메시지의 ID와 글 */
    private val clean = mutableMapOf<String, String>()

    /** 가린 사본으로 바꿔 보낸 첨부. 보내고 나면 원본을 지운다. */
    private var replaced = emptyList<Attachment>()

    /**
     * 비밀이 없으면 바로, 있으면 사용자가 고른 뒤에 [go]를 부른다. 취소하면 부르지 않는다.
     * @param new 새로 보낼 메시지. [go]에는 고른 대로 가린 것을 넘긴다. 지금 대화의 메시지는 그 자리에서 바꾼다.
     */
    fun check(new: ChatMessage?, go: (ChatMessage?) -> Unit) {
        if (checking || question != null) return
        val sessionId = chats.currentId
        val sent = chats.current.messages.filter { it.role == Role.USER && it.id != new?.id } + listOfNotNull(new)
        val targets = sent.filter { it.id !in allowed && clean[it.id] != it.content }
        checking = true
        scope.launch {
            val found = try {
                // 짧은 글은 바로 끝난다. 파일이나 긴 글은 화면이 멈추지 않게 다른 스레드에서 본다.
                if (targets.any { it.attachments.isNotEmpty() } || targets.sumOf { it.content.length } > SHORT) {
                    withContext(Dispatchers.IO) { targets.map { it to scan(it, placeOf(it, it.id == new?.id)) } }
                } else {
                    targets.map { it to scan(it, placeOf(it, it.id == new?.id)) }
                }
            } finally {
                checking = false
            }
            if (chats.currentId != sessionId) return@launch
            val (bad, good) = found.partition { it.second.isNotEmpty() }
            good.forEach { (message, _) -> clean[message.id] = message.content }
            if (bad.isEmpty()) return@launch go(new)
            question = Question(bad.flatMap { it.second }.distinct()) { mask ->
                question = null
                if (mask) mask(sessionId, bad.map { it.first }, new, go) else {
                    allowed += bad.map { it.first.id }
                    go(new)
                }
            }
        }
    }

    fun answer(question: Question, mask: Boolean) {
        if (this.question === question) question.answer(mask)
    }

    fun cancel() {
        val canceled = question
        question = null
        canceled?.cancel?.invoke()
    }

    /**
     * 대화에 적지 않고 보내는 요청들을 검사한다. 모두 검사한 뒤 한 번만 묻는다.
     * @param requests 화면에 보여 줄 이름과 보낼 메시지
     * @param saved 부른 쪽이 가린 것으로 바꿔 저장하는지
     * @return 보내도 되는 메시지들. 사용자가 취소했거나 가리지 못했으면 null
     */
    suspend fun checkAll(requests: List<Pair<String, ChatMessage>>, saved: Boolean = false): List<ChatMessage>? {
        if (checking || question != null) return null
        val messages = requests.map { it.second }
        checking = true
        val found = try {
            withContext(Dispatchers.IO) { requests.flatMap { (name, message) -> scan(message, name) }.distinct() }
        } finally {
            checking = false
        }
        if (found.isEmpty()) return messages
        val choice = CompletableDeferred<Boolean?>()
        val asked = Question(found, onlyRequest = !saved, cancel = { choice.complete(null) }) { mask ->
            question = null
            choice.complete(mask)
        }
        question = asked
        val mask = try {
            choice.await() ?: return null
        } finally {
            if (question === asked) question = null
        }
        if (!mask) return messages
        checking = true
        return try {
            withContext(Dispatchers.IO) { messages.map { masked(it) } }
        } catch (e: IOException) {
            show(notMasked(e))
            null
        } finally {
            checking = false
        }
    }

    private fun notMasked(e: IOException) = Alert(e.message ?: tr("비밀을 가리지 못해 보내지 않았습니다.", "Nothing was sent because the secrets could not be masked."))

    /** 메시지를 보냈다. 가린 사본만 남기고 원본 첨부를 지운다. */
    fun onSent() {
        composer.deleteUnused(replaced)
        replaced = emptyList()
    }

    private fun mask(sessionId: String, bad: List<ChatMessage>, new: ChatMessage?, go: (ChatMessage?) -> Unit) {
        checking = true
        scope.launch {
            val masked = try {
                withContext(Dispatchers.IO) { bad.associate { it.id to masked(it) } }
            } catch (e: IOException) {
                return@launch show(notMasked(e))
            } finally {
                checking = false
            }
            replaced = bad.flatMap { old -> old.attachments - masked.getValue(old.id).attachments.toSet() }
            masked.values.filter { it.id != new?.id }.forEach { safe -> chats.replaceMessage(sessionId, safe.id) { safe } }
            chats.persist(sessionId)
            if (chats.currentId == sessionId) go(new?.let { masked[it.id] ?: it })
        }
    }

    private fun placeOf(message: ChatMessage, isNew: Boolean) = when {
        message.content.startsWith(Ssh.PREFIX) -> tr("명령과 출력", "Command and output")
        isNew -> tr("보내려는 메시지", "Message to send")
        else -> tr("이 대화의 이전 메시지", "Earlier message in this chat")
    }

    private fun scan(message: ChatMessage, place: String): List<Pair<String, Set<SecretKind>>> = buildList {
        add(place to Secrets.find(message.content))
        message.attachments.forEach { file -> add(tr("첨부 파일 ${file.name}", "Attachment ${file.name}") to text(file)?.let(Secrets::find).orEmpty()) }
    }.filter { it.second.isNotEmpty() }

    private suspend fun masked(message: ChatMessage) = message.copy(
        content = Secrets.mask(message.content),
        original = Secrets.mask(message.original),
        attachments = message.attachments.map { file ->
            val text = text(file)
            // 저장소 파일이라는 표시는 뺀다. 가린 내용이 실수로 저장소에 푸시되지 않게 한다.
            if (text == null || Secrets.find(text).isEmpty()) file else files.import(file.name, Secrets.mask(text), null)
        },
    )

    /** 이미지는 읽을 수 없으므로 검사하지 못한다. */
    private fun text(file: Attachment): String? = if (file.isImage) null else files.read(file)?.let(::attachedText)

    private companion object {
        const val SHORT = 50_000
    }
}
