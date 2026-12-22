package com.nodus.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.core.content.FileProvider
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizerOptionsInterface
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.nodus.app.logic.OcrLine
import com.nodus.app.logic.hasHangul
import com.nodus.app.logic.layoutOcr
import com.nodus.app.tr
import java.io.File
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.hypot
import kotlin.math.sqrt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/** 앱에 들어 있는 ML Kit 모델로 사진 속 글자를 읽는다. 사진은 기기 밖으로 나가지 않는다. */
class TextScanner(private val context: Context) {
    private val photo = File(context.cacheDir, "ocr/capture.jpg")

    /** 카메라 앱이 사진을 써 넣을 주소. 앱이 종료됐다가 돌아와도 같은 파일을 가리킨다. */
    fun cameraTarget(): Uri {
        photo.parentFile?.mkdirs()
        return FileProvider.getUriForFile(context, "${context.packageName}.files", photo)
    }

    fun deletePhoto() {
        photo.delete()
    }

    /** 실패하면 사용자에게 보여줄 메시지가 담긴 IOException을 던진다. 글자가 없으면 빈 문자열이다. */
    suspend fun scan(uri: Uri): String = withContext(Dispatchers.IO) {
        try {
            val bitmap = decode(uri)
            val korean = recognize(bitmap, KoreanTextRecognizerOptions.Builder().build())
            // 한글이 없는 코드나 로그는 영문 전용 모델의 결과를 쓴다.
            val lines = if (hasHangul(korean)) korean else recognize(bitmap, TextRecognizerOptions.DEFAULT_OPTIONS).ifEmpty { korean }
            layoutOcr(lines)
        } catch (e: IOException) {
            throw IOException(tr("이미지를 읽을 수 없습니다. ${e.message.orEmpty()}", "Could not read the image. ${e.message.orEmpty()}").trim(), e)
        } catch (e: SecurityException) {
            throw IOException(tr("이미지를 열 권한이 없습니다. 다시 선택하세요.", "No permission to open the image. Select it again."), e)
        } catch (e: OutOfMemoryError) {
            throw IOException(tr("이미지가 너무 커서 처리할 수 없습니다.", "The image is too large to process."), e)
        } catch (e: LinkageError) {
            throw IOException(tr("이 기기에서 OCR 엔진을 불러올 수 없습니다.", "The OCR engine could not be loaded on this device."), e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: RuntimeException) {
            // 사진을 건네준 앱이나 OCR 엔진이 어떤 예외를 던질지 알 수 없다.
            throw IOException(tr("이미지를 읽을 수 없습니다.", "Could not read the image."), e)
        }
    }

    /** 회전 정보(EXIF)를 적용해 연다. 5천만 화소 사진은 메모리를 200MB 쓰므로 글자가 읽히는 크기로 줄인다. */
    private fun decode(uri: Uri): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val pixels = info.size.width.toDouble() * info.size.height
            if (pixels > MAX_PIXELS) {
                val scale = sqrt(MAX_PIXELS / pixels)
                decoder.setTargetSize(
                    (info.size.width * scale).toInt().coerceAtLeast(1),
                    (info.size.height * scale).toInt().coerceAtLeast(1),
                )
            }
        }

    private suspend fun recognize(bitmap: Bitmap, model: TextRecognizerOptionsInterface): List<OcrLine> {
        OfflineMlKit.start(context)
        val recognizer = TextRecognition.getClient(model)
        return try {
            val text = suspendCancellableCoroutine<Text> { continuation ->
                recognizer.process(InputImage.fromBitmap(bitmap, 0))
                    .addOnSuccessListener { continuation.resume(it) }
                    .addOnFailureListener { continuation.resumeWithException(IOException(tr(
                        "OCR 실패: ${it.message}",
                        "OCR failed: ${it.message}",
                    ), it)) }
            }
            text.textBlocks.flatMap { it.lines }.mapNotNull { line ->
                val p = line.cornerPoints?.takeIf { it.size == 4 } ?: return@mapNotNull null
                OcrLine(
                    line.text,
                    p[0].x.toFloat(), p[0].y.toFloat(), p[1].x.toFloat(), p[1].y.toFloat(),
                    hypot((p[3].x - p[0].x).toFloat(), (p[3].y - p[0].y).toFloat()),
                )
            }
        } finally {
            recognizer.close()
        }
    }

    private companion object {
        const val MAX_PIXELS = 16_000_000.0
    }
}
