package com.nodus.app.data

import android.content.Context
import android.util.AtomicFile
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.gson.Gson
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 서버에서 실행한 명령 하나.
 * @property command 비밀 값을 가린 명령
 * @property auto 묻지 않고 자동으로 실행했는지
 * @property code 종료 코드. 끝을 확인하지 못했으면 null이다.
 */
data class SshLogEntry(
    val id: String = UUID.randomUUID().toString(),
    val time: Long = 0,
    val server: String = "",
    val command: String = "",
    val auto: Boolean = false,
    val code: Int? = null,
)

/** SSH 실행 기록. 출력은 담지 않고, 다른 기기로 옮겨지지 않는 앱 전용 폴더에만 둔다. */
class SshLog(context: Context, scope: CoroutineScope) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "ssh-log.json"))
    private val gson = Gson()
    private val io = Dispatchers.IO.limitedParallelism(1)

    /** 마지막으로 시킨 저장. 밀린 것은 건너뛰고 이것만 쓴다. */
    @Volatile
    private var latest: List<SshLogEntry>? = null

    /** 최근 것부터 */
    var entries by mutableStateOf<List<SshLogEntry>>(emptyList())
        private set

    init {
        scope.launch {
            val saved = withContext(io) {
                runCatching { gson.fromJson(file.readFully().toString(Charsets.UTF_8), Array<SshLogEntry>::class.java).toList() }.getOrNull().orEmpty()
            }
            // 읽는 사이 실행한 것이 있으면 함께 다시 저장한다.
            if (entries.isEmpty()) entries = saved else change((entries + saved).take(MAX))
        }
    }

    fun start(server: String, command: String, auto: Boolean): String {
        val entry = SshLogEntry(time = System.currentTimeMillis(), server = server, command = command, auto = auto)
        change((listOf(entry) + entries).take(MAX))
        return entry.id
    }

    fun finish(id: String, code: Int) = change(entries.map { if (it.id == id) it.copy(code = code) else it })

    fun clear() = change(emptyList())

    private fun change(new: List<SshLogEntry>) {
        entries = new
        latest = new
        CoroutineScope(io).launch {
            if (latest !== new) return@launch
            if (new.isEmpty()) file.delete() else file.replaceWith("SSH 실행 기록") { gson.toJson(new) }
        }
    }

    private companion object {
        const val MAX = 1000
    }
}
