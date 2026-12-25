package com.aim.feature.chat

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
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
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContactPage
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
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
import androidx.compose.material.icons.rounded.Forward
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.core.content.FileProvider
import com.aim.core.common.AimFormat
import com.aim.core.common.MediaUrl
import com.aim.feature.chat.media.MediaSaveTask
import com.aim.core.design.components.AimAvatar
import com.aim.core.design.components.AimBannerTone
import com.aim.core.design.components.AimChatBackgroundDialog
import com.aim.core.design.components.aimChatBackgroundColor
import com.aim.core.design.components.AimEmptyState
import com.aim.core.design.components.AimInfoBanner
import com.aim.core.design.components.AimLoading
import com.aim.core.design.components.AimTextField
import com.aim.core.design.components.AimTopBar
import com.aim.core.design.theme.AimColor
import com.aim.core.design.theme.AimShapes
import com.aim.core.model.ChatMessage
import com.aim.core.model.GroupMember
import com.aim.core.model.MentionElem
import com.aim.core.model.MentionTypes
import com.aim.core.model.ContentTypes
import com.aim.core.model.MessageBody
import com.aim.core.model.MessageContent
import com.aim.core.model.MessageRevokePolicy
import com.aim.core.model.ReactionProtocol
import com.aim.core.model.MessageStatus
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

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
    onOpenStickerMarket: () -> Unit = {},
    onOpenStickerManage: () -> Unit = {},
    viewModel: ChatViewModel = hiltViewModel(),
) {
    val s by viewModel.state.collectAsState()
    val listState = rememberLazyListState()
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val resolvedMe = remember(s.conversationID) { viewModel.currentUserID() }
    // 群聊气泡上方的发送者名字：好友备注 > 群内昵称 > 用户昵称（与微信一致）。
    // 先铺群内昵称，再用好友备注覆盖；两者都没有时回落到服务端消息体里的用户昵称。
    val senderNames = remember(s.friends, s.mentionMembers) {
        val map = HashMap<String, String>()
        s.mentionMembers.forEach { m -> if (m.nickname.isNotBlank()) map[m.userID] = m.nickname }
        s.friends.forEach { f -> if (f.remark.isNotBlank()) map[f.friendUserID] = f.remark }
        map
    }
    // 好友备注是本地资料，进会话就拉一次，保证群聊昵称优先级正确
    LaunchedEffect(s.conversationID) { viewModel.loadFriends() }

    var actionMessage by remember { mutableStateOf<ChatMessage?>(null) }
    var detailMessage by remember { mutableStateOf<ChatMessage?>(null) }
    var previewImage by remember { mutableStateOf<Pair<ChatMessage, MessageBody.Image>?>(null) }
    // 会话内「N 条新消息」计数（不在底部时收到对方新消息才累加）
    var newMessageCount by remember { mutableIntStateOf(0) }
    var showBgPicker by remember { mutableStateOf(false) }
    var showForwardPicker by remember { mutableStateOf(false) }
    /** 图片预览点「转发」时暂存待转发图片 */
    var forwardImage by remember { mutableStateOf<MessageBody.Image?>(null) }
    /** 长按菜单点「转发」时暂存待转发的单条消息 */
    var forwardSingle by remember { mutableStateOf<ChatMessage?>(null) }
    val scope = rememberCoroutineScope()
    // 长文本“全文”页：(发送者, 内容)
    var fullText by remember { mutableStateOf<Pair<String, String>?>(null) }
    var showInfoMenu by remember { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }
    var showLocationSheet by remember { mutableStateOf(false) }
    var showCardPicker by remember { mutableStateOf(false) }
    var cardFilter by remember { mutableStateOf("") }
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
    // 微信式拍摄页：拍照 + 长按录像（替代系统相机，系统相机无法在同一个快门里长按录像）
    var showCapture by remember { mutableStateOf(false) }

    val rows = remember(s.messages, s.unreadDividerIndex) {
        val seen = HashSet<String>()
        buildList<ChatRow> {
            s.messages.forEachIndexed { index, msg ->
                // 同一条消息（serverID 相同）因历史同步被重复入库时只渲染一次，避免 LazyColumn key 冲突
                val identity = msg.serverMsgID.ifBlank { msg.clientMsgID }
                if (identity.isNotBlank() && !seen.add(identity)) return@forEachIndexed
                val prev = s.messages.getOrNull(index - 1)
                if (prev == null || msg.sendTime - prev.sendTime > 5 * 60_000L) {
                    add(ChatRow.TimeStamp("t_${msg.clientMsgID}_$index", msg.sendTime))
                }
                if (s.unreadDividerIndex == index) add(ChatRow.UnreadDivider("div_$index"))
                add(ChatRow.MessageRow("m_${msg.clientMsgID.ifBlank { msg.serverMsgID }}_$index", msg))
            }
        }
    }

    LaunchedEffect(s.jumpToMessageKey, rows.size) {
        val key = s.jumpToMessageKey
        if (key.isNotBlank() && rows.isNotEmpty()) {
            val idx = rows.indexOfFirst {
                it is ChatRow.MessageRow && it.message.let { m -> m.clientMsgID.ifBlank { m.serverMsgID } == key }
            }
            if (idx >= 0) {
                initialScrolled = true
                lastMsgCount = s.messages.size
                listState.scrollToItem(idx)
                viewModel.showNotice("已定位到 @ 你的消息")
                viewModel.consumeJumpToMessage()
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
                newMessageCount = 0
            } else if (last != null && last.sendID != resolvedMe) {
                newMessageCount += (s.messages.size - lastMsgCount)
            }
        }
        lastMsgCount = s.messages.size
    }
    // 已经回到底部时清零「N 条新消息」
    val atBottom by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            rows.isEmpty() || lastVisible >= info.totalItemsCount - 2
        }
    }
    LaunchedEffect(atBottom) { if (atBottom) newMessageCount = 0 }
    // 微信式「回到最新消息」：上翻历史消息、离底部还差 3 条以上时出现
    val showBackToLatest by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            info.totalItemsCount > 0 && info.visibleItemsInfo.isNotEmpty() && lastVisible < info.totalItemsCount - 3
        }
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

    val chatBgColor = aimChatBackgroundColor(s.chatBackground)
    Box(Modifier.fillMaxSize().background(chatBgColor)) {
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
                        IconButton(onClick = {
                            viewModel.loadForwardTargets()
                            showForwardPicker = true
                        }) { Icon(Icons.Rounded.Forward, contentDescription = "逐条转发") }
                    }
                }
            } else {
                AimTopBar(
                    title = s.title.ifBlank { if (s.isGroup) "群聊" else "聊天" }.let { t ->
                        // 群人数尾巴单独排版：群名过长被截断时，「(N)」仍完整显示（对齐微信）
                        if (s.isGroup && s.memberCount > 0) t.removeSuffix("(${s.memberCount})").removeSuffix("（${s.memberCount}）") else t
                    },
                    titleSuffix = if (s.isGroup && s.memberCount > 0) {
                        if (s.title.contains("（${s.memberCount}）")) "（${s.memberCount}）" else "(${s.memberCount})"
                    } else null,
                    subtitle = buildString {
                        // 人数已经写进标题「群名（N）」，副标题只补充状态，避免重复
                        if (s.isGroup) {
                            if (s.groupKicked) append("你已被移出群聊")
                            else if (s.groupDissolved) append("群聊已解散")
                            else if (s.muted) append("已免打扰")
                        } else if (s.muted) {
                            append("已免打扰")
                        }
                    }.ifBlank { null },
                    onBack = onBack,
                    actions = {
                        if (s.isGroup) {
                            // 群解散后不能再发起群通话，入口直接不出现（与微信一致）
                            if (!s.groupDissolved) {
                                IconButton(onClick = { onStartGroupCall(s.peerID, false) }) { Icon(Icons.Rounded.Call, contentDescription = "群语音通话") }
                                IconButton(onClick = { onStartGroupCall(s.peerID, true) }) { Icon(Icons.Rounded.Videocam, contentDescription = "群视频通话") }
                            }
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
                                    text = { Text("查找聊天记录") },
                                    leadingIcon = { Icon(Icons.Rounded.Search, null) },
                                    onClick = {
                                        showInfoMenu = false
                                        viewModel.openSearch()
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("设置聊天背景") },
                                    leadingIcon = { Icon(Icons.Rounded.Wallpaper, null) },
                                    onClick = {
                                        showInfoMenu = false
                                        showBgPicker = true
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
        // 消息列表视口高度：键盘弹出 / 表情面板展开都会把这块压小，
        // 此时若停在底部附近就重新贴到底部，保证最新消息始终露在输入框上方（微信行为）。
        var viewportHeight by remember(s.conversationID) { mutableIntStateOf(0) }
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(chatBgColor)
                .onSizeChanged { size ->
                    val previous = viewportHeight
                    viewportHeight = size.height
                    if (previous > 0 && size.height < previous && rows.isNotEmpty()) {
                        val lastVisible = runCatching { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index }
                            .getOrNull() ?: rows.lastIndex
                        if (lastVisible >= rows.lastIndex - 2) {
                            scope.launch { listState.scrollToItem(rows.lastIndex) }
                        }
                    }
                }
                .pointerInput(Unit) {
                    // 点击消息列表空白处收起键盘与底部面板（与微信一致）。
                    // 注意：必须跳过被气泡消费的手势，否则会把「长按气泡 → 消息菜单」一并吞掉。
                    awaitPointerEventScope {
                        while (true) {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val up = waitForUpOrCancellation()
                            if (up != null && !down.isConsumed && !up.isConsumed) {
                                listFocusManager.clearFocus()
                                viewModel.closeInputPanels()
                            }
                        }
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
                                                    onRetry = { viewModel.retrySend(msg.clientMsgID) },
                                                    onLongClick = { viewModel.toggleSelection(msg) },
                                                    onMentionClick = { m ->
                                                        if (m.isAll) viewModel.showNotice("这条消息@了所有人")
                                                        else if (m.userID.isNotBlank()) onOpenUser(m.userID)
                                                    },
                                                    onDownloadFile = viewModel::downloadFile,
                                                    onImageClick = { previewImage = msg to it },
                                                    peerName = s.title,
                                                    senderNames = senderNames,
                                                    stickerState = s,
                                                    stickerViewModel = viewModel,
                                                )
                                            }
                                        }
                                    } else {
                                        val echoKey = msg.clientMsgID.ifBlank { msg.serverMsgID }
                                        Column(Modifier.fillMaxWidth()) {
                                            ChatMessageRow(
                                                message = msg,
                                                me = resolvedMe,
                                                isGroup = s.isGroup,
                                                sendError = s.sendErrors[msg.clientMsgID],
                                                sendProgress = s.sendProgress[msg.clientMsgID],
                                                mediaBaseUrl = s.mediaBaseUrl,
                                                onRetry = { viewModel.retrySend(msg.clientMsgID) },
                                                onLongClick = { actionMessage = msg },
                                                onMentionClick = { m ->
                                                    if (m.isAll) viewModel.showNotice("这条消息@了所有人")
                                                    else if (m.userID.isNotBlank()) onOpenUser(m.userID)
                                                },
                                                onDownloadFile = viewModel::downloadFile,
                                                onImageClick = { previewImage = msg to it },
                                                // 微信行为：点谁的头像就进谁的资料页，自己则是「我的资料」
                                                onAvatarClick = { uid -> if (uid.isNotBlank()) onOpenUser(uid) },
                                                onExpandText = { sender, text -> fullText = sender to text },
                                                peerName = s.title,
                                                senderNames = senderNames,
                                                stickerState = s,
                                                stickerViewModel = viewModel,
                                            )
                                            // 回应汇总：点 Chip = 表态/取消，长按 = 看谁回应了
                                            ReactionChipRow(
                                                summaries = s.reactions[echoKey].orEmpty(),
                                                myID = resolvedMe,
                                                mineMessage = msg.sendID == resolvedMe,
                                                busyEmojis = s.reactionBusy
                                                    .filter { it.startsWith("$echoKey|") }
                                                    .map { it.substringAfterLast('|') }
                                                    .toSet(),
                                                onToggle = { emoji -> viewModel.toggleReaction(msg, emoji) },
                                                onShowReactors = { emoji -> viewModel.openReactors(msg, emoji) },
                                            )
                                        }
                                    }
                                    // 微信式悬浮操作菜单：长按气泡后在消息附近弹出
                                    val actionKey = actionMessage?.let { it.clientMsgID.ifBlank { it.serverMsgID } }
                                    if (!s.selectionMode && actionKey != null && actionKey == msg.clientMsgID.ifBlank { msg.serverMsgID }) {
                                        val actionable = actionMessage ?: msg
                                        val mediaSave = mediaSaveAction(context, actionable, s.mediaBaseUrl)
                                        MessageActionMenu(
                                            message = actionable,
                                            me = resolvedMe,
                                            saveMediaLabel = mediaSave?.first,
                                            onSaveMedia = mediaSave?.second,
                                            onDismiss = { actionMessage = null },
                                            onCopy = {
                                                val text = decodedText(actionable)
                                                if (text.isNotBlank()) {
                                                    clipboard.setText(AnnotatedString(text))
                                                    viewModel.showNotice("已复制消息文本")
                                                } else viewModel.showNotice("该消息没有可复制文本")
                                                actionMessage = null
                                            },
                                            onForward = {
                                                actionMessage = null
                                                forwardSingle = actionable
                                                viewModel.loadForwardTargets()
                                                showForwardPicker = true
                                            },
                                            onSelect = { viewModel.enterSelection(actionable); actionMessage = null },
                                            onQuote = { viewModel.setReplyMessage(actionable); actionMessage = null },
                                            onRevoke = { actionMessage = null; viewModel.revokeMessage(actionable) },
                                            onDetail = { detailMessage = actionable; actionMessage = null },
                                            onFavoriteSticker = {
                                                when (val b = MessageContent.decode(actionable)) {
                                                    is MessageBody.Image -> viewModel.addChatImageAsSticker(b, "custom_sticker")
                                                    is MessageBody.Sticker -> if (b.assetID.isNotBlank()) {
                                                        viewModel.toggleStickerFavorite(
                                                            com.aim.core.model.StickerAsset(
                                                                assetID = b.assetID,
                                                                packID = b.packID,
                                                                stickerID = b.stickerID,
                                                                altText = b.altText,
                                                                format = b.format,
                                                                thumbnail = b.thumbnail,
                                                                version = b.version,
                                                            ),
                                                        )
                                                    }
                                                    else -> Unit
                                                }
                                                actionMessage = null
                                            },
                                            onReact = { emoji ->
                                                actionMessage = null
                                                viewModel.toggleReaction(actionable, emoji)
                                            },
                                            reactionBusy = s.reactionBusy
                                                .filter { it.startsWith("${actionable.clientMsgID.ifBlank { actionable.serverMsgID }}|") }
                                                .map { it.substringAfterLast('|') }
                                                .toSet(),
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
            // 微信式悬浮入口：上翻历史时显示「回到最新消息」，期间收到新消息则显示「N 条新消息」
            if (showBackToLatest) {
                val hasNew = newMessageCount > 0
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = if (hasNew) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = if (hasNew) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    shadowElevation = 4.dp,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 14.dp, bottom = 14.dp)
                        .clickable {
                            newMessageCount = 0
                            if (rows.isNotEmpty()) scope.launch { listState.animateScrollToItem(rows.lastIndex) }
                        },
                ) {
                    Row(
                        Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Rounded.KeyboardArrowDown,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            when {
                                newMessageCount > 99 -> "99+ 条新消息"
                                newMessageCount > 0 -> "$newMessageCount 条新消息"
                                else -> "回到最新消息"
                            },
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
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
        if (s.groupDissolved) {
            // 群解散 / 被移出后的只读底栏：不出现语音/表情/加号，只提示不可发送，历史消息照常查看与搜索
            Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
                Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                            .height(46.dp)
                            .clip(AimShapes.sm)
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (s.groupKicked) "你已被移出群聊，无法发送消息" else "无法在已解散的群聊中发消息",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        } else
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
                    // 微信式紧凑底栏：麦克风 / 输入框 / 表情 / 加号彼此贴紧，不留大片空隙
                    modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    IconButton(onClick = viewModel::toggleVoiceInputMode, modifier = Modifier.size(40.dp)) {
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

                    // 右侧：群聊 @ + 表情 + 加号（有草稿时加号变为发送），与微信底栏一致
                    if (!showHoldToTalk && s.isGroup) {
                        IconButton(
                            onClick = {
                                focusManager.clearFocus()
                                viewModel.openMentionPicker()
                            },
                            modifier = Modifier.size(40.dp),
                        ) {
                            Text("@", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        }
                    }
                    IconButton(
                        onClick = {
                            focusManager.clearFocus()
                            viewModel.toggleEmoji()
                        },
                        modifier = Modifier.size(40.dp),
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
                            modifier = Modifier.padding(bottom = 1.dp).size(40.dp).clickable { viewModel.send() },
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
                            modifier = Modifier.size(40.dp),
                        ) {
                            Icon(
                                Icons.Rounded.Add,
                                contentDescription = if (s.attachmentMenuOpen) "收起更多功能" else "更多功能",
                            )
                        }
                    }
                }
                when {
                    s.showEmoji -> StickerPanel(
                        state = s,
                        viewModel = viewModel,
                        canSendText = s.draft.isNotBlank() && !overLimit,
                        onOpenStickerMarket = onOpenStickerMarket,
                        onOpenStickerManage = onOpenStickerManage,
                    )
                    s.attachmentMenuOpen -> AttachmentPanel(
                        onPickImage = {
                            viewModel.toggleAttachmentMenu()
                            imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        onTakePhoto = {
                            viewModel.toggleAttachmentMenu()
                            showCapture = true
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
                            showLocationSheet = true
                        },
                        onPickCard = {
                            viewModel.toggleAttachmentMenu()
                            viewModel.loadFriends()
                            showCardPicker = true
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

        if (showCapture) {
            CaptureScreen(
                onDismiss = { showCapture = false },
                onCaptured = { uri, kind ->
                    showCapture = false
                    val ext = if (kind == "video") "mp4" else "jpg"
                    val prefix = if (kind == "video") "录像" else "照片"
                    viewModel.onMediaPicked(uri, "${prefix}_${System.currentTimeMillis()}.$ext", kind, confirm = false)
                },
            )
        }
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

    if (showLocationSheet) {
        LocationPickerSheet(
            onDismiss = { showLocationSheet = false },
            onSend = { fix ->
                viewModel.sendCurrentLocation(fix)
                showLocationSheet = false
            },
        )
    }

    // 谁回应了：数据来自 /msg/reaction/list + usersInfo，纯服务端真实数据
    val reactorSheet = s.reactorSheet
    if (reactorSheet != null) {
        ModalBottomSheet(
            onDismissRequest = viewModel::closeReactors,
            shape = AimShapes.lg,
        ) {
            ReactorSheetContent(
                sheet = reactorSheet,
                onRetry = viewModel::retryReactors,
                onOpenUser = onOpenUser,
            )
        }
    }

    if (showCardPicker) {
        val filteredFriends = remember(s.friends, cardFilter) {
            val q = cardFilter.trim()
            if (q.isBlank()) s.friends
            else s.friends.filter { it.displayName.contains(q, ignoreCase = true) || it.nickname.contains(q, ignoreCase = true) }
        }
        AlertDialog(
            onDismissRequest = { showCardPicker = false },
            title = { Text("选择名片") },
            text = {
                Column {
                    AimTextField(cardFilter, { cardFilter = it }, label = "搜索好友")
                    Spacer(Modifier.height(8.dp))
                    when {
                        s.loadingFriends && s.friends.isEmpty() -> Text(
                            "正在加载好友…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        filteredFriends.isEmpty() -> Text(
                            if (s.friends.isEmpty()) "暂无可发送的好友" else "没有匹配的好友",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        else -> LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
                            items(filteredFriends, key = { it.friendUserID }) { friend ->
                                Row(
                                    Modifier.fillMaxWidth().clip(AimShapes.md)
                                        .clickable {
                                            showCardPicker = false
                                            cardFilter = ""
                                            viewModel.sendCard(friend.friendUserID, friend.displayName, friend.faceURL)
                                        }
                                        .padding(vertical = 8.dp, horizontal = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    AimAvatar(name = friend.displayName, url = friend.faceURL, size = 36.dp)
                                    Spacer(Modifier.width(10.dp))
                                    Text(friend.displayName, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showCardPicker = false }) { Text("取消") } },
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

    previewImage?.let { (msg, image) ->
        ImagePreviewDialog(
            body = image,
            mediaBaseUrl = s.mediaBaseUrl,
            onDismiss = { previewImage = null },
            onSave = {
                val target = image.url.ifBlank { image.thumbUrl }
                saveImageToGallery(context, target, s.mediaBaseUrl, image.name, scope) { ok ->
                    viewModel.showNotice(if (ok) "图片已保存到相册" else "保存失败，请检查存储权限或网络")
                }
            },
            onForward = {
                previewImage = null
                viewModel.loadForwardTargets()
                forwardImage = image
                showForwardPicker = true
            },
            onFavoriteSticker = { viewModel.addChatImageAsSticker(image, "custom_sticker") },
            onLocate = {
                previewImage = null
                val idx = rows.indexOfFirst { it is ChatRow.MessageRow && it.message.let { m -> m.clientMsgID == msg.clientMsgID } }
                if (idx >= 0) scope.launch { listState.animateScrollToItem(idx) }
            },
        )
    }

    fullText?.let { (sender, text) ->
        FullTextPageDialog(sender = sender, text = text, onDismiss = { fullText = null })
    }

    if (s.searchOpen) {
        ChatSearchDialog(
            query = s.searchQuery,
            filter = s.searchFilter,
            searching = s.searching,
            results = s.searchResults,
            me = resolvedMe,
            isGroup = s.isGroup,
            onQueryChange = viewModel::setSearchQuery,
            onFilterChange = viewModel::setSearchFilter,
            onClose = viewModel::closeSearch,
            onPick = { msg ->
                viewModel.closeSearch()
                val idx = rows.indexOfFirst { it is ChatRow.MessageRow && it.message.let { m -> m.clientMsgID == msg.clientMsgID } }
                if (idx >= 0) scope.launch { listState.animateScrollToItem(idx) }
            },
        )
    }

    if (s.mentionPickerOpen) {
        MentionPickerDialog(
            members = s.mentionMembers,
            query = s.mentionQuery,
            canAtAll = s.mentionCanAtAll,
            onQueryChange = viewModel::setMentionQuery,
            onPickMember = { m -> viewModel.selectMention(MentionTypes.USER, m.userID, m.displayName) },
            onPickAll = { viewModel.selectMention(MentionTypes.ALL, "", MentionTypes.ALL_NAME) },
            onDismiss = viewModel::closeMentionPicker,
        )
    }

    if (showBgPicker) {
        AimChatBackgroundDialog(current = s.chatBackground, onDismiss = { showBgPicker = false }) { index ->
            showBgPicker = false
            viewModel.setChatBackground(index)
        }
    }

    if (showForwardPicker) {
        ForwardTargetDialog(
            targets = s.forwardTargets,
            loading = s.loadingForwardTargets,
            title = when {
                forwardImage != null -> "转发图片到"
                forwardSingle != null -> "转发到"
                else -> "逐条转发到"
            },
            onDismiss = { showForwardPicker = false; forwardImage = null; forwardSingle = null },
            onPick = { target ->
                val image = forwardImage
                val single = forwardSingle
                showForwardPicker = false
                forwardImage = null
                forwardSingle = null
                when {
                    image != null -> viewModel.forwardImage(image.url.ifBlank { image.thumbUrl }, image.name, target.conversationID)
                    single != null -> viewModel.forwardMessage(single, target.conversationID)
                    else -> viewModel.forwardSelected(target.conversationID)
                }
            },
        )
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
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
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

/** 加号面板：微信式 4 列 × 2 行，超过 8 项右滑翻页（图片 / 拍摄 / 视频 / 文件 / 位置 / 名片） */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AttachmentPanel(
    onPickImage: () -> Unit,
    onTakePhoto: () -> Unit,
    onPickVideo: () -> Unit,
    onPickFile: () -> Unit,
    onPickLocation: () -> Unit,
    onPickCard: () -> Unit,
) {
    data class AttachmentAction(val icon: ImageVector, val title: String, val onClick: () -> Unit)

    val actions = remember(onPickImage, onTakePhoto, onPickVideo, onPickFile, onPickLocation, onPickCard) {
        listOf(
            AttachmentAction(Icons.Rounded.Image, "图片", onPickImage),
            AttachmentAction(Icons.Rounded.PhotoCamera, "拍摄", onTakePhoto),
            AttachmentAction(Icons.Rounded.Movie, "视频", onPickVideo),
            AttachmentAction(Icons.Rounded.Description, "文件", onPickFile),
            AttachmentAction(Icons.Rounded.LocationOn, "位置", onPickLocation),
            AttachmentAction(Icons.Rounded.ContactPage, "名片", onPickCard),
        )
    }
    val pages = remember(actions) { actions.chunked(PER_PAGE) }
    val pagerState = rememberPagerState(pageCount = { pages.size })

    Surface(color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 14.dp)) {
            HorizontalPager(state = pagerState, modifier = Modifier.fillMaxWidth()) { page ->
                val chunk = pages.getOrElse(page) { emptyList() }
                Column(Modifier.fillMaxWidth()) {
                    chunk.chunked(COLUMNS).forEach { rowItems ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
                            rowItems.forEach { action ->
                                AttachmentGridItem(action.icon, action.title, Modifier.weight(1f), action.onClick)
                            }
                            repeat(COLUMNS - rowItems.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                repeat(pages.size) { index ->
                    val active = pagerState.currentPage == index
                    Box(
                        Modifier
                            .padding(horizontal = 3.dp)
                            .size(if (active) 7.dp else 6.dp)
                            .clip(CircleShape)
                            .background(
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (active) 0.55f else 0.25f),
                            ),
                    )
                }
            }
        }
    }
}

private const val COLUMNS = 4
private const val PER_PAGE = COLUMNS * 2

@Composable
private fun AttachmentGridItem(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Column(
        modifier = modifier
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

/**
 * 微信式消息操作悬浮菜单：贴着被长按的气泡弹出，深色圆角条 + 横向图标动作。
 * 动作顺序与微信一致：复制 / 转发 / 多选 / 引用 / 撤回（仅在 2 分钟内、本人发的消息上出现）。
 */
@Composable
private fun MessageActionMenu(
    message: ChatMessage,
    me: String,
    onDismiss: () -> Unit,
    onCopy: () -> Unit,
    onForward: () -> Unit,
    onSelect: () -> Unit,
    onQuote: () -> Unit,
    onRevoke: () -> Unit,
    onDetail: () -> Unit,
    onFavoriteSticker: (() -> Unit)? = null,
    /** 长按快捷回应：null 表示该消息不允许回应（未同步 / 已撤回 / 系统消息） */
    onReact: ((String) -> Unit)? = null,
    reactionBusy: Set<String> = emptySet(),
    /** 媒体保存：图片=保存图片、视频=保存视频、文件=保存到本地（文案由调用方按消息类型给出） */
    saveMediaLabel: String? = null,
    onSaveMedia: (() -> Unit)? = null,
) {
    val decoded = MessageContent.decode(message)
    val canCopy = decodedText(message).isNotBlank()
    val canQuote = decoded is MessageBody.Text || decoded is MessageBody.AtText || decoded is MessageBody.Quote
    var now by remember(message.clientMsgID) { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(message.clientMsgID) {
        while (true) {
            delay(250)
            now = System.currentTimeMillis()
        }
    }
    val canRevoke = MessageRevokePolicy.canRevoke(message, me, now)
    val canForward = decoded is MessageBody.Text || decoded is MessageBody.AtText || decoded is MessageBody.Quote
    // 撤回消息、系统提示、还没同步到服务端的本地消息都不允许回应
    val canReact = onReact != null && ReactionProtocol.canReact(message.serverMsgID, message.isRevoked) &&
        message.contentType != ContentTypes.REVOKE && message.contentType != ContentTypes.REVOKE_NOTIFICATION &&
        message.contentType != ContentTypes.TYPING

    Popup(
        popupPositionProvider = MessageMenuPositionProvider,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = AimColor.TextTertiary,
            shadowElevation = 8.dp,
        ) {
            Column {
                if (canReact) {
                    ReactionQuickBar(
                        onReact = { onReact?.invoke(it) },
                        busyEmojis = reactionBusy,
                    )
                    HorizontalDivider(color = Color.White.copy(alpha = 0.12f))
                }
                Row(
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (canCopy) MenuAction(Icons.Rounded.ContentCopy, "复制", onCopy)
                    if (canForward) MenuAction(Icons.Rounded.Forward, "转发", onForward)
                    MenuAction(Icons.Rounded.Check, "多选", onSelect)
                    if (canQuote) MenuAction(Icons.Rounded.FormatQuote, "引用", onQuote)
                    if (canRevoke) MenuAction(Icons.Rounded.Undo, "撤回", onRevoke)
                    val canFavorite = onFavoriteSticker != null && (decoded is MessageBody.Image || decoded is MessageBody.Sticker)
                    if (canFavorite) MenuAction(Icons.Rounded.Add, "收藏表情", onFavoriteSticker!!)
                    if (saveMediaLabel != null && onSaveMedia != null) {
                        MenuAction(Icons.Rounded.Download, saveMediaLabel, onSaveMedia)
                    }
                    MenuAction(Icons.Rounded.Info, "详情", onDetail)
                }
            }
        }
    }
}

@Composable
private fun MenuAction(icon: ImageVector, title: String, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .width(56.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, contentDescription = title, tint = Color.White, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(4.dp))
        Text(title, style = MaterialTheme.typography.labelSmall, color = Color.White)
    }
}

/** 悬浮菜单定位：盖在被长按的那条消息上（微信效果），超出屏幕时自动收进可见区域。 */
private object MessageMenuPositionProvider : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val x = (anchorBounds.left + anchorBounds.width / 2 - popupContentSize.width / 2)
            .coerceIn(8, (windowSize.width - popupContentSize.width - 8).coerceAtLeast(8))
        val y = (anchorBounds.top + (anchorBounds.height - popupContentSize.height) / 2)
            .coerceIn(96, (windowSize.height - popupContentSize.height - 24).coerceAtLeast(96))
        return IntOffset(x, y)
    }
}

@Composable
private fun DetailLine(label: String, value: String) {
    Row {
        Text("$label：", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value.ifBlank { "-" }, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
    }
}

/**
 * 长按菜单里的媒体保存动作：图片→相册、视频→相册、文件→下载目录。
 * 返回「菜单文案 to 执行体」，非媒体消息返回 null（菜单里就不出现这一项）。
 */
private fun mediaSaveAction(
    context: Context,
    message: ChatMessage,
    mediaBaseUrl: String,
): Pair<String, () -> Unit>? {
    fun mimeOf(name: String, url: String, fallback: String): String {
        val ext = name.substringAfterLast('.', "").ifBlank { url.substringBefore('?').substringAfterLast('.', "") }.lowercase()
        return when (ext) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "heic" -> "image/heic"
            "mp4" -> "video/mp4"
            "mov" -> "video/quicktime"
            "mkv" -> "video/x-matroska"
            else -> fallback
        }
    }
    return when (val body = MessageContent.decode(message)) {
        is MessageBody.Image -> "保存图片" to {
            MediaSaveTask.save(
                context = context,
                url = MediaUrl.resolve(body.url, mediaBaseUrl),
                displayName = body.name.ifBlank { "aim_image_${System.currentTimeMillis()}.jpg" },
                mime = mimeOf(body.name, body.url, "image/jpeg"),
            )
        }
        is MessageBody.Video -> "保存视频" to {
            MediaSaveTask.save(
                context = context,
                url = MediaUrl.resolve(body.url, mediaBaseUrl),
                displayName = body.name.ifBlank { "aim_video_${System.currentTimeMillis()}.mp4" },
                mime = mimeOf(body.name, body.url, "video/mp4"),
            )
        }
        is MessageBody.File -> "保存到本地" to {
            MediaSaveTask.save(
                context = context,
                url = MediaUrl.resolve(body.url, mediaBaseUrl),
                displayName = body.name.ifBlank { "aim_file_${System.currentTimeMillis()}" },
                mime = body.mime.ifBlank { "application/octet-stream" },
            )
        }
        else -> null
    }
}

private fun decodedText(msg: ChatMessage): String = when (val b = MessageContent.decode(msg)) {
    is MessageBody.Text -> b.text
    is MessageBody.AtText -> b.text
    is MessageBody.Quote -> b.text
    is MessageBody.Notice -> b.label
    is MessageBody.Location -> "${b.description} ${b.latitude}, ${b.longitude}"
    is MessageBody.Card -> "${b.nickname} (${b.userID})"
    is MessageBody.File -> b.name
    else -> ""
}

// ---------------------------------------------------------------------------
// 聊天背景的配色与选择弹窗复用 core:design 的 AimChatBackgroundDialog（会话级与全局默认共用）
// ---------------------------------------------------------------------------

// ---------------------------------------------------------------------------
// 聊天内查找聊天记录（按关键词 + 分类筛选）
// ---------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatSearchDialog(
    query: String,
    filter: com.aim.core.sdk.HistoryFilter,
    searching: Boolean,
    results: List<ChatMessage>,
    me: String,
    isGroup: Boolean,
    onQueryChange: (String) -> Unit,
    onFilterChange: (com.aim.core.sdk.HistoryFilter) -> Unit,
    onClose: () -> Unit,
    onPick: (ChatMessage) -> Unit,
) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().statusBarsPadding()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onClose) { Icon(Icons.Rounded.ArrowBack, contentDescription = "返回") }
                    Box(Modifier.weight(1f)) {
                        AimTextField(
                            value = query,
                            onValueChange = onQueryChange,
                            label = "搜索聊天记录",
                        )
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    com.aim.core.sdk.HistoryFilter.values().forEach { f ->
                        val selected = f == filter
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.clickable { onFilterChange(f) },
                        ) {
                            Text(
                                f.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
                when {
                    searching -> AimLoading("正在查找…")
                    results.isEmpty() -> AimEmptyState(
                        title = if (query.isBlank()) "没有匹配的聊天记录" else "没有找到「$query」",
                        message = "查找范围为本机已同步的最近 300 条消息",
                    )
                    else -> LazyColumn(Modifier.fillMaxSize()) {
                        items(results, key = { it.clientMsgID.ifBlank { it.serverMsgID } }) { msg ->
                            Column(
                                Modifier.fillMaxWidth().clickable { onPick(msg) }.padding(horizontal = 16.dp, vertical = 10.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        if (msg.sendID == me) "我" else msg.senderNickname.ifBlank { if (isGroup) "群成员" else "对方" },
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Spacer(Modifier.weight(1f))
                                    Text(AimFormat.time(msg.sendTime), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    searchPreview(msg),
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MentionPickerDialog(
    members: List<GroupMember>,
    query: String,
    canAtAll: Boolean,
    onQueryChange: (String) -> Unit,
    onPickMember: (GroupMember) -> Unit,
    onPickAll: () -> Unit,
    onDismiss: () -> Unit,
) {
    val keyword = query.trim().removePrefix("@")
    val filtered = remember(members, keyword) {
        if (keyword.isBlank()) members else members.filter {
            it.displayName.contains(keyword, ignoreCase = true) || it.userID.contains(keyword, ignoreCase = true)
        }
    }
    val showAll = canAtAll && (keyword.isBlank() || MentionTypes.ALL_NAME.contains(keyword, ignoreCase = true))
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择要@的成员", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(Modifier.fillMaxWidth()) {
                AimTextField(query, onQueryChange, label = "搜索群成员")
                Spacer(Modifier.height(8.dp))
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
                    if (showAll) {
                        item(key = "__mention_all__") {
                            Row(
                                Modifier.fillMaxWidth().clickable { onPickAll() }.padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(36.dp)) {
                                    Box(contentAlignment = Alignment.Center) { Text("@", fontWeight = FontWeight.Bold) }
                                }
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text("@所有人", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                                    Text("提醒群内全部成员", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                    if (filtered.isEmpty() && !showAll) {
                        item(key = "__mention_empty__") {
                            Text("没有匹配的群成员", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 12.dp))
                        }
                    }
                    items(filtered, key = { it.userID }) { m ->
                        Row(
                            Modifier.fillMaxWidth().clickable { onPickMember(m) }.padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AimAvatar(m.displayName, m.faceURL, size = 36.dp)
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text(m.displayName, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(m.roleLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

private fun searchPreview(msg: ChatMessage): String = when (val b = MessageContent.decode(msg)) {
    is MessageBody.Image -> "[图片] ${b.name}"
    is MessageBody.Video -> "[视频] ${b.name}"
    is MessageBody.File -> "[文件] ${b.name}"
    is MessageBody.Voice -> "[语音] ${if (b.duration > 0) "${b.duration}″" else ""}"
    is MessageBody.Location -> "[位置] ${b.description}"
    is MessageBody.Card -> "[名片] ${b.nickname}"
    is MessageBody.Quote -> b.text
    is MessageBody.Text -> b.text
    is MessageBody.AtText -> b.text
    is MessageBody.Notice -> b.label
    else -> msg.preview
}

// ---------------------------------------------------------------------------
// 转发目标选择
// ---------------------------------------------------------------------------

@Composable
private fun ForwardTargetDialog(
    targets: List<com.aim.core.model.ConversationItem>,
    loading: Boolean,
    title: String,
    onDismiss: () -> Unit,
    onPick: (com.aim.core.model.ConversationItem) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            when {
                loading && targets.isEmpty() -> Text("正在加载会话…", style = MaterialTheme.typography.bodySmall)
                targets.isEmpty() -> Text("暂无其他会话可转发", style = MaterialTheme.typography.bodySmall)
                else -> LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                    items(targets, key = { it.conversationID }) { item ->
                        // 与消息列表一致：没有名字的会话按类型兜底，避免出现空白行
                        val label = item.title.ifBlank { if (item.isGroup) "群聊" else "用户" }
                        Row(
                            Modifier.fillMaxWidth().clip(AimShapes.md).clickable { onPick(item) }.padding(vertical = 8.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AimAvatar(name = label, url = item.faceURL, size = 36.dp)
                            Spacer(Modifier.width(10.dp))
                            Text(label, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("取消") } },
        shape = AimShapes.lg,
    )
}

// ---------------------------------------------------------------------------
// 保存图片到相册
// ---------------------------------------------------------------------------

private fun saveImageToGallery(
    context: Context,
    url: String,
    base: String,
    name: String,
    scope: kotlinx.coroutines.CoroutineScope,
    onDone: (Boolean) -> Unit,
) {
    scope.launch {
        val ok = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val resolved = MediaUrl.resolve(url, base)
                val bitmap = if (resolved.startsWith("http", true)) {
                    val conn = com.aim.core.common.AimTls.openConnection(context, resolved)
                    conn.connectTimeout = 15_000
                    conn.readTimeout = 20_000
                    conn.getInputStream().use { android.graphics.BitmapFactory.decodeStream(it) }
                } else {
                    context.contentResolver.openInputStream(Uri.parse(resolved))?.use { android.graphics.BitmapFactory.decodeStream(it) }
                } ?: return@runCatching false

                val fileName = name.ifBlank { "AIM_${System.currentTimeMillis()}.jpg" }
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                    val values = android.content.ContentValues().apply {
                        put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, fileName)
                        put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                        put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, "Pictures/AIM")
                    }
                    val uri = context.contentResolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                        ?: return@runCatching false
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 95, out)
                    } ?: return@runCatching false
                    true
                } else {
                    val dir = File(context.getExternalFilesDir(null), "Pictures").apply { mkdirs() }
                    val out = File(dir, fileName)
                    out.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 95, it) }
                    true
                }
            }.getOrDefault(false)
        }
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { onDone(ok) }
    }
}