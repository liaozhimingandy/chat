package com.aim.core.sdk.event

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.aim.core.model.ChatMessage
import com.aim.core.model.MessageContent
import com.aim.core.sdk.SdkConnectionState
import dagger.hilt.android.qualifiers.ApplicationContext
import im.aim.sdk.AIMClient
import im.aim.sdk.AIMEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.util.concurrent.CopyOnWriteArrayList
import javax.inject.Inject
import javax.inject.Singleton

/**
 * SDK 事件适配器：
 * - 唯一负责读取 AIMClient.events()，把原始 JSON 事件转成 Kotlin 类型；
 * - 管理连接/消息/会话/好友/群组/用户/RTC 监听器的注册与注销；
 * - 在主线程派发监听器，单个监听器抛异常不影响其它监听器与 Flow；
 * - 对上传进度做同值合并，账号切换或登出时清理临时状态；
 * - 消息业务去重由 SDK Core 负责，Android 只做类型转换、Flow 封装与主线程派发；
 * - 通过 generation 丢弃已解绑客户端/旧账号迟到的事件，避免跨账号串事件。
 */
@Singleton
class AimSdkEventAdapter @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = Any()

    private var collectJob: Job? = null
    private var generation = 0L
    private var accountID: String = ""

    private val _events = MutableSharedFlow<AimSdkEvent>(
        replay = 0,
        extraBufferCapacity = 256,
        onBufferOverflow = BufferOverflow.SUSPEND,
    )
    val events: SharedFlow<AimSdkEvent> = _events.asSharedFlow()

    private val _connectionState = MutableStateFlow(SdkConnectionState.CLOSED)
    val connectionState: StateFlow<SdkConnectionState> = _connectionState.asStateFlow()

    private val connectionListeners = CopyOnWriteArrayList<AimConnectionListener>()
    private val messageListeners = CopyOnWriteArrayList<AimMessageListener>()
    private val conversationListeners = CopyOnWriteArrayList<AimConversationListener>()
    private val friendshipListeners = CopyOnWriteArrayList<AimFriendshipListener>()
    private val groupListeners = CopyOnWriteArrayList<AimGroupListener>()
    private val userListeners = CopyOnWriteArrayList<AimUserListener>()
    private val rtcListeners = CopyOnWriteArrayList<AimRtcListener>()
    private val lifecycleListeners = CopyOnWriteArrayList<AimLifecycleListener>()
    private val businessListeners = CopyOnWriteArrayList<AimBusinessListener>()

    private val lastProgress = HashMap<String, Int>()
    private var everConnected = false
    private var reconnecting = false
    private var reconnectAnnounced = false

    val currentAccount: String get() = synchronized(lock) { accountID }

    fun addConnectionListener(listener: AimConnectionListener) { connectionListeners.addIfAbsent(listener) }
    fun removeConnectionListener(listener: AimConnectionListener) { connectionListeners.remove(listener) }
    fun addMessageListener(listener: AimMessageListener) { messageListeners.addIfAbsent(listener) }
    fun removeMessageListener(listener: AimMessageListener) { messageListeners.remove(listener) }
    fun addConversationListener(listener: AimConversationListener) { conversationListeners.addIfAbsent(listener) }
    fun removeConversationListener(listener: AimConversationListener) { conversationListeners.remove(listener) }
    fun addFriendshipListener(listener: AimFriendshipListener) { friendshipListeners.addIfAbsent(listener) }
    fun removeFriendshipListener(listener: AimFriendshipListener) { friendshipListeners.remove(listener) }
    fun addGroupListener(listener: AimGroupListener) { groupListeners.addIfAbsent(listener) }
    fun removeGroupListener(listener: AimGroupListener) { groupListeners.remove(listener) }
    fun addUserListener(listener: AimUserListener) { userListeners.addIfAbsent(listener) }
    fun removeUserListener(listener: AimUserListener) { userListeners.remove(listener) }
    fun addRtcListener(listener: AimRtcListener) { rtcListeners.addIfAbsent(listener) }
    fun removeRtcListener(listener: AimRtcListener) { rtcListeners.remove(listener) }
    fun addLifecycleListener(listener: AimLifecycleListener) { lifecycleListeners.addIfAbsent(listener) }
    fun removeLifecycleListener(listener: AimLifecycleListener) { lifecycleListeners.remove(listener) }
    fun addBusinessListener(listener: AimBusinessListener) { businessListeners.addIfAbsent(listener) }
    fun removeBusinessListener(listener: AimBusinessListener) { businessListeners.remove(listener) }

    /** 必须在登录前调用：启动事件采集，之后注册的监听器才能收到登录阶段事件。 */
    fun attach(client: AIMClient, accountID: String = "") {
        val gen: Long
        synchronized(lock) {
            generation += 1
            gen = generation
            collectJob?.cancel()
            this.accountID = accountID
            clearStateLocked()
            emitLocalStateLocked(SdkConnectionState.READY)
        }
        collectJob = scope.launch {
            runCatching {
                client.events().collect { event ->
                    if (synchronized(lock) { gen == generation }) {
                        handle(event, gen)
                    }
                }
            }
        }
    }

    fun setAccount(accountID: String) {
        synchronized(lock) {
            this.accountID = accountID
            clearStateLocked()
        }
    }

    fun updateConnectionState(state: SdkConnectionState) {
        _connectionState.value = state
    }

    fun detach() {
        synchronized(lock) {
            generation += 1
            collectJob?.cancel()
            collectJob = null
            accountID = ""
            clearStateLocked()
            _connectionState.value = SdkConnectionState.CLOSED
        }
    }

    private fun clearStateLocked() {
        lastProgress.clear()
        everConnected = false
        reconnecting = false
        reconnectAnnounced = false
    }

    private fun emitLocalStateLocked(state: SdkConnectionState) {
        _connectionState.value = state
    }

    private suspend fun handle(evt: AIMEvent, gen: Long) {
        val raw = evt.payloadJson ?: evt.payload?.toString()
        when {
            evt.type.startsWith("im.conn.") -> handleConnection(evt.type, raw)
            evt.type.startsWith("sdk.") -> handleLifecycle(evt.type, raw)
            evt.type in MESSAGE_RECV_TYPES -> handleMessages(evt.type, raw)
            evt.type == "im.message.send_start" -> handleSendStart(raw)
            evt.type == "im.message.send_progress" -> handleSendProgress(raw)
            evt.type == "im.message.send_success" -> handleSendSuccess(raw)
            evt.type == "im.message.send_failed" -> handleSendFailed(raw)
            evt.type in MESSAGE_ACTION_TYPES -> handleMessageAction(evt.type, raw)
            evt.type == "im.business.message_received" -> handleBusiness(raw)
            evt.type.startsWith("im.conversation.") -> handleConversation(evt.type, raw)
            evt.type.startsWith("im.friend.") -> handleFriendship(evt.type, raw)
            evt.type.startsWith("im.group.") -> handleGroup(evt.type, raw)
            evt.type.startsWith("im.user.") -> handleUser(evt.type, raw)
            evt.type.startsWith("rtc.") -> handleRtc(evt, raw)
        }
    }

    private suspend fun handleConnection(type: String, raw: String?) {
        val payload = AimEventParser.parseObject(raw)
        val suffix = type.removePrefix("im.conn.")
        val error = if (suffix in setOf("failed", "disconnected", "reconnect_failed", "token_invalid", "token_expired")) {
            AimEventParser.connectionError(suffix, payload, accountID)
        } else null
        when (suffix) {
            "connecting" -> {
                val isReconnect = synchronized(lock) { reconnecting || everConnected }
                val state = if (isReconnect) SdkConnectionState.RECONNECTING else SdkConnectionState.CONNECTING
                val announce = synchronized(lock) {
                    if (isReconnect) {
                        reconnecting = true
                        if (!reconnectAnnounced) { reconnectAnnounced = true; true } else false
                    } else true
                }
                _connectionState.value = state
                emit(AimSdkEvent.Connection(type, state))
                if (announce) {
                    dispatch(connectionListeners) { if (isReconnect) it.onReconnecting() else it.onConnecting() }
                }
            }
            "reconnecting" -> {
                val announce = synchronized(lock) {
                    reconnecting = true
                    if (!reconnectAnnounced) { reconnectAnnounced = true; true } else false
                }
                _connectionState.value = SdkConnectionState.RECONNECTING
                emit(AimSdkEvent.Connection(type, SdkConnectionState.RECONNECTING))
                if (announce) dispatch(connectionListeners) { it.onReconnecting() }
            }
            "connected" -> {
                val wasReconnect = synchronized(lock) {
                    val r = reconnecting || reconnectAnnounced || (everConnected && _connectionState.value in setOf(
                        SdkConnectionState.FAILED, SdkConnectionState.RECONNECTING, SdkConnectionState.DISCONNECTED,
                    ))
                    everConnected = true
                    reconnecting = false
                    reconnectAnnounced = false
                    r
                }
                _connectionState.value = SdkConnectionState.CONNECTED
                emit(AimSdkEvent.Connection(type, SdkConnectionState.CONNECTED))
                dispatch(connectionListeners) { if (wasReconnect) it.onReconnectSuccess() else it.onConnected() }
            }
            "reconnect_success" -> {
                _connectionState.value = SdkConnectionState.CONNECTED
                emit(AimSdkEvent.Connection(type, SdkConnectionState.CONNECTED))
            }
            "disconnected" -> {
                val err = error ?: AimSdkError(AimErrorSource.WEBSOCKET, -1, "连接已断开", userId = accountID)
                synchronized(lock) {
                    reconnecting = false
                    reconnectAnnounced = false
                }
                _connectionState.value = SdkConnectionState.DISCONNECTED
                emit(AimSdkEvent.Connection(type, SdkConnectionState.DISCONNECTED, err))
                dispatch(connectionListeners) { it.onDisconnected(err) }
            }
            "failed" -> {
                val err = error ?: AimSdkError(AimErrorSource.WEBSOCKET, -1, "连接失败", userId = accountID)
                val wasReconnect = synchronized(lock) { reconnecting || everConnected }
                synchronized(lock) { reconnecting = wasReconnect; reconnectAnnounced = false }
                _connectionState.value = SdkConnectionState.FAILED
                emit(AimSdkEvent.Connection(type, SdkConnectionState.FAILED, err))
                dispatch(connectionListeners) {
                    it.onConnectFailed(err)
                    it.onDisconnected(err)
                    it.onError(err)
                }
            }
            "reconnect_failed" -> {
                val err = error ?: AimSdkError(AimErrorSource.WEBSOCKET, -1, "重连失败", userId = accountID)
                _connectionState.value = SdkConnectionState.FAILED
                emit(AimSdkEvent.Connection(type, SdkConnectionState.FAILED, err))
                dispatch(connectionListeners) { it.onReconnectFailed(err) }
            }
            "kicked_offline" -> {
                _connectionState.value = SdkConnectionState.KICKED
                emit(AimSdkEvent.Connection(type, SdkConnectionState.KICKED))
                dispatch(connectionListeners) { it.onKickedOffline() }
            }
            "token_expired", "token_invalid" -> {
                val err = error ?: AimSdkError(AimErrorSource.TOKEN, 1507, "登录态已失效，请重新登录", userId = accountID)
                _connectionState.value = SdkConnectionState.TOKEN_EXPIRED
                emit(AimSdkEvent.Connection(type, SdkConnectionState.TOKEN_EXPIRED, err))
                dispatch(connectionListeners) { it.onTokenExpired(err); it.onError(err) }
            }
        }
    }

    private suspend fun handleLifecycle(type: String, raw: String?) {
        val obj = AimEventParser.parseObject(raw)
        val userID = AimEventParser.str(obj, "userID", "userId", "accountId").ifBlank { accountID }
        val err = when (type) {
            "sdk.init_failed" -> lifecycleError("SDK 初始化失败", raw, AimErrorSource.INITIALIZATION)
            "sdk.login_failed" -> lifecycleError("登录失败", raw, AimErrorSource.AUTH)
            else -> null
        }
        when (type) {
            "sdk.initialized" -> {
                if (_connectionState.value in setOf(SdkConnectionState.CLOSED, SdkConnectionState.INITIALIZING)) {
                    _connectionState.value = SdkConnectionState.READY
                }
                emit(AimSdkEvent.Lifecycle(type, accountID = userID))
                dispatch(lifecycleListeners) { it.onInitialized() }
            }
            "sdk.init_failed" -> {
                _connectionState.value = SdkConnectionState.FAILED
                emit(AimSdkEvent.Lifecycle(type, error = err, accountID = userID))
                dispatch(lifecycleListeners) { it.onInitFailed(err!!) }
            }
            "sdk.login" -> {
                emit(AimSdkEvent.Lifecycle(type, accountID = userID))
                dispatch(lifecycleListeners) { it.onLogin(userID) }
            }
            "sdk.login_failed" -> {
                emit(AimSdkEvent.Lifecycle(type, error = err, accountID = userID))
                dispatch(lifecycleListeners) { it.onLoginFailed(err!!, userID) }
            }
            "sdk.logout" -> {
                _connectionState.value = SdkConnectionState.LOGGED_OUT
                emit(AimSdkEvent.Lifecycle(type, accountID = userID))
                dispatch(lifecycleListeners) { it.onLogout() }
            }
            "sdk.closed" -> {
                _connectionState.value = SdkConnectionState.CLOSED
                synchronized(lock) {
                    everConnected = false
                    reconnecting = false
                    reconnectAnnounced = false
                }
                emit(AimSdkEvent.Lifecycle(type, accountID = userID))
                dispatch(lifecycleListeners) { it.onClosed() }
            }
            "sdk.rtc_ready" -> {
                emit(AimSdkEvent.Lifecycle(type, accountID = userID))
                dispatch(lifecycleListeners) { it.onRtcReady() }
            }
            else -> emit(AimSdkEvent.Lifecycle(type, error = err, accountID = userID))
        }
    }

    private fun lifecycleError(fallback: String, raw: String?, source: AimErrorSource): AimSdkError {
        val obj = AimEventParser.parseObject(raw)
        val code = AimEventParser.intVal(obj, "code", "errCode", "err_code") ?: -1
        val message = AimEventParser.str(obj, "errMsg", "message", "msg").ifBlank { fallback }
        return AimSdkError(source, code, AimEventParser.friendlyMessage(code, message), userId = accountID)
    }

    private suspend fun handleMessages(type: String, raw: String?) {
        val offline = type == "im.message.offline" || type == "im.offline_message"
        val onlineOnly = type == "im.online_only_message"
        val objects = AimEventParser.parseMessageObjects(raw)
        for (obj in objects) {
            val msg = runCatching { MessageContent.decodeRawJson(obj) }.getOrNull() ?: continue
            if (onlineOnly) {
                emit(AimSdkEvent.MessageAction(type, message = msg))
                dispatch(messageListeners) { it.onRecvOnlineOnlyMessage(msg) }
                continue
            }
            emit(AimSdkEvent.MessageReceived(msg, offline))
            dispatch(messageListeners) {
                if (offline) it.onRecvOfflineMessage(msg) else it.onRecvNewMessage(msg)
            }
        }
    }

    private suspend fun handleSendStart(raw: String?) {
        val obj = AimEventParser.parseObject(raw) ?: return
        val clientMsgID = AimEventParser.str(obj, "clientMsgID", "clientMsgId", "client_msg_id")
        val recvID = AimEventParser.str(obj, "recvID", "recvId")
        val groupID = AimEventParser.str(obj, "groupID", "groupId")
        synchronized(lock) { lastProgress.remove(clientMsgID) }
        emit(AimSdkEvent.MessageSendStart(clientMsgID, recvID, groupID))
        dispatch(messageListeners) { it.onMessageSendStart(clientMsgID, recvID, groupID) }
    }

    private suspend fun handleBusiness(raw: String?) {
        val text = raw?.takeIf { it.isNotBlank() } ?: return
        android.util.Log.i("AimSdkEvent", "business event raw=$text")
        emit(AimSdkEvent.BusinessMessage(text))
        dispatch(businessListeners) { it.onCustomBusinessMessage(text) }
    }

    private suspend fun handleSendProgress(raw: String?) {
        val obj = AimEventParser.parseObject(raw) ?: return
        val clientMsgID = obj.optString("clientMsgID")
        val progress = obj.optInt("progress", 0).coerceIn(0, 100)
        val recvID = obj.optString("recvID")
        val groupID = obj.optString("groupID")
        val duplicate = synchronized(lock) {
            val key = clientMsgID.ifBlank { "$recvID|$groupID" }
            if (lastProgress[key] == progress) true else { lastProgress[key] = progress; false }
        }
        if (duplicate) return
        emit(AimSdkEvent.MessageSendProgress(clientMsgID, progress, recvID, groupID))
        dispatch(messageListeners) { it.onMessageSendProgress(clientMsgID, progress) }
    }

    private suspend fun handleSendSuccess(raw: String?) {
        val obj = AimEventParser.parseObject(raw) ?: return
        val clientMsgID = obj.optString("clientMsgID")
        val messageObj = obj.optJSONObject("message") ?: obj.optJSONObject("msg")
        val message = messageObj?.let { runCatching { MessageContent.decodeRawJson(it) }.getOrNull() }
        val finalID = clientMsgID.ifBlank { message?.clientMsgID.orEmpty() }
        synchronized(lock) { lastProgress.remove(finalID) }
        emit(AimSdkEvent.MessageSendSuccess(finalID, message))
        dispatch(messageListeners) { it.onMessageSendSuccess(finalID, message) }
    }

    private suspend fun handleSendFailed(raw: String?) {
        val obj = AimEventParser.parseObject(raw)
        val clientMsgID = AimEventParser.str(obj, "clientMsgID", "clientMsgId", "client_msg_id")
        val code = AimEventParser.intVal(obj, "code", "errCode", "err_code") ?: -1
        val message = AimEventParser.str(obj, "message", "errMsg", "msg").ifBlank { "消息发送失败" }
        val error = AimSdkError(
            source = AimEventParser.errorSourceForMessageFailure(code, message),
            code = code,
            message = AimEventParser.friendlyMessage(code, message),
            userId = accountID,
            correlationId = clientMsgID.takeIf { it.isNotBlank() },
        )
        synchronized(lock) { lastProgress.remove(clientMsgID) }
        emit(AimSdkEvent.MessageSendFailed(clientMsgID, error))
        dispatch(messageListeners) { it.onMessageSendFailed(clientMsgID, error) }
    }

    private suspend fun handleMessageAction(type: String, raw: String?) {
        val obj = AimEventParser.parseObject(raw)
        val msg = AimEventParser.parseMessageObjects(raw).firstOrNull()
            ?.let { runCatching { MessageContent.decodeRawJson(it) }.getOrNull() }
        when (type) {
            "im.read_receipt" -> {
                val receipt = AimEventParser.parseReadReceipt(obj)
                emit(AimSdkEvent.MessageAction(type, message = msg, readReceipt = receipt))
                dispatch(messageListeners) { it.onRecvMessageReadReceipt(receipt) }
            }
            "im.message_revoked" -> {
                val revoked = AimEventParser.parseRevoked(obj)
                emit(AimSdkEvent.MessageAction(type, message = msg, revoked = revoked))
                dispatch(messageListeners) { it.onRecvMessageRevoked(revoked) }
            }
            "im.message_deleted" -> {
                val deleted = AimEventParser.parseDeleted(obj)
                emit(AimSdkEvent.MessageAction(type, message = msg, deleted = deleted))
                dispatch(messageListeners) { it.onRecvMessageDeleted(deleted) }
            }
            else -> emit(AimSdkEvent.MessageAction(type, message = msg))
        }
    }

    private suspend fun handleConversation(type: String, raw: String?) {
        val suffix = type.removePrefix("im.conversation.")
        val ids = AimEventParser.parseConversationIDs(raw)
        when (suffix) {
            "sync_start" -> {
                emit(AimSdkEvent.Conversation(type))
                dispatch(conversationListeners) { it.onConversationSyncStarted() }
            }
            "sync_progress" -> {
                val p = AimEventParser.parseInt(raw)
                emit(AimSdkEvent.Conversation(type, syncProgress = p))
                dispatch(conversationListeners) { it.onConversationSyncProgress(p ?: 0) }
            }
            "sync_finish" -> {
                emit(AimSdkEvent.Conversation(type))
                dispatch(conversationListeners) { it.onConversationSyncFinished() }
            }
            "sync_failed" -> {
                val obj = AimEventParser.parseObject(raw)
                val msg = AimEventParser.str(obj, "errMsg", "message").ifBlank { "会话同步失败" }
                val err = AimSdkError(AimErrorSource.CONVERSATION, -1, msg, userId = accountID)
                emit(AimSdkEvent.Conversation(type, error = err))
                dispatch(conversationListeners) { it.onConversationSyncFailed(err) }
            }
            "new" -> {
                emit(AimSdkEvent.Conversation(type, conversationIDs = ids))
                dispatch(conversationListeners) { it.onNewConversation(ids) }
            }
            "changed" -> {
                emit(AimSdkEvent.Conversation(type, conversationIDs = ids))
                dispatch(conversationListeners) { it.onConversationChanged(ids) }
            }
            "unread_changed" -> {
                val total = AimEventParser.parseInt(raw)
                emit(AimSdkEvent.Conversation(type, totalUnread = total))
                dispatch(conversationListeners) { it.onTotalUnreadMessageCountChanged(total ?: 0) }
            }
            "typing_changed" -> {
                val typing = AimEventParser.parseTypingStatus(AimEventParser.parseObject(raw))
                emit(AimSdkEvent.Conversation(type, typing = typing))
                dispatch(conversationListeners) { it.onConversationTypingChanged(typing) }
            }
        }
    }

    private suspend fun handleFriendship(type: String, raw: String?) {
        val data = AimEventParser.parseFriendEvent(AimEventParser.parseObject(raw))
        emit(AimSdkEvent.Friendship(type, data))
        val suffix = type.removePrefix("im.friend.")
        dispatch(friendshipListeners) {
            when (suffix) {
                "application_added" -> it.onFriendApplicationAdded(data)
                "application_deleted" -> it.onFriendApplicationDeleted(data)
                "application_accepted" -> it.onFriendApplicationAccepted(data)
                "application_rejected" -> it.onFriendApplicationRejected(data)
                "added" -> it.onFriendAdded(data)
                "deleted" -> it.onFriendDeleted(data)
                "info_changed" -> it.onFriendInfoChanged(data)
                "black_added" -> it.onBlackAdded(data)
                "black_deleted" -> it.onBlackDeleted(data)
            }
        }
    }

    private suspend fun handleGroup(type: String, raw: String?) {
        val data = AimEventParser.parseGroupEvent(AimEventParser.parseObject(raw))
        emit(AimSdkEvent.Group(type, data.groupID, data))
        val suffix = type.removePrefix("im.group.")
        dispatch(groupListeners) {
            when (suffix) {
                "joined_added" -> it.onJoinedGroupAdded(data)
                "joined_deleted" -> it.onJoinedGroupDeleted(data)
                "member_added" -> it.onGroupMemberAdded(data)
                "member_deleted" -> it.onGroupMemberDeleted(data)
                "application_added" -> it.onGroupApplicationAdded(data)
                "application_deleted" -> it.onGroupApplicationDeleted(data)
                "info_changed" -> it.onGroupInfoChanged(data)
                "dismissed" -> it.onGroupDismissed(data)
                "member_info_changed" -> it.onGroupMemberInfoChanged(data)
                "application_accepted" -> it.onGroupApplicationAccepted(data)
                "application_rejected" -> it.onGroupApplicationRejected(data)
            }
        }
    }

    private suspend fun handleUser(type: String, raw: String?) {
        val data = AimEventParser.parseUserEvent(AimEventParser.parseObject(raw))
        emit(AimSdkEvent.User(type, data.userID, data))
        val suffix = type.removePrefix("im.user.")
        dispatch(userListeners) {
            when (suffix) {
                "self_updated" -> it.onSelfInfoChanged(data)
                "status_changed" -> it.onUserOnlineStatusChanged(data)
                "command_add" -> it.onUserCommandAdded(data)
                "command_delete" -> it.onUserCommandDeleted(data)
                "command_update" -> it.onUserCommandUpdated(data)
            }
        }
    }

    private suspend fun handleRtc(evt: AIMEvent, raw: String?) {
        val data = AimEventParser.parseRtcEvent(AimEventParser.parseObject(raw), evt.key)
        emit(AimSdkEvent.Rtc(evt.type, data.callID, data))
        dispatch(rtcListeners) {
            when (evt.type) {
                "rtc.call.started" -> it.onCallStarted(data)
                "rtc.call.incoming" -> it.onIncomingCall(data)
                "rtc.call.accepted" -> it.onCallAccepted(data)
                "rtc.call.rejected" -> it.onCallRejected(data)
                "rtc.call.connected" -> it.onCallConnected(data)
                "rtc.call.reconnecting" -> it.onCallReconnecting(data)
                "rtc.call.reconnected" -> it.onCallReconnected(data)
                "rtc.call.ended" -> it.onCallEnded(data)
                "rtc.call.failed" -> it.onCallFailed(data)
                "rtc.call.participant_joined" -> it.onParticipantJoined(data)
                "rtc.call.participant_left" -> it.onParticipantLeft(data)
                "rtc.call.track_subscribed" -> it.onCallTrackSubscribed(data)
                "rtc.group.call.started" -> it.onGroupCallStarted(data)
                "rtc.group.call.incoming" -> it.onGroupCallIncoming(data)
                "rtc.group.call.invited" -> it.onGroupCallInvited(data)
                "rtc.group.call.accepted" -> it.onGroupCallAccepted(data)
                "rtc.group.call.rejected" -> it.onGroupCallRejected(data)
                "rtc.group.call.joined" -> it.onGroupCallJoined(data)
                "rtc.group.call.left" -> it.onGroupCallLeft(data)
                "rtc.group.call.ended" -> it.onGroupCallEnded(data)
                "rtc.group.call.participant_joined" -> it.onGroupCallParticipantJoined(data)
                "rtc.group.call.participant_left" -> it.onGroupCallParticipantLeft(data)
                "rtc.group.call.participant_removed" -> it.onGroupCallParticipantRemoved(data)
                "rtc.group.call.full" -> it.onGroupCallFull(data)
                "rtc.group.call.state_changed" -> it.onGroupCallStateChanged(data)
                "rtc.group.call.participant_track_subscribed" -> it.onGroupCallParticipantTrackSubscribed(data)
                "rtc.group.call.peer_joined" -> it.onGroupCallPeerJoined(data)
                "rtc.group.call.peer_left" -> it.onGroupCallPeerLeft(data)
                "rtc.media.connected" -> it.onMediaConnected(data)
                "rtc.media.disconnected" -> it.onMediaDisconnected(data)
                "rtc.media.failed" -> it.onMediaFailed(data)
                "rtc.token.expiring" -> it.onTokenExpiring(data)
                "rtc.group.media.connected" -> it.onGroupMediaConnected(data)
                "rtc.group.media.disconnected" -> it.onGroupMediaDisconnected(data)
                "rtc.group.media.reconnecting" -> it.onGroupMediaReconnecting(data)
                "rtc.group.media.reconnected" -> it.onGroupMediaReconnected(data)
                "rtc.group.media.failed" -> it.onGroupMediaFailed(data)
                "rtc.group.token.expiring" -> it.onGroupTokenExpiring(data)
            }
        }
    }

    private suspend fun emit(event: AimSdkEvent) {
        _events.emit(event)
    }

    private fun <T> dispatch(listeners: List<T>, block: (T) -> Unit) {
        if (listeners.isEmpty()) return
        val snapshot = listeners.toList()
        mainHandler.post {
            for (listener in snapshot) {
                runCatching { block(listener) }
            }
        }
    }

    companion object {
        private val MESSAGE_RECV_TYPES = setOf(
            "im.message.new", "im.message.offline", "im.message_received", "im.offline_message", "im.online_only_message",
        )
        private val MESSAGE_ACTION_TYPES = setOf("im.read_receipt", "im.message_revoked", "im.message_deleted")
    }
}

/** 纯 JSON 解析工具，可脱离 Android 环境做单元测试。 */
object AimEventParser {
    fun parseAny(raw: String?): Any? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty() || text == "null") return null
        return runCatching { JSONTokener(text).nextValue() }.getOrNull() ?: text
    }

    fun unwrap(raw: String?): Any? {
        var value = parseAny(raw)
        var depth = 0
        while (value is String && depth < 4) {
            val nested = value.trim()
            if (!nested.startsWith("{") && !nested.startsWith("[") && !nested.startsWith("\"")) break
            value = runCatching { JSONTokener(nested).nextValue() }.getOrNull() ?: break
            depth++
        }
        return value
    }

    fun parseObject(raw: String?): JSONObject? = when (val value = unwrap(raw)) {
        is JSONObject -> value
        is JSONArray -> JSONObject().put("items", value)
        is String -> JSONObject().put("value", value)
        null -> null
        else -> JSONObject().put("value", value)
    }

    fun parseInt(raw: String?): Int? = when (val value = unwrap(raw)) {
        is Number -> value.toInt()
        is String -> value.toIntOrNull()
        is JSONObject -> value.optInt("progress", value.optInt("totalUnread", value.optInt("value", 0)))
        else -> null
    }

    fun parseMessageObjects(raw: String?): List<JSONObject> {
        val out = ArrayList<JSONObject>()
        collectMessages(unwrap(raw), out, 0)
        return out
    }

    private fun collectMessages(value: Any?, out: MutableList<JSONObject>, depth: Int) {
        if (value == null || depth > 5) return
        when (value) {
            is JSONArray -> for (i in 0 until value.length()) collectMessages(value.opt(i), out, depth + 1)
            is JSONObject -> {
                if (looksLikeMessage(value)) {
                    out.add(value)
                } else {
                    for (key in LIST_KEYS) {
                        if (value.has(key)) collectMessages(value.opt(key), out, depth + 1)
                    }
                }
            }
            is String -> if (value.trim().startsWith("{") || value.trim().startsWith("[")) {
                collectMessages(unwrap(value), out, depth + 1)
            }
        }
    }

    private fun looksLikeMessage(obj: JSONObject): Boolean =
        obj.has("clientMsgID") || obj.has("serverMsgID") ||
            (obj.has("contentType") && (obj.has("sendID") || obj.has("recvID") || obj.has("groupID")))

    private val LIST_KEYS = listOf("messages", "messageList", "msgList", "list", "data", "items", "message", "msg")

    fun parseConversationIDs(raw: String?): List<String> {
        val out = LinkedHashSet<String>()
        collectConversationIDs(unwrap(raw), out, 0)
        return out.toList()
    }

    private fun collectConversationIDs(value: Any?, out: MutableSet<String>, depth: Int) {
        if (value == null || depth > 5) return
        when (value) {
            is String -> {
                val v = value.trim()
                if (v.startsWith("[") || v.startsWith("{")) collectConversationIDs(unwrap(v), out, depth + 1)
                else if (v.isNotBlank() && !v.equals("null", true)) out.add(v)
            }
            is JSONArray -> for (i in 0 until value.length()) collectConversationIDs(value.opt(i), out, depth + 1)
            is JSONObject -> {
                val id = value.optString("conversationID").ifBlank { value.optString("conversationId") }
                if (id.isNotBlank()) out.add(id)
                for (key in listOf("conversationIDList", "conversationIDs", "conversationIdList", "ids", "list", "items", "data")) {
                    if (value.has(key)) collectConversationIDs(value.opt(key), out, depth + 1)
                }
            }
        }
    }

    fun extractGroupID(obj: JSONObject?): String =
        str(obj, "groupID", "groupId", "group_id").ifBlank {
            str(objByKey(obj, "groupInfo", "group_info", "group"), "groupID", "groupId", "group_id")
        }

    fun extractUserID(obj: JSONObject?): String {
        val direct = str(obj, "userID", "userId", "user_id")
        if (direct.isNotBlank()) return direct
        val nested = str(objByKey(obj, "userInfo", "user_info", "user"), "userID", "userId", "user_id")
        if (nested.isNotBlank()) return nested
        return str(obj, "fromUserID", "toUserID", "memberUserID", "applicantUserID", "callerID", "initiatorID")
    }

    /** 大小写不敏感地取第一个命中的字段值。 */
    fun find(obj: JSONObject?, vararg names: String): Any? {
        if (obj == null) return null
        for (name in names) if (obj.has(name)) return obj.opt(name)
        val wanted = names.map { it.lowercase() }.toSet()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            if (k.lowercase() in wanted) return obj.opt(k)
        }
        return null
    }

    fun str(obj: JSONObject?, vararg names: String): String =
        when (val v = find(obj, *names)) {
            null, JSONObject.NULL -> ""
            is String -> v
            is Number, is Boolean -> v.toString()
            else -> ""
        }

    fun intVal(obj: JSONObject?, vararg names: String): Int? =
        when (val v = find(obj, *names)) {
            null, JSONObject.NULL -> null
            is Number -> v.toInt()
            is String -> v.toIntOrNull()
            is Boolean -> if (v) 1 else 0
            else -> null
        }

    fun longVal(obj: JSONObject?, vararg names: String): Long =
        when (val v = find(obj, *names)) {
            is Number -> v.toLong()
            is String -> v.toLongOrNull() ?: 0L
            else -> 0L
        }

    fun boolVal(obj: JSONObject?, vararg names: String): Boolean =
        when (val v = find(obj, *names)) {
            is Boolean -> v
            is Number -> v.toInt() != 0
            is String -> v.equals("true", true) || v == "1"
            else -> false
        }

    fun objByKey(obj: JSONObject?, vararg names: String): JSONObject? =
        when (val v = find(obj, *names)) {
            is JSONObject -> v
            is String -> parseObject(v)
            else -> null
        }

    private fun stringList(obj: JSONObject?, vararg names: String): List<String> {
        val out = ArrayList<String>()
        fun collect(v: Any?, depth: Int) {
            if (v == null || depth > 3) return
            when (v) {
                is JSONArray -> for (i in 0 until v.length()) collect(v.opt(i), depth + 1)
                is String -> if (v.isNotBlank()) out.add(v)
                is Number -> out.add(v.toString())
                is JSONObject -> for (key in listOf("messageIDList", "messageIDs", "clientMsgIDList", "serverMsgIDList", "ids", "list", "items")) {
                    find(v, key)?.let { collect(it, depth + 1) }
                }
            }
        }
        collect(find(obj, *names), 0)
        return out
    }

    private fun intList(obj: JSONObject?, vararg names: String): List<Int> {
        val out = ArrayList<Int>()
        fun collect(v: Any?, depth: Int) {
            if (v == null || depth > 3) return
            when (v) {
                is JSONArray -> for (i in 0 until v.length()) collect(v.opt(i), depth + 1)
                is Number -> out.add(v.toInt())
                is String -> v.trim().toIntOrNull()?.let { out.add(it) }
            }
        }
        collect(find(obj, *names), 0)
        return out
    }

    fun parseReadReceipt(obj: JSONObject?): AimMessageReadReceipt = AimMessageReadReceipt(
        conversationID = str(obj, "conversationID", "conversationId", "conversation_id"),
        messageIDs = stringList(obj, "messageIDList", "messageIDs", "messageIdList", "clientMsgIDList", "serverMsgIDList", "msgIDs"),
        readTime = longVal(obj, "readTime", "read_time", "time"),
        userID = extractUserID(obj),
    )

    fun parseRevoked(obj: JSONObject?): AimMessageRevoked = AimMessageRevoked(
        conversationID = str(obj, "conversationID", "conversationId", "conversation_id"),
        clientMsgID = str(obj, "clientMsgID", "clientMsgId", "client_msg_id"),
        serverMsgID = str(obj, "serverMsgID", "serverMsgId", "server_msg_id"),
        sendID = str(obj, "sendID", "sendId", "send_id", "senderID"),
        operatorID = str(obj, "operatorID", "operatorId", "revokerID", "revokeBy"),
        revokeTime = longVal(obj, "revokeTime", "revoke_time", "time"),
    )

    fun parseDeleted(obj: JSONObject?): AimMessageDeleted = AimMessageDeleted(
        conversationID = str(obj, "conversationID", "conversationId", "conversation_id"),
        clientMsgID = str(obj, "clientMsgID", "clientMsgId", "client_msg_id"),
        serverMsgID = str(obj, "serverMsgID", "serverMsgId", "server_msg_id"),
        sendID = str(obj, "sendID", "sendId", "send_id", "senderID"),
        operatorID = str(obj, "operatorID", "operatorId", "deleteBy"),
        deleteTime = longVal(obj, "deleteTime", "delete_time", "time"),
    )

    fun parseTypingStatus(obj: JSONObject?): AimTypingStatus = AimTypingStatus(
        conversationID = str(obj, "conversationID", "conversationId", "conversation_id"),
        userID = extractUserID(obj),
        isTyping = boolVal(obj, "isTyping", "typing", "is_typing"),
    )

    fun parseFriendEvent(obj: JSONObject?): AimFriendEvent {
        val nested = objByKey(obj, "friendInfo", "friend_info", "friend", "application")
        val source = if (nested != null && str(obj, "userID", "fromUserID", "toUserID").isBlank()) nested else obj
        return AimFriendEvent(
            userID = str(source, "userID", "userId", "user_id").ifBlank { extractUserID(source) },
            fromUserID = str(source, "fromUserID", "fromUserId", "from_user_id"),
            toUserID = str(source, "toUserID", "toUserId", "to_user_id"),
            nickname = str(source, "nickname", "nickName"),
            faceURL = str(source, "faceURL", "faceUrl", "face_url", "avatar"),
            remark = str(source, "remark", "remarkName"),
            reqMsg = str(source, "reqMsg", "reqMessage", "req_msg", "message", "wording"),
            handleResult = intVal(source, "handleResult", "handle_result") ?: 0,
            handleMsg = str(source, "handleMsg", "handle_msg"),
        )
    }

    fun parseGroupEvent(obj: JSONObject?): AimGroupEvent {
        val groupInfo = objByKey(obj, "groupInfo", "group_info", "group")
        val memberInfo = objByKey(obj, "groupMemberInfo", "memberInfo", "member_info", "member")
        val base = if (groupInfo != null && str(obj, "groupID", "groupId").isBlank()) groupInfo else obj
        val groupID = str(obj, "groupID", "groupId", "group_id").ifBlank {
            str(groupInfo, "groupID", "groupId", "group_id").ifBlank {
                str(memberInfo, "groupID", "groupId", "group_id")
            }
        }
        val member = memberInfo ?: base
        return AimGroupEvent(
            groupID = groupID,
            groupName = str(base, "groupName", "group_name").ifBlank { str(groupInfo, "groupName", "group_name") },
            faceURL = str(base, "faceURL", "faceUrl", "face_url").ifBlank { str(groupInfo, "faceURL", "faceUrl", "face_url") },
            ownerID = str(base, "ownerID", "ownerId", "owner_id").ifBlank { str(groupInfo, "ownerID", "ownerId", "owner_id") },
            memberUserID = str(member, "memberUserID", "userID", "userId", "member_user_id", "memberUserId"),
            memberNickname = str(member, "nickname", "memberNickname", "nickName"),
            memberFaceURL = str(member, "faceURL", "faceUrl", "face_url", "memberFaceURL"),
            roleLevel = intVal(member, "roleLevel", "role_level", "role") ?: 0,
            applicantUserID = str(obj, "applicantUserID", "applicantId", "applicant_user_id", "userID", "userId")
                .ifBlank { str(member, "memberUserID", "userID", "userId") },
            reqMsg = str(obj, "reqMsg", "reqMessage", "req_msg", "message"),
            handleResult = intVal(obj, "handleResult", "handle_result") ?: 0,
            handleMsg = str(obj, "handleMsg", "handle_msg"),
        )
    }

    fun parseUserEvent(obj: JSONObject?): AimUserEvent {
        val user = objByKey(obj, "userInfo", "user_info", "user") ?: obj
        val userID = str(user, "userID", "userId", "user_id").ifBlank { extractUserID(obj) }
        val status = str(obj, "status", "state")
        val command = objByKey(obj, "commandInfo", "command")
        return AimUserEvent(
            userID = userID,
            nickname = str(user, "nickname", "nickName"),
            faceURL = str(user, "faceURL", "faceUrl", "face_url", "avatar"),
            status = intVal(obj, "status", "state") ?: when (status.lowercase()) {
                "online" -> 1
                "offline" -> 0
                else -> 0
            },
            platformIDs = intList(obj, "platformIDs", "platformIds", "platform_ids", "platforms"),
            commandID = str(obj, "commandID", "commandId", "uuid").ifBlank { str(command, "uuid", "commandID") },
            commandName = str(obj, "commandName", "name").ifBlank { str(command, "name", "commandName") },
            commandDetail = str(obj, "commandDetail", "detail", "value").ifBlank { str(command, "detail", "value") },
        )
    }

    private fun parseParticipant(obj: JSONObject?): AimRtcParticipant? {
        if (obj == null) return null
        val userID = str(obj, "userID", "userId", "user_id", "identity")
        if (userID.isBlank() && str(obj, "deviceID", "deviceId").isBlank()) return null
        return AimRtcParticipant(
            userID = userID,
            deviceID = str(obj, "deviceID", "deviceId", "device_id"),
            identity = str(obj, "identity"),
            isLocal = boolVal(obj, "isLocal", "local"),
            audio = boolVal(obj, "audio"),
            video = boolVal(obj, "video"),
        )
    }

    private fun parseParticipantList(obj: JSONObject?, vararg names: String): List<AimRtcParticipant> {
        val out = ArrayList<AimRtcParticipant>()
        fun collect(v: Any?, depth: Int) {
            if (v == null || depth > 3) return
            when (v) {
                is JSONArray -> for (i in 0 until v.length()) collect(v.opt(i), depth + 1)
                is JSONObject -> parseParticipant(v)?.let { out.add(it) }
                is String -> if (v.trim().startsWith("[") || v.trim().startsWith("{")) collect(unwrap(v), depth + 1)
            }
        }
        collect(find(obj, *names), 0)
        return out
    }

    fun parseRtcEvent(obj: JSONObject?, fallbackCallID: String = ""): AimRtcEventData {
        val nested = objByKey(obj, "invitation", "call", "snapshot", "callInfo")
        val src = if (nested != null && str(obj, "callID", "CallID").isBlank()) nested else obj
        val participant = parseParticipant(objByKey(src, "participant"))
        val participants = parseParticipantList(src, "participants", "Participants").ifEmpty {
            parseParticipantList(obj, "participants", "Participants")
        }
        val groupID = str(src, "groupID", "groupId", "group_id")
        val groupCall = boolVal(src, "groupCall", "isGroup", "group_call") || groupID.isNotBlank() && str(src, "callerID", "CallerID", "calleeID").isBlank()
        val callType = intVal(src, "callType", "CallType", "type", "Type") ?: 0
        return AimRtcEventData(
            callID = fallbackCallID.ifBlank { str(src, "callID", "CallID", "callId").ifBlank { str(obj, "callID", "CallID", "callId") } },
            groupID = groupID,
            groupCall = groupCall,
            callerID = str(src, "callerID", "CallerID", "callerId", "inviterUserID", "inviterID", "initiatorID").ifBlank { participant?.userID.orEmpty() },
            calleeID = str(src, "calleeID", "CalleeID", "calleeId", "calleeUserID"),
            initiatorID = str(src, "initiatorID", "InitiatorID", "initiatorId", "inviterUserID"),
            callType = callType,
            video = boolVal(src, "video", "Video", "isVideo") || callType == 2,
            state = intVal(src, "state", "State", "businessState") ?: 0,
            stateName = str(src, "stateName", "StateName", "businessStateName"),
            reason = str(src, "reason", "Reason", "errMsg", "message"),
            mediaState = str(src, "mediaState", "MediaState", "media_state"),
            trackSid = str(src, "trackSID", "TrackSID", "trackSid", "track_sid"),
            tokenExpiresAt = longVal(src, "tokenExpiresAt", "TokenExpiresAt", "expiresAt"),
            participant = participant,
            participants = if (participant != null && participants.isEmpty()) listOf(participant) else participants,
        )
    }

    fun connectionError(kind: String, payload: JSONObject?, userId: String): AimSdkError {
        val code = payload?.optInt("errCode", 0) ?: 0
        val rawMsg = payload?.optString("errMsg").orEmpty()
        val lower = rawMsg.lowercase()
        val source = when {
            kind == "token_invalid" || kind == "token_expired" -> AimErrorSource.TOKEN
            lower.contains("token") || lower.contains("unauthorized") -> AimErrorSource.TOKEN
            lower.contains("eof") || lower.contains("closed") || lower.contains("reset") ||
                lower.contains("bye") || lower.contains("kick") || lower.contains("normal closure") -> AimErrorSource.SERVER
            lower.contains("timeout") || lower.contains("network") || lower.contains("dns") ||
                lower.contains("refused") || lower.contains("unreachable") || lower.contains("no route") ||
                lower.contains("socket") || lower.contains("connect") -> AimErrorSource.NETWORK
            else -> AimErrorSource.WEBSOCKET
        }
        val fallback = when (source) {
            AimErrorSource.TOKEN -> "登录态已失效，请重新登录"
            AimErrorSource.NETWORK -> "网络异常，无法连接服务端"
            AimErrorSource.SERVER -> "服务端主动关闭了连接"
            else -> "WebSocket 连接失败"
        }
        return AimSdkError(
            source = source,
            code = code,
            message = friendlyMessage(code, rawMsg).ifBlank { fallback },
            userId = userId,
        )
    }

    fun errorSourceForMessageFailure(code: Int, message: String): AimErrorSource {
        val lower = message.lowercase()
        return when {
            code == 1507 || code == 1506 || lower.contains("token") -> AimErrorSource.TOKEN
            lower.contains("timeout") || lower.contains("network") || lower.contains("connect") -> AimErrorSource.NETWORK
            else -> AimErrorSource.MESSAGE
        }
    }

    fun friendlyMessage(code: Int, message: String): String = when (code) {
        1506 -> "账号已在其他设备重新登录"
        1507 -> "登录态已失效，请重新登录"
        10003 -> "连接服务端超时，请检查网络与服务地址"
        1004 -> "目标用户或会话不存在，请确认对方账号已注册"
        1405 -> "对方尚未添加你为好友，请先发送好友申请并通过后再发送消息"
        1406 -> "消息被拒收（陌生人消息策略或黑名单）"
        1810 -> "群通话人数已达上限"
        4003 -> "尚未登录"
        4002 -> "SDK 尚未初始化"
        4005 -> "当前 SDK 未实现该接口"
        else -> message
    }
}

