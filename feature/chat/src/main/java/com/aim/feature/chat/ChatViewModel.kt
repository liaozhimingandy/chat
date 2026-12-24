package com.aim.feature.chat

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.OpenableColumns
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aim.core.common.AimError
import com.aim.core.common.AimFormat
import com.aim.core.common.BuildConfig
import com.aim.core.common.MediaUrl
import com.aim.core.common.NetworkStatus
import com.aim.core.model.ChatMessage
import com.aim.core.model.ContentTypes
import com.aim.core.model.ConversationIds
import com.aim.core.model.Friend
import com.aim.core.model.GroupMember
import com.aim.core.model.MentionElem
import com.aim.core.model.MentionTypes
import com.aim.core.model.MessageBody
import com.aim.core.model.MessageContent
import com.aim.core.model.MessageRevokePolicy
import com.aim.core.model.MessageStatus
import com.aim.core.model.OutboxEntry
import com.aim.core.model.ReactionProtocol
import com.aim.core.model.ReactionSummary
import com.aim.core.model.ReactorUser
import com.aim.core.model.StickerAsset
import com.aim.core.model.StickerFavorite
import com.aim.core.model.StickerPack
import com.aim.core.model.StickerPayload
import com.aim.core.model.StickerRecent
import com.aim.core.sdk.AimSdkManager
import com.aim.core.sdk.AuthRepository
import com.aim.core.sdk.ContactRepository
import com.aim.core.sdk.ConversationRepository
import com.aim.core.sdk.MediaRepository
import com.aim.core.sdk.MessageRepository
import com.aim.core.sdk.ReactionRepository
import com.aim.core.sdk.SessionState
import com.aim.core.sdk.StickerRepository
import com.aim.core.sdk.event.AimSdkEvent
import com.aim.core.storage.SettingsStore
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import javax.inject.Inject

data class ChatUiState(
    val conversationID: String = "",
    val isGroup: Boolean = false,
    val peerID: String = "",
    val title: String = "",
    val faceURL: String = "",
    val memberCount: Int = 0,
    /** 群已解散：会话保留，可查看/搜索历史消息，但底部输入区不可用，语音/视频通话入口不出现 */
    val groupDissolved: Boolean = false,
    /** 群已解散的原因是被管理员移出（true）还是群解散（false），仅用于文案 */
    val groupKicked: Boolean = false,
    val isMineOwner: Boolean = false,
    val messages: List<ChatMessage> = emptyList(),
    val loading: Boolean = true,
    val loadingMore: Boolean = false,
    val isEnd: Boolean = false,
    val draft: String = "",
    val error: String? = null,
    val notice: String? = null,
    val sendErrors: Map<String, String> = emptyMap(),
    val sendProgress: Map<String, Int> = emptyMap(),
    val retryableIDs: Set<String> = emptySet(),
    val unreadDividerIndex: Int = -1,
    val selectionMode: Boolean = false,
    val selectedIDs: Set<String> = emptySet(),
    val showEmoji: Boolean = false,
    val pendingMediaUri: Uri? = null,
    val pendingMediaName: String = "",
    val pendingMediaKind: String = "",
    val attachmentMenuOpen: Boolean = false,
    val replyTo: ChatMessage? = null,
    val recording: Boolean = false,
    val recordingSeconds: Int = 0,
    val recordingWillCancel: Boolean = false,
    val voiceInputMode: Boolean = false,
    val muted: Boolean = false,
    val isPinned: Boolean = false,
    val mediaBaseUrl: String = "",
    val permissionRequest: String? = null,
    /** 名片选择器用的好友列表（按显示名排序） */
    val friends: List<Friend> = emptyList(),
    val loadingFriends: Boolean = false,
    /** 转发目标会话（选择会话 / 逐条转发时使用） */
    val forwardTargets: List<com.aim.core.model.ConversationItem> = emptyList(),
    val loadingForwardTargets: Boolean = false,
    /** 聊天内查找聊天记录 */
    val searchOpen: Boolean = false,
    val searchQuery: String = "",
    val searchFilter: com.aim.core.sdk.HistoryFilter = com.aim.core.sdk.HistoryFilter.ALL,
    val searching: Boolean = false,
    val searchResults: List<ChatMessage> = emptyList(),
    val searchScannedAll: Boolean = false,
    /** 聊天背景：0 = 跟随主题，其余为预设背景索引 */
    val chatBackground: Int = 0,
    /** 群聊 @ 选择器与已选 Mention（start/length 为 UTF-16 偏移） */
    val mentionMembers: List<GroupMember> = emptyList(),
    val mentionPickerOpen: Boolean = false,
    val mentionQuery: String = "",
    val mentionCanAtAll: Boolean = false,
    val draftMentions: List<MentionElem> = emptyList(),
    /** 从会话 @ 提醒进入时待定位的消息 key */
    val jumpToMessageKey: String = "",
    /** 跨平台 Sticker 系统（真实服务端数据 + 按账号隔离缓存） */
    val stickerCatalog: List<StickerPack> = emptyList(),
    val installedStickerPacks: List<StickerPack> = emptyList(),
    val stickerFavorites: List<StickerFavorite> = emptyList(),
    val stickerRecents: List<StickerRecent> = emptyList(),
    val stickerTab: String = "emoji", // emoji / recent / favorites / packs / discover
    val stickerActivePackID: String = "",
    val stickerLoading: Boolean = false,
    val stickerError: String? = null,
    /** 无网络但本机有已下载的表情包快照时为 true（离线可用） */
    val stickerOffline: Boolean = false,
    /** key = "assetID" 或 "assetID|thumb" -> 本地缓存文件绝对路径；空串表示失败，界面降级 */
    val stickerFiles: Map<String, String> = emptyMap(),
    val stickerFailed: Set<String> = emptySet(),
    val stickerSending: Set<String> = emptySet(),
    val stickerPreview: StickerAsset? = null,
    val stickerCacheBytes: Long = 0L,
    /** Reaction：key = clientMsgID ?: serverMsgID -> 该消息的回应汇总（服务端为准，乐观更新会短暂覆盖） */
    val reactions: Map<String, List<ReactionSummary>> = emptyMap(),
    /** 正在提交的 "msgKey|emoji"，用于阻止重复点击 */
    val reactionBusy: Set<String> = emptySet(),
    /** 「谁回应了」弹层 */
    val reactorSheet: ReactorSheet? = null,
)

/** 「谁回应了」弹层状态：用户资料来自服务端 usersInfo，不填充任何本地假用户。 */
data class ReactorSheet(
    val messageKey: String = "",
    val emoji: String = "",
    val loading: Boolean = true,
    val users: List<ReactorUser> = emptyList(),
    val error: String? = null,
)

@HiltViewModel
class ChatViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val sdk: AimSdkManager,
    private val auth: AuthRepository,
    private val messageRepo: MessageRepository,
    private val conversationRepo: ConversationRepository,
    private val dissolvedRegistry: com.aim.core.sdk.GroupDissolvedRegistry,
    private val contactsRepo: ContactRepository,
    private val mediaRepo: MediaRepository,
    private val stickerRepo: StickerRepository,
    private val reactionRepo: ReactionRepository,
    private val settings: SettingsStore,
    private val outbox: ChatOutboxDispatcher,
    @ApplicationContext private val context: Context,
) : ViewModel() {
    private val conversationID: String = savedStateHandle.get<String>("conversationID").orEmpty()
    private val _state = MutableStateFlow(ChatUiState(conversationID = conversationID, isGroup = ConversationIds.isGroup(conversationID)))
    val state: StateFlow<ChatUiState> = _state.asStateFlow()

    private val me: String get() = sdk.currentUserID()
    private val pendingPayloads = mutableMapOf<String, OutgoingPayload>()
    private val pendingContents = mutableMapOf<String, String>()
    private val revokingIDs = mutableSetOf<String>()
    private var draftSaveJob: Job? = null
    private var lastSavedDraft: String? = null
    private var oldestLoadedCursor: String = ""
    private var recorder: MediaRecorder? = null
    private var recordingFile: File? = null
    private var recordingStartedAt: Long = 0L
    private var recordingTimer: Job? = null

    // 群名与人数：改备注后要用它们重新拼标题「备注（人数）」
    private var groupNameCache: String = ""
    private var groupCountCache: Int = 0
    private var mentionTriggerIndex: Int = -1
    private var mentionMembersCache: List<GroupMember> = emptyList()
    private val stickerLoadsInFlight = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    /** 表情点击防抖：同一张表情短时间连点只发一条 */
    private val lastStickerSentAt = java.util.concurrent.ConcurrentHashMap<String, Long>()
    /** 防止重复触发整包预下载 */
    private val stickerPrefetchStarted = java.util.concurrent.atomic.AtomicBoolean(false)

    init {
        // 打开被「不显示」的会话时恢复显示，避免用户进入后又从列表消失
        viewModelScope.launch { runCatching { conversationRepo.restoreConversation(conversationID) } }
        // 群备注是本地「仅自己可见」的资料，改完立刻刷新聊天页标题
        viewModelScope.launch {
            com.aim.core.common.GroupRemarkStore.version.collect { version ->
                if (version <= 0) return@collect
                val st = _state.value
                if (!st.isGroup || st.peerID.isBlank()) return@collect
                _state.update {
                    it.copy(title = com.aim.core.common.groupTitle(st.peerID, groupNameCache, groupCountCache))
                }
            }
        }
        viewModelScope.launch {
            val base = runCatching { settings.serverConfigOnce().apiUrl }.getOrNull().orEmpty()
            if (base.isNotBlank()) _state.update { it.copy(mediaBaseUrl = base) }
        }
        // 聊天背景：单会话设置优先，未设置时回落到全局默认背景（0 = 主题默认）
        viewModelScope.launch {
            kotlinx.coroutines.flow.combine(
                settings.chatBackground(me, conversationID),
                settings.defaultChatBackground,
            ) { conv, default -> if (conv != 0) conv else default }
                .collect { index -> _state.update { it.copy(chatBackground = index) } }
        }
        viewModelScope.launch {
            outbox.progress.collect { p ->
                if (p.conversationID != conversationID || p.accountID != me) return@collect
                val stillSending = _state.value.messages.any {
                    it.clientMsgID == p.localID && it.status == MessageStatus.SENDING
                }
                if (stillSending) {
                    _state.update { it.copy(sendProgress = it.sendProgress + (p.localID to p.percent)) }
                }
            }
        }
        viewModelScope.launch {
            outbox.results.collect { result ->
                if (result.conversationID != conversationID || result.accountID != me) return@collect
                when (result) {
                    is OutboxResult.Success -> {
                        val payload = pendingPayloads[result.localID]
                        val relevant = pendingContents.containsKey(result.localID) ||
                            _state.value.messages.any { it.clientMsgID == result.localID }
                        if (!relevant) return@collect
                        pendingPayloads.remove(result.localID)
                        replacePendingWithSent(result.localID, result.message)
                        if (payload is OutgoingPayload.Sticker) {
                            val asset = payload.asset
                            _state.update { st ->
                                st.copy(
                                    stickerRecents = listOf(StickerRecent(asset, usedAt = "", useCount = 1)) +
                                        st.stickerRecents.filterNot { it.asset.assetID == asset.assetID },
                                    stickerSending = st.stickerSending - asset.assetID,
                                )
                            }
                            runCatching { stickerRepo.reportRecent(asset) }
                        }
                        _state.update {
                            it.copy(
                                sendProgress = it.sendProgress - result.localID,
                                retryableIDs = it.retryableIDs - result.localID,
                            )
                        }
                        runCatching { conversationRepo.refresh() }
                        val body = runCatching { result.message.body }.getOrNull()
                        val needsRefresh = when (body) {
                            is MessageBody.Image -> body.url.isBlank()
                            is MessageBody.Voice -> body.url.isBlank()
                            is MessageBody.Video -> body.url.isBlank()
                            else -> result.message.content.isBlank()
                        }
                        if (needsRefresh) {
                            launch {
                                delay(700)
                                refreshLatest()
                            }
                        }
                    }
                    is OutboxResult.Failure -> {
                        val payload = pendingPayloads[result.localID]
                        val exists = payload != null ||
                            _state.value.messages.any { it.clientMsgID == result.localID }
                        if (!exists) return@collect
                        if (payload is OutgoingPayload.Sticker) {
                            _state.update { st -> st.copy(stickerSending = st.stickerSending - payload.asset.assetID) }
                        }
                        updateLocalMessage(result.localID) { it.copy(status = MessageStatus.FAILED) }
                        _state.update {
                            val hasPayload = pendingPayloads[result.localID] != null
                            it.copy(
                                sendErrors = it.sendErrors + (result.localID to result.message),
                                sendProgress = it.sendProgress - result.localID,
                                retryableIDs = if (hasPayload) it.retryableIDs + result.localID else it.retryableIDs - result.localID,
                            )
                        }
                    }
                }
            }
        }
        viewModelScope.launch { loadInfoAndHistory() }
        viewModelScope.launch { loadStickerState() }
        viewModelScope.launch {
            sdk.events.collect { event ->
                when (event) {
                    is AimSdkEvent.MessageReceived -> {
                        if (!belongsToConversation(event.message)) return@collect
                        mergeIncoming(event.message)
                        viewModelScope.launch { runCatching { conversationRepo.markRead(conversationID) } }
                    }
                    is AimSdkEvent.MessageAction -> {
                        val revoked = event.revoked
                        if (event.type == "im.message.revoked" && revoked != null) {
                            val handled = handleRevokedEvent(revoked.clientMsgID, revoked.serverMsgID, revoked.operatorID, revoked.revokeTime)
                            if (!handled && revoked.conversationID.isNotBlank() && revoked.conversationID == conversationID) {
                                viewModelScope.launch { refreshLatest() }
                            }
                        } else if (event.type == "im.message.revoked" || event.type == "im.message.deleted" || event.message != null) {
                            viewModelScope.launch { refreshLatest() }
                        }
                    }
                    is AimSdkEvent.MessageSendSuccess -> {
                        val msg = event.message
                        if (msg != null && belongsToConversation(msg)) mergeIncoming(msg)
                    }
                    is AimSdkEvent.Group -> {
                        // 正在聊天时群被解散 / 我被管理员移出：立刻切只读态（输入区禁用、通话入口消失、人数归 0）
                        val gid = event.groupID.ifBlank { event.data.groupID }
                        // 自己退群：会话与记录都删掉，聊天页直接退出，不要切成只读态
                        if (dissolvedRegistry.isSelfQuit(gid)) return@collect
                        val retiredNow = event.type == "im.group.dismissed" || event.type == "im.group.joined_deleted"
                        if (retiredNow && _state.value.isGroup && gid == _state.value.peerID) {
                            val kicked = event.type == "im.group.joined_deleted" &&
                                !dissolvedRegistry.isSelfQuit(gid)
                            viewModelScope.launch {
                                val uid = me
                                if (uid.isNotBlank() && (kicked || event.type == "im.group.dismissed")) {
                                    runCatching {
                                        val name = event.data.groupName.ifBlank { groupNameCache }
                                        if (kicked) dissolvedRegistry.markKicked(uid, gid, name)
                                        else dissolvedRegistry.markDissolved(uid, gid, name)
                                    }
                                }
                                groupCountCache = 0
                                _state.update {
                                    it.copy(
                                        groupDissolved = true,
                                        groupKicked = kicked,
                                        memberCount = 0,
                                        title = com.aim.core.common.groupTitle(it.peerID, groupNameCache, 0),
                                    )
                                }
                                runCatching { conversationRepo.refresh() }
                            }
                        }
                    }
                    is AimSdkEvent.Lifecycle -> {
                        // Token 过期/失效后在后台自动续期并重新登录成功：把当前会话重新加载一遍，
                        // 避免恢复前打开聊天页时读不到数据而停在错误/空白状态
                        if (event.type == "sdk.login") {
                            viewModelScope.launch { loadInfoAndHistory() }
                        }
                    }
                    else -> Unit
                }
            }
        }
    }

    private suspend fun loadInfoAndHistory() {
        try {
            val uid = me
            if (uid.isBlank()) throw AimError(AimError.AUTH, "未登录")
            val isGroup = ConversationIds.isGroup(conversationID)
            val peer = if (isGroup) ConversationIds.groupIdOf(conversationID) else ConversationIds.peerOf(conversationID, uid)
            var title = peer
            var face = ""
            var memberCount = 0
            var warning: String? = null
            var dissolved = false
            var kicked = false
            // 无网络时 SDK 可能还没登录成功：这里不直接抛错，先完全用本机会话/消息快照把聊天页撑起来。
            val online = NetworkStatus.online.value
            val client = if (online) runCatching { sdk.ensureClient() }.getOrNull() else null
            if (isGroup) {
                runCatching { dissolvedRegistry.ensureLoaded(uid) }
                // 无网络时跳过群资料 RPC，标题先用本地保留的群名/群聊，人数等联网后再补。
                val g = if (online) client?.let { c -> runCatching { c.im.groupsInfo(listOf(peer)).firstOrNull() }.getOrNull() } else null
                dissolved = dissolvedRegistry.isRetired(peer) || g?.status == GROUP_STATUS_DISMISSED
                kicked = dissolvedRegistry.isKicked(peer)
                g?.groupName?.takeIf { it.isNotBlank() }?.let { dissolvedRegistry.rememberGroup(peer, it) }
                groupNameCache = g?.groupName.orEmpty().ifBlank { dissolvedRegistry.nameOf(peer) }
                // 群解散后人数按 0 展示（与微信群解散态一致），不残留解散前的人数
                memberCount = if (dissolved) 0 else g?.memberCount ?: 0
                groupCountCache = memberCount
                // 群标题统一为「备注/群名（人数）」：备注仅自己可见，群名空则「群聊」，人数运行时取值，绝不展示群 ID
                title = com.aim.core.common.groupTitle(peer, groupNameCache, memberCount)
                // 只有服务端明确返回「查不到群」才提示；网络异常不能误报成群不存在
                if (online && !dissolved && client != null && g == null) warning = "群聊不存在或你已不在群中"
            } else {
                if (online) {
                    var lookupError: Throwable? = null
                    val u = client?.let { c ->
                        runCatching { c.user.usersInfo(listOf(peer)).firstOrNull() }
                            .onFailure { lookupError = it }
                            .getOrNull()
                    }
                    // 网络异常时沿用会话列表里的昵称，不要把「连不上」说成「账号不存在」
                    if (u == null && client != null && lookupError == null) {
                        warning = "对方账号不存在或已注销，无法发送消息；请从通讯录选择有效的联系人"
                    }
                    title = u?.nickname?.ifBlank { peer }
                        ?: if (peer == uid) "我" else peer
                    face = u?.faceURL.orEmpty()
                } else {
                    // 离线直接使用本地已有快照，不发起用户资料 RPC。
                    title = if (peer == uid) "我" else peer
                    face = ""
                }
            }
            val mediaBase = runCatching { settings.serverConfigOnce().apiUrl }.getOrNull().orEmpty()
            var initialUnread = 0
            var savedDraft = ""
            var muted = false
            var pinned = false
            var initialGroupAtType = 0
            runCatching {
                conversationRepo.refresh()
                conversationRepo.state.value.items.firstOrNull { it.conversationID == conversationID }
            }.getOrNull()?.let { item ->
                initialUnread = item.unreadCount
                savedDraft = item.draft
                muted = item.muted
                pinned = item.isPinned
                initialGroupAtType = item.groupAtType
                // 离线拿不到对方资料时，用会话列表里的昵称补上标题
                if (title == peer && item.title.isNotBlank()) {
                    title = item.title
                    if (face.isBlank()) face = item.faceURL
                }
            }
            // 已解散的群仍要能看历史：拉取失败时按空列表降级，不要让页面整体报错
            val page = runCatching { messageRepo.loadHistory(conversationID, "", 30) }
                .getOrElse { e ->
                    if (dissolved) com.aim.core.model.MessagePage(emptyList(), true) else throw e
                }
            val messages = page.messages.dropStaleLocalRows()
            oldestLoadedCursor = page.nextCursor
            val divider = if (initialUnread > 0) (messages.size - initialUnread).coerceAtLeast(0) else -1
            val jumpKey = if (isGroup && initialGroupAtType in 1..3) {
                messages.lastOrNull { msg ->
                    msg.contentType == ContentTypes.AT_TEXT && runCatching {
                        (msg.body as? MessageBody.AtText)?.mentions?.any { it.isAll || it.userID == uid } == true
                    }.getOrDefault(false)
                }?.let { it.clientMsgID.ifBlank { it.serverMsgID } }.orEmpty()
            } else ""
            val adoptedDraft = _state.value.draft.ifBlank { savedDraft }
            _state.update { it.copy(
                isGroup = isGroup, peerID = peer, title = title, faceURL = face, memberCount = memberCount,
                groupDissolved = dissolved,
                groupKicked = kicked,
                messages = messages, loading = false, isEnd = page.isEnd, unreadDividerIndex = divider,
                draft = adoptedDraft,
                muted = muted, isPinned = pinned,
                mediaBaseUrl = mediaBase.ifBlank { it.mediaBaseUrl },
                notice = warning,
                jumpToMessageKey = jumpKey,
            ) }
            if (isGroup && !dissolved) loadMentionMembers()
            // 打开会话即同步一次回应汇总（一次请求覆盖最近 100 条消息，不逐条轮询）
            runCatching { syncReactionsNow() }
            if (lastSavedDraft == null) lastSavedDraft = savedDraft
            restoreOutbox(uid, peer)
            runCatching { conversationRepo.markRead(conversationID) }
        } catch (e: CancellationException) {
            // 页面销毁/重组导致的取消不是业务错误，不写入 error，直接向上传播。
            throw e
        } catch (e: Throwable) {
            _state.value = _state.value.copy(loading = false, error = sdk.mapError(e).message)
        }
    }

    /**
     * Restores locally persisted outgoing messages for this conversation. SENDING entries that were
     * interrupted by process death become FAILED (never auto-sent twice); delivered server messages
     * that match a text-like outbox entry clear the stale entry before rendering.
     */
    private suspend fun restoreOutbox(uid: String, peer: String) {
        if (uid.isBlank()) return
        val entries = runCatching { settings.outboxOnce(uid, conversationID) }.getOrDefault(emptyList())
        if (entries.isEmpty()) return
        val current = _state.value
        val retryable = current.retryableIDs.toMutableSet()
        val restored = mutableListOf<ChatMessage>()
        val errors = current.sendErrors.toMutableMap()
        for (entry in entries) {
            if (entry.status != MessageStatus.SENDING && entry.status != MessageStatus.FAILED) continue
            if (isAlreadyDelivered(entry, current.messages, uid)) {
                runCatching { settings.removeOutboxEntry(uid, conversationID, entry.localID) }
                continue
            }
            val interrupted = entry.status == MessageStatus.SENDING
            val message = if (interrupted) "上次发送未完成，请点击重发" else entry.error.ifBlank { "发送失败，请点击重发" }
            val normalized = entry.copy(status = MessageStatus.FAILED, error = message)
            if (interrupted) runCatching { settings.upsertOutboxEntry(uid, normalized) }
            val payload = outboxPayloadOf(normalized)
            if (payload != null) {
                pendingPayloads[normalized.localID] = payload
                retryable.add(normalized.localID)
                errors[normalized.localID] = message
            } else {
                errors[normalized.localID] = "本地文件已失效，请重新发送"
            }
            pendingContents[normalized.localID] = normalized.content
            restored.add(outboxMessageOf(normalized, uid, peer))
        }
        if (restored.isEmpty()) return
        val merged = (current.messages + restored)
            .associateBy { it.clientMsgID.ifBlank { it.serverMsgID } }.values
            .sortedBy { it.sendTime }
            .dropStaleLocalRows()
        _state.update {
            it.copy(
                messages = merged.toList(),
                sendErrors = errors,
                retryableIDs = retryable,
                unreadDividerIndex = if (restored.isNotEmpty()) -1 else it.unreadDividerIndex,
            )
        }
    }

    private fun isAlreadyDelivered(entry: OutboxEntry, server: List<ChatMessage>, uid: String): Boolean {
        if (entry.kind != "text" && entry.kind != "atText" && entry.kind != "quote" && entry.kind != "location") return false
        val localContentType = contentTypeOf(entry.kind)
        val preview = runCatching {
            MessageContent.preview(
                ChatMessage(
                    clientMsgID = entry.localID, serverMsgID = "", sendID = uid,
                    recvID = "", groupID = "", sessionType = 1, contentType = localContentType,
                    content = entry.content, sendTime = entry.sendTime, status = MessageStatus.SENT,
                ),
            )
        }.getOrNull() ?: return false
        val from = entry.sendTime - 10_000L
        val to = entry.sendTime + 10 * 60_000L
        return server.any {
            it.sendID == uid && it.contentType == localContentType && it.preview == preview &&
                it.sendTime in from..to
        }
    }

    private fun contentTypeOf(kind: String): Int = when (kind) {
        "atText" -> ContentTypes.AT_TEXT
        "quote" -> ContentTypes.QUOTE
        "image" -> ContentTypes.PICTURE
        "video" -> ContentTypes.VIDEO
        "file" -> ContentTypes.FILE
        "location" -> ContentTypes.LOCATION
        "card" -> ContentTypes.CARD
        "voice" -> ContentTypes.VOICE
        "sticker" -> ContentTypes.CUSTOM
        else -> ContentTypes.TEXT
    }

    private fun outboxMessageOf(entry: OutboxEntry, uid: String, peer: String): ChatMessage {
        val group = ConversationIds.isGroup(conversationID)
        val self = (auth.state.value as? SessionState.SignedIn)?.user
        return ChatMessage(
            clientMsgID = entry.localID,
            serverMsgID = "",
            sendID = uid,
            recvID = if (group) "" else peer,
            groupID = if (group) peer else "",
            sessionType = if (group) 3 else 1,
            contentType = contentTypeOf(entry.kind),
            content = entry.content,
            sendTime = entry.sendTime.takeIf { it > 0 } ?: System.currentTimeMillis(),
            status = MessageStatus.FAILED,
            senderNickname = self?.nickname.orEmpty(),
            senderFaceURL = self?.faceURL.orEmpty(),
        )
    }

    private fun outboxPayloadOf(entry: OutboxEntry): OutgoingPayload? = when (entry.kind) {
        "text" -> OutgoingPayload.Text(entry.text)
        "atText" -> runCatching {
            val o = JSONObject(entry.content)
            val arr = o.optJSONArray("mentions")
            val mentions = mutableListOf<MentionElem>()
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val m = arr.optJSONObject(i) ?: continue
                    val type = m.optString("type")
                    if (type != MentionTypes.USER && type != MentionTypes.ALL) continue
                    mentions += MentionElem(
                        type = type,
                        userID = m.optString("userID"),
                        displayName = m.optString("displayName"),
                        start = m.optInt("start", -1),
                        length = m.optInt("length", 0),
                        order = m.optInt("order", i),
                    )
                }
            }
            if (mentions.isEmpty()) null else OutgoingPayload.AtText(entry.text, mentions.sortedBy { it.order }, entry.quoted)
        }.getOrNull()
        "quote" -> entry.quoted?.let { OutgoingPayload.Quote(entry.text, it) }
        "image" -> entry.uri.takeIf { it.isNotBlank() }?.let { OutgoingPayload.Image(Uri.parse(it), entry.fileName) }
        "video" -> entry.uri.takeIf { it.isNotBlank() }?.let { OutgoingPayload.Video(Uri.parse(it), entry.fileName) }
        "file" -> entry.uri.takeIf { it.isNotBlank() }?.let { OutgoingPayload.FileAttachment(Uri.parse(it), entry.fileName) }
        "location" -> runCatching {
            // 位置消息的扩展信息（名称/地址/精度/坐标系）随 outbox content 持久化，
            // 重试时按原值恢复，绝不重新定位、也不重新换算坐标。
            val o = JSONObject(entry.content)
            OutgoingPayload.Location(
                description = entry.text,
                longitude = entry.longitude,
                latitude = entry.latitude,
                name = o.optString("name"),
                address = o.optString("address"),
                horizontalAccuracy = o.optDouble("horizontalAccuracy", 0.0),
                coordinateSystem = o.optString("coordinateSystem", "WGS84"),
            )
        }.getOrNull()
        "card" -> runCatching {
            val o = JSONObject(entry.content)
            OutgoingPayload.Card(o.optString("userID"), o.optString("nickname"), o.optString("faceURL"))
        }.getOrNull()?.takeIf { it.userID.isNotBlank() }
        "voice" -> if (entry.localPath.isNotBlank()) OutgoingPayload.Voice(File(entry.localPath), entry.duration) else null
        "sticker" -> runCatching {
            StickerAsset.fromJson(JSONObject(entry.text))
        }.getOrNull()?.takeIf { it.assetID.isNotBlank() }?.let { OutgoingPayload.Sticker(it) }
        else -> null
    }

    private fun belongsToConversation(msg: ChatMessage): Boolean {
        val s = _state.value
        val uid = me
        return if (s.isGroup || ConversationIds.isGroup(conversationID)) {
            val gid = msg.groupID.ifBlank { s.peerID }
            gid == s.peerID || ConversationIds.group(gid) == conversationID
        } else {
            val peer = s.peerID.ifBlank { ConversationIds.peerOf(conversationID, uid) }
            val other = if (msg.sendID == uid) msg.recvID else msg.sendID
            if (peer == uid) msg.sendID == uid && msg.recvID == uid else other == peer
        }
    }

    private fun mergeIncoming(msg: ChatMessage) {
        val key = msg.clientMsgID.ifBlank { msg.serverMsgID }
        if (key.isBlank() && msg.sendTime <= 0) return
        val current = _state.value
        var messages = current.messages
        var sendErrors = current.sendErrors
        if (msg.sendID == me) {
            val pendingIndex = messages.indexOfFirst { local ->
                local.clientMsgID.startsWith(LOCAL_PREFIX) &&
                    local.status == MessageStatus.SENDING &&
                    local.contentType == msg.contentType &&
                    local.preview == msg.preview
            }
            if (pendingIndex >= 0) {
                val localId = messages[pendingIndex].clientMsgID
                messages = messages.filterNot { it.clientMsgID == localId }
                sendErrors = sendErrors - localId
                pendingPayloads.remove(localId)
                val enriched = mergeLocalMedia(localId, msg)
                val mergedList = (messages + enriched)
                    .associateBy { it.clientMsgID.ifBlank { it.serverMsgID } }.values
                    .sortedBy { it.sendTime }
                _state.value = _state.value.copy(
                    messages = mergedList.dropStaleLocalRows(), unreadDividerIndex = -1, sendErrors = sendErrors,
                    retryableIDs = _state.value.retryableIDs - localId,
                )
                return
            }
        }
        val enriched = if (msg.sendID == me) mergeLocalMedia(msg.clientMsgID.ifBlank { msg.serverMsgID }, msg) else msg
        val merged = (messages + enriched)
            .associateBy { it.clientMsgID.ifBlank { it.serverMsgID } }.values
            .sortedBy { it.sendTime }
            .dropStaleLocalRows()
        _state.value = _state.value.copy(
            messages = merged, unreadDividerIndex = -1, sendErrors = sendErrors,
        )
    }

    /**
     * 原生 SDK 发送失败时会把本地失败行写进本地库（clientMsgID 由 SDK 生成），重发成功时 SDK 又会生成
     * 新的一条消息，旧的失败行不会被删除 —— 刷新/撤回后它就会「复活」成一条失败消息。
     * 真正可重试的失败消息始终来自内存乐观消息或发件箱恢复（clientMsgID 以 [LOCAL_PREFIX] 开头），
     * 因此本地库里非 local_ 的「发送中/失败」行一律是陈旧残留，展示时直接剔除。
     */
    private fun List<ChatMessage>.dropStaleLocalRows(): List<ChatMessage> = filterNot { msg ->
        msg.sendID == me &&
            msg.status != MessageStatus.SENT &&
            !msg.clientMsgID.startsWith(LOCAL_PREFIX)
    }

    private suspend fun refreshLatest() {
        if (_state.value.loading) return
        runCatching {
            val page = messageRepo.loadHistory(conversationID, "", 30)
            val existing = _state.value.messages.associateBy { it.clientMsgID.ifBlank { it.serverMsgID } }
            val serverKeys = page.messages.map { it.clientMsgID.ifBlank { it.serverMsgID } }.toSet()
            val merged = buildList {
                page.messages.forEach { server ->
                    val key = server.clientMsgID.ifBlank { server.serverMsgID }
                    val old = existing[key]
                    add(if (old != null) mergeServerMessage(old, server) else server)
                }
                _state.value.messages.forEach { old ->
                    val key = old.clientMsgID.ifBlank { old.serverMsgID }
                    if (key !in serverKeys) add(old)
                }
            }.associateBy { it.clientMsgID.ifBlank { it.serverMsgID } }.values.sortedBy { it.sendTime }
            _state.value = _state.value.copy(messages = merged.dropStaleLocalRows(), error = null)
        }
    }

    /** Returns true when the revoked message belongs to this conversation and was updated in place. */
    private fun handleRevokedEvent(
        clientMsgID: String,
        serverMsgID: String,
        operatorID: String,
        revokeTime: Long,
    ): Boolean {
        val current = _state.value
        val target = current.messages.firstOrNull { msg ->
            (clientMsgID.isNotBlank() && msg.clientMsgID == clientMsgID) ||
                (serverMsgID.isNotBlank() && msg.serverMsgID == serverMsgID)
        } ?: return false
        if (target.isRevoked) return true
        val key = target.clientMsgID.ifBlank { target.serverMsgID }
        if (key.isBlank()) return false
        val revokerID = operatorID.ifBlank { target.sendID }
        val revokerNickname = if (revokerID == target.sendID) target.senderNickname else ""
        val time = revokeTime.takeIf { it > 0L } ?: System.currentTimeMillis()
        val revoked = MessageContent.asRevokedNotice(target, revokerID, revokerNickname, time)
        _state.update { s ->
            s.copy(messages = s.messages.map { old ->
                if (old.clientMsgID == target.clientMsgID && old.serverMsgID == target.serverMsgID) revoked else old
            })
        }
        viewModelScope.launch { runCatching { conversationRepo.refresh() } }
        return true
    }

    /**
     * Revokes an own sent message within the 2-minute window through SDK Core (`im.revokeMessage`).
     * The Core enforces the window, calls the server, updates its local DB and emits the revoked event.
     */
    fun revokeMessage(message: ChatMessage) {
        val uid = me
        val key = message.clientMsgID.ifBlank { message.serverMsgID }
        if (key.isBlank() || key in revokingIDs) return
        val now = System.currentTimeMillis()
        if (!MessageRevokePolicy.canRevoke(message, uid, now)) {
            val reason = when {
                uid.isBlank() -> "登录状态异常，请重新登录后再撤回"
                message.sendID != uid -> "只能撤回自己发送的消息"
                message.isRevoked || message.contentType == ContentTypes.DELETE_NOTIFICATION -> "该消息已撤回或已删除"
                message.sendTime > 0L && now - message.sendTime > MessageRevokePolicy.WINDOW_MS -> "已超过 2 分钟，无法撤回"
                else -> "当前消息暂不支持撤回，请稍后重试"
            }
            _state.update { it.copy(error = reason) }
            return
        }
        revokingIDs += key
        viewModelScope.launch {
            try {
                messageRepo.revokeMessage(conversationID, message.clientMsgID)
                val signedIn = auth.state.value as? SessionState.SignedIn
                val revoked = MessageContent.asRevokedNotice(
                    message,
                    revokerID = uid,
                    revokerNickname = signedIn?.user?.nickname.orEmpty().ifBlank { message.senderNickname },
                    revokeTime = System.currentTimeMillis(),
                )
                _state.update { cur ->
                    cur.copy(
                        messages = cur.messages.map { old ->
                            if (old.clientMsgID == message.clientMsgID ||
                                (message.serverMsgID.isNotBlank() && old.serverMsgID == message.serverMsgID)
                            ) revoked else old
                        },
                        error = null,
                    )
                }
                // 本地先标记撤回，保证回到消息页立刻看到「消息已撤回」（不依赖服务端事件回环）
                conversationRepo.noteLocalRevoke(
                    conversationID = conversationID,
                    clientMsgID = message.clientMsgID,
                    serverMsgID = message.serverMsgID,
                    revokeTime = revoked.sendTime,
                )
                runCatching { conversationRepo.refresh() }
            } catch (t: Throwable) {
                val mapped = sdk.mapError(t)
                _state.update { it.copy(error = mapped.message.ifBlank { "撤回失败，请稍后重试" }) }
            } finally {
                revokingIDs -= key
            }
        }
    }

    fun refresh() {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = _state.value.messages.isEmpty(), error = null)
            if (_state.value.messages.isEmpty()) loadInfoAndHistory() else refreshLatest()
            runCatching { syncReactionsNow() }
        }
    }

    // ---------------------------------------------------------------- Reaction

    /** 当前会话里可回应的消息 key（clientMsgID 优先，与服务端 serverMsgID 一一对应）。 */
    private fun reactionKey(msg: ChatMessage): String = msg.clientMsgID.ifBlank { msg.serverMsgID }

    private fun reactionsOf(key: String): List<ReactionSummary> = _state.value.reactions[key].orEmpty()

    /**
     * 拉取当前已加载消息的回应汇总（打开会话、下拉刷新时调用）。
     * 一次最多 100 条，不做「每条消息各请求一次」的无节制轮询。
     */
    fun syncReactions() {
        viewModelScope.launch { syncReactionsNow() }
    }

    private suspend fun syncReactionsNow() {
        val ids = _state.value.messages
            .filter { it.serverMsgID.isNotBlank() && !it.isRevoked }
            .map { it.serverMsgID }
            .distinct()
            .takeLast(100)
        if (ids.isEmpty()) return
        val result = runCatching { reactionRepo.list(conversationID, ids) }.getOrNull() ?: return
        if (result.isEmpty()) return
        _state.update { st ->
            val merged = st.reactions.toMutableMap()
            result.forEach { (serverID, list) ->
                val key = st.messages.firstOrNull { it.serverMsgID == serverID }
                    ?.let { reactionKey(it) } ?: serverID
                if (list.isEmpty()) merged.remove(key) else merged[key] = list
            }
            st.copy(reactions = merged)
        }
    }

    /**
     * 点击长按快捷栏或气泡下的 Chip：先乐观更新，再以服务端返回覆盖；失败回滚并提示。
     * 同一个 "消息|emoji" 在请求未结束前不接受第二次点击，避免连点导致人数错乱。
     */
    fun toggleReaction(msg: ChatMessage, emoji: String) {
        if (!ReactionProtocol.isAllowed(emoji)) {
            showNotice("不支持的表情")
            return
        }
        if (!ReactionProtocol.canReact(msg.serverMsgID, msg.isRevoked)) {
            showNotice(if (msg.isRevoked) "已撤回的消息不能回应" else "消息还未同步到服务端，稍后再试")
            return
        }
        val key = reactionKey(msg)
        val busyKey = "$key|$emoji"
        if (busyKey in _state.value.reactionBusy) return
        val prev = reactionsOf(key)
        val action = ReactionProtocol.nextAction(prev, emoji, me)
        val optimistic = ReactionProtocol.apply(prev, emoji, me, action)
        _state.update {
            it.copy(
                reactions = it.reactions + (key to optimistic),
                reactionBusy = it.reactionBusy + busyKey,
            )
        }
        viewModelScope.launch {
            runCatching { reactionRepo.toggle(conversationID, msg.serverMsgID, emoji, action) }
                .onSuccess { server ->
                    _state.update {
                        it.copy(
                            reactions = it.reactions + (key to server),
                            reactionBusy = it.reactionBusy - busyKey,
                        )
                    }
                }
                .onFailure { e ->
                    val message = sdk.mapError(e).message
                    _state.update {
                        it.copy(
                            reactions = if (prev.isEmpty()) it.reactions - key else it.reactions + (key to prev),
                            reactionBusy = it.reactionBusy - busyKey,
                        )
                    }
                    showNotice("回应失败：$message")
                }
            // 保持「谁回应了」弹层与最新人数一致
            val sheet = _state.value.reactorSheet
            if (sheet != null && sheet.messageKey == key && sheet.emoji == emoji) {
                loadReactors(key, emoji, msg.serverMsgID)
            }
        }
    }

    /** 打开「谁回应了」：先刷新该消息最新汇总，再用真实用户资料补齐头像与昵称。 */
    fun openReactors(msg: ChatMessage, emoji: String) {
        val key = reactionKey(msg)
        if (msg.serverMsgID.isBlank()) return
        _state.update { it.copy(reactorSheet = ReactorSheet(messageKey = key, emoji = emoji, loading = true)) }
        viewModelScope.launch { loadReactors(key, emoji, msg.serverMsgID) }
    }

    fun closeReactors() {
        _state.update { it.copy(reactorSheet = null) }
    }

    /** 「谁回应了」加载失败后的重试：按弹层记录的消息 key 找回消息重新拉取。 */
    fun retryReactors() {
        val sheet = _state.value.reactorSheet ?: return
        val msg = _state.value.messages.firstOrNull { reactionKey(it) == sheet.messageKey } ?: return
        openReactors(msg, sheet.emoji)
    }

    private suspend fun loadReactors(key: String, emoji: String, serverMsgID: String) {
        val refreshed = runCatching { reactionRepo.list(conversationID, listOf(serverMsgID)) }
        refreshed.onSuccess { map ->
            val list = map[serverMsgID]
            if (list != null) _state.update { it.copy(reactions = it.reactions + (key to list)) }
        }
        val listError = refreshed.exceptionOrNull()
        val summary = reactionsOf(key).firstOrNull { it.emoji == emoji }
        if (summary == null || summary.userIDs.isEmpty()) {
            _state.update {
                it.copy(reactorSheet = it.reactorSheet?.copy(loading = false, users = emptyList(), error = if (listError != null) sdk.mapError(listError).message else null))
            }
            return
        }
        val profiles = runCatching { sdk.ensureClient().user.usersInfo(summary.userIDs) }.getOrNull().orEmpty()
        val byID = profiles.associateBy { it.userID }
        val users = summary.userIDs.map { uid ->
            val p = byID[uid]
            ReactorUser(uid, p?.nickname.orEmpty(), p?.faceURL.orEmpty(), emoji)
        }
        _state.update {
            it.copy(reactorSheet = it.reactorSheet?.copy(loading = false, users = users, error = null))
        }
    }

    fun loadMore() {
        val s = _state.value
        if (s.loading || s.loadingMore || s.isEnd || oldestLoadedCursor.isBlank()) return
        viewModelScope.launch {
            _state.value = s.copy(loadingMore = true)
            runCatching { messageRepo.loadHistory(conversationID, oldestLoadedCursor, 30) }
                .onSuccess { page ->
                    val merged = (page.messages + _state.value.messages)
                        .associateBy { it.clientMsgID.ifBlank { it.serverMsgID } }.values
                        .sortedBy { it.sendTime }
                    if (page.nextCursor.isNotBlank()) oldestLoadedCursor = page.nextCursor
                    _state.value = _state.value.copy(messages = merged.dropStaleLocalRows(), isEnd = page.isEnd, loadingMore = false)
                }
                .onFailure {
                    _state.value = _state.value.copy(loadingMore = false, error = sdk.mapError(it).message)
                }
        }
    }

    fun onInputChange(text: String) {
        val old = _state.value
        val mentions = reconcileMentions(text, old.draftMentions)
        val typingAt = old.isGroup && !old.groupDissolved && text.length > old.draft.length && text.endsWith("@")
        val pickerOpen = if (typingAt) true else if (old.mentionPickerOpen) false else old.mentionPickerOpen
        if (typingAt) {
            mentionTriggerIndex = text.lastIndex
            if (mentionMembersCache.isEmpty()) loadMentionMembers()
        } else if (old.mentionPickerOpen && pickerOpen.not()) {
            mentionTriggerIndex = -1
        }
        _state.value = old.copy(
            draft = text,
            draftMentions = mentions,
            mentionPickerOpen = pickerOpen,
            mentionQuery = if (pickerOpen) old.mentionQuery else "",
            notice = null,
        )
        scheduleDraftSave(text)
    }

    private fun scheduleDraftSave(text: String) {
        draftSaveJob?.cancel()
        draftSaveJob = viewModelScope.launch {
            delay(250)
            runCatching { conversationRepo.saveDraft(conversationID, text) }
                .onSuccess { if (_state.value.draft == text) lastSavedDraft = text }
        }
    }

    private fun loadMentionMembers() {
        val gid = _state.value.peerID.ifBlank { ConversationIds.groupIdOf(conversationID) }
        if (gid.isBlank()) return
        viewModelScope.launch {
            val uid = me
            val raw = runCatching { sdk.ensureClient().im.groupMembers(gid) }.getOrNull().orEmpty()
            val members = raw.map {
                GroupMember(
                    groupID = it.groupID,
                    userID = it.userID,
                    nickname = it.nickname,
                    faceURL = it.faceURL,
                    roleLevel = it.roleLevel,
                    joinTime = it.joinTime,
                    muteEndTime = it.muteEndTime,
                )
            }
            mentionMembersCache = members
            val myRole = members.firstOrNull { it.userID == uid }?.roleLevel ?: 0
            if (uid.isBlank()) return@launch
            _state.update {
                it.copy(
                    mentionMembers = members.filter { m -> m.userID != uid },
                    mentionCanAtAll = myRole >= 60,
                )
            }
        }
    }

    fun openMentionPicker() {
        val st = _state.value
        if (!st.isGroup || st.groupDissolved) return
        mentionTriggerIndex = -1
        _state.update { it.copy(mentionPickerOpen = true, mentionQuery = "", showEmoji = false, attachmentMenuOpen = false, notice = null) }
        if (mentionMembersCache.isEmpty()) loadMentionMembers()
    }

    fun closeMentionPicker() {
        mentionTriggerIndex = -1
        _state.update { it.copy(mentionPickerOpen = false, mentionQuery = "") }
    }

    fun setMentionQuery(query: String) {
        _state.update { it.copy(mentionQuery = query) }
    }

    fun selectMention(type: String, userID: String, displayName: String) {
        val st = _state.value
        if (type == MentionTypes.ALL && !st.mentionCanAtAll) {
            _state.update { it.copy(notice = "只有群主和管理员可以@所有人") }
            return
        }
        if (st.draftMentions.size >= MentionTypes.MAX_COUNT) {
            _state.update { it.copy(notice = "单条消息最多@${MentionTypes.MAX_COUNT}位成员") }
            return
        }
        val duplicated = if (type == MentionTypes.ALL) st.draftMentions.any { it.isAll }
        else st.draftMentions.any { !it.isAll && it.userID == userID }
        if (duplicated) {
            _state.update { it.copy(mentionPickerOpen = false, mentionQuery = "", notice = "已经@过该成员") }
            mentionTriggerIndex = -1
            return
        }
        val name = if (type == MentionTypes.ALL) MentionTypes.ALL_NAME else displayName.trim().ifBlank { userID }
        if (type != MentionTypes.ALL && userID.isBlank()) return
        val label = "@$name"
        val text = st.draft
        val trigger = mentionTriggerIndex
        val triggered = trigger in text.indices && text[trigger] == '@'
        val before = if (triggered) text.substring(0, trigger) else {
            val sep = if (text.isEmpty() || text.last().isWhitespace()) "" else " "
            text + sep
        }
        val after = if (triggered) text.substring(trigger + 1) else ""
        val start = before.length
        val newText = before + label + " " + after
        val elem = MentionElem(
            type = type,
            userID = if (type == MentionTypes.ALL) "" else userID,
            displayName = name,
            start = start,
            length = label.length,
        )
        val mentions = (st.draftMentions + elem)
            .sortedBy { it.start }
            .mapIndexed { index, m -> m.copy(order = index) }
        mentionTriggerIndex = -1
        _state.update {
            it.copy(
                draft = newText,
                draftMentions = mentions,
                mentionPickerOpen = false,
                mentionQuery = "",
                showEmoji = false,
                attachmentMenuOpen = false,
                notice = null,
            )
        }
        scheduleDraftSave(newText)
    }

    fun consumeJumpToMessage() {
        _state.update { it.copy(jumpToMessageKey = "") }
    }

    private fun reconcileMentions(text: String, mentions: List<MentionElem>): List<MentionElem> {
        val seen = mutableSetOf<String>()
        return mentions.filter { m ->
            if (m.start < 0 || m.length <= 0 || m.end > text.length) return@filter false
            if (m.isAll) m.userID.isBlank() && text.substring(m.start, m.end) == m.label
            else m.userID.isNotBlank() && text.substring(m.start, m.end) == m.label
        }.sortedBy { it.start }
            .filter { m -> seen.add(if (m.isAll) MentionTypes.ALL_TAG else m.userID) }
            .take(MentionTypes.MAX_COUNT)
            .mapIndexed { index, m -> m.copy(order = index) }
    }

    // ---------------------------------------------------------------------
    // Sticker system (cross-platform catalog, favorites, recents, cache)
    // ---------------------------------------------------------------------

    /**
     * 表情面板加载：先读本机快照（离线立刻可用），再拉服务端刷新并回写快照。
     * 网络失败时保留本机快照，只提示「离线」，绝不清空已下载的表情包。
     */
    fun loadStickerState() {
        viewModelScope.launch {
            _state.update { it.copy(stickerLoading = true, stickerError = null) }
            val snapshot = runCatching { stickerRepo.loadSnapshot() }.getOrNull()
            if (snapshot != null && _state.value.installedStickerPacks.isEmpty() && _state.value.stickerCatalog.isEmpty()) {
                applyStickerSnapshot(snapshot, offline = false, keepCurrentWhenEmpty = true)
            }
            val catalog = runCatching { stickerRepo.listPacks() }.getOrNull()
            val installed = runCatching { stickerRepo.installedPacks() }.getOrNull()
            val favorites = runCatching { stickerRepo.favorites() }.getOrNull()
            val recents = runCatching { stickerRepo.recent() }.getOrNull()
            val cacheBytes = runCatching { stickerRepo.cacheUsageBytes() }.getOrDefault(0L)
            val networkOk = catalog != null || installed != null || favorites != null || recents != null
            val hadLocal = snapshot != null &&
                (snapshot.installed.isNotEmpty() || snapshot.catalog.isNotEmpty() || snapshot.favorites.isNotEmpty())
            if (networkOk) {
                val merged = StickerRepository.StickerSnapshot(
                    catalog = catalog ?: snapshot?.catalog.orEmpty(),
                    installed = installed ?: snapshot?.installed.orEmpty(),
                    favorites = favorites ?: snapshot?.favorites.orEmpty(),
                    recents = recents ?: snapshot?.recents.orEmpty(),
                )
                applyStickerSnapshot(merged, offline = false)
                _state.update { it.copy(stickerCacheBytes = cacheBytes, stickerLoading = false, stickerError = null) }
                runCatching { stickerRepo.saveSnapshot(merged) }
                prefetchInstalledPacks()
            } else {
                _state.update {
                    it.copy(
                        stickerLoading = false,
                        stickerOffline = hadLocal,
                        stickerError = if (hadLocal) null else "表情包服务暂不可用（无网络且本机没有缓存）",
                    )
                }
            }
        }
    }

    private fun applyStickerSnapshot(
        snapshot: StickerRepository.StickerSnapshot,
        offline: Boolean,
        keepCurrentWhenEmpty: Boolean = false,
    ) {
        val current = _state.value
        val catalog = if (keepCurrentWhenEmpty && snapshot.catalog.isEmpty()) current.stickerCatalog else snapshot.catalog
        val installed = if (keepCurrentWhenEmpty && snapshot.installed.isEmpty()) current.installedStickerPacks else snapshot.installed
        val favorites = if (keepCurrentWhenEmpty && snapshot.favorites.isEmpty()) current.stickerFavorites else snapshot.favorites
        val recents = if (keepCurrentWhenEmpty && snapshot.recents.isEmpty()) current.stickerRecents else snapshot.recents
        val active = current.stickerActivePackID.ifBlank {
            installed.firstOrNull()?.packID ?: catalog.firstOrNull()?.packID.orEmpty()
        }
        _state.update {
            it.copy(
                stickerCatalog = catalog,
                installedStickerPacks = installed,
                stickerFavorites = favorites,
                stickerRecents = recents,
                stickerActivePackID = active,
                stickerOffline = offline,
            )
        }
    }

    /** 后台把已安装表情包的原始素材全部落到本机，保证断网也能看、能发。 */
    private fun prefetchInstalledPacks() {
        if (!stickerPrefetchStarted.compareAndSet(false, true)) return
        viewModelScope.launch {
            val packs = _state.value.installedStickerPacks
            packs.forEach { pack ->
                val full = if (pack.stickers.isEmpty()) {
                    runCatching { stickerRepo.packDetail(pack.packID) }.getOrNull() ?: pack
                } else pack
                runCatching { stickerRepo.ensurePackDownloaded(full) }
                val bytes = runCatching { stickerRepo.cacheUsageBytes() }.getOrDefault(0L)
                _state.update { it.copy(stickerCacheBytes = bytes) }
            }
            stickerPrefetchStarted.set(false)
        }
    }

    fun selectStickerTab(tab: String) {
        _state.update { it.copy(stickerTab = tab, stickerError = null) }
        if (tab == "packs" || tab == "recent" || tab == "favorites") {
            viewModelScope.launch { refreshStickerUserState() }
        }
    }

    fun selectStickerPack(packID: String) {
        _state.update { it.copy(stickerActivePackID = packID, stickerTab = "packs") }
        val existing = _state.value.installedStickerPacks.firstOrNull { it.packID == packID }
        if (existing == null || existing.stickers.isEmpty()) {
            viewModelScope.launch {
                runCatching { stickerRepo.packDetail(packID) }.getOrNull()?.let { pack ->
                    _state.update { s ->
                        val exists = s.installedStickerPacks.any { it.packID == packID }
                        s.copy(installedStickerPacks = if (exists) s.installedStickerPacks else s.installedStickerPacks + pack)
                    }
                }
            }
        }
    }

    private suspend fun refreshStickerUserState() {
        var installedNow: List<StickerPack>? = null
        runCatching { stickerRepo.installedPacks() }.getOrNull()?.let { installed ->
            installedNow = installed
            _state.update { it.copy(installedStickerPacks = installed) }
        }
        var favoritesNow: List<StickerFavorite>? = null
        runCatching { stickerRepo.favorites() }.getOrNull()?.let { favs ->
            favoritesNow = favs
            _state.update { it.copy(stickerFavorites = favs) }
        }
        var recentsNow: List<StickerRecent>? = null
        runCatching { stickerRepo.recent() }.getOrNull()?.let { recent ->
            recentsNow = recent
            _state.update { it.copy(stickerRecents = recent) }
        }
        // 任何一次成功都要刷新本机快照，保证下次离线可用；同时清掉「离线」提示
        if (installedNow != null || favoritesNow != null || recentsNow != null) {
            _state.update { it.copy(stickerOffline = false, stickerError = null) }
            val st = _state.value
            runCatching {
                stickerRepo.saveSnapshot(
                    StickerRepository.StickerSnapshot(
                        catalog = st.stickerCatalog,
                        installed = installedNow ?: st.installedStickerPacks,
                        favorites = favoritesNow ?: st.stickerFavorites,
                        recents = recentsNow ?: st.stickerRecents,
                    ),
                )
            }
        }
    }

    fun addStickerPack(packID: String) {
        if (packID.isBlank()) return
        viewModelScope.launch {
            runCatching { stickerRepo.addPack(packID) }
                .onSuccess { pack ->
                    refreshStickerUserState()
                    if (pack != null && pack.stickers.isNotEmpty()) {
                        _state.update { s ->
                            s.copy(
                                installedStickerPacks = s.installedStickerPacks.filterNot { it.packID == packID } + pack,
                                stickerActivePackID = packID,
                                notice = "已添加「${pack.name}」",
                            )
                        }
                        // 立即把整包素材缓存到本机，之后断网也能用
                        prefetchInstalledPacks()
                    } else {
                        _state.update { it.copy(notice = "已添加表情包") }
                        prefetchInstalledPacks()
                    }
                }
                .onFailure { _state.update { s -> s.copy(stickerError = sdk.mapError(it).message) } }
        }
    }

    /** Removing a pack only changes this account's installation; historical messages stay renderable. */
    fun removeStickerPack(packID: String) {
        if (packID.isBlank()) return
        viewModelScope.launch {
            runCatching { stickerRepo.removePack(packID) }
                .onSuccess {
                    _state.update { s ->
                        val next = s.installedStickerPacks.filterNot { it.packID == packID }
                        s.copy(
                            installedStickerPacks = next,
                            stickerActivePackID = if (s.stickerActivePackID == packID) next.firstOrNull()?.packID.orEmpty() else s.stickerActivePackID,
                            notice = "已移除表情包，历史消息仍可正常显示",
                        )
                    }
                }
                .onFailure { _state.update { s -> s.copy(stickerError = sdk.mapError(it).message) } }
        }
    }

    fun moveStickerPack(packID: String, up: Boolean) {
        val current = _state.value.installedStickerPacks.map { it.packID }.toMutableList()
        val idx = current.indexOf(packID)
        val target = if (up) idx - 1 else idx + 1
        if (idx < 0 || target !in current.indices) return
        val tmp = current[idx]; current[idx] = current[target]; current[target] = tmp
        viewModelScope.launch {
            runCatching { stickerRepo.reorderPacks(current) }
                .onSuccess { refreshStickerUserState() }
                .onFailure { _state.update { s -> s.copy(stickerError = sdk.mapError(it).message) } }
        }
    }

    fun toggleStickerFavorite(asset: StickerAsset) {
        val exists = _state.value.stickerFavorites.any { it.asset.assetID == asset.assetID }
        viewModelScope.launch {
            runCatching {
                if (exists) stickerRepo.removeFavorite(asset.assetID) else stickerRepo.addFavorite(asset)
            }.onSuccess {
                refreshStickerUserState()
                _state.update { it.copy(notice = if (exists) "已取消收藏" else "已收藏为表情") }
            }.onFailure { _state.update { s -> s.copy(stickerError = sdk.mapError(it).message) } }
        }
    }

    fun previewSticker(asset: StickerAsset?) {
        _state.update { it.copy(stickerPreview = asset) }
    }

    /** Ensures a sticker asset (original or thumbnail) is cached locally; safe to call repeatedly. */
    fun ensureStickerCached(assetID: String, format: String, thumbnail: Boolean = false, sha256: String = "") {
        if (assetID.isBlank()) return
        val key = stickerKey(assetID, thumbnail)
        if (_state.value.stickerFiles.containsKey(key) || !stickerLoadsInFlight.add(key)) return
        viewModelScope.launch {
            runCatching { stickerRepo.cachedAsset(assetID, format, thumbnail, sha256) }
                .onSuccess { file ->
                    _state.update { s ->
                        s.copy(
                            stickerFiles = s.stickerFiles + (key to file.absolutePath),
                            stickerFailed = s.stickerFailed - key,
                        )
                    }
                }
                .onFailure {
                    _state.update { s ->
                        s.copy(stickerFailed = s.stickerFailed + key)
                    }
                }
            stickerLoadsInFlight.remove(key)
        }
    }

    private fun stickerKey(assetID: String, thumbnail: Boolean): String =
        if (thumbnail) "$assetID|thumb" else assetID

    /**
     * 表情就是一条普通消息：先插入乐观消息并落发件箱，再按网络情况发送。
     * 断网时不会阻止发送，消息停在「发送中/发送失败」并可重发，行为与文字消息一致。
     */
    fun sendSticker(asset: StickerAsset) {
        val s = _state.value
        if (s.groupDissolved) {
            _state.update { it.copy(notice = "群聊已解散，无法发送消息") }
            return
        }
        if (asset.assetID.isBlank()) return
        // 防抖：同一张表情 500ms 内只排一次，避免连点产生重复消息
        val now = System.currentTimeMillis()
        if (now - (lastStickerSentAt[asset.assetID] ?: 0L) < 500L) return
        lastStickerSentAt[asset.assetID] = now
        _state.update { it.copy(stickerSending = it.stickerSending + asset.assetID, error = null, notice = null) }
        enqueueSend(OutgoingPayload.Sticker(asset))
    }

    /**
     * Long-press chat image -> stable personal sticker. The image is re-uploaded through AIM's
     * existing SDK object-storage channel, then registered server-side with a stable assetID.
     * mode: "original_image" (收藏原始图片) or "custom_sticker" (转换为自定义 Sticker).
     */
    fun addChatImageAsSticker(body: MessageBody.Image, mode: String = "custom_sticker") {
        viewModelScope.launch {
            _state.update { it.copy(notice = "正在保存为表情…", error = null) }
            val base = _state.value.mediaBaseUrl
            val rawUrl = MediaUrl.resolve(body.url.ifBlank { body.thumbUrl }, base).ifBlank { body.url }
            val tempFile: File = try {
                val localPath = body.localUri
                if (localPath.isNotBlank() && !localPath.startsWith("http")) {
                    val f = File(localPath.removePrefix("file://"))
                    if (f.exists() && f.length() > 0) f else stickerRepo.downloadRaw(rawUrl, body.name.ifBlank { "image.png" })
                } else {
                    stickerRepo.downloadRaw(rawUrl, body.name.ifBlank { "image.png" })
                }
            } catch (t: Throwable) {
                _state.update { it.copy(notice = "添加表情失败：${sdk.mapError(t).message}") }
                return@launch
            }
            val uploaded = try {
                mediaRepo.upload(Uri.fromFile(tempFile)).getOrThrow()
            } catch (t: Throwable) {
                _state.update { it.copy(notice = "上传表情图片失败：${sdk.mapError(t).message}") }
                return@launch
            } finally {
                if (tempFile.absolutePath.contains("sticker_image")) tempFile.delete()
            }
            val mime = uploaded.mime.lowercase()
            val fmt = when {
                mime.contains("gif") -> "gif"
                mime.contains("webp") -> "webp"
                else -> "png"
            }
            try {
                val asset = stickerRepo.createCustomAsset(
                    url = uploaded.url,
                    format = fmt,
                    altText = if (mode == "original_image") "收藏的图片" else "自定义表情",
                    width = body.width,
                    height = body.height,
                    size = uploaded.size,
                    sourceType = mode,
                )
                stickerRepo.addFavorite(asset)
                refreshStickerUserState()
                _state.update {
                    it.copy(
                        notice = if (mode == "original_image") "已收藏原图到「我的收藏」" else "已转换为自定义表情并收藏",
                        stickerTab = "favorites",
                    )
                }
            } catch (t: Throwable) {
                _state.update { it.copy(notice = "添加表情失败：${sdk.mapError(t).message}") }
            }
        }
    }

    fun clearStickerCache() {
        viewModelScope.launch {
            runCatching { stickerRepo.clearCache() }
                .onSuccess {
                    _state.update { it.copy(stickerFiles = emptyMap(), stickerFailed = emptySet(), stickerCacheBytes = 0L, notice = "已清理当前账号表情缓存") }
                }
                .onFailure { _state.update { s -> s.copy(stickerError = sdk.mapError(it).message) } }
        }
    }

    fun appendEmoji(emoji: String) {
        onInputChange(_state.value.draft + emoji)
    }

    /** 表情面板与加号面板互斥：微信式底栏同一时刻只展开一个 */
    fun toggleEmoji() {
        val opening = !_state.value.showEmoji
        _state.update { it.copy(showEmoji = opening, attachmentMenuOpen = false) }
        // 上次是离线状态（或从未加载成功）时，打开面板顺手重试一次，恢复网络后自动退出离线模式
        if (opening && (_state.value.stickerOffline || _state.value.stickerCatalog.isEmpty())) {
            loadStickerState()
        }
    }

    fun toggleAttachmentMenu() {
        _state.update { it.copy(attachmentMenuOpen = !it.attachmentMenuOpen, showEmoji = false) }
    }

    /** 聚焦输入框 / 切回键盘时收起底部面板 */
    fun closeInputPanels() {
        val s = _state.value
        if (s.showEmoji || s.attachmentMenuOpen) {
            _state.update { it.copy(showEmoji = false, attachmentMenuOpen = false) }
        }
    }
    fun clearNotice() { _state.value = _state.value.copy(notice = null, error = null) }
    fun setReplyMessage(msg: ChatMessage) { _state.value = _state.value.copy(replyTo = msg) }
    fun clearReply() { _state.value = _state.value.copy(replyTo = null) }

    fun send() {
        val s = _state.value
        if (s.groupDissolved) {
            _state.value = s.copy(notice = "群聊已解散，无法发送消息")
            return
        }
        val mentions = if (s.isGroup) reconcileMentions(s.draft, s.draftMentions) else emptyList()
        val text = if (mentions.isNotEmpty()) s.draft.trimEnd() else s.draft.trim()
        if (text.isEmpty()) return
        // 单条文本上限：编译期可配置（core:common 的 BuildConfig.MAX_MESSAGE_CHARS，默认 512）。
        val limit = BuildConfig.MAX_MESSAGE_CHARS
        val count = text.codePointCount(0, text.length)
        if (count > limit) {
            _state.value = s.copy(notice = "单条消息最多 $limit 字，当前已输入 $count 字，请精简后再发送")
            return
        }
        val reply = s.replyTo
        val payload = when {
            mentions.isNotEmpty() && text.codePointCount(0, text.length) <= limit -> OutgoingPayload.AtText(text, mentions, reply)
            reply != null -> OutgoingPayload.Quote(text, reply)
            else -> OutgoingPayload.Text(text)
        }
        mentionTriggerIndex = -1
        _state.value = s.copy(
            draft = "", showEmoji = false, attachmentMenuOpen = false,
            mentionPickerOpen = false, mentionQuery = "", draftMentions = emptyList(),
            replyTo = null, notice = null, error = null,
        )
        draftSaveJob?.cancel()
        draftSaveJob = viewModelScope.launch {
            runCatching { conversationRepo.saveDraft(conversationID, "") }
                .onSuccess { if (_state.value.draft.isEmpty()) lastSavedDraft = "" }
        }
        enqueueSend(payload)
    }

    private fun enqueueSend(payload: OutgoingPayload) {
        val uid = me
        if (uid.isBlank()) {
            _state.update { it.copy(error = "登录状态已失效，请重新登录后再发送") }
            return
        }
        val localId = LOCAL_PREFIX + UUID.randomUUID()
        val optimistic = buildOptimisticMessage(localId, payload)
        pendingPayloads[localId] = payload
        pendingContents[localId] = optimistic.content
        val current = _state.value
        val merged = (current.messages + optimistic)
            .associateBy { it.clientMsgID.ifBlank { it.serverMsgID } }.values
            .sortedBy { it.sendTime }
        _state.value = current.copy(
            messages = merged.toList(), unreadDividerIndex = -1, error = null, notice = null,
            sendErrors = current.sendErrors - localId,
            sendProgress = current.sendProgress - localId,
            retryableIDs = current.retryableIDs + localId,
        )
        outbox.enqueue(
            accountID = uid,
            conversationID = conversationID,
            localID = localId,
            payload = payload,
            optimisticContent = optimistic.content,
            sendTime = optimistic.sendTime,
        )
    }

    fun retrySend(localId: String) {
        val uid = me
        if (uid.isBlank()) return
        val msg = _state.value.messages.firstOrNull { it.clientMsgID == localId } ?: return
        if (msg.status != MessageStatus.FAILED) return
        // 进程重启后内存里的 payload 可能已丢失，此时按消息体重建，避免「点了没反应」
        val payload = pendingPayloads[localId] ?: retryPayloadOf(msg)
        if (payload == null) {
            showNotice("这条消息的本地文件已失效，请重新发送")
            return
        }
        pendingPayloads[localId] = payload
        updateLocalMessage(localId) { it.copy(status = MessageStatus.SENDING) }
        _state.update {
            it.copy(
                sendErrors = it.sendErrors - localId,
                sendProgress = it.sendProgress - localId,
            )
        }
        outbox.enqueue(
            accountID = uid,
            conversationID = conversationID,
            localID = localId,
            payload = payload,
            optimisticContent = pendingContents[localId] ?: msg.content,
            sendTime = msg.sendTime,
        )
    }

    /**
     * 应用重启后 pendingPayloads 只在发件箱条目仍然存在时才会被重建。
     * 兜底：直接按消息体还原可重发的 payload；本地文件类消息若原文件已失效则返回 null。
     */
    private fun retryPayloadOf(msg: ChatMessage): OutgoingPayload? = when (val body = msg.body) {
        is MessageBody.Text -> OutgoingPayload.Text(body.text)
        is MessageBody.AtText -> OutgoingPayload.AtText(body.text, body.mentions)
        is MessageBody.Location -> OutgoingPayload.Location(
            description = body.description,
            longitude = body.longitude,
            latitude = body.latitude,
            name = body.name,
            address = body.address,
            horizontalAccuracy = body.horizontalAccuracy,
            coordinateSystem = body.coordinateSystem,
        )
        is MessageBody.Card -> OutgoingPayload.Card(body.userID, body.nickname, body.faceURL)
        is MessageBody.Sticker -> body.assetID.takeIf { it.isNotBlank() }?.let { assetID ->
            OutgoingPayload.Sticker(
                StickerAsset(
                    assetID = assetID,
                    packID = body.packID,
                    stickerID = body.stickerID,
                    altText = body.altText,
                    format = body.format,
                    thumbnail = body.thumbnail,
                    version = body.version,
                ),
            )
        }
        is MessageBody.Image -> body.localUri.takeIf { it.isNotBlank() }
            ?.let { OutgoingPayload.Image(Uri.parse(it), body.name) }
        is MessageBody.Video -> body.localUri.takeIf { it.isNotBlank() }
            ?.let { OutgoingPayload.Video(Uri.parse(it), body.name) }
        is MessageBody.Voice -> body.localPath.takeIf { it.isNotBlank() }
            ?.let { path -> File(path).takeIf { it.exists() }?.let { OutgoingPayload.Voice(it, body.duration.toLong()) } }
        else -> null
    }

    private fun buildOptimisticMessage(localId: String, payload: OutgoingPayload): ChatMessage {
        val s = _state.value
        val uid = me
        val self = (auth.state.value as? SessionState.SignedIn)?.user
        val (contentType, content) = when (payload) {
            is OutgoingPayload.Text -> ContentTypes.TEXT to payload.text
            is OutgoingPayload.AtText -> {
                val mentionArr = JSONArray()
                val atUser = JSONArray()
                val atInfo = JSONArray()
                payload.mentions.sortedBy { it.order }.forEachIndexed { index, m ->
                    val isAll = m.isAll
                    mentionArr.put(
                        JSONObject()
                            .put("type", m.type)
                            .put("userID", if (isAll) "" else m.userID)
                            .put("displayName", m.displayName)
                            .put("start", m.start)
                            .put("length", m.length)
                            .put("order", index),
                    )
                    atUser.put(if (isAll) MentionTypes.ALL_TAG else m.userID)
                    atInfo.put(
                        JSONObject()
                            .put("atUserID", if (isAll) MentionTypes.ALL_TAG else m.userID)
                            .put("groupNickname", if (isAll) MentionTypes.ALL_NAME else m.displayName),
                    )
                }
                val obj = JSONObject()
                    .put("text", payload.text)
                    .put("mentions", mentionArr)
                    .put("atUserList", atUser)
                    .put("atUsersInfo", atInfo)
                payload.quoted?.let { quoted ->
                    obj.put(
                        "quoteMessage",
                        JSONObject()
                            .put("senderNickname", quoted.senderNickname.ifBlank { quoted.sendID })
                            .put("contentType", quoted.contentType)
                            .put("content", quoted.content),
                    )
                }
                ContentTypes.AT_TEXT to obj.toString()
            }
            is OutgoingPayload.Quote -> {
                val quoted = JSONObject()
                    .put("senderNickname", payload.quoted.senderNickname.ifBlank { payload.quoted.sendID })
                    .put("contentType", payload.quoted.contentType)
                    .put("content", payload.quoted.content)
                ContentTypes.QUOTE to JSONObject().put("text", payload.text).put("quoteMessage", quoted).toString()
            }
            is OutgoingPayload.Image -> ContentTypes.PICTURE to JSONObject()
                .put("fileName", payload.name)
                .put("localUri", payload.uri.toString())
                .toString()
            is OutgoingPayload.Video -> ContentTypes.VIDEO to JSONObject()
                .put("fileName", payload.name)
                .put("localUri", payload.uri.toString())
                .toString()
            is OutgoingPayload.FileAttachment -> ContentTypes.FILE to JSONObject().put("fileName", payload.name).toString()
            is OutgoingPayload.Location -> ContentTypes.LOCATION to JSONObject()
                .put("description", payload.description)
                .put("longitude", payload.longitude)
                .put("latitude", payload.latitude)
                .put("name", payload.name)
                .put("address", payload.address)
                .put("coordinateSystem", payload.coordinateSystem)
                .put("horizontalAccuracy", payload.horizontalAccuracy)
                .put("locationType", "static")
                .toString()
            is OutgoingPayload.Voice -> ContentTypes.VOICE to JSONObject()
                .put("duration", payload.duration)
                .put("localPath", payload.file.absolutePath)
                .toString()
            is OutgoingPayload.Card -> ContentTypes.CARD to JSONObject()
                .put("userID", payload.userID)
                .put("nickname", payload.nickname)
                .put("faceURL", payload.faceURL)
                .toString()
            is OutgoingPayload.Sticker -> ContentTypes.CUSTOM to JSONObject()
                .put("type", "sticker")
                .put(
                    "sticker",
                    StickerPayload(
                        packID = payload.asset.packID,
                        stickerID = payload.asset.stickerID,
                        assetID = payload.asset.assetID,
                        format = payload.asset.format,
                        thumbnail = payload.asset.thumbnail,
                        altText = payload.asset.altText,
                        version = payload.asset.version,
                    ).toJson(),
                )
                .toString()
        }
        return ChatMessage(
            clientMsgID = localId,
            serverMsgID = "",
            sendID = uid,
            recvID = if (s.isGroup) "" else s.peerID,
            groupID = if (s.isGroup) s.peerID else "",
            sessionType = if (s.isGroup) 3 else 1,
            contentType = contentType,
            content = content,
            sendTime = System.currentTimeMillis(),
            status = MessageStatus.SENDING,
            senderNickname = self?.nickname.orEmpty(),
            senderFaceURL = self?.faceURL.orEmpty(),
        )
    }

    private fun updateLocalMessage(localId: String, transform: (ChatMessage) -> ChatMessage) {
        val updated = _state.value.messages.map { if (it.clientMsgID == localId) transform(it) else it }
        _state.value = _state.value.copy(messages = updated)
    }

    private fun replacePendingWithSent(localId: String, sent: ChatMessage) {
        val enriched = mergeLocalMedia(localId, sent)
        pendingContents.remove(localId)
        val current = _state.value
        val withoutPending = current.messages.filterNot { it.clientMsgID == localId }
        val merged = (withoutPending + enriched)
            .associateBy { it.clientMsgID.ifBlank { it.serverMsgID } }.values
            .sortedBy { it.sendTime }
        _state.value = current.copy(
            messages = merged.toList(), unreadDividerIndex = -1,
            sendErrors = current.sendErrors - localId,
            sendProgress = current.sendProgress - localId,
            retryableIDs = current.retryableIDs - localId,
        )
    }

    /** Preserve optimistic local preview/recording fallback when replacing a pending message with the SDK result. */
    private fun mergeLocalMedia(localId: String, sent: ChatMessage): ChatMessage {
        val localContent = pendingContents[localId] ?: return sent
        if (sent.contentType != ContentTypes.PICTURE && sent.contentType != ContentTypes.VOICE && sent.contentType != ContentTypes.VIDEO) return sent
        val local = runCatching { JSONObject(localContent) }.getOrNull() ?: return sent
        val remote = if (sent.content.isBlank()) JSONObject() else runCatching { JSONObject(sent.content) }.getOrNull() ?: JSONObject()
        if (sent.content.isBlank() && localContent.isNotBlank()) {
            // If the SDK callback omitted content, keep local fallback fields; server URL is filled by refreshLatest.
        }
        local.optString("localUri").takeIf { it.isNotBlank() }?.let { if (remote.optString("localUri").isBlank()) remote.put("localUri", it) }
        local.optString("localPath").takeIf { it.isNotBlank() }?.let { if (remote.optString("localPath").isBlank()) remote.put("localPath", it) }
        local.optString("fileName").takeIf { it.isNotBlank() }?.let { if (remote.optString("fileName").isBlank()) remote.put("fileName", it) }
        val localDur = local.optLong("duration", 0L)
        if (remote.optLong("duration", 0L) <= 0L && localDur > 0L) remote.put("duration", localDur)
        val content = when {
            remote.length() > 0 && sent.content.isNotBlank() -> remote.toString()
            sent.content.isNotBlank() -> sent.content
            else -> local.toString()
        }
        return sent.copy(content = content)
    }

    private fun mergeServerMessage(existing: ChatMessage, server: ChatMessage): ChatMessage {
        if (existing.isRevoked && !server.isRevoked) return existing
        val serverHasUrl = when (val b = MessageContent.decode(server)) {
            is MessageBody.Image -> b.url.isNotBlank()
            is MessageBody.Voice -> b.url.isNotBlank()
            is MessageBody.Video -> b.url.isNotBlank()
            else -> server.content.isNotBlank()
        }
        if (!serverHasUrl) return existing
        val local = runCatching { JSONObject(existing.content) }.getOrNull()
        val remote = runCatching { JSONObject(server.content) }.getOrNull() ?: JSONObject()
        if (local != null) {
            listOf("localUri", "localPath", "duration").forEach { key ->
                if (key == "duration") {
                    val d = local.optLong("duration", 0L)
                    if (remote.optLong("duration", 0L) <= 0L && d > 0L) remote.put("duration", d)
                } else {
                    val v = local.optString(key)
                    if (v.isNotBlank() && remote.optString(key).isBlank()) remote.put(key, v)
                }
            }
        }
        return server.copy(content = if (remote.length() > 0 && server.content.isNotBlank()) remote.toString() else server.content)
    }

    /**
 * 相册/文件选择后的媒体处理。
 * @param confirm true 时先进入聊天页确认弹窗；false 表示调用方（相机拍摄预览页）已经让用户确认过，
 *                校验通过后直接发送。
 */
fun onMediaPicked(uri: Uri?, name: String = "", kind: String = "image", confirm: Boolean = true) {
        if (uri == null) return
        val displayName = name.ifBlank { uri.lastPathSegment ?: "已选择文件" }
        val size = queryMediaSize(uri)
        if (size > MAX_SEND_FILE_BYTES) {
            _state.update {
                it.copy(
                    pendingMediaUri = null,
                    pendingMediaName = "",
                    pendingMediaKind = "",
                    attachmentMenuOpen = false,
                    notice = "${if (kind == "file") "文件" else "媒体文件"}不能超过 50MB（当前 ${AimFormat.size(size)}）",
                )
            }
            return
        }
        if (!confirm) {
            _state.value = _state.value.copy(
                pendingMediaUri = null,
                pendingMediaName = "",
                pendingMediaKind = "",
                attachmentMenuOpen = false,
                error = null,
                notice = null,
            )
            val payload = when (kind) {
                "video" -> OutgoingPayload.Video(uri, displayName)
                "file" -> OutgoingPayload.FileAttachment(uri, displayName)
                else -> OutgoingPayload.Image(uri, displayName)
            }
            enqueueSend(payload)
            return
        }
        _state.value = _state.value.copy(
            pendingMediaUri = uri,
            pendingMediaName = displayName,
            pendingMediaKind = kind,
            attachmentMenuOpen = false,
            notice = null,
        )
    }

    private fun queryMediaSize(uri: Uri): Long {
        if (uri.scheme == "file") return uri.path?.let { runCatching { File(it).length() }.getOrDefault(0L) } ?: 0L
        var size = -1L
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) size = c.getLong(c.getColumnIndex(OpenableColumns.SIZE))
            }
        }
        if (size < 0) runCatching {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { size = it.length }
        }
        return size.coerceAtLeast(0L)
    }

    fun clearPendingMedia() {
        _state.value = _state.value.copy(pendingMediaUri = null, pendingMediaName = "", pendingMediaKind = "")
    }

    fun sendPendingMedia() {
        val s = _state.value
        val uri = s.pendingMediaUri ?: return
        val kind = s.pendingMediaKind
        val name = s.pendingMediaName
        val size = queryMediaSize(uri)
        if (size > MAX_SEND_FILE_BYTES) {
            _state.value = s.copy(
                pendingMediaUri = null,
                pendingMediaName = "",
                pendingMediaKind = "",
                error = "${if (kind == "file") "文件" else "媒体文件"}不能超过 50MB（当前 ${AimFormat.size(size)}）",
                notice = null,
            )
            return
        }
        _state.value = s.copy(pendingMediaUri = null, pendingMediaName = "", pendingMediaKind = "", error = null, notice = null)
        val payload = when (kind) {
            "video" -> OutgoingPayload.Video(uri, name)
            "file" -> OutgoingPayload.FileAttachment(uri, name)
            else -> OutgoingPayload.Image(uri, name)
        }
        enqueueSend(payload)
    }

    fun sendLocation(description: String, longitude: Double, latitude: Double) {
        _state.value = _state.value.copy(attachmentMenuOpen = false, error = null, notice = null)
        enqueueSend(OutgoingPayload.Location(description.trim().ifBlank { "位置" }, longitude, latitude))
    }

    /**
     * 发送设备真实定位到的位置。坐标原样透传（WGS84），不在这里做任何坐标系换算。
     */
    fun sendCurrentLocation(fix: LocationFix) {
        _state.value = _state.value.copy(attachmentMenuOpen = false, error = null, notice = null)
        enqueueSend(
            OutgoingPayload.Location(
                description = fix.displayDescription,
                longitude = fix.longitude,
                latitude = fix.latitude,
                name = fix.name,
                address = fix.address,
                horizontalAccuracy = fix.accuracyMeters,
                coordinateSystem = "WGS84",
            ),
        )
    }

    /** 名片：选择一位好友后发送，对方点开可按 userID 添加好友 */
    fun loadFriends() {
        if (_state.value.loadingFriends) return
        _state.update { it.copy(loadingFriends = true) }
        viewModelScope.launch {
            runCatching { contactsRepo.refresh() }
            val list = contactsRepo.state.value.friends.sortedBy { it.displayName }
            _state.update { it.copy(friends = list, loadingFriends = false) }
        }
    }

    fun sendCard(userID: String, nickname: String, faceURL: String) {
        if (userID.isBlank()) {
            _state.update { it.copy(error = "名片用户不存在") }
            return
        }
        _state.update { it.copy(attachmentMenuOpen = false, error = null, notice = null) }
        enqueueSend(OutgoingPayload.Card(userID.trim(), nickname.trim().ifBlank { userID.trim() }, faceURL.trim()))
    }

    // ---- 聊天内查找聊天记录（微信：聊天页 → 查找聊天记录） ----

    fun openSearch() {
        _state.update { it.copy(searchOpen = true, searchQuery = "", searchResults = emptyList(), searchFilter = com.aim.core.sdk.HistoryFilter.ALL) }
        runSearch("", com.aim.core.sdk.HistoryFilter.ALL)
    }

    fun closeSearch() {
        _state.update { it.copy(searchOpen = false, searchResults = emptyList(), searching = false) }
    }

    fun setSearchQuery(text: String) {
        _state.update { it.copy(searchQuery = text) }
        runSearch(text, _state.value.searchFilter)
    }

    fun setSearchFilter(filter: com.aim.core.sdk.HistoryFilter) {
        _state.update { it.copy(searchFilter = filter) }
        runSearch(_state.value.searchQuery, filter)
    }

    private fun runSearch(query: String, filter: com.aim.core.sdk.HistoryFilter) {
        viewModelScope.launch {
            _state.update { it.copy(searching = true) }
            val result = runCatching { messageRepo.searchHistory(conversationID, query, filter) }
            _state.update {
                it.copy(
                    searching = false,
                    searchResults = result.getOrDefault(emptyList()),
                    searchScannedAll = result.isSuccess,
                )
            }
            result.onFailure { t -> _state.update { it.copy(error = "查找失败：${sdk.mapError(t).message}") } }
        }
    }

    // ---- 转发（微信：多选 → 逐条转发 / 图片预览 → 转发） ----

    fun loadForwardTargets() {
        if (_state.value.loadingForwardTargets) return
        _state.update { it.copy(loadingForwardTargets = true) }
        viewModelScope.launch {
            runCatching { conversationRepo.refresh() }
            val list = conversationRepo.state.value.items.filter { it.conversationID != conversationID }
            _state.update { it.copy(forwardTargets = list, loadingForwardTargets = false) }
        }
    }

    /** 长按菜单「转发」：转发单条消息（当前仅支持文本类内容）。 */
    fun forwardMessage(message: ChatMessage, targetConversationID: String) {
        val text = decodedTextOf(message).orEmpty()
        if (text.isBlank()) {
            _state.update { it.copy(error = "该消息暂不支持转发（当前仅支持文本类消息）") }
            return
        }
        viewModelScope.launch {
            runCatching { messageRepo.sendText(targetConversationID, text) }
                .onSuccess {
                    runCatching { conversationRepo.refresh() }
                    _state.update { s -> s.copy(notice = "已转发") }
                }
                .onFailure { t -> _state.update { s -> s.copy(error = "转发失败：${sdk.mapError(t).message}") } }
        }
    }

    /** 逐条转发选中消息中的文本类内容；图片/视频/文件受协议限制暂不转发。 */
    fun forwardSelected(targetConversationID: String) {
        val st = _state.value
        val messages = st.messages.filter { (it.clientMsgID.ifBlank { it.serverMsgID }) in st.selectedIDs }
        if (messages.isEmpty()) {
            _state.update { it.copy(error = "请先选择要转发的消息") }
            return
        }
        val texts = messages.mapNotNull { decodedTextOf(it) }.filter { it.isNotBlank() }
        val skipped = messages.size - texts.size
        if (texts.isEmpty()) {
            _state.update { it.copy(error = "选中的消息暂不支持转发（当前仅支持文本类消息）") }
            return
        }
        viewModelScope.launch {
            var failed = 0
            texts.forEach { text ->
                runCatching { messageRepo.sendText(targetConversationID, text) }.onFailure { failed++ }
            }
            runCatching { conversationRepo.refresh() }
            _state.update {
                it.copy(
                    selectionMode = false, selectedIDs = emptySet(),
                    notice = buildString {
                        append("已转发 ${texts.size} 条消息")
                        if (skipped > 0) append("，${skipped} 条非文本消息未转发")
                        if (failed > 0) append("，${failed} 条失败")
                    },
                )
            }
        }
    }

    /** 图片预览里的「转发」：把图片下载到缓存后按图片消息发送到目标会话。 */
    fun forwardImage(imageUrl: String, fileName: String, targetConversationID: String) {
        if (imageUrl.isBlank()) {
            _state.update { it.copy(error = "图片地址不可用，无法转发") }
            return
        }
        viewModelScope.launch {
            val local = runCatching { downloadToCache(imageUrl, fileName) }.getOrNull()
            if (local == null) {
                _state.update { it.copy(error = "图片下载失败，无法转发") }
                return@launch
            }
            runCatching { messageRepo.sendImage(targetConversationID, android.net.Uri.fromFile(java.io.File(local)), fileName) }
                .onSuccess {
                    runCatching { conversationRepo.refresh() }
                    _state.update { s -> s.copy(notice = "图片已转发") }
                }
                .onFailure { t -> _state.update { s -> s.copy(error = "转发失败：${sdk.mapError(t).message}") } }
        }
    }

    private suspend fun downloadToCache(url: String, fileName: String): String? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val resolved = com.aim.core.common.MediaUrl.resolve(url, _state.value.mediaBaseUrl)
        if (resolved.isBlank()) return@withContext null
        val dir = java.io.File(context.cacheDir, "forward").apply { mkdirs() }
        val safe = fileName.ifBlank { "image_${System.currentTimeMillis()}.jpg" }
            .replace(Regex("[^A-Za-z0-9._\\-\\u4e00-\\u9fff]"), "_")
        val target = java.io.File(dir, safe)
        runCatching {
            val conn = com.aim.core.common.AimTls.openConnection(context, resolved)
            conn.connectTimeout = 15_000
            conn.readTimeout = 20_000
            conn.getInputStream().use { input -> target.outputStream().use { input.copyTo(it) } }
        }.getOrNull() ?: return@withContext null
        if (target.length() <= 0L) null else target.absolutePath
    }

    fun selectedDecodedTexts(): List<String> = _state.value.messages
        .filter { (it.clientMsgID.ifBlank { it.serverMsgID }) in _state.value.selectedIDs }
        .mapNotNull { decodedTextOf(it) }

    private fun decodedTextOf(msg: ChatMessage): String? = when (val body = MessageContent.decode(msg)) {
        is MessageBody.Text -> body.text
        is MessageBody.AtText -> body.text
        is MessageBody.Quote -> body.text
        is MessageBody.Location -> body.description
        is MessageBody.Card -> "[名片] ${body.nickname}"
        is MessageBody.File -> "[文件] ${body.name}"
        else -> null
    }

    // ---- 聊天背景（微信：聊天页 → 设置聊天背景） ----

    fun setChatBackground(index: Int) {
        val uid = me
        viewModelScope.launch {
            runCatching { if (uid.isNotBlank()) settings.setChatBackground(uid, conversationID, index) }
        }
    }

    fun toggleMuted() {        val target = !_state.value.muted
        _state.value = _state.value.copy(muted = target, error = null)
        viewModelScope.launch {
            runCatching { conversationRepo.setMuted(conversationID, target) }
                .onFailure { t ->
                    _state.update { it.copy(muted = !target, error = "设置免打扰失败：${sdk.mapError(t).message}") }
                }
        }
    }

    fun togglePinned() {
        val target = !_state.value.isPinned
        _state.value = _state.value.copy(isPinned = target, error = null)
        viewModelScope.launch {
            runCatching { conversationRepo.setPinned(conversationID, target) }
                .onFailure { t ->
                    _state.update { it.copy(isPinned = !target, error = "设置置顶失败：${sdk.mapError(t).message}") }
                }
        }
    }

    /** Clears only local SDK history for this conversation; server history is untouched. */
    fun clearLocalHistory() {
        viewModelScope.launch {
            runCatching { conversationRepo.clearHistory(conversationID) }
                .onSuccess {
                    val uid = me
                    if (uid.isNotBlank()) outbox.clearAndAwait(uid, conversationID)
                    pendingPayloads.clear()
                    pendingContents.clear()
                    oldestLoadedCursor = ""
                    _state.update {
                        it.copy(
                            messages = emptyList(), unreadDividerIndex = -1, isEnd = true,
                            selectedIDs = emptySet(), selectionMode = false,
                            sendErrors = emptyMap(), sendProgress = emptyMap(), retryableIDs = emptySet(),
                            notice = "已清空本机聊天记录",
                        )
                    }
                }
                .onFailure { t -> _state.update { it.copy(error = "清空记录失败：${sdk.mapError(t).message}") } }
        }
    }

    fun toggleVoiceInputMode() {
        // 切到「按住说话」时收起表情/加号面板，保持与微信一致的单一底部状态
        _state.update { it.copy(voiceInputMode = !it.voiceInputMode, showEmoji = false, attachmentMenuOpen = false) }
    }

    fun setRecordingWillCancel(cancel: Boolean) {
        if (_state.value.recording && _state.value.recordingWillCancel != cancel) {
            _state.update { it.copy(recordingWillCancel = cancel) }
        }
    }

    /** Starts recording from a long-press gesture. Returns false when permission is missing or mic fails. */
    fun startVoiceRecording(): Boolean {
        if (_state.value.recording) return true
        val granted = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            _state.value = _state.value.copy(error = "请先授予录音权限", permissionRequest = "microphone")
            return false
        }
        val started = runCatching {
            val dir = File(context.filesDir, "aim_voice").apply { mkdirs() }
            val cutoff = System.currentTimeMillis() - 7L * 24 * 3600 * 1000
            dir.listFiles()?.forEach { f ->
                if (f.isFile && f.lastModified() < cutoff) runCatching { f.delete() }
            }
            val file = File(dir, "voice_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}.m4a")
            @Suppress("DEPRECATION")
            val rec = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context) else MediaRecorder()
            rec.setAudioSource(MediaRecorder.AudioSource.MIC)
            rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            rec.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            rec.setAudioEncodingBitRate(64_000)
            rec.setAudioSamplingRate(44_100)
            rec.setOutputFile(file.absolutePath)
            rec.prepare()
            rec.start()
            recorder = rec
            recordingFile = file
            recordingStartedAt = SystemClock.elapsedRealtime()
            _state.update {
                it.copy(
                    recording = true, recordingSeconds = 0, recordingWillCancel = false,
                    attachmentMenuOpen = false, error = null, notice = null,
                )
            }
            recordingTimer?.cancel()
            recordingTimer = viewModelScope.launch {
                while (_state.value.recording) {
                    delay(100)
                    val elapsed = SystemClock.elapsedRealtime() - recordingStartedAt
                    val sec = (elapsed / 1000L).toInt()
                    if (sec != _state.value.recordingSeconds) _state.update { it.copy(recordingSeconds = sec) }
                    if (elapsed >= MAX_VOICE_MS) {
                        stopVoiceRecording(send = true)
                        break
                    }
                }
            }
            true
        }.getOrElse { t ->
            runCatching { recorder?.release() }
            recorder = null
            recordingFile?.delete()
            recordingFile = null
            recordingTimer?.cancel()
            recordingTimer = null
            _state.update { it.copy(recording = false, recordingSeconds = 0, recordingWillCancel = false, error = "无法开始录音：${t.message ?: "麦克风不可用"}") }
            false
        }
        return started
    }

    fun stopVoiceRecording(send: Boolean) {
        if (!_state.value.recording) return
        val file = recordingFile
        val elapsed = (SystemClock.elapsedRealtime() - recordingStartedAt).coerceAtLeast(0L)
        val willCancel = _state.value.recordingWillCancel || !send
        recordingTimer?.cancel()
        recordingTimer = null
        runCatching { recorder?.stop() }
        runCatching { recorder?.release() }
        recorder = null
        recordingFile = null
        _state.update { it.copy(recording = false, recordingSeconds = 0, recordingWillCancel = false) }
        if (willCancel) {
            file?.delete()
            return
        }
        if (elapsed < MIN_VOICE_MS) {
            file?.delete()
            _state.update { it.copy(notice = "说话时间太短") }
            return
        }
        if (file == null || !file.exists() || file.length() < 128L) {
            file?.delete()
            _state.update { it.copy(error = "录音失败，请重试") }
            return
        }
        val seconds = ((elapsed + 500L) / 1000L).coerceAtLeast(1L)
        enqueueSend(OutgoingPayload.Voice(file, seconds))
    }

    fun cancelVoiceRecording() {
        if (_state.value.recording) {
            recordingTimer?.cancel()
            recordingTimer = null
            runCatching { recorder?.stop() }
            runCatching { recorder?.release() }
            recorder = null
            recordingFile?.delete()
            recordingFile = null
            _state.update { it.copy(recording = false, recordingSeconds = 0, recordingWillCancel = false) }
        }
    }

    override fun onCleared() {
        cancelVoiceRecording()
        // Persist the latest draft even when the user backs out inside the 250 ms debounce window.
        val draft = _state.value.draft
        if (draft != lastSavedDraft) {
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                runCatching { conversationRepo.saveDraft(conversationID, draft) }
            }
        }
        super.onCleared()
    }

    fun toggleSelection(msg: ChatMessage) {
        val id = msg.clientMsgID.ifBlank { msg.serverMsgID }
        val s = _state.value
        val selected = if (id in s.selectedIDs) s.selectedIDs - id else s.selectedIDs + id
        _state.value = s.copy(selectionMode = selected.isNotEmpty(), selectedIDs = selected)
    }

    fun enterSelection(msg: ChatMessage) {
        val id = msg.clientMsgID.ifBlank { msg.serverMsgID }
        _state.value = _state.value.copy(selectionMode = true, selectedIDs = setOf(id))
    }

    fun exitSelection() { _state.value = _state.value.copy(selectionMode = false, selectedIDs = emptySet()) }

    fun showNotice(text: String) { _state.value = _state.value.copy(notice = text) }

    fun selectedText(): String = _state.value.messages
        .filter { val id = it.clientMsgID.ifBlank { it.serverMsgID }; id in _state.value.selectedIDs }
        .sortedBy { it.sendTime }
        .mapNotNull {
            val body = it.body
            when (body) {
                is MessageBody.Text -> body.text
                is MessageBody.AtText -> body.text
                else -> it.preview.takeIf { p -> p.startsWith("[") == false }
            }
        }
        .joinToString("\n")

    fun messageBody(msg: ChatMessage): MessageBody = MessageContent.decode(msg)
    fun currentUserID(): String = sdk.currentUserID()

    fun downloadFile(url: String, name: String, mime: String) {
        val resolved = MediaUrl.resolve(url, _state.value.mediaBaseUrl)
        if (resolved.isBlank()) {
            _state.update { it.copy(error = "文件地址不可用") }
            return
        }
        // 已经缓存过就直接从本地复制过去，不再走一次网络（断网也能「下载」）
        val cached = com.aim.feature.chat.media.MediaDiskCache.cached(context, resolved)
        if (cached != null) {
            viewModelScope.launch {
                val where = runCatching {
                    com.aim.feature.chat.media.MediaSaver.saveFile(context, cached, name, mime)
                }.getOrNull()
                _state.update {
                    it.copy(
                        notice = if (where != null) "已保存：$name" else null,
                        error = if (where == null) "保存文件失败" else it.error,
                    )
                }
            }
            return
        }
        runCatching { mediaRepo.enqueueSystemDownload(resolved, name, mime) }
            .onSuccess { _state.value = _state.value.copy(notice = "正在下载文件：$name") }
            .onFailure { _state.value = _state.value.copy(error = sdk.mapError(it).message) }
    }

    fun requestPermission(kind: String) {
        _state.update { it.copy(permissionRequest = kind) }
    }

    fun consumePermissionRequest() {
        _state.update { it.copy(permissionRequest = null) }
    }

    /**
     * Keeps send failures readable inside a bubble: network/upload errors often carry full
     * presigned URLs and low-level dial messages that wrap badly and leak internal addresses.
     */
    internal fun friendlySendFailureMessage(t: Throwable): String = outbox.friendlySendFailureMessage(t)

    private companion object {
        const val LOCAL_PREFIX = "local_"
        const val MIN_VOICE_MS = 1000L
        const val MAX_VOICE_MS = 60_000L
        /** 单文件发送上限：50MB（与产品/微信一致） */
        const val MAX_SEND_FILE_BYTES = 50L * 1024L * 1024L

        /** 服务端 constant.GroupStatusDismissed：群已解散 */
        const val GROUP_STATUS_DISMISSED = 2
    }
}