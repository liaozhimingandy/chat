package com.aim.feature.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aim.core.sdk.ConversationRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ChatSettingsUiState(
    val conversationCount: Int = 0,
    val busy: Boolean = false,
    val notice: String? = null,
    val error: String? = null,
)

@HiltViewModel
class ChatSettingsViewModel @Inject constructor(
    private val conversationRepo: ConversationRepository,
) : ViewModel() {
    private val busy = MutableStateFlow(false)
    private val notice = MutableStateFlow<String?>(null)
    private val error = MutableStateFlow<String?>(null)

    val state: StateFlow<ChatSettingsUiState> = combine(conversationRepo.state, busy, notice, error) { s, b, n, e ->
        ChatSettingsUiState(conversationCount = s.items.size, busy = b, notice = n, error = e)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ChatSettingsUiState())

    init {
        viewModelScope.launch { runCatching { conversationRepo.refresh() } }
    }

    fun clearMessage() { notice.value = null; error.value = null }

    fun clearAllLocalHistory() {
        viewModelScope.launch {
            busy.value = true; notice.value = null; error.value = null
            val ids = conversationRepo.state.value.items.map { it.conversationID }
            if (ids.isEmpty()) {
                notice.value = "暂无可清理的本机会话记录"
                busy.value = false
                return@launch
            }
            var failure: String? = null
            ids.forEach { id ->
                runCatching { conversationRepo.clearHistory(id) }.onFailure { failure = it.message }
            }
            busy.value = false
            if (failure != null) error.value = "部分会话清理失败：$failure" else notice.value = "已清空本机聊天记录"
        }
    }
}