package com.nodus.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.nodus.app.tr

/** 배터리 최적화에서 뺐는지. 뺀 앱만 화면이 오래 꺼져 있어도 네트워크를 쓰고 CPU를 깨워 둘 수 있다고 시스템이 보장한다. */
private fun unrestricted(context: Context) = context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)

/** 화면이 꺼진 동안에도 오래 걸리는 작업을 이어 가게 하는 시스템 설정의 상태와, 그 설정으로 가는 버튼 */
@Composable
fun BackgroundStatus() {
    val context = LocalContext.current
    val fail = LocalFail.current
    var free by remember { mutableStateOf(unrestricted(context)) }
    LifecycleResumeEffect(Unit) {
        free = unrestricted(context)
        onPauseOrDispose {}
    }
    Meta(if (free) tr("배터리: 제한 없음", "Battery: unrestricted") else tr("배터리: 최적화됨", "Battery: optimized"), strong = free)
    if (free) return
    Hint(tr(
        "화면을 오래 꺼 두면 시스템이 작업을 멈출 수 있습니다. 앱 정보의 배터리에서 '제한 없음'을 고르면 계속합니다.",
        "The system may pause work when the screen stays off for long. Choose 'Unrestricted' under Battery in the app info to keep it going.",
    ))
    SoftButton({
        runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))) }
            .onFailure { fail(tr("시스템 설정을 열 수 없습니다.", "Could not open system settings.")) }
    }) { Text(tr("앱 정보 열기", "Open app info")) }
}
