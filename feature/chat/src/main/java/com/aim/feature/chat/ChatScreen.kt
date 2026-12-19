package com.aim.feature.chat

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ForwardToInbox
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.EmojiEmotions
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Undo
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.aim.core.common.AimFormat
import com.aim.core.design.components.AimBannerTone
import com.aim.core.design.components.AimEmptyState
import com.aim.core.design.components.AimInfoBanner
import com.aim.core.design.components.AimLoading
import com.aim.core.design.components.AimTextField
import com.aim.core.design.components.AimTopBar
import com.aim.core.design.theme.AimShapes
import com.aim.core.model.ChatMessage
import com.aim.core.model.MessageBody
import com.aim.core.model.MessageContent
import com.aim.core.model.MessageRevokePolicy
import com.aim.core.model.MessageStatus
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

private sealed interface ChatRow {
    val key: String
    data class TimeStamp(override val key: String, val time: Long) : ChatRow
    data class UnreadDivider(override val key: String) : ChatRow
    data class MessageRow(override val key: String, val message: ChatMessage) : ChatRow
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    onBack: () -> Unit,
    onOpenInfo: (conversationID: String, isGroup: Boolean, peerID: String) -> Unit,
    onStartVoiceCall: (peerID: String) -> Unit,
    onStartVideoCall: (peerID: String) -> Unit,
    onStartGroupCall: (groupID: String, video: Boolean) -> Unit,
    onOpenUser: (userID: String) -> Unit = {},
    viewModel: ChatViewModel = hiltViewModel(),
) {
    val s by viewModel.state.collectAsState()
    val listState = rememberLazyListState()
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val resolvedMe = remember(s.conversationID) { viewModel.currentUserID() }

    var actionMessage by remember { mutableStateOf<ChatMessage?>(null) }
    var detailMessage by remember { mutableStateOf<ChatMessage?>(null) }
    var previewImage by remember { mutableStateOf<MessageBody.Image?>(null) }
    // 长文本“全文”页：(发送者, 内容)
    var fullText by remember { mutableStateOf<Pair<String, String>?>(null) }
    var showInfoMenu by remember { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }
    var showLocationDialog by remember { mutableStateOf(false) }
    var locationDesc by remember { mutableStateOf("我的位置") }
    var locationLat by remember { mutableStateOf("") }
    var locationLng by remember { mutableStateOf("") }
    var lastMsgCount by remember(s.conversationID) { mutableIntStateOf(0) }
    var initialScrolled by remember(s.conversationID) { mutableStateOf(false) }
    var loadAnchorKey by remember(s.conversationID) { mutableStateOf<String?>(null) }
    var loadAnchorOffset by remember(s.conversationID) { mutableIntStateOf(0) }

    DisposableEffect(s.conversationID) {
        onDispose {
            // Voice playback intentionally keeps running across page navigation; it stops on
            // completion, when another voice starts, on call start, or on logout.
            viewModel.cancelVoiceRecording()
        }
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) viewModel.showNotice("麦克风权限已开启，请再次按住说话")
        else viewModel.showNotice("未授予麦克风权限，无法发送语音；可在系统设置中开启")
    }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            val ext = mimeExtension(context, uri, "jpg")
            viewModel.onMediaPicked(uri, "图片_${System.currentTimeMillis()}.$ext", "image")
        }
    }
    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            val ext = mimeExtension(context, uri, "mp4")
            viewModel.onMediaPicked(uri, "视频_${System.currentTimeMillis()}.$ext", "video")
        }
    }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        viewModel.onMediaPicked(uri, uri?.lastPathSegment?.substringAfterLast('/') ?: "文件", "file")
    }

    val rows = remember(s.messages, s.unreadDividerIndex) {
        buildList<ChatRow> {
            s.messages.forEachIndexed { index, msg ->
                val prev = s.messages.getOrNull(index - 1)
                if (prev == null || msg.sendTime - prev.sendTime > 5 * 60_000L) {
                    add(ChatRow.TimeStamp("t_${msg.clientMsgID}_$index", msg.sendTime))
                }
                if (s.unreadDividerIndex == index) add(ChatRow.UnreadDivider("div_$index"))
                add(ChatRow.MessageRow("m_${msg.clientMsgID.ifBlank { msg.serverMsgID }}", msg))
            }
        }
    }

    LaunchedEffect(s.loading, rows.size) {
        if (!s.loading && !initialScrolled && rows.isNotEmpty()) {
            listState.scrollToItem(rows.lastIndex)
            initialScrolled = true
            lastMsgCount = s.messages.size
        }
    }
    LaunchedEffect(s.messages.size) {
        if (s.messages.size > lastMsgCount && initialScrolled && rows.isNotEmpty()) {
            val last = s.messages.lastOrNull()
            val nearBottom = runCatching { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.getOrDefault(0) >= (rows.lastIndex - 4)
            if (last != null && (nearBottom || last.sendID == resolvedMe)) {
                listState.animateScrollToItem(rows.lastIndex)
            }
        }
        lastMsgCount = s.messages.size
    }
    val nearTop by remember { derivedStateOf { listState.firstVisibleItemIndex <= 2 } }
    LaunchedEffect(nearTop, s.isEnd, s.loading) {
        if (nearTop && !s.loading && !s.isEnd && !s.loadingMore) {
            val idx = listState.firstVisibleItemIndex
            if (loadAnchorKey == null) {
                loadAnchorKey = rows.getOrNull(idx)?.key
                loadAnchorOffset = listState.firstVisibleItemScrollOffset
            }
            viewModel.loadMore()
        }
    }
    LaunchedEffect(s.loadingMore, rows) {
        val key = loadAnchorKey ?: return@LaunchedEffect
        if (!s.loadingMore) {
            val newIdx = rows.indexOfFirst { it.key == key }
            if (newIdx >= 0) listState.scrollToItem(newIdx, loadAnchorOffset)
            loadAnchorKey = null
        }
    }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.statusBarsPadding()) {
            if (s.selectionMode) {
                Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 1.dp) {
                    Row(Modifier.fillMaxWidth().height(58.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = viewModel::exitSelection) { Icon(Icons.Rounded.Close, contentDescription = "取消多选") }
                        Text("已选 ${s.selectedIDs.size} 条", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        IconButton(onClick = {
                            val text = viewModel.selectedText()
                            if (text.isNotBlank()) {
                                clipboard.setText(AnnotatedString(text))
                                viewModel.showNotice("已复制选中文本")
                            } else viewModel.showNotice("选中消息没有可复制文本")
                        }) { Icon(Icons.Rounded.ContentCopy, contentDescription = "复制选中文本") }
                    }
                }
            } else {
                AimTopBar(
                    title = s.title.ifBlank { if (s.isGroup) "群聊" else "聊天" },
                    subtitle = buildString {
                        if (s.isGroup) {
                            append(if (s.memberCount > 0) "群聊 · ${s.memberCount} 名成员" else "群聊")
                            if (s.muted) append(" · 已免打扰")
                        } else if (s.muted) {
                            append("已免打扰")
                        }
                    }.ifBlank { null },
                    onBack = onBack,
                    actions = {
                        if (s.isGroup) {
                            IconButton(onClick = { onStartGroupCall(s.peerID, false) }) { Icon(Icons.Rounded.Call, contentDescription = "群语音通话") }
                            IconButton(onClick = { onStartGroupCall(s.peerID, true) }) { Icon(Icons.Rounded.Videocam, contentDescription = "群视频通话") }
                        } else {
                            IconButton(onClick = { onStartVoiceCall(s.peerID) }) { Icon(Icons.Rounded.Call, contentDescription = "语音通话") }
                            IconButton(onClick = { onStartVideoCall(s.peerID) }) { Icon(Icons.Rounded.Videocam, contentDescription = "视频通话") }
                        }
                        Box {
                            IconButton(onClick = { showInfoMenu = true }) { Icon(Icons.Rounded.MoreVert, contentDescription = "聊天设置") }
                            DropdownMenu(expanded = showInfoMenu, onDismissRequest = { showInfoMenu = false }) {
                                DropdownMenuItem(
                                    text = { Text(if (s.muted) "关闭消息免打扰" else "开启消息免打扰") },
                                    leadingIcon = { Icon(Icons.Rounded.NotificationsOff, null) },
                                    onClick = {
                                        showInfoMenu = false
                                        viewModel.toggleMuted()
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(if (s.isPinned) "取消置顶聊天" else "置顶聊天") },
                                    leadingIcon = { Icon(Icons.Rounded.PushPin, null) },
                                    onClick = {
                                        showInfoMenu = false
                                        viewModel.togglePinned()
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("清空本机聊天记录") },
                                    leadingIcon = { Icon(Icons.Rounded.DeleteSweep, null) },
                                    onClick = {
                                        showInfoMenu = false
                                        showClearConfirm = true
                                    },
                                )
                                DropdownMenuItem(text = { Text(if (s.isGroup) "群资料与成员" else "联系人资料") }, leadingIcon = { Icon(Icons.Rounded.Info, null) }, onClick = {
                                    showInfoMenu = false
                                    onOpenInfo(s.conversationID, s.isGroup, s.peerID)
                                })
                            }
                        }
                    },
                )
            }
        }

        if (s.notice != null) {
            AimInfoBanner(s.notice ?: "", tone = AimBannerTone.WARNING, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp), actionLabel = "关闭", onAction = viewModel::clearNotice)
        }
        if (s.error != null) {
            AimInfoBanner(s.error ?: "", tone = AimBannerTone.ERROR, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp), actionLabel = "关闭", onAction = viewModel::clearNotice)
        }

        val listFocusManager = LocalFocusManager.current
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .pointerInput(Unit) {
                    // 点击消息列表空白处收起键盘与底部面板（与微信一致）
                    detectTapGestures {
                        listFocusManager.clearFocus()
                        viewModel.closeInputPanels()
                    }
                },
        ) {
            when {
                s.loading && s.messages.isEmpty() -> AimLoading("正在加载消息…")
                s.messages.isEmpty() -> AimEmptyState(
                    title = "还没有消息",
                    message = if (s.isGroup) "发送第一条群消息开始聊天" else "发送第一条消息开始聊天",
                )
                else -> LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(vertical = 8.dp),
                ) {
                    itemsIndexed(rows, key = { _, row -> row.key }) { _, row ->
                        when (row) {
                            is ChatRow.TimeStamp -> Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                                Text(AimFormat.time(row.time), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            is ChatRow.UnreadDivider -> Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.weight(1f).height(1.dp).background(MaterialTheme.colorScheme.error.copy(alpha = 0.4f)))
                                Text("以下是未读消息", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 8.dp))
                                Box(Modifier.weight(1f).height(1.dp).background(MaterialTheme.colorScheme.error.copy(alpha = 0.4f)))
                            }
                            is ChatRow.MessageRow -> {
                                val msg = row.message
                                val selected = msg.clientMsgID.ifBlank { msg.serverMsgID } in s.selectedIDs
                                Box {
                                    if (s.selectionMode) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Surface(
                                                shape = CircleShape,
                                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                                                border = androidx.compose.foundation.BorderStroke(1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline),
                                                modifier = Modifier.size(24.dp).clickable { viewModel.toggleSelection(msg) },
                                            ) {
                                                if (selected) Icon(Icons.Rounded.Close, contentDescription = "已选中", tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.padding(4.dp))
                                            }
                                            Spacer(Modifier.width(6.dp))
                                            Box(Modifier.weight(1f)) {
                                                ChatMessageRow(
                                                    message = msg,
                                                    me = resolvedMe,
                                                    isGroup = s.isGroup,
                                                    sendError = s.sendErrors[msg.clientMsgID],
                                                    sendProgress = s.sendProgress[msg.clientMsgID],
                                                    mediaBaseUrl = s.mediaBaseUrl,
                                                    onRetry = if (msg.clientMsgID in s.retryableIDs) ({ viewModel.retrySend(msg.clientMsgID) }) else null,
                                                    onLongClick = { viewModel.toggleSelection(msg) },
                                                    onDownloadFile = viewModel::downloadFile,
                                                    onImageClick = { previewImage = it },
                                                )
                                            }
                                        }
                                    } else {
                                        ChatMessageRow(
                                            message = msg,
                                            me = resolvedMe,
                                            isGroup = s.isGroup,
                                            sendError = s.sendErrors[msg.clientMsgID],
                                            sendProgress = s.sendProgress[msg.clientMsgID],
                                            mediaBaseUrl = s.mediaBaseUrl,
                                            onRetry = if (msg.clientMsgID in s.retryableIDs) ({ viewModel.retrySend(msg.clientMsgID) }) else null,
                                            onLongClick = { actionMessage = msg },
                                            onDownloadFile = viewModel::downloadFile,
                                            onImageClick = { previewImage = it },
                                            onAvatarClick = { uid -> if (uid != resolvedMe) onOpenUser(uid) },
                                            onExpandText = { sender, text -> fullText = sender to text },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (s.loadingMore) {
                Text("正在加载更早消息…", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.align(Alignment.TopCenter).padding(6.dp))
            }
        }

        s.replyTo?.let { quoted ->
            Surface(color = MaterialTheme.colorScheme.surfaceVariant, tonalElevation = 2.dp) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.FormatQuote, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Column(Modifier.weight(1f)) {
                        Text("引用 ${quoted.senderNickname.ifBlank { quoted.sendID }}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        Text(quoted.preview, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = viewModel::clearReply) { Icon(Icons.Rounded.Close, contentDescription = "取消引用") }
                }
            }
        }

        val showHoldToTalk = s.voiceInputMode && s.draft.isBlank()
        val holdThresholdPx = with(LocalDensity.current) { 70.dp.toPx() }
        val focusManager = LocalFocusManager.current
        val maxChars = com.aim.core.common.BuildConfig.MAX_MESSAGE_CHARS
        val draftChars = s.draft.codePointCount(0, s.draft.length)
        val overLimit = draftChars > maxChars
        Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
            Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding()) {
                // 接近上限才显示字数，避免日常输入时干扰；超出后变红并阻止发送
                if (draftChars * 10 >= maxChars * 8) {
                    Text(
                        text = if (overLimit) "$draftChars/$maxChars · 已超出，请精简后再发送" else "$draftChars/$maxChars",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (overLimit) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.End,
                        modifier = Modifier.fillMaxWidth().padding(end = 18.dp, top = 6.dp),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    IconButton(onClick = viewModel::toggleVoiceInputMode) {
                        Icon(
                            if (s.voiceInputMode) Icons.Rounded.Keyboard else Icons.Rounded.Mic,
                            contentDescription = if (s.voiceInputMode) "切换到文字输入" else "切换到语音输入",
                        )
                    }
                    if (!showHoldToTalk) {
                        ChatInputField(
                            value = s.draft,
                            onValueChange = viewModel::onInputChange,
                            onFocused = viewModel::closeInputPanels,
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .padding(vertical = 3.dp, horizontal = 4.dp)
                                .height(46.dp)
                                .clip(AimShapes.sm)
                                .background(
                                    when {
                                        s.recording && s.recordingWillCancel -> MaterialTheme.colorScheme.error
                                        s.recording -> MaterialTheme.colorScheme.primary
                                        else -> MaterialTheme.colorScheme.surfaceVariant
                                    },
                                )
                                .pointerInput(viewModel) {
                                    awaitEachGesture {
                                        val down = awaitFirstDown(requireUnconsumed = false)
                                        val downY = down.position.y
                                        val earlyRelease = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                                            while (true) {
                                                val event = awaitPointerEvent()
                                                val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
                                                if (change == null || !change.pressed) break
                                            }
                                            true
                                        }
                                        if (earlyRelease == null) {
                                            val granted = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                                            val started = if (granted) {
                                                viewModel.startVoiceRecording()
                                            } else {
                                                audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                                false
                                            }
                                            if (started) {
                                                var willCancel = false
                                                while (true) {
                                                    val event = awaitPointerEvent()
                                                    val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
                                                    if (change == null) break
                                                    val dy = downY - change.position.y
                                                    val cancelNow = dy > holdThresholdPx
                                                    if (cancelNow != willCancel) {
                                                        willCancel = cancelNow
                                                        viewModel.setRecordingWillCancel(cancelNow)
                                                    }
                                                    if (!change.pressed) break
                                                }
                                                viewModel.stopVoiceRecording(send = true)
                                            }
                                        }
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = when {
                                    s.recording && s.recordingWillCancel -> "松开 取消"
                                    s.recording -> "松开发送"
                                    else -> "按住 说话"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (s.recording) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    // 右侧：表情 + 加号（有草稿时加号变为发送），与微信底栏一致
                    IconButton(
                        onClick = {
                            focusManager.clearFocus()
                            viewModel.toggleEmoji()
                        },
                    ) {
                        Icon(
                            if (s.showEmoji) Icons.Rounded.Keyboard else Icons.Rounded.EmojiEmotions,
                            contentDescription = if (s.showEmoji) "收起表情" else "表情",
                        )
                    }
                    if (!showHoldToTalk && s.draft.isNotBlank()) {
                        Surface(
                            shape = CircleShape,
                            color = if (overLimit) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(bottom = 4.dp).size(42.dp).clickable { viewModel.send() },
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.AutoMirrored.Rounded.Send,
                                    contentDescription = "发送",
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    } else {
                        IconButton(
                            onClick = {
                                focusManager.clearFocus()
                                viewModel.toggleAttachmentMenu()
                            },
                        ) {
                            Icon(
                                Icons.Rounded.Add,
                                contentDescription = if (s.attachmentMenuOpen) "收起更多功能" else "更多功能",
                            )
                        }
                    }
                }
                when {
                    s.showEmoji -> EmojiPanel(
                        canSend = s.draft.isNotBlank() && !overLimit,
                        onPick = viewModel::appendEmoji,
                        onSend = viewModel::send,
                    )
                    s.attachmentMenuOpen -> AttachmentPanel(
                        onPickImage = {
                            viewModel.toggleAttachmentMenu()
                            imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        onPickVideo = {
                            viewModel.toggleAttachmentMenu()
                            videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                        },
                        onPickFile = {
                            viewModel.toggleAttachmentMenu()
                            filePicker.launch("*/*")
                        },
                        onPickLocation = {
                            viewModel.toggleAttachmentMenu()
                            showLocationDialog = true
                        },
                    )
                }
            }
        }
    }

        if (s.recording) {
            Box(
                modifier = Modifier.fillMaxSize().padding(bottom = 96.dp),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = if (s.recordingWillCancel) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surface,
                    tonalElevation = 8.dp,
                    shadowElevation = 8.dp,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(horizontal = 34.dp, vertical = 20.dp),
                    ) {
                        Box(
                            modifier = Modifier.size(64.dp).clip(CircleShape).background(
                                if (s.recordingWillCancel) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                            ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                if (s.recordingWillCancel) Icons.Rounded.Close else Icons.Rounded.Mic,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(30.dp),
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = "%02d:%02d".format(s.recordingSeconds / 60, s.recordingSeconds % 60),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = if (s.recordingWillCancel) "松开取消发送" else "松开发送 · 上滑取消",
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (s.recordingWillCancel) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }

    actionMessage?.let { msg ->
        MessageActionSheet(
            message = msg,
            me = resolvedMe,
            onDismiss = { actionMessage = null },
            onCopy = {
                val text = decodedText(msg)
                if (text.isNotBlank()) {
                    clipboard.setText(AnnotatedString(text))
                    viewModel.showNotice("已复制消息文本")
                } else viewModel.showNotice("该消息没有可复制文本")
                actionMessage = null
            },
            onQuote = { viewModel.setReplyMessage(msg); actionMessage = null },
            onRevoke = { actionMessage = null; viewModel.revokeMessage(msg) },
            onSelect = { viewModel.enterSelection(msg); actionMessage = null },
            onDetail = { detailMessage = msg; actionMessage = null },
        )
    }

    detailMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = { detailMessage = null },
            title = { Text("消息详情") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    DetailLine("发送方", if (msg.sendID == resolvedMe) "我" else msg.senderNickname.ifBlank { if (msg.isGroup) "群成员" else "对方" })
                    DetailLine("接收方", if (msg.isGroup) s.title.ifBlank { "群聊" } else if (msg.recvID == resolvedMe) "我" else s.title.ifBlank { "对方" })
                    DetailLine("状态", if (msg.sendID != resolvedMe) "已接收" else when (msg.status) { MessageStatus.SENDING -> "发送中"; MessageStatus.FAILED -> "发送失败"; else -> "已发送" })
                    DetailLine("时间", AimFormat.fullTime(msg.sendTime))
                    DetailLine("内容", msg.preview)
                }
            },
            confirmButton = { TextButton(onClick = { detailMessage = null }) { Text("关闭") } },
            shape = AimShapes.lg,
        )
    }

    s.pendingMediaUri?.let { _ ->
        val kindLabel = when (s.pendingMediaKind) { "video" -> "视频"; "file" -> "文件"; else -> "图片" }
        AlertDialog(
            onDismissRequest = viewModel::clearPendingMedia,
            title = { Text("发送$kindLabel") },
            text = {
                Column {
                    Text(s.pendingMediaName, style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(8.dp))
                    Text("选择后将发送到当前会话。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = {
                TextButton(onClick = viewModel::sendPendingMedia) { Text("发送") }
            },
            dismissButton = { TextButton(onClick = viewModel::clearPendingMedia) { Text("取消") } },
            shape = AimShapes.lg,
        )
    }

    if (showLocationDialog) {
        AlertDialog(
            onDismissRequest = { showLocationDialog = false },
            title = { Text("发送位置") },
            text = {
                Column {
                    AimTextField(locationDesc, { locationDesc = it }, label = "位置描述")
                    Spacer(Modifier.height(8.dp))
                    AimTextField(locationLat, { locationLat = it }, label = "纬度（如 22.5431）")
                    Spacer(Modifier.height(8.dp))
                    AimTextField(locationLng, { locationLng = it }, label = "经度（如 114.0579）")
                }
            },
            confirmButton = {
                TextButton(enabled = locationDesc.isNotBlank(), onClick = {
                    val lat = locationLat.trim().toDoubleOrNull() ?: 0.0
                    val lng = locationLng.trim().toDoubleOrNull() ?: 0.0
                    viewModel.sendLocation(locationDesc, lng, lat)
                    showLocationDialog = false
                }) { Text("发送") }
            },
            dismissButton = { TextButton(onClick = { showLocationDialog = false }) { Text("取消") } },
            shape = AimShapes.lg,
        )
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("清空本机聊天记录") },
            text = { Text("仅清空保存在本机的聊天记录，不会删除服务端历史消息，其他设备上的记录不受影响。确定继续吗？") },
            confirmButton = {
                TextButton(onClick = {
                    showClearConfirm = false
                    viewModel.clearLocalHistory()
                }) { Text("清空", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { showClearConfirm = false }) { Text("取消") } },
            shape = AimShapes.lg,
        )
    }

    previewImage?.let { image ->
        ImagePreviewDialog(body = image, mediaBaseUrl = s.mediaBaseUrl, onDismiss = { previewImage = null })
    }

    fullText?.let { (sender, text) ->
        FullTextPageDialog(sender = sender, text = text, onDismiss = { fullText = null })
    }

    LaunchedEffect(s.permissionRequest) {
        if (s.permissionRequest == "microphone") {
            viewModel.consumePermissionRequest()
            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
}

private fun mimeExtension(context: Context, uri: Uri, fallback: String): String {
    val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull()?.lowercase().orEmpty()
    return when (mime) {
        "image/jpeg", "image/jpg" -> "jpg"
        "image/png" -> "png"
        "image/webp" -> "webp"
        "image/heic", "image/heif" -> "heic"
        "image/gif" -> "gif"
        "video/mp4" -> "mp4"
        "video/quicktime" -> "mov"
        "video/webm" -> "webm"
        else -> fallback
    }
}

/** 微信式输入框：浅色圆角胶囊、无边框、最多 4 行、聚焦时收起底部面板 */
@Composable
private fun ChatInputField(
    value: String,
    onValueChange: (String) -> Unit,
    onFocused: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier
            .padding(horizontal = 2.dp)
            .onFocusChanged { if (it.isFocused) onFocused() }
            .heightIn(min = 42.dp, max = 110.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        textStyle = MaterialTheme.typography.bodyLarge.copy(
            color = MaterialTheme.colorScheme.onSurface,
            lineHeight = 22.sp,
        ),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        maxLines = 4,
        decorationBox = { innerTextField ->
            Box(Modifier.fillMaxWidth()) {
                if (value.isEmpty()) {
                    Text(
                        "消息…",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    )
                }
                innerTextField()
            }
        },
    )
}

/** 表情面板：停靠在输入栏下方（不覆盖聊天区），底部提供发送入口 */
@Composable
private fun EmojiPanel(canSend: Boolean, onPick: (String) -> Unit, onSend: () -> Unit) {
    val emojis = remember {
        listOf("😀","😄","😁","😅","😂","🤣","😊","😇","🙂","🙃","😉","😍","🥰","😘","😜","🤗","🤔","🤭","😐","😴","😢","😭","😡","🤯","👍","👎","👏","🙏","💪","❤️","🔥","🎉","🌹","☕","✅","❌","👌","🤝","✨","🚀","😎","🤩","😋","😬","🥳","😔","😤","🙌","💯","⭐")
    }
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().height(248.dp).padding(start = 8.dp, end = 8.dp, top = 6.dp)) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(8),
                modifier = Modifier.weight(1f).fillMaxWidth(),
            ) {
                items(emojis) { e ->
                    Box(
                        Modifier.padding(2.dp).aspectRatio(1f).clip(AimShapes.sm).clickable { onPick(e) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(e, fontSize = 24.sp)
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("表情", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onSend, enabled = canSend) { Text("发送") }
            }
        }
    }
}

/** 加号面板：微信式四宫格（图片 / 视频 / 文件 / 位置） */
@Composable
private fun AttachmentPanel(
    onPickImage: () -> Unit,
    onPickVideo: () -> Unit,
    onPickFile: () -> Unit,
    onPickLocation: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 14.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                AttachmentGridItem(Icons.Rounded.Image, "图片", onPickImage)
                AttachmentGridItem(Icons.Rounded.Movie, "视频", onPickVideo)
                AttachmentGridItem(Icons.Rounded.Description, "文件", onPickFile)
                AttachmentGridItem(Icons.Rounded.LocationOn, "位置", onPickLocation)
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                Box(
                    Modifier.size(6.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)),
                )
            }
        }
    }
}

@Composable
private fun RowScope.AttachmentGridItem(
    icon: ImageVector,
    title: String,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .weight(1f)
            .clip(AimShapes.md)
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surface) {
            Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = title, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(26.dp))
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MessageActionSheet(
    message: ChatMessage,
    me: String,
    onDismiss: () -> Unit,
    onCopy: () -> Unit,
    onQuote: () -> Unit,
    onRevoke: () -> Unit,
    onSelect: () -> Unit,
    onDetail: () -> Unit,
) {
    val canQuote = MessageContent.decode(message) is MessageBody.Text || MessageContent.decode(message) is MessageBody.Quote
    var now by remember(message.clientMsgID) { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(message.clientMsgID) {
        while (true) {
            delay(250)
            now = System.currentTimeMillis()
        }
    }
    val canRevoke = MessageRevokePolicy.canRevoke(message, me, now)
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
            Text("消息操作", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(vertical = 6.dp))
            ActionRow(Icons.Rounded.ContentCopy, "复制文本", onCopy)
            if (canQuote) ActionRow(Icons.Rounded.FormatQuote, "引用回复", onQuote)
            if (canRevoke) ActionRow(Icons.Rounded.Undo, "撤回", onRevoke)
            ActionRow(Icons.Rounded.Close, "多选", onSelect)
            ActionRow(Icons.Rounded.Info, "消息详情", onDetail)
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun ActionRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Text(title, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun DetailLine(label: String, value: String) {
    Row {
        Text("$label：", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value.ifBlank { "-" }, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
    }
}

private fun decodedText(msg: ChatMessage): String = when (val b = MessageContent.decode(msg)) {
    is MessageBody.Text -> b.text
    is MessageBody.Quote -> b.text
    is MessageBody.Notice -> b.label
    is MessageBody.Location -> "${b.description} ${b.latitude}, ${b.longitude}"
    is MessageBody.Card -> "${b.nickname} (${b.userID})"
    is MessageBody.File -> b.name
    else -> ""
}