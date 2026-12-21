package com.aim.core.notification

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.aim.core.common.CallActionReceiver
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NotificationHelper @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private data class MessageLine(val sender: String, val body: String, val time: Long)

    /** Per account+conversation recent lines for InboxStyle aggregation while the process is alive. */
    private val linesByConversation = ConcurrentHashMap<String, ArrayDeque<MessageLine>>()

    init {
        ensureChannels()
    }

    fun ensureChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val appContext = context.applicationContext

        if (manager.getNotificationChannel(CHANNEL_MESSAGES) == null) {
            val builder = NotificationChannel(CHANNEL_MESSAGES, "消息通知（含提示音）", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "AIM 新消息与群聊通知（使用 message.wav 提示音）"
                enableVibration(true)
                setShowBadge(true)
            }
            val messageRes = appContext.resources.getIdentifier("message", "raw", appContext.packageName)
            if (messageRes != 0) {
                val uri = Uri.parse("android.resource://${appContext.packageName}/$messageRes")
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                runCatching { builder.setSound(uri, attrs) }
            }
            manager.createNotificationChannel(builder)
        }
        if (manager.getNotificationChannel(CHANNEL_MESSAGES_NO_VIBRATE) == null) {
            val builder = NotificationChannel(CHANNEL_MESSAGES_NO_VIBRATE, "消息通知（不振动）", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "关闭「振动」后的 AIM 新消息通知（保留提示音）"
                enableVibration(false)
                setShowBadge(true)
            }
            val messageRes = appContext.resources.getIdentifier("message", "raw", appContext.packageName)
            if (messageRes != 0) {
                val uri = Uri.parse("android.resource://${appContext.packageName}/$messageRes")
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                runCatching { builder.setSound(uri, attrs) }
            }
            manager.createNotificationChannel(builder)
        }
        if (manager.getNotificationChannel(CHANNEL_MESSAGES_SILENT) == null) {
            val channel = NotificationChannel(CHANNEL_MESSAGES_SILENT, "消息通知（静音）", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "应用前台或关闭提示音时的 AIM 新消息通知"
                setSound(null, null)
                enableVibration(false)
                setShowBadge(true)
            }
            manager.createNotificationChannel(channel)
        }
        if (manager.getNotificationChannel(CHANNEL_CALLS) == null) {
            val channel = NotificationChannel(CHANNEL_CALLS, "来电通知", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "AIM 语音/视频来电通知（铃声由 live.wav 统一播放）"
                setSound(null, null)
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 600, 600, 600)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
                setShowBadge(true)
            }
            manager.createNotificationChannel(channel)
        }
        if (manager.getNotificationChannel(CHANNEL_ACTIVE_CALL) == null) {
            val channel = NotificationChannel(CHANNEL_ACTIVE_CALL, "通话中", NotificationManager.IMPORTANCE_LOW).apply {
                description = "正在进行的语音/视频通话"
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
    }

    fun canPost(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    private fun smallIcon(): Int {
        val res = context.resources.getIdentifier("ic_aim_logo", "drawable", context.packageName)
        return if (res != 0) res else context.applicationInfo.icon
    }

    private fun launchIntentForApp(accountID: String, conversationID: String = "", openCall: Boolean = false, callID: String = ""): Intent {
        val launch = (context.packageManager.getLaunchIntentForPackage(context.packageName) ?: Intent()).apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(EXTRA_ACCOUNT_ID, accountID)
            if (conversationID.isNotBlank()) putExtra(EXTRA_CONVERSATION_ID, conversationID)
            if (openCall) putExtra("openCall", true)
            if (callID.isNotBlank()) putExtra("callID", callID)
        }
        return launch
    }

    fun postMessage(
        accountID: String,
        conversationID: String,
        conversationTitle: String,
        sender: String,
        body: String,
        time: Long,
        unreadCount: Int,
        previewVisible: Boolean,
        soundViaChannel: Boolean,
        vibrate: Boolean = true,
    ): Boolean {
        if (!canPost() || accountID.isBlank() || conversationID.isBlank()) return false
        val key = "$accountID|$conversationID"
        val displayBody = if (previewVisible) body.ifBlank { "你收到一条新消息" } else "你收到一条新消息"
        val displaySender = if (previewVisible) sender.ifBlank { conversationTitle } else "AIM"
        val deque = linesByConversation.computeIfAbsent(key) { ArrayDeque() }
        synchronized(deque) {
            deque.addLast(MessageLine(displaySender, displayBody, time))
            while (deque.size > 5) deque.removeFirst()
        }
        val lines = synchronized(deque) { deque.toList() }
        val title = if (previewVisible) {
            conversationTitle.ifBlank { displaySender.ifBlank { "AIM 新消息" } }
        } else "AIM 新消息"
        val latestLine = if (previewVisible) {
            if (sender.isNotBlank() && sender != conversationTitle) "$sender：$displayBody" else displayBody
        } else "你收到一条新消息"

        val requestCode = "$accountID|$conversationID".hashCode()
        val contentIntent = PendingIntent.getActivity(
            context,
            requestCode,
            launchIntentForApp(accountID, conversationID = conversationID),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val inbox = NotificationCompat.InboxStyle().setBigContentTitle(title)
        lines.forEach { line ->
            inbox.addLine(if (previewVisible) "${line.sender}：${line.body}" else "你收到一条新消息")
        }
        val channel = when {
            !soundViaChannel -> CHANNEL_MESSAGES_SILENT
            vibrate -> CHANNEL_MESSAGES
            else -> CHANNEL_MESSAGES_NO_VIBRATE
        }
        val builder = NotificationCompat.Builder(context, channel)
            .setSmallIcon(smallIcon())
            .setContentTitle(title)
            .setContentText(latestLine)
            .setStyle(inbox)
            .setWhen(time.takeIf { it > 0 } ?: System.currentTimeMillis())
            .setShowWhen(true)
            .setNumber(unreadCount.coerceAtLeast(1))
            .setSubText(if (unreadCount > 1) "$unreadCount 条未读" else null)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(contentIntent)
        if (channel == CHANNEL_MESSAGES_SILENT) {
            builder.setSilent(true)
        }
        val notification = builder.build()
        return runCatching {
            NotificationManagerCompat.from(context).notify(accountID, requestCode, notification)
            true
        }.getOrDefault(false)
    }

    fun clearMessage(accountID: String, conversationID: String) {
        if (accountID.isBlank() || conversationID.isBlank()) return
        linesByConversation.remove("$accountID|$conversationID")
        val id = "$accountID|$conversationID".hashCode()
        runCatching { NotificationManagerCompat.from(context).cancel(accountID, id) }
        runCatching { context.getSystemService(NotificationManager::class.java)?.cancel(accountID, id) }
    }

    fun postIncomingCall(
        accountID: String,
        callID: String,
        title: String,
        video: Boolean,
        groupCall: Boolean,
    ): Boolean {
        if (!canPost() || accountID.isBlank() || callID.isBlank()) return false
        val openIntent = launchIntentForApp(accountID, openCall = true, callID = callID)
        val contentPi = PendingIntent.getActivity(
            context,
            "open-call:$accountID:$callID".hashCode(),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val acceptIntent = launchIntentForApp(accountID, openCall = true, callID = callID).apply {
            action = CallActionReceiver.ACTION_ACCEPT_CALL
            putExtra(CallActionReceiver.EXTRA_ACCOUNT_ID, accountID)
            putExtra(CallActionReceiver.EXTRA_CALL_ID, callID)
            putExtra(CallActionReceiver.EXTRA_GROUP_CALL, groupCall)
        }
        val acceptPi = PendingIntent.getActivity(
            context,
            "accept-call:$accountID:$callID".hashCode(),
            acceptIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val rejectIntent = Intent(context, CallActionReceiver::class.java).apply {
            action = CallActionReceiver.ACTION_REJECT_CALL
            putExtra(CallActionReceiver.EXTRA_ACCOUNT_ID, accountID)
            putExtra(CallActionReceiver.EXTRA_CALL_ID, callID)
            putExtra(CallActionReceiver.EXTRA_GROUP_CALL, groupCall)
        }
        val rejectPi = PendingIntent.getBroadcast(
            context,
            "reject-call:$accountID:$callID".hashCode(),
            rejectIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val typeText = if (video) "视频通话" else "语音通话"
        val callLabel = if (groupCall) "群$typeText" else typeText
        val notification = NotificationCompat.Builder(context, CHANNEL_CALLS)
            .setSmallIcon(smallIcon())
            .setContentTitle(title.ifBlank { "AIM 来电" })
            .setContentText("邀请你进行$callLabel")
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(contentPi)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "拒绝", rejectPi)
            .addAction(android.R.drawable.ic_menu_call, "接听", acceptPi)
            .build()
        return runCatching {
            NotificationManagerCompat.from(context).notify(accountID, CALL_NOTIFY_ID, notification)
            true
        }.getOrDefault(false)
    }

    fun cancelIncomingCall(accountID: String) {
        if (accountID.isBlank()) return
        runCatching { NotificationManagerCompat.from(context).cancel(accountID, CALL_NOTIFY_ID) }
        runCatching { context.getSystemService(NotificationManager::class.java)?.cancel(accountID, CALL_NOTIFY_ID) }
    }

    /** Cancel every message/call notification belonging to an account (logout/account switch). */
    fun clearAllFor(accountID: String) {
        if (accountID.isBlank()) return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager?.cancel(accountID, CALL_NOTIFY_ID)
        linesByConversation.keys.filter { it.startsWith("$accountID|") }.forEach { key ->
            linesByConversation.remove(key)
            val conv = key.substringAfter("|")
            val id = "$accountID|$conv".hashCode()
            manager?.cancel(accountID, id)
        }
        // Account may have active conversation notifications whose map entries were already removed.
        runCatching {
            val active = manager?.activeNotifications ?: emptyArray()
            active.forEach { sbn ->
                if (sbn.tag == accountID) manager?.cancel(accountID, sbn.id)
            }
        }
    }

    companion object {
        const val CHANNEL_MESSAGES = "aim_messages_sound"
        const val CHANNEL_MESSAGES_NO_VIBRATE = "aim_messages_sound_novibrate"
        const val CHANNEL_MESSAGES_SILENT = "aim_messages_silent"
        const val CHANNEL_CALLS = "aim_calls"
        const val CHANNEL_ACTIVE_CALL = "aim_active_call"
        const val CALL_NOTIFY_ID = 2001
        const val EXTRA_ACCOUNT_ID = "aim_account_id"
        const val EXTRA_CONVERSATION_ID = "conversationID"
    }
}