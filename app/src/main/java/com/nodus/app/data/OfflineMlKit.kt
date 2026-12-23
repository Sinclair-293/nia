package com.nodus.app.data

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.ServiceConnection
import com.google.mlkit.common.MlKit
import java.util.concurrent.Executor

/**
 * ML Kit이 진단 정보를 보내지 못하게 한다. 보내는 길은 둘이다.
 * - Google 서버로 직접: 보내는 라이브러리(datatransport)를 앱에서 빼고 받은 정보를 버리는 대체품을 넣었다.
 * - 기기의 Google Play 서비스를 거쳐: 여기서 연결을 막는다.
 *
 * OCR 모델은 앱에 들어 있어 둘 다 없어도 된다.
 */
object OfflineMlKit {
    /** ML Kit은 한 번만 초기화할 수 있다. 자동 초기화는 원래 Context를 쓰므로 매니페스트에서 뺐다. */
    private var ready = false

    @Synchronized
    fun start(context: Context) {
        if (ready) return
        MlKit.initialize(NoPlayServices(context.applicationContext))
        ready = true
    }
}

/** Google Play 서비스에 연결하지 못하는 Context. 라이브러리가 원래 Context를 꺼내 쓰지 못하게 자기 자신을 돌려준다. */
internal class NoPlayServices(base: Context) : ContextWrapper(base) {
    override fun getApplicationContext(): Context = this

    override fun bindService(service: Intent, conn: ServiceConnection, flags: Int): Boolean =
        !blocked(service) && super.bindService(service, conn, flags)

    override fun bindService(service: Intent, conn: ServiceConnection, flags: Context.BindServiceFlags): Boolean =
        !blocked(service) && super.bindService(service, conn, flags)

    override fun bindService(service: Intent, flags: Int, executor: Executor, conn: ServiceConnection): Boolean =
        !blocked(service) && super.bindService(service, flags, executor, conn)

    override fun bindService(service: Intent, flags: Context.BindServiceFlags, executor: Executor, conn: ServiceConnection): Boolean =
        !blocked(service) && super.bindService(service, flags, executor, conn)

    private fun blocked(service: Intent) = (service.component?.packageName ?: service.`package`) == "com.google.android.gms"
}
