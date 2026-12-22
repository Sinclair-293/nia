package com.nodus.app.data

import android.content.Context
import android.util.AtomicFile
import com.google.gson.Gson
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 마지막으로 받은 모델 목록. 오프라인이거나 앱을 막 켰을 때 쓴다. */
class CatalogStore(context: Context) {
    private val file = AtomicFile(File(context.filesDir, "models.json"))
    private val gson = Gson()

    /** 마지막으로 저장한 시각(밀리초). 없으면 0이다. */
    suspend fun savedAt(): Long = withContext(Dispatchers.IO) { file.baseFile.lastModified() }

    suspend fun load(): List<ModelInfo> = withContext(Dispatchers.IO) {
        runCatching {
            gson.fromJson(file.readFully().toString(Charsets.UTF_8), Array<ModelInfo>::class.java).toList()
        }.getOrDefault(emptyList())
    }

    suspend fun save(models: List<ModelInfo>) = withContext(Dispatchers.IO) {
        file.replaceWith("모델 목록") { gson.toJson(models) }
    }
}
