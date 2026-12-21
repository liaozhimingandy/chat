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
    /** 全局默认聊天背景：0 = 跟随主题 */
    val defaultBackground: Int = 0,
    /** 听筒模式：语音消息贴耳播放 */
    val earpieceMode: Boolean = true,
)

@HiltViewModel
class ChatSettingsViewModel @Inject constructor(
    private val conversationRepo: ConversationRepository,
    private val settings: com.aim.core.storage.SettingsStore,
) : ViewModel() {
    private val busy = MutableStateFlow(false)
    private val notice = MutableStateFlow<String?>(null)
    private val error = MutableStateFlow<String?>(null)

    private data class Base(val count: Int, val busy: Boolean, val notice: String?, val error: String?)

    private val base = combine(conversationRepo.state, busy, notice, error) { conv, b, n, e ->
        Base(conv.items.size, b, n, e)
    }

    val state: StateFlow<ChatSettingsUiState> =
        combine(base, settings.defaultChatBackground, settings.earpieceMode) { b, bg, earpiece ->
            ChatSettingsUiState(
                conversationCount = b.count,
                busy = b.busy,
                notice = b.notice,
                error = b.error,
                defaultBackground = bg,
                earpieceMode = earpiece,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ChatSettingsUiState())

    fun setDefaultBackground(index: Int) {
        viewModelScope.launch { runCatching { settings.setDefaultChatBackground(index) } }
    }

    fun setEarpieceMode(enabled: Boolean) {
        viewModelScope.launch { runCatching { settings.setEarpieceMode(enabled) } }
    }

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