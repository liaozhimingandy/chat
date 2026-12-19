package com.aim.core.sdk.event

import com.aim.core.model.ChatMessage
import com.aim.core.sdk.SdkConnectionState

/**
 * 统一事件模型：SDK 回调先转换为这些 Kotlin 类型，再由 Flow 分发给业务层。
 * 事件只携带 Kotlin 数据类 / 业务模型，不携带 JSONObject 或 protobuf。
 */
sealed interface AimSdkEvent {
    val type: String
    val receivedAt: Long

    data class Connection(
        override val type: String,
        val state: SdkConnectionState,
        val error: AimSdkError? = null,
        override val receivedAt: Long = System.currentTimeMillis(),
    ) : AimSdkEvent

    data class MessageReceived(
        val message: ChatMessage,
        val offline: Boolean,
        override val receivedAt: Long = System.currentTimeMillis(),
    ) : AimSdkEvent {
        override val type: String get() = if (offline) "im.message.offline" else "im.message.new"
    }

    data class MessageAction(
        override val type: String,
        val message: ChatMessage? = null,
        val readReceipt: AimMessageReadReceipt? = null,
        val revoked: AimMessageRevoked? = null,
        val deleted: AimMessageDeleted? = null,
        override val receivedAt: Long = System.currentTimeMillis(),
    ) : AimSdkEvent

    data class MessageSendStart(
        val clientMsgID: String,
        val recvID: String = "",
        val groupID: String = "",
        override val receivedAt: Long = System.currentTimeMillis(),
    ) : AimSdkEvent {
        override val type: String get() = "im.message.send_start"
    }

    data class MessageSendProgress(
        val clientMsgID: String,
        val progress: Int,
        val recvID: String = "",
        val groupID: String = "",
        override val receivedAt: Long = System.currentTimeMillis(),
    ) : AimSdkEvent {
        override val type: String get() = "im.message.send_progress"
    }

    data class MessageSendSuccess(
        val clientMsgID: String,
        val message: ChatMessage?,
        override val receivedAt: Long = System.currentTimeMillis(),
    ) : AimSdkEvent {
        override val type: String get() = "im.message.send_success"
    }

    data class MessageSendFailed(
        val clientMsgID: String,
        val error: AimSdkError,
        override val receivedAt: Long = System.currentTimeMillis(),
    ) : AimSdkEvent {
        override val type: String get() = "im.message.send_failed"
    }

    data class Conversation(
        override val type: String,
        val conversationIDs: List<String> = emptyList(),
        val totalUnread: Int? = null,
        val syncProgress: Int? = null,
        val error: AimSdkError? = null,
        val typing: AimTypingStatus? = null,
        override val receivedAt: Long = System.currentTimeMillis(),
    ) : AimSdkEvent

    data class Friendship(
        override val type: String,
        val data: AimFriendEvent,
        override val receivedAt: Long = System.currentTimeMillis(),
    ) : AimSdkEvent

    data class Group(
        override val type: String,
        val groupID: String = "",
        val data: AimGroupEvent,
        override val receivedAt: Long = System.currentTimeMillis(),
    ) : AimSdkEvent

    data class User(
        override val type: String,
        val userID: String = "",
        val data: AimUserEvent,
        override val receivedAt: Long = System.currentTimeMillis(),
    ) : AimSdkEvent

    data class Rtc(
        override val type: String,
        val callID: String = "",
        val data: AimRtcEventData,
        override val receivedAt: Long = System.currentTimeMillis(),
    ) : AimSdkEvent

    data class BusinessMessage(
        val raw: String,
        override val receivedAt: Long = System.currentTimeMillis(),
    ) : AimSdkEvent {
        override val type: String get() = "im.business.message_received"
    }

    data class Lifecycle(
        override val type: String,
        val error: AimSdkError? = null,
        val accountID: String = "",
        override val receivedAt: Long = System.currentTimeMillis(),
    ) : AimSdkEvent
}