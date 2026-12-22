package com.nia.studio.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Android 10부터는 권한 없이 Download 폴더에 새 파일을 만들 수 있다. */
@RequiresApi(Build.VERSION_CODES.Q)
suspend fun saveToDownloads(context: Context, name: String, text: String): Unit = withContext(Dispatchers.IO) {
    val resolver = context.contentResolver
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
        // 구체적인 타입을 주면 시스템이 확장자를 덧붙일 수 있다.
        put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream")
        put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    }
    val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: throw IOException("파일을 만들 수 없습니다.")
    try {
        writeText(context, uri, text)
        resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
    } catch (e: Exception) {
        resolver.delete(uri, null, null)
        throw e
    }
}

suspend fun writeText(context: Context, uri: Uri, text: String): Unit = withContext(Dispatchers.IO) {
    val out = context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("파일을 열 수 없습니다.")
    out.use { it.write(text.toByteArray()) }
}
