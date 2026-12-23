package com.nodus.app

import android.content.ContentResolver
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.content.IntentCompat
import com.nodus.app.logic.isOwnAuthority
import com.nodus.app.ui.NodusApp
import com.nodus.app.ui.NodusTheme

class MainActivity : ComponentActivity() {
    private val vm: ChatViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        super.onCreate(savedInstanceState)
        vm.auth.activity = this
        if (savedInstanceState == null) receive(intent)
        setContent { NodusTheme { NodusApp(vm) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receive(intent)
    }

    /** 다른 앱에서 공유한 글과 파일을 입력창에 넣는다. 보내는 것은 사용자가 한다. */
    private fun receive(intent: Intent) {
        try {
            share(intent)
        } catch (e: RuntimeException) {
            // 다른 앱이 이 앱에 없는 클래스를 넣어 보내면 값을 꺼낼 때 BadParcelableException이 난다.
            Log.e("MainActivity", "공유받은 내용을 읽지 못함", e)
        }
    }

    private fun share(intent: Intent) {
        // 최근 앱 목록에서 다시 열면 예전 공유가 그대로 한 번 더 들어온다.
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        val files = when (intent.action) {
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE ->
                IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> return
        }
        // file:// 주소나 이 앱의 주소를 받으면 다른 앱이 이 앱의 내부 파일(API 키 등)을 첨부하게 만들 수 있다.
        val safe = files.filter { it.scheme == ContentResolver.SCHEME_CONTENT && !isOwnAuthority(it.authority, packageName) }
        vm.receiveShared(intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty(), safe)
    }

    /** 기기 언어를 바꿔도 액티비티를 다시 만들지 않으므로(configChanges) 여기서 반영한다. */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        vm.applyLanguage()
    }

    override fun onStart() {
        super.onStart()
        vm.lock.back() // 화면을 그리기 전에 먼저 잠근다.
        vm.visible = true
        AnswerNotice.clear(this)
    }

    override fun onResume() {
        super.onResume()
        vm.onResume()
    }

    override fun onStop() {
        vm.visible = false
        vm.saveDrafts()
        vm.lock.leave()
        super.onStop()
    }

    override fun onDestroy() {
        if (vm.auth.activity === this) vm.auth.activity = null
        super.onDestroy()
    }

    /** 화면을 만지거나 키를 누를 때마다 온다. 가만히 두면 잠그는 시간을 잰다. */
    override fun onUserInteraction() {
        super.onUserInteraction()
        vm.lock.touch()
    }
}
