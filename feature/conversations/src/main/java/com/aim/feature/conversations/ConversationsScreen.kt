package com.aim.feature.conversations

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.rounded.GroupAdd
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import com.aim.core.common.NetworkStatus
import com.aim.core.design.components.AimAvatar
import com.aim.core.design.components.AimBadge
import com.aim.core.design.components.AimCenteredTopBar
import com.aim.core.design.components.AimConfirmDialog
import com.aim.core.design.components.AimEmptyState
import com.aim.core.design.components.AimErrorState
import com.aim.core.design.components.AimGroupAvatar
import com.aim.core.design.components.AimGroupAvatarGrid
import com.aim.core.design.components.AimInfoBanner
import com.aim.core.design.components.AimLoading
import com.aim.core.design.components.AimTextField
import com.aim.core.design.theme.AimColor
import com.aim.core.design.theme.AimShapes
import com.aim.core.model.ConversationItem
import com.aim.core.model.Friend
import com.aim.core.sdk.SdkConnectionState

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun ConversationsScreen(
    onOpenChat: (String) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenScan: () -> Unit = {},
    onAddFriend: () -> Unit = {},
    viewModel: ConversationsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    val networkOnline by NetworkStatus.online.collectAsState()
    var showPlusMenu by remember { mutableStateOf(false) }
    var showNewChat by remember { mutableStateOf(false) }
    var showCreateGroup by remember { mutableStateOf(false) }
    var selectedGroupMembers by remember { mutableStateOf(setOf<String>()) }
    var newChatFilter by remember { mutableStateOf("") }
    var groupFilter by remember { mutableStateOf("") }
    var clearTarget by remember { mutableStateOf<ConversationItem?>(null) }
    var menuConvID by remember { mutableStateOf<String?>(null) }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            AimCenteredTopBar(
                title = "消息",
                // 断网时由下方横幅统一提示，标题副文案不再重复
                subtitle = if (!networkOnline || state.connection == SdkConnectionState.CONNECTED) null else state.connection.label,
                actions = {
                    IconButton(onClick = onOpenSearch) { Icon(Icons.Rounded.Search, contentDescription = "搜索") }
                    Box {
                        IconButton(onClick = { showPlusMenu = true }) { Icon(Icons.Rounded.Add, contentDescription = "更多操作") }
                        DropdownMenu(expanded = showPlusMenu, onDismissRequest = { showPlusMenu = false }) {
                            DropdownMenuItem(
                                text = { Text("发起群聊") },
                                leadingIcon = { Icon(Icons.Rounded.GroupAdd, null) },
                                onClick = {
                                    showPlusMenu = false
                                    selectedGroupMembers = emptySet()
                                    groupFilter = ""
                                    viewModel.refreshFriends()
                                    showCreateGroup = true
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("添加好友") },
                                leadingIcon = { Icon(Icons.Rounded.PersonAdd, null) },
                                onClick = {
                                    showPlusMenu = false
                                    onAddFriend()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("扫一扫") },
                                leadingIcon = { Icon(Icons.Rounded.QrCodeScanner, null) },
                                onClick = {
                                    showPlusMenu = false
                                    onOpenScan()
                                },
                            )
                        }
                    }
                },
            )

            if (!networkOnline) {
                com.aim.core.design.components.AimNetworkBanner("当前网络不可用，请检查你的网络设置")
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
                    title = "还没有会话",
                    message = "从通讯录选择好友发起聊天，或选择一个好友创建群聊",
                    icon = Icons.Rounded.ChatBubbleOutline,
                    actionLabel = "发起新聊天",
                    onAction = {
                        newChatFilter = ""
                        viewModel.refreshFriends()
                        showNewChat = true
                    },
                )
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(top = 4.dp, bottom = 96.dp),
                ) {
                    items(state.items, key = { it.conversationID }) { item ->
                        Box {
                            ConversationRow(
                                item = item,
                                groupAvatars = state.groupAvatars[item.peerID].orEmpty(),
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
                                if (item.unreadCount > 0) {
                                    DropdownMenuItem(text = { Text("标记已读") }, leadingIcon = { Icon(Icons.Rounded.Edit, null) }, onClick = {
                                        menuConvID = null; viewModel.markRead(item.conversationID)
                                    })
                                }
                                DropdownMenuItem(text = { Text("清空本机聊天记录") }, onClick = {
                                    menuConvID = null; clearTarget = item
                                })
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateGroup) {
        AlertDialog(
            onDismissRequest = { showCreateGroup = false },
            title = { Text("发起群聊") },
            text = {
                Column {
                    FriendPickerList(
                        friends = state.friends,
                        filter = groupFilter,
                        onFilterChange = { groupFilter = it },
                        selectedIDs = selectedGroupMembers,
                        multiSelect = true,
                        onToggle = { id ->
                            selectedGroupMembers = if (id in selectedGroupMembers) selectedGroupMembers - id else selectedGroupMembers + id
                        },
                        onPick = {},
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = selectedGroupMembers.isNotEmpty(),
                    onClick = {
                        val members = selectedGroupMembers.toList()
                        showCreateGroup = false
                        selectedGroupMembers = emptySet()
                        viewModel.createGroup("", members) { convID -> onOpenChat(convID) }
                    },
                ) { Text("创建并进入") }
            },
            dismissButton = { TextButton(onClick = { showCreateGroup = false }) { Text("取消") } },
            shape = AimShapes.lg,
        )
    }

    if (showNewChat) {
        AlertDialog(
            onDismissRequest = { showNewChat = false },
            title = { Text("发起单聊") },
            text = {
                Column {
                    Text("从好友列表选择一位联系人发起聊天。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(6.dp))
                    FriendPickerList(
                        friends = state.friends,
                        filter = newChatFilter,
                        onFilterChange = { newChatFilter = it },
                        selectedIDs = emptySet(),
                        multiSelect = false,
                        onToggle = {},
                        onPick = { friend ->
                            showNewChat = false
                            onOpenChat(viewModel.directConversationID(friend.friendUserID))
                        },
                    )
                }
            },
            confirmButton = { TextButton(onClick = { showNewChat = false }) { Text("取消") } },
            shape = AimShapes.lg,
        )
    }

    clearTarget?.let { target ->
        AimConfirmDialog(
            title = "清空本机聊天记录",
            message = "仅清空与「${target.title}」保存在本机的聊天记录，不会删除服务端历史消息，其他设备不受影响。确定继续吗？",
            confirmText = "清空本机记录",
            danger = true,
            onConfirm = { viewModel.clearHistory(target.conversationID); clearTarget = null },
            onDismiss = { clearTarget = null },
        )
    }
}

@Composable
private fun FriendPickerList(
    friends: List<Friend>,
    filter: String,
    onFilterChange: (String) -> Unit,
    selectedIDs: Set<String>,
    multiSelect: Boolean,
    onToggle: (String) -> Unit,
    onPick: (Friend) -> Unit,
) {
    AimTextField(value = filter, onValueChange = onFilterChange, label = "搜索好友", placeholder = "昵称或 AIM ID")
    Spacer(Modifier.height(6.dp))
    if (friends.isEmpty()) {
        Text(
            "暂无好友，请先到通讯录添加好友。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 12.dp),
        )
        return
    }
    val filtered = remember(friends, filter) {
        if (filter.isBlank()) friends else friends.filter {
            it.displayName.contains(filter, true) || it.friendUserID.contains(filter, true)
        }
    }
    if (filtered.isEmpty()) {
        Text(
            "没有匹配的好友",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 12.dp),
        )
        return
    }
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 280.dp)) {
        items(filtered, key = { it.friendUserID }) { friend ->
            Row(
                Modifier.fillMaxWidth()
                    .clickable { if (multiSelect) onToggle(friend.friendUserID) else onPick(friend) }
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (multiSelect) {
                    Checkbox(
                        checked = friend.friendUserID in selectedIDs,
                        onCheckedChange = { onToggle(friend.friendUserID) },
                    )
                }
                AimAvatar(friend.displayName, friend.faceURL, size = 38.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(friend.displayName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("AIM ID：${friend.friendUserID}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ConversationRow(
    item: ConversationItem,
    groupAvatars: List<Pair<String, String>>,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 群名可以留空（未设置），列表里运行时回退成「群聊」，不把人数写进名称
        val displayTitle = item.title.ifBlank { if (item.isGroup) "群聊" else "用户" }
        if (item.isGroup) {
            // 群头像用成员前 4 人的头像拼图（微信式）；成员还没拉到就先显示「群聊」图标
            AimGroupAvatarGrid(members = groupAvatars, size = 50.dp)
        } else {
            AimAvatar(name = displayTitle, url = item.faceURL, size = 50.dp)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (item.isPinned) {
                    Icon(Icons.Rounded.PushPin, contentDescription = "已置顶", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                }
                Text(displayTitle, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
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
    SdkConnectionState.CONNECTING, SdkConnectionState.RECONNECTING, SdkConnectionState.READY -> AimColor.Warning
    SdkConnectionState.FAILED, SdkConnectionState.KICKED, SdkConnectionState.TOKEN_EXPIRED,
    SdkConnectionState.DISCONNECTED -> AimColor.Danger
    else -> AimColor.InkSecondary
}