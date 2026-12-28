package com.nodus.app

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import com.nodus.app.data.TextReader
import com.nodus.app.data.testAuth
import com.nodus.app.data.testClock
import com.nodus.app.logic.OcrLine
import com.nodus.app.net.mockPort
import java.io.File
import java.util.Locale
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.delay

/** 테스트에서 쓰는 앱. 화면이 뜨기 전에 [Outside]를 가짜로 바꾼다. resources/robolectric.properties가 고른다. */
class TestApp : Application() {
    override fun onCreate() {
        super.onCreate()
        if (installed) return
        installed = true
        val mock = "http://127.0.0.1:$mockPort"
        Outside.urls = Outside.Urls("$mock/api/v1/", "$mock/gh/", "$mock/anth/v1/", "$mock/oai/v1/")
        val key = SecretKeySpec(ByteArray(32) { 7 }, "AES")
        Outside.secretBox = com.nodus.app.data.SecretBox { key }
        Outside.sshKeys = com.nodus.app.data.SoftKeys()
        Outside.auth = testAuth
        Outside.clock = { testClock() }
        Outside.locale = { testDevice }
        Outside.textReader = FakeReader
    }

    private companion object {
        /** 같은 클래스의 다음 테스트가 앱을 다시 만들어도, 앞 테스트가 바꿔 둔 값을 되돌리지 않는다. */
        var installed = false
    }
}

/** 시스템 설정의 언어. Robolectric의 기본은 영어다. */
@Volatile var testDevice: Locale = Locale.KOREA

/** 화면 캡처와 검사 기록을 남기는 곳: app/build/test-out */
val OUT: String by lazy {
    File("build/test-out").absoluteFile.apply { for (it in listOf("shots", "buttons", "prompts")) resolve(it).mkdirs() }.path
}

/** ssh/setup.sh가 만든 시험용 sshd의 설정과 기록 */
const val SSHD = "/tmp/nodus-sshd"

/** 사진의 너비로 어떤 글자가 적힌 사진인지 정한다. */
private object FakeReader : TextReader {
    override suspend fun read(context: Context, bitmap: Bitmap, korean: Boolean): List<OcrLine> {
        delay(300)
        if (bitmap.width == 44) {
            check(korean)
            return listOf(OcrLine("오류: 권한 없음", 0f, 0f, 150f, 0f, 20f))
        }
        if (korean) return listOf(OcrLine("puls(5);", 40f, 30f, 120f, 30f, 20f))
        check(bitmap.width == 40)
        return listOf(OcrLine("puts(s);", 40f, 30f, 120f, 30f, 20f), OcrLine("main:", 0f, 0f, 50f, 0f, 20f))
    }
}
