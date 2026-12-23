package com.aim.core.rtc

import android.os.SystemClock

enum class CallPhase {
    IDLE, OUTGOING, INCOMING, RINGING, CONNECTING, CONNECTED, RECONNECTING, ENDING, ENDED, FAILED;

    val isTerminal: Boolean get() = this == ENDING || this == ENDED || this == FAILED
}

/** Pure state/timer rules for the call UI so timing and terminal transitions are unit-testable. */
object CallStateRules {
    /**
     * 1:1 和群通话都必须在服务端接受后，本地媒体连接成功且房间内已有远端参与者才进入 CONNECTED。
     * 群通话发起者自己进入房间不算“有人加入”，避免无人接听/无人加入时界面提前计时。
     * Transient media loss enters RECONNECTING instead of ending.
     */
    fun derivePhase(
        outgoing: Boolean,
        accepted: Boolean,
        mediaConnected: Boolean,
        remotePresent: Boolean,
        groupCall: Boolean,
        mediaReconnecting: Boolean = false,
    ): CallPhase {
        if (accepted && mediaReconnecting) return CallPhase.RECONNECTING
        if (accepted && mediaConnected && remotePresent) return CallPhase.CONNECTED
        if (accepted) return CallPhase.CONNECTING
        return if (outgoing) CallPhase.OUTGOING else CallPhase.INCOMING
    }

    /**
     * Anchors elapsedRealtime to a server-provided epoch timestamp when available.
     * Without a server timestamp the monotonic clock starts at actual media connection time.
     */
    fun connectedMonoBase(nowElapsedMs: Long, nowEpochMs: Long, serverConnectedAt: Long): Long {
        if (serverConnectedAt <= 0) return nowElapsedMs
        val already = (nowEpochMs - serverConnectedAt).coerceAtLeast(0)
        return nowElapsedMs - already
    }

    fun elapsedSeconds(nowElapsedMs: Long, connectedMonoBase: Long): Long {
        if (connectedMonoBase <= 0) return 0
        return ((nowElapsedMs - connectedMonoBase).coerceAtLeast(0) / 1000)
    }

    fun formatDuration(seconds: Long): String {
        val s = seconds.coerceAtLeast(0)
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return if (h > 0) "%02d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
    }

    /** Server timestamps win when both are present; otherwise monotonic duration is used. */
    fun finalDurationSeconds(
        serverStartedAt: Long,
        serverEndedAt: Long,
        connectedMonoBase: Long,
        nowElapsedMs: Long,
        wasConnected: Boolean,
    ): Long {
        if (!wasConnected) return 0
        if (serverStartedAt > 0 && serverEndedAt > serverStartedAt) {
            return (serverEndedAt - serverStartedAt) / 1000
        }
        if (connectedMonoBase > 0) {
            return ((nowElapsedMs - connectedMonoBase).coerceAtLeast(0) / 1000)
        }
        return 0
    }

    fun nowElapsed(): Long = SystemClock.elapsedRealtime()
}