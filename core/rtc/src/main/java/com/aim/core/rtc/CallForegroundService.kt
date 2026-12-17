package com.aim.core.rtc

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat

/** Foreground service keeping an active AIM/LiveKit audio or video call alive. */
class AimCallForegroundService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        val title = intent?.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "AIM 通话" }
        val video = intent?.getBooleanExtra(EXTRA_VIDEO, false) ?: false
        ensureChannel()
        val launch = packageManager.getLaunchIntentForPackage(packageName) ?: Intent()
        launch.putExtra("openCall", true)
        val pi = PendingIntent.getActivity(
            this, 1001, launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.sym_call_incoming)
            .setContentTitle(title)
            .setContentText(if (video) "视频通话进行中" else "语音通话进行中")
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(pi)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val type = if (video) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            }
            startForeground(NOTIFY_ID, notification, type)
        } else {
            startForeground(NOTIFY_ID, notification)
        }
        return START_NOT_STICKY
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "通话中", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "正在进行的语音/视频通话"
                    setShowBadge(false)
                },
            )
        }
    }

    companion object {
        const val ACTION_START = "com.aim.core.rtc.action.START_CALL"
        const val ACTION_STOP = "com.aim.core.rtc.action.STOP_CALL"
        const val EXTRA_TITLE = "title"
        const val EXTRA_VIDEO = "video"
        private const val CHANNEL_ID = "aim_call_service"
        private const val NOTIFY_ID = 1001
    }
}