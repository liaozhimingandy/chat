package com.aim.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageRevokePolicyTest {
    private val now = 2_000_000L
    private fun message(
        id: String = "client-1",
        sendID: String = "alice",
        sendTime: Long = now - 1_000L,
        contentType: Int = ContentTypes.TEXT,
        status: Int = MessageStatus.SENT,
        content: String = "hello",
        senderNickname: String = "Alice",
        sessionType: Int = 1,
    ) = ChatMessage(
        clientMsgID = id,
        serverMsgID = "server-1",
        sendID = sendID,
        recvID = "bob",
        groupID = "",
        sessionType = sessionType,
        contentType = contentType,
        content = content,
        sendTime = sendTime,
        status = status,
        senderNickname = senderNickname,
    )

    @Test fun ownSentMessageWithinTwoMinutesCanBeRevoked() {
        assertTrue(MessageRevokePolicy.canRevoke(message(sendTime = now - 119_999L), "alice", now))
        assertTrue(MessageRevokePolicy.canRevoke(message(sendTime = now - MessageRevokePolicy.WINDOW_MS), "alice", now))
    }

    @Test fun expiredOwnMessageCannotBeRevoked() {
        assertFalse(MessageRevokePolicy.canRevoke(message(sendTime = now - MessageRevokePolicy.WINDOW_MS - 1L), "alice", now))
        assertFalse(MessageRevokePolicy.canRevoke(message(sendTime = 0L), "alice", now))
        assertFalse(MessageRevokePolicy.canRevoke(message(sendTime = now + 1_000L), "alice", now))
    }

    @Test fun otherUsersMessageCannotBeRevoked() {
        assertFalse(MessageRevokePolicy.canRevoke(message(sendID = "bob"), "alice", now))
    }

    @Test fun pendingLocalOrFailedMessagesCannotBeRevoked() {
        assertFalse(MessageRevokePolicy.canRevoke(message(id = "local_123"), "alice", now))
        assertFalse(MessageRevokePolicy.canRevoke(message(status = MessageStatus.SENDING), "alice", now))
        assertFalse(MessageRevokePolicy.canRevoke(message(status = MessageStatus.FAILED), "alice", now))
    }

    @Test fun noticeAndAlreadyRevokedMessagesCannotBeRevoked() {
        assertFalse(MessageRevokePolicy.canRevoke(message(contentType = ContentTypes.REVOKE_NOTIFICATION), "alice", now))
        assertFalse(MessageRevokePolicy.canRevoke(message(contentType = ContentTypes.DELETE_NOTIFICATION), "alice", now))
        assertFalse(MessageRevokePolicy.canRevoke(message(contentType = ContentTypes.REVOKE), "alice", now))
    }

    @Test fun groupOwnMessageWithinWindowIsAllowed() {
        assertTrue(MessageRevokePolicy.canRevoke(message(sessionType = 3), "alice", now))
    }

    @Test fun revokedNoticeTextUsesReadableActorInsteadOfRawJson() {
        val original = message(sendTime = now, senderNickname = "Alice")
        val revoked = MessageContent.asRevokedNotice(original, revokerID = "alice", revokerNickname = "Alice", revokeTime = now + 500)
        assertTrue(revoked.isRevoked)
        assertEquals(ContentTypes.REVOKE_NOTIFICATION, revoked.contentType)
        val body = MessageContent.decode(revoked)
        assertTrue(body is MessageBody.Notice)
        assertEquals("消息已撤回", (body as MessageBody.Notice).label)
        assertEquals("你撤回了一条消息", MessageContent.revokedNoticeText(revoked, "alice", isGroup = false))
        assertEquals("对方撤回了一条消息", MessageContent.revokedNoticeText(revoked, "bob", isGroup = false))
        assertEquals("Alice撤回了一条消息", MessageContent.revokedNoticeText(revoked, "bob", isGroup = true))
    }
}