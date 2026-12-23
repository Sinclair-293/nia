package com.nodus.app.data

import android.content.ContentValues
import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import com.nodus.app.tr
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 새 파일은 저장소 권한 없이 만들 수 있다.
 *
 * @return 실제로 저장된 이름. 같은 이름의 파일이 있으면 시스템이 `이름 (1)`처럼 바꾼다.
 */
suspend fun saveToDownloads(context: Context, name: String, text: String): String = withContext(Dispatchers.IO) {
    val resolver = context.contentResolver
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
        // 구체적인 타입을 주면 시스템이 확장자를 덧붙일 수 있다.
        put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream")
        put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    }
    val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: throw IOException(tr(
        "파일을 만들 수 없습니다.",
        "Could not create the file.",
    ))
    try {
        val out = resolver.openOutputStream(uri, "wt") ?: throw IOException(tr("파일을 열 수 없습니다.", "Could not open the file."))
        out.use { it.write(text.toByteArray()) }
        resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
    } catch (e: Exception) {
        resolver.delete(uri, null, null)
        throw e
    }
    // 이미 저장했으므로 이름을 읽지 못해도 실패로 보지 않는다.
    runCatching {
        resolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull() ?: name
}
