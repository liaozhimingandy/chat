package com.aim.feature.conversations

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.aim.core.common.AimFormat
import com.aim.core.design.components.AimAvatar
import com.aim.core.design.components.AimBadge
import com.aim.core.design.components.AimConfirmDialog
import com.aim.core.design.components.AimEmptyState
import com.aim.core.design.components.AimErrorState
import com.aim.core.design.components.AimGroupAvatar
import com.aim.core.design.components.AimInfoBanner
import com.aim.core.design.components.AimLoading
import com.aim.core.design.components.AimSearchField
import com.aim.core.design.components.AimTextField
import com.aim.core.design.theme.AimColor
import com.aim.core.design.theme.AimShapes
import com.aim.core.model.ConversationItem
import com.aim.core.sdk.SdkConnectionState

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun ConversationsScreen(
    onOpenChat: (String) -> Unit,
    onOpenSearch: () -> Unit,
    viewModel: ConversationsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    var showSearch by remember { mutableStateOf(false) }
    var showNewChat by remember { mutableStateOf(false) }
    var newPeerID by remember { mutableStateOf("") }
    var clearTarget by remember { mutableStateOf<ConversationItem?>(null) }
    var menuConvID by remember { mutableStateOf<String?>(null) }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("消息", style = MaterialTheme.typography.headlineMedium)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(connectionColor(state.connection)))
                        Spacer(Modifier.width(6.dp))
                        Text(state.connection.label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (state.totalUnread > 0) {
                            Spacer(Modifier.width(8.dp))
                            Text("${state.totalUnread} 条未读", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Medium)
                        }
                    }
                }
                IconButton(onClick = { showSearch = !showSearch }) { Icon(Icons.Rounded.Search, contentDescription = "搜索") }
                IconButton(onClick = viewModel::refresh) { Icon(Icons.Rounded.Refresh, contentDescription = "刷新") }
            }

            if (showSearch || state.searchQuery.isNotBlank()) {
                AimSearchField(
                    value = state.searchQuery,
                    onValueChange = viewModel::setQuery,
                    placeholder = "搜索会话名称或消息预览",
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            if (state.error != null) {
                AimInfoBanner(state.error ?: "", tone = com.aim.core.design.components.AimBannerTone.ERROR, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp), actionLabel = "重试", onAction = viewModel::refresh)
            }
            if (state.message != null) {
                AimInfoBanner(state.message ?: "", tone = com.aim.core.design.components.AimBannerTone.WARNING, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp), actionLabel = "关闭", onAction = viewModel::clearMessage)
            }

            when {
                state.loading && state.items.isEmpty() -> AimLoading("正在加载会话…")
                state.error != null && state.items.isEmpty() -> AimErrorState(state.error ?: "", onRetry = viewModel::refresh)
                state.items.isEmpty() -> AimEmptyState(
                    title = if (state.searchQuery.isBlank()) "还没有会话" else "没有匹配的会话",
                    message = if (state.searchQuery.isBlank()) "发起一个单聊，或先在通讯录添加好友" else "换个关键词试试",
                    icon = Icons.Rounded.ChatBubbleOutline,
                    actionLabel = if (state.searchQuery.isBlank()) "发起新聊天" else null,
                    onAction = if (state.searchQuery.isBlank()) ({ showNewChat = true }) else null,
                )
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(top = 4.dp, bottom = 96.dp),
                ) {
                    items(state.items, key = { it.conversationID }) { item ->
                        Box {
                            ConversationRow(
                                item = item,
                                onClick = { onOpenChat(item.conversationID) },
                                onLongClick = { menuConvID = item.conversationID },
                            )
                            DropdownMenu(expanded = menuConvID == item.conversationID, onDismissRequest = { menuConvID = null }) {
                                DropdownMenuItem(text = { Text(if (item.isPinned) "取消置顶" else "置顶会话") }, leadingIcon = { Icon(Icons.Rounded.PushPin, null) }, onClick = {
                                    menuConvID = null; viewModel.setPinned(item.conversationID, !item.isPinned)
                                })
                                DropdownMenuItem(text = { Text(if (item.muted) "关闭免打扰" else "开启免打扰") }, leadingIcon = { Icon(Icons.Rounded.NotificationsOff, null) }, onClick = {
                                    menuConvID = null; viewModel.setMuted(item.conversationID, !item.muted)
                                })
                                DropdownMenuItem(text = { Text("标记已读") }, leadingIcon = { Icon(Icons.Rounded.Edit, null) }, onClick = {
                                    menuConvID = null; viewModel.markRead(item.conversationID)
                                })
                                DropdownMenuItem(text = { Text("清空记录") }, onClick = {
                                    menuConvID = null; clearTarget = item
                                })
                                DropdownMenuItem(text = { Text("删除会话（SDK 缺口）", color = MaterialTheme.colorScheme.error) }, onClick = {
                                    menuConvID = null; viewModel.deleteConversation(item.conversationID)
                                })
                            }
                        }
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = { showNewChat = true },
            modifier = Modifier.align(Alignment.BottomEnd).padding(18.dp),
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            shape = CircleShape,
        ) { Icon(Icons.Rounded.Add, contentDescription = "发起新聊天") }
    }

    if (showNewChat) {
        AlertDialog(
            onDismissRequest = { showNewChat = false },
            title = { Text("发起单聊") },
            text = {
                Column {
                    Text("输入对方用户 ID（不需要先加好友也可尝试由服务端陌生人策略裁决）", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(10.dp))
                    AimTextField(value = newPeerID, onValueChange = { newPeerID = it }, label = "对方用户 ID")
                }
            },
            confirmButton = {
                TextButton(enabled = newPeerID.isNotBlank(), onClick = {
                    val conv = viewModel.directConversationID(newPeerID)
                    showNewChat = false
                    onOpenChat(conv)
                }) { Text("进入聊天") }
            },
            dismissButton = { TextButton(onClick = { showNewChat = false }) { Text("取消") } },
            shape = AimShapes.lg,
        )
    }

    clearTarget?.let { target ->
        AimConfirmDialog(
            title = "清空聊天记录",
            message = "将清空与「${target.title}」的服务端会话消息，操作不可撤销。",
            confirmText = "清空",
            danger = true,
            onConfirm = { viewModel.clearHistory(target.conversationID); clearTarget = null },
            onDismiss = { clearTarget = null },
        )
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ConversationRow(item: ConversationItem, onClick: () -> Unit, onLongClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (item.isGroup) {
            AimGroupAvatar(names = item.memberNames.ifEmpty { listOf(item.title) }, size = 50.dp)
        } else {
            AimAvatar(name = item.title, url = item.faceURL, size = 50.dp)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (item.isPinned) {
                    Icon(Icons.Rounded.PushPin, contentDescription = "已置顶", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                }
                Text(item.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Text(AimFormat.time(item.previewTime), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(3.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                val previewText = when {
                    item.draft.isNotBlank() -> "草稿：${item.draft.replace("\n", " ")}"
                    item.failed -> "发送失败：${item.preview}"
                    else -> item.preview
                }
                Text(
                    previewText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (item.draft.isNotBlank()) MaterialTheme.colorScheme.primary else if (item.failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                if (item.muted) {
                    Icon(Icons.Rounded.NotificationsOff, contentDescription = "免打扰", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                }
                AimBadge(item.unreadCount, muted = item.muted)
            }
        }
    }
}

private fun connectionColor(state: SdkConnectionState) = when (state) {
    SdkConnectionState.CONNECTED -> AimColor.Success
    SdkConnectionState.CONNECTING, SdkConnectionState.READY -> AimColor.Warning
    SdkConnectionState.FAILED, SdkConnectionState.KICKED -> AimColor.Danger
    else -> AimColor.InkSecondary
}