package com.aim.feature.contacts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aim.core.model.AimUser
import com.aim.core.model.Friend
import com.aim.core.model.FriendRequest
import com.aim.core.model.GroupInfo
import com.aim.core.sdk.AuthRepository
import com.aim.core.sdk.ContactRepository
import com.aim.core.sdk.ContactsState
import com.aim.core.sdk.GroupAvatarRepository
import com.aim.core.sdk.GroupRepository
import com.aim.core.sdk.GroupsState
import com.aim.core.sdk.SessionState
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

enum class ContactsTab(val label: String) { FRIENDS("好友"), GROUPS("群组"), REQUESTS("申请"), BLACKLIST("黑名单") }

data class ContactsUiState(
    val contacts: ContactsState = ContactsState(),
    val groups: GroupsState = GroupsState(),
    val self: AimUser? = null,
    val tab: ContactsTab = ContactsTab.FRIENDS,
    val query: String = "",
    val message: String? = null,
    val error: String? = null,
    val busy: Boolean = false,
    /** 添加朋友时先查到的对方公开资料，非空时界面进入「确认发送申请」步骤 */
    val lookupTarget: AimUser? = null,
    val lookupBusy: Boolean = false,
    val lookupError: String? = null,
    /** groupID -> 成员前 4 人的 (昵称, 头像)，用于拼群头像 */
    val groupAvatars: Map<String, List<Pair<String, String>>> = emptyMap(),
)

@HiltViewModel
class ContactsViewModel @Inject constructor(
    private val contactsRepo: ContactRepository,
    private val groupRepo: GroupRepository,
    private val groupAvatarRepo: GroupAvatarRepository,
    private val auth: AuthRepository,
) : ViewModel() {
    private val tab = MutableStateFlow(ContactsTab.FRIENDS)
    private val query = MutableStateFlow("")
    private val message = MutableStateFlow<String?>(null)
    private val error = MutableStateFlow<String?>(null)
    private val busy = MutableStateFlow(false)
    private val lookupTarget = MutableStateFlow<AimUser?>(null)
    private val lookupBusy = MutableStateFlow(false)
    private val lookupError = MutableStateFlow<String?>(null)

    val state: StateFlow<ContactsUiState> = combine(contactsRepo.state, groupRepo.state, tab, query) { c, g, t, q ->
        Triple(c to g, t, q)
    }.combine(message) { triple, msg -> triple to msg }
        .combine(error) { pair, err -> pair to err }
        .combine(busy) { pair, b ->
            val triplePair = pair.first
            val err = pair.second
            val msg = triplePair.second
            val triple = triplePair.first
            val c = triple.first.first
            val g = triple.first.second
            val t = triple.second
            val q = triple.third
            val filteredFriends = if (q.isBlank()) c.friends else c.friends.filter {
                it.displayName.contains(q, true) || it.friendUserID.contains(q, true) || it.nickname.contains(q, true)
            }
            val filteredGroups = if (q.isBlank()) g.groups else g.groups.filter {
                it.displayName.contains(q, true) || it.groupID.contains(q, true)
            }
            val filteredRequests = if (q.isBlank()) c.requests else c.requests.filter { it.nickname.contains(q, true) || it.fromUserID.contains(q, true) }
            ContactsUiState(c.copy(friends = filteredFriends, requests = filteredRequests), g.copy(groups = filteredGroups), null, t, q, msg, err, b)
        }.combine(auth.state) { ui, session ->
            ui.copy(self = (session as? SessionState.SignedIn)?.user)
        }.combine(groupAvatarRepo.avatars) { ui, avatars ->
            ui.copy(groupAvatars = avatars)
        }.combine(lookupTarget) { ui, target ->
            ui.copy(lookupTarget = target)
        }.combine(lookupBusy) { ui, b ->
            ui.copy(lookupBusy = b)
        }.combine(lookupError) { ui, e ->
            ui.copy(lookupError = e)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ContactsUiState())

    init {
        refresh()
        // 通讯录里的群补齐头像（前 4 名成员）
        viewModelScope.launch {
            groupRepo.state
                .map { st -> st.groups.map { it.groupID }.distinct().sorted() }
                .distinctUntilChanged()
                .collect { ids -> groupAvatarRepo.ensure(ids) }
        }
    }

    fun refresh() {
        viewModelScope.launch {
            error.value = null
            contactsRepo.refresh()
            groupRepo.refresh()
        }
    }
    fun setTab(t: ContactsTab) { tab.value = t; message.value = null; error.value = null }
    fun setQuery(q: String) { query.value = q }
    fun clearMessage() { message.value = null; error.value = null }

    /** 第一步：按用户名（user_name）或用户 ID 拉对方公开资料，先展示再让用户决定是否发申请（对齐微信「添加到通讯录」） */
    fun lookupUser(userID: String) {
        viewModelScope.launch {
            lookupBusy.value = true
            lookupError.value = null
            contactsRepo.lookupUser(userID)
                .onSuccess { lookupTarget.value = it }
                .onFailure { lookupTarget.value = null; lookupError.value = it.message }
            lookupBusy.value = false
        }
    }

    /** 退回输入 ID 那一步 */
    fun clearLookup() {
        lookupTarget.value = null
        lookupError.value = null
    }

    /** 只清错误提示：用户重新输入时立刻收起红字 */
    fun clearLookupError() {
        lookupError.value = null
    }

    fun addFriend(userID: String, reqMsg: String) {
        viewModelScope.launch {
            busy.value = true
            contactsRepo.addFriend(userID, reqMsg)
                .onSuccess {
                    message.value = "好友申请已发送"
                    error.value = null
                    lookupTarget.value = null
                }
                .onFailure { error.value = it.message }
            busy.value = false
        }
    }

    fun respond(fromUserID: String, accept: Boolean) {
        viewModelScope.launch {
            contactsRepo.respondRequest(fromUserID, accept)
                .onSuccess { message.value = if (accept) "已同意好友申请" else "已拒绝好友申请" }
                .onFailure { error.value = it.message }
        }
    }

    fun addBlack(userID: String) {
        viewModelScope.launch { contactsRepo.addBlack(userID).onFailure { error.value = it.message } }
    }

    fun removeBlack(userID: String) {
        viewModelScope.launch { contactsRepo.removeBlack(userID).onSuccess { message.value = "已移出黑名单" }.onFailure { error.value = it.message } }
    }

    fun createGroup(name: String, memberIDs: List<String>) {
        viewModelScope.launch {
            busy.value = true
            // 建群不要求输入群名：直接透传（通常为空），人数由界面运行时动态展示，不写进名称
            val finalName = name.trim()
            groupRepo.createGroup(finalName, memberIDs)
                .onSuccess { group ->
                    message.value = if (group.groupName.isBlank()) "已创建群聊" else "已创建群聊：${group.groupName}"
                    tab.value = ContactsTab.GROUPS
                }
                .onFailure { error.value = it.message }
            busy.value = false
        }
    }
}