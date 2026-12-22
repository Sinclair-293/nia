package com.nodus.app.state

import android.content.ContentResolver
import android.net.Uri
import com.nodus.app.Alert
import com.nodus.app.data.Backup
import com.nodus.app.data.BackupData
import com.nodus.app.logic.readLimited
import com.nodus.app.plural
import com.nodus.app.tr
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MAX_BACKUP_BYTES = 50 * 1024 * 1024

/** 대화와 개인 맞춤을 파일로 내보내고 불러온다. 결과는 알림으로 보여 준다. */
class BackupTool(
    private val scope: CoroutineScope,
    private val resolver: ContentResolver,
    private val config: SettingsState,
    private val chats: Conversations,
    private val composer: ComposerState,
    private val alert: (Alert) -> Unit,
) {
    fun export(uri: Uri, markdown: Boolean) {
        val snapshot = chats.list.filterNot { it.temporary }
        val personal = config.personalization
        report(tr("내보내기", "Export")) {
            withContext(Dispatchers.IO) {
                val text = if (markdown) Backup.exportMarkdown(snapshot) else Backup.exportJson(snapshot, personal)
                val out = resolver.openOutputStream(uri, "wt") ?: throw IOException(tr("파일을 열 수 없습니다.", "Could not open the file."))
                out.use { it.write(text.toByteArray()) }
            }
            tr("대화 ${snapshot.size}개를 내보냈습니다.", "Exported ${plural(snapshot.size, "chat")}.") +
                if (snapshot.none { it.attachments.isNotEmpty() }) "" else tr(
                    " 첨부 파일은 이름만 들어가고 내용은 들어가지 않습니다.",
                    " Attachments are listed by name only; their contents are not included.",
                )
        }
    }

    /** @param locked 답변이나 출력을 받고 있어 바꾸면 안 되는 대화의 ID */
    fun import(uri: Uri, locked: () -> Set<String>) = report(tr("불러오기", "Import")) {
        val data = withContext(Dispatchers.IO) { read(uri) }
        // 같은 대화가 있으면 더 최근에 수정된 쪽을 남긴다. 생성 중인 대화는 건드리지 않는다.
        val existing = chats.list.associateBy { it.id }
        val busy = locked()
        val incoming = data.sessions.distinctBy { it.id }.filter { s ->
            s.id !in busy && (existing[s.id]?.let { it.updatedAt < s.updatedAt } ?: true)
        }
        chats.merge(incoming)
        composer.deleteUnused(incoming.flatMap { existing[it.id]?.attachments.orEmpty() })
        val before = config.personalization
        data.personalization?.let(config::merge)
        // 남이 만든 백업이면 모든 답변에 영향을 주는 지시가 들어 있을 수 있다.
        val changed = if (config.personalization == before) "" else {
            tr(
                "\n\n메모리·맞춤 설정도 추가되었습니다. 모든 답변에 반영되므로 설정의 메모리·맞춤 설정에서 내용을 확인하세요.",
                "\n\nMemory & personalization was also added. It applies to every answer, so review it in Settings under Memory & personalization.",
            )
        }
        tr(
            "대화 ${incoming.size}개를 불러왔습니다. (이미 최신인 ${data.sessions.size - incoming.size}개 제외)$changed",
            "Imported ${plural(incoming.size, "chat")}. (${data.sessions.size - incoming.size} already up to date)$changed",
        )
    }

    private fun read(uri: Uri): BackupData {
        val stream = resolver.openInputStream(uri) ?: throw IOException(tr("파일을 열 수 없습니다.", "Could not open the file."))
        val bytes = stream.use { readLimited(it, MAX_BACKUP_BYTES) }
            ?: throw IOException(tr(
                "파일이 너무 큽니다. 최대 ${MAX_BACKUP_BYTES / 1024 / 1024}MB입니다.",
                "The file is too large. The limit is ${MAX_BACKUP_BYTES / 1024 / 1024} MB.",
            ))
        return Backup.importJson(bytes.toString(Charsets.UTF_8))
    }

    /** [action]이 돌려준 말이나 실패한 이유를 알린다. 파일을 맡은 앱이 어떤 예외든 던질 수 있다. */
    private fun report(what: String, action: suspend () -> String) {
        scope.launch {
            alert(
                try {
                    Alert(action(), isError = false)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Alert(tr("$what 실패: ${e.message}", "$what failed: ${e.message}"))
                },
            )
        }
    }
}
