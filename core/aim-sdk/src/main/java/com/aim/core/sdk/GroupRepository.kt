package com.aim.core.sdk

import com.aim.core.model.GroupInfo
import com.aim.core.model.GroupMember
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

data class GroupsState(
    val loading: Boolean = false,
    val error: String? = null,
    val groups: List<GroupInfo> = emptyList(),
)

data class GroupDetailState(
    val loading: Boolean = false,
    val error: String? = null,
    val group: GroupInfo? = null,
    val members: List<GroupMember> = emptyList(),
)

@Singleton
class GroupRepository @Inject constructor(
    private val api: AimHttpApi,
    private val sdk: AimSdkManager,
) {
    private val _state = MutableStateFlow(GroupsState())
    val state: StateFlow<GroupsState> = _state.asStateFlow()

    private val _detail = MutableStateFlow(GroupDetailState())
    val detail: StateFlow<GroupDetailState> = _detail.asStateFlow()

    suspend fun refresh() {
        val uid = sdk.currentUserID()
        if (uid.isBlank()) return
        _state.value = _state.value.copy(loading = _state.value.groups.isEmpty(), error = null)
        try {
            val groups = api.getJoinedGroups(uid).sortedByDescending { it.createTime }
            _state.value = GroupsState(loading = false, error = null, groups = groups)
        } catch (e: Throwable) {
            _state.value = _state.value.copy(loading = false, error = sdk.mapError(e).message)
        }
    }

    suspend fun loadDetail(groupID: String) {
        _detail.value = _detail.value.copy(loading = true, error = null)
        try {
            val info = api.getGroupsInfo(listOf(groupID)).firstOrNull()
            val members = api.getGroupMembers(groupID).sortedWith(
                compareByDescending<GroupMember> { it.roleLevel }.thenBy { it.displayName.uppercase() },
            )
            _detail.value = GroupDetailState(loading = false, error = null, group = info, members = members)
        } catch (e: Throwable) {
            _detail.value = _detail.value.copy(loading = false, error = sdk.mapError(e).message)
        }
    }

    suspend fun createGroup(groupName: String, memberUserIDs: List<String>): Result<GroupInfo> = runCatching {
        val name = groupName.trim()
        if (name.isBlank()) throw com.aim.core.common.AimError(1001, "群名称不能为空")
        val uid = sdk.currentUserID()
        val created = api.createGroup(uid, name, memberUserIDs.map { it.trim() }.filter { it.isNotBlank() && it != uid }.distinct())
        refresh()
        created
    }

    suspend fun updateGroup(groupID: String, name: String? = null, faceURL: String? = null, introduction: String? = null, notification: String? = null): Result<Unit> = runCatching {
        api.setGroupInfo(groupID, name, faceURL, introduction, notification)
        refresh()
        loadDetail(groupID)
    }

    suspend fun invite(groupID: String, userIDs: List<String>, reason: String = ""): Result<Unit> = runCatching {
        val cleaned = userIDs.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (cleaned.isEmpty()) throw com.aim.core.common.AimError(1001, "请输入要邀请的用户 ID")
        api.inviteGroupMembers(groupID, cleaned, reason.trim())
        loadDetail(groupID)
    }

    suspend fun kick(groupID: String, userID: String): Result<Unit> = runCatching {
        api.kickGroupMember(groupID, userID)
        loadDetail(groupID)
    }

    suspend fun quit(groupID: String): Result<Unit> = runCatching {
        api.quitGroup(groupID, sdk.currentUserID())
        refresh()
    }

    suspend fun dismiss(groupID: String): Result<Unit> = runCatching {
        api.dismissGroup(groupID)
        refresh()
    }

    suspend fun setRole(groupID: String, userID: String, admin: Boolean): Result<Unit> = runCatching {
        api.setGroupMemberRole(groupID, userID, if (admin) 60 else 20)
        loadDetail(groupID)
    }

    suspend fun transferOwner(groupID: String, oldOwnerUserID: String, newOwnerUserID: String): Result<Unit> = runCatching {
        if (oldOwnerUserID == newOwnerUserID) throw com.aim.core.common.AimError(1001, "新群主不能是当前群主")
        api.transferGroupOwner(groupID, oldOwnerUserID, newOwnerUserID)
        refresh()
        loadDetail(groupID)
    }
}