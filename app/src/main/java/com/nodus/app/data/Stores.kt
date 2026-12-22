package com.nodus.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.OpenableColumns
import android.util.AtomicFile
import android.util.Log
import androidx.core.content.edit
import com.google.gson.Gson
import com.nodus.app.logic.RepoLink
import com.nodus.app.logic.decodeText
import com.nodus.app.logic.estimateTokens
import com.nodus.app.logic.imageTokens
import com.nodus.app.logic.isPdf
import com.nodus.app.logic.readLimited
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 암호화해서 저장하는 값 */
private data class Secrets(
    val apiKey: String = "",
    val githubToken: String = "",
    val anthropicKey: String = "",
    val openAiKey: String = "",
)

/** 설정, 메모리, 사용량을 앱 전용 SharedPreferences에 JSON으로 저장한다. API 키와 토큰은 암호화해 다른 파일에 둔다. */
class PrefsStore(context: Context, private val box: SecretBox = SecretBox.device()) {
    private val prefs = context.getSharedPreferences("nodus", Context.MODE_PRIVATE)
    private val vault = context.getSharedPreferences("secrets", Context.MODE_PRIVATE)
    private val gson = Gson()

    /** 지금 저장돼 있는 값. 설정을 바꿀 때마다 다시 암호화하지 않으려고 기억한다. */
    private var stored = Secrets()
    private var problem: String? = null

    /** 키를 저장하거나 열지 못했으면 사용자에게 보여 줄 말. 한 번만 돌려준다. */
    fun takeProblem(): String? = problem.also { problem = null }

    var settings: AppSettings
        get() {
            val saved = read("settings", AppSettings())
            val secrets = saved.secrets()
            if (secrets != Secrets()) {
                // 1.11.2까지는 키를 평문으로 저장했다. 암호화한 값이 저장된 뒤에만 평문을 지운다.
                // 실패하면 stored를 빈 채로 두어, 다음에 설정을 저장할 때 다시 시도하고 그래도 안 되면 알린다.
                if (seal(secrets)) {
                    stored = secrets
                    prefs.edit(commit = true) { putString("settings", gson.toJson(saved.with(Secrets()))) }
                }
                return saved
            }
            stored = unseal()
            return saved.with(stored)
        }
        set(value) {
            val secrets = value.secrets()
            if (secrets != stored) {
                stored = secrets
                // 평문으로 대신 저장하지 않는다. 지금 값은 앱이 켜져 있는 동안만 쓴다.
                if (!seal(secrets)) {
                    vault.edit(commit = true) { clear() }
                    problem = "기기의 보안 저장소를 쓸 수 없어 키를 저장하지 못했습니다. 앱을 다시 열면 키를 다시 입력해야 합니다."
                }
            }
            write("settings", value.with(Secrets()))
        }

    private fun AppSettings.secrets() = Secrets(apiKey, githubToken, anthropicKey, openAiKey)

    private fun AppSettings.with(secrets: Secrets) = copy(
        apiKey = secrets.apiKey,
        githubToken = secrets.githubToken,
        anthropicKey = secrets.anthropicKey,
        openAiKey = secrets.openAiKey,
    )

    /** 다시 열어 확인한 뒤에만 저장한다. */
    private fun seal(secrets: Secrets): Boolean {
        if (secrets == Secrets()) return vault.edit().clear().commit()
        val text = gson.toJson(secrets)
        return try {
            val sealed = box.seal(text)
            check(box.open(sealed) == text)
            vault.edit().putString("secrets", sealed).commit()
        } catch (e: Exception) {
            Log.e("PrefsStore", "키를 암호화하지 못함", e)
            false
        }
    }

    private fun unseal(): Secrets {
        val sealed = vault.getString("secrets", null) ?: return Secrets()
        return try {
            gson.fromJson(box.open(sealed), Secrets::class.java)
        } catch (e: Exception) {
            // 일시적인 오류일 수 있으므로 저장된 값은 새 키를 입력할 때까지 지우지 않는다.
            Log.e("PrefsStore", "저장된 키를 열지 못함", e)
            problem = "저장된 키를 열 수 없습니다. 앱을 다시 열어도 같으면 설정에서 API 키와 GitHub 토큰을 다시 입력하세요."
            Secrets()
        }
    }

    var personalization: Personalization
        get() = read("personalization", Personalization())
        set(value) = write("personalization", value)

    var usage: UsageRecord
        get() = read("usage", UsageRecord())
        set(value) = write("usage", value)

    var calibration: TokenCalibration
        get() = read("calibration", TokenCalibration())
        set(value) = write("calibration", value)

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
        runCatching {
            val out = file.startWrite()
            try {
                out.write(gson.toJson(models).toByteArray())
                file.finishWrite(out)
            } catch (e: Exception) {
                file.failWrite(out)
                throw e
            }
        }.onFailure { Log.e("CatalogStore", "모델 목록 저장 실패", it) }
        Unit
    }
}

/** 첨부 파일을 앱 안으로 복사해 둔다. 대화를 이어갈 때마다 파일을 다시 보내야 하기 때문이다. */
class AttachmentStore(private val context: Context) {
    private val dir = File(context.filesDir, "attachments")

    /** 실패하면 사용자에게 보여줄 메시지가 담긴 IOException을 던진다. */
    suspend fun import(uri: Uri): Attachment = withContext(Dispatchers.IO) {
        val name = displayName(uri)
        val type = context.contentResolver.getType(uri).orEmpty()
        // 이미지인데 종류를 모른다고 답하는 앱도 있어 확장자도 본다.
        if (type.startsWith("image/") && "svg" !in type || imageName.containsMatchIn(name)) return@withContext importImage(uri, name)
        val stream = context.contentResolver.openInputStream(uri) ?: throw IOException("파일을 열 수 없습니다.")
        val bytes = stream.use { readLimited(it, MAX_PDF_BYTES) }
            ?: throw IOException("$name: 파일이 너무 큽니다. 최대 ${MAX_PDF_BYTES / 1024 / 1024}MB입니다.")
        val isPdf = isPdf(bytes)
        val content = if (isPdf) {
            bytes
        } else {
            if (bytes.size > MAX_TEXT_BYTES) throw IOException("$name: 텍스트 파일은 최대 ${MAX_TEXT_BYTES / 1024}KB입니다.")
            (decodeText(bytes) ?: throw IOException("$name: 이미지, PDF, 텍스트 파일만 첨부할 수 있습니다.")).toByteArray()
        }
        save(Attachment(name = name, isPdf = isPdf, size = bytes.size.toLong()), content)
    }

    /** 저장소 파일이면 AI가 어느 파일인지 알 수 있도록 name에 전체 경로를 쓴다. */
    suspend fun import(name: String, text: String, link: RepoLink?): Attachment = withContext(Dispatchers.IO) {
        val bytes = text.toByteArray()
        if (bytes.size > MAX_TEXT_BYTES) throw IOException("$name: 텍스트 파일은 최대 ${MAX_TEXT_BYTES / 1024}KB입니다.")
        save(
            Attachment(
                name = name,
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
        if (text != null && text.isBlank()) throw IOException("${info.name}: 내용이 없습니다.")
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
            throw IOException("$name: 이미지를 열 수 없습니다.", e)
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
        return name ?: uri.lastPathSegment?.substringAfterLast('/') ?: "파일"
    }

    companion object {
        const val MAX_PDF_BYTES = 10 * 1024 * 1024
        const val MAX_TEXT_BYTES = 512 * 1024
        const val MAX_IMAGE_EDGE = 1568
        private val imageName = Regex("""\.(?:png|jpe?g|webp|gif|bmp|hei[cf]|avif)$""", RegexOption.IGNORE_CASE)
    }
}
