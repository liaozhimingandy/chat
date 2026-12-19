package com.aim.core.sdk

import com.aim.core.common.AimError
import com.aim.core.model.CapabilityNotes
import com.aim.core.model.ChatMessage
import com.aim.core.model.ConversationIds
import com.aim.core.model.ConversationItem
import com.aim.core.model.MessageContent
import com.aim.core.model.MessageStatus
import com.aim.core.sdk.event.AimSdkEvent
import im.aim.sdk.AIMConversation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

data class ConversationsState(
    val loading: Boolean = false,
    val refreshing: Boolean = false,
    val error: String? = null,
    val items: List<ConversationItem> = emptyList(),
    val totalUnread: Int = 0,
)

@Singleton
class ConversationRepository @Inject constructor(
    private val sdk: AimSdkManager,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val refreshMutex = Mutex()
    private val _state = MutableStateFlow(ConversationsState())
    val state: StateFlow<ConversationsState> = _state.asStateFlow()

    init {
        scope.launch {
            sdk.connectionState.collect { state ->
                if (state in RESET_STATES) {
                    _state.value = ConversationsState()
                } else if (state == SdkConnectionState.CONNECTED && sdk.currentUserID().isNotBlank()) {
                    refresh()
                }
            }
        }
        scope.launch {
            sdk.events.collectLatest { event ->
                val shouldRefresh = when (event) {
                    is AimSdkEvent.MessageReceived -> true
                    is AimSdkEvent.Conversation ->
                        event.type in setOf(
                            "im.conversation.new", "im.conversation.changed", "im.conversation.unread_changed",
                            "im.conversation.sync_finish",
                        )
                    is AimSdkEvent.MessageSendSuccess, is AimSdkEvent.MessageSendFailed -> true
                    is AimSdkEvent.Lifecycle -> event.type == "sdk.login"
                    is AimSdkEvent.Friendship -> true
                    is AimSdkEvent.Group ->
                        event.type in setOf("im.group.joined_added", "im.group.joined_deleted", "im.group.dismissed", "im.group.info_changed")
                    else -> false
                }
                if (shouldRefresh) {
                    delay(120)
                    refresh()
                }
            }
        }
    }

    suspend fun refresh() = refreshMutex.withLock {
        val uid = sdk.currentUserID()
        if (uid.isBlank()) return@withLock
        val firstLoad = _state.value.items.isEmpty()
        _state.value = _state.value.copy(loading = firstLoad, refreshing = !firstLoad, error = null)
        try {
            val client = sdk.ensureClient()
            val convs = client.im.conversations()

            val peerIDs = convs.mapNotNull { c ->
                if (c.conversationID.startsWith("si_")) ConversationIds.peerOf(c.conversationID, uid).takeIf { it.isNotBlank() } else null
            }.distinct()
            val groupIDs = convs.mapNotNull { c ->
                if (c.conversationID.startsWith("sg_")) c.conversationID.removePrefix("sg_").takeIf { it.isNotBlank() } else null
            }.distinct()

            val users = if (peerIDs.isEmpty()) emptyMap() else
                client.user.usersInfo(peerIDs).associateBy { it.userID }
            val friends = if (peerIDs.isEmpty()) emptyMap() else
                client.im.friends().associateBy { it.friendUserID }
            val groups = if (groupIDs.isEmpty()) emptyMap() else
                client.im.groupsInfo(groupIDs).associateBy { it.groupID }

            val items = convs.map { c ->
                val isGroup = c.conversationID.startsWith("sg_")
                val peerID = if (isGroup) c.conversationID.removePrefix("sg_") else ConversationIds.peerOf(c.conversationID, uid)
                val user = users[peerID]
                val friend = friends[peerID]
                val group = groups[peerID]
                val memberCount = if (isGroup) group?.memberCount ?: 0 else 0
                val title: String = when {
                    // 群名允许为空：未命名群按「群聊（人数）」运行时展示，人数不写进群名
                    isGroup -> group?.groupName?.trim().orEmpty().ifBlank {
                        if (memberCount > 0) "群聊（$memberCount）" else "群聊"
                    }
                    else -> friend?.remark?.ifBlank { user?.nickname ?: friend?.nickname ?: c.showName.ifBlank { peerID } }
                }.orEmpty()
                val faceURL = when {
                    isGroup -> group?.faceURL ?: c.faceURL
                    else -> user?.faceURL ?: friend?.faceURL ?: c.faceURL
                }
                val latest = latestMessage(c)
                ConversationItem(
                    conversationID = c.conversationID,
                    isGroup = isGroup,
                    peerID = peerID,
                    title = title,
                    faceURL = faceURL.orEmpty(),
                    unreadCount = c.unreadCount,
                    isPinned = c.isPinned,
                    muted = c.recvMsgOpt == 1,
                    draft = c.draftText,
                    preview = latest?.let { MessageContent.preview(it) } ?: if (isGroup) "[群聊]" else "[会话]",
                    previewTime = latest?.sendTime ?: c.latestMsgSendTime,
                    failed = latest?.status == MessageStatus.FAILED,
                    memberCount = memberCount,
                )
            }.sortedWith(compareByDescending<ConversationItem> { it.isPinned }.thenByDescending { it.previewTime })

            // Account switch/logout can happen while this request is in flight; never publish the
            // previous account's conversations after the session has moved on.
            if (sdk.currentUserID() != uid) return@withLock
            _state.value = ConversationsState(
                loading = false, refreshing = false, error = null, items = items,
                totalUnread = items.sumOf { it.unreadCount },
            )
        } catch (e: Throwable) {
            if (sdk.currentUserID() != uid) return@withLock
            val err = sdk.mapError(e)
            _state.value = _state.value.copy(loading = false, refreshing = false, error = err.message)
        }
    }

    private companion object {
        val RESET_STATES = setOf(
            SdkConnectionState.CLOSED,
            SdkConnectionState.LOGGED_OUT,
            SdkConnectionState.KICKED,
            SdkConnectionState.TOKEN_EXPIRED,
        )
    }

    private fun latestMessage(c: AIMConversation): ChatMessage? {
        val raw = c.latestMsg
        if (raw.isBlank()) return null
        return runCatching { MessageContent.decodeRawJson(JSONObject(raw)) }.getOrNull()
    }

    suspend fun markRead(conversationID: String) {
        if (sdk.currentUserID().isBlank()) return
        sdk.ensureClient().im.markConversationRead(conversationID)
        refresh()
    }

    suspend fun setPinned(conversationID: String, pinned: Boolean) {
        if (sdk.currentUserID().isBlank()) return
        sdk.ensureClient().im.setConversation(conversationID, isPinned = pinned)
        refresh()
    }

    suspend fun setMuted(conversationID: String, muted: Boolean) {
        if (sdk.currentUserID().isBlank()) return
        sdk.ensureClient().im.setConversation(conversationID, recvMsgOpt = if (muted) 1 else 0)
        refresh()
    }

    suspend fun saveDraft(conversationID: String, text: String) {
        if (sdk.currentUserID().isBlank()) return
        sdk.ensureClient().im.setConversationDraft(conversationID, text)
        updateItem(conversationID) { it.copy(draft = text) }
    }

    suspend fun clearHistory(conversationID: String) {
        if (sdk.currentUserID().isBlank()) return
        sdk.ensureClient().im.clearConversation(conversationID)
        refresh()
    }

    suspend fun deleteConversation(conversationID: String) {
        throw AimError(AimError.CAPABILITY, CapabilityNotes.DELETE_CONVERSATION, "capability_unavailable")
    }

    fun draft(conversationID: String): String =
        state.value.items.firstOrNull { it.conversationID == conversationID }?.draft.orEmpty()

    fun currentUserID(): String = sdk.currentUserID()

    private fun updateItem(conversationID: String, transform: (ConversationItem) -> ConversationItem) {
        val items = _state.value.items.map { if (it.conversationID == conversationID) transform(it) else it }
        _state.value = _state.value.copy(items = items, totalUnread = items.sumOf { it.unreadCount })
    }
}