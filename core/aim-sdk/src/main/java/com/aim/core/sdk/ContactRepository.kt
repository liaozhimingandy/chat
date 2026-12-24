package com.aim.core.sdk

import com.aim.core.common.NetworkStatus
import com.aim.core.model.AimUser
import com.aim.core.model.Friend
import com.aim.core.model.FriendRequest
import com.aim.core.sdk.event.AimSdkEvent
import im.aim.sdk.AIMBlacklistEntry
import im.aim.sdk.AIMFriend
import im.aim.sdk.AIMFriendRequest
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
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 用户名（user_name）规则的服务端镜像，仅用于「输入看起来像不像用户名」的路由判断，
 * 不作为唯一性或合法性判定依据（那是服务端 + 数据库唯一约束的职责）。
 */
private val USERNAME_REGEX = Regex("^[A-Za-z][A-Za-z0-9_]{2,31}$")

data class ContactsState(
    val loading: Boolean = false,
    val error: String? = null,
    val friends: List<Friend> = emptyList(),
    val requests: List<FriendRequest> = emptyList(),
    val blacklist: List<AimUser> = emptyList(),
    /** 好友列表是否真正拉取过一次：没拉到之前不能把私聊误判成「陌生人消息」 */
    val loaded: Boolean = false,
)

@Singleton
class ContactRepository @Inject constructor(
    private val sdk: AimSdkManager,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val refreshMutex = Mutex()
    private val _state = MutableStateFlow(ContactsState())
    val state: StateFlow<ContactsState> = _state.asStateFlow()

    init {
        scope.launch {
            sdk.connectionState.collect { state ->
                if (state == SdkConnectionState.CLOSED || state == SdkConnectionState.LOGGED_OUT ||
                    state == SdkConnectionState.KICKED || state == SdkConnectionState.TOKEN_EXPIRED
                ) {
                    _state.value = ContactsState()
                }
            }
        }
        scope.launch {
            // 网络从无到有后补拉通讯录；初始在线状态由调用方启动时自行刷新。
            NetworkStatus.online.drop(1).collect { online ->
                if (online && sdk.currentUserID().isNotBlank()) refresh()
            }
        }
        scope.launch {
            sdk.events.collectLatest { event ->
                val refresh = when (event) {
                    is AimSdkEvent.Friendship -> true
                    is AimSdkEvent.User -> event.type == "im.user.self_updated" || event.type == "im.user.status_changed"
                    is AimSdkEvent.Lifecycle -> event.type == "sdk.login"
                    else -> false
                }
                if (refresh) {
                    delay(150)
                    refresh()
                }
            }
        }
    }

    suspend fun refresh() {
        val uid = sdk.currentUserID()
        if (uid.isBlank()) return
        // 无网络时不尝试请求好友/申请/黑名单接口：离线启动只依赖本地会话数据。
        if (!NetworkStatus.online.value) {
            _state.value = _state.value.copy(loading = false)
            return
        }
        // 放到仓库自己的作用域执行：界面销毁触发的取消不会把 fetch 变成错误提示，也不会半途丢状态。
        scope.launch { refreshInternal() }.join()
    }

    private suspend fun refreshInternal() = refreshMutex.withLock {
        val uid = sdk.currentUserID()
        if (uid.isBlank() || !NetworkStatus.online.value) return@withLock
        _state.value = _state.value.copy(loading = _state.value.friends.isEmpty(), error = null)
        try {
            val client = sdk.ensureClient()
            val friends = client.im.friends()
                .map { it.toAppModel() }
                .sortedWith(
                    compareByDescending<Friend> { it.isPinned }
                        .thenComparator { a, b -> com.aim.core.common.PinyinSort.compare(a.displayName, b.displayName) },
                )
            val requests = client.im.friendApplications().map { it.toAppModel() }
            val blacklist = client.im.blacklist().map { it.toAppModel() }
            if (sdk.currentUserID() != uid) return@withLock
            _state.value = ContactsState(loading = false, error = null, friends = friends, requests = requests, blacklist = blacklist, loaded = true)
        } catch (e: CancellationException) {
            if (!currentCoroutineContext().isActive) throw e
            if (sdk.currentUserID() == uid) _state.value = _state.value.copy(loading = false)
        } catch (e: Throwable) {
            if (sdk.currentUserID() != uid) return@withLock
            _state.value = _state.value.copy(
                loading = false,
                error = if (NetworkStatus.online.value) sdk.mapError(e).message else null,
            )
        }
    }

    /**
     * 按用户名（user_name）或用户 ID 预查询对方公开资料（昵称、头像、用户名），
     * 用于添加好友前先给用户看一眼。只读公开字段，不涉及备注/标签等好友私有数据。
     *
     * 判定顺序：符合用户名规则（首字符字母、3~32 位字母数字下划线）的输入先走用户名精确搜索，
     * 未命中再按用户 ID 兜底；其余输入直接按用户 ID 查。
     */
    suspend fun lookupUser(identifier: String): Result<AimUser> = runCatching {
        val uid = sdk.currentUserID()
        val target = identifier.trim()
        if (target.isBlank()) throw com.aim.core.common.AimError(1001, "请输入对方用户名或用户 ID")
        if (target == uid) throw com.aim.core.common.AimError(1001, "不能添加自己为好友")
        val client = sdk.ensureClient()
        val looksLikeUserName = USERNAME_REGEX.matches(target) && !target.contains('-')
        if (looksLikeUserName) {
            val byName = runCatching { client.user.findByUserName(target) }.getOrNull()
            if (byName != null) {
                if (byName.userID == uid) throw com.aim.core.common.AimError(1001, "不能添加自己为好友")
                return@runCatching AimUser(
                    userID = byName.userID,
                    nickname = byName.nickname,
                    faceURL = byName.faceURL,
                    createTime = 0L,
                    userName = byName.userName,
                )
            }
        }
        val info = runCatching { client.user.usersInfo(listOf(target)) }.getOrNull()
            ?.firstOrNull { it.userID == target }
            ?: throw com.aim.core.common.AimError(1002, "没有找到用户名为「$target」的用户")
        AimUser(userID = info.userID, nickname = info.nickname, faceURL = info.faceURL, createTime = 0L, userName = info.userName)
    }

    suspend fun addFriend(toUserID: String, reqMsg: String): Result<Unit> = runCatching {
        val uid = sdk.currentUserID()
        val target = toUserID.trim()
        if (target.isBlank()) throw com.aim.core.common.AimError(1001, "请输入对方用户 ID")
        if (target == uid) throw com.aim.core.common.AimError(1001, "不能添加自己为好友")
        sdk.ensureClient().im.addFriend(target, reqMsg.trim().ifBlank { "你好，我想加你为好友" })
        refresh()
    }

    suspend fun respondRequest(fromUserID: String, accept: Boolean): Result<Unit> = runCatching {
        sdk.ensureClient().im.respondFriendApplication(fromUserID, accept)
        refresh()
    }

    suspend fun deleteFriend(friendUserID: String): Result<Unit> = runCatching {
        sdk.ensureClient().im.deleteFriend(friendUserID)
        refresh()
    }

    suspend fun updateRemark(friendUserID: String, remark: String): Result<Unit> = runCatching {
        sdk.ensureClient().im.updateFriend(friendUserID, remark = remark)
        refresh()
    }

    suspend fun setSpecialFollow(friendUserID: String, pinned: Boolean): Result<Unit> = runCatching {
        sdk.ensureClient().im.updateFriend(friendUserID, isPinned = pinned)
        refresh()
    }

    suspend fun updateTags(friendUserID: String, tags: List<String>, groupName: String, currentEx: String): Result<Unit> = runCatching {
        val exObj = runCatching { JSONObject(currentEx) }.getOrElse { JSONObject() }
        exObj.put("tags", JSONArray(tags.map { it.trim() }.filter { it.isNotBlank() }))
        if (groupName.isNotBlank()) exObj.put("groupName", groupName.trim()) else exObj.remove("groupName")
        sdk.ensureClient().im.updateFriend(friendUserID, ex = exObj.toString())
        refresh()
    }

    suspend fun addBlack(userID: String): Result<Unit> = runCatching {
        sdk.ensureClient().im.addBlack(userID)
        refresh()
    }

    suspend fun removeBlack(userID: String): Result<Unit> = runCatching {
        sdk.ensureClient().im.removeBlack(userID)
        refresh()
    }
}

internal fun AIMFriend.toAppModel(): Friend = Friend(
    friendUserID = friendUserID,
    nickname = nickname,
    faceURL = faceURL,
    remark = remark,
    isPinned = isPinned,
    ex = ex,
    createTime = createTime,
)

internal fun AIMFriendRequest.toAppModel(): FriendRequest = FriendRequest(
    fromUserID = fromUserID,
    toUserID = toUserID,
    nickname = nickname,
    faceURL = faceURL,
    reqMsg = reqMsg,
    handleResult = handleResult,
    createTime = createTime,
)

internal fun AIMBlacklistEntry.toAppModel(): AimUser = AimUser(
    userID = userID,
    nickname = nickname,
    faceURL = faceURL,
    createTime = createTime,
)