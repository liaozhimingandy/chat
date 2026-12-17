package com.aim.core.sdk

import com.aim.core.common.AimError
import com.aim.core.model.CapabilityNotes
import com.aim.core.model.ChatMessage
import com.aim.core.model.ConversationIds
import com.aim.core.model.MessageContent
import com.aim.core.model.MessagePage
import com.aim.core.model.MessageStatus
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MessageRepository @Inject constructor(
    private val sdk: AimSdkManager,
) {
    suspend fun loadHistory(conversationID: String, startClientMsgID: String = "", count: Int = 30): MessagePage {
        val raw = sdk.rawCallJson("im.history", JSONObject()
            .put("conversationID", conversationID)
            .put("startClientMsgID", startClientMsgID)
            .put("count", count))
        val arr = raw.optJSONArray("messageList")
        val rawLength = arr?.length() ?: 0
        val messages = if (arr == null) emptyList() else (0 until arr.length())
            .mapNotNull { i -> arr.optJSONObject(i)?.let(MessageContent::decodeRawJson) }
            .sortedBy { it.sendTime }
        val nextCursor = messages.firstOrNull()?.clientMsgID.orEmpty()
        val isEnd = raw.optBoolean("isEnd", rawLength < count) || rawLength < count || nextCursor.isBlank()
        return MessagePage(messages, isEnd, nextCursor)
    }

    suspend fun sendText(conversationID: String, text: String): ChatMessage {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) throw AimError(1001, "消息内容不能为空")
        val uid = sdk.currentUserID().ifBlank { throw AimError(AimError.AUTH, "未登录") }
        if (ConversationIds.isGroup(conversationID)) {
            throw AimError(AimError.CAPABILITY, CapabilityNotes.GROUP_SEND, "capability_unavailable")
        }
        val peer = ConversationIds.peerOf(conversationID, uid)
        if (peer.isBlank()) throw AimError(1001, "无法解析单聊会话对端")
        val client = sdk.ensureClient()
        val sent = client.im.sendText(peer, trimmed)
        val now = if (sent.createTime in 1..9_999_999_999L) sent.createTime * 1000 else sent.createTime.takeIf { it > 0 } ?: System.currentTimeMillis()
        return ChatMessage(
            clientMsgID = sent.clientMsgID,
            serverMsgID = sent.serverMsgID,
            sendID = sent.sendID.ifBlank { uid },
            recvID = sent.recvID.ifBlank { peer },
            groupID = "",
            sessionType = 1,
            contentType = sent.contentType.takeIf { it > 0 } ?: 101,
            content = sent.text.ifBlank { trimmed },
            sendTime = now,
            status = MessageStatus.SENT,
            seq = sent.seq,
        )
    }

    fun mediaSendUnavailable(): Nothing = throw AimError(AimError.CAPABILITY, CapabilityNotes.MEDIA_SEND, "capability_unavailable")
    fun forwardUnavailable(): Nothing = throw AimError(AimError.CAPABILITY, CapabilityNotes.FORWARD_SEND, "capability_unavailable")
    fun reactionEditUnavailable(): Nothing = throw AimError(AimError.CAPABILITY, CapabilityNotes.REACTION_EDIT, "capability_unavailable")
    fun typingUnavailable(): Nothing = throw AimError(AimError.CAPABILITY, CapabilityNotes.TYPING, "capability_unavailable")
    fun markUnreadUnavailable(): Nothing = throw AimError(AimError.CAPABILITY, CapabilityNotes.MARK_UNREAD, "capability_unavailable")

    suspend fun sdkVersion(): String = runCatching {
        sdk.invokeSyncString("GetSdkVersion").trim().trim('"').ifBlank { "unknown" }
    }.getOrDefault("unknown")
}