package com.nodus.app.data

import android.util.AtomicFile
import android.util.Log
import java.io.IOException

/**
 * 파일 내용을 통째로 바꾼다. 다 쓰기 전에 앱이 종료되면 이전 내용이 남는다. 실패해도 앱은 계속 쓸 수 있으므로 기록만 한다.
 * @param what 실패했을 때 로그에 적을 이름
 * @param text 저장할 글. 만들다 실패해도 이전 내용이 남는다.
 * @return 저장했는지
 */
internal fun AtomicFile.replaceWith(what: String, text: () -> String): Boolean {
    return try {
        val bytes = text().toByteArray()
        val out = startWrite()
        try {
            out.write(bytes)
            finishWrite(out)
        } catch (e: IOException) {
            failWrite(out)
            throw e
        }
        true
    } catch (e: Exception) {
        Log.e("AtomicFiles", "$what 저장 실패", e)
        false
    }
}
