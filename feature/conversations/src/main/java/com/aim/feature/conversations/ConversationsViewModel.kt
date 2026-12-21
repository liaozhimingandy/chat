package com.aim.feature.conversations

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aim.core.model.ConversationIds
import com.aim.core.model.ConversationItem
import com.aim.core.model.Friend
import com.aim.core.sdk.AimSdkManager
import com.aim.core.sdk.ContactRepository
import com.aim.core.sdk.ConversationRepository
import com.aim.core.sdk.GroupAvatarRepository
import com.aim.core.sdk.GroupRepository
import com.aim.core.sdk.SdkConnectionState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ConversationsUiState(
    val loading: Boolean = false,
    val refreshing: Boolean = false,
    val error: String? = null,
    /** 会话列表：置顶优先，其余按最后消息时间倒序（系统通知/陌生人也在这里，不单独置顶） */
    val items: List<ConversationItem> = emptyList(),
    val friends: List<Friend> = emptyList(),
    val totalUnread: Int = 0,
    val connection: SdkConnectionState = SdkConnectionState.CLOSED,
    val searchQuery: String = "",
    val message: String? = null,
    /** groupID -> 成员前 4 人的 (昵称, 头像)，用于拼群头像 */
    val groupAvatars: Map<String, List<Pair<String, String>>> = emptyMap(),
)

@HiltViewModel
class ConversationsViewModel @Inject constructor(
    private val repo: ConversationRepository,
    private val groupRepo: GroupRepository,
    private val contactsRepo: ContactRepository,
    private val groupAvatarRepo: GroupAvatarRepository,
    private val sdk: AimSdkManager,
) : ViewModel() {
    private val query = MutableStateFlow("")
    private val message = MutableStateFlow<String?>(null)

    val state: StateFlow<ConversationsUiState> = combine(
        repo.state, contactsRepo.state, sdk.connectionState, query, message,
    ) { s, contacts, conn, q, msg ->
        // 会话列表统一排序：置顶优先，其余按最后消息时间倒序；系统通知/陌生人不另开置顶入口
        val sorted = s.items.sortedWith(
            compareByDescending<ConversationItem> { it.isPinned }.thenByDescending { it.previewTime },
        )
        val filtered = if (q.isBlank()) sorted else sorted.filter {
            it.title.contains(q, ignoreCase = true) || it.preview.contains(q, ignoreCase = true)
        }
        ConversationsUiState(
            loading = s.loading,
            refreshing = s.refreshing,
            error = s.error,
            items = filtered,
            friends = contacts.friends,
            totalUnread = s.totalUnread,
            connection = conn,
            searchQuery = q,
            message = msg,
        )
    }.combine(groupAvatarRepo.avatars) { st, avatars -> st.copy(groupAvatars = avatars) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ConversationsUiState())

    init {
        viewModelScope.launch { repo.refresh() }
        viewModelScope.launch { contactsRepo.refresh() }
        // 会话里的群补齐头像（前 4 名成员），成员变动事件会让缓存失效后重新拉
        viewModelScope.launch {
            repo.state
                .map { st -> st.items.filter { it.isGroup }.map { it.peerID }.distinct().sorted() }
                .distinctUntilChanged()
                .collect { ids -> groupAvatarRepo.ensure(ids) }
        }
    }

    fun setQuery(q: String) { query.value = q }
    fun clearMessage() { message.value = null }
    fun refresh() { viewModelScope.launch { repo.refresh() } }
    /** 用户下拉/点击触发的主动刷新：空列表时也走刷新指示器，不切换成整页 loading */
    fun manualRefresh() { viewModelScope.launch { repo.refresh(manual = true) } }
    fun refreshFriends() { viewModelScope.launch { contactsRepo.refresh() } }
    fun markRead(id: String) { viewModelScope.launch { runCatching { repo.markRead(id) }.onFailure { message.value = it.message } } }
    fun setPinned(id: String, pinned: Boolean) { viewModelScope.launch { runCatching { repo.setPinned(id, pinned) }.onFailure { message.value = it.message } } }
    fun setMuted(id: String, muted: Boolean) { viewModelScope.launch { runCatching { repo.setMuted(id, muted) }.onFailure { message.value = it.message } } }
    /** 微信式定时免打扰：0 = 永久，其余为到期时间戳 */
    fun muteFor(id: String, untilMillis: Long) {
        viewModelScope.launch { runCatching { repo.muteConversationFor(id, untilMillis) }.onFailure { message.value = it.message } }
    }
    fun unmute(id: String) {
        viewModelScope.launch { runCatching { repo.unmuteConversation(id) }.onFailure { message.value = it.message } }
    }
    fun clearHistory(id: String) { viewModelScope.launch { runCatching { repo.clearHistory(id) }.onFailure { message.value = it.message } } }
    fun markUnread(id: String) { viewModelScope.launch { runCatching { repo.markUnread(id) }.onFailure { message.value = it.message } } }
    fun deleteChat(id: String) { viewModelScope.launch { runCatching { repo.deleteChat(id) }.onFailure { message.value = it.message } } }
    /** 「不显示」：仅从列表移除会话，本机聊天记录保留；对方发来新消息时会话和历史都会回来 */
    fun hideChat(id: String) { viewModelScope.launch { runCatching { repo.hideConversation(id) }.onFailure { message.value = it.message } } }

    fun directConversationID(peerID: String): String = ConversationIds.direct(repo.currentUserID(), peerID.trim())

    fun createGroup(groupName: String, memberIDs: List<String>, onCreated: (String) -> Unit = {}) {
        viewModelScope.launch {
            // 建群不要求输入群名：直接透传（通常为空），人数由界面运行时动态展示，不写进名称
            val name = groupName.trim()
            groupRepo.createGroup(name, memberIDs)
                .onSuccess { group ->
                    val convID = ConversationIds.group(group.groupID)
                    runCatching { repo.refresh() }
                    onCreated(convID)
                }
                .onFailure { message.value = sdk.mapError(it).message }
        }
    }
}