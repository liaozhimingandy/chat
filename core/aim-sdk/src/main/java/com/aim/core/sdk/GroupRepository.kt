package com.aim.core.sdk

import com.aim.core.common.NetworkStatus
import com.aim.core.model.GroupInfo
import com.aim.core.model.GroupMember
import com.aim.core.sdk.event.AimSdkEvent
import im.aim.sdk.AIMGroupInfo
import im.aim.sdk.AIMGroupMember
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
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
    private val sdk: AimSdkManager,
    private val dissolvedRegistry: GroupDissolvedRegistry,
) {
    private val _state = MutableStateFlow(GroupsState())
    val state: StateFlow<GroupsState> = _state.asStateFlow()

    private val _detail = MutableStateFlow(GroupDetailState())
    val detail: StateFlow<GroupDetailState> = _detail.asStateFlow()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    init {
        scope.launch {
            sdk.connectionState.collect { state ->
                if (state == SdkConnectionState.CLOSED || state == SdkConnectionState.LOGGED_OUT ||
                    state == SdkConnectionState.KICKED || state == SdkConnectionState.TOKEN_EXPIRED
                ) {
                    _state.value = GroupsState()
                    _detail.value = GroupDetailState()
                }
            }
        }
        scope.launch {
            sdk.events.collectLatest { event ->
                if (event is AimSdkEvent.Group) {
                    val gid = event.groupID.ifBlank { event.data.groupID }
                    when (event.type) {
                        // 群解散、被管理员移出：会话保留只读
                        "im.group.dismissed" -> dissolvedRegistry.markDissolved(sdk.currentUserID(), gid, event.data.groupName)
                        "im.group.joined_deleted" -> dissolvedRegistry.markKicked(sdk.currentUserID(), gid, event.data.groupName)
                    }
                }
                val refresh = when (event) {
                    is AimSdkEvent.Group -> event.type in setOf(
                        "im.group.joined_added", "im.group.joined_deleted", "im.group.dismissed",
                        "im.group.info_changed", "im.group.member_added", "im.group.member_deleted",
                        "im.group.member_info_changed", "im.group.application_accepted",
                    )
                    is AimSdkEvent.Lifecycle -> event.type == "sdk.login"
                    else -> false
                }
                if (refresh) {
                    delay(150)
                    refresh()
                    val detailID = _detail.value.group?.groupID
                    if (!detailID.isNullOrBlank()) loadDetail(detailID)
                }
            }
        }
    }

    suspend fun refresh() {
        val uid = sdk.currentUserID()
        if (uid.isBlank()) return
        if (!NetworkStatus.online.value) {
            _state.value = _state.value.copy(loading = false)
            return
        }
        _state.value = _state.value.copy(loading = _state.value.groups.isEmpty(), error = null)
        try {
            val groups = sdk.ensureClient().im.groups()
                .map { it.toAppModel() }
                .sortedByDescending { it.createTime }
            if (sdk.currentUserID() != uid) return
            _state.value = GroupsState(loading = false, error = null, groups = groups)
        } catch (e: CancellationException) {
            if (!currentCoroutineContext().isActive) throw e
            if (sdk.currentUserID() == uid) _state.value = _state.value.copy(loading = false)
        } catch (e: Throwable) {
            if (sdk.currentUserID() != uid) return
            _state.value = _state.value.copy(
                loading = false,
                error = if (NetworkStatus.online.value) sdk.mapError(e).message else null,
            )
        }
    }

    suspend fun loadDetail(groupID: String) {
        val uid = sdk.currentUserID()
        if (uid.isBlank()) return
        if (!NetworkStatus.online.value) {
            _detail.value = _detail.value.copy(loading = false, error = null)
            return
        }
        _detail.value = _detail.value.copy(loading = true, error = null)
        try {
            val client = sdk.ensureClient()
            val info = client.im.groupsInfo(listOf(groupID)).firstOrNull()?.toAppModel()
            val members = client.im.groupMembers(groupID)
                .map { it.toAppModel() }
                .sortedWith(compareByDescending<GroupMember> { it.roleLevel }.thenBy { it.displayName.uppercase() })
            if (sdk.currentUserID() != uid) return
            _detail.value = GroupDetailState(loading = false, error = null, group = info, members = members)
        } catch (e: CancellationException) {
            if (!currentCoroutineContext().isActive) throw e
            if (sdk.currentUserID() == uid) _detail.value = _detail.value.copy(loading = false)
        } catch (e: Throwable) {
            if (sdk.currentUserID() != uid) return
            _detail.value = _detail.value.copy(
                loading = false,
                error = if (NetworkStatus.online.value) sdk.mapError(e).message else null,
            )
        }
    }

    suspend fun createGroup(groupName: String, memberUserIDs: List<String>): Result<GroupInfo> = runCatching {
        // 建群允许空群名：服务端不校验群名，未命名群由界面运行时显示「群聊（人数）」，不写进群名。
        // 但当前 Go SDK 的 im.createGroup 绑定仍要求 groupName 非空（"im.createGroup requires groupName"），
        // 所以空名时传一个空格占位：服务端存的是空白，所有界面按 isBlank 处理成「未设置 / 群聊（人数）」。
        val name = groupName.trim().ifBlank { " " }
        val uid = sdk.currentUserID()
        val members = memberUserIDs.map { it.trim() }.filter { it.isNotBlank() && it != uid }.distinct()
        val created = sdk.ensureClient().im.createGroup(name, members)
        if (created.groupID.isBlank()) throw com.aim.core.common.AimError(0, "SDK 未返回创建后的群信息")
        refresh()
        created.toAppModel()
    }

    suspend fun updateGroup(groupID: String, name: String? = null, faceURL: String? = null, introduction: String? = null, notification: String? = null): Result<Unit> = runCatching {
        // 清空群名同样受阻于 SDK/服务端的「群名不能为空」，用空格占位，界面按空白显示「未设置」
        val normalizedName = name?.let { it.trim().ifBlank { " " } }
        sdk.ensureClient().im.updateGroup(groupID, normalizedName, faceURL, introduction, notification)
        refresh()
        loadDetail(groupID)
    }

    suspend fun invite(groupID: String, userIDs: List<String>, reason: String = ""): Result<Unit> = runCatching {
        val cleaned = userIDs.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (cleaned.isEmpty()) throw com.aim.core.common.AimError(1001, "请输入要邀请的用户 ID")
        sdk.ensureClient().im.inviteGroupMembers(groupID, cleaned, reason.trim())
        loadDetail(groupID)
    }

    suspend fun kick(groupID: String, userID: String): Result<Unit> = runCatching {
        sdk.ensureClient().im.kickGroupMember(groupID, userID)
        loadDetail(groupID)
    }

    suspend fun quit(groupID: String): Result<Unit> = runCatching {
        // 自己退群与「解散/被移出」不同：会话和聊天记录一并删除，不留只读入口
        val uid = sdk.currentUserID()
        dissolvedRegistry.markSelfQuit(groupID)
        val client = sdk.ensureClient()
        client.im.quitGroup(groupID)
        runCatching { client.im.clearConversation("sg_$groupID") }
        dissolvedRegistry.forget(uid, groupID)
        refresh()
    }

    suspend fun dismiss(groupID: String): Result<Unit> = runCatching {
        val knownName = _detail.value.group?.takeIf { it.groupID == groupID }?.groupName
            ?: _state.value.groups.firstOrNull { it.groupID == groupID }?.groupName
        val uid = sdk.currentUserID()
        sdk.ensureClient().im.dismissGroup(groupID)
        // 解散后会话要保留（只读可查历史），先记进注册表，避免 SDK 删会话后入口一起消失
        dissolvedRegistry.markDissolved(uid, groupID, knownName)
        refresh()
    }

    suspend fun setRole(groupID: String, userID: String, admin: Boolean): Result<Unit> = runCatching {
        sdk.ensureClient().im.setGroupMemberRole(groupID, userID, if (admin) 60 else 20)
        loadDetail(groupID)
    }

    /**
     * 设置「我在本群的昵称」（微信群昵称语义：群内所有人都能看到，不影响我的全局昵称）。
     *
     * SDK 目前没有专门的群昵称方法，走遗留方法的通用入口 im.invoke("SetGroupMemberInfo")：
     * 参数是 proto SetGroupMemberInfo 的 JSON，nickname 为 StringValue({value})。
     * 服务端只允许本人改自己的昵称，普通成员也能改。
     */
    suspend fun setMyNickname(groupID: String, nickname: String): Result<Unit> = runCatching {
        val me = sdk.currentUserID()
        if (me.isBlank()) throw com.aim.core.common.AimError(com.aim.core.common.AimError.AUTH, "未登录")
        val member = org.json.JSONObject()
            .put("groupID", groupID)
            .put("userID", me)
            .put("nickname", org.json.JSONObject().put("value", nickname.trim()))
        val args = org.json.JSONArray().put(member.toString())
        sdk.ensureClient().im.invoke("SetGroupMemberInfo", args.toString())
        loadDetail(groupID)
    }

    suspend fun transferOwner(groupID: String, oldOwnerUserID: String, newOwnerUserID: String): Result<Unit> = runCatching {
        if (oldOwnerUserID == newOwnerUserID) throw com.aim.core.common.AimError(1001, "新群主不能是当前群主")
        sdk.ensureClient().im.transferGroupOwner(groupID, newOwnerUserID)
        refresh()
        loadDetail(groupID)
    }
}

private fun AIMGroupInfo.toAppModel(): GroupInfo = GroupInfo(
    groupID = groupID,
    groupName = groupName,
    faceURL = faceURL,
    ownerUserID = ownerUserID,
    memberCount = memberCount,
    introduction = introduction,
    notification = notification,
    createTime = createTime,
    groupType = groupType,
    status = status,
)

private fun AIMGroupMember.toAppModel(): GroupMember = GroupMember(
    groupID = groupID,
    userID = userID,
    nickname = nickname,
    faceURL = faceURL,
    roleLevel = roleLevel,
    joinTime = joinTime,
    muteEndTime = muteEndTime,
)