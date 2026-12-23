package com.nodus.app.state

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nodus.app.data.AuthException
import com.nodus.app.data.DeviceAuth
import com.nodus.app.data.LockRules
import com.nodus.app.data.PrefsStore
import com.nodus.app.tr
import java.security.Signature
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * SSH와 앱을 언제 잠글지 정한다. 잠금을 푸는 길은 [ask]를 통과하는 것뿐이다.
 * 시각은 기기를 재워도 멈추지 않는 시계로 잰다. 벽시계는 사용자가 되돌릴 수 있다.
 */
class AppLock(
    private val scope: CoroutineScope,
    private val prefs: PrefsStore,
    private val auth: DeviceAuth,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
) {
    var rules by mutableStateOf(prefs.lock)
        private set
    var locked by mutableStateOf(rules.active)
        private set

    /** 기기에 화면 잠금이 있는지. 화면으로 돌아올 때마다 다시 확인한다. */
    var secure by mutableStateOf(auth.available)
        private set

    /** 앱 전체를 가려야 하는지. 화면 잠금을 없앤 기기에서는 풀 방법이 없으므로 가리지 않는다. */
    val appCovered: Boolean get() = locked && secure && rules.wholeApp

    /** SSH 명령과 결과를 가려야 하는지 */
    val sshCovered: Boolean get() = locked && secure && !rules.sshNever

    /** 잠기는 순간 할 일 */
    var onLock: () -> Unit = {}

    private var lastUse = clock()
    private var leftAt: Long? = null
    private var asking = false
    private var screenOffs = 0
    private var timer: Job? = null

    /** 화면을 만질 때마다 부른다. 이미 시간이 지났으면 연장하지 않고 잠근다. */
    fun touch() {
        if (due()) lock() else lastUse = clock()
    }

    /** 앱이 화면에서 사라졌다. */
    fun leave() {
        leftAt = clock()
        // 인증 창이 앱을 가린 것일 수 있다. 인증이 끝난 뒤에도 돌아오지 않았으면 그때 잠근다.
        if (!asking) check()
    }

    /** 앱이 다시 보인다. 얼어 있던 동안에는 타이머가 돌지 않으므로 화면을 그리기 전에 확인한다. */
    fun back() {
        secure = auth.available
        if (due()) lock()
        leftAt = null
        if (!asking) check()
    }

    /** 기기의 화면이 꺼졌다. */
    fun screenOff() {
        screenOffs++
        lock()
    }

    fun lock() {
        if (!rules.active) return
        timer?.cancel()
        if (locked) return
        locked = true
        onLock()
    }

    /** 본인 확인을 받고 잠금을 푼다. */
    suspend fun ask(title: String, signature: Signature? = null) {
        if (asking) throw AuthException(tr("이미 인증을 기다리고 있습니다.", "Verification is already in progress."), canceled = true)
        asking = true
        val before = screenOffs
        try {
            auth.ask(title, signature)
            // 기기에 따라 인증 창이 앱을 잠깐 가린다. 돌아올 틈을 주지 않으면 '즉시' 잠그는 설정에서 풀 수가 없다.
            withTimeoutOrNull(1000) { while (leftAt != null) delay(50) }
        } finally {
            asking = false
            check()
        }
        // 인증을 마치자마자 화면이 꺼졌으면 풀지 않는다.
        if (screenOffs == before) {
            lastUse = clock()
            locked = false
            check()
        }
        if (rules.active && locked) throw AuthException(tr("앱을 벗어나 다시 잠겼습니다.", "Locked again because you left the app."), canceled = true)
    }

    /** SSH 키를 쓰기 전에 확인한다. 화면 잠금이 없으면 '잠그지 않음'에 동의한 경우에만 쓸 수 있다. */
    fun requireUsable() {
        secure = auth.available
        if (!secure && !rules.sshNever) throw AuthException(noScreenLock())
    }

    /** 설정을 바꾼다. 느슨하게 바꾸는 것이면 먼저 인증을 받는다. */
    suspend fun change(edit: (LockRules) -> LockRules) {
        var new = edit(rules).valid()
        secure = auth.available
        val needsLock = new.wholeApp && !rules.wholeApp || new.autoRun && !rules.autoRun || new.autoDanger && !rules.autoDanger
        if (needsLock && !secure) throw AuthException(noScreenLock())
        if (secure && rules.loosenedBy(new)) {
            ask(tr("잠금 설정 변경", "Change lock settings"))
            new = edit(rules).valid() // 인증하는 사이 바뀐 다른 설정을 되돌리지 않는다.
        }
        val wasActive = rules.active
        rules = new
        prefs.lock = new
        if (!new.active) locked = false
        if (!wasActive) lastUse = clock()
        check()
    }

    private fun check() {
        timer?.cancel()
        if (locked || !rules.active) return
        if (due()) return lock()
        timer = scope.launch {
            while (true) {
                delay(remaining().coerceAtLeast(50))
                if (due()) break
            }
            lock()
        }
    }

    private fun due() = rules.active && remaining() <= 0

    private fun remaining(): Long {
        val idle = lastUse + rules.idleSeconds * 1000L
        val away = leftAt?.let { it + rules.leaveSeconds * 1000L } ?: Long.MAX_VALUE
        return minOf(idle, away) - clock()
    }

    companion object {
        fun noScreenLock() = tr(
            "기기에 화면 잠금(PIN, 패턴, 비밀번호)이 없어 SSH 키와 앱을 잠글 수 없습니다. 시스템 설정에서 화면 잠금을 설정하세요.",
            "This device has no screen lock (PIN, pattern, or password), so the SSH key and the app cannot be locked. Set up a screen lock in system settings.",
        )
    }
}
