package com.nodus.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import android.util.Log

/** 알림을 누르면 앱을 연다. */
private fun openApp(context: Context): PendingIntent =
    PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

/** 앱이 화면에 없을 때 답변이 끝났거나 멈출 수 있다고 알린다. 잠금 화면에 보일 수 있으므로 내용은 넣지 않는다. */
object AnswerNotice {
    private const val CHANNEL = "answers"
    private const val ID = 2

    fun show(context: Context, failed: Boolean) = post(context, if (failed) tr(
        "답변을 끝까지 받지 못했습니다",
        "The answer was not fully received",
    ) else tr("답변이 완료되었습니다", "Your answer is ready"))

    /** 백그라운드에서 일할 수 있는 시간을 다 썼다. 앱을 열면 다시 이어진다. */
    fun paused(context: Context) = post(context, tr("작업이 멈출 수 있습니다. 앱을 열면 이어집니다", "Work may pause. Open the app to continue"))

    private fun post(context: Context, title: String) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, tr("답변 완료", "Answer finished"), NotificationManager.IMPORTANCE_DEFAULT))
        manager.notify(
            ID,
            Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentIntent(openApp(context))
                .setAutoCancel(true)
                .build(),
        )
    }

    fun clear(context: Context) = context.getSystemService(NotificationManager::class.java).cancel(ID)
}

/**
 * 답변을 받는 동안만 켜 두는 포그라운드 서비스. 이것이 없으면 다른 앱으로 옮겼을 때 시스템이 프로세스를 얼려
 * 연결이 끊기고, 이미 과금된 답변을 잃을 수 있다. 프로세스의 우선순위를 올리고, 화면이 꺼져도 CPU가 잠들지 않게 한다.
 */
class GenerationService : Service() {
    private val awake by lazy {
        getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Nodus:generation").apply { setReferenceCounted(false) }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(NotificationChannel(CHANNEL, tr("답변 생성", "Generating answer"), NotificationManager.IMPORTANCE_LOW))
            val notification = Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(getString(R.string.app_name))
                .setContentIntent(openApp(this))
                .build()
            startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            awake.acquire(MAX_MS)
        } catch (e: RuntimeException) {
            // 시스템이 막아도 앱이 화면에 있는 동안은 서비스 없이 정상 동작한다.
            Log.w("GenerationService", "포그라운드로 전환하지 못함", e)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    /** Android 15부터 dataSync 서비스는 하루 6시간이 한도다. 멈추지 않으면 시스템이 앱을 종료한다. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        AnswerNotice.paused(this)
        stopSelf()
    }

    override fun onDestroy() {
        if (awake.isHeld) awake.release()
        super.onDestroy()
    }

    override fun onTaskRemoved(rootIntent: Intent?) = stopSelf()

    companion object {
        private const val CHANNEL = "generation"

        /** 시스템이 이 서비스를 켜 두는 하루 한도와 같다. 사용자가 앱을 열면 한도와 함께 다시 센다. */
        private const val MAX_MS = 6 * 60 * 60 * 1000L

        /** startForegroundService는 곧바로 멈추면 앱이 강제 종료되므로, 화면에 있을 때 쓸 수 있는 startService를 쓴다. */
        fun setActive(context: Context, active: Boolean) {
            val intent = Intent(context, GenerationService::class.java)
            try {
                if (active) context.startService(intent) else context.stopService(intent)
            } catch (e: RuntimeException) {
                Log.w("GenerationService", "서비스 상태를 바꾸지 못함", e)
            }
        }
    }
}
