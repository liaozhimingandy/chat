package com.aim.feature.conversations

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aim.core.model.ConversationIds
import com.aim.core.model.ConversationItem
import com.aim.core.model.Friend
import com.aim.core.sdk.AimSdkManager
import com.aim.core.sdk.ContactRepository
import com.aim.core.sdk.ConversationRepository
import com.aim.core.sdk.GroupRepository
import com.aim.core.sdk.SdkConnectionState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ConversationsUiState(
    val loading: Boolean = false,
    val refreshing: Boolean = false,
    val error: String? = null,
    val items: List<ConversationItem> = emptyList(),
    val friends: List<Friend> = emptyList(),
    val totalUnread: Int = 0,
    val connection: SdkConnectionState = SdkConnectionState.CLOSED,
    val searchQuery: String = "",
    val message: String? = null,
)

@HiltViewModel
class ConversationsViewModel @Inject constructor(
    private val repo: ConversationRepository,
    private val groupRepo: GroupRepository,
    private val contactsRepo: ContactRepository,
    private val sdk: AimSdkManager,
) : ViewModel() {
    private val query = MutableStateFlow("")
    private val message = MutableStateFlow<String?>(null)

    val state: StateFlow<ConversationsUiState> = combine(
        repo.state, contactsRepo.state, sdk.connectionState, query, message,
    ) { s, contacts, conn, q, msg ->
        val filtered = if (q.isBlank()) s.items else s.items.filter {
            it.title.contains(q, ignoreCase = true) || it.preview.contains(q, ignoreCase = true)
        }
        ConversationsUiState(s.loading, s.refreshing, s.error, filtered, contacts.friends, s.totalUnread, conn, q, msg)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ConversationsUiState())

    init {
        viewModelScope.launch { repo.refresh() }
        viewModelScope.launch { contactsRepo.refresh() }
    }

    fun setQuery(q: String) { query.value = q }
    fun clearMessage() { message.value = null }
    fun refresh() { viewModelScope.launch { repo.refresh() } }
    fun refreshFriends() { viewModelScope.launch { contactsRepo.refresh() } }
    fun markRead(id: String) { viewModelScope.launch { runCatching { repo.markRead(id) }.onFailure { message.value = it.message } } }
    fun setPinned(id: String, pinned: Boolean) { viewModelScope.launch { runCatching { repo.setPinned(id, pinned) }.onFailure { message.value = it.message } } }
    fun setMuted(id: String, muted: Boolean) { viewModelScope.launch { runCatching { repo.setMuted(id, muted) }.onFailure { message.value = it.message } } }
    fun clearHistory(id: String) { viewModelScope.launch { runCatching { repo.clearHistory(id) }.onFailure { message.value = it.message } } }

    fun directConversationID(peerID: String): String = ConversationIds.direct(repo.currentUserID(), peerID.trim())

    fun createGroup(groupName: String, memberIDs: List<String>, onCreated: (String) -> Unit = {}) {
        viewModelScope.launch {
            // 建群不要求输入群名：默认名称固定为「群聊」，人数只在界面运行时动态展示，不写进名称
            val name = groupName.trim().ifBlank { "群聊" }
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