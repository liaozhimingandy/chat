package com.aim.core.notification

import com.aim.core.common.AimAppState
import com.aim.core.common.AimSoundPlayer
import com.aim.core.common.AimVoicePlayer
import com.aim.core.model.CapabilityNotes
import com.aim.core.model.ContentTypes
import com.aim.core.model.MessageBody
import com.aim.core.model.MessageContent
import com.aim.core.model.ConversationIds
import com.aim.core.sdk.AimSdkManager
import com.aim.core.sdk.ConversationRepository
import com.aim.core.sdk.SdkConnectionState
import com.aim.core.sdk.event.AimSdkEvent
import com.aim.core.storage.SettingsStore
import org.json.JSONObject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Local notifications triggered by real SDK events while the process is alive.
 * Background delivery without a living process requires FCM, which is currently BLOCKED
 * (no google-services.json / server push configuration); nothing here pretends to be FCM.
 */
@Singleton
class NotificationCoordinator @Inject constructor(
    private val sdk: AimSdkManager,
    private val settings: SettingsStore,
    private val helper: NotificationHelper,
    private val conversations: ConversationRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val messageMutex = Mutex()
    private val localUnread = ConcurrentHashMap<String, Int>()
    @Volatile
    private var knownAccountID: String = ""

    val fcmStatus: String = CapabilityNotes.FCM

    init {
        scope.launch {
            sdk.connectionState.collect { conn ->
                when (conn) {
                    SdkConnectionState.CONNECTED -> {
                        val uid = sdk.currentUserID()
                        if (uid.isNotBlank()) knownAccountID = uid
                    }
                    SdkConnectionState.LOGGED_OUT, SdkConnectionState.CLOSED,
                    SdkConnectionState.KICKED, SdkConnectionState.TOKEN_EXPIRED -> {
                        val uid = knownAccountID.ifBlank { sdk.currentUserID() }
                        if (uid.isNotBlank()) {
                            helper.clearAllFor(uid)
                            localUnread.keys.removeIf { it.startsWith("$uid|") }
                        }
                        synchronized(localUnread) { localUnread.clear() }
                        knownAccountID = ""
                        AimSoundPlayer.stopIncomingRing()
                        AimSoundPlayer.releaseAll()
                        AimVoicePlayer.reset()
                    }
                    else -> Unit
                }
            }
        }
        scope.launch {
            sdk.events.collect { event ->
                when (event) {
                    is AimSdkEvent.MessageReceived -> scope.launch { handleMessage(event) }
                    is AimSdkEvent.Rtc -> scope.launch { handleRtc(event) }
                    else -> Unit
                }
            }
        }
    }

    private fun conversationIdOf(event: AimSdkEvent.MessageReceived, me: String): String {
        val m = event.message
        return if (m.groupID.isNotBlank() || m.sessionType == 3) {
            ConversationIds.group(m.groupID)
        } else {
            ConversationIds.direct(m.sendID, me)
        }
    }

    private suspend fun handleMessage(event: AimSdkEvent.MessageReceived) = messageMutex.withLock {
        val me = sdk.currentUserID()
        if (me.isBlank()) return@withLock
        knownAccountID = me
        val m = event.message
        // Own messages never trigger incoming message notifications or sounds.
        if (m.isMine || m.sendID == me) return@withLock
        val enabled = settings.notificationsEnabled.first()
        if (!enabled) return@withLock
        val dnd = settings.dndEnabled.first()
        val soundEnabled = settings.messageSoundEnabled.first()
        val preview = settings.notificationPreviewEnabled.first()

        val convID = conversationIdOf(event, me)
        if (convID.isBlank() || convID == "si_$me") return@withLock
        // The conversation currently visible in the foreground suppresses duplicate alerts.
        if (AimAppState.appInForeground && AimAppState.currentConversationID == convID) return@withLock

        var item = conversations.state.value.items.firstOrNull { it.conversationID == convID }
        if (item == null) {
            // ConversationRepository refreshes shortly after MessageReceived; give it one short chance
            // to supply title/mute metadata without blocking the event stream.
            delay(220)
            item = conversations.state.value.items.firstOrNull { it.conversationID == convID }
        }
        val muted = item?.muted == true
        val sender = m.senderNickname.ifBlank {
            if (m.groupID.isNotBlank()) m.sendID else (item?.title ?: m.sendID)
        }
        val title = item?.title?.ifBlank { null }
            ?: if (m.groupID.isNotBlank()) (m.groupID.ifBlank { "群聊" }) else sender.ifBlank { "AIM 新消息" }
        val body = runCatching { m.preview }.getOrNull()?.ifBlank { null } ?: "[新消息]"
        // 只有真实 @ 到当前登录用户的群消息才使用 @ 提醒文案；未命中的群成员按普通消息通知。
        val atMe = runCatching {
            if (m.contentType != ContentTypes.AT_TEXT) false else {
                val at = MessageContent.decode(m) as? MessageBody.AtText
                at?.mentions?.any { it.isAll || it.userID == me } == true
            }
        }.getOrDefault(false)
        val notificationTitle = if (atMe) "${title}（有人@你）" else title
        val notificationBody = if (atMe) "@你：$body" else body
        val time = m.sendTime.takeIf { it > 0 } ?: event.receivedAt
        // ConversationRepository refresh is asynchronous, so item.unreadCount may lag one or
        // more events behind. Keep a monotonic local estimate and take the larger value so
        // consecutive messages cannot regress the displayed unread count to a stale "1".
        val key = "$me|$convID"
        val localCount = localUnread.merge(key, 1, Int::plus) ?: 1
        val unread = maxOf(item?.unreadCount ?: 0, localCount)

        val vibrateSetting = settings.vibrationEnabled.first()
        // 「这条消息该不该提醒」统一由 SDK 判定（im.notificationPolicy）：接收选项、静音、
        // 免打扰、被 @ 时恢复提醒、前台会话抑制这些规则在 Android / iOS 共用同一份实现。
        // 端上只负责把用户偏好（总开关/提示音/振动）和当前状态填进请求，再落地通知栏与声音。
        val policy = runCatching {
            sdk.ensureClient().im.notificationPolicy(
                JSONObject()
                    .put("conversationID", convID)
                    .put("recvMsgOpt", if (muted) 2 else 0)
                    .put("groupAtType", if (atMe) 1 else 0)
                    .put("foregroundConversationID", AimAppState.currentConversationID.orEmpty())
                    .put("appInForeground", AimAppState.appInForeground)
                    .put("nowMS", time)
                    // Android 侧免打扰目前只有开关、没有时段：SDK 里 start==end 表示「全天」
                    .put("dnd", JSONObject().put("enabled", dnd).put("startMinute", 0).put("endMinute", 0)),
            )
        }.getOrNull()
        if (policy == null || !policy.notify) {
            // 微信行为：正在看这个会话时不推通知栏，只给应用内提示音（静音会话不发提示音）。
            if (policy?.reason == "foreground_conversation" && soundEnabled && !muted) AimSoundPlayer.playMessage()
            return@withLock
        }
        // 后台：提示音交给 Android 通知渠道播放 message.wav。
        helper.postMessage(
            accountID = me,
            conversationID = convID,
            conversationTitle = notificationTitle,
            sender = sender,
            body = notificationBody,
            time = time,
            unreadCount = unread,
            previewVisible = preview,
            soundViaChannel = policy.sound && soundEnabled,
            vibrate = policy.vibrate && vibrateSetting,
        )
    }

    private suspend fun handleRtc(event: AimSdkEvent.Rtc) {
        val me = sdk.currentUserID()
        if (me.isBlank()) return
        knownAccountID = me
        val type = event.type
        val data = event.data
        val callID = event.callID.ifBlank { data.callID }
        val isGroup = type.startsWith("rtc.group.call.")
        when {
            type == "rtc.call.incoming" -> {
                if (callID.isBlank()) return
                if (!settings.notificationsEnabled.first()) return
                AimSoundPlayer.startIncomingRing(callID)
                val caller = data.callerID
                val name = runCatching {
                    sdk.ensureClient().user.usersInfo(listOf(caller)).firstOrNull()?.nickname
                }.getOrNull().orEmpty().ifBlank { caller.ifBlank { "AIM 来电" } }
                helper.postIncomingCall(
                    accountID = me,
                    callID = callID,
                    title = name,
                    video = data.video || data.callType == 2,
                    groupCall = false,
                )
            }
            type == "rtc.group.call.incoming" -> {
                if (callID.isBlank()) return
                if (!settings.notificationsEnabled.first()) return
                AimSoundPlayer.startIncomingRing(callID)
                val groupID = data.groupID
                val groupName = runCatching {
                    sdk.ensureClient().im.groupsInfo(listOf(groupID)).firstOrNull()?.groupName
                }.getOrNull().orEmpty().ifBlank { groupID.ifBlank { "群通话" } }
                helper.postIncomingCall(
                    accountID = me,
                    callID = callID,
                    title = groupName,
                    video = data.video || data.callType == 2,
                    groupCall = true,
                )
            }
            isTerminalOrAnswered(type) && callID.isNotBlank() -> {
                AimSoundPlayer.stopIncomingRing(callID)
                helper.cancelIncomingCall(me)
            }
            "rtc.media.disconnected" == type || "rtc.media.failed" == type -> {
                // Media going down does not by itself prove the business call ended; keep the
                // business notification/ring cleanup driven by explicit call lifecycle events.
            }
        }
    }

    private fun isTerminalOrAnswered(type: String): Boolean {
        if (!type.startsWith("rtc.call.") && !type.startsWith("rtc.group.call.")) return false
        val suffix = type.substringAfterLast('.')
        // "accepted"/"connected"/"disconnected" are intentionally excluded: for a group call,
        // another participant accepting or a transient media disconnect must not dismiss this
        // user's still-ringing invitation. User-initiated accept/reject paths cancel explicitly.
        return suffix in setOf("rejected", "cancel", "cancelled", "canceled", "ended", "failed", "timeout")
    }

    /** Dismiss a conversation's notification and reset its locally tracked unread counter. */
    fun clearConversation(accountID: String, conversationID: String) {
        if (accountID.isBlank() || conversationID.isBlank()) return
        localUnread.remove("$accountID|$conversationID")
        helper.clearMessage(accountID, conversationID)
    }
}

/** FCM availability facts; no fake push service is registered. */
object FcmCapability {
    const val CONFIGURED = false
    const val STATUS = "BLOCKED: google-services.json/服务端 FCM 推送配置未提供"
}