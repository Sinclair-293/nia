package com.nodus.app.data

import android.content.Context
import android.util.AtomicFile
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 세션 하나를 filesDir/sessions/<id>.json 파일 하나로 저장한다. */
class SessionStore(context: Context) {
    private val dir = File(context.filesDir, "sessions")

    // 화면이 닫혀도 저장이 끝나도록 ViewModel과 분리하고, 병렬도 1로 쓰기 순서를 보장한다.
    private val io = Dispatchers.IO.limitedParallelism(1)
    private val scope = CoroutineScope(SupervisorJob() + io)

    /** 읽지 못한 대화 파일이 있었는지. 그 대화의 첨부 파일이 무엇인지 알 수 없으므로 첨부를 정리하면 안 된다. */
    @Volatile
    var damaged = false
        private set

    suspend fun loadAll(): List<ChatSession> = withContext(io) {
        // 쓰는 도중 종료되면 .bak/.new만 남을 수 있어 원래 이름으로 되돌린 뒤 AtomicFile로 읽는다.
        dir.listFiles().orEmpty()
            .map { it.name.removeSuffix(".bak").removeSuffix(".new") }
            .filter { it.endsWith(".json") }
            .distinct()
            .mapNotNull { name ->
                runCatching { AtomicFile(File(dir, name)).readFully().toString(Charsets.UTF_8) }.getOrNull()
                    ?.let(Backup::decodeSession)
                    .also { if (it == null) damaged = true }
            }
            .distinctBy { it.id }
    }

    fun save(session: ChatSession) {
        scope.launch {
            AtomicFile(File(dir.apply { mkdirs() }, "${session.id}.json")).replaceWith("대화") { Backup.encodeSession(session) }
        }
    }

    fun delete(id: String) {
        scope.launch { AtomicFile(File(dir, "$id.json")).delete() }
    }
}
