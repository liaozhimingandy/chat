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
import com.aim.core.model.MessageBody
import com.aim.core.model.MessageContent
import com.aim.core.model.MessageRevokePolicy
import com.aim.core.model.MessageStatus
import com.aim.core.model.OutboxEntry
import com.aim.core.sdk.AimSdkManager
import com.aim.core.sdk.AuthRepository
import com.aim.core.sdk.ContactRepository
import com.aim.core.sdk.ConversationRepository
import com.aim.core.sdk.MediaRepository
import com.aim.core.sdk.MessageRepository
import com.aim.core.sdk.SessionState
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
                        val relevant = pendingContents.containsKey(result.localID) ||
                            _state.value.messages.any { it.clientMsgID == result.localID }
                        if (!relevant) return@collect
                        pendingPayloads.remove(result.localID)
                        replacePendingWithSent(result.localID, result.message)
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
                        val exists = pendingPayloads[result.localID] != null ||
                            _state.value.messages.any { it.clientMsgID == result.localID }
                        if (!exists) return@collect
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
            runCatching {
                conversationRepo.refresh()
                conversationRepo.state.value.items.firstOrNull { it.conversationID == conversationID }
            }.getOrNull()?.let { item ->
                initialUnread = item.unreadCount
                savedDraft = item.draft
                muted = item.muted
                pinned = item.isPinned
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
            val messages = page.messages
            oldestLoadedCursor = page.nextCursor
            val divider = if (initialUnread > 0) (messages.size - initialUnread).coerceAtLeast(0) else -1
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
            ) }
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
        if (entry.kind != "text" && entry.kind != "quote" && entry.kind != "location") return false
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
        "quote" -> ContentTypes.QUOTE
        "image" -> ContentTypes.PICTURE
        "video" -> ContentTypes.VIDEO
        "file" -> ContentTypes.FILE
        "location" -> ContentTypes.LOCATION
        "card" -> ContentTypes.CARD
        "voice" -> ContentTypes.VOICE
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
        "quote" -> entry.quoted?.let { OutgoingPayload.Quote(entry.text, it) }
        "image" -> entry.uri.takeIf { it.isNotBlank() }?.let { OutgoingPayload.Image(Uri.parse(it), entry.fileName) }
        "video" -> entry.uri.takeIf { it.isNotBlank() }?.let { OutgoingPayload.Video(Uri.parse(it), entry.fileName) }
        "file" -> entry.uri.takeIf { it.isNotBlank() }?.let { OutgoingPayload.FileAttachment(Uri.parse(it), entry.fileName) }
        "location" -> OutgoingPayload.Location(entry.text, entry.longitude, entry.latitude)
        "card" -> runCatching {
            val o = JSONObject(entry.content)
            OutgoingPayload.Card(o.optString("userID"), o.optString("nickname"), o.optString("faceURL"))
        }.getOrNull()?.takeIf { it.userID.isNotBlank() }
        "voice" -> if (entry.localPath.isNotBlank()) OutgoingPayload.Voice(File(entry.localPath), entry.duration) else null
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
                    messages = mergedList.toList(), unreadDividerIndex = -1, sendErrors = sendErrors,
                    retryableIDs = _state.value.retryableIDs - localId,
                )
                return
            }
        }
        val enriched = if (msg.sendID == me) mergeLocalMedia(msg.clientMsgID.ifBlank { msg.serverMsgID }, msg) else msg
        val merged = (messages + enriched)
            .associateBy { it.clientMsgID.ifBlank { it.serverMsgID } }.values
            .sortedBy { it.sendTime }
        _state.value = _state.value.copy(
            messages = merged.toList(), unreadDividerIndex = -1, sendErrors = sendErrors,
        )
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
            _state.value = _state.value.copy(messages = merged.toList(), error = null)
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
                    _state.value = _state.value.copy(messages = merged.toList(), isEnd = page.isEnd, loadingMore = false)
                }
                .onFailure {
                    _state.value = _state.value.copy(loadingMore = false, error = sdk.mapError(it).message)
                }
        }
    }

    fun onInputChange(text: String) {
        _state.value = _state.value.copy(draft = text, notice = null)
        draftSaveJob?.cancel()
        draftSaveJob = viewModelScope.launch {
            delay(250)
            runCatching { conversationRepo.saveDraft(conversationID, text) }
                .onSuccess { if (_state.value.draft == text) lastSavedDraft = text }
        }
    }

    fun appendEmoji(emoji: String) {
        onInputChange(_state.value.draft + emoji)
    }

    /** 表情面板与加号面板互斥：微信式底栏同一时刻只展开一个 */
    fun toggleEmoji() {
        _state.update { it.copy(showEmoji = !it.showEmoji, attachmentMenuOpen = false) }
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
        val text = s.draft.trim()
        if (text.isEmpty()) return
        // 单条文本上限：编译期可配置（core:common 的 BuildConfig.MAX_MESSAGE_CHARS，默认 512）。
        val limit = BuildConfig.MAX_MESSAGE_CHARS
        val count = text.codePointCount(0, text.length)
        if (count > limit) {
            _state.value = s.copy(notice = "单条消息最多 $limit 字，当前已输入 $count 字，请精简后再发送")
            return
        }
        val reply = s.replyTo
        val payload = if (reply != null) OutgoingPayload.Quote(text, reply) else OutgoingPayload.Text(text)
        _state.value = s.copy(draft = "", showEmoji = false, attachmentMenuOpen = false, replyTo = null, notice = null, error = null)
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
        val payload = pendingPayloads[localId] ?: return
        val msg = _state.value.messages.firstOrNull { it.clientMsgID == localId } ?: return
        if (msg.status != MessageStatus.FAILED) return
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

    private fun buildOptimisticMessage(localId: String, payload: OutgoingPayload): ChatMessage {
        val s = _state.value
        val uid = me
        val self = (auth.state.value as? SessionState.SignedIn)?.user
        val (contentType, content) = when (payload) {
            is OutgoingPayload.Text -> ContentTypes.TEXT to payload.text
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
                .put("description", payload.description).put("longitude", payload.longitude).put("latitude", payload.latitude).toString()
            is OutgoingPayload.Voice -> ContentTypes.VOICE to JSONObject()
                .put("duration", payload.duration)
                .put("localPath", payload.file.absolutePath)
                .toString()
            is OutgoingPayload.Card -> ContentTypes.CARD to JSONObject()
                .put("userID", payload.userID)
                .put("nickname", payload.nickname)
                .put("faceURL", payload.faceURL)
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
            val conn = java.net.URL(resolved).openConnection()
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
        .mapNotNull { (it.body as? MessageBody.Text)?.text ?: it.preview.takeIf { p -> p.startsWith("[") == false } }
        .joinToString("\n")

    fun messageBody(msg: ChatMessage): MessageBody = MessageContent.decode(msg)
    fun currentUserID(): String = sdk.currentUserID()

    fun downloadFile(url: String, name: String, mime: String) {
        val resolved = MediaUrl.resolve(url, _state.value.mediaBaseUrl)
        if (resolved.isBlank()) {
            _state.update { it.copy(error = "文件地址不可用") }
            return
        }
        runCatching { mediaRepo.enqueueSystemDownload(resolved, name, mime) }
            .onSuccess { _state.value = _state.value.copy(notice = "已加入系统下载队列：$name") }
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