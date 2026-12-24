package com.aim.feature.contacts

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GroupAdd
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.People
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.aim.core.common.AimFormat
import com.aim.core.common.PinyinSort
import com.aim.core.design.components.AimAvatar
import com.aim.core.design.components.AimBannerTone
import com.aim.core.design.components.AimCenteredTopBar
import com.aim.core.design.components.AimEmptyState
import com.aim.core.design.components.AimErrorState
import com.aim.core.design.components.AimGroupAvatar
import com.aim.core.design.components.AimGroupAvatarGrid
import com.aim.core.design.components.AimGroupDivider
import com.aim.core.design.components.AimInfoBanner
import com.aim.core.design.components.AimLoading
import com.aim.core.design.components.AimSearchField
import com.aim.core.design.components.AimTextField
import com.aim.core.design.theme.AimShapes
import com.aim.core.model.AimUser
import com.aim.core.model.ConversationIds
import com.aim.core.model.Friend
import kotlinx.coroutines.launch

private sealed interface FriendListRow {
    data class Header(val letter: String) : FriendListRow
    data class Item(val friend: Friend) : FriendListRow
    data class Self(val user: AimUser) : FriendListRow
}

private data class ContactEntry(
    val displayName: String,
    val pinned: Boolean,
    val friend: Friend? = null,
    val self: AimUser? = null,
)

private enum class ContactsSubPage(val title: String) {
    MAIN("通讯录"), REQUESTS("新的朋友"), GROUPS("群聊")
}

@Composable
fun ContactsScreen(
    onOpenChat: (String) -> Unit,
    onOpenContact: (String) -> Unit,
    onOpenGroup: (String) -> Unit,
    onOpenScan: () -> Unit = {},
    /** 打开「添加朋友」独立页面（微信：点加号 → 添加朋友 → 输入 ID → 用户资料页） */
    onOpenAddFriend: () -> Unit = {},
    /** Set true from the 消息 page "+" menu so the add-friend page opens right after switching tabs. */
    addFriendRequest: Boolean = false,
    onAddFriendRequestConsumed: () -> Unit = {},
    viewModel: ContactsViewModel = hiltViewModel(),
) {
    val s by viewModel.state.collectAsState()
    var subPage by rememberSaveable { mutableStateOf(ContactsSubPage.MAIN) }
    var showCreateGroup by remember { mutableStateOf(false) }
    var showPlusMenu by remember { mutableStateOf(false) }
    var selectedGroupMembers by remember { mutableStateOf(setOf<String>()) }
    var groupFilter by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    LaunchedEffect(addFriendRequest) {
        if (addFriendRequest) {
            subPage = ContactsSubPage.MAIN
            onAddFriendRequestConsumed()
            onOpenAddFriend()
        }
    }

    val visibleSelf = s.self?.takeIf {
        s.query.isBlank() || it.displayName.contains(s.query, true) || it.userID.contains(s.query, true)
    }
    val friendRows = remember(s.contacts.friends, visibleSelf) {
        val entries = buildList {
            visibleSelf?.let { add(ContactEntry(displayName = it.displayName, pinned = false, self = it)) }
            s.contacts.friends.forEach { add(ContactEntry(displayName = it.displayName, pinned = it.isPinned, friend = it)) }
        }.sortedWith(
            compareByDescending<ContactEntry> { it.pinned }
                .thenComparator { a, b -> PinyinSort.compare(a.displayName, b.displayName) },
        )
        buildList {
            var last = ""
            entries.forEach { entry ->
                val letter = PinyinSort.initialOf(entry.displayName).toString()
                if (letter != last) { add(FriendListRow.Header(letter)); last = letter }
                when {
                    entry.self != null -> add(FriendListRow.Self(entry.self))
                    entry.friend != null -> add(FriendListRow.Item(entry.friend))
                }
            }
        }
    }
    // 2 shortcut rows (新的朋友/群聊) precede the alphabetized list.
    val baseOffset = 2
    val headerIndex = remember(friendRows) {
        friendRows.mapIndexedNotNull { i, row -> (row as? FriendListRow.Header)?.let { it.letter to (i + baseOffset) } }.toMap()
    }
    val pendingCount = s.contacts.requests.count { it.pending }
    BackHandler(enabled = subPage != ContactsSubPage.MAIN) { subPage = ContactsSubPage.MAIN }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        AimCenteredTopBar(
            // 微信通讯录标题不带人数，人数只在群聊等会话标题里体现
            title = if (subPage == ContactsSubPage.MAIN) "通讯录" else subPage.title,
            onBack = if (subPage != ContactsSubPage.MAIN) ({ subPage = ContactsSubPage.MAIN }) else null,
            actions = {
                if (subPage == ContactsSubPage.MAIN) {
                    Box {
                        IconButton(onClick = { showPlusMenu = true }) { Icon(Icons.Rounded.Add, contentDescription = "添加朋友或创建群聊") }
                        DropdownMenu(expanded = showPlusMenu, onDismissRequest = { showPlusMenu = false }) {
                            DropdownMenuItem(
                                text = { Text("添加朋友") },
                                leadingIcon = { Icon(Icons.Rounded.PersonAdd, null) },
                                onClick = { showPlusMenu = false; onOpenAddFriend() },
                            )
                            DropdownMenuItem(
                                text = { Text("发起群聊") },
                                leadingIcon = { Icon(Icons.Rounded.GroupAdd, null) },
                                onClick = {
                                    showPlusMenu = false
                                    selectedGroupMembers = emptySet()
                                    groupFilter = ""
                                    showCreateGroup = true
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("扫一扫") },
                                leadingIcon = { Icon(Icons.Rounded.QrCodeScanner, null) },
                                onClick = { showPlusMenu = false; onOpenScan() },
                            )
                            DropdownMenuItem(
                                text = { Text("刷新通讯录") },
                                leadingIcon = { Icon(Icons.Rounded.Refresh, null) },
                                onClick = { showPlusMenu = false; viewModel.refresh() },
                            )
                        }
                    }
                }
            },
        )

        if (subPage == ContactsSubPage.MAIN) {
            AimSearchField(s.query, viewModel::setQuery, placeholder = "搜索好友、群聊或申请", modifier = Modifier.padding(horizontal = 16.dp))
            Spacer(Modifier.height(8.dp))
        }
        if (s.message != null) {
            AimInfoBanner(s.message ?: "", tone = AimBannerTone.SUCCESS, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp), actionLabel = "关闭", onAction = viewModel::clearMessage)
        }
        if (s.error != null) {
            AimInfoBanner(s.error ?: "", tone = AimBannerTone.ERROR, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp), actionLabel = "关闭", onAction = viewModel::clearMessage)
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (subPage) {
                ContactsSubPage.MAIN -> {
                    LazyColumn(
                        state = listState,
                        // 通讯录主体：白色内容区域（页面底色是浅灰）
                        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 80.dp),
                    ) {
                        item(key = "shortcut_new_friend") {
                            ContactEntryRow(
                                icon = Icons.Rounded.PersonAdd,
                                iconTint = MaterialTheme.colorScheme.primary,
                                iconBg = MaterialTheme.colorScheme.primaryContainer,
                                title = "新的朋友",
                                trailing = pendingCount > 0,
                                trailingText = if (pendingCount > 0) "$pendingCount" else "",
                                onClick = { subPage = ContactsSubPage.REQUESTS },
                                // 分组内细分割线（文字起始 72dp）
                                dividerAfter = true,
                            )
                        }
                        item(key = "shortcut_groups") {
                            ContactEntryRow(
                                icon = Icons.Rounded.Groups,
                                iconTint = MaterialTheme.colorScheme.primary,
                                iconBg = MaterialTheme.colorScheme.primaryContainer,
                                title = "群聊",
                                trailing = s.groups.groups.isNotEmpty(),
                                trailingText = if (s.groups.groups.isNotEmpty()) "${s.groups.groups.size}" else "",
                                trailingBadge = false,
                                onClick = { subPage = ContactsSubPage.GROUPS },
                                dividerAfter = true,
                            )
                        }
                        if (s.contacts.loading && friendRows.isEmpty()) {
                            item(key = "loading") { AimLoading("正在加载通讯录…") }
                        } else if (s.contacts.error != null && friendRows.isEmpty()) {
                            item(key = "error") { AimErrorState(s.contacts.error ?: "", onRetry = viewModel::refresh) }
                        } else if (friendRows.isEmpty()) {
                            item(key = "empty_friends") {
                                Text(
                                    if (s.query.isBlank()) "暂无联系人，点击右上角 + 添加朋友" else "没有匹配的联系人",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 24.dp),
                                )
                            }
                        } else {
                            itemsIndexed(
                                friendRows,
                                key = { _, row -> when (row) {
                                    is FriendListRow.Header -> "h_${row.letter}"
                                    is FriendListRow.Item -> "f_${row.friend.friendUserID}"
                                    is FriendListRow.Self -> "self"
                                } },
                            ) { index, row ->
                                when (row) {
                                    is FriendListRow.Header -> Text(
                                        row.letter,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 5.dp),
                                    )
                                    is FriendListRow.Item -> Column {
                                        FriendRow(row.friend) { onOpenContact(row.friend.friendUserID) }
                                        // 同一字母分组内部的细分割线；遇到下一个分组标题则不画
                                        if (friendRows.getOrNull(index + 1) !is FriendListRow.Header) AimGroupDivider(startPadding = 72.dp)
                                    }
                                    is FriendListRow.Self -> Column {
                                        SelfContactRow(row.user) {
                                            onOpenChat(ConversationIds.direct(row.user.userID, row.user.userID))
                                        }
                                        if (friendRows.getOrNull(index + 1) !is FriendListRow.Header) AimGroupDivider(startPadding = 72.dp)
                                    }
                                }
                            }
                        }
                    }
                    if (headerIndex.size > 1) {
                        val letters = remember(headerIndex) { headerIndex.keys.toList() }
                        var activeLetter by remember { mutableStateOf<String?>(null) }
                        var indexBarHeight by remember { mutableIntStateOf(0) }
                        Column(
                            modifier = Modifier.align(Alignment.CenterEnd).padding(end = 3.dp)
                                .clip(AimShapes.xl)
                                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.9f))
                                .onSizeChanged { indexBarHeight = it.height }
                                .pointerInput(letters, indexBarHeight) {
                                    if (letters.isEmpty() || indexBarHeight <= 0) return@pointerInput
                                    awaitEachGesture {
                                        val down = awaitFirstDown(requireUnconsumed = false)
                                        // 按触点纵向位置映射到字母，并滚动到对应分组（微信式拖动索引）
                                        fun applyLetter(y: Float) {
                                            val idx = ((y / indexBarHeight) * letters.size).toInt()
                                                .coerceIn(0, letters.lastIndex)
                                            val letter = letters[idx]
                                            activeLetter = letter
                                            headerIndex[letter]?.let { target ->
                                                scope.launch { runCatching { listState.scrollToItem(target) } }
                                            }
                                        }
                                        applyLetter(down.position.y)
                                        var change = down
                                        while (change.pressed) {
                                            val event = awaitPointerEvent()
                                            val next = event.changes.firstOrNull { it.id == down.id } ?: break
                                            change = next
                                            if (next.pressed) applyLetter(next.position.y)
                                            next.consume()
                                        }
                                        activeLetter = null
                                    }
                                }
                                .padding(vertical = 6.dp, horizontal = 3.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            headerIndex.forEach { (letter, index) ->
                                Text(
                                    letter,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.clickable { scope.launch { listState.scrollToItem(index) } }.padding(horizontal = 4.dp, vertical = 2.dp),
                                )
                            }
                        }
                        // 拖动时中间显示大字母气泡
                        activeLetter?.let { letter ->
                            Box(
                                modifier = Modifier.align(Alignment.Center).size(66.dp)
                                    .clip(AimShapes.lg)
                                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.95f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    letter,
                                    style = MaterialTheme.typography.headlineMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }

                ContactsSubPage.REQUESTS -> {
                    if (s.contacts.requests.isEmpty()) AimEmptyState("暂无好友申请", "新的好友申请会显示在这里", Icons.Rounded.PersonAdd)
                    else LazyColumn(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 80.dp)) {
                        itemsIndexed(s.contacts.requests, key = { _, r -> "${r.fromUserID}_${r.createTime}" }) { _, r ->
                            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                AimAvatar(r.nickname.ifBlank { r.fromUserID }, r.faceURL, size = 46.dp)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(r.nickname.ifBlank { r.fromUserID }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                    Text(r.reqMsg.ifBlank { "请求添加为好友" }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text(AimFormat.time(r.createTime), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                if (r.pending) {
                                    IconButton(onClick = { viewModel.respond(r.fromUserID, true) }) { Icon(Icons.Rounded.Check, contentDescription = "同意", tint = MaterialTheme.colorScheme.primary) }
                                    IconButton(onClick = { viewModel.respond(r.fromUserID, false) }) { Icon(Icons.Rounded.Close, contentDescription = "拒绝", tint = MaterialTheme.colorScheme.error) }
                                } else {
                                    Text(if (r.handleResult == 1) "已同意" else "已拒绝", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }

                ContactsSubPage.GROUPS -> {
                    if (s.groups.loading && s.groups.groups.isEmpty()) AimLoading("正在加载群组…")
                    else if (s.groups.error != null && s.groups.groups.isEmpty()) AimErrorState(s.groups.error ?: "", onRetry = viewModel::refresh)
                    else if (s.groups.groups.isEmpty()) AimEmptyState("还没有群聊", "创建一个群聊并邀请成员", Icons.Rounded.Groups, actionLabel = "创建群聊") { showCreateGroup = true }
                    else LazyColumn(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 80.dp)) {
                        itemsIndexed(s.groups.groups, key = { _, g -> g.groupID }) { _, g ->
                            Row(Modifier.fillMaxWidth().clickable { onOpenGroup(g.groupID) }.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                AimGroupAvatarGrid(members = s.groupAvatars[g.groupID].orEmpty(), size = 48.dp)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    // 备注 > 群名 > 「群聊」，后面带实际群成员数，例如「产品讨论组（8）」
                                    Text(
                                        com.aim.core.common.groupTitle(g.groupID, g.groupName, g.memberCount),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateGroup) {
        val filteredFriends = remember(s.contacts.friends, groupFilter) {
            if (groupFilter.isBlank()) s.contacts.friends else s.contacts.friends.filter {
                it.displayName.contains(groupFilter, true) || it.friendUserID.contains(groupFilter, true)
            }
        }
        AlertDialog(
            onDismissRequest = { showCreateGroup = false },
            title = { Text("创建群聊") },
            text = {
                Column {
                    AimTextField(groupFilter, { groupFilter = it }, label = "搜索好友", placeholder = "昵称、用户名或用户 ID")
                    Spacer(Modifier.height(6.dp))
                    when {
                        s.contacts.friends.isEmpty() -> Text(
                            "暂无好友，请先添加好友后再创建群聊。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 12.dp),
                        )
                        filteredFriends.isEmpty() -> Text(
                            "没有匹配的好友",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 12.dp),
                        )
                        else -> LazyColumn(Modifier.fillMaxWidth().heightIn(max = 260.dp)) {
                            itemsIndexed(filteredFriends, key = { _, f -> f.friendUserID }) { _, friend ->
                                Row(
                                    Modifier.fillMaxWidth().clickable {
                                        selectedGroupMembers = if (friend.friendUserID in selectedGroupMembers) selectedGroupMembers - friend.friendUserID else selectedGroupMembers + friend.friendUserID
                                    }.padding(vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Checkbox(
                                        checked = friend.friendUserID in selectedGroupMembers,
                                        onCheckedChange = {
                                            selectedGroupMembers = if (friend.friendUserID in selectedGroupMembers) selectedGroupMembers - friend.friendUserID else selectedGroupMembers + friend.friendUserID
                                        },
                                    )
                                    AimAvatar(friend.displayName, friend.faceURL, size = 36.dp)
                                    Spacer(Modifier.width(8.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(friend.displayName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("用户 ID：${friend.friendUserID}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = selectedGroupMembers.isNotEmpty() && !s.busy,
                    onClick = {
                        viewModel.createGroup("", selectedGroupMembers.toList())
                        showCreateGroup = false
                        selectedGroupMembers = emptySet()
                    },
                ) { Text(if (s.busy) "创建中…" else "创建") }
            },
            dismissButton = { TextButton(onClick = { showCreateGroup = false }) { Text("取消") } },
            shape = AimShapes.lg,
        )
    }
}

@Composable
private fun ContactEntryRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconTint: androidx.compose.ui.graphics.Color,
    iconBg: androidx.compose.ui.graphics.Color,
    title: String,
    trailing: Boolean = false,
    trailingText: String = "",
    /** true：红色圆形角标（新的朋友这类未处理数量）；false：普通灰色数字（群聊数量这类纯统计） */
    trailingBadge: Boolean = true,
    /** true：行底部画分组内细分割线（文字起始 72dp，与头像/文字对齐） */
    dividerAfter: Boolean = false,
    onClick: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).background(iconBg), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.width(12.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        if (trailing && trailingText.isNotBlank()) {
            if (trailingBadge) {
                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.error) {
                    Text(
                        trailingText,
                        color = MaterialTheme.colorScheme.onError,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
            } else {
                Text(
                    trailingText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(4.dp))
        }
        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (dividerAfter) AimGroupDivider(startPadding = 72.dp)
    }
}

@Composable
private fun SelfContactRow(user: AimUser, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AimAvatar(user.displayName, user.faceURL, size = 44.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(user.displayName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.width(6.dp))
                Surface(shape = RoundedCornerShape(999.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                    Text("自己", color = MaterialTheme.colorScheme.onPrimaryContainer, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp))
                }
            }
        }
        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun FriendRow(friend: Friend, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        AimAvatar(friend.displayName, friend.faceURL, size = 44.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (friend.isPinned) {
                    Icon(Icons.Rounded.PushPin, contentDescription = "特别关注", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                }
                Text(friend.displayName, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (friend.tags.isNotEmpty()) {
                Text(friend.tags.take(3).joinToString(" ") { "#$it" }, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

