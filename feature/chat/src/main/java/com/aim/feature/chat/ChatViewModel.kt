package com.aim.feature.chat

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aim.core.common.AimError
import com.aim.core.model.CapabilityNotes
import com.aim.core.model.ChatMessage
import com.aim.core.model.ConversationIds
import com.aim.core.model.MessageBody
import com.aim.core.model.MessageContent
import com.aim.core.model.MessageStatus
import com.aim.core.sdk.AimHttpApi
import com.aim.core.sdk.AimSdkManager
import com.aim.core.sdk.ConversationRepository
import com.aim.core.sdk.MediaRepository
import com.aim.core.sdk.MessageRepository
import com.aim.core.storage.SettingsStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

data class ChatUiState(
    val conversationID: String = "",
    val isGroup: Boolean = false,
    val peerID: String = "",
    val title: String = "",
    val faceURL: String = "",
    val isMineOwner: Boolean = false,
    val messages: List<ChatMessage> = emptyList(),
    val loading: Boolean = true,
    val loadingMore: Boolean = false,
    val isEnd: Boolean = false,
    val sending: Boolean = false,
    val draft: String = "",
    val error: String? = null,
    val notice: String? = null,
    val unreadDividerIndex: Int = -1,
    val selectionMode: Boolean = false,
    val selectedIDs: Set<String> = emptySet(),
    val showEmoji: Boolean = false,
    val pendingMediaUri: Uri? = null,
    val pendingMediaName: String = "",
    val pendingUploadResult: String? = null,
    val uploading: Boolean = false,
    val uploadingProgress: String = "",
    val attachmentMenuOpen: Boolean = false,
)

@HiltViewModel
class ChatViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val sdk: AimSdkManager,
    private val messageRepo: MessageRepository,
    private val conversationRepo: ConversationRepository,
    private val mediaRepo: MediaRepository,
    private val api: AimHttpApi,
    private val settings: SettingsStore,
) : ViewModel() {
    private val conversationID: String = savedStateHandle.get<String>("conversationID").orEmpty()
    private val _state = MutableStateFlow(ChatUiState(conversationID = conversationID, isGroup = ConversationIds.isGroup(conversationID)))
    val state: StateFlow<ChatUiState> = _state.asStateFlow()

    private val me: String get() = sdk.currentUserID()
    private var draftSaveJob: Job? = null
    private var oldestLoadedCursor: String = ""

    init {
        viewModelScope.launch { loadInfoAndHistory() }
        viewModelScope.launch {
            sdk.signals.collect { signal ->
                if (signal.type == "im.message.new" || signal.type == "im.message.offline") {
                    delay(350)
                    refreshLatest()
                }
            }
        }
        viewModelScope.launch {
            val uid = me
            if (uid.isNotBlank()) {
                val saved = settings.drafts(uid).first()[conversationID].orEmpty()
                if (_state.value.draft.isBlank()) _state.value = _state.value.copy(draft = saved)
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
            if (isGroup) {
                val g = runCatching { api.getGroupsInfo(listOf(peer)).firstOrNull() }.getOrNull()
                title = g?.groupName?.ifBlank { peer } ?: peer
                face = g?.faceURL.orEmpty()
            } else {
                val u = runCatching { api.getUsersInfo(listOf(peer)).firstOrNull() }.getOrNull()
                title = u?.nickname?.ifBlank { peer } ?: peer
                face = u?.faceURL.orEmpty()
            }
            val initialUnread = runCatching {
                conversationRepo.refresh()
                conversationRepo.state.value.items.firstOrNull { it.conversationID == conversationID }?.unreadCount ?: 0
            }.getOrDefault(0)
            val page = messageRepo.loadHistory(conversationID, "", 30)
            oldestLoadedCursor = page.nextCursor
            val divider = if (initialUnread > 0) (page.messages.size - initialUnread).coerceAtLeast(0) else -1
            _state.value = _state.value.copy(
                isGroup = isGroup, peerID = peer, title = title, faceURL = face,
                messages = page.messages, loading = false, isEnd = page.isEnd, unreadDividerIndex = divider,
            )
            runCatching { conversationRepo.markRead(conversationID) }
        } catch (e: Throwable) {
            _state.value = _state.value.copy(loading = false, error = sdk.mapError(e).message)
        }
    }

    private suspend fun refreshLatest() {
        if (_state.value.loading) return
        runCatching {
            val page = messageRepo.loadHistory(conversationID, "", 30)
            val merged = (page.messages + _state.value.messages)
                .associateBy { it.clientMsgID.ifBlank { it.serverMsgID } }.values
                .sortedBy { it.sendTime }
            _state.value = _state.value.copy(messages = merged, error = null)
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
                    _state.value = _state.value.copy(messages = merged, isEnd = page.isEnd, loadingMore = false)
                }
                .onFailure {
                    _state.value = _state.value.copy(loadingMore = false, error = sdk.mapError(it).message)
                }
        }
    }

    fun onInputChange(text: String) {
        val isGroup = _state.value.isGroup
        if (isGroup) return
        _state.value = _state.value.copy(draft = text, notice = null)
        draftSaveJob?.cancel()
        draftSaveJob = viewModelScope.launch {
            delay(250)
            runCatching { conversationRepo.saveDraft(conversationID, text) }
        }
    }

    fun appendEmoji(emoji: String) {
        if (_state.value.isGroup) return
        onInputChange(_state.value.draft + emoji)
    }

    fun toggleEmoji() { _state.value = _state.value.copy(showEmoji = !_state.value.showEmoji) }
    fun toggleAttachmentMenu() { _state.value = _state.value.copy(attachmentMenuOpen = !_state.value.attachmentMenuOpen) }
    fun clearNotice() { _state.value = _state.value.copy(notice = null, error = null) }

    fun send() {
        val s = _state.value
        if (s.sending) return
        if (s.isGroup) {
            _state.value = s.copy(notice = CapabilityNotes.GROUP_SEND)
            return
        }
        val text = s.draft.trim()
        if (text.isEmpty()) return
        viewModelScope.launch {
            _state.value = _state.value.copy(sending = true, notice = null, error = null)
            runCatching { messageRepo.sendText(conversationID, text) }
                .onSuccess { sent ->
                    val merged = (_state.value.messages + sent).associateBy { it.clientMsgID.ifBlank { it.serverMsgID } }.values.sortedBy { it.sendTime }
                    _state.value = _state.value.copy(messages = merged.toList(), sending = false, draft = "", showEmoji = false, unreadDividerIndex = -1)
                    runCatching { conversationRepo.saveDraft(conversationID, "") }
                    draftSaveJob?.cancel()
                }
                .onFailure {
                    _state.value = _state.value.copy(sending = false, error = sdk.mapError(it).message)
                }
        }
    }

    fun showBlockedMedia(kind: String) {
        _state.value = _state.value.copy(
            attachmentMenuOpen = false,
            notice = if (_state.value.isGroup) CapabilityNotes.GROUP_SEND else "$kind：${CapabilityNotes.MEDIA_SEND}",
        )
    }

    fun onMediaPicked(uri: Uri?, name: String = "") {
        if (uri == null) return
        _state.value = _state.value.copy(
            pendingMediaUri = uri,
            pendingMediaName = name.ifBlank { uri.lastPathSegment ?: "已选择文件" },
            pendingUploadResult = null,
            notice = CapabilityNotes.MEDIA_SEND,
            attachmentMenuOpen = false,
        )
    }

    fun clearPendingMedia() {
        _state.value = _state.value.copy(pendingMediaUri = null, pendingMediaName = "", pendingUploadResult = null, uploading = false)
    }

    /** Real RustFS upload via AIM Server object API; message send itself stays blocked by AAR callback gap. */
    fun uploadPendingMedia() {
        val uri = _state.value.pendingMediaUri ?: return
        if (_state.value.uploading) return
        viewModelScope.launch {
            _state.value = _state.value.copy(uploading = true, uploadingProgress = "上传中…", error = null)
            mediaRepo.upload(uri)
                .onSuccess { media ->
                    _state.value = _state.value.copy(
                        uploading = false,
                        uploadingProgress = "",
                        pendingUploadResult = "已上传到 RustFS：${media.url}\n但发送消息被 AAR 回调缺口阻断，未发送到会话。",
                        notice = CapabilityNotes.MEDIA_SEND,
                    )
                }
                .onFailure {
                    _state.value = _state.value.copy(uploading = false, uploadingProgress = "", error = sdk.mapError(it).message)
                }
        }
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
        runCatching { mediaRepo.enqueueSystemDownload(url, name, mime) }
            .onSuccess { _state.value = _state.value.copy(notice = "已加入系统下载队列：$name") }
            .onFailure { _state.value = _state.value.copy(error = sdk.mapError(it).message) }
    }
}