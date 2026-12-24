package com.aim.feature.contacts

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aim.core.model.AimUser
import com.aim.core.model.ConversationIds
import com.aim.core.model.Friend
import com.aim.core.common.AimError
import com.aim.core.sdk.AimSdkManager
import com.aim.core.sdk.ContactRepository
import com.aim.core.sdk.ConversationRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ContactDetailUiState(
    val loading: Boolean = true,
    val user: AimUser? = null,
    val friend: Friend? = null,
    val isBlack: Boolean = false,
    val error: String? = null,
    val notice: String? = null,
    val busy: Boolean = false,
    val muted: Boolean = false,
    val pinned: Boolean = false,
)

@HiltViewModel
class ContactDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val sdk: AimSdkManager,
    private val contactsRepo: ContactRepository,
    private val conversationRepo: ConversationRepository,
) : ViewModel() {
    private val userID: String = savedStateHandle.get<String>("userID").orEmpty()
    private val _state = MutableStateFlow(ContactDetailUiState())
    private val mutedFlow = conversationRepo.state.map { st ->
        st.items.firstOrNull { it.conversationID == conversationID() }?.muted ?: false
    }
    private val pinnedFlow = conversationRepo.state.map { st ->
        st.items.firstOrNull { it.conversationID == conversationID() }?.isPinned ?: false
    }
    val state: StateFlow<ContactDetailUiState> = combine(_state, mutedFlow, pinnedFlow) { st, muted, pinned ->
        st.copy(muted = muted, pinned = pinned)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ContactDetailUiState())

    init {
        refresh()
        viewModelScope.launch { runCatching { conversationRepo.refresh() } }
    }

    fun refresh() {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true, error = null)
            runCatching {
                val profile = sdk.ensureClient().user.usersInfo(listOf(userID)).firstOrNull { it.userID == userID }
                    ?: throw AimError(1002, "用户 $userID 不存在或已注销")
                val user = AimUser(profile.userID, profile.nickname, profile.faceURL, profile.createTime, profile.userName)
                contactsRepo.refresh()
                val contactState = contactsRepo.state.value
                Pair(user, contactState)
            }.onSuccess { (user, contactState) ->
                _state.value = _state.value.copy(
                    loading = false,
                    user = user,
                    friend = contactState.friends.firstOrNull { it.friendUserID == userID },
                    isBlack = contactState.blacklist.any { it.userID == userID },
                    error = null,
                )
            }.onFailure {
                _state.value = _state.value.copy(loading = false, error = sdk.mapError(it).message)
            }
        }
    }

    fun addFriend(reqMsg: String) {
        viewModelScope.launch {
            _state.value = _state.value.copy(busy = true, notice = null, error = null)
            contactsRepo.addFriend(userID, reqMsg)
                .onSuccess { _state.value = _state.value.copy(busy = false, notice = "好友申请已发送") }
                .onFailure { _state.value = _state.value.copy(busy = false, error = it.message) }
        }
    }

    fun updateRemark(remark: String) {
        viewModelScope.launch {
            _state.value = _state.value.copy(busy = true, notice = null, error = null)
            contactsRepo.updateRemark(userID, remark)
                .onSuccess { _state.value = _state.value.copy(busy = false, notice = "备注已更新"); refresh() }
                .onFailure { _state.value = _state.value.copy(busy = false, error = it.message) }
        }
    }

    fun setSpecialFollow(pinned: Boolean) {
        viewModelScope.launch {
            contactsRepo.setSpecialFollow(userID, pinned)
                .onSuccess { _state.value = _state.value.copy(notice = if (pinned) "已设为特别关注" else "已取消特别关注"); refresh() }
                .onFailure { _state.value = _state.value.copy(error = it.message) }
        }
    }

    fun updateTags(tags: List<String>, groupName: String) {
        val ex = _state.value.friend?.ex.orEmpty()
        viewModelScope.launch {
            contactsRepo.updateTags(userID, tags, groupName, ex)
                .onSuccess { _state.value = _state.value.copy(notice = "好友分组/标签已保存"); refresh() }
                .onFailure { _state.value = _state.value.copy(error = it.message) }
        }
    }

    fun deleteFriend() {
        viewModelScope.launch {
            contactsRepo.deleteFriend(userID)
                .onSuccess { _state.value = _state.value.copy(notice = "已删除好友"); refresh() }
                .onFailure { _state.value = _state.value.copy(error = it.message) }
        }
    }

    fun toggleBlacklist(block: Boolean) {
        viewModelScope.launch {
            val result = if (block) contactsRepo.addBlack(userID) else contactsRepo.removeBlack(userID)
            result.onSuccess { _state.value = _state.value.copy(notice = if (block) "已加入黑名单" else "已移出黑名单"); refresh() }
                .onFailure { _state.value = _state.value.copy(error = it.message) }
        }
    }

    fun setMuted(muted: Boolean) {
        viewModelScope.launch {
            _state.value = _state.value.copy(notice = null, error = null)
            runCatching { conversationRepo.setMuted(conversationID(), muted) }
                .onSuccess { _state.value = _state.value.copy(notice = if (muted) "已开启消息免打扰" else "已关闭消息免打扰") }
                .onFailure { _state.value = _state.value.copy(error = "设置免打扰失败：${sdk.mapError(it).message}") }
        }
    }

    fun setPinned(pinned: Boolean) {
        viewModelScope.launch {
            _state.value = _state.value.copy(notice = null, error = null)
            runCatching { conversationRepo.setPinned(conversationID(), pinned) }
                .onSuccess { _state.value = _state.value.copy(notice = if (pinned) "已置顶会话" else "已取消置顶") }
                .onFailure { _state.value = _state.value.copy(error = "设置置顶失败：${sdk.mapError(it).message}") }
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            _state.value = _state.value.copy(notice = null, error = null)
            runCatching { conversationRepo.clearHistory(conversationID()) }
                .onSuccess { _state.value = _state.value.copy(notice = "已清空本机聊天记录") }
                .onFailure { _state.value = _state.value.copy(error = "清空失败：${sdk.mapError(it).message}") }
        }
    }

    fun clearMessage() { _state.value = _state.value.copy(notice = null, error = null) }
    fun userID(): String = userID
    fun conversationID(): String = ConversationIds.direct(sdk.currentUserID(), userID)
}