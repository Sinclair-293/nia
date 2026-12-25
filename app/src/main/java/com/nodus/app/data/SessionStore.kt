package com.nodus.app.data

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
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

    /**
     * 대화마다 마지막으로 시킨 일. 삭제면 [Change.session]이 null이다.
     * 파일 하나에 대화 전체를 쓰므로, 쓰는 사이 같은 대화를 여러 번 저장하라고 하면 마지막 것만 쓴다.
     */
    private val asked = ConcurrentHashMap<String, Change>()

    private class Change(val session: ChatSession?)

    /** 쓰고 나서 쉬는 중인지. 그사이 시킨 저장은 쉬고 나서 한꺼번에 한다. [io]에서만 쓴다. */
    private var resting = false

    /** 저장하지 못한 대화. 다음에 저장할 때 함께 다시 해 본다. [io]에서만 쓴다. */
    private val unwritten = mutableMapOf<String, ChatSession>()
    private val _unsaved = MutableStateFlow(false)

    /** 저장 공간이 없는 것처럼, 저장하지 못한 대화가 남아 있는지 */
    val unsaved: StateFlow<Boolean> get() = _unsaved

    suspend fun loadAll(): List<ChatSession> = withContext(io) {
        follow()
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
        asked[session.id] = Change(session)
        scope.launch {
            if (resting) return@launch
            resting = true
            try {
                while (asked.isNotEmpty()) {
                    val start = System.nanoTime()
                    follow()
                    // 긴 대화를 명령이 끝날 때마다 통째로 다시 쓰면 기기가 쉬지 못한다. 쓰는 데 걸린 시간에 맞춰 쉰다.
                    val rest = ((System.nanoTime() - start) / 1_000_000 * REST_FACTOR).coerceAtMost(MAX_REST_MS)
                    if (rest >= MIN_REST_MS) delay(rest)
                }
            } finally {
                resting = false
            }
        }
    }

    /** 쉬느라 미뤄 둔 것을 지금 쓴다. 앱이 화면에서 사라질 때 부른다. */
    fun flush() {
        scope.launch { follow() }
    }

    /** 그사이 시킨 일을 한꺼번에 한다. 앞의 차례에서 이미 했으면 할 일이 없다. */
    private fun follow() {
        val changes = asked.keys.toList().mapNotNull { id -> asked.remove(id)?.let { id to it.session } }
        if (changes.isEmpty()) return
        for ((id, session) in changes) {
            if (session != null) unwritten[id] = session
            else {
                unwritten.remove(id)
                AtomicFile(File(dir, "$id.json")).delete()
            }
        }
        write()
    }

    /** 저장하지 못한 대화가 있으면 다시 저장해 본다. */
    fun retry() {
        scope.launch { write() }
    }

    private fun write() {
        dir.mkdirs()
        unwritten.values.removeAll { session -> AtomicFile(File(dir, "${session.id}.json")).replaceWith("대화") { Backup.encodeSession(session) } }
        _unsaved.value = unwritten.isNotEmpty()
    }

    fun delete(id: String) {
        asked[id] = Change(null)
        scope.launch { follow() }
    }

    private companion object {
        const val REST_FACTOR = 10
        const val MIN_REST_MS = 500L

        /** 앱이 갑자기 종료됐을 때 잃을 수 있는 시간의 한도 */
        const val MAX_REST_MS = 3000L
    }
}
