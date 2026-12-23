package com.nodus.app.data

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import com.nodus.app.tr
import java.io.IOException
import java.security.Signature
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

/** 인증을 통과하지 못했다. [canceled]이면 사용자가 스스로 그만둔 것이다. */
class AuthException(message: String, val canceled: Boolean = false) : IOException(message)

/** 지문이나 기기 잠금(PIN·패턴·비밀번호)으로 본인인지 확인한다. */
interface DeviceAuth {
    /** 기기에 화면 잠금이 있는지. 없으면 인증할 방법도, 인증이 필요한 키를 만들 방법도 없다. */
    val available: Boolean

    /**
     * 인증 창을 띄우고 통과할 때까지 기다린다. 통과하지 못하면 [AuthException]을 던진다.
     * @param signature 이 인증으로만 풀리는 서명. 통과하면 한 번 쓸 수 있다.
     */
    suspend fun ask(title: String, signature: Signature?)
}

/** 시스템의 인증 창을 쓴다. 지문 정보와 PIN은 시스템만 다루고 앱에는 결과만 온다. */
class SystemAuth(private val context: Context) : DeviceAuth {
    /** 창을 띄울 화면. 화면이 있는 동안만 들어 있다. */
    var activity: Activity? = null

    override val available: Boolean get() = context.getSystemService(KeyguardManager::class.java).isDeviceSecure

    override suspend fun ask(title: String, signature: Signature?) {
        val host = activity ?: throw canceled()
        val prompt = BiometricPrompt.Builder(host)
            .setTitle(title)
            .setAllowedAuthenticators(Authenticators.BIOMETRIC_STRONG or Authenticators.DEVICE_CREDENTIAL)
            .build()
        suspendCancellableCoroutine { result ->
            val cancel = CancellationSignal()
            val callback = object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(success: BiometricPrompt.AuthenticationResult?) {
                    if (result.isActive) result.resume(Unit)
                }

                // 지문이 한 번 맞지 않은 것(onAuthenticationFailed)은 창이 그대로 있으므로 기다린다.
                override fun onAuthenticationError(code: Int, message: CharSequence?) {
                    val stopped = code == BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED || code == BiometricPrompt.BIOMETRIC_ERROR_CANCELED
                    if (result.isActive) result.resumeWithException(
                        if (stopped) canceled() else AuthException(tr("인증하지 못했습니다: ${message ?: code}", "Could not verify it is you: ${message ?: code}")),
                    )
                }
            }
            result.invokeOnCancellation { cancel.cancel() }
            if (signature == null) prompt.authenticate(cancel, host.mainExecutor, callback)
            else prompt.authenticate(BiometricPrompt.CryptoObject(signature), cancel, host.mainExecutor, callback)
        }
    }

    private fun canceled() = AuthException(tr("인증을 취소했습니다.", "Verification was canceled."), canceled = true)
}
