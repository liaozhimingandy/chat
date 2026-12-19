package com.aim.core.model

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OutboxCodecTest {
    @Test
    fun roundTripPreservesPayloadQuoteAndStatus() {
        val quoted = ChatMessage(
            clientMsgID = "c-quote", serverMsgID = "s-quote", sendID = "u1", recvID = "u2",
            groupID = "", sessionType = 1, contentType = ContentTypes.TEXT, content = "原消息",
            sendTime = 1234L, status = MessageStatus.SENT, senderNickname = "甲", senderFaceURL = "/object/a.png", seq = 9,
        )
        val entries = listOf(
            OutboxEntry(
                localID = "local_1", conversationID = "si_u1_u2", kind = "quote", text = "回复",
                quoted = quoted, content = "{\"text\":\"回复\"}", sendTime = 2000L,
                status = MessageStatus.FAILED, error = "发送失败",
            ),
            OutboxEntry(
                localID = "local_2", conversationID = "si_u1_u2", kind = "image", uri = "content://media/1",
                fileName = "a.jpg", content = "{\"fileName\":\"a.jpg\"}", sendTime = 1000L,
                status = MessageStatus.SENDING,
            ),
            OutboxEntry(
                localID = "local_3", conversationID = "si_u1_u2", kind = "location", text = "深圳",
                longitude = 114.05, latitude = 22.54, content = "{}", sendTime = 3000L,
            ),
        )
        val raw = OutboxCodec.encode(entries)
        val decoded = OutboxCodec.decode(raw)
        assertEquals(3, decoded.size)
        // Ordered by sendTime.
        assertEquals("local_2", decoded[0].localID)
        assertEquals("content://media/1", decoded[0].uri)
        assertEquals(MessageStatus.SENDING, decoded[0].status)
        assertEquals("local_1", decoded[1].localID)
        assertEquals("quote", decoded[1].kind)
        assertEquals(MessageStatus.FAILED, decoded[1].status)
        assertEquals("发送失败", decoded[1].error)
        assertEquals(quoted.clientMsgID, decoded[1].quoted?.clientMsgID)
        assertEquals(quoted.content, decoded[1].quoted?.content)
        assertEquals(quoted.sendTime, decoded[1].quoted?.sendTime)
        assertEquals(quoted.senderFaceURL, decoded[1].quoted?.senderFaceURL)
        assertEquals("local_3", decoded[2].localID)
        assertEquals(114.05, decoded[2].longitude, 0.0001)
        assertEquals(22.54, decoded[2].latitude, 0.0001)
    }

    @Test
    fun invalidOrIncompleteEntriesAreIgnored() {
        assertTrue(OutboxCodec.decode("not json").isEmpty())
        val arr = org.json.JSONArray()
            .put(JSONObject().put("localID", "").put("conversationID", "c").put("kind", "text"))
            .put(JSONObject().put("localID", "ok").put("conversationID", "c").put("kind", "text").put("text", "hi"))
            .put(JSONObject().put("localID", "badkind").put("conversationID", "c"))
        val decoded = OutboxCodec.decode(arr.toString())
        assertEquals(1, decoded.size)
        assertEquals("ok", decoded[0].localID)
        assertEquals("hi", decoded[0].text)
    }
}