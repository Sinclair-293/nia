package com.nodus.app.state

import android.app.Application
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nodus.app.Alert
import com.nodus.app.AnswerNotice
import com.nodus.app.Screen
import com.nodus.app.data.AuthException
import java.io.IOException

/**
 * 어느 화면을 보고 있는지와, 화면에 띄우는 알림. 여러 흐름이 함께 쓴다.
 * @param isCovered 앱의 내용을 다른 화면으로 덮고 있는지
 */
class ScreenState(private val app: Application, private val isCovered: () -> Boolean) {
    var alert by mutableStateOf<Alert?>(null)
    var shown by mutableStateOf(Screen.CHAT)

    /** 화면에 보이는지. 보이지 않을 때 답변이 끝나면 알린다. */
    var visible by mutableStateOf(true)

    val covered: Boolean get() = isCovered()

    /** 잠금 화면 위에는 알림도 띄우지 않는다. */
    fun toast(message: String) {
        if (!covered) Toast.makeText(app, message, Toast.LENGTH_LONG).show()
    }

    /** 사용자가 스스로 그만둔 인증은 오류가 아니다. */
    fun report(e: IOException) {
        if (e is AuthException && e.canceled) toast(e.message.orEmpty()) else alert = Alert(e.message.orEmpty())
    }

    /** 앱을 보고 있지 않을 때, 일이 끝났다고 기기의 알림으로 알린다. */
    fun notifyDone(failed: Boolean) = AnswerNotice.show(app, failed = failed)
}
