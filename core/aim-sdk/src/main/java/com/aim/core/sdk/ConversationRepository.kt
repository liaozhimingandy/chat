package com.aim.core.sdk

import com.aim.core.common.AimError
import com.aim.core.model.AimUser
import com.aim.core.model.CapabilityNotes
import com.aim.core.model.ChatMessage
import com.aim.core.model.ConversationIds
import com.aim.core.model.ConversationItem
import com.aim.core.model.Friend
import com.aim.core.model.GroupInfo
import com.aim.core.model.MessageContent
import com.aim.core.model.MessageStatus
import com.aim.core.storage.SettingsStore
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
    private val api: AimHttpApi,
    private val settings: SettingsStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val refreshMutex = Mutex()
    private val _state = MutableStateFlow(ConversationsState())
    val state: StateFlow<ConversationsState> = _state.asStateFlow()

    private val readOverride = mutableMapOf<String, Int>()

    init {
        scope.launch {
            sdk.connectionState.collect { state ->
                if (state == SdkConnectionState.CONNECTED && sdk.currentUserID().isNotBlank()) refresh()
            }
        }
        scope.launch {
            var last = 0L
            sdk.signals.collect { signal ->
                if (signal.type in setOf("im.message.new", "im.message.offline", "sdk.login")) {
                    val now = System.currentTimeMillis()
                    if (now - last > 250) {
                        last = now
                        if (signal.type != "sdk.login") {
                            readOverride.keys.toList().forEach { conv ->
                                // A new message invalidates the optimistic "read" marker for its conversation.
                                if (signal.type == "im.message.new" && signal.key == conv) readOverride.remove(conv)
                            }
                        }
                        refresh()
                    }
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
            val drafts = settings.drafts(uid).first()
            val prefs = settings.conversationPrefs(uid).first()

            val peerIDs = convs.mapNotNull { c ->
                if (c.conversationID.startsWith("si_")) ConversationIds.peerOf(c.conversationID, uid).takeIf { it.isNotBlank() } else null
            }.distinct()
            val groupIDs = convs.mapNotNull { c ->
                if (c.conversationID.startsWith("sg_")) c.conversationID.removePrefix("sg_").takeIf { it.isNotBlank() } else null
            }.distinct()

            val users: Map<String, AimUser> = runCatching { api.getUsersInfo(peerIDs).associateBy { it.userID } }.getOrDefault(emptyMap())
            val friends: Map<String, Friend> = runCatching { api.getFriends(uid).associateBy { it.friendUserID } }.getOrDefault(emptyMap())
            val groups: Map<String, GroupInfo> = runCatching { api.getGroupsInfo(groupIDs).associateBy { it.groupID } }.getOrDefault(emptyMap())

            val items = convs.map { c ->
                val isGroup = c.conversationID.startsWith("sg_")
                val peerID = if (isGroup) c.conversationID.removePrefix("sg_") else ConversationIds.peerOf(c.conversationID, uid)
                val user = users[peerID]
                val friend = friends[peerID]
                val group = groups[peerID]
                val title: String = when {
                    isGroup -> group?.groupName?.ifBlank { c.showName } ?: c.showName.ifBlank { peerID }
                    else -> friend?.remark?.ifBlank { user?.nickname ?: friend?.nickname ?: c.showName.ifBlank { peerID } }
                }.orEmpty()
                val faceURL = when {
                    isGroup -> group?.faceURL ?: ""
                    else -> user?.faceURL ?: friend?.faceURL ?: ""
                }
                val latest = latestMessage(c.conversationID)
                val override = readOverride[c.conversationID]
                val pref = prefs[c.conversationID]
                ConversationItem(
                    conversationID = c.conversationID,
                    isGroup = isGroup,
                    peerID = peerID,
                    title = title,
                    faceURL = faceURL,
                    unreadCount = override ?: c.unreadCount,
                    isPinned = pref?.isPinned ?: false,
                    muted = (pref?.recvMsgOpt ?: 0) == 1,
                    draft = drafts[c.conversationID].orEmpty(),
                    preview = latest?.preview ?: if (isGroup) "[群聊]" else "[会话]",
                    previewTime = latest?.sendTime ?: 0L,
                    failed = latest?.status == MessageStatus.FAILED,
                )
            }.sortedWith(compareByDescending<ConversationItem> { it.isPinned }.thenByDescending { it.previewTime })

            _state.value = ConversationsState(
                loading = false, refreshing = false, error = null, items = items,
                totalUnread = items.sumOf { it.unreadCount },
            )
        } catch (e: Throwable) {
            val err = sdk.mapError(e)
            _state.value = _state.value.copy(loading = false, refreshing = false, error = err.message)
        }
    }

    private suspend fun latestMessage(conversationID: String): ChatMessage? = runCatching {
        val raw = sdk.rawCallJson("im.history", JSONObject()
            .put("conversationID", conversationID).put("startClientMsgID", "").put("count", 1))
        val arr = raw.optJSONArray("messageList") ?: return@runCatching null
        (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let(MessageContent::decodeRawJson) }
            .maxByOrNull { it.sendTime }
    }.getOrNull()

    suspend fun markRead(conversationID: String) {
        val uid = sdk.currentUserID()
        if (uid.isBlank()) return
        val old = _state.value
        val target = old.items.firstOrNull { it.conversationID == conversationID } ?: return
        if (target.unreadCount <= 0) return
        readOverride[conversationID] = 0
        updateItem(conversationID) { it.copy(unreadCount = 0) }
        try {
            api.markConversationRead(uid, conversationID)
        } catch (e: Throwable) {
            readOverride.remove(conversationID)
            updateItem(conversationID) { it.copy(unreadCount = target.unreadCount) }
            throw e
        }
    }

    suspend fun setPinned(conversationID: String, pinned: Boolean) {
        val uid = sdk.currentUserID()
        if (uid.isBlank()) return
        api.setConversation(uid, conversationID, isPinned = pinned)
        settings.updateConversationPrefs(uid, conversationID) { it.copy(isPinned = pinned) }
        updateItem(conversationID) { it.copy(isPinned = pinned) }
        resort()
    }

    suspend fun setMuted(conversationID: String, muted: Boolean) {
        val uid = sdk.currentUserID()
        if (uid.isBlank()) return
        val opt = if (muted) 1 else 0
        api.setConversation(uid, conversationID, recvMsgOpt = opt)
        settings.updateConversationPrefs(uid, conversationID) { it.copy(recvMsgOpt = opt) }
        updateItem(conversationID) { it.copy(muted = muted) }
    }

    suspend fun saveDraft(conversationID: String, text: String) {
        val uid = sdk.currentUserID()
        if (uid.isBlank()) return
        settings.saveDraft(uid, conversationID, text)
        updateItem(conversationID) { it.copy(draft = text) }
    }

    suspend fun clearHistory(conversationID: String) {
        val uid = sdk.currentUserID()
        if (uid.isBlank()) return
        api.clearConversation(uid, conversationID)
        readOverride[conversationID] = 0
        updateItem(conversationID) { it.copy(preview = "", unreadCount = 0, failed = false, previewTime = 0) }
    }

    suspend fun deleteConversation(conversationID: String) {
        throw AimError(AimError.CAPABILITY, CapabilityNotes.DELETE_CONVERSATION, "capability_unavailable")
    }

    fun currentUserID(): String = sdk.currentUserID()

    private fun updateItem(conversationID: String, transform: (ConversationItem) -> ConversationItem) {
        val items = _state.value.items.map { if (it.conversationID == conversationID) transform(it) else it }
        _state.value = _state.value.copy(items = items, totalUnread = items.sumOf { it.unreadCount })
    }

    private fun resort() {
        val items = _state.value.items.sortedWith(
            compareByDescending<ConversationItem> { it.isPinned }.thenByDescending { it.previewTime },
        )
        _state.value = _state.value.copy(items = items)
    }
}