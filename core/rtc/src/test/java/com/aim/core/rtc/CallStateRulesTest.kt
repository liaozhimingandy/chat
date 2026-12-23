package com.aim.core.rtc

import org.junit.Assert.assertEquals
import org.junit.Test

class CallStateRulesTest {
    @Test fun outgoingIsNotConnectedBeforeServerAcceptance() {
        val phase = CallStateRules.derivePhase(
            outgoing = true, accepted = false, mediaConnected = true,
            remotePresent = true, groupCall = false,
        )
        assertEquals(CallPhase.OUTGOING, phase)
    }

    @Test fun acceptedSingleStillConnectingUntilMediaAndRemoteReady() {
        assertEquals(
            CallPhase.CONNECTING,
            CallStateRules.derivePhase(true, true, mediaConnected = false, remotePresent = false, groupCall = false),
        )
        assertEquals(
            CallPhase.CONNECTING,
            CallStateRules.derivePhase(true, true, mediaConnected = true, remotePresent = false, groupCall = false),
        )
        assertEquals(
            CallPhase.CONNECTED,
            CallStateRules.derivePhase(true, true, mediaConnected = true, remotePresent = true, groupCall = false),
        )
    }

    @Test fun groupStillConnectingWithoutRemoteParticipant() {
        assertEquals(
            CallPhase.CONNECTING,
            CallStateRules.derivePhase(true, true, mediaConnected = true, remotePresent = false, groupCall = true),
        )
        assertEquals(
            CallPhase.CONNECTED,
            CallStateRules.derivePhase(true, true, mediaConnected = true, remotePresent = true, groupCall = true),
        )
    }

    @Test fun mediaReconnectingEntersReconnectingInsteadOfEnding() {
        assertEquals(
            CallPhase.RECONNECTING,
            CallStateRules.derivePhase(true, true, mediaConnected = true, remotePresent = true, groupCall = false, mediaReconnecting = true),
        )
    }

    @Test fun timerAnchorsToServerConnectedAtUsingMonotonicClock() {
        val base = CallStateRules.connectedMonoBase(
            nowElapsedMs = 100_000L,
            nowEpochMs = 1_000_000L,
            serverConnectedAt = 998_000L,
        )
        assertEquals(98_000L, base)
        assertEquals(2L, CallStateRules.elapsedSeconds(100_000L, base))
    }

    @Test fun timerFallsBackToMediaConnectionMonotonicStart() {
        val base = CallStateRules.connectedMonoBase(nowElapsedMs = 100_000L, nowEpochMs = 1_000_000L, serverConnectedAt = 0L)
        assertEquals(100_000L, base)
        assertEquals(0L, CallStateRules.elapsedSeconds(100_000L, base))
        assertEquals(3L, CallStateRules.elapsedSeconds(103_500L, base))
    }

    @Test fun formatsDurationWithHoursOnlyWhenNeeded() {
        assertEquals("00:00", CallStateRules.formatDuration(0))
        assertEquals("01:05", CallStateRules.formatDuration(65))
        assertEquals("59:59", CallStateRules.formatDuration(3599))
        assertEquals("01:01:01", CallStateRules.formatDuration(3661))
    }

    @Test fun finalDurationPrefersServerTimestamps() {
        assertEquals(
            15L,
            CallStateRules.finalDurationSeconds(
                serverStartedAt = 10_000L,
                serverEndedAt = 25_000L,
                connectedMonoBase = 100_000L,
                nowElapsedMs = 500_000L,
                wasConnected = true,
            ),
        )
        assertEquals(
            7L,
            CallStateRules.finalDurationSeconds(
                serverStartedAt = 10_000L,
                serverEndedAt = 0L,
                connectedMonoBase = 100_000L,
                nowElapsedMs = 107_900L,
                wasConnected = true,
            ),
        )
        assertEquals(
            0L,
            CallStateRules.finalDurationSeconds(10_000L, 25_000L, 0L, 0L, wasConnected = false),
        )
    }
}