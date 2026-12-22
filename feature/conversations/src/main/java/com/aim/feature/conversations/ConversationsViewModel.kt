package com.aim.feature.conversations

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aim.core.common.AimFormat
import com.aim.core.common.NetworkStatus
import com.aim.core.model.AimDevice
import com.aim.core.model.ConversationIds
import com.aim.core.model.ConversationItem
import com.aim.core.model.Friend
import com.aim.core.sdk.AimSdkManager
import com.aim.core.sdk.AuthRepository
import com.aim.core.sdk.ContactRepository
import com.aim.core.sdk.ConversationRepository
import com.aim.core.sdk.GroupAvatarRepository
import com.aim.core.sdk.GroupRepository
import com.aim.core.sdk.SdkConnectionState
import com.aim.core.storage.SettingsStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ConversationsUiState(
    val loading: Boolean = false,
    val refreshing: Boolean = false,
    val error: String? = null,
    /** 会话列表：置顶优先，其余按最后消息时间倒序（系统通知/陌生人也在这里，不单独置顶） */
    val items: List<ConversationItem> = emptyList(),
    val friends: List<Friend> = emptyList(),
    val totalUnread: Int = 0,
    val connection: SdkConnectionState = SdkConnectionState.CLOSED,
    val searchQuery: String = "",
    val message: String? = null,
    /** groupID -> 成员前 4 人的 (昵称, 头像)，用于拼群头像 */
    val groupAvatars: Map<String, List<Pair<String, String>>> = emptyMap(),
    /** 当前账号登录过的设备（服务端权威数据，含 Web/桌面端与已退出记录） */
    val devices: List<AimDevice> = emptyList(),
    /** 当前仍在线的 Web/桌面端设备：消息页顶部横幅，可一键退出该端 */
    val activeWebDevice: AimDevice? = null,
    /** 正在退出的设备 ID，用于横幅按钮禁用 */
    val revokingDeviceID: String = "",
)

@HiltViewModel
class ConversationsViewModel @Inject constructor(
    private val repo: ConversationRepository,
    private val groupRepo: GroupRepository,
    private val contactsRepo: ContactRepository,
    private val groupAvatarRepo: GroupAvatarRepository,
    private val auth: AuthRepository,
    private val sdk: AimSdkManager,
    private val settings: SettingsStore,
) : ViewModel() {
    private val query = MutableStateFlow("")
    private val message = MutableStateFlow<String?>(null)
    private val devices = MutableStateFlow<List<AimDevice>>(emptyList())
    private val revokingDeviceID = MutableStateFlow("")
    /** 当前账号上次手动清除系统通知的时间；晚于它的新设备登录会重新出现提醒。 */
    private val systemNoticeDismissedAt = MutableStateFlow(0L)
    private var dismissedLoadedForUser = ""
    private var deviceEventCursor = 0L
    private var lastNotifiedDeviceEventID = ""
    private var lastNotifiedDeviceID = ""
    private var lastNotifiedDeviceAt = 0L

    private data class BaseState(
        val loading: Boolean = false,
        val refreshing: Boolean = false,
        val error: String? = null,
        val items: List<ConversationItem> = emptyList(),
        val friends: List<Friend> = emptyList(),
        val totalUnread: Int = 0,
        val connection: SdkConnectionState = SdkConnectionState.CLOSED,
        val searchQuery: String = "",
        val message: String? = null,
    )

    private val baseState = combine(
        repo.state, contactsRepo.state, sdk.connectionState, query, message,
    ) { s, contacts, conn, q, msg ->
        BaseState(
            loading = s.loading,
            refreshing = s.refreshing,
            error = s.error,
            items = s.items,
            friends = contacts.friends,
            totalUnread = s.totalUnread,
            connection = conn,
            searchQuery = q,
            message = msg,
        )
    }

    val state: StateFlow<ConversationsUiState> = combine(
        baseState, devices, revokingDeviceID, groupAvatarRepo.avatars, systemNoticeDismissedAt,
    ) { base, deviceList, busyID, avatars, dismissedAt ->
        val systemItem = systemNoticeConversation(deviceList, dismissedAt)
        // 会话列表统一排序：置顶优先，其余（含系统通知）按最后时间倒序
        val combined = if (systemItem != null) base.items + systemItem else base.items
        val sorted = combined.sortedWith(
            compareByDescending<ConversationItem> { it.isPinned }.thenByDescending { it.previewTime },
        )
        val q = base.searchQuery
        val filtered = if (q.isBlank()) sorted else sorted.filter {
            it.title.contains(q, ignoreCase = true) || it.preview.contains(q, ignoreCase = true)
        }
        ConversationsUiState(
            loading = base.loading,
            refreshing = base.refreshing,
            error = base.error,
            items = filtered,
            friends = base.friends,
            totalUnread = base.totalUnread,
            connection = base.connection,
            searchQuery = q,
            message = base.message,
            groupAvatars = avatars,
            devices = deviceList,
            activeWebDevice = deviceList.firstOrNull { isWebLike(it) && it.status == "active" },
            revokingDeviceID = busyID,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ConversationsUiState())

    init {
        // 会话列表本地 SQLite 快照始终先读；其余远程资料/设备/群头像只在有网络时请求。
        viewModelScope.launch { repo.refresh() }
        if (NetworkStatus.online.value) viewModelScope.launch { contactsRepo.refresh() }
        refreshDevices()
        ensureSystemNoticeStateLoaded()
        // 首次建立服务端游标；之后每轮轮询只补查游标之后的其它设备登录事件。
        pollDeviceLoginEvents()
        // 会话里的群补齐头像（前 4 名成员），成员变动事件会让缓存失效后重新拉
        viewModelScope.launch {
            repo.state
                .map { st -> st.items.filter { it.isGroup }.map { it.peerID }.distinct().sorted() }
                .distinctUntilChanged()
                .collect { ids -> groupAvatarRepo.ensure(ids) }
        }
        // 网络从无到有：补拉联系人、在线设备与群头像，避免离线启动后一直缺头像/设备信息。
        viewModelScope.launch {
            NetworkStatus.online.drop(1).collect { online ->
                if (online && sdk.currentUserID().isNotBlank()) {
                    contactsRepo.refresh()
                    refreshDevices()
                    ensureSystemNoticeStateLoaded()
                    pollDeviceLoginEvents()
                    groupAvatarRepo.ensure(repo.state.value.items.filter { it.isGroup }.map { it.peerID })
                }
            }
        }
        // 服务端通过 IM 长连接推送设备事件（auth.device）时立即刷新：网页端刚登录就能出横幅并提示，
        // 不必等 20 秒轮询；断网或漏推时仍由下面的定时轮询兜底。
        viewModelScope.launch {
            auth.deviceEvents.collect { data ->
                val obj = runCatching { org.json.JSONObject(data) }.getOrNull()
                val action = obj?.optString("action").orEmpty()
                if (action == "login") {
                    notifyDeviceLogin(
                        eventID = obj?.optString("eventID").orEmpty(),
                        deviceID = obj?.optString("device_id").orEmpty(),
                        name = obj?.optString("device_name").orEmpty(),
                        timestamp = obj?.optLong("timestamp") ?: 0L,
                    )
                }
                refreshDevices()
            }
        }
        // 服务端登记了新的 Web/桌面端登录时，无需用户手动刷新也能及时出横幅和系统通知。
        // 推送丢失/应用后台恢复时通过 /auth/devices/events 补偿查询补回，避免漏掉登录提醒。
        viewModelScope.launch {
            while (isActive) {
                delay(DEVICE_POLL_MS)
                if (NetworkStatus.online.value && sdk.currentUserID().isNotBlank()) {
                    refreshDevices()
                    pollDeviceLoginEvents()
                }
            }
        }
    }

    private fun ensureSystemNoticeStateLoaded() {
        val uid = repo.currentUserID()
        if (uid.isBlank() || uid == dismissedLoadedForUser) return
        dismissedLoadedForUser = uid
        viewModelScope.launch {
            systemNoticeDismissedAt.value = settings.systemNoticeDismissedAtOnce(uid)
        }
    }

    /** 实时推送和补偿轮询可能同时命中同一次登录：按事件 ID / 设备+时间窗口去重。 */
    private fun notifyDeviceLogin(eventID: String, deviceID: String, name: String, timestamp: Long) {
        if (eventID.isNotBlank() && eventID == lastNotifiedDeviceEventID) return
        if (deviceID.isNotBlank() && deviceID == lastNotifiedDeviceID &&
            lastNotifiedDeviceAt > 0 && kotlin.math.abs(timestamp - lastNotifiedDeviceAt) <= 30_000L
        ) return
        lastNotifiedDeviceEventID = eventID
        lastNotifiedDeviceID = deviceID
        lastNotifiedDeviceAt = timestamp
        val display = name.ifBlank { "网页端" }
        message.value = "$display 已登录，可在顶部退出该端"
    }

    /** 补偿轮询：since_ms 之后其它设备的新登录事件；首次调用只建立服务端时间游标。 */
    private fun pollDeviceLoginEvents() {
        if (!NetworkStatus.online.value || sdk.currentUserID().isBlank()) return
        viewModelScope.launch {
            val page = auth.deviceLoginEvents(deviceEventCursor).getOrNull() ?: return@launch
            val baseline = deviceEventCursor == 0L
            val loginEvents = page.events.filter { it.action == "login" }
            if (!baseline && loginEvents.isNotEmpty()) {
                val dismissed = systemNoticeDismissedAt.value
                val latest = loginEvents
                    .filter { it.timestamp > dismissed }
                    .maxByOrNull { it.timestamp }
                if (latest != null) {
                    notifyDeviceLogin(latest.eventID, latest.deviceID, latest.deviceName, latest.timestamp)
                }
                refreshDevices()
                ensureSystemNoticeStateLoaded()
            }
            val maxEventAt = loginEvents.maxOfOrNull { it.timestamp } ?: 0L
            deviceEventCursor = maxOf(deviceEventCursor, page.serverTime, maxEventAt)
        }
    }

    /** 像微信一样允许清除消息列表里的系统通知；保留顶部 Web 在线横幅与设备管理页。 */
    fun clearSystemNotice() {
        val latest = devices.value
            .filter { !it.isCurrent && it.status == "active" && it.deviceID.isNotBlank() && deviceTime(it) > 0 }
            .maxByOrNull { deviceTime(it) }
        val dismissedAt = latest?.let { deviceTime(it) } ?: System.currentTimeMillis()
        systemNoticeDismissedAt.value = dismissedAt
        message.value = null
        val uid = repo.currentUserID()
        if (uid.isNotBlank()) viewModelScope.launch { settings.dismissSystemNotice(uid, dismissedAt) }
    }

    fun setQuery(q: String) { query.value = q }
    fun clearMessage() { message.value = null }
    fun refresh() {
        viewModelScope.launch { repo.refresh() }
        refreshDevices()
    }
    /** 用户下拉/点击触发的主动刷新：空列表时也走刷新指示器，不切换成整页 loading */
    fun manualRefresh() {
        viewModelScope.launch { repo.refresh(manual = true) }
        refreshDevices()
    }
    fun refreshFriends() { viewModelScope.launch { contactsRepo.refresh() } }
    fun refreshDevices() {
        if (!NetworkStatus.online.value) return
        viewModelScope.launch {
            runCatching { auth.devices() }.getOrNull()?.onSuccess { list ->
                if (sdk.currentUserID().isNotBlank()) {
                    ensureSystemNoticeStateLoaded()
                    devices.value = list
                }
            }
        }
    }
    fun markRead(id: String) { viewModelScope.launch { runCatching { repo.markRead(id) }.onFailure { message.value = it.message } } }
    fun setPinned(id: String, pinned: Boolean) { viewModelScope.launch { runCatching { repo.setPinned(id, pinned) }.onFailure { message.value = it.message } } }
    fun setMuted(id: String, muted: Boolean) { viewModelScope.launch { runCatching { repo.setMuted(id, muted) }.onFailure { message.value = it.message } } }
    /** 微信式定时免打扰：0 = 永久，其余为到期时间戳 */
    fun muteFor(id: String, untilMillis: Long) {
        viewModelScope.launch { runCatching { repo.muteConversationFor(id, untilMillis) }.onFailure { message.value = it.message } }
    }
    fun unmute(id: String) {
        viewModelScope.launch { runCatching { repo.unmuteConversation(id) }.onFailure { message.value = it.message } }
    }
    fun clearHistory(id: String) { viewModelScope.launch { runCatching { repo.clearHistory(id) }.onFailure { message.value = it.message } } }
    fun markUnread(id: String) { viewModelScope.launch { runCatching { repo.markUnread(id) }.onFailure { message.value = it.message } } }
    fun deleteChat(id: String) { viewModelScope.launch { runCatching { repo.deleteChat(id) }.onFailure { message.value = it.message } } }
    /** 「不显示」：仅从列表移除会话，本机聊天记录保留；对方发来新消息时会话和历史都会回来 */
    fun hideChat(id: String) { viewModelScope.launch { runCatching { repo.hideConversation(id) }.onFailure { message.value = it.message } } }

    /** 消息页顶部「Web 端已登录」横幅：退出指定的 Web/桌面端设备。 */
    fun revokeWebDevice(deviceID: String) {
        if (deviceID.isBlank() || revokingDeviceID.value.isNotBlank()) return
        revokingDeviceID.value = deviceID
        viewModelScope.launch {
            val r = auth.revokeDevice(deviceID)
            revokingDeviceID.value = ""
            if (r.isSuccess) {
                message.value = "已退出该端登录"
                refreshDevices()
            } else {
                message.value = r.exceptionOrNull()?.message ?: "退出设备失败"
            }
        }
    }

    fun directConversationID(peerID: String): String = ConversationIds.direct(repo.currentUserID(), peerID.trim())

    fun createGroup(groupName: String, memberIDs: List<String>, onCreated: (String) -> Unit = {}) {
        viewModelScope.launch {
            // 建群不要求输入群名：直接透传（通常为空），人数由界面运行时动态展示，不写进名称
            val name = groupName.trim()
            groupRepo.createGroup(name, memberIDs)
                .onSuccess { group ->
                    val convID = ConversationIds.group(group.groupID)
                    runCatching { repo.refresh() }
                    onCreated(convID)
                }
                .onFailure { message.value = sdk.mapError(it).message }
        }
    }

    private companion object {
        const val DEVICE_POLL_MS = 20_000L
        const val SYSTEM_CONVERSATION_ID = "aim_system_notifications"

        fun isWebLike(d: AimDevice): Boolean =
            d.deviceType.equals("web", ignoreCase = true) || d.platform.equals("web", ignoreCase = true) ||
                d.deviceType.equals("desktop", ignoreCase = true) || d.platform.equals("desktop", ignoreCase = true)

        fun deviceTime(d: AimDevice): Long {
            val login = AimFormat.parseIsoMillis(d.lastLoginAt)
            if (login > 0) return login
            val active = AimFormat.parseIsoMillis(d.lastActiveAt)
            if (active > 0) return active
            return AimFormat.parseIsoMillis(d.firstLoginAt)
        }

        /**
         * 把服务端设备记录合成一条普通「系统通知」会话：只展示仍在线的其它设备，
         * 已退出/历史撤销记录不再常驻；用户手动清除后，直到下一次新设备登录才重新出现。
         */
        fun systemNoticeConversation(list: List<AimDevice>, dismissedAt: Long): ConversationItem? {
            val notices = list.filter {
                !it.isCurrent && it.status == "active" && it.deviceID.isNotBlank() &&
                    deviceTime(it) > dismissedAt && deviceTime(it) > 0
            }
            val latest = notices.maxByOrNull { deviceTime(it) } ?: return null
            val label = when {
                latest.deviceType.equals("desktop", ignoreCase = true) -> "桌面端"
                isWebLike(latest) -> "Web 端"
                else -> latest.typeLabel
            }
            val name = latest.deviceName.ifBlank { latest.deviceID }
            return ConversationItem(
                conversationID = SYSTEM_CONVERSATION_ID,
                isGroup = false,
                peerID = "system",
                title = "系统通知",
                preview = "$label 已登录：$name",
                previewTime = deviceTime(latest),
                isSystem = true,
            )
        }
    }
}