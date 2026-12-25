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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.GroupAdd
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.MarkChatUnread
import androidx.compose.material.icons.rounded.MarkEmailRead
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.aim.core.common.AimFormat
import com.aim.core.common.NetworkStatus
import com.aim.core.design.components.AimAvatar
import com.aim.core.design.components.AimAvatarBadge
import com.aim.core.design.components.AimCenteredTopBar
import com.aim.core.design.components.AimConfirmDialog
import com.aim.core.design.components.AimEmptyState
import com.aim.core.design.components.AimErrorState
import com.aim.core.design.components.AimGroupAvatar
import com.aim.core.design.components.AimGroupAvatarGrid
import com.aim.core.design.components.AimInfoBanner
import com.aim.core.design.components.AimLoading
import com.aim.core.design.components.AimPullToRefresh
import com.aim.core.design.components.AimTextField
import com.aim.core.design.theme.AimColor
import com.aim.core.design.theme.AimShapes
import com.aim.core.model.AimDevice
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
    onOpenSystemNotices: () -> Unit = {},
    /** 再次点击「消息」tab 时自增，用于回到列表顶部（微信交互） */
    scrollTopSignal: Int = 0,
    viewModel: ConversationsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    val networkOnline by NetworkStatus.online.collectAsState()
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                // 从「系统通知/设备管理」返回消息页，或 Web 端刚登录后切回 App，都刷新设备横幅
                viewModel.refreshDevices()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val listState = rememberLazyListState()
    var showPlusMenu by remember { mutableStateOf(false) }
    var showNewChat by remember { mutableStateOf(false) }
    var showCreateGroup by remember { mutableStateOf(false) }
    var selectedGroupMembers by remember { mutableStateOf(setOf<String>()) }
    var newChatFilter by remember { mutableStateOf("") }
    var groupFilter by remember { mutableStateOf("") }
    var clearTarget by remember { mutableStateOf<ConversationItem?>(null) }
    var deleteTarget by remember { mutableStateOf<ConversationItem?>(null) }
    var hideTarget by remember { mutableStateOf<ConversationItem?>(null) }
    var confirmRevokeWeb by remember { mutableStateOf<AimDevice?>(null) }
    var menuConvID by remember { mutableStateOf<String?>(null) }
    var muteTarget by remember { mutableStateOf<ConversationItem?>(null) }
    // 顶部筛选：全部 / 未读 / 群聊（搜索框右侧漏斗图标里的选项）
    var filter by remember { mutableStateOf(ChatFilter.ALL) }
    var showFilterMenu by remember { mutableStateOf(false) }
    val unreadCount = remember(state.items) { state.items.count { it.unreadCount > 0 || it.manualUnread } }

    LaunchedEffect(scrollTopSignal) {
        if (scrollTopSignal > 0) runCatching { listState.animateScrollToItem(0) }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            AimCenteredTopBar(
                title = "消息",
                // 断网时由下方横幅统一提示，标题副文案不再重复
                subtitle = if (!networkOnline || state.connection == SdkConnectionState.CONNECTED) null else state.connection.label,
                actions = {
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

            // 断网横幅紧贴标题下方（微信消息页效果），网络恢复后自动收起
            if (!networkOnline) {
                com.aim.core.design.components.AimNetworkBanner(
                    if (state.loading && state.items.isNotEmpty()) "当前网络不可用，正在加载本地会话…"
                    else if (state.items.isNotEmpty()) "当前网络不可用，已显示本地会话记录"
                    else "当前网络不可用，请检查你的网络设置",
                )
            } else if (state.loading && state.items.isNotEmpty()) {
                // 有本地缓存时不再整页 loading，只显示顶部加载横幅，下面继续展示本地会话
                AimInfoBanner("正在加载会话…", modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
            }
            // Web/桌面端登录横幅（微信消息页「Windows 微信已登录」效果）：可一键退出该端
            state.activeWebDevice?.let { web ->
                val busy = state.revokingDeviceID == web.deviceID
                AimInfoBanner(
                    text = "Web 端已登录：${web.deviceName.ifBlank { web.deviceID }}",
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    tone = com.aim.core.design.components.AimBannerTone.INFO,
                    actionLabel = if (busy) "退出中…" else "退出登录",
                    onAction = { if (!busy) confirmRevokeWeb = web },
                )
            }

            // 微信式通栏搜索条 + 右侧筛选入口：搜索进搜索页，漏斗图标选 全部/未读/群聊
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(androidx.compose.foundation.shape.RoundedCornerShape(10.dp))
                        // 搜索条放在浅灰页面上，用白色内容面，与下方白色列表同一层级
                        .background(MaterialTheme.colorScheme.surface)
                        .clickable(onClick = onOpenSearch)
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Search, contentDescription = "搜索", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("搜索", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.width(4.dp))
                Box {
                    IconButton(onClick = { showFilterMenu = true }, modifier = Modifier.size(38.dp)) {
                        Box {
                            Icon(
                                Icons.Rounded.FilterList,
                                contentDescription = "筛选会话",
                                tint = if (filter == ChatFilter.ALL) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp),
                            )
                            // 非「全部」时右上角点一个小圆点，提示当前处于筛选中
                            if (filter != ChatFilter.ALL) {
                                Box(
                                    Modifier
                                        .align(Alignment.TopEnd)
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary),
                                )
                            }
                        }
                    }
                    DropdownMenu(expanded = showFilterMenu, onDismissRequest = { showFilterMenu = false }) {
                        ChatFilter.entries.forEach { f ->
                            val label = if (f == ChatFilter.UNREAD && unreadCount > 0) "未读（$unreadCount）" else f.label
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        label,
                                        color = if (filter == f) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                    )
                                },
                                leadingIcon = {
                                    if (filter == f) {
                                        Icon(Icons.Rounded.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                    } else {
                                        Spacer(Modifier.size(18.dp))
                                    }
                                },
                                onClick = {
                                    showFilterMenu = false
                                    filter = f
                                },
                            )
                        }
                    }
                }
            }

            if (state.error != null) {
                AimInfoBanner(state.error ?: "", tone = com.aim.core.design.components.AimBannerTone.ERROR, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp), actionLabel = "重试", onAction = viewModel::refresh)
            }
            if (state.message != null) {
                AimInfoBanner(state.message ?: "", tone = com.aim.core.design.components.AimBannerTone.WARNING, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp), actionLabel = "关闭", onAction = viewModel::clearMessage)
            }

            // 系统通知 / 陌生人也作为普通会话混排：置顶优先，其余按最后消息时间倒序
            val visibleItems = remember(state.items, filter) {
                when (filter) {
                    ChatFilter.ALL -> state.items
                    ChatFilter.UNREAD -> state.items.filter { it.unreadCount > 0 || it.manualUnread }
                    ChatFilter.GROUPS -> state.items.filter { it.isGroup }
                }
            }
            // 微信式下拉刷新：整块内容区（含空列表 / 加载失败）都包在刷新容器里。
            // 刷新容器只监听子级滚动容器的 nestedScroll 事件，所以空状态也必须放在可滚动容器里，
            // 否则列表为空时根本收不到下拉手势（旧实现空状态在刷新容器之外，下拉没反应）。
            val canPullDown = if (state.items.isEmpty() || visibleItems.isEmpty()) {
                { true }
            } else {
                { listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0 }
            }
            // 刷新指示器只属于「用户手动下拉」：后台/事件驱动的静默刷新不再让转圈一直挂着。
            var manualRefreshing by remember { mutableStateOf(false) }
            LaunchedEffect(state.refreshing) {
                if (!state.refreshing) manualRefreshing = false
            }
            AimPullToRefresh(
                refreshing = state.refreshing && manualRefreshing,
                onRefresh = {
                    manualRefreshing = true
                    viewModel.manualRefresh()
                },
                modifier = Modifier.fillMaxSize(),
                canPullDown = canPullDown,
            ) {
                when {
                    state.loading && state.items.isEmpty() -> AimLoading("正在加载会话…")
                    state.error != null && state.items.isEmpty() -> Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                    ) {
                        AimErrorState(state.error ?: "", onRetry = viewModel::refresh)
                    }
                    state.items.isEmpty() -> Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        AimEmptyState(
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
                    }
                    visibleItems.isEmpty() -> Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        AimEmptyState(
                            title = if (filter == ChatFilter.UNREAD) "没有未读消息" else "还没有群聊",
                            message = if (filter == ChatFilter.UNREAD) "所有消息都已读完" else "发起群聊后群会话会显示在这里",
                            icon = if (filter == ChatFilter.UNREAD) Icons.Rounded.MarkEmailRead else Icons.Rounded.Groups,
                        )
                    }
                    // 会话列表主体：白色内容区域，行间用细分割线，不再给每行单独套卡片
                    else -> Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.surface,
                    ) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(top = 4.dp, bottom = 96.dp),
                    ) {
                        items(visibleItems, key = { it.conversationID }) { item ->
                            Box {
                                ConversationRow(
                                    item = item,
                                    groupAvatars = state.groupAvatars[item.peerID].orEmpty(),
                                    onClick = {
                                        if (item.isSystem) onOpenSystemNotices() else onOpenChat(item.conversationID)
                                    },
                                    onLongClick = { menuConvID = item.conversationID },
                                )
                                // 会话之间一条很淡的分隔线（从文字左边起，和微信列表观感接近），最后一条不画
                                if (item.conversationID != visibleItems.lastOrNull()?.conversationID) {
                                    HorizontalDivider(
                                        modifier = Modifier
                                            .align(Alignment.BottomStart)
                                            .fillMaxWidth()
                                            .padding(start = 78.dp),
                                        thickness = 0.6.dp,
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                                    )
                                }
                                DropdownMenu(expanded = menuConvID == item.conversationID, onDismissRequest = { menuConvID = null }) {
                                    if (item.isSystem) {
                                        DropdownMenuItem(
                                            text = { Text("清除通知") },
                                            leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null) },
                                            onClick = {
                                                menuConvID = null
                                                viewModel.clearSystemNotice()
                                            },
                                        )
                                        } else {
                                    DropdownMenuItem(text = { Text(if (item.isPinned) "取消置顶" else "置顶会话") }, leadingIcon = { Icon(Icons.Rounded.PushPin, null) }, onClick = {
                                        menuConvID = null; viewModel.setPinned(item.conversationID, !item.isPinned)
                                    })
                                    DropdownMenuItem(text = { Text(if (item.muted) "免打扰（已开启）" else "消息免打扰") }, leadingIcon = { Icon(Icons.Rounded.NotificationsOff, null) }, onClick = {
                                        menuConvID = null; muteTarget = item
                                    })
                                    if (item.unreadCount > 0) {
                                        DropdownMenuItem(text = { Text("标为已读") }, leadingIcon = { Icon(Icons.Rounded.Edit, null) }, onClick = {
                                            menuConvID = null; viewModel.markRead(item.conversationID)
                                        })
                                    } else if (!item.manualUnread) {
                                        DropdownMenuItem(text = { Text("标为未读") }, leadingIcon = { Icon(Icons.Rounded.MarkChatUnread, null) }, onClick = {
                                            menuConvID = null; viewModel.markUnread(item.conversationID)
                                        })
                                    }
                                    DropdownMenuItem(text = { Text("清空本机聊天记录") }, onClick = {
                                        menuConvID = null; clearTarget = item
                                    })
                                    DropdownMenuItem(
                                        text = { Text("不显示") },
                                        leadingIcon = { Icon(Icons.Rounded.VisibilityOff, null) },
                                        onClick = {
                                            menuConvID = null; hideTarget = item
                                        },
                                    )
                                    DropdownMenuItem(text = { Text("删除该聊天", color = AimColor.Danger) }, leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null, tint = AimColor.Danger) }, onClick = {
                                        menuConvID = null; deleteTarget = item
                                    })
                                    }
                                }
                            }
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

    muteTarget?.let { target ->
        val nowTs = System.currentTimeMillis()
        AlertDialog(
            onDismissRequest = { muteTarget = null },
            title = { Text("消息免打扰") },
            text = {
                Column {
                    Text(
                        "开启后收到「${target.title}」的新消息不会响铃或振动，仍会显示未读数。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    listOf(
                        "8 小时" to nowTs + 8 * 3600_000L,
                        "1 周" to nowTs + 7 * 24 * 3600_000L,
                        "永久" to 0L,
                    ).forEach { (label, until) ->
                        DropdownMenuItem(
                            text = { Text(label) },
                            onClick = {
                                muteTarget = null
                                viewModel.muteFor(target.conversationID, until)
                            },
                        )
                    }
                    if (target.muted) {
                        DropdownMenuItem(
                            text = { Text("关闭免打扰", color = AimColor.Danger) },
                            onClick = {
                                muteTarget = null
                                viewModel.unmute(target.conversationID)
                            },
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { muteTarget = null }) { Text("取消") } },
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

    deleteTarget?.let { target ->
        AimConfirmDialog(
            title = "删除该聊天",
            message = "将删除与「${target.title}」的聊天记录，并从会话列表移除；对方再发消息时会重新出现。",
            confirmText = "删除",
            danger = true,
            onConfirm = { viewModel.deleteChat(target.conversationID); deleteTarget = null },
            onDismiss = { deleteTarget = null },
        )
    }

    hideTarget?.let { target ->
        AimConfirmDialog(
            title = "不显示该聊天",
            message = "会话将从消息列表移除，聊天记录不会被删除；对方发来新消息时会话会自动重新出现，历史记录也仍在。也可以从通讯录或搜索重新打开。",
            confirmText = "不显示",
            onConfirm = { viewModel.hideChat(target.conversationID); hideTarget = null },
            onDismiss = { hideTarget = null },
        )
    }

    confirmRevokeWeb?.let { web ->
        val name = web.deviceName.ifBlank { web.deviceID }
        AimConfirmDialog(
            title = "退出 Web 端登录",
            message = "将退出「$name」的登录状态，该设备需要重新扫码后才能使用。",
            confirmText = "退出登录",
            danger = true,
            onConfirm = {
                confirmRevokeWeb = null
                viewModel.revokeWebDevice(web.deviceID)
            },
            onDismiss = { confirmRevokeWeb = null },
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
    AimTextField(value = filter, onValueChange = onFilterChange, label = "搜索好友", placeholder = "昵称、用户名或用户 ID")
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
                    Text("用户 ID：${friend.friendUserID}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** 消息页顶部筛选：全部 / 未读 / 群聊（只影响展示，不改变会话顺序） */
private enum class ChatFilter(val label: String) {
    ALL("全部"),
    UNREAD("未读"),
    GROUPS("群聊"),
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
        // 未读角标微信式压在头像右上角：普通会话显示数字（>99 为 99+），
        // 免打扰会话/手动标为未读只显示一个小红点，不显示数字。
        val badgeCount = if (item.manualUnread && item.unreadCount == 0) 1 else item.unreadCount
        val badgeDotOnly = item.muted || (item.manualUnread && item.unreadCount == 0)
        AimAvatarBadge(
            badgeCount = badgeCount,
            modifier = Modifier.size(50.dp),
            badgeDotOnly = badgeDotOnly,
        ) {
            if (item.isSystem) {
                Box(
                    Modifier.size(50.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.Devices,
                        contentDescription = "系统通知",
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(26.dp),
                    )
                }
            } else if (item.isGroup) {
                // 群头像用成员前 4 人的头像拼图（微信式）；成员还没拉到就先显示「群聊」图标
                AimGroupAvatarGrid(members = groupAvatars, size = 50.dp)
            } else {
                AimAvatar(name = displayTitle, url = item.faceURL, size = 50.dp)
            }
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
                // 微信：[草稿] 用红色标记，后面跟草稿内容，且优先于消息预览
                if (item.draft.isNotBlank()) {
                    Text(
                        "[草稿]",
                        style = MaterialTheme.typography.bodyMedium,
                        color = AimColor.Danger,
                        maxLines = 1,
                    )
                    Spacer(Modifier.width(2.dp))
                }
                if (item.hasMentionReminder) {
                    Text(
                        item.mentionLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        color = AimColor.Danger,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                    )
                    Spacer(Modifier.width(2.dp))
                }
                val previewText = when {
                    item.draft.isNotBlank() -> item.draft.replace("\n", " ")
                    item.failed -> "发送失败：${item.preview}"
                    else -> item.preview
                }
                Text(
                    previewText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (item.failed && item.draft.isBlank()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                if (item.muted) {
                    Icon(Icons.Rounded.NotificationsOff, contentDescription = "免打扰", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(15.dp))
                }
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
