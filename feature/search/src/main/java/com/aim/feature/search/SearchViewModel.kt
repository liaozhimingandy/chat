package com.aim.feature.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aim.core.model.CapabilityNotes
import com.aim.core.model.ConversationItem
import com.aim.core.model.Friend
import com.aim.core.model.GroupInfo
import com.aim.core.sdk.ContactRepository
import com.aim.core.sdk.ConversationRepository
import com.aim.core.sdk.GroupRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SearchUiState(
    val query: String = "",
    val friends: List<Friend> = emptyList(),
    val groups: List<GroupInfo> = emptyList(),
    val conversations: List<ConversationItem> = emptyList(),
    val refreshing: Boolean = false,
    val limitation: String = CapabilityNotes.SEARCH_LOCAL,
) {
    val hasQuery: Boolean get() = query.isNotBlank()
    val total: Int get() = friends.size + groups.size + conversations.size
}

@HiltViewModel
class SearchViewModel @Inject constructor(
    private val contactsRepo: ContactRepository,
    private val groupRepo: GroupRepository,
    private val conversationRepo: ConversationRepository,
) : ViewModel() {
    private val query = MutableStateFlow("")

    val state: StateFlow<SearchUiState> = combine(
        query, contactsRepo.state, groupRepo.state, conversationRepo.state,
    ) { q, c, g, conv ->
        val needle = q.trim()
        if (needle.isBlank()) SearchUiState(query = q)
        else SearchUiState(
            query = q,
            friends = c.friends.filter { it.displayName.contains(needle, true) || it.nickname.contains(needle, true) || it.friendUserID.contains(needle, true) || it.tags.any { t -> t.contains(needle, true) } },
            groups = g.groups.filter { it.displayName.contains(needle, true) || it.groupID.contains(needle, true) || it.introduction.contains(needle, true) },
            conversations = conv.items.filter { it.title.contains(needle, true) || it.preview.contains(needle, true) || it.peerID.contains(needle, true) },
            refreshing = c.loading || g.loading || conv.refreshing,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SearchUiState())

    fun setQuery(q: String) { query.value = q }
    fun refresh() {
        viewModelScope.launch {
            contactsRepo.refresh()
            groupRepo.refresh()
            conversationRepo.refresh()
        }
    }
}