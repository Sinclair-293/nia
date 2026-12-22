package com.nia.studio

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.nia.studio.ui.NiaApp
import com.nia.studio.ui.NiaTheme

class MainActivity : ComponentActivity() {
    private val vm: ChatViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        super.onCreate(savedInstanceState)
        setContent { NiaTheme { NiaApp(vm) } }
    }

    // 브라우저에서 크레딧을 충전하고 돌아왔을 때 잔액이 바로 바뀌게 한다.
    override fun onResume() {
        super.onResume()
        vm.refreshBalance()
    }
}
