package com.nia.studio.data

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import androidx.core.content.edit
import com.google.gson.Gson
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 설정, 메모리, 사용량을 앱 전용 SharedPreferences에 JSON으로 저장한다. */
class PrefsStore(context: Context) {
    private val prefs = context.getSharedPreferences("nia_studio", Context.MODE_PRIVATE)
    private val gson = Gson()

    var settings: AppSettings
        get() = read("settings", AppSettings())
        set(value) = write("settings", value)

    var personalization: Personalization
        get() = read("personalization", Personalization())
        set(value) = write("personalization", value)

    var usage: UsageRecord
        get() = read("usage", UsageRecord())
        set(value) = write("usage", value)

    private inline fun <reified T : Any> read(key: String, default: T): T {
        val json = prefs.getString(key, null) ?: return default
        return runCatching { gson.fromJson(json, T::class.java) }.getOrNull() ?: default
    }

    private fun write(key: String, value: Any) = prefs.edit { putString(key, gson.toJson(value)) }
}

/** 세션 하나를 filesDir/sessions/<id>.json 파일 하나로 저장한다. */
class SessionStore(context: Context) {
    private val dir = File(context.filesDir, "sessions")

    // 화면이 닫혀도 저장이 끝나도록 ViewModel과 분리하고, 병렬도 1로 쓰기 순서를 보장한다.
    private val io = Dispatchers.IO.limitedParallelism(1)
    private val scope = CoroutineScope(SupervisorJob() + io)

    suspend fun loadAll(): List<ChatSession> = withContext(io) {
        // 쓰는 도중 종료되면 .bak/.new만 남을 수 있어 원래 이름으로 되돌린 뒤 AtomicFile로 읽는다.
        dir.listFiles().orEmpty()
            .map { it.name.removeSuffix(".bak").removeSuffix(".new") }
            .filter { it.endsWith(".json") }
            .distinct()
            .mapNotNull { name ->
                runCatching { AtomicFile(File(dir, name)).readFully().toString(Charsets.UTF_8) }.getOrNull()
                    ?.let(Backup::decodeSession)
            }
            .distinctBy { it.id }
    }

    fun save(session: ChatSession) {
        scope.launch {
            val file = AtomicFile(File(dir.apply { mkdirs() }, "${session.id}.json"))
            runCatching {
                val out = file.startWrite()
                try {
                    out.write(Backup.encodeSession(session).toByteArray())
                    file.finishWrite(out)
                } catch (e: Exception) {
                    file.failWrite(out)
                    throw e
                }
            }.onFailure { Log.e("SessionStore", "세션 저장 실패", it) }
        }
    }

    fun delete(id: String) {
        scope.launch { AtomicFile(File(dir, "$id.json")).delete() }
    }
}
