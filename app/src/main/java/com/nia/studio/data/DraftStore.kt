package com.nia.studio.data

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import com.google.gson.Gson
import com.nia.studio.logic.RepoLink
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Artifacts에서 고쳤지만 아직 푸시하지 않은 코드. source는 처음 열었을 때의 코드다. */
data class SavedArtifact(
    val language: String = "",
    val source: String = "",
    val code: String = "",
    val baseline: String = "",
    val link: RepoLink? = null,
    val fromRepo: Boolean = false,
)

data class Drafts(
    val input: String = "",
    val pending: List<Attachment> = emptyList(),
    val artifacts: List<SavedArtifact> = emptyList(),
)

/** 앱이 백그라운드에서 종료돼도 작업 중이던 내용이 남도록 파일 하나에 저장한다. */
class DraftStore(context: Context) {
    private val file = AtomicFile(File(context.filesDir, "drafts.json"))
    private val gson = Gson()
    private val io = Dispatchers.IO.limitedParallelism(1)
    private val scope = CoroutineScope(SupervisorJob() + io)

    suspend fun load(): Drafts = withContext(io) {
        runCatching { gson.fromJson(file.readFully().toString(Charsets.UTF_8), Drafts::class.java) }.getOrNull() ?: Drafts()
    }

    fun save(drafts: Drafts) {
        scope.launch {
            runCatching {
                val out = file.startWrite()
                try {
                    out.write(gson.toJson(drafts).toByteArray())
                    file.finishWrite(out)
                } catch (e: Exception) {
                    file.failWrite(out)
                    throw e
                }
            }.onFailure { Log.e("DraftStore", "작업 내용 저장 실패", it) }
        }
    }
}
