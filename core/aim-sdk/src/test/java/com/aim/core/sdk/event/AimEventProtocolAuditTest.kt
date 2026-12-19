package com.aim.core.sdk.event

import im.aim.sdk.AIMEventTypes
import im.aim.sdk.AIMProtocol
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AimEventProtocolAuditTest {
    @Test
    fun eventTypesAreUniqueAndCoverAuditAdditions() {
        val all = AIMEventTypes.ALL
        assertEquals(all.size, all.toSet().size)
        assertTrue(all.containsAll(listOf(
            "sdk.init_failed", "sdk.login_failed",
            "im.conn.disconnected", "im.conn.reconnecting", "im.conn.reconnect_success", "im.conn.reconnect_failed",
            "im.message.send_start", "im.business.message_received",
            "rtc.call.reconnecting", "rtc.call.reconnected", "rtc.call.track_subscribed",
            "rtc.group.call.started", "rtc.group.call.joined", "rtc.group.call.left",
            "rtc.group.call.participant_removed", "rtc.group.call.state_changed",
            "rtc.group.call.participant_track_subscribed", "rtc.group.call.peer_joined", "rtc.group.call.peer_left",
            "rtc.group.media.connected", "rtc.group.media.disconnected", "rtc.group.media.reconnecting",
            "rtc.group.media.reconnected", "rtc.group.media.failed", "rtc.group.token.expiring",
        )))
        assertEquals("aim.v1", AIMProtocol.VERSION)
    }

    @Test
    fun rtcParserKeepsTrackSidAndParticipant() {
        val data = AimEventParser.parseRtcEvent(
            JSONObject()
                .put("callID", "call-1")
                .put("groupID", "g1")
                .put("trackSID", "TR_123")
                .put("participant", JSONObject().put("userID", "u2").put("audio", true)),
            "call-1",
        )
        assertEquals("call-1", data.callID)
        assertEquals("TR_123", data.trackSid)
        assertEquals("u2", data.participant?.userID)
        assertTrue(data.groupCall)
    }

    @Test
    fun parserDistinguishesObjectArrayStringAndNullPayloads() {
        val obj = AimEventParser.parseObject("""{"clientMsgID":"c1","contentType":101,"sendID":"u1"}""")
        assertEquals("c1", obj?.optString("clientMsgID"))
        val arr = AimEventParser.parseMessageObjects("""[{"clientMsgID":"c1"},{"clientMsgID":"c2"}]""")
        assertEquals(2, arr.size)
        assertTrue(AimEventParser.parseMessageObjects("null").isEmpty())
        assertTrue(AimEventParser.parseMessageObjects("\"plain 中文😀\"").isEmpty())
    }
}