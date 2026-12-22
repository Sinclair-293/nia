package com.nodus.app.state

import android.content.Context
import android.util.Log
import com.nodus.app.ui.clearSandboxStorage
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 임시 대화에서 실행한 코드가 WebView에 저장한 데이터를 지운다.
 * WebView에는 하나만 확실히 지우는 방법이 없어 다른 대화의 미리보기가 남긴 데이터도 함께 지워진다.
 */
class SandboxCleaner(context: Context, private val scope: CoroutineScope) {
    /** 앱이 강제로 종료돼도 다음에 켤 때 지울 수 있게 남겨 두는 표시 */
    private val mark = File(context.noBackupFilesDir, "temporary-sandbox")
    private var used = false

    /** 지난번에 지우지 못하고 종료됐으면 지금 지운다. */
    fun finishLeftover() {
        if (mark.exists()) clear()
    }

    /** 임시 대화의 코드로 미리보기나 콘솔을 열었을 때 부른다. */
    fun onUsed() {
        if (used) return
        used = true
        runCatching { mark.createNewFile() }.onFailure { Log.e("SandboxCleaner", "임시 대화의 실행 기록을 남기지 못함", it) }
    }

    /** 임시 대화를 벗어났을 때 부른다. */
    fun clearIfUsed() {
        if (!used) return
        used = false
        scope.launch {
            delay(1000) // 닫히는 미리보기가 마지막으로 저장한 것까지 지운다.
            clear()
        }
    }

    private fun clear() {
        clearSandboxStorage()
        if (!used) mark.delete() // 그사이 새 임시 대화에서 또 실행했으면 표시를 남긴다.
    }
}
