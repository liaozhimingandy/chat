package com.aim.core.notification

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NotificationHelper @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    init { ensureChannels() }

    fun ensureChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_MESSAGES) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_MESSAGES, "消息通知", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "AIM 新消息与群聊通知"
                },
            )
        }
        if (manager.getNotificationChannel(CHANNEL_CALLS) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_CALLS, "来电通知", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "AIM 语音/视频来电"
                },
            )
        }
    }

    private fun canPost(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun postMessage(conversationID: String, title: String, body: String) {
        if (!canPost()) return
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: Intent()
        launch.putExtra("conversationID", conversationID)
        val pi = PendingIntent.getActivity(
            context, conversationID.hashCode(), launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_MESSAGES)
            .setSmallIcon(android.R.drawable.sym_action_chat)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pi)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(conversationID.hashCode(), notification) }
    }

    fun postIncomingCall(callID: String, title: String, video: Boolean) {
        if (!canPost()) return
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: Intent()
        launch.putExtra("callID", callID)
        val pi = PendingIntent.getActivity(
            context, callID.hashCode(), launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_CALLS)
            .setSmallIcon(android.R.drawable.sym_call_incoming)
            .setContentTitle(title)
            .setContentText(if (video) "邀请你进行视频通话" else "邀请你进行语音通话")
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pi)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(CALL_NOTIFY_ID, notification) }
    }

    companion object {
        const val CHANNEL_MESSAGES = "aim_messages"
        const val CHANNEL_CALLS = "aim_incoming_calls"
        private const val CALL_NOTIFY_ID = 2001
    }
}