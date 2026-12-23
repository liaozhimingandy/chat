package com.aim.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AtTextMentionTest {
    private fun msg(type: Int, content: String) = ChatMessage(
        clientMsgID = "c", serverMsgID = "", sendID = "u1", recvID = "", groupID = "g1",
        sessionType = 3, contentType = type, content = content, sendTime = 0, status = MessageStatus.SENT,
    )

    @Test
    fun structuredMentionsAreDecodedWithUTF16Offsets() {
        val raw = """{"text":"😀 @张三 和 @所有人","mentions":[{"type":"user","userID":"u1","displayName":"张三","start":3,"length":3,"order":0},{"type":"all","userID":"AtAllTag","displayName":"所有人","start":9,"length":4,"order":1}],"atUserList":["u1","AtAllTag"]}"""
        val body = MessageContent.decode(msg(ContentTypes.AT_TEXT, raw)) as MessageBody.AtText
        assertEquals("😀 @张三 和 @所有人", body.text)
        assertEquals(2, body.mentions.size)
        assertEquals("u1", body.mentions[0].userID)
        assertEquals(3, body.mentions[0].start)
        assertEquals(3, body.mentions[0].length)
        assertTrue(body.mentions[1].isAll)
        assertEquals("@张三", body.mentions[0].label)
    }

    @Test
    fun legacyAtUserListFallsBackToDerivedMentions() {
        val raw = """{"text":"你好 @李四 看下","atUserList":["u2"],"atUsersInfo":[{"atUserID":"u2","groupNickname":"李四"}]}"""
        val body = MessageContent.decode(msg(ContentTypes.AT_TEXT, raw)) as MessageBody.AtText
        assertEquals(1, body.mentions.size)
        assertEquals("u2", body.mentions[0].userID)
        assertEquals("李四", body.mentions[0].displayName)
        assertEquals(3, body.mentions[0].start)
        assertEquals(3, body.mentions[0].length)
    }

    @Test
    fun conversationMentionLabelFollowsGroupAtType() {
        var item = ConversationItem(conversationID = "g:1", isGroup = true, peerID = "", title = "群")
        item = item.copy(groupAtType = 1)
        assertEquals("[有人@我]", item.mentionLabel)
        item = item.copy(groupAtType = 2)
        assertEquals("[@所有人]", item.mentionLabel)
        item = item.copy(groupAtType = 3)
        assertEquals("[有人@我]", item.mentionLabel)
        item = item.copy(groupAtType = 0)
        assertFalse(item.hasMentionReminder)
        assertEquals("", item.mentionLabel)
    }
}