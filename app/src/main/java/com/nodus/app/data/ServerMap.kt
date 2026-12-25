package com.nodus.app.data

import android.content.Context
import android.util.AtomicFile
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.nodus.app.logic.Evidence
import com.nodus.app.logic.Ssh
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 병렬 작업의 조각들이 알아낸 서버의 구성. 다른 기기로 옮겨지지 않는 앱 전용 폴더에만 두고 백업에도 넣지 않는다. */
class ServerMap(context: Context, scope: CoroutineScope) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "server-map.json"))
    private val gson = Gson()
    private val io = Dispatchers.IO.limitedParallelism(1)

    /** 마지막으로 시킨 저장. 밀린 것은 건너뛰고 이것만 쓴다. */
    @Volatile
    private var latest: Map<String, List<Asset>>? = null

    /** 서버마다, 최근에 안 것부터 */
    private var maps by mutableStateOf<Map<String, List<Asset>>>(emptyMap())

    /** 파일을 읽는 사이에 지웠으면 읽은 것을 되살리지 않는다. */
    private var erased = false

    init {
        scope.launch {
            val saved = withContext(io) {
                runCatching { gson.fromJson(file.readFully().toString(Charsets.UTF_8), object : TypeToken<Map<String, List<Asset>>>() {}) }.getOrNull().orEmpty()
            }
            if (erased) return@launch
            // 읽는 사이 더한 것이 있으면 함께 다시 저장한다.
            if (maps.isEmpty()) maps = saved
            else change(saved + maps.mapValues { (server, new) -> Evidence.merge(saved[server].orEmpty(), new.reversed(), MAX) })
        }
    }

    fun of(server: SshServer): List<Asset> = maps[Ssh.target(server)].orEmpty()

    fun add(server: SshServer, assets: List<Asset>) {
        if (assets.isNotEmpty()) change(maps + (Ssh.target(server) to Evidence.merge(of(server), assets, MAX)))
    }

    /** Planner가 틀린 것을 바로잡은 대로 고친다. */
    fun correct(server: SshServer, fixes: List<Correction>) {
        val old = of(server)
        val new = Evidence.correct(old, fixes)
        if (new != old) change(maps + (Ssh.target(server) to new))
    }

    fun clear() {
        erased = true
        change(emptyMap())
    }

    private fun change(new: Map<String, List<Asset>>) {
        maps = new
        latest = new
        CoroutineScope(io).launch {
            if (latest !== new) return@launch
            if (new.isEmpty()) file.delete() else file.replaceWith("서버 지도") { gson.toJson(new) }
        }
    }

    companion object {
        /** 서버 하나에 남기는 수. 넘으면 종류마다 오래전에 안 것부터 버린다. */
        const val MAX = 300
    }
}
