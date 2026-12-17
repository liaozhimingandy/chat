package com.aim.core.rtc

import android.content.Context
import android.content.Intent
import android.os.Build
import com.aim.core.model.CallHistoryEntry
import com.aim.core.sdk.AimHttpApi
import com.aim.core.sdk.AimSdkManager
import com.aim.core.sdk.SdkConnectionState
import com.aim.core.storage.SettingsStore
import dagger.hilt.android.qualifiers.ApplicationContext
import im.aim.sdk.AIMCall
import im.aim.sdk.AIMGroupCall
import io.livekit.android.room.Room
import io.livekit.android.room.track.Track
import io.livekit.android.room.track.VideoTrack
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

data class CallParticipantUi(
    val userID: String,
    val deviceID: String = "",
    val identity: String = "",
    val stateName: String = "",
    val isLocal: Boolean = false,
)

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
    val connected: Boolean = false,
    val mediaConnected: Boolean = false,
    val businessStateName: String = "",
    val participants: List<CallParticipantUi> = emptyList(),
    val localAudioEnabled: Boolean = true,
    val localVideoEnabled: Boolean = false,
    val speakerEnabled: Boolean = false,
    val startedAt: Long = System.currentTimeMillis(),
    val answeredAt: Long = 0,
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
    private val api: AimHttpApi,
    private val settings: SettingsStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mutex = Mutex()
    private val _state = MutableStateFlow(CallsState())
    val state: StateFlow<CallsState> = _state.asStateFlow()

    private var historyUserID: String = ""

    init {
        scope.launch {
            sdk.connectionState.collect { conn ->
                if (conn == SdkConnectionState.CONNECTED) {
                    loadHistory()
                    runCatching { refreshFromSdk() }
                } else if (conn == SdkConnectionState.CLOSED || conn == SdkConnectionState.LOGGED_OUT || conn == SdkConnectionState.KICKED) {
                    stopCallService()
                    _state.value = CallsState()
                    historyUserID = ""
                }
            }
        }
        scope.launch {
            sdk.signals.collect { signal ->
                when {
                    signal.type.startsWith("rtc.call.") -> runCatching { refreshSingle() }
                    signal.type.startsWith("rtc.group.call.") -> runCatching { refreshGroup() }
                    signal.type.startsWith("rtc.media.") -> {
                        val mediaConnected = signal.type == "rtc.media.connected"
                        _state.value = _state.value.copy(active = _state.value.active?.copy(mediaConnected = mediaConnected))
                    }
                }
            }
        }
        // Bridge the LiveKit Room owned by AIMMediaEngine into native Compose video renderers.
        scope.launch {
            while (isActive) {
                val active = _state.value.active
                if (active != null) {
                    val room = sdk.liveKitRoomOrNull()
                    val local = if (room != null && active.video) {
                        room.localParticipant.getTrackPublication(Track.Source.CAMERA)?.track as? VideoTrack
                    } else null
                    val remotes = if (room != null) {
                        room.remoteParticipants.values.mapNotNull { p ->
                            val track = p.getTrackPublication(Track.Source.CAMERA)?.track as? VideoTrack
                            track?.let { LiveVideoTrack(p.identity?.toString().orEmpty(), it, false) }
                        }
                    } else emptyList()
                    val connected = active.mediaConnected || room?.state == Room.State.CONNECTED
                    val next = active.copy(
                        mediaRoom = room,
                        localVideoTrack = local,
                        remoteVideoTracks = remotes,
                        mediaConnected = connected,
                    )
                    if (next != active) _state.value = _state.value.copy(active = next)
                }
                delay(500)
            }
        }
    }

    private suspend fun loadHistory() {
        val uid = sdk.currentUserID()
        if (uid.isBlank() || uid == historyUserID) return
        historyUserID = uid
        val list = settings.callHistory(uid).first()
        _state.value = _state.value.copy(history = list)
    }

    private suspend fun refreshFromSdk() {
        refreshSingle()
        refreshGroup()
    }

    private suspend fun refreshSingle() = mutex.withLock {
        if (sdk.currentUserID().isBlank()) return@withLock
        val client = sdk.ensureClient()
        val active = client.rtc.activeCall()
        if (active != null && !active.terminal) {
            _state.value = _state.value.copy(active = toActive(active), incoming = null, error = null)
            startCallService(_state.value.active!!)
            return@withLock
        }
        val incomingList = runCatching { client.rtc.incomingCalls() }.getOrDefault(emptyList())
        val incoming = incomingList.firstOrNull { !it.terminal }
        if (incoming != null) {
            val name = peerName(incoming.callerID)
            _state.value = _state.value.copy(
                active = null,
                incoming = IncomingCallUi(incoming.callID, false, "", incoming.callerID, name, incoming.isVideo, incoming.stateName),
            )
            return@withLock
        }
        if (_state.value.active != null && !_state.value.active!!.groupCall) {
            // active just ended; persist call history entry
            recordHistoryFor(_state.value.active!!)
            _state.value = _state.value.copy(active = null)
            stopCallService()
        }
        if (_state.value.incoming != null && !_state.value.incoming!!.groupCall) {
            _state.value = _state.value.copy(incoming = null)
        }
    }

    private suspend fun refreshGroup() = mutex.withLock {
        if (sdk.currentUserID().isBlank()) return@withLock
        val client = sdk.ensureClient()
        val active = runCatching { client.group.active() }.getOrNull()
        if (active != null && active.businessState != 2 && active.businessState != 3) {
            val participants = runCatching { client.group.participants(active.callID) }
                .getOrDefault(emptyList())
                .map { CallParticipantUi(it.userID, it.deviceID, it.identity, it.stateName, it.isLocal) }
            val name = groupName(active.groupID)
            _state.value = _state.value.copy(
                active = ActiveCallUi(
                    callID = active.callID,
                    groupCall = true,
                    groupID = active.groupID,
                    video = active.callType == 2,
                    peerID = active.groupID,
                    peerName = name,
                    outgoing = active.initiatorID == sdk.currentUserID(),
                    connected = active.businessState == 1,
                    mediaConnected = active.mediaState == "connected",
                    businessStateName = active.businessStateName,
                    participants = participants,
                    localAudioEnabled = active.localAudioEnabled,
                    localVideoEnabled = active.localVideoEnabled,
                    speakerEnabled = active.localSpeakerEnabled,
                    startedAt = (active.createdAt.takeIf { it > 0 } ?: System.currentTimeMillis()),
                    answeredAt = (active.startedAt.takeIf { it > 0 } ?: 0),
                    maxParticipants = active.maxParticipants.takeIf { it > 0 } ?: 9,
                ),
                incoming = null,
                error = null,
            )
            startCallService(_state.value.active!!)
            return@withLock
        }
        val incoming = runCatching { client.group.incoming() }.getOrDefault(emptyList()).firstOrNull {
            it.businessState != 2 && it.businessState != 3 && it.selfState != 3
        }
        if (incoming != null) {
            _state.value = _state.value.copy(
                active = null,
                incoming = IncomingCallUi(
                    callID = incoming.callID, groupCall = true, groupID = incoming.groupID,
                    peerID = incoming.initiatorID, peerName = groupName(incoming.groupID),
                    video = incoming.callType == 2, businessStateName = incoming.businessStateName,
                ),
            )
            return@withLock
        }
        if (_state.value.active?.groupCall == true) {
            recordHistoryFor(_state.value.active!!)
            _state.value = _state.value.copy(active = null)
            stopCallService()
        }
        if (_state.value.incoming?.groupCall == true) _state.value = _state.value.copy(incoming = null)
    }

    private suspend fun toActive(call: AIMCall): ActiveCallUi {
        val me = sdk.currentUserID()
        val peer = if (call.callerID == me) call.calleeID else call.callerID
        val participants = runCatching { sdk.ensureClient().rtc.participants() }.getOrDefault(emptyList())
            .map { CallParticipantUi(it.userID, it.deviceID, it.identity, "", it.userID == me) }
        val media = runCatching { sdk.ensureClient().media.state() }.getOrDefault("")
        return ActiveCallUi(
            callID = call.callID,
            groupCall = false,
            video = call.isVideo,
            peerID = peer,
            peerName = peerName(peer),
            outgoing = call.callerID == me,
            connected = call.answeredTime > 0 && !call.terminal,
            mediaConnected = media == "connected",
            businessStateName = call.stateName,
            participants = participants,
            localVideoEnabled = call.isVideo,
            speakerEnabled = !call.isVideo,
            startedAt = call.createTime.takeIf { it > 0 } ?: System.currentTimeMillis(),
            answeredAt = call.answeredTime.takeIf { it > 0 } ?: 0,
        )
    }

    private suspend fun peerName(userID: String): String {
        if (userID.isBlank()) return ""
        return runCatching { api.getUsersInfo(listOf(userID)).firstOrNull()?.nickname }.getOrNull().orEmpty().ifBlank { userID }
    }

    private suspend fun groupName(groupID: String): String =
        runCatching { api.getGroupsInfo(listOf(groupID)).firstOrNull()?.groupName }.getOrNull().orEmpty().ifBlank { groupID }

    suspend fun startSingle(calleeID: String, video: Boolean): Result<Unit> = runCatching {
        val uid = sdk.currentUserID()
        val target = calleeID.trim()
        if (target.isBlank() || target == uid) throw com.aim.core.common.AimError(1001, "通话对象无效")
        val call = sdk.ensureClient().rtc.startCall(target, if (video) 2 else 1)
        _state.value = _state.value.copy(active = toActive(call), incoming = null, error = null)
        startCallService(_state.value.active!!)
    }

    suspend fun acceptSingle(callID: String): Result<Unit> = runCatching {
        val call = sdk.ensureClient().rtc.acceptCall(callID)
        _state.value = _state.value.copy(active = toActive(call), incoming = null, error = null)
        startCallService(_state.value.active!!)
    }

    suspend fun rejectSingle(callID: String, reason: String = ""): Result<Unit> = runCatching {
        sdk.ensureClient().rtc.rejectCall(callID, reason)
        _state.value = _state.value.copy(incoming = null)
    }

    suspend fun cancelSingle(callID: String): Result<Unit> = runCatching {
        val call = sdk.ensureClient().rtc.cancelCall(callID)
        recordHistoryExport(call)
        _state.value = _state.value.copy(active = null)
        stopCallService()
    }

    suspend fun endSingle(callID: String): Result<Unit> = runCatching {
        val call = sdk.ensureClient().rtc.endCall(callID)
        recordHistoryExport(call)
        _state.value = _state.value.copy(active = null)
        stopCallService()
    }

    suspend fun startGroup(groupID: String, invite: List<String>, video: Boolean): Result<Unit> = runCatching {
        val call = sdk.ensureClient().group.start(groupID, invite.filter { it.isNotBlank() && it != sdk.currentUserID() }, if (video) 2 else 1)
        _state.value = _state.value.copy(
            active = ActiveCallUi(
                callID = call.callID, groupCall = true, groupID = call.groupID, video = call.callType == 2,
                peerID = call.groupID, peerName = groupName(call.groupID), outgoing = true,
                connected = call.businessState == 1, mediaConnected = call.mediaState == "connected",
                businessStateName = call.businessStateName, startedAt = call.createdAt.takeIf { it > 0 } ?: System.currentTimeMillis(),
                answeredAt = call.startedAt.takeIf { it > 0 } ?: 0, maxParticipants = call.maxParticipants.takeIf { it > 0 } ?: 9,
            ),
            incoming = null, error = null,
        )
        startCallService(_state.value.active!!)
    }

    suspend fun groupInvite(callID: String, users: List<String>): Result<Unit> = runCatching {
        val cleaned = users.map { it.trim() }.filter { it.isNotBlank() }
        if (cleaned.isEmpty()) return@runCatching
        sdk.ensureClient().group.invite(callID, cleaned)
        refreshGroup()
    }

    suspend fun acceptGroup(callID: String): Result<Unit> = runCatching {
        val call = sdk.ensureClient().group.accept(callID)
        _state.value = _state.value.copy(
            active = ActiveCallUi(
                callID = call.callID, groupCall = true, groupID = call.groupID, video = call.callType == 2,
                peerID = call.groupID, peerName = groupName(call.groupID), outgoing = false,
                connected = true, mediaConnected = call.mediaState == "connected",
                businessStateName = call.businessStateName, startedAt = System.currentTimeMillis(),
                answeredAt = System.currentTimeMillis(), maxParticipants = call.maxParticipants.takeIf { it > 0 } ?: 9,
            ),
            incoming = null, error = null,
        )
        startCallService(_state.value.active!!)
        refreshGroup()
    }

    suspend fun rejectGroup(callID: String): Result<Unit> = runCatching {
        sdk.ensureClient().group.reject(callID)
        _state.value = _state.value.copy(incoming = null)
    }

    suspend fun joinGroup(callID: String): Result<Unit> = runCatching {
        sdk.ensureClient().group.join(callID)
        refreshGroup()
    }

    suspend fun leaveGroup(callID: String): Result<Unit> = runCatching {
        sdk.ensureClient().group.leave(callID)
        _state.value.active?.let { recordHistoryFor(it) }
        _state.value = _state.value.copy(active = null)
        stopCallService()
    }

    suspend fun endGroup(callID: String): Result<Unit> = runCatching {
        val call = sdk.ensureClient().group.end(callID)
        _state.value.active?.let { recordHistoryFor(it) }
        _state.value = _state.value.copy(active = null)
        stopCallService()
    }

    suspend fun removeGroupParticipant(callID: String, userID: String): Result<Unit> = runCatching {
        sdk.ensureClient().group.remove(callID, userID)
        refreshGroup()
    }

    suspend fun toggleMicrophone(enabled: Boolean): Result<Unit> = runCatching {
        sdk.ensureClient().media.microphone(enabled)
        _state.value = _state.value.copy(active = _state.value.active?.copy(localAudioEnabled = enabled))
    }

    suspend fun toggleCamera(enabled: Boolean): Result<Unit> = runCatching {
        sdk.ensureClient().media.camera(enabled)
        _state.value = _state.value.copy(active = _state.value.active?.copy(localVideoEnabled = enabled))
    }

    suspend fun toggleSpeaker(enabled: Boolean): Result<Unit> = runCatching {
        sdk.ensureClient().media.speaker(enabled)
        _state.value = _state.value.copy(active = _state.value.active?.copy(speakerEnabled = enabled))
    }

    suspend fun switchCamera(): Result<Unit> = runCatching {
        sdk.ensureClient().media.switchCamera()
    }

    suspend fun refreshParticipants() {
        runCatching { if (_state.value.active?.groupCall == true) refreshGroup() else refreshSingle() }
    }

    private fun recordHistoryExport(call: AIMCall) {
        val active = _state.value.active ?: return
        if (active.callID != call.callID) return
        val snapshot = active.copy(connected = call.answeredTime > 0, answeredAt = call.answeredTime)
        scope.launch { recordHistoryFor(snapshot) }
    }

    private suspend fun recordHistoryFor(active: ActiveCallUi) {
        val uid = sdk.currentUserID()
        if (uid.isBlank()) return
        val entry = CallHistoryEntry(
            callID = active.callID,
            peerID = if (active.groupCall) "" else active.peerID,
            peerName = if (active.groupCall) "" else active.peerName,
            groupID = if (active.groupCall) active.groupID else "",
            groupName = if (active.groupCall) active.peerName else "",
            video = active.video,
            outgoing = active.outgoing,
            groupCall = active.groupCall,
            status = if (active.connected || active.answeredAt > 0) "completed" else if (active.outgoing) "cancelled" else "missed",
            startedAt = active.startedAt,
            endedAt = System.currentTimeMillis(),
            durationSeconds = if (active.answeredAt > 0) ((System.currentTimeMillis() - active.answeredAt) / 1000).coerceAtLeast(0) else 0,
        )
        runCatching { settings.saveCallHistoryEntry(uid, entry) }
        val merged = (listOf(entry) + _state.value.history.filterNot { it.callID == entry.callID }).sortedByDescending { it.startedAt }.take(100)
        _state.value = _state.value.copy(history = merged)
    }

    private fun startCallService(active: ActiveCallUi) {
        val intent = Intent(context, AimCallForegroundService::class.java).apply {
            action = AimCallForegroundService.ACTION_START
            putExtra(AimCallForegroundService.EXTRA_TITLE, active.displayTitle)
            putExtra(AimCallForegroundService.EXTRA_VIDEO, active.video)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent) else context.startService(intent)
        }
    }

    private fun stopCallService() {
        runCatching {
            context.stopService(Intent(context, AimCallForegroundService::class.java))
        }
    }

    fun clearError() {
        _state.value = _state.value.copy(error = null)
    }
}