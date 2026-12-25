package com.aim.core.rtc

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import com.aim.core.common.AimError
import com.aim.core.common.AimSoundPlayer
import com.aim.core.common.AimVoicePlayer
import com.aim.core.common.CallActionBridge
import com.aim.core.common.CallActionHandler
import com.aim.core.common.CallAudioController
import com.aim.core.model.CallHistoryEntry
import com.aim.core.sdk.AimSdkManager
import com.aim.core.sdk.SdkConnectionState
import com.aim.core.sdk.event.AimSdkEvent
import com.aim.core.storage.SettingsStore
import dagger.hilt.android.qualifiers.ApplicationContext
import im.aim.sdk.AIMCall
import im.aim.sdk.AIMGroupCall
import io.livekit.android.events.ParticipantEvent
import io.livekit.android.events.RoomEvent
import io.livekit.android.room.Room
import io.livekit.android.room.track.VideoTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Collections
import javax.inject.Inject
import javax.inject.Singleton

data class CallParticipantUi(
    val userID: String,
    val deviceID: String = "",
    val identity: String = "",
    val stateName: String = "",
    val isLocal: Boolean = false,
    val nickname: String = "",
    val faceURL: String = "",
) {
    val displayName: String get() = nickname.ifBlank { if (isLocal) "我" else userID.ifBlank { "成员" } }
}

data class LiveVideoTrack(
    val identity: String,
    val track: VideoTrack,
    val local: Boolean = false,
)

data class ActiveCallUi(
    val callID: String,
    val groupCall: Boolean = false,
    val groupID: String = "",
    val video: Boolean = false,
    val peerID: String = "",
    val peerName: String = "",
    val outgoing: Boolean = true,
    val phase: CallPhase = CallPhase.IDLE,
    val connected: Boolean = false,
    val mediaConnected: Boolean = false,
    val accepted: Boolean = false,
    val mediaReconnecting: Boolean = false,
    val ending: Boolean = false,
    val businessStateName: String = "",
    val participants: List<CallParticipantUi> = emptyList(),
    /** LiveKit identities of currently active speakers, updated from RoomEvent.ActiveSpeakersChanged. */
    val speakingIdentities: Set<String> = emptySet(),
    val localAudioEnabled: Boolean = true,
    val localVideoEnabled: Boolean = false,
    val speakerEnabled: Boolean = false,
    val startedAt: Long = 0,
    val answeredAt: Long = 0,
    /** Shared server timestamp used as the call start when available; 0 means server gap. */
    val connectedAt: Long = 0,
    /** Monotonic anchor for the UI timer; set when media actually becomes CONNECTED. */
    val connectedMonoBase: Long = 0,
    val endedAt: Long = 0,
    val finalDurationSeconds: Long = 0,
    val endReason: String = "",
    val errorMessage: String? = null,
    val maxParticipants: Int = 9,
    /** Official LiveKit SDK objects borrowed from the AAR media engine Room for native video rendering. */
    val mediaRoom: Room? = null,
    val localVideoTrack: VideoTrack? = null,
    val remoteVideoTracks: List<LiveVideoTrack> = emptyList(),
) {
    val displayTitle: String get() = peerName.ifBlank { if (groupCall) "群通话" else peerID }
}

data class IncomingCallUi(
    val callID: String,
    val groupCall: Boolean = false,
    val groupID: String = "",
    val peerID: String = "",
    val peerName: String = "",
    val video: Boolean = true,
    val businessStateName: String = "",
)

data class CallsState(
    val active: ActiveCallUi? = null,
    val incoming: IncomingCallUi? = null,
    val history: List<CallHistoryEntry> = emptyList(),
    val error: String? = null,
)

@Singleton
class CallRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val sdk: AimSdkManager,
    private val settings: SettingsStore,
) : CallActionHandler {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow(CallsState())
    val state: StateFlow<CallsState> = _state.asStateFlow()

    private var groupMemberCacheID: String = ""
    private var groupMemberCache: Map<String, Pair<String, String>> = emptyMap()
    private var historyUserID: String = ""
    private var observedRoom: Room? = null
    private var roomCollectorJob: Job? = null
    private var serviceSignature: String? = null
    private var cameraRetryCallID: String = ""
    private var cameraRetryCount: Int = 0

    private val finalizedCallIDs = Collections.synchronizedSet(LinkedHashSet<String>())
    private val recordedCallIDs = Collections.synchronizedSet(LinkedHashSet<String>())
    private val dismissedIncomingCallIDs = Collections.synchronizedSet(LinkedHashSet<String>())

    private companion object {
        /** 本地视频轨迟迟不出现时的重试次数（每次间隔递增 700ms）。 */
        const val CAMERA_RETRY_LIMIT = 4

        /** 本地仍处于 connecting 且无任何媒体超过该时长，视为残留通话。 */
        const val LOCAL_STALE_CALL_MS = 20_000L
    }

    init {
        CallActionBridge.handler = this
        scope.launch {
            sdk.connectionState.collect { conn ->
                when (conn) {
                    SdkConnectionState.CONNECTED -> {
                        loadHistory()
                        runCatching { reconcileActive() }
                        runCatching { recoverStaleCallOnConnect() }
                    }
                    SdkConnectionState.CLOSED, SdkConnectionState.LOGGED_OUT,
                    SdkConnectionState.KICKED, SdkConnectionState.TOKEN_EXPIRED -> resetAll()
                    else -> Unit
                }
            }
        }
        scope.launch {
            sdk.events.collect { event ->
                if (event !is AimSdkEvent.Rtc) return@collect
                val type = event.type
                val data = event.data
                val callID = event.callID.ifBlank { data.callID }
                val isGroup = type.startsWith("rtc.group.call.")
                when {
                    type == "rtc.call.incoming" -> scope.launch {
                        onSingleIncomingEvent(callID, data.callerID, data.video || data.callType == 2, data.stateName)
                    }
                    type == "rtc.group.call.incoming" -> scope.launch {
                        onGroupIncomingEvent(callID, data.groupID, data.initiatorID, data.video || data.callType == 2, data.stateName)
                    }
                    isAcceptedEvent(type) && callID.isNotBlank() -> scope.launch { onAcceptedEvent(isGroup, callID) }
                    isRejectedOrCancelledEvent(type) && callID.isNotBlank() -> scope.launch {
                        onTerminalEvent(isGroup, callID, data.reason.ifBlank { type.substringAfterLast('.') }, failed = false)
                    }
                    isEndedOrFailedEvent(type) && callID.isNotBlank() -> scope.launch {
                        onTerminalEvent(isGroup, callID, data.reason.ifBlank { type.substringAfterLast('.') }, failed = type.endsWith("failed") || type.endsWith("timeout"))
                    }
                    type == "rtc.media.connected" -> {
                        syncMediaSnapshot()
                    }
                    type == "rtc.media.disconnected" -> {
                        updateActiveIfNotTerminal { it.copy(mediaConnected = false, connected = false, mediaReconnecting = true, phase = if (it.connected || it.connectedMonoBase > 0) CallPhase.RECONNECTING else it.phase) }
                        syncCallService()
                    }
                    type == "rtc.media.failed" -> scope.launch {
                        val a = _state.value.active ?: return@launch
                        finalizeRemoteTerminal(a.callID, a.groupCall, data.reason.ifBlank { "rtc_media_failed" }, failed = true)
                    }
                    type == "rtc.call.reconnecting" || type == "rtc.group.call.reconnecting" -> {
                        updateActiveIfNotTerminal { if (it.connected || it.connectedMonoBase > 0) it.copy(mediaReconnecting = true, connected = false, phase = CallPhase.RECONNECTING) else it }
                        syncCallService()
                    }
                    type == "rtc.call.reconnected" || type == "rtc.group.call.reconnected" -> {
                        updateActiveIfNotTerminal { it.copy(mediaReconnecting = false) }
                        syncMediaSnapshot()
                    }
                    type == "rtc.call.track_subscribed" || type.endsWith(".participant_joined") || type.endsWith(".participant_left") -> {
                        syncMediaSnapshot()
                        if (isGroup) scope.launch { runCatching { reconcileActive() } }
                    }
                }
            }
        }
        // Bridges the public LiveKit Room / tracks from AIMMediaEngine into Compose renderers and
        // observes real media lifecycle events alongside server business events.
        scope.launch {
            var lastReconcile = 0L
            while (isActive) {
                val active = _state.value.active
                val engine = sdk.mediaEngineOrNull()
                val room = if (active != null && !active.phase.isTerminal) engine?.currentRoom() else null
                if (room !== observedRoom) {
                    observedRoom = room
                    roomCollectorJob?.cancel()
                    roomCollectorJob = null
                    if (room != null) observeRoom(room)
                }
                if (active != null && !active.phase.isTerminal) {
                    syncMediaSnapshot()
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastReconcile >= 1200) {
                        lastReconcile = now
                        scope.launch { runCatching { reconcileActive() } }
                    }
                } else if (active == null && observedRoom != null) {
                    observedRoom = null
                    roomCollectorJob?.cancel()
                    roomCollectorJob = null
                }
                delay(350)
            }
        }
    }

    private fun isAcceptedEvent(type: String): Boolean =
        type == "rtc.call.accepted" || type == "rtc.call.connected" ||
            type == "rtc.group.call.accepted" || type == "rtc.group.call.connected"

    private fun isRejectedOrCancelledEvent(type: String): Boolean {
        if (!type.startsWith("rtc.call.") && !type.startsWith("rtc.group.call.")) return false
        val suffix = type.substringAfterLast('.')
        return suffix in setOf("rejected", "cancel", "cancelled", "canceled")
    }

    private fun isEndedOrFailedEvent(type: String): Boolean {
        if (!type.startsWith("rtc.call.") && !type.startsWith("rtc.group.call.")) return false
        val suffix = type.substringAfterLast('.')
        return suffix in setOf("ended", "failed", "timeout")
    }

    private suspend fun loadHistory() {
        val uid = sdk.currentUserID()
        if (uid.isBlank() || uid == historyUserID) return
        historyUserID = uid
        val list = runCatching { settings.callHistory(uid).first() }.getOrDefault(emptyList())
        _state.update { it.copy(history = list) }
    }

    private suspend fun onSingleIncomingEvent(callID: String, callerID: String, video: Boolean, stateName: String) {
        if (callID.isBlank() || callID in dismissedIncomingCallIDs) return
        val cur = _state.value
        if (cur.active != null && !cur.active.phase.isTerminal) return
        val existing = cur.incoming
        if (existing != null && existing.callID != callID && existing.groupCall) {
            // Keep the existing incoming call; ignore a second overlapping invite.
            return
        }
        if (existing?.callID == callID) return
        val name = peerName(callerID)
        if (callID in dismissedIncomingCallIDs) return
        // 振铃阶段也记忆 callID：若此时进程被杀，下次启动可回收服务端的活跃通话。
        rememberSingleCall(callID)
        _state.update { s ->
            if (s.active != null && !s.active.phase.isTerminal) s
            else s.copy(
                incoming = IncomingCallUi(
                    callID = callID, groupCall = false, peerID = callerID,
                    peerName = name, video = video, businessStateName = stateName,
                ),
                error = null,
            )
        }
    }

    private suspend fun onGroupIncomingEvent(callID: String, groupID: String, initiatorID: String, video: Boolean, stateName: String) {
        if (callID.isBlank() || callID in dismissedIncomingCallIDs) return
        val cur = _state.value
        if (cur.active != null && !cur.active.phase.isTerminal) return
        if (cur.incoming?.callID == callID) return
        val name = groupName(groupID)
        if (callID in dismissedIncomingCallIDs) return
        _state.update { s ->
            if (s.active != null && !s.active.phase.isTerminal) s
            else s.copy(
                incoming = IncomingCallUi(
                    callID = callID, groupCall = true, groupID = groupID,
                    peerID = initiatorID, peerName = name, video = video, businessStateName = stateName,
                ),
                error = null,
            )
        }
    }

    private suspend fun onAcceptedEvent(groupCall: Boolean, callID: String) {
        val active = _state.value.active
        if (active?.callID == callID) {
            updateActiveIfNotTerminal { it.copy(accepted = true, answeredAt = it.answeredAt, businessStateName = it.businessStateName.ifBlank { "accepted" }) }
            syncMediaSnapshot()
        }
        runCatching { reconcileActive() }
    }

    private suspend fun onTerminalEvent(groupCall: Boolean, callID: String, reason: String, failed: Boolean) {
        AimSoundPlayer.stopIncomingRing(callID)
        val cur = _state.value
        if (cur.incoming?.callID == callID) {
            _state.update { s -> if (s.incoming?.callID == callID) s.copy(incoming = null) else s }
        }
        finalizeRemoteTerminal(callID, groupCall, reason, failed = failed)
    }

    private suspend fun reconcileActive() {
        val active = _state.value.active ?: return
        if (active.phase.isTerminal) return
        if (active.groupCall) {
            val result = runCatching { sdk.ensureClient().group.active() }
            if (result.isFailure) return
            val server = result.getOrNull()
            if (server == null || server.businessState == 2 || server.businessState == 3) {
                finalizeRemoteTerminal(active.callID, true, "server_terminal", failed = server?.businessState == 2)
                return
            }
            val participants = runCatching { participantsFor(active.groupID, active.callID) }.getOrNull()
            updateActiveIfNotTerminal { a ->
                if (a.callID != active.callID) a else a.copy(
                    accepted = a.accepted || server.businessState == 1,
                    businessStateName = server.businessStateName,
                    participants = participants ?: a.participants,
                    localAudioEnabled = server.localAudioEnabled,
                    localVideoEnabled = server.localVideoEnabled,
                    speakerEnabled = server.localSpeakerEnabled,
                    startedAt = a.startedAt.takeIf { it > 0 } ?: server.createdAt.takeIf { it > 0 } ?: a.startedAt,
                    answeredAt = a.answeredAt.takeIf { it > 0 } ?: server.startedAt.takeIf { it > 0 } ?: 0,
                    maxParticipants = server.maxParticipants.takeIf { it > 0 } ?: a.maxParticipants,
                )
            }
            syncMediaSnapshot()
        } else {
            val result = runCatching { sdk.ensureClient().rtc.activeCall() }
            if (result.isFailure) return
            val call = result.getOrNull()
            if (call == null && active.phase == CallPhase.OUTGOING && active.businessStateName.isBlank()) {
                // Immediately after startCall the server cache may not have propagated yet.
                val age = System.currentTimeMillis() - active.startedAt
                if (active.startedAt > 0 && age in 0..3500) return
            }
            if (call == null || call.terminal || call.callID != active.callID) {
                finalizeRemoteTerminal(active.callID, false, call?.endReason?.ifBlank { null } ?: "server_terminal", failed = false)
                return
            }
            updateActiveIfNotTerminal { a ->
                if (a.callID != active.callID) a else a.copy(
                    accepted = a.accepted || (call.answeredTime > 0 && !call.terminal),
                    answeredAt = call.answeredTime.takeIf { it > 0 } ?: a.answeredAt,
                    businessStateName = call.stateName.ifBlank { a.businessStateName },
                )
            }
            syncMediaSnapshot()
        }
    }

    private fun observeRoom(room: Room) {
        roomCollectorJob = scope.launch {
            coroutineScope {
                launch {
                    room.events.events.collect { ev ->
                        when (ev) {
                            is RoomEvent.Disconnected -> {
                                val a = _state.value.active ?: return@collect
                                if (a.phase.isTerminal || a.ending) return@collect
                                finalizeRemoteTerminal(
                                    a.callID, a.groupCall,
                                    reason = if (ev.error != null) "livekit_room_disconnected" else "livekit_disconnected",
                                    failed = ev.error != null,
                                )
                            }
                            is RoomEvent.FailedToConnect -> {
                                val a = _state.value.active ?: return@collect
                                if (!a.phase.isTerminal) finalizeRemoteTerminal(a.callID, a.groupCall, "livekit_failed_to_connect", failed = true)
                            }
                            is RoomEvent.Reconnecting -> {
                                updateActiveIfNotTerminal {
                                    if (it.connected || it.connectedMonoBase > 0) it.copy(mediaReconnecting = true, connected = false, phase = CallPhase.RECONNECTING) else it
                                }
                                syncCallService()
                            }
                            is RoomEvent.Reconnected -> {
                                updateActiveIfNotTerminal { it.copy(mediaReconnecting = false) }
                                syncMediaSnapshot()
                            }
                            is RoomEvent.ParticipantDisconnected -> {
                                val a = _state.value.active ?: return@collect
                                if (a.phase.isTerminal) return@collect
                                if (a.groupCall) {
                                    syncMediaSnapshot()
                                    scope.launch { runCatching { reconcileActive() } }
                                } else {
                                    val localIdentity = room.localParticipant?.identity?.toString()
                                    val remoteIdentity = ev.participant.identity?.toString()
                                    if (remoteIdentity != null && remoteIdentity != localIdentity) {
                                        finalizeRemoteTerminal(a.callID, false, "remote_participant_left", failed = false)
                                    }
                                }
                            }
                            is RoomEvent.ParticipantConnected -> {
                                val a = _state.value.active
                                syncMediaSnapshot()
                                if (a?.groupCall == true) scope.launch { runCatching { reconcileActive() } }
                            }
                            is RoomEvent.TrackSubscribed, is RoomEvent.TrackUnsubscribed,
                            is RoomEvent.TrackPublished, is RoomEvent.TrackUnpublished -> {
                                syncMediaSnapshot()
                            }
                            is RoomEvent.ActiveSpeakersChanged -> {
                                val ids = runCatching { ev.speakers.mapNotNull { it.identity?.toString() }.toSet() }.getOrDefault(emptySet())
                                updateActiveIfNotTerminal { it.copy(speakingIdentities = ids) }
                            }
                            else -> Unit
                        }
                    }
                }
                // Local participant track publish/unpublish/mute events update local/remote video snapshots.
                val localEvents = room.localParticipant?.events?.events
                if (localEvents != null) {
                    launch {
                        localEvents.collect { _: ParticipantEvent -> syncMediaSnapshot() }
                    }
                }
            }
        }
    }

    private fun syncMediaSnapshot() {
        val active = _state.value.active ?: return
        if (active.phase.isTerminal || active.ending) return
        val engine = sdk.mediaEngineOrNull()
        val room = engine?.currentRoom()
        val local = if (active.video && active.localVideoEnabled) engine?.localVideoTrack() as? VideoTrack else null
        val remotes = engine?.remoteVideoTracks()?.map { LiveVideoTrack(it.first, it.second, false) } ?: emptyList()
        val mediaConnected = room?.state == Room.State.CONNECTED || (engine?.isRoomConnected() == true)
        val remotePresent = room?.remoteParticipants?.isNotEmpty() == true || (engine?.remoteParticipants()?.isNotEmpty() == true)
        val roomReconnecting = room?.state == Room.State.RECONNECTING
        val nowElapsed = CallStateRules.nowElapsed()
        val nowEpoch = System.currentTimeMillis()

        var phaseChanged = false
        _state.update { s ->
            val a = s.active ?: return@update s
            if (a.callID != active.callID || a.phase.isTerminal || a.ending) return@update s
            val mediaReconnecting = a.mediaReconnecting || roomReconnecting
            val derived = CallStateRules.derivePhase(
                outgoing = a.outgoing,
                accepted = a.accepted,
                mediaConnected = mediaConnected,
                remotePresent = remotePresent,
                groupCall = a.groupCall,
                mediaReconnecting = mediaReconnecting,
            )
            var base = a.connectedMonoBase
            var connectedAt = a.connectedAt
            if (derived == CallPhase.CONNECTED && base == 0L) {
                // Server currently exposes only accepted/answered timestamps, not an authoritative
                // media connected_at (documented protocol gap). Start the duration timer at the
                // moment both peers' media actually connects instead of ringing/answer time.
                base = CallStateRules.connectedMonoBase(nowElapsed, nowEpoch, 0L)
                connectedAt = 0L
            }
            val connected = derived == CallPhase.CONNECTED
            if (derived != a.phase || connected != a.connected) phaseChanged = true
            s.copy(active = a.copy(
                phase = derived,
                connected = connected,
                mediaConnected = mediaConnected,
                mediaReconnecting = if (derived == CallPhase.RECONNECTING) true else false,
                connectedAt = connectedAt,
                connectedMonoBase = base,
                mediaRoom = room,
                localVideoTrack = local,
                remoteVideoTracks = remotes,
            ))
        }
        if (phaseChanged) syncCallService()
        ensureLocalVideoStarted(active, local)
    }

    /**
     * 视频通话接通后如果本地视频轨还没出现（首次打开摄像头失败、相机被占用、权限回调晚于入会），
     * 延时重试开启摄像头，避免出现“摄像头开关是开的但小窗一直显示摄像头已关”的状态。
     */
    private fun ensureLocalVideoStarted(active: ActiveCallUi, local: VideoTrack?) {
        if (!active.video) return
        if (local != null) {
            if (cameraRetryCallID == active.callID) {
                cameraRetryCallID = ""
                cameraRetryCount = 0
            }
            return
        }
        if (!active.localVideoEnabled || !active.mediaConnected) return
        if (cameraRetryCallID != active.callID) {
            cameraRetryCallID = active.callID
            cameraRetryCount = 0
        }
        if (cameraRetryCount >= CAMERA_RETRY_LIMIT) return
        cameraRetryCount++
        scope.launch {
            delay(700L * cameraRetryCount)
            if (_state.value.active?.callID != active.callID) return@launch
            runCatching { sdk.ensureClient().media.camera(true) }
            syncMediaSnapshot()
        }
    }

    private fun updateActiveIfNotTerminal(transform: (ActiveCallUi) -> ActiveCallUi) {
        _state.update { s ->
            val a = s.active ?: return@update s
            if (a.phase.isTerminal || a.ending) s else s.copy(active = transform(a))
        }
    }

    private suspend fun toActive(call: AIMCall): ActiveCallUi {
        val me = sdk.currentUserID()
        val peer = if (call.callerID == me) call.calleeID else call.callerID
        val participants = runCatching { sdk.ensureClient().rtc.participants() }.getOrDefault(emptyList())
            .map { CallParticipantUi(it.userID, it.deviceID, it.identity, "", it.userID == me) }
        val accepted = call.answeredTime > 0 && !call.terminal
        return ActiveCallUi(
            callID = call.callID,
            groupCall = false,
            video = call.isVideo,
            peerID = peer,
            peerName = peerName(peer),
            outgoing = call.callerID == me,
            phase = if (accepted) CallPhase.CONNECTING else CallPhase.OUTGOING,
            connected = false,
            mediaConnected = false,
            accepted = accepted,
            businessStateName = call.stateName,
            participants = participants,
            localVideoEnabled = call.isVideo,
            speakerEnabled = !call.isVideo,
            startedAt = call.createTime.takeIf { it > 0 } ?: System.currentTimeMillis(),
            answeredAt = call.answeredTime.takeIf { it > 0 } ?: 0,
        )
    }

    private suspend fun participantsFor(groupID: String, callID: String): List<CallParticipantUi> {
        val raw = sdk.ensureClient().group.participants(callID)
        val members = groupMembersCached(groupID, rawParticipants = raw.map { it.userID })
        // 现网 AAR 的 participants 反序列化拿不到字段（userID/identity 全空，只保留条数），
        // 这种情况下用「条数 + 群成员昵称缓存」兜底，至少按真实人数显示姓名而不是一排「成员」。
        if (raw.isNotEmpty() && raw.all { it.userID.isBlank() && it.identity.isBlank() }) {
            val me = sdk.currentUserID()
            val ordered = members.entries.sortedByDescending { it.key == me }
            if (ordered.isNotEmpty()) {
                return ordered.take(raw.size).map { (uid, profile) ->
                    CallParticipantUi(
                        userID = uid,
                        nickname = profile.first,
                        faceURL = profile.second,
                        isLocal = uid == me,
                    )
                }
            }
        }
        return raw.map { p ->
            val profile = members[p.userID]
            CallParticipantUi(
                userID = p.userID,
                deviceID = p.deviceID,
                identity = p.identity,
                stateName = p.stateName,
                isLocal = p.isLocal,
                nickname = profile?.first.orEmpty(),
                faceURL = profile?.second.orEmpty(),
            )
        }
    }

    /** Cache group member nickname/avatar; refresh only when unknown participant IDs appear. */
    private suspend fun groupMembersCached(groupID: String, rawParticipants: List<String> = emptyList()): Map<String, Pair<String, String>> {
        if (groupID.isBlank()) return emptyMap()
        val unknown = rawParticipants.any { it.isNotBlank() && it !in groupMemberCache }
        if (groupMemberCacheID == groupID && groupMemberCache.isNotEmpty() && !unknown) return groupMemberCache
        // SDK 参数顺序 (groupID, filter, offset, count)：用命名参数，避免把 count 传成 offset 导致分页越界
        val members = runCatching { sdk.ensureClient().im.groupMembers(groupID, count = 200) }.getOrDefault(emptyList())
        val map = members.associate { it.userID to (it.nickname.orEmpty() to it.faceURL.orEmpty()) }
        if (map.isNotEmpty() || groupMemberCacheID != groupID) {
            groupMemberCacheID = groupID
            groupMemberCache = if (map.isNotEmpty()) map else groupMemberCache
        }
        return groupMemberCache
    }

    private suspend fun toActiveGroup(call: AIMGroupCall, outgoing: Boolean, forceAccepted: Boolean = false): ActiveCallUi {
        if (groupMemberCacheID != call.groupID) {
            groupMemberCacheID = call.groupID
            groupMemberCache = emptyMap()
        }
        val participants = runCatching { participantsFor(call.groupID, call.callID) }
            .getOrDefault(emptyList())
        val accepted = forceAccepted || call.businessState == 1 || call.startedAt > 0
        return ActiveCallUi(
            callID = call.callID,
            groupCall = true,
            groupID = call.groupID,
            video = call.callType == 2,
            peerID = call.groupID,
            peerName = groupName(call.groupID),
            outgoing = outgoing,
            phase = if (accepted) CallPhase.CONNECTING else CallPhase.OUTGOING,
            connected = false,
            mediaConnected = call.mediaState == "connected",
            accepted = accepted,
            businessStateName = call.businessStateName,
            participants = participants,
            localAudioEnabled = call.localAudioEnabled,
            localVideoEnabled = call.localVideoEnabled,
            speakerEnabled = call.localSpeakerEnabled,
            startedAt = call.createdAt.takeIf { it > 0 } ?: System.currentTimeMillis(),
            answeredAt = call.startedAt.takeIf { it > 0 } ?: 0,
            maxParticipants = call.maxParticipants.takeIf { it > 0 } ?: 9,
        )
    }

    private suspend fun peerName(userID: String): String {
        if (userID.isBlank()) return ""
        return runCatching { sdk.ensureClient().user.usersInfo(listOf(userID)).firstOrNull()?.nickname }
            .getOrNull().orEmpty().ifBlank { userID }
    }

    private suspend fun groupName(groupID: String): String =
        runCatching { sdk.ensureClient().im.groupsInfo(listOf(groupID)).firstOrNull()?.groupName }
            .getOrNull().orEmpty().trim().ifBlank { "群聊" }

    suspend fun startSingle(calleeID: String, video: Boolean): Result<Unit> = runCatching {
        AimVoicePlayer.stop()
        val uid = sdk.currentUserID()
        val target = calleeID.trim()
        if (target.isBlank() || target == uid) throw AimError(1001, "通话对象无效")
        // 本地可能残留上次被强杀/断网时的通话状态，先向服务端复核；确认真的还在通话才拦截。
        val cur = _state.value.active
        if (cur != null && !cur.phase.isTerminal) {
            runCatching { reconcileActive() }
            val after = _state.value.active
            if (after != null && !after.phase.isTerminal) {
                val age = if (after.startedAt > 0) System.currentTimeMillis() - after.startedAt else 0L
                val looksStale = age > LOCAL_STALE_CALL_MS && !after.connected &&
                    !after.mediaConnected && after.mediaRoom == null
                if (!looksStale) throw AimError(1002, "当前已有进行中的通话")
                runCatching { endSingle(after.callID) }
            }
        }
        AimSoundPlayer.stopIncomingRing()
        val rtc = sdk.ensureClient().rtc
        val callType = if (video) 2 else 1
        val call = try {
            rtc.startCall(target, callType)
        } catch (e: Throwable) {
            // A previous call can remain active on the server after a local timeout/media failure
            // or app restart. Clean it once and retry so "already in an active call" doesn't trap users.
            if (isBusyCallError(e) && cleanupStaleSingleCall()) rtc.startCall(target, callType) else throw e
        }
        val active = toActive(call)
        rememberSingleCall(call.callID)
        _state.update { it.copy(active = active, incoming = null, error = null) }
        syncCallService()
    }

    private fun isBusyCallError(e: Throwable): Boolean {
        val mapped = sdk.mapError(e)
        val raw = e.message.orEmpty().lowercase()
        return mapped.code == 1804 ||
            raw.contains("already in an active call") ||
            raw.contains("already has an active call") ||
            raw.contains("已有进行中的通话") ||
            raw.contains("当前已有进行中的通话")
    }

    /**
     * Best-effort cleanup of a stale single call on this account before retrying a new call.
     *
     * SDK's CancelCall only allows initiating/ringing, but StartCall eagerly joins media and moves
     * the local state to connecting, so CancelCall fails with "illegal call state transition".
     * EndCall accepts every active local state and also falls back to server-side EndCallRemote
     * when the local SDK has no active call view (app restart / other device), so it is the safe
     * primitive for both local hangups and stale cleanup.
     */
    private suspend fun cleanupStaleSingleCall(): Boolean {
        val me = sdk.currentUserID()
        val rtc = sdk.ensureClient().rtc
        val local = runCatching { rtc.activeCall() }.getOrNull()
        if (local != null && local.callID.isNotBlank() && !local.terminal) {
            if (runCatching { rtc.endCall(local.callID) }.isSuccess) return true
        }
        val remembered = rememberedSingleCall(me)
        if (!remembered.isNullOrBlank() && remembered != local?.callID) {
            val state = runCatching { rtc.getState(remembered) }.getOrNull()
            // rtc.getState returns the raw server call (no stateName/terminal), so use the numeric state.
            if (state != null && state.state in 1..3 && (state.callerID == me || state.calleeID == me)) {
                if (runCatching { rtc.endCall(remembered) }.isSuccess) return true
            } else if (state == null) {
                // 查询失败（例如对方已结束、服务端已回收）时仍尝试一次 EndCall 兜底。
                if (runCatching { rtc.endCall(remembered) }.isSuccess) return true
                forgetSingleCall(remembered)
            } else if (state.state !in 1..3) {
                forgetSingleCall(remembered)
            }
        }
        val incoming = runCatching { rtc.incomingCalls() }.getOrDefault(emptyList())
        val staleIncoming = incoming.firstOrNull { !it.terminal && it.callID.isNotBlank() }
        if (staleIncoming != null) {
            if (runCatching { rtc.endCall(staleIncoming.callID) }.isSuccess) return true
        }
        return false
    }

    private fun callPrefs() = context.getSharedPreferences("aim_call_state", Context.MODE_PRIVATE)

    /**
     * 启动或重连后回收"服务端仍活跃、但本机已没有通话界面"的残留单聊通话。
     *
     * 典型场景：被叫接听后进程被系统杀掉（或被强制停止），服务端 rtc_calls 仍停在 connected，
     * 之后任何一方再发起通话都会被判定 RTCCallBusy。这里按上次记住的 callID 主动 EndCall。
     */
    private suspend fun recoverStaleCallOnConnect() {
        if (_state.value.active != null) return
        val me = sdk.currentUserID()
        if (me.isBlank()) return
        val remembered = rememberedSingleCall(me) ?: return
        val rtc = runCatching { sdk.ensureClient().rtc }.getOrNull() ?: return
        val state = runCatching { rtc.getState(remembered) }.getOrNull()
        if (state == null) {
            forgetSingleCall(remembered)
            return
        }
        if (state.state in 1..3) {
            if (runCatching { rtc.endCall(remembered) }.isSuccess) forgetSingleCall(remembered)
        } else {
            forgetSingleCall(remembered)
        }
    }


    private fun rememberSingleCall(callID: String) {
        val uid = sdk.currentUserID()
        if (uid.isBlank() || callID.isBlank()) return
        callPrefs().edit().putString("last_single_$uid", callID).apply()
    }

    private fun rememberedSingleCall(uid: String): String? {
        if (uid.isBlank()) return null
        return callPrefs().getString("last_single_$uid", null)?.takeIf { it.isNotBlank() }
    }

    private fun forgetSingleCall(callID: String) {
        val uid = sdk.currentUserID()
        if (uid.isBlank()) return
        if (rememberedSingleCall(uid) == callID) {
            callPrefs().edit().remove("last_single_$uid").apply()
        }
    }

    suspend fun acceptSingle(callID: String): Result<Unit> {
        AimVoicePlayer.stop()
        AimSoundPlayer.stopIncomingRing(callID)
        _state.update { s -> if (s.incoming?.callID == callID) s.copy(incoming = null, error = null) else s.copy(error = null) }
        val result = runCatching { sdk.ensureClient().rtc.acceptCall(callID) }
        result.onSuccess { call ->
            dismissedIncomingCallIDs.add(callID)
            // 被叫同样要记住 callID：接听后若进程被强杀，下次启动/重连才能回收服务端的活跃通话。
            rememberSingleCall(callID)
            val active = toActive(call).copy(accepted = true, phase = CallPhase.CONNECTING, outgoing = false)
            _state.update { it.copy(active = active, incoming = null, error = null) }
            syncCallService()
            syncMediaSnapshot()
        }.onFailure { e ->
            _state.update { it.copy(error = sdk.mapError(e).message) }
        }
        return result.map { }
    }

    suspend fun rejectSingle(callID: String, reason: String = ""): Result<Unit> {
        AimSoundPlayer.stopIncomingRing(callID)
        dismissedIncomingCallIDs.add(callID)
        _state.update { s -> if (s.incoming?.callID == callID) s.copy(incoming = null, error = null) else s.copy(error = null) }
        val result = runCatching { sdk.ensureClient().rtc.rejectCall(callID, reason) }
        result.onFailure { e -> _state.update { it.copy(error = sdk.mapError(e).message) } }
        return result.map { }
    }

    suspend fun cancelSingle(callID: String): Result<Unit> =
        // Use EndCall rather than CancelCall: the SDK rejects CancelCall once media join moved
        // the local call state to connecting, leaving the server call active until timeout.
        localHangup(callID, "cancelled") { sdk.ensureClient().rtc.endCall(callID) }

    suspend fun endSingle(callID: String): Result<Unit> =
        localHangup(callID, "local_hangup") { sdk.ensureClient().rtc.endCall(callID) }

    suspend fun startGroup(groupID: String, invite: List<String>, video: Boolean): Result<Unit> = runCatching {
        AimVoicePlayer.stop()
        val cur = _state.value.active
        if (cur != null && !cur.phase.isTerminal) throw AimError(1002, "当前已有进行中的通话")
        AimSoundPlayer.stopIncomingRing()
        val call = sdk.ensureClient().group.start(
            groupID, invite.filter { it.isNotBlank() && it != sdk.currentUserID() }, if (video) 2 else 1,
        )
        val active = toActiveGroup(call, outgoing = true)
        _state.update { it.copy(active = active, incoming = null, error = null) }
        // 主动发起群视频时默认打开自己的摄像头（微信行为），否则会显示「摄像头已关」。
        if (video) {
            runCatching { sdk.ensureClient().media.camera(true) }
            _state.update { s -> s.copy(active = s.active?.copy(localVideoEnabled = true)) }
        }
        syncCallService()
    }

    suspend fun groupInvite(callID: String, users: List<String>): Result<Unit> = runCatching {
        val cleaned = users.map { it.trim() }.filter { it.isNotBlank() }
        if (cleaned.isEmpty()) return@runCatching
        sdk.ensureClient().group.invite(callID, cleaned)
        reconcileActive()
    }

    suspend fun acceptGroup(callID: String): Result<Unit> {
        AimVoicePlayer.stop()
        AimSoundPlayer.stopIncomingRing(callID)
        _state.update { s -> if (s.incoming?.callID == callID) s.copy(incoming = null, error = null) else s.copy(error = null) }
        val result = runCatching { sdk.ensureClient().group.accept(callID) }
        result.onSuccess { call ->
            dismissedIncomingCallIDs.add(callID)
            val active = toActiveGroup(call, outgoing = false, forceAccepted = true)
            _state.update { it.copy(active = active, incoming = null, error = null) }
            syncCallService()
            syncMediaSnapshot()
        }.onFailure { e ->
            _state.update { it.copy(error = sdk.mapError(e).message) }
        }
        return result.map { }
    }

    suspend fun rejectGroup(callID: String): Result<Unit> {
        AimSoundPlayer.stopIncomingRing(callID)
        dismissedIncomingCallIDs.add(callID)
        _state.update { s -> if (s.incoming?.callID == callID) s.copy(incoming = null, error = null) else s.copy(error = null) }
        val result = runCatching { sdk.ensureClient().group.reject(callID) }
        result.onFailure { e -> _state.update { it.copy(error = sdk.mapError(e).message) } }
        return result.map { }
    }

    suspend fun joinGroup(callID: String): Result<Unit> = runCatching {
        sdk.ensureClient().group.join(callID)
        reconcileActive()
    }

    suspend fun leaveGroup(callID: String): Result<Unit> =
        localHangup(callID, "left") { sdk.ensureClient().group.leave(callID) }

    suspend fun endGroup(callID: String): Result<Unit> =
        localHangup(callID, "ended_by_me") { sdk.ensureClient().group.end(callID) }

    suspend fun removeGroupParticipant(callID: String, userID: String): Result<Unit> = runCatching {
        sdk.ensureClient().group.remove(callID, userID)
        reconcileActive()
    }

    /**
     * Local hang-up never waits for the server: UI enters ENDING/ENDED immediately, local ringtone
     * and LiveKit media stop right away, while the SDK server request continues in the background.
     */
    private suspend fun localHangup(callID: String, endReason: String, serverRequest: suspend () -> Unit): Result<Unit> {
        AimSoundPlayer.stopIncomingRing(callID)
        val cur = _state.value.active
        // No active call: still process a best-effort server end (e.g. duplicated button press).
        if (cur == null || cur.callID != callID) {
            scope.launch { runCatching { serverRequest() }.onFailure { e -> reportHangupFailure(callID, e) } }
            return Result.success(Unit)
        }
        if (cur.phase.isTerminal) return Result.success(Unit)
        if (!markFinalized(callID)) return Result.success(Unit)

        releaseMediaImmediately(cur)
        CallAudioController.restoreAfterCall(context)
        val now = System.currentTimeMillis()
        val nowElapsed = CallStateRules.nowElapsed()
        val wasConnected = cur.connected || cur.connectedMonoBase > 0 || cur.phase == CallPhase.CONNECTED
        val duration = CallStateRules.finalDurationSeconds(
            serverStartedAt = cur.answeredAt,
            serverEndedAt = 0,
            connectedMonoBase = cur.connectedMonoBase,
            nowElapsedMs = nowElapsed,
            wasConnected = wasConnected,
        )
        val ending = cur.copy(
            phase = CallPhase.ENDING,
            ending = true,
            connected = false,
            mediaConnected = false,
            mediaRoom = null,
            localVideoTrack = null,
            remoteVideoTracks = emptyList(),
            endedAt = now,
            finalDurationSeconds = duration,
            endReason = endReason,
        )
        _state.update { s ->
            if (s.active?.callID == callID) s.copy(active = ending, incoming = null) else s
        }
        stopCallService()

        // Server request continues independently of UI state.
        scope.launch {
            runCatching { serverRequest() }
                .onSuccess { forgetSingleCall(callID) }
                .onFailure { e -> reportHangupFailure(callID, e) }
        }
        scope.launch {
            delay(120)
            val ended = finishEnding(callID, CallPhase.ENDED)
            ended?.let { recordHistoryFor(it) }
            scheduleClear(callID, 1300)
        }
        return Result.success(Unit)
    }

    private fun isBenignTerminalFailure(e: Throwable): Boolean {
        val mapped = sdk.mapError(e)
        if (mapped.code in setOf(1801, 1802, 1805)) return true
        val raw = e.message.orEmpty().lowercase()
        return listOf(
            "already terminated", "call state conflict", "call not found",
            "not found", "already ended", "已结束", "不存在", "状态冲突",
        ).any { raw.contains(it) }
    }

    /** Local hang-up already succeeded from the user's point of view; ignore terminal-state races. */
    private fun reportHangupFailure(callID: String, e: Throwable) {
        if (isBenignTerminalFailure(e)) return
        _state.update { s ->
            if (s.active?.callID == callID) s.copy(error = sdk.mapError(e).message) else s
        }
    }

    private fun finalizeRemoteTerminal(callID: String, groupCall: Boolean, reason: String, failed: Boolean) {
        AimSoundPlayer.stopIncomingRing(callID)
        val cur = _state.value.active
        if (cur == null || cur.callID != callID) {
            _state.update { s -> if (s.incoming?.callID == callID) s.copy(incoming = null) else s }
            return
        }
        if (cur.phase.isTerminal) return
        if (!markFinalized(callID)) return
        releaseMediaImmediately(cur)
        CallAudioController.restoreAfterCall(context)
        val now = System.currentTimeMillis()
        val nowElapsed = CallStateRules.nowElapsed()
        val wasConnected = cur.connected || cur.connectedMonoBase > 0 || cur.phase == CallPhase.CONNECTED
        val duration = CallStateRules.finalDurationSeconds(
            serverStartedAt = cur.answeredAt,
            serverEndedAt = 0,
            connectedMonoBase = cur.connectedMonoBase,
            nowElapsedMs = nowElapsed,
            wasConnected = wasConnected,
        )
        val ending = cur.copy(
            phase = if (failed) CallPhase.FAILED else CallPhase.ENDING,
            ending = true,
            connected = false,
            mediaConnected = false,
            mediaRoom = null,
            localVideoTrack = null,
            remoteVideoTracks = emptyList(),
            endedAt = now,
            finalDurationSeconds = duration,
            endReason = reason.ifBlank { if (failed) "failed" else "ended" },
            errorMessage = if (failed) "通话连接已断开" else null,
        )
        _state.update { s ->
            if (s.active?.callID == callID) s.copy(active = ending, incoming = null) else s
        }
        stopCallService()
        if (!groupCall) {
            // If the media/session failed before the server ended the call, release the server-side
            // active call; otherwise it stays busy and blocks the next voice/video call.
            // EndCall covers every active state and remote cleanup after restart.
            scope.launch {
                runCatching { sdk.ensureClient().rtc.endCall(callID) }
                forgetSingleCall(callID)
            }
        }
        scope.launch {
            delay(120)
            val finalPhase = if (failed) CallPhase.FAILED else CallPhase.ENDED
            val ended = finishEnding(callID, finalPhase)
            ended?.let { recordHistoryFor(it) }
            scheduleClear(callID, if (failed) 1700 else 1300)
        }
    }

    /** Transitions a terminal-phase snapshot to its final phase; returns the snapshot for history once. */
    private fun finishEnding(callID: String, target: CallPhase): ActiveCallUi? {
        var snapshot: ActiveCallUi? = null
        _state.update { s ->
            val a = s.active
            if (a?.callID == callID && a.phase.isTerminal) {
                val updated = if (a.phase != target) a.copy(phase = target, ending = true, connected = false) else a
                snapshot = updated
                if (a.phase != target) s.copy(active = updated) else s
            } else s
        }
        return snapshot
    }

    private fun scheduleClear(callID: String, delayMs: Long) {
        scope.launch {
            delay(delayMs)
            _state.update { s ->
                val a = s.active
                if (a?.callID == callID && a.phase.isTerminal) s.copy(active = null, incoming = null) else s
            }
            forgetSingleCall(callID)
            if (_state.value.active == null) syncCallService()
        }
    }

    private fun releaseMediaImmediately(active: ActiveCallUi) {
        // Public LiveKit Room API returned by AIMMediaEngine.currentRoom(): disconnect media/camera/mic
        // right away; the SDK later handles its own business disconnect bookkeeping idempotently.
        runCatching { active.mediaRoom?.disconnect() }
        runCatching { sdk.mediaEngineOrNull()?.currentRoom()?.disconnect() }
    }

    private fun markFinalized(callID: String): Boolean {
        if (callID.isBlank()) return false
        return finalizedCallIDs.add(callID)
    }

    private fun markRecorded(callID: String): Boolean {
        if (callID.isBlank()) return false
        return recordedCallIDs.add(callID)
    }

    private suspend fun recordHistoryFor(active: ActiveCallUi) {
        val uid = sdk.currentUserID()
        if (uid.isBlank()) return
        if (!markRecorded(active.callID)) return
        val wasConnected = active.connectedMonoBase > 0 || active.finalDurationSeconds > 0
        val status = if (wasConnected) "completed" else if (active.outgoing) "cancelled" else "missed"
        val entry = CallHistoryEntry(
            callID = active.callID,
            peerID = if (active.groupCall) "" else active.peerID,
            peerName = if (active.groupCall) "" else active.peerName,
            groupID = if (active.groupCall) active.groupID else "",
            groupName = if (active.groupCall) active.peerName else "",
            video = active.video,
            outgoing = active.outgoing,
            groupCall = active.groupCall,
            status = status,
            startedAt = active.startedAt.takeIf { it > 0 } ?: System.currentTimeMillis(),
            endedAt = active.endedAt.takeIf { it > 0 } ?: System.currentTimeMillis(),
            durationSeconds = active.finalDurationSeconds,
            endReason = active.endReason,
        )
        runCatching { settings.saveCallHistoryEntry(uid, entry) }
        _state.update { s ->
            s.copy(history = (listOf(entry) + s.history.filterNot { it.callID == entry.callID }).sortedByDescending { it.startedAt }.take(100))
        }
    }

    suspend fun deleteHistoryEntry(callID: String) {
        val uid = sdk.currentUserID()
        if (uid.isBlank() || callID.isBlank()) return
        runCatching { settings.removeCallHistoryEntry(uid, callID) }
        _state.update { it.copy(history = it.history.filterNot { e -> e.callID == callID }) }
    }

    suspend fun clearHistory() {
        val uid = sdk.currentUserID()
        if (uid.isBlank()) return
        runCatching { settings.clearCallHistory(uid) }
        _state.update { it.copy(history = emptyList()) }
    }

    suspend fun toggleMicrophone(enabled: Boolean): Result<Unit> = runCatching {
        sdk.ensureClient().media.microphone(enabled)
        _state.update { s -> s.copy(active = s.active?.copy(localAudioEnabled = enabled)) }
    }

    suspend fun toggleCamera(enabled: Boolean): Result<Unit> = runCatching {
        sdk.ensureClient().media.camera(enabled)
        _state.update { s -> s.copy(active = s.active?.copy(localVideoEnabled = enabled)) }
        syncMediaSnapshot()
    }

    suspend fun toggleSpeaker(enabled: Boolean): Result<Unit> = runCatching {
        sdk.ensureClient().media.speaker(enabled)
        if (_state.value.active?.connected == true) CallAudioController.onConnectedOrRouteChanged(context, enabled)
        _state.update { s -> s.copy(active = s.active?.copy(speakerEnabled = enabled)) }
    }

    suspend fun switchCamera(): Result<Unit> = runCatching {
        sdk.ensureClient().media.switchCamera()
    }

    suspend fun refreshParticipants() {
        runCatching { reconcileActive() }
    }

    fun describeError(e: Throwable): String {
        val mapped = sdk.mapError(e)
        val message = mapped.message.takeIf { it.isNotBlank() } ?: "通话操作失败，请稍后重试"
        val api = sdk.currentApiUrl()
        // 网络层直抛的系统错误（no route to host / ENETUNREACH / software caused connection abort）
        // 直接把 socket 地址糊在脸上，用户看不出是"这台服务器我现在到不了"。
        val unreachable = listOf(
            "no route to host", "network is unreachable", "ENETUNREACH", "EHOSTUNREACH",
            "failed to connect", "software caused connection abort",
        ).any { message.contains(it, ignoreCase = true) }
        if (unreachable) {
            return when {
                // 服务端跑在局域网里（例如 api 域名解析到 192.168.x.x），离开这个局域网就必然连不上。
                api.isNotBlank() && com.aim.core.storage.EndpointHealer.isPrivateHost(api) ->
                    "当前网络访问不到服务器：$api 是内网地址，只有和服务器在同一局域网时才能用。"
                // 走的是官方 https 域名却连不上：多半是服务端只有内网入口。
                api.isNotBlank() ->
                    "当前网络连不上服务器（$api）。如果服务部署在内网，需要先把入口发布到公网才能在外网访问。"
                else -> "当前网络连不上服务器，请检查网络后重试。"
            }
        }
        // 只有当端上用的不是官方域名（例如历史包遗留的 http://192.168.x.x:1000x）时才把地址带出来，
        // 否则“请求超时”会被误读成“客户端还在请求某个内网 IP”。
        val customEndpoint = api.isNotBlank() && !api.contains("alsoapp.com")
        return if (customEndpoint) "$message（当前接口：$api，非官方域名）" else message
    }

    fun setError(message: String?) {
        _state.update { it.copy(error = message) }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    private fun syncCallService() {
        val active = _state.value.active
        if (active == null || active.phase.isTerminal) {
            stopCallService()
            return
        }
        val uid = sdk.currentUserID()
        val sig = listOf(
            active.callID, active.phase.name, active.connected, active.displayTitle,
            active.video, active.groupCall, active.outgoing, active.connectedMonoBase, uid,
        ).joinToString("|")
        if (sig == serviceSignature) return
        serviceSignature = sig
        val intent = Intent(context, AimCallForegroundService::class.java).apply {
            action = AimCallForegroundService.ACTION_START
            putExtra(AimCallForegroundService.EXTRA_TITLE, active.displayTitle)
            putExtra(AimCallForegroundService.EXTRA_VIDEO, active.video)
            putExtra(AimCallForegroundService.EXTRA_CALL_ID, active.callID)
            putExtra(AimCallForegroundService.EXTRA_GROUP_CALL, active.groupCall)
            putExtra(AimCallForegroundService.EXTRA_OUTGOING, active.outgoing)
            putExtra(AimCallForegroundService.EXTRA_CONNECTED, active.connected)
            putExtra(AimCallForegroundService.EXTRA_CONNECTED_MONO_BASE, active.connectedMonoBase)
            putExtra(AimCallForegroundService.EXTRA_ACCOUNT_ID, uid)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent) else context.startService(intent)
        }
    }

    private fun stopCallService() {
        serviceSignature = null
        runCatching { context.stopService(Intent(context, AimCallForegroundService::class.java)) }
    }

    private fun resetAll() {
        val active = _state.value.active
        if (active != null) releaseMediaImmediately(active)
        AimSoundPlayer.releaseAll()
        CallAudioController.restoreAfterCall(context)
        stopCallService()
        observedRoom = null
        roomCollectorJob?.cancel()
        roomCollectorJob = null
        finalizedCallIDs.clear()
        recordedCallIDs.clear()
        dismissedIncomingCallIDs.clear()
        _state.value = CallsState()
        historyUserID = ""
    }

    override suspend fun acceptFromNotification(accountID: String, callID: String, groupCall: Boolean): Boolean {
        if (accountID.isBlank() || sdk.currentUserID() != accountID) return false
        val exists = if (groupCall) {
            runCatching {
                sdk.ensureClient().group.incoming().firstOrNull {
                    it.callID == callID && it.businessState != 2 && it.businessState != 3 && it.selfState != 3
                }
            }.getOrNull()
        } else {
            runCatching {
                sdk.ensureClient().rtc.incomingCalls().firstOrNull { it.callID == callID && !it.terminal }
            }.getOrNull()
        }
        if (exists == null) {
            AimSoundPlayer.stopIncomingRing(callID)
            return false
        }
        val result = if (groupCall) acceptGroup(callID) else acceptSingle(callID)
        return result.isSuccess
    }

    override suspend fun rejectFromNotification(accountID: String, callID: String, groupCall: Boolean): Boolean {
        if (accountID.isBlank() || sdk.currentUserID() != accountID) return false
        val exists = if (groupCall) {
            runCatching {
                sdk.ensureClient().group.incoming().firstOrNull {
                    it.callID == callID && it.businessState != 2 && it.businessState != 3 && it.selfState != 3
                }
            }.getOrNull()
        } else {
            runCatching {
                sdk.ensureClient().rtc.incomingCalls().firstOrNull { it.callID == callID && !it.terminal }
            }.getOrNull()
        }
        if (exists == null) {
            AimSoundPlayer.stopIncomingRing(callID)
            _state.update { s -> if (s.incoming?.callID == callID) s.copy(incoming = null) else s }
            return false
        }
        val result = if (groupCall) rejectGroup(callID) else rejectSingle(callID)
        return result.isSuccess
    }

    override suspend fun endFromNotification(accountID: String, callID: String, groupCall: Boolean): Boolean {
        if (accountID.isBlank() || sdk.currentUserID() != accountID) return false
        val active = _state.value.active
        if (active?.callID != callID) return false
        val result = if (groupCall) {
            if (active.outgoing && !active.connected) endGroup(callID) else leaveGroup(callID)
        } else {
            if (active.accepted || active.connected) endSingle(callID) else cancelSingle(callID)
        }
        return result.isSuccess
    }
}