package com.aim.feature.contacts

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aim.core.sdk.GroupDetailState
import com.aim.core.model.GroupMember
import com.aim.core.sdk.AimSdkManager
import com.aim.core.sdk.GroupRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class GroupDetailUiState(
    val detail: GroupDetailState = GroupDetailState(),
    val myID: String = "",
    val notice: String? = null,
    val error: String? = null,
    val busy: Boolean = false,
    val finished: Boolean = false,
) {
    val myRole: Int get() = detail.members.firstOrNull { it.userID == myID }?.roleLevel ?: 20
    val isOwner: Boolean get() = myRole >= 100
    val isAdmin: Boolean get() = myRole >= 60
}

@HiltViewModel
class GroupDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repo: GroupRepository,
    private val sdk: AimSdkManager,
) : ViewModel() {
    val groupID: String = savedStateHandle.get<String>("groupID").orEmpty()
    private val notice = MutableStateFlow<String?>(null)
    private val error = MutableStateFlow<String?>(null)
    private val busy = MutableStateFlow(false)
    private val finished = MutableStateFlow(false)
    private val myID = MutableStateFlow(sdk.currentUserID())

    val state: StateFlow<GroupDetailUiState> = combine(repo.detail, notice, error, busy, myID) { d, n, e, b, me ->
        GroupDetailUiState(d, me, n, e, b, false)
    }.combine(finished) { st, f -> st.copy(finished = f) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), GroupDetailUiState(myID = sdk.currentUserID()))

    init { refresh() }

    fun refresh() { viewModelScope.launch { myID.value = sdk.currentUserID(); repo.loadDetail(groupID) } }
    fun clearMessage() { notice.value = null; error.value = null }

    private fun runOp(successMessage: String?, block: suspend () -> Result<Unit>) {
        viewModelScope.launch {
            busy.value = true; notice.value = null; error.value = null
            block().onSuccess { notice.value = successMessage }
                .onFailure { error.value = it.message }
            busy.value = false
        }
    }

    fun updateGroup(name: String, faceURL: String, introduction: String, notification: String) = runOp("群资料已更新") {
        repo.updateGroup(groupID, name.trim().ifBlank { null }, faceURL.trim().ifBlank { null }, introduction, notification)
    }
    fun invite(userIDsCSV: String, reason: String) = runOp("成员已邀请") {
        repo.invite(groupID, userIDsCSV.split(",", "，", " ", "\n"), reason)
    }
    fun kick(userID: String) = runOp("已移除成员") { repo.kick(groupID, userID) }
    fun setRole(userID: String, admin: Boolean) = runOp(if (admin) "已设为管理员" else "已取消管理员") { repo.setRole(groupID, userID, admin) }
    fun transferOwner(newOwnerID: String) {
        viewModelScope.launch {
            busy.value = true; notice.value = null; error.value = null
            repo.transferOwner(groupID, sdk.currentUserID(), newOwnerID)
                .onSuccess {
                    myID.value = sdk.currentUserID()
                    notice.value = "群主已转让，新群主：$newOwnerID"
                }
                .onFailure { error.value = it.message }
            busy.value = false
        }
    }
    fun quit() {
        viewModelScope.launch {
            busy.value = true
            repo.quit(groupID).onSuccess { finished.value = true; notice.value = "已退出群聊" }.onFailure { error.value = it.message }
            busy.value = false
        }
    }
    fun dismiss() {
        viewModelScope.launch {
            busy.value = true
            repo.dismiss(groupID).onSuccess { finished.value = true; notice.value = "群聊已解散" }.onFailure { error.value = it.message }
            busy.value = false
        }
    }

    fun canKick(member: GroupMember): Boolean = (state.value.isOwner && member.userID != state.value.myID) ||
        (state.value.isAdmin && !state.value.isOwner && member.roleLevel < 60)
}