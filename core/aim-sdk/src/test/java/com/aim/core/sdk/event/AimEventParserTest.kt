package com.aim.core.sdk.event

import com.aim.core.common.AimError
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AimEventParserTest {
    @Test
    fun parsesMessageArrayAndNestedMessageList() {
        val single = """{"clientMsgID":"c1","serverMsgID":"s1","sendID":"u1","recvID":"u2","sessionType":1,"contentType":101,"content":"hi","sendTime":10,"createTime":10}"""
        val array = "[$single,{\"clientMsgID\":\"c2\",\"serverMsgID\":\"s2\",\"sendID\":\"u1\",\"groupID\":\"g1\",\"sessionType\":3,\"contentType\":101,\"content\":\"yo\",\"sendTime\":11}]"
        val fromArray = AimEventParser.parseMessageObjects(array)
        assertEquals(2, fromArray.size)
        assertEquals("c1", fromArray[0].optString("clientMsgID"))

        val wrapped = JSONObject().put("messageList", org.json.JSONArray(array)).toString()
        assertEquals(2, AimEventParser.parseMessageObjects(wrapped).size)

        // 事件信封里的 payload 可能是被转义一层或两层的 JSON 字符串。
        val doubleEncoded = JSONObject.quote(JSONObject.quote(array))
        assertEquals(2, AimEventParser.parseMessageObjects(doubleEncoded).size)
    }

    @Test
    fun ignoresTypingOrUnrelatedPayloads() {
        val obj = """{"fromUserID":"u1","typingMode":1}"""
        assertTrue(AimEventParser.parseMessageObjects(obj).isEmpty())
        assertTrue(AimEventParser.parseMessageObjects("null").isEmpty())
        assertTrue(AimEventParser.parseMessageObjects("42").isEmpty())
    }

    @Test
    fun parsesConversationIdsFromSeveralShapes() {
        assertEquals(listOf("si_a_b", "sg_9"), AimEventParser.parseConversationIDs("""["si_a_b","sg_9"]"""))
        assertEquals(
            listOf("si_x_y"),
            AimEventParser.parseConversationIDs("""[{"conversationID":"si_x_y","unreadCount":2}]"""),
        )
        assertEquals(listOf("sg_7"), AimEventParser.parseConversationIDs("""{"conversationIDList":["sg_7"]}"""))
        assertTrue(AimEventParser.parseConversationIDs("").isEmpty())
    }

    @Test
    fun classifiesConnectionFailures() {
        val token = AimEventParser.connectionError("token_invalid", JSONObject(), "u1")
        assertEquals(AimErrorSource.TOKEN, token.source)
        val server = AimEventParser.connectionError("failed", JSONObject().put("errMsg", "connection closed by peer"), "u1")
        assertEquals(AimErrorSource.SERVER, server.source)
        val network = AimEventParser.connectionError("failed", JSONObject().put("errCode", 10003).put("errMsg", "dial tcp: i/o timeout"), "u1")
        assertEquals(AimErrorSource.NETWORK, network.source)
        assertTrue(network.toAimError().retryable)
    }

    @Test
    fun sdkErrorCarriesSourceAccountTimeAndCorrelation() {
        val sdkError = AimSdkError(
            source = AimErrorSource.MESSAGE,
            code = 1405,
            message = "对方尚未添加你为好友",
            occurredAt = 1234L,
            userId = "u1",
            correlationId = "cmsg-1",
        )
        val appError = sdkError.toAimError()
        assertEquals("message", appError.source)
        assertEquals(1234L, appError.occurredAt)
        assertEquals("u1", appError.userId)
        assertEquals("cmsg-1", appError.correlationId)
        assertFalse(appError.retryable)
        val back = AimSdkError.from(AimError(500, "http", kind = "http", source = "http", correlationId = "req-9"))
        assertEquals(AimErrorSource.HTTP, back.source)
        assertEquals("req-9", back.correlationId)
    }
}