package com.nodus.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.OpenableColumns
import com.nodus.app.logic.RepoLink
import com.nodus.app.logic.cleanName
import com.nodus.app.logic.decodeText
import com.nodus.app.logic.estimateTokens
import com.nodus.app.logic.imageTokens
import com.nodus.app.logic.isPdf
import com.nodus.app.logic.readLimited
import com.nodus.app.tr
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 첨부 파일을 앱 안으로 복사해 둔다. 대화를 이어갈 때마다 파일을 다시 보내야 하기 때문이다. */
class AttachmentStore(private val context: Context) {
    private val dir = File(context.filesDir, "attachments")

    /** 실패하면 사용자에게 보여줄 메시지가 담긴 IOException을 던진다. */
    suspend fun import(uri: Uri): Attachment = withContext(Dispatchers.IO) {
        val name = displayName(uri)
        val type = context.contentResolver.getType(uri).orEmpty()
        // 이미지인데 종류를 모른다고 답하는 앱도 있어 확장자도 본다.
        if (type.startsWith("image/") && "svg" !in type || imageName.containsMatchIn(name)) return@withContext try {
            importImage(uri, name)
        } catch (e: OutOfMemoryError) {
            throw IOException(tr("$name: 이미지가 너무 커서 처리할 수 없습니다.", "$name: The image is too large to process."), e)
        }
        val stream = context.contentResolver.openInputStream(uri) ?: throw IOException(tr("파일을 열 수 없습니다.", "Could not open the file."))
        val bytes = stream.use { readLimited(it, MAX_PDF_BYTES) }
            ?: throw IOException(tr(
                "$name: 파일이 너무 큽니다. 최대 ${MAX_PDF_BYTES / 1024 / 1024}MB입니다.",
                "$name: The file is too large. The limit is ${MAX_PDF_BYTES / 1024 / 1024} MB.",
            ))
        val isPdf = isPdf(bytes)
        val content = if (isPdf) {
            bytes
        } else {
            if (bytes.size > MAX_TEXT_BYTES) throw IOException(tr(
                "$name: 텍스트 파일은 최대 ${MAX_TEXT_BYTES / 1024}KB입니다.",
                "$name: Text files can be up to ${MAX_TEXT_BYTES / 1024} KB.",
            ))
            (decodeText(bytes) ?: throw IOException(tr(
                "$name: 이미지, PDF, 텍스트 파일만 첨부할 수 있습니다.",
                "$name: Only images, PDFs, and text files can be attached.",
            ))).toByteArray()
        }
        save(Attachment(name = name, isPdf = isPdf, size = bytes.size.toLong()), content)
    }

    /** 저장소 파일이면 AI가 어느 파일인지 알 수 있도록 name에 전체 경로를 쓴다. */
    suspend fun import(name: String, text: String, link: RepoLink?): Attachment = withContext(Dispatchers.IO) {
        val bytes = text.toByteArray()
        if (bytes.size > MAX_TEXT_BYTES) throw IOException(tr(
            "$name: 텍스트 파일은 최대 ${MAX_TEXT_BYTES / 1024}KB입니다.",
            "$name: Text files can be up to ${MAX_TEXT_BYTES / 1024} KB.",
        ))
        save(
            Attachment(
                name = cleanName(name),
                size = bytes.size.toLong(),
                repoPath = link?.path.orEmpty(),
                repoSha = link?.sha.orEmpty(),
            ),
            bytes,
        )
    }

    fun exists(attachment: Attachment): Boolean = File(dir, attachment.id).exists()

    private fun save(info: Attachment, content: ByteArray): Attachment {
        val text = if (info.isPdf || info.isImage) null else content.toString(Charsets.UTF_8)
        if (text != null && text.isBlank()) throw IOException(tr("${info.name}: 내용이 없습니다.", "${info.name}: The file is empty."))
        dir.mkdirs()
        File(dir, info.id).writeBytes(content)
        return if (text == null) info else info.copy(tokens = estimateTokens(text))
    }

    /** 원본은 수천만 화소일 수 있어 모델이 읽는 크기로 줄이고 JPEG로 바꾼다. 촬영 위치 같은 정보도 함께 빠진다. */
    private fun importImage(uri: Uri, name: String): Attachment {
        val bitmap = try {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val scale = MAX_IMAGE_EDGE.toDouble() / maxOf(info.size.width, info.size.height)
                if (scale < 1) {
                    decoder.setTargetSize(
                        (info.size.width * scale).toInt().coerceAtLeast(1),
                        (info.size.height * scale).toInt().coerceAtLeast(1),
                    )
                }
            }
        } catch (e: IOException) {
            throw IOException(tr("$name: 이미지를 열 수 없습니다.", "$name: Could not open the image."), e)
        }
        // JPEG에는 투명도가 없어 그대로 저장하면 투명한 부분이 검게 된다.
        val opaque = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        Canvas(opaque).apply {
            drawColor(Color.WHITE)
            drawBitmap(bitmap, 0f, 0f, null)
        }
        val bytes = ByteArrayOutputStream().also { opaque.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
        return save(
            Attachment(name = name, size = bytes.size.toLong(), mime = "image/jpeg", tokens = imageTokens(opaque.width, opaque.height)),
            bytes,
        )
    }

    /** 화면에 보여 줄 작은 그림. 파일이 없으면 null이다. */
    suspend fun thumbnail(attachment: Attachment): Bitmap? = withContext(Dispatchers.IO) {
        BitmapFactory.decodeFile(File(dir, attachment.id).path, BitmapFactory.Options().apply { inSampleSize = 2 })
    }

    fun read(attachment: Attachment): ByteArray? =
        runCatching { File(dir, attachment.id).readBytes() }.getOrNull()

    fun delete(attachments: List<Attachment>) = attachments.forEach { File(dir, it.id).delete() }

    /** 보내지 않고 앱이 종료돼 어떤 대화에도 속하지 않는 파일을 지운다. */
    suspend fun deleteOrphans(used: Set<String>, before: Long): Unit = withContext(Dispatchers.IO) {
        dir.listFiles().orEmpty().filter { it.name !in used && it.lastModified() < before }.forEach { it.delete() }
    }

    private fun displayName(uri: Uri): String {
        val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
        return cleanName(name ?: uri.lastPathSegment?.substringAfterLast('/').orEmpty()).ifEmpty { tr("파일", "file") }
    }

    companion object {
        const val MAX_PDF_BYTES = 10 * 1024 * 1024
        const val MAX_TEXT_BYTES = 512 * 1024
        const val MAX_IMAGE_EDGE = 1568
        private val imageName = Regex("""\.(?:png|jpe?g|webp|gif|bmp|hei[cf]|avif)$""", RegexOption.IGNORE_CASE)
    }
}
