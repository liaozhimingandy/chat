package com.aim.feature.chat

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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ForwardToInbox
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.EmojiEmotions
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MoreVert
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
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
import com.aim.core.model.CapabilityNotes
import com.aim.core.model.ChatMessage
import com.aim.core.model.MessageBody
import com.aim.core.model.MessageContent
import com.aim.core.model.MessageStatus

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
    viewModel: ChatViewModel = hiltViewModel(),
) {
    val s by viewModel.state.collectAsState()
    val listState = rememberLazyListState()
    val clipboard = LocalClipboardManager.current
    val resolvedMe = remember(s.conversationID) { viewModel.currentUserID() }

    var actionMessage by remember { mutableStateOf<ChatMessage?>(null) }
    var detailMessage by remember { mutableStateOf<ChatMessage?>(null) }
    var showInfoMenu by remember { mutableStateOf(false) }
    var lastMsgCount by remember(s.conversationID) { mutableIntStateOf(0) }
    var initialScrolled by remember(s.conversationID) { mutableStateOf(false) }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        viewModel.onMediaPicked(uri, "图片_${System.currentTimeMillis()}")
    }
    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        viewModel.onMediaPicked(uri, "视频_${System.currentTimeMillis()}")
    }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        viewModel.onMediaPicked(uri, uri?.lastPathSegment?.substringAfterLast('/') ?: "文件")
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
    LaunchedEffect(nearTop, s.isEnd) {
        if (nearTop && !s.loading && !s.isEnd) viewModel.loadMore()
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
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
                        IconButton(onClick = { viewModel.showNotice(CapabilityNotes.FORWARD_SEND) }) { Icon(Icons.AutoMirrored.Rounded.ForwardToInbox, contentDescription = "转发（不可用）") }
                        IconButton(onClick = { viewModel.showNotice("删除消息需要 callback 式 DeleteMessage，AAR 未透传回调") }) { Icon(Icons.Rounded.Delete, contentDescription = "删除（不可用）") }
                    }
                }
            } else {
                AimTopBar(
                    title = s.title.ifBlank { if (s.isGroup) "群聊" else "聊天" },
                    subtitle = when { s.isGroup -> "群聊 · 服务端权限校验"; else -> s.peerID },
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
                            IconButton(onClick = { showInfoMenu = true }) { Icon(Icons.Rounded.MoreVert, contentDescription = "更多") }
                            DropdownMenu(expanded = showInfoMenu, onDismissRequest = { showInfoMenu = false }) {
                                DropdownMenuItem(text = { Text(if (s.isGroup) "群资料与成员" else "联系人资料") }, leadingIcon = { Icon(Icons.Rounded.Info, null) }, onClick = {
                                    showInfoMenu = false
                                    onOpenInfo(s.conversationID, s.isGroup, s.peerID)
                                })
                                DropdownMenuItem(text = { Text("输入状态（SDK 缺口）") }, onClick = {
                                    showInfoMenu = false; viewModel.showNotice(CapabilityNotes.TYPING)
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

        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                s.loading && s.messages.isEmpty() -> AimLoading("正在加载消息…")
                s.messages.isEmpty() -> AimEmptyState(
                    title = "还没有消息",
                    message = if (s.isGroup) "群聊发送受 AAR 接口缺口阻断；已有历史消息会显示在这里" else "发送第一条消息开始聊天",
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
                                                    onLongClick = { viewModel.toggleSelection(msg) },
                                                    onDownloadFile = viewModel::downloadFile,
                                                )
                                            }
                                        }
                                    } else {
                                        ChatMessageRow(
                                            message = msg,
                                            me = resolvedMe,
                                            isGroup = s.isGroup,
                                            onLongClick = { actionMessage = msg },
                                            onDownloadFile = viewModel::downloadFile,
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

        if (s.isGroup) {
            AimInfoBanner(
                text = CapabilityNotes.GROUP_SEND,
                tone = AimBannerTone.WARNING,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            )
        }

        if (s.showEmoji && !s.isGroup) {
            Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
                val emojis = remember {
                    listOf("😀","😄","😁","😅","😂","🤣","😊","😇","🙂","🙃","😉","😍","🥰","😘","😜","🤗","🤔","🤭","😐","😴","😢","😭","😡","🤯","👍","👎","👏","🙏","💪","❤️","🔥","🎉","🌹","☕","✅","❌","👌","🤝","✨","🚀","😎","🤩","😋","😬","🥳","😔","😤","🙌","💯","⭐")
                }
                LazyVerticalGrid(columns = GridCells.Fixed(8), modifier = Modifier.fillMaxWidth().height(210.dp).padding(8.dp)) {
                    items(emojis) { e ->
                        Box(Modifier.padding(4.dp).size(36.dp).clip(AimShapes.sm).clickable { viewModel.appendEmoji(e) }, contentAlignment = Alignment.Center) {
                            Text(e, fontSize = 22.sp)
                        }
                    }
                }
            }
        }

        Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
            Row(
                modifier = Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                IconButton(onClick = viewModel::toggleEmoji, enabled = !s.isGroup) { Icon(Icons.Rounded.EmojiEmotions, contentDescription = "表情") }
                AimTextField(
                    value = s.draft,
                    onValueChange = viewModel::onInputChange,
                    modifier = Modifier.weight(1f),
                    placeholder = if (s.isGroup) "群聊发送被 SDK 接口缺口阻断" else "消息…",
                    enabled = !s.isGroup,
                    singleLine = false,
                    minLines = 1,
                    maxLines = 4,
                )
                IconButton(onClick = viewModel::toggleAttachmentMenu) { Icon(Icons.Rounded.AttachFile, contentDescription = "附件") }
                Surface(
                    shape = CircleShape,
                    color = if (!s.isGroup && s.draft.isNotBlank()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.padding(bottom = 4.dp).size(42.dp).clickable(enabled = !s.isGroup && s.draft.isNotBlank() && !s.sending) { viewModel.send() },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (s.sending) {
                            androidx.compose.material3.CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(
                                Icons.AutoMirrored.Rounded.Send,
                                contentDescription = "发送",
                                tint = if (!s.isGroup && s.draft.isNotBlank()) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    if (s.attachmentMenuOpen) {
        ModalBottomSheet(onDismissRequest = viewModel::toggleAttachmentMenu, containerColor = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                Text("发送附件", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(vertical = 8.dp))
                AimInfoBanner(CapabilityNotes.MEDIA_SEND, tone = AimBannerTone.WARNING, modifier = Modifier.padding(bottom = 8.dp))
                AttachmentOption(Icons.Rounded.Image, "图片", "选择图片后可预览并上传对象存储；发送被 AAR 阻断") {
                    viewModel.toggleAttachmentMenu()
                    imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }
                AttachmentOption(Icons.Rounded.Movie, "视频", "选择视频后可检查元数据；发送被 AAR 阻断") {
                    viewModel.toggleAttachmentMenu()
                    videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                }
                AttachmentOption(Icons.Rounded.Description, "文件", "选择文件后可真实上传 RustFS；发送被 AAR 阻断") {
                    viewModel.toggleAttachmentMenu()
                    filePicker.launch("*/*")
                }
                AttachmentOption(Icons.Rounded.PhotoCamera, "拍照", "相机权限已声明；AAR 无拍摄消息发送通道") { viewModel.showBlockedMedia("相机拍摄") }
                AttachmentOption(Icons.Rounded.Mic, "语音", "AAR 无语音录制/发送消息回调通道") { viewModel.showBlockedMedia("语音录制") }
                AttachmentOption(Icons.Rounded.LocationOn, "位置", "位置消息可在历史中渲染；发送被 AAR 阻断") { viewModel.showBlockedMedia("位置消息") }
                Spacer(Modifier.height(20.dp))
            }
        }
    }

    actionMessage?.let { msg ->
        MessageActionSheet(
            message = msg,
            onDismiss = { actionMessage = null },
            onCopy = {
                val text = decodedText(msg)
                if (text.isNotBlank()) {
                    clipboard.setText(AnnotatedString(text))
                    viewModel.showNotice("已复制消息文本")
                } else viewModel.showNotice("该消息没有可复制文本")
                actionMessage = null
            },
            onQuote = { viewModel.showNotice(CapabilityNotes.FORWARD_SEND); actionMessage = null },
            onForward = { viewModel.showNotice(CapabilityNotes.FORWARD_SEND); actionMessage = null },
            onSelect = { viewModel.enterSelection(msg); actionMessage = null },
            onDetail = { detailMessage = msg; actionMessage = null },
            onUnsupported = { viewModel.showNotice(CapabilityNotes.REACTION_EDIT); actionMessage = null },
        )
    }

    detailMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = { detailMessage = null },
            title = { Text("消息详情") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    DetailLine("ClientMsgID", msg.clientMsgID)
                    DetailLine("ServerMsgID", msg.serverMsgID)
                    DetailLine("发送方", msg.sendID)
                    DetailLine("接收方", msg.recvID.ifBlank { msg.groupID })
                    DetailLine("类型", msg.contentType.toString())
                    DetailLine("状态", when (msg.status) { MessageStatus.SENDING -> "发送中"; MessageStatus.FAILED -> "发送失败"; else -> "服务端已接收" })
                    DetailLine("时间", AimFormat.fullTime(msg.sendTime))
                    DetailLine("内容摘要", msg.preview)
                    DetailLine("原始载荷", msg.content.take(300))
                }
            },
            confirmButton = { TextButton(onClick = { detailMessage = null }) { Text("关闭") } },
            shape = AimShapes.lg,
        )
    }

    s.pendingMediaUri?.let { uri ->
        AlertDialog(
            onDismissRequest = viewModel::clearPendingMedia,
            title = { Text("附件预览与发送能力") },
            text = {
                Column {
                    Text(s.pendingMediaName, style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(8.dp))
                    AimInfoBanner(CapabilityNotes.MEDIA_SEND, tone = AimBannerTone.WARNING)
                    if (s.pendingUploadResult != null) {
                        Spacer(Modifier.height(8.dp))
                        AimInfoBanner(s.pendingUploadResult ?: "", tone = AimBannerTone.INFO)
                    }
                    if (s.uploadingProgress.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(s.uploadingProgress, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = !s.uploading && s.pendingUploadResult == null, onClick = viewModel::uploadPendingMedia) {
                    Text(if (s.uploading) "上传中…" else "上传到对象存储")
                }
            },
            dismissButton = { TextButton(onClick = viewModel::clearPendingMedia) { Text("关闭") } },
            shape = AimShapes.lg,
        )
    }
}

@Composable
private fun AttachmentOption(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(shape = AimShapes.sm, color = MaterialTheme.colorScheme.primaryContainer) {
            Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MessageActionSheet(
    message: ChatMessage,
    onDismiss: () -> Unit,
    onCopy: () -> Unit,
    onQuote: () -> Unit,
    onForward: () -> Unit,
    onSelect: () -> Unit,
    onDetail: () -> Unit,
    onUnsupported: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
            Text("消息操作", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(vertical = 6.dp))
            ActionRow(Icons.Rounded.ContentCopy, "复制文本", onCopy)
            ActionRow(Icons.Rounded.FormatQuote, "引用回复（AAR 阻断）", onQuote)
            ActionRow(Icons.AutoMirrored.Rounded.ForwardToInbox, "转发（AAR 阻断）", onForward)
            ActionRow(Icons.Rounded.Close, "多选", onSelect)
            ActionRow(Icons.Rounded.Info, "消息详情", onDetail)
            ActionRow(Icons.Rounded.ErrorOutline, "Reaction / 编辑（协议未支持）", onUnsupported)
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