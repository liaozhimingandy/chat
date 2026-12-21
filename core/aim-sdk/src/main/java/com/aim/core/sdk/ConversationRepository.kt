package com.aim.core.sdk

import com.aim.core.common.AimError
import com.aim.core.model.CapabilityNotes
import com.aim.core.model.ChatMessage
import com.aim.core.model.ConversationIds
import com.aim.core.model.ConversationItem
import com.aim.core.model.MessageContent
import com.aim.core.model.MessageStatus
import com.aim.core.sdk.event.AimMessageRevoked
import com.aim.core.sdk.event.AimSdkEvent
import com.aim.core.storage.SettingsStore
import im.aim.sdk.AIMConversation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

data class ConversationsState(
    val loading: Boolean = false,
    val refreshing: Boolean = false,
    val error: String? = null,
    val items: List<ConversationItem> = emptyList(),
    val totalUnread: Int = 0,
)

@Singleton
class ConversationRepository @Inject constructor(
    private val sdk: AimSdkManager,
    private val dissolvedRegistry: GroupDissolvedRegistry,
    private val settings: SettingsStore,
    private val localDb: SdkLocalDb,
    private val vault: com.aim.core.storage.SessionVault,
) {
    /** 本机「不显示 / 删除该聊天」的会话：列表里不再显示，直到有新消息进来 */
    private var hiddenIDs: Set<String> = emptySet()
    /** 手动标为未读的会话：保持红点直到打开会话 */
    private var manualUnreadIDs: Set<String> = emptySet()
    /** 定时免打扰：conversationID -> 到期时间戳，0 表示永久（微信式 8 小时 / 1 周 / 永久） */
    private var mutedUntilMap: Map<String, Long> = emptyMap()
    /**
     * 最近一次撤回事件：conversationID -> 被撤回消息的标识。
     * 服务端的会话快照偶尔仍是撤回前的 latestMsg，这里做本地兜底，
     * 保证「撤回后会话列表立即显示消息已撤回」，不用等点进聊天页。
     */
    private val revokedLatest = mutableMapOf<String, RevokedMark>()
    /** 上一轮刷新拿到的会话最后一条消息 ID，用于判断被撤回的是不是最后一条 */
    private val latestMsgIDs = mutableMapOf<String, Set<String>>()

    private data class RevokedMark(val time: Long, val ids: Set<String>)
    private var localStateUser: String = ""
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val refreshMutex = Mutex()
    private val _state = MutableStateFlow(ConversationsState())
    val state: StateFlow<ConversationsState> = _state.asStateFlow()

    init {
        // 冷启动先把 SDK 本地库（aim.db）里的会话铺上：无网络时 SDK 登录会失败，
        // 这里保证消息页一进来就有内容，而不是先空屏再报错。
        scope.launch { restoreFromLocalDb() }
        scope.launch {
            sdk.connectionState.collect { state ->
                if (state == SdkConnectionState.CONNECTED && sdk.currentUserID().isNotBlank()) {
                    refresh()
                }
                // 退出登录 / 被踢下线 / 令牌失效都**不清空**本机数据：
                // 会话与聊天记录留在 SDK 的 aim.db 里，同一账号下次登录继续可用。
            }
        }
        scope.launch {
            sdk.events.collectLatest { event ->
                // 手动删除的会话：有新消息进来就恢复到列表（微信「删除该聊天」的行为）
                if (event is AimSdkEvent.MessageReceived) {
                    val msg = event.message
                    val convID = if (msg.groupID.isNotBlank()) ConversationIds.group(msg.groupID)
                    else ConversationIds.direct(msg.sendID, msg.recvID)
                    if (convID.isNotBlank() && convID in hiddenIDs) {
                        hiddenIDs = hiddenIDs - convID
                        settings.setHiddenConversations(sdk.currentUserID(), hiddenIDs)
                    }
                }
                // 群解散 / 被管理员移出：SDK 会删掉会话，先记进保留注册表，再刷新合成只读会话
                if (event is AimSdkEvent.Group) {
                    val gid = event.groupID.ifBlank { event.data.groupID }
                    when (event.type) {
                        "im.group.dismissed" -> dissolvedRegistry.markDissolved(sdk.currentUserID(), gid, event.data.groupName)
                        "im.group.joined_deleted" -> dissolvedRegistry.markKicked(sdk.currentUserID(), gid, event.data.groupName)
                    }
                }
                // 撤回：立刻把列表摘要改成「消息已撤回」，并记下撤回时间做兜底，
                // 避免服务端会话快照滞后导致「要点进聊天页才看到已撤回」
                if (event is AimSdkEvent.MessageAction && event.revoked != null) {
                    applyRevokedPreview(event.revoked)
                }
                val shouldRefresh = when (event) {
                    is AimSdkEvent.MessageReceived -> true
                    is AimSdkEvent.MessageAction -> event.type.contains("revoked")
                    is AimSdkEvent.Conversation ->
                        event.type in setOf(
                            "im.conversation.new", "im.conversation.changed", "im.conversation.unread_changed",
                            "im.conversation.sync_finish",
                        )
                    is AimSdkEvent.MessageSendSuccess, is AimSdkEvent.MessageSendFailed -> true
                    is AimSdkEvent.Lifecycle -> event.type == "sdk.login"
                    is AimSdkEvent.Friendship -> true
                    is AimSdkEvent.Group ->
                        event.type in setOf("im.group.joined_added", "im.group.joined_deleted", "im.group.dismissed", "im.group.info_changed")
                    else -> false
                }
                if (shouldRefresh) {
                    delay(120)
                    refresh()
                }
            }
        }
    }

    suspend fun refresh() = refreshMutex.withLock {
        val uid = localUserID()
        if (uid.isBlank()) {
            // 还没拿到登录态（冷启动无网络、本机没有可用会话）：没有可渲染的账号数据
            _state.value = _state.value.copy(loading = false, refreshing = false)
            return@withLock
        }
        // 换账号：上一个账号的列表不能留在界面上（退出/被踢不会走这里，本机数据始终保留）
        if (localStateUser.isNotBlank() && localStateUser != uid) {
            _state.value = ConversationsState()
            dissolvedRegistry.reset()
            hiddenIDs = emptySet()
            manualUnreadIDs = emptySet()
            mutedUntilMap = emptyMap()
        }
        val firstLoad = _state.value.items.isEmpty()
        _state.value = _state.value.copy(loading = firstLoad, refreshing = !firstLoad, error = null)
        try {
            val client = runCatching { sdk.ensureClient() }.getOrNull()
            if (client == null) {
                // SDK 客户端不可用（未登录/初始化失败）：直接读 SDK 的 aim.db 渲染
                publishLocal(uid)
                return@withLock
            }
            dissolvedRegistry.ensureLoaded(uid)
            if (localStateUser != uid) {
                localStateUser = uid
                hiddenIDs = runCatching { settings.hiddenConversations(uid) }.getOrDefault(emptySet())
                manualUnreadIDs = runCatching { settings.manualUnreadConversations(uid) }.getOrDefault(emptySet())
                mutedUntilMap = runCatching { settings.mutedUntil(uid) }.getOrDefault(emptyMap())
            }
            /** 上一次成功渲染的会话（含本机快照）：网络字段拿不到时沿用标题/头像，避免整页失败 */
            val previous = (_state.value.items).associateBy { it.conversationID }
            // 定时免打扰到期：先按到期过滤，再把服务端的免打扰状态一并恢复，避免列表一直显示静音图标
            val now = System.currentTimeMillis()
            val expiredMuted = mutedUntilMap.filterValues { it in 1..now }.keys
            /** 该会话此刻是否仍处于免打扰：没有本机计时记录时沿用服务端状态（永久） */
            val mutedActive = { convID: String ->
                mutedUntilMap[convID]?.let { it == 0L || it > now } ?: true
            }
            // 自己退掉的群 + 本机删除/不显示的会话：都不再出现在列表里。
            // 会话列表本身来自 SDK 本地库（aim.db）；读不到（未登录/本地库异常）时直接读同一个库兜底。
            val localConvs = runCatching { client.im.conversations() }.getOrNull()
            if (localConvs == null) {
                publishLocal(uid)
                return@withLock
            }
            val convs = localConvs.filterNot { c ->
                val selfQuitGroup = c.conversationID.startsWith("sg_") &&
                    dissolvedRegistry.isSelfQuit(c.conversationID.removePrefix("sg_"))
                selfQuitGroup || c.conversationID in hiddenIDs
            }

            val peerIDs = convs.mapNotNull { c ->
                if (c.conversationID.startsWith("si_")) ConversationIds.peerOf(c.conversationID, uid).takeIf { it.isNotBlank() } else null
            }.distinct()
            val groupIDs = convs.mapNotNull { c ->
                if (c.conversationID.startsWith("sg_")) c.conversationID.removePrefix("sg_").takeIf { it.isNotBlank() } else null
            }.distinct()

            // 下面这几项都要走网络：无网络时按「空」处理，回落到上一次的昵称/头像，不能拖垮整页
            val users = if (peerIDs.isEmpty()) emptyMap() else
                runCatching { client.user.usersInfo(peerIDs) }.getOrDefault(emptyList()).associateBy { it.userID }
            val friends = if (peerIDs.isEmpty()) emptyMap() else
                runCatching { client.im.friends() }.getOrDefault(emptyList()).associateBy { it.friendUserID }
            // 已解散的群查不到资料是正常现象，单条失败不能拖垮整个会话列表
            val groups = if (groupIDs.isEmpty()) emptyMap() else
                runCatching { client.im.groupsInfo(groupIDs) }.getOrDefault(emptyList())
                    .associateBy { it.groupID }

            groupIDs.forEach { gid -> groups[gid]?.groupName?.let { dissolvedRegistry.rememberGroup(gid, it) } }

            val items = convs.map { c ->
                val isGroup = c.conversationID.startsWith("sg_")
                val peerID = if (isGroup) c.conversationID.removePrefix("sg_") else ConversationIds.peerOf(c.conversationID, uid)
                val user = users[peerID]
                val friend = friends[peerID]
                val group = groups[peerID]
                // 已解散 / 被移出的群：会话保留但只读（微信行为）
                val retired = isGroup && dissolvedRegistry.isRetired(peerID)
                val kicked = retired && dissolvedRegistry.isKicked(peerID)
                // 网络字段缺失（离线/资料接口失败）时沿用上一次渲染结果，昵称和头像不会突然变空
                val previousItem = previous[c.conversationID]
                val title: String = when {
                    // 群统一按「备注/群名（人数）」展示：有备注先显示备注（仅自己可见），
                    // 无备注用群名、群名空则「群聊」，人数取群信息实时值，不写进群名、不当群 ID 展示
                    isGroup -> com.aim.core.common.groupTitle(
                        peerID,
                        group?.groupName ?: dissolvedRegistry.nameOf(peerID),
                        if (retired) 0 else group?.memberCount ?: 0,
                    )
                    else -> friend?.remark?.ifBlank { user?.nickname ?: friend?.nickname ?: c.showName.ifBlank { peerID } }
                }.orEmpty().ifBlank { previousItem?.title.orEmpty() }.ifBlank { peerID }
                val faceURL = (when {
                    isGroup -> group?.faceURL ?: c.faceURL
                    else -> user?.faceURL ?: friend?.faceURL ?: c.faceURL
                }).orEmpty().ifBlank { previousItem?.faceURL.orEmpty() }
                val latest = latestMessage(c)
                val latestIDs = setOf(latest?.clientMsgID.orEmpty(), latest?.serverMsgID.orEmpty())
                    .filter { it.isNotBlank() }.toSet()
                latestMsgIDs[c.conversationID] = latestIDs
                // 撤回兜底：被撤回的正是这个会话的最后一条，且服务端快照还没更新时，本地先显示已撤回
                val revMark = revokedLatest[c.conversationID]
                val revokedIsLatest = revMark != null && revMark.ids.isNotEmpty() &&
                    latestIDs.any { it in revMark.ids }
                if (revMark != null && !revokedIsLatest) revokedLatest.remove(c.conversationID)
                ConversationItem(
                    conversationID = c.conversationID,
                    isGroup = isGroup,
                    peerID = peerID,
                    title = title,
                    faceURL = faceURL.orEmpty(),
                    unreadCount = if (retired) 0 else c.unreadCount,
                    isPinned = c.isPinned,
                    muted = c.recvMsgOpt == 1 && mutedActive(c.conversationID),
                    draft = c.draftText,
                    preview = when {
                        kicked -> "你已被移出群聊"
                        retired -> "群聊已解散"
                        revokedIsLatest -> "消息已撤回"
                        else -> latest?.let { MessageContent.preview(it) } ?: if (isGroup) "[群聊]" else "[会话]"
                    },
                    previewTime = if (revokedIsLatest) maxOf(revMark?.time ?: 0L, latest?.sendTime ?: 0L)
                    else latest?.sendTime ?: c.latestMsgSendTime,
                    failed = latest?.status == MessageStatus.FAILED,
                    dissolved = retired,
                    manualUnread = c.conversationID in manualUnreadIDs,
                )
            }

            // SDK 在群解散 / 被移出后会连会话一起删；把会话补回来，保留查看历史消息的入口
            val presentIDs = items.mapTo(mutableSetOf()) { it.conversationID }
            val retained = dissolvedRegistry.retained.value.keys
                .filterNot { "sg_$it" in presentIDs }
                .map { gid ->
                    val kicked = dissolvedRegistry.isKicked(gid)
                    ConversationItem(
                        conversationID = "sg_$gid",
                        isGroup = true,
                        peerID = gid,
                        title = com.aim.core.common.groupTitle(gid, dissolvedRegistry.nameOf(gid), 0),
                        unreadCount = 0,
                        preview = if (kicked) "你已被移出群聊" else "群聊已解散",
                        previewTime = 0,
                        dissolved = true,
                    )
                }

            val merged = (items + retained)
                .sortedWith(compareByDescending<ConversationItem> { it.isPinned }.thenByDescending { it.previewTime })

            // Account switch/logout can happen while this request is in flight; never publish the
            // previous account's conversations after the session has moved on.
            if (sdk.currentUserID() != uid) return@withLock
            _state.value = ConversationsState(
                loading = false, refreshing = false, error = null, items = merged,
                totalUnread = merged.sumOf { it.unreadCount },
            )
            // 会话与消息由 SDK 自己写进 aim.db，App 不再另存一份

            // 定时免打扰已到期：清掉本机计时并恢复服务端通知，下一轮刷新起不再显示静音
            if (expiredMuted.isNotEmpty()) {
                mutedUntilMap = mutedUntilMap - expiredMuted
                runCatching { settings.setMutedUntil(uid, mutedUntilMap) }
                expiredMuted.forEach { convID ->
                    runCatching { client.im.setConversation(convID, recvMsgOpt = 0) }
                }
                // 直接改本地快照，避免在刷新锁内再次刷新（同一把非重入锁）
                _state.value = _state.value.copy(
                    items = _state.value.items.map { item ->
                        if (item.conversationID in expiredMuted) item.copy(muted = false) else item
                    },
                )
            }
        } catch (e: Throwable) {
            if (sdk.currentUserID() != uid) return@withLock
            val err = sdk.mapError(e)
            if (_state.value.items.isEmpty()) {
                // 读不到服务端/SDK 本地库时，直接读 aim.db 把列表撑起来，再给一个可重试的提示
                publishLocal(uid, error = err.message)
            } else {
                _state.value = _state.value.copy(loading = false, refreshing = false, error = err.message)
            }
        }
    }

    /** 用 SDK 的 aim.db 填充会话列表（断网/未登录/本地库接口失败时使用）。 */
    private suspend fun publishLocal(uid: String, error: String? = null) {
        if (uid.isBlank()) return
        if (_state.value.items.isNotEmpty()) {
            _state.value = _state.value.copy(loading = false, refreshing = false)
            return
        }
        val items = withContext(Dispatchers.IO) { localDb.conversations(uid) }
        if (items.isEmpty()) {
            _state.value = _state.value.copy(loading = false, refreshing = false, error = error)
            return
        }
        _state.value = ConversationsState(
            loading = false, refreshing = false, error = error,
            items = items.sortedWith(
                compareByDescending<ConversationItem> { it.isPinned }.thenByDescending { it.previewTime },
            ),
            totalUnread = items.sumOf { it.unreadCount },
        )
    }

    private suspend fun restoreFromLocalDb() {
        val uid = localUserID()
        if (uid.isBlank()) return
        if (_state.value.items.isNotEmpty()) return
        val items = withContext(Dispatchers.IO) { localDb.conversations(uid) }
        if (items.isEmpty()) return
        if (sdk.currentUserID().isNotBlank() && sdk.currentUserID() != uid) return
        _state.value = ConversationsState(
            loading = false, refreshing = false, error = null,
            items = items.sortedWith(
                compareByDescending<ConversationItem> { it.isPinned }.thenByDescending { it.previewTime },
            ),
            totalUnread = items.sumOf { it.unreadCount },
        )
    }

    /**
     * 本机数据归属账号：优先当前登录用户；冷启动无网络时 SDK 还没登录，
     * 用会话库里「最后在主页运行的账号」定位对应的 aim.db。
     */
    private fun localUserID(): String {
        val current = sdk.currentUserID()
        if (current.isNotBlank()) return current
        return runCatching { vault.defaultSession()?.userID.orEmpty() }.getOrDefault("")
    }

    /** 本机撤回成功后调用：不等服务端事件回环，先把会话摘要标记成已撤回。 */
    fun noteLocalRevoke(conversationID: String, clientMsgID: String, serverMsgID: String, revokeTime: Long) {
        applyRevokedPreview(
            AimMessageRevoked(
                conversationID = conversationID,
                clientMsgID = clientMsgID,
                serverMsgID = serverMsgID,
                revokeTime = revokeTime,
            ),
        )
    }

    /**
     * 收到撤回事件时立刻刷新会话列表摘要，并记下被撤回的消息标识，
     * 让随后服务端快照仍是旧内容时也能显示「消息已撤回」。
     */
    private fun applyRevokedPreview(revoked: AimMessageRevoked) {
        val uid = sdk.currentUserID()
        val convID = revoked.conversationID.ifBlank {
            if (revoked.sendID.isNotBlank() && uid.isNotBlank()) ConversationIds.direct(revoked.sendID, uid) else ""
        }
        if (convID.isBlank()) return
        val ids = setOf(revoked.clientMsgID, revoked.serverMsgID).filter { it.isNotBlank() }.toSet()
        val time = revoked.revokeTime.takeIf { it > 0 } ?: System.currentTimeMillis()
        revokedLatest[convID] = RevokedMark(time, ids)
        val knownIDs = latestMsgIDs[convID]
        _state.value = _state.value.copy(
            items = _state.value.items.map { item ->
                if (item.conversationID != convID || item.dissolved) return@map item
                // 已知最后一条消息 ID 时精确判断；还不知道就先按「刚发出」处理（撤回窗口只有 2 分钟）
                val isLatest = if (!knownIDs.isNullOrEmpty()) knownIDs.any { it in ids }
                else item.previewTime <= time
                if (isLatest) item.copy(preview = "消息已撤回", failed = false) else item
            },
        )
    }

    private fun latestMessage(c: AIMConversation): ChatMessage? {
        val raw = c.latestMsg
        if (raw.isBlank()) return null
        return runCatching { MessageContent.decodeRawJson(JSONObject(raw)) }.getOrNull()
    }

    suspend fun markRead(conversationID: String) {
        if (sdk.currentUserID().isBlank()) return
        // 打开会话即清掉手动未读标记
        if (conversationID in manualUnreadIDs) {
            manualUnreadIDs = manualUnreadIDs - conversationID
            runCatching { settings.setManualUnreadConversations(sdk.currentUserID(), manualUnreadIDs) }
        }
        sdk.ensureClient().im.markConversationRead(conversationID)
        refresh()
    }

    /** 微信「标为未读」：没有新消息时也在会话上保留红点 */
    suspend fun markUnread(conversationID: String) {
        val uid = sdk.currentUserID()
        if (uid.isBlank()) return
        manualUnreadIDs = manualUnreadIDs + conversationID
        runCatching { settings.setManualUnreadConversations(uid, manualUnreadIDs) }
        refresh()
    }

    suspend fun setPinned(conversationID: String, pinned: Boolean) {
        if (sdk.currentUserID().isBlank()) return
        sdk.ensureClient().im.setConversation(conversationID, isPinned = pinned)
        refresh()
    }

    suspend fun setMuted(conversationID: String, muted: Boolean) {
        if (sdk.currentUserID().isBlank()) return
        sdk.ensureClient().im.setConversation(conversationID, recvMsgOpt = if (muted) 1 else 0)
        if (!muted) clearMuteTimer(conversationID) else setMuteTimer(conversationID, 0L)
        refresh()
    }

    /**
     * 微信式定时免打扰：8 小时 / 1 周 / 永久（[untilMillis] 传 0 表示永久）。
     * 服务端只存「是否免打扰」，时长由本机记录，到期后自动恢复。
     */
    suspend fun muteConversationFor(conversationID: String, untilMillis: Long) {
        val uid = sdk.currentUserID()
        if (uid.isBlank()) return
        sdk.ensureClient().im.setConversation(conversationID, recvMsgOpt = 1)
        setMuteTimer(conversationID, untilMillis)
        refresh()
    }

    suspend fun unmuteConversation(conversationID: String) {
        val uid = sdk.currentUserID()
        if (uid.isBlank()) return
        sdk.ensureClient().im.setConversation(conversationID, recvMsgOpt = 0)
        clearMuteTimer(conversationID)
        refresh()
    }

    private suspend fun setMuteTimer(conversationID: String, untilMillis: Long) {
        val uid = sdk.currentUserID()
        if (uid.isBlank() || conversationID.isBlank()) return
        mutedUntilMap = mutedUntilMap + (conversationID to untilMillis)
        runCatching { settings.setMutedUntil(uid, mutedUntilMap) }
    }

    private suspend fun clearMuteTimer(conversationID: String) {
        val uid = sdk.currentUserID()
        if (uid.isBlank() || conversationID !in mutedUntilMap) return
        mutedUntilMap = mutedUntilMap - conversationID
        runCatching { settings.setMutedUntil(uid, mutedUntilMap) }
    }

    suspend fun saveDraft(conversationID: String, text: String) {
        if (sdk.currentUserID().isBlank()) return
        sdk.ensureClient().im.setConversationDraft(conversationID, text)
        updateItem(conversationID) { it.copy(draft = text) }
    }

    suspend fun clearHistory(conversationID: String) {
        if (sdk.currentUserID().isBlank()) return
        sdk.ensureClient().im.clearConversation(conversationID)
        refresh()
    }

    /**
     * 微信「删除该聊天」：清掉本机聊天记录并把这个会话从列表移除。
     * SDK 没有直接删除会话的接口，这里用本地隐藏实现；对方再发新消息会自动恢复。
     */
    suspend fun deleteChat(conversationID: String) {
        val uid = sdk.currentUserID()
        if (uid.isBlank()) return
        runCatching { sdk.ensureClient().im.clearConversation(conversationID) }
        hiddenIDs = hiddenIDs + conversationID
        manualUnreadIDs = manualUnreadIDs - conversationID
        runCatching { settings.setHiddenConversations(uid, hiddenIDs) }
        runCatching { settings.setManualUnreadConversations(uid, manualUnreadIDs) }
        refresh()
    }

    /**
     * 微信「不显示」：只把会话从消息列表移除，**不清聊天记录**。
     * 对方发来新消息时，会话会自动重新出现，历史记录仍然完整（与微信行为一致）。
     */
    suspend fun hideConversation(conversationID: String) {
        val uid = sdk.currentUserID()
        if (uid.isBlank() || conversationID.isBlank()) return
        hiddenIDs = hiddenIDs + conversationID
        manualUnreadIDs = manualUnreadIDs - conversationID
        runCatching { settings.setHiddenConversations(uid, hiddenIDs) }
        runCatching { settings.setManualUnreadConversations(uid, manualUnreadIDs) }
        refresh()
    }

    /** 从搜索/通讯录重新打开被「不显示」的会话时，恢复它出现在消息列表。 */
    suspend fun restoreConversation(conversationID: String) {
        val uid = sdk.currentUserID()
        if (uid.isBlank() || conversationID.isBlank()) return
        if (conversationID in hiddenIDs) {
            hiddenIDs = hiddenIDs - conversationID
            runCatching { settings.setHiddenConversations(uid, hiddenIDs) }
            refresh()
        }
    }

    suspend fun deleteConversation(conversationID: String) {
        deleteChat(conversationID)
    }

    fun draft(conversationID: String): String =
        state.value.items.firstOrNull { it.conversationID == conversationID }?.draft.orEmpty()

    fun currentUserID(): String = sdk.currentUserID()

    private fun updateItem(conversationID: String, transform: (ConversationItem) -> ConversationItem) {
        val items = _state.value.items.map { if (it.conversationID == conversationID) transform(it) else it }
        _state.value = _state.value.copy(items = items, totalUnread = items.sumOf { it.unreadCount })
    }
}