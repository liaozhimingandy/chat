package com.aim.feature.contacts

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aim.core.model.AimUser
import com.aim.core.model.Friend
import com.aim.core.sdk.AimHttpApi
import com.aim.core.sdk.AimSdkManager
import com.aim.core.sdk.ContactRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
)

@HiltViewModel
class ContactDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val api: AimHttpApi,
    private val sdk: AimSdkManager,
    private val contactsRepo: ContactRepository,
) : ViewModel() {
    private val userID: String = savedStateHandle.get<String>("userID").orEmpty()
    private val _state = MutableStateFlow(ContactDetailUiState())
    val state: StateFlow<ContactDetailUiState> = _state.asStateFlow()

    init { refresh() }

    fun refresh() {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true, error = null)
            runCatching {
                val users = api.getUsersInfo(listOf(userID))
                contactsRepo.refresh()
                val contactState = contactsRepo.state.value
                Pair(users.firstOrNull() ?: AimUser(userID, userID), contactState)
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

    fun clearMessage() { _state.value = _state.value.copy(notice = null, error = null) }
    fun userID(): String = userID
    fun conversationID(): String = com.aim.core.model.ConversationIds.direct(sdk.currentUserID(), userID)
}