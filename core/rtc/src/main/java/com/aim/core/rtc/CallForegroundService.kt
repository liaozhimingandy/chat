package com.aim.core.rtc

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.aim.core.common.CallActionReceiver

/** Foreground service keeping an active AIM/LiveKit audio or video call alive. */
class AimCallForegroundService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var ticker: Runnable? = null

    private var title: String = "AIM 通话"
    private var video: Boolean = false
    private var callID: String = ""
    private var groupCall: Boolean = false
    private var outgoing: Boolean = false
    private var connected: Boolean = false
    private var connectedMonoBase: Long = 0
    private var accountID: String = ""
    private var foregroundStarted = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        title = intent?.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "AIM 通话" }
        video = intent?.getBooleanExtra(EXTRA_VIDEO, false) ?: false
        callID = intent?.getStringExtra(EXTRA_CALL_ID).orEmpty()
        groupCall = intent?.getBooleanExtra(EXTRA_GROUP_CALL, false) ?: false
        outgoing = intent?.getBooleanExtra(EXTRA_OUTGOING, false) ?: false
        connected = intent?.getBooleanExtra(EXTRA_CONNECTED, false) ?: false
        connectedMonoBase = intent?.getLongExtra(EXTRA_CONNECTED_MONO_BASE, 0L) ?: 0L
        accountID = intent?.getStringExtra(EXTRA_ACCOUNT_ID).orEmpty()

        ensureChannel()
        val notification = buildNotification()
        val started = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val type = foregroundTypes()
                if (type != 0) startForeground(NOTIFY_ID, notification, type)
                else startForeground(NOTIFY_ID, notification)
            } else {
                startForeground(NOTIFY_ID, notification)
            }
            true
        }.getOrElse { false }
        if (!started) {
            stopSelf()
            return START_NOT_STICKY
        }
        foregroundStarted = true
        updateTicker()
        return START_NOT_STICKY
    }

    private fun foregroundTypes(): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return 0
        var type = 0
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        }
        if (video && ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
        }
        return type
    }

    private fun statusText(): String {
        val prefix = if (groupCall) "群" else ""
        return when {
            connected && connectedMonoBase > 0 -> {
                val elapsed = ((SystemClock.elapsedRealtime() - connectedMonoBase).coerceAtLeast(0)) / 1000
                "${prefix}${if (video) "视频" else "语音"}通话 ${CallStateRules.formatDuration(elapsed)}"
            }
            connected -> "${prefix}${if (video) "视频" else "语音"}通话中"
            outgoing -> "正在呼叫对方…"
            else -> "正在连接通话…"
        }
    }

    private fun buildNotification(): Notification {
        val launch = (packageManager.getLaunchIntentForPackage(packageName) ?: Intent()).apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(CallActionReceiver.EXTRA_OPEN_CALL, true)
            if (callID.isNotBlank()) putExtra("callID", callID)
            if (accountID.isNotBlank()) putExtra(CallActionReceiver.EXTRA_ACCOUNT_ID, accountID)
        }
        val pi = PendingIntent.getActivity(
            this, 1001, launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val endIntent = Intent(this, CallActionReceiver::class.java).apply {
            action = CallActionReceiver.ACTION_END_CALL
            putExtra(CallActionReceiver.EXTRA_ACCOUNT_ID, accountID)
            putExtra(CallActionReceiver.EXTRA_CALL_ID, callID)
            putExtra(CallActionReceiver.EXTRA_GROUP_CALL, groupCall)
        }
        val endPi = PendingIntent.getBroadcast(
            this, "end-call:$accountID:$callID".hashCode(), endIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val smallIcon = resources.getIdentifier("ic_aim_logo", "drawable", packageName).takeIf { it != 0 }
            ?: applicationInfo.icon
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(smallIcon)
            .setContentTitle(title)
            .setContentText(statusText())
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(pi)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "挂断", endPi)
        return builder.build()
    }

    private fun updateTicker() {
        ticker?.let { handler.removeCallbacks(it) }
        if (!connected || connectedMonoBase <= 0) return
        val r = object : Runnable {
            override fun run() {
                if (!foregroundStarted) return
                runCatching {
                    getSystemService(NotificationManager::class.java)?.notify(NOTIFY_ID, buildNotification())
                }
                handler.postDelayed(this, 1000)
            }
        }
        ticker = r
        handler.postDelayed(r, 1000)
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "通话中", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "正在进行的语音/视频通话"
                    setShowBadge(false)
                    setSound(null, null)
                    enableVibration(false)
                },
            )
        }
    }

    override fun onDestroy() {
        ticker?.let { handler.removeCallbacks(it) }
        ticker = null
        foregroundStarted = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.aim.core.rtc.action.START_CALL"
        const val ACTION_STOP = "com.aim.core.rtc.action.STOP_CALL"
        const val EXTRA_TITLE = "title"
        const val EXTRA_VIDEO = "video"
        const val EXTRA_CALL_ID = "call_id"
        const val EXTRA_GROUP_CALL = "group_call"
        const val EXTRA_OUTGOING = "outgoing"
        const val EXTRA_CONNECTED = "connected"
        const val EXTRA_CONNECTED_MONO_BASE = "connected_mono_base"
        const val EXTRA_ACCOUNT_ID = "aim_account_id"
        private const val CHANNEL_ID = "aim_active_call"
        private const val NOTIFY_ID = 1001
    }
}