package com.nodus.app.state

import android.content.Context
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File

/** 위장 화면(시계). 켜져 있어도 생성과 저장은 계속된다. */
class StealthMode(context: Context) {
    /** 앱이 다시 시작돼도 채팅이 드러나지 않게 남겨 두는 표시. 다른 기기로 옮겨지지 않는 폴더에 둔다. */
    private val mark = File(context.noBackupFilesDir, "stealth")
    private var covered by mutableStateOf(mark.exists())

    /** 방금 켠 것이 아니라 앱을 다시 열었을 때 이미 켜져 있던 것인지. */
    var restored = covered
        private set

    var on: Boolean
        get() = covered
        set(value) {
            covered = value
            restored = false
            runCatching { if (value) mark.createNewFile() else mark.delete() }
                .onFailure { Log.e("StealthMode", "위장 화면 상태를 저장하지 못함", it) }
        }
}
