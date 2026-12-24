package com.nodus.app.state

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nodus.app.Alert
import com.nodus.app.data.Attachment
import com.nodus.app.data.AttachmentStore
import com.nodus.app.data.ChatMessage
import com.nodus.app.data.ChatSession
import com.nodus.app.data.Drafts
import com.nodus.app.data.TextScanner
import com.nodus.app.logic.RepoLink
import com.nodus.app.plural
import com.nodus.app.tr
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

/** 입력창에 쓰던 글과 아직 보내지 않은 첨부 파일. */
class ComposerState(
    private val scope: CoroutineScope,
    private val files: AttachmentStore,
    private val scanner: TextScanner,
    private val chats: Conversations,
    private val alert: (Alert) -> Unit,
    private val toast: (String) -> Unit,
) {
    var input by mutableStateOf("")
    var pending by mutableStateOf<List<Attachment>>(emptyList())
        private set
    var attaching by mutableStateOf(false)
        private set

    /** 사진에서 글자를 읽는 중인지. 끝나면 입력창이 바뀌므로 그동안 보내지 않는다. */
    var scanning by mutableStateOf(false)
        private set
    private var reading: Job? = null
    val preparing: Boolean get() = attaching || scanning

    /** 마지막으로 되돌아간 메시지의 글과 첨부 */
    private var restored: Pair<String, List<Attachment>>? = null

    /** 쓰던 글은 지우지 않고 그 뒤에 붙인다. */
    fun addText(text: String, separator: String = "\n\n") {
        input = if (input.isBlank()) text else input.trimEnd() + separator + text
    }

    /** 보낸 글과 첨부를 입력창에서 뺀다. 보내기 전에 확인하는 사이 다른 앱에서 공유한 것은 남긴다. */
    fun clearSent(text: String = input, files: List<Attachment> = pending) {
        input = input.trim().removePrefix(text.trim()).trim()
        pending = pending.filter { file -> files.none { it.id == file.id } }
    }

    /** 쓰던 글과 첨부를 버린다. 파일은 [deleteUnused]로 지워야 한다. */
    fun discard(): List<Attachment> {
        val unsent = pending
        clearSent()
        restored = null
        return unsent
    }

    fun restore(saved: Drafts) {
        // 카메라에서 돌아오는 사이 앱이 다시 시작됐다면 인식한 글이 먼저 들어와 있을 수 있다.
        input = listOf(saved.input, input).filter { it.isNotEmpty() }.joinToString("\n")
        // 갈래로 불러온 첨부는 원래 대화에도 있으므로, 이미 보낸 적이 있는지는 따지지 않는다.
        pending = saved.pending.filter(files::exists) + pending
    }

    /** 되돌아간 메시지의 글과 첨부를 입력창에 넣는다. */
    fun takeBack(message: ChatMessage) {
        val text = message.original.ifEmpty { message.content }
        // 연달아 되돌아갈 때는 앞서 불러온 글을 바꾸고, 직접 쓰던 글은 뒤에 남긴다.
        val last = restored
        val typed = if (input.isBlank() || input == last?.first) "" else input
        val own = pending.filter { file -> last == null || last.second.none { it.id == file.id } }
        input = if (typed.isEmpty()) text else "$text\n\n$typed"
        pending = (message.attachments + own).distinctBy { it.id }
        restored = text to message.attachments
    }

    // ---- 첨부 ----

    fun attach(uris: List<Uri>) {
        if (uris.isEmpty() || attaching) return
        attaching = true
        val from = chats.current
        reading = scope.launch {
            try {
                uris.forEach { uri ->
                    // 파일을 맡은 앱이 답하지 않으면 읽기를 멈출 방법이 없다. 따로 읽게 두어 취소하면 기다리지 않게 한다.
                    val file = scope.async { files.import(uri) }
                    val added = try {
                        file.await()
                    } catch (e: CancellationException) {
                        scope.launch { runCatching { files.delete(listOf(file.await())) } }
                        throw e
                    }
                    // 읽는 사이 목록이 바뀔 수 있어 다 읽은 뒤의 목록에 더한다.
                    if (leftTemporary(from)) return@launch files.delete(listOf(added))
                    pending = pending + added
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                alert(Alert(e.message ?: tr("파일을 읽지 못했습니다.", "Could not read the file.")))
            } finally {
                attaching = false
            }
        }
    }

    /** 오래 걸리는 파일을 기다리지 않는다. 이미 읽은 파일은 남긴다. */
    fun cancelAttach() {
        reading?.cancel()
    }

    /** 앱 안의 글을 파일로 첨부한다. 같은 저장소 파일을 다시 고르면 최신 내용으로 바꾼다. */
    fun attachText(name: String, text: String, link: RepoLink?, onDone: () -> Unit) {
        if (attaching) return
        attaching = true
        val from = chats.current
        scope.launch {
            try {
                val added = files.import(name, text, link)
                if (leftTemporary(from)) return@launch files.delete(listOf(added))
                val old = pending.filter { link != null && it.repoPath == link.path }
                pending = pending - old.toSet() + added
                deleteUnused(old)
                onDone()
            } catch (e: IOException) {
                alert(Alert(e.message ?: tr("파일을 첨부하지 못했습니다.", "Could not attach the file.")))
            } finally {
                attaching = false
            }
        }
    }

    fun detach(attachment: Attachment) {
        pending = pending - attachment
        deleteUnused(listOf(attachment))
    }

    /** 분기한 대화들은 첨부 파일을 함께 쓰므로 아무 데서도 쓰지 않을 때만 지운다. */
    fun deleteUnused(attachments: List<Attachment>) {
        val used = chats.attachmentIds + pending.map { it.id }
        files.delete(attachments.filter { it.id !in used })
    }

    // ---- OCR ----

    fun cameraTarget(): Uri = scanner.cameraTarget()

    fun cancelPhoto() = scanner.deletePhoto()

    /** 사진은 기기 안에서만 처리하고 읽은 글자만 입력창에 넣는다. */
    fun scanText(uri: Uri, captured: Boolean) {
        if (scanning) return
        scanning = true
        val from = chats.current
        scope.launch {
            try {
                val text = scanner.scan(uri)
                if (leftTemporary(from)) return@launch
                if (text.isBlank()) {
                    alert(Alert(tr(
                        "사진에서 글자를 찾지 못했습니다. 가까이에서 수평을 맞춰 다시 촬영하세요.",
                        "No text was found in the photo. Move closer, hold the phone level, and try again.",
                    )))
                } else {
                    addText(text, separator = "\n")
                    toast(tr(
                        "${text.lines().size}줄 인식 완료 · 0과 O, 1과 l은 확인하세요.",
                        "${plural(text.lines().size, "line")} recognized · check 0 vs O and 1 vs l.",
                    ))
                }
            } catch (e: IOException) {
                alert(Alert(e.message ?: tr("사진을 읽지 못했습니다.", "Could not read the photo.")))
            } finally {
                scanning = false
                if (captured) scanner.deletePhoto()
            }
        }
    }

    /** 파일을 읽는 사이 임시 대화를 벗어났는지. 그랬다면 읽은 내용도 버린다. */
    private fun leftTemporary(from: ChatSession) = from.temporary && chats.currentId != from.id
}
