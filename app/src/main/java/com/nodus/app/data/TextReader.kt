package com.nodus.app.data

import android.content.Context
import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.nodus.app.logic.OcrLine
import com.nodus.app.tr
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.hypot
import kotlinx.coroutines.suspendCancellableCoroutine

/** 사진 속 글자를 읽는 것 */
interface TextReader {
    /** @param korean 한글까지 읽는 모델을 쓸지. 아니면 영문 전용 모델이다. */
    suspend fun read(context: Context, bitmap: Bitmap, korean: Boolean): List<OcrLine>
}

/** 앱에 들어 있는 ML Kit 모델. 사진은 기기 밖으로 나가지 않는다. */
object MlKitReader : TextReader {
    override suspend fun read(context: Context, bitmap: Bitmap, korean: Boolean): List<OcrLine> {
        OfflineMlKit.start(context)
        val recognizer = TextRecognition.getClient(if (korean) KoreanTextRecognizerOptions.Builder().build() else TextRecognizerOptions.DEFAULT_OPTIONS)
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
}
