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
import android.util.Log

/** 앱이 화면에 없을 때 답변이 끝났다고 알린다. 잠금 화면에 보일 수 있으므로 내용은 넣지 않는다. */
object AnswerNotice {
    private const val CHANNEL = "answers"
    private const val ID = 2

    fun show(context: Context, failed: Boolean) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, tr("답변 완료", "Answer finished"), NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        manager.notify(
            ID,
            Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(if (failed) tr(
                    "답변을 끝까지 받지 못했습니다",
                    "The answer was not fully received",
                ) else tr("답변이 완료되었습니다", "Your answer is ready"))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build(),
        )
    }

    fun clear(context: Context) = context.getSystemService(NotificationManager::class.java).cancel(ID)
}

/**
 * 답변을 받는 동안만 켜 두는 포그라운드 서비스. 이것이 없으면 다른 앱으로 옮겼을 때 시스템이 프로세스를 얼려
 * 연결이 끊기고, 이미 과금된 답변을 잃을 수 있다. 하는 일은 없고 프로세스의 우선순위만 올린다.
 */
class GenerationService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(NotificationChannel(CHANNEL, tr("답변 생성", "Generating answer"), NotificationManager.IMPORTANCE_LOW))
            val notification = Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(getString(R.string.app_name))
                .build()
            startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } catch (e: RuntimeException) {
            // 시스템이 막아도 앱이 화면에 있는 동안은 서비스 없이 정상 동작한다.
            Log.w("GenerationService", "포그라운드로 전환하지 못함", e)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    /** Android 15부터 dataSync 서비스는 하루 6시간이 한도다. 멈추지 않으면 시스템이 앱을 종료한다. */
    override fun onTimeout(startId: Int, fgsType: Int) = stopSelf()

    override fun onTaskRemoved(rootIntent: Intent?) = stopSelf()

    companion object {
        private const val CHANNEL = "generation"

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
