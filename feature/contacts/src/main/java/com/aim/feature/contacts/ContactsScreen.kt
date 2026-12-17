package com.aim.feature.contacts

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GroupAdd
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.People
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.compose.foundation.lazy.LazyListState
import com.aim.core.common.AimFormat
import com.aim.core.design.components.AimAvatar
import com.aim.core.design.components.AimBannerTone
import com.aim.core.design.components.AimEmptyState
import com.aim.core.design.components.AimErrorState
import com.aim.core.design.components.AimGroupAvatar
import com.aim.core.design.components.AimInfoBanner
import com.aim.core.design.components.AimLoading
import com.aim.core.design.components.AimPrimaryButton
import com.aim.core.design.components.AimSearchField
import com.aim.core.design.components.AimTextField
import com.aim.core.design.theme.AimShapes
import com.aim.core.model.Friend
import kotlinx.coroutines.launch

private sealed interface FriendListRow {
    data class Header(val letter: String) : FriendListRow
    data class Item(val friend: Friend) : FriendListRow
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContactsScreen(
    onOpenContact: (String) -> Unit,
    onOpenGroup: (String) -> Unit,
    viewModel: ContactsViewModel = hiltViewModel(),
) {
    val s by viewModel.state.collectAsState()
    var showAddFriend by remember { mutableStateOf(false) }
    var showCreateGroup by remember { mutableStateOf(false) }
    var addFriendID by remember { mutableStateOf("") }
    var addFriendMsg by remember { mutableStateOf("你好，我想加你为好友") }
    var groupName by remember { mutableStateOf("") }
    var groupMembers by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    val friendRows = remember(s.contacts.friends) {
        val sorted = s.contacts.friends.sortedWith(compareByDescending<Friend> { it.isPinned }.thenBy { letterOf(it.displayName) }.thenBy { it.displayName })
        buildList {
            var last = ""
            sorted.forEach { f ->
                val letter = letterOf(f.displayName)
                if (letter != last) { add(FriendListRow.Header(letter)); last = letter }
                add(FriendListRow.Item(f))
            }
        }
    }
    val headerIndex = remember(friendRows) {
        friendRows.mapIndexedNotNull { i, row -> (row as? FriendListRow.Header)?.let { it.letter to i } }.toMap()
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("通讯录", style = MaterialTheme.typography.headlineMedium)
                Text("${s.contacts.friends.size} 位好友 · ${s.groups.groups.size} 个群组", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = { showAddFriend = true }) { Icon(Icons.Rounded.PersonAdd, contentDescription = "添加好友") }
            IconButton(onClick = { showCreateGroup = true }) { Icon(Icons.Rounded.GroupAdd, contentDescription = "创建群聊") }
            IconButton(onClick = viewModel::refresh) { Icon(Icons.Rounded.Refresh, contentDescription = "刷新") }
        }
        AimSearchField(s.query, viewModel::setQuery, placeholder = "搜索好友、群组或申请", modifier = Modifier.padding(horizontal = 16.dp))
        Spacer(Modifier.height(8.dp))
        ScrollableTabRow(selectedTabIndex = s.tab.ordinal, edgePadding = 8.dp, containerColor = MaterialTheme.colorScheme.background) {
            ContactsTab.entries.forEach { tab ->
                val badge = when (tab) {
                    ContactsTab.FRIENDS -> s.contacts.friends.size
                    ContactsTab.GROUPS -> s.groups.groups.size
                    ContactsTab.REQUESTS -> s.contacts.requests.count { it.pending }
                    ContactsTab.BLACKLIST -> s.contacts.blacklist.size
                }
                Tab(
                    selected = s.tab == tab,
                    onClick = { viewModel.setTab(tab) },
                    text = { Text(if (badge > 0) "${tab.label} $badge" else tab.label) },
                    selectedContentColor = MaterialTheme.colorScheme.primary,
                    unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (s.message != null) AimInfoBanner(s.message ?: "", tone = AimBannerTone.SUCCESS, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp), actionLabel = "关闭", onAction = viewModel::clearMessage)
        if (s.error != null) AimInfoBanner(s.error ?: "", tone = AimBannerTone.ERROR, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp), actionLabel = "关闭", onAction = viewModel::clearMessage)

        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (s.tab) {
                ContactsTab.FRIENDS -> {
                    if (s.contacts.loading && friendRows.isEmpty()) AimLoading("正在加载好友…")
                    else if (s.contacts.error != null && friendRows.isEmpty()) AimErrorState(s.contacts.error ?: "", onRetry = viewModel::refresh)
                    else if (friendRows.isEmpty()) AimEmptyState("还没有好友", "点击右上角添加好友，好友关系由 AIM Server 校验", Icons.Rounded.People, actionLabel = "添加好友") { showAddFriend = true }
                    else {
                        LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 80.dp)) {
                            itemsIndexed(friendRows, key = { i, row -> when (row) { is FriendListRow.Header -> "h_${row.letter}"; is FriendListRow.Item -> "f_${row.friend.friendUserID}" } }) { _, row ->
                                when (row) {
                                    is FriendListRow.Header -> Text(
                                        row.letter, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 5.dp),
                                    )
                                    is FriendListRow.Item -> FriendRow(row.friend) { onOpenContact(row.friend.friendUserID) }
                                }
                            }
                        }
                        if (headerIndex.size > 1) {
                            Column(
                                modifier = Modifier.align(Alignment.CenterEnd).padding(end = 3.dp).clip(AimShapes.xl).background(MaterialTheme.colorScheme.surface.copy(alpha = 0.9f)).padding(vertical = 6.dp, horizontal = 3.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                headerIndex.forEach { (letter, index) ->
                                    Text(
                                        letter, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.clickable { scope.launch { listState.scrollToItem(index) } }.padding(horizontal = 4.dp, vertical = 2.dp),
                                    )
                                }
                            }
                        }
                    }
                }
                ContactsTab.GROUPS -> {
                    if (s.groups.loading && s.groups.groups.isEmpty()) AimLoading("正在加载群组…")
                    else if (s.groups.error != null && s.groups.groups.isEmpty()) AimErrorState(s.groups.error ?: "", onRetry = viewModel::refresh)
                    else if (s.groups.groups.isEmpty()) AimEmptyState("还没有群聊", "创建一个群聊邀请成员", Icons.Rounded.Groups, actionLabel = "创建群聊") { showCreateGroup = true }
                    else LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 80.dp)) {
                        itemsIndexed(s.groups.groups, key = { _, g -> g.groupID }) { _, g ->
                            Row(Modifier.fillMaxWidth().clickable { onOpenGroup(g.groupID) }.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                AimGroupAvatar(listOf(g.groupName.ifBlank { "群" }), size = 48.dp)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(g.groupName.ifBlank { g.groupID }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${g.memberCount} 名成员 · 群 ID ${g.groupID}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
                ContactsTab.REQUESTS -> {
                    if (s.contacts.requests.isEmpty()) AimEmptyState("暂无好友申请", "新的好友申请会显示在这里", Icons.Rounded.PersonAdd)
                    else LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 80.dp)) {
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
                ContactsTab.BLACKLIST -> {
                    if (s.contacts.blacklist.isEmpty()) AimEmptyState("黑名单为空", "被屏蔽的用户将无法向你发送消息", Icons.Rounded.Block)
                    else LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 80.dp)) {
                        itemsIndexed(s.contacts.blacklist, key = { _, u -> u.userID }) { _, u ->
                            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                AimAvatar(u.displayName, u.faceURL, size = 44.dp)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(u.displayName, style = MaterialTheme.typography.titleSmall)
                                    Text(u.userID, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                TextButton(onClick = { viewModel.removeBlack(u.userID) }) { Text("移出黑名单") }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddFriend) {
        AlertDialog(
            onDismissRequest = { showAddFriend = false },
            title = { Text("添加好友") },
            text = {
                Column {
                    AimTextField(addFriendID, { addFriendID = it }, label = "对方用户 ID")
                    Spacer(Modifier.height(8.dp))
                    AimTextField(addFriendMsg, { addFriendMsg = it }, label = "验证消息", singleLine = false)
                }
            },
            confirmButton = { TextButton(enabled = addFriendID.isNotBlank() && !s.busy, onClick = { viewModel.addFriend(addFriendID, addFriendMsg); showAddFriend = false }) { Text("发送申请") } },
            dismissButton = { TextButton(onClick = { showAddFriend = false }) { Text("取消") } },
            shape = AimShapes.lg,
        )
    }
    if (showCreateGroup) {
        AlertDialog(
            onDismissRequest = { showCreateGroup = false },
            title = { Text("创建群聊") },
            text = {
                Column {
                    AimTextField(groupName, { groupName = it }, label = "群名称")
                    Spacer(Modifier.height(8.dp))
                    AimTextField(groupMembers, { groupMembers = it }, label = "初始成员用户 ID（逗号分隔，可选）", singleLine = false, placeholder = "u1,u2")
                }
            },
            confirmButton = { TextButton(enabled = groupName.isNotBlank() && !s.busy, onClick = { viewModel.createGroup(groupName, groupMembers); showCreateGroup = false }) { Text(if (s.busy) "创建中…" else "创建") } },
            dismissButton = { TextButton(onClick = { showCreateGroup = false }) { Text("取消") } },
            shape = AimShapes.lg,
        )
    }
}

@Composable
private fun FriendRow(friend: Friend, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        AimAvatar(friend.displayName, friend.faceURL, size = 46.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (friend.isPinned) {
                    Icon(Icons.Rounded.PushPin, contentDescription = "特别关注", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                }
                Text(friend.displayName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(
                buildString {
                    append(friend.nickname.ifBlank { friend.friendUserID })
                    if (friend.groupName.isNotBlank()) append(" · ${friend.groupName}")
                },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (friend.tags.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 3.dp)) {
                    friend.tags.take(3).forEach { tag ->
                        Text("#$tag", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
}

private fun letterOf(name: String): String {
    val c = name.trim().firstOrNull() ?: return "#"
    if (c.code in 0x4E00..0x9FFF) return "#"
    return if (c.isLetter()) c.uppercaseChar().toString() else "#"
}