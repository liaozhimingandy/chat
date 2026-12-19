package com.aim.core.rtc

import org.junit.Assert.assertEquals
import org.junit.Test

class CallParticipantUiTest {
    @Test fun prefersNicknameThenLocalFallbackThenUserID() {
        assertEquals("小明", CallParticipantUi(userID = "u1", nickname = "小明").displayName)
        assertEquals("我", CallParticipantUi(userID = "u2", isLocal = true).displayName)
        assertEquals("u3", CallParticipantUi(userID = "u3").displayName)
        assertEquals("成员", CallParticipantUi(userID = "").displayName)
    }

    @Test fun activeCallDisplayTitleUsesGroupNameOrPeerName() {
        assertEquals("项目群", ActiveCallUi(callID = "c1", groupCall = true, peerName = "项目群").displayTitle)
        assertEquals("好友", ActiveCallUi(callID = "c2", peerID = "u1", peerName = "好友").displayTitle)
        assertEquals("u1", ActiveCallUi(callID = "c3", peerID = "u1").displayTitle)
    }

    @Test fun groupParticipantCarriesProfileAndSpeakingStateDefaults() {
        val p = CallParticipantUi(userID = "u1", identity = "u1_android", nickname = "小明", faceURL = "http://host/f.jpg")
        assertEquals("小明", p.displayName)
        assertEquals("http://host/f.jpg", p.faceURL)
        val call = ActiveCallUi(callID = "c1", groupCall = true, participants = listOf(p), speakingIdentities = setOf("u1_android"))
        assertEquals(listOf(p), call.participants)
        assertEquals(setOf("u1_android"), call.speakingIdentities)
    }
}