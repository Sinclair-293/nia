package com.nodus.app.state

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nodus.app.Alert
import com.nodus.app.data.ChatMessage
import com.nodus.app.data.Speaker
import com.nodus.app.logic.speakable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** 답변을 소리 내어 읽는다. */
class SpeechState(app: Application, scope: CoroutineScope, alert: (Alert) -> Unit) {
    /** 읽고 있는 답변의 ID */
    var speakingId by mutableStateOf<String?>(null)
        private set
    private val speaker = Speaker(
        app,
        onDone = { scope.launch { speakingId = null } },
        onFail = {
            speakingId = null
            alert(Alert("음성을 재생할 수 없습니다. 휴대전화 설정에서 텍스트 음성 변환(TTS) 엔진을 확인하세요."))
        },
    )

    fun toggle(message: ChatMessage) {
        if (speakingId == message.id) return stop()
        speakingId = message.id
        speaker.speak(speakable(message.content))
    }

    fun stop() {
        speakingId = null
        speaker.stop()
    }

    fun shutdown() = speaker.shutdown()
}
