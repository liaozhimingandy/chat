package com.aim.core.notification

import com.aim.core.model.CapabilityNotes
import com.aim.core.sdk.AimSdkManager
import com.aim.core.storage.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Local notifications triggered by real SDK events while the process is alive.
 * This is NOT FCM push; FCM status is reported as BLOCKED until google-services.json is provided.
 */
@Singleton
class NotificationCoordinator @Inject constructor(
    private val sdk: AimSdkManager,
    private val settings: SettingsStore,
    private val helper: NotificationHelper,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val fcmStatus: String = CapabilityNotes.FCM

    init {
        scope.launch {
            sdk.signals.collect { signal ->
                when (signal.type) {
                    "im.message.new", "im.message.offline" -> {
                        delay(600)
                        val enabled = settings.notificationsEnabled.first()
                        val dnd = settings.dndEnabled.first()
                        if (enabled && !dnd) notifyLatestUnread()
                    }
                    "rtc.call.incoming" -> {
                        if (settings.notificationsEnabled.first() && !settings.dndEnabled.first()) {
                            runCatching {
                                val incoming = sdk.ensureClient().rtc.incomingCalls().firstOrNull()
                                if (incoming != null) {
                                    helper.postIncomingCall(incoming.callID, incoming.callerID.ifBlank { "AIM 来电" }, incoming.isVideo)
                                }
                            }
                        }
                    }
                    "rtc.group.call.incoming" -> {
                        if (settings.notificationsEnabled.first() && !settings.dndEnabled.first()) {
                            runCatching {
                                val incoming = sdk.ensureClient().group.incoming().firstOrNull()
                                if (incoming != null) {
                                    helper.postIncomingCall(incoming.callID, "群通话来电", incoming.callType == 2)
                                }
                            }
                        }
                    }
                    "rtc.call.ended", "rtc.group.call.ended" -> Unit
                }
            }
        }
    }

    private suspend fun notifyLatestUnread() {
        val uid = sdk.currentUserID()
        if (uid.isBlank()) return
        runCatching {
            val convs = sdk.ensureClient().im.conversations().filter { it.unreadCount > 0 }
            if (convs.isEmpty()) return
            val top = convs.maxByOrNull { it.unreadCount } ?: return
            val total = convs.sumOf { it.unreadCount }
            val title = top.showName.ifBlank { "AIM 新消息" }
            val body = if (total > 1) "你有 $total 条未读消息" else "你收到一条新消息"
            helper.postMessage(top.conversationID, title, body)
        }
    }
}

/** FCM availability facts; no fake push service is registered. */
object FcmCapability {
    const val CONFIGURED = false
    const val STATUS = "BLOCKED: google-services.json/服务端 FCM 推送配置未提供"
}