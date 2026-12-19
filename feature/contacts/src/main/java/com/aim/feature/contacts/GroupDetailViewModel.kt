package com.aim.feature.contacts

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aim.core.model.ConversationIds
import com.aim.core.model.Friend
import com.aim.core.sdk.ContactRepository
import com.aim.core.sdk.ConversationRepository
import com.aim.core.sdk.GroupDetailState
import com.aim.core.model.GroupMember
import com.aim.core.sdk.AimSdkManager
import com.aim.core.sdk.GroupRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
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
    val muted: Boolean = false,
    val pinned: Boolean = false,
    val friends: List<Friend> = emptyList(),
    val remark: String = "",
) {
    val myRole: Int get() = detail.members.firstOrNull { it.userID == myID }?.roleLevel ?: 20
    val isOwner: Boolean get() = myRole >= 100
    val isAdmin: Boolean get() = myRole >= 60

    /** 我在本群的昵称：成员列表里我自己那条的昵称，空表示没设置。 */
    val myNickname: String get() = detail.members.firstOrNull { it.userID == myID }?.nickname.orEmpty()
}

@HiltViewModel
class GroupDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repo: GroupRepository,
    private val contacts: ContactRepository,
    private val conversationRepo: ConversationRepository,
    private val sdk: AimSdkManager,
) : ViewModel() {
    val groupID: String = savedStateHandle.get<String>("groupID").orEmpty()
    private val notice = MutableStateFlow<String?>(null)
    private val error = MutableStateFlow<String?>(null)
    private val busy = MutableStateFlow(false)
    private val finished = MutableStateFlow(false)
    private val myID = MutableStateFlow(sdk.currentUserID())

    private val conversationID: String get() = ConversationIds.group(groupID)
    private val mutedFlow = conversationRepo.state
        .map { st -> st.items.firstOrNull { it.conversationID == conversationID }?.muted ?: false }
    private val pinnedFlow = conversationRepo.state
        .map { st -> st.items.firstOrNull { it.conversationID == conversationID }?.isPinned ?: false }
    private val friendsFlow = contacts.state
        .map { it.friends }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** 群备注：本地存储，任何改动都会通过 version 触发表题刷新。 */
    private val remarkFlow = com.aim.core.common.GroupRemarkStore.version
        .map { com.aim.core.common.GroupRemarkStore.get(groupID) }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            com.aim.core.common.GroupRemarkStore.get(groupID),
        )

    val state: StateFlow<GroupDetailUiState> = combine(repo.detail, notice, error, busy, myID) { d, n, e, b, me ->
        GroupDetailUiState(d, me, n, e, b, false)
    }.combine(finished) { st, f -> st.copy(finished = f) }
        .combine(mutedFlow) { st, muted -> st.copy(muted = muted) }
        .combine(pinnedFlow) { st, pinned -> st.copy(pinned = pinned) }
        .combine(friendsFlow) { st, friends -> st.copy(friends = friends) }
        .combine(remarkFlow) { st, remark -> st.copy(remark = remark) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), GroupDetailUiState(myID = sdk.currentUserID()))

    init {
        refresh()
        viewModelScope.launch { runCatching { conversationRepo.refresh() } }
        viewModelScope.launch { runCatching { contacts.refresh() } }
    }

    fun setMuted(muted: Boolean) {
        viewModelScope.launch {
            notice.value = null
            error.value = null
            runCatching { conversationRepo.setMuted(conversationID, muted) }
                .onSuccess { notice.value = if (muted) "已开启群消息免打扰" else "已关闭群消息免打扰" }
                .onFailure { error.value = "设置免打扰失败：${sdk.mapError(it).message}" }
        }
    }

    fun setPinned(pinned: Boolean) {
        viewModelScope.launch {
            notice.value = null
            error.value = null
            runCatching { conversationRepo.setPinned(conversationID, pinned) }
                .onSuccess { notice.value = if (pinned) "已置顶会话" else "已取消置顶" }
                .onFailure { error.value = "设置置顶失败：${sdk.mapError(it).message}" }
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            notice.value = null
            error.value = null
            runCatching { conversationRepo.clearHistory(conversationID) }
                .onSuccess { notice.value = "已清空本机聊天记录" }
                .onFailure { error.value = "清空失败：${sdk.mapError(it).message}" }
        }
    }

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

    /** 改群名称：产品要求群内所有成员都能改（服务端仅放开名称字段）。 */
    fun renameGroup(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            error.value = "群名称不能为空"
            return
        }
        runOp("群名称已更新") { repo.updateGroup(groupID, name = trimmed) }
    }

    /** 群备注：只存本机，仅自己可见，不改服务端群资料。 */
    fun setRemark(remark: String) {
        val trimmed = remark.trim()
        com.aim.core.common.GroupRemarkStore.set(groupID, trimmed)
        notice.value = if (trimmed.isEmpty()) "已清除群备注" else "备注已保存，仅自己可见"
        viewModelScope.launch {
            runCatching { conversationRepo.refresh() }
            runCatching { contacts.refresh() }
        }
    }

    /** 我在本群的昵称：群内所有人可见，空串表示恢复为不设置。 */
    fun setMyNickname(nickname: String) {
        val trimmed = nickname.trim()
        runOp(if (trimmed.isEmpty()) "已清空我在本群的昵称" else "已更新我在本群的昵称：$trimmed") {
            repo.setMyNickname(groupID, trimmed)
        }
    }
    fun invite(userIDs: List<String>, reason: String) = runOp("成员已邀请") {
        repo.invite(groupID, userIDs, reason)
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