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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExitToApp
import androidx.compose.material.icons.rounded.GroupAdd
import androidx.compose.material.icons.rounded.Label
import androidx.compose.material.icons.rounded.ManageAccounts
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.aim.core.design.components.AimAvatar
import com.aim.core.design.components.AimBannerTone
import com.aim.core.design.components.AimConfirmDialog
import com.aim.core.design.components.AimEmptyState
import com.aim.core.design.components.AimErrorState
import com.aim.core.design.components.AimGroupAvatar
import com.aim.core.design.components.AimGroupAvatarGrid
import com.aim.core.design.components.AimInfoBanner
import com.aim.core.design.components.AimLoading
import com.aim.core.design.components.AimLinkedText
import com.aim.core.design.components.AimProfileDangerAction
import com.aim.core.design.components.AimProfileHeaderCard
import com.aim.core.design.components.AimSecondaryButton
import com.aim.core.navigation.LinkRouter
import com.aim.core.design.components.AimSectionCard
import com.aim.core.design.components.AimSettingsRow
import com.aim.core.design.components.AimTextField
import com.aim.core.design.components.AimTopBar
import com.aim.core.design.theme.AimShapes
import com.aim.core.model.ConversationIds
import com.aim.core.model.GroupMember

@Composable
fun GroupDetailScreen(
    onBack: () -> Unit,
    onOpenChat: (String) -> Unit,
    onStartGroupCall: (String, Boolean) -> Unit,
    onOpenGroupQr: () -> Unit = {},
    // 成员资料入口：点宫格头像/昵称进对方的资料页（自己则进「我的资料」）
    onOpenUser: (String) -> Unit = {},
    viewModel: GroupDetailViewModel = hiltViewModel(),
) {
    val s by viewModel.state.collectAsState()
    val context = LocalContext.current
    var showEdit by remember { mutableStateOf(false) }
    var showInvite by remember { mutableStateOf(false) }
    var showQuitConfirm by remember { mutableStateOf(false) }
    var showDismissConfirm by remember { mutableStateOf(false) }
    var showClearHistoryConfirm by remember { mutableStateOf(false) }
    var showAllMembers by remember { mutableStateOf(false) }
    // 群管理里的「成员管理」：设管理员 / 转让群主 / 移出群聊都从这里进入
    var showMemberManage by remember { mutableStateOf(false) }
    var selectedMember by remember { mutableStateOf<GroupMember?>(null) }
    var kickTarget by remember { mutableStateOf<GroupMember?>(null) }
    var transferTarget by remember { mutableStateOf<GroupMember?>(null) }

    var editName by remember { mutableStateOf("") }
    var editFace by remember { mutableStateOf("") }
    var editIntro by remember { mutableStateOf("") }
    var editNotice by remember { mutableStateOf("") }
    var inviteQuery by remember { mutableStateOf("") }
    var inviteSelected by remember { mutableStateOf(setOf<String>()) }
    var inviteReason by remember { mutableStateOf("") }

    // 群名称 / 群备注 / 我在本群的昵称
    var showRename by remember { mutableStateOf(false) }
    var showRemark by remember { mutableStateOf(false) }
    var showNickname by remember { mutableStateOf(false) }
    var renameText by remember { mutableStateOf("") }
    var remarkText by remember { mutableStateOf("") }
    var nicknameText by remember { mutableStateOf("") }

    LaunchedEffect(s.finished) { if (s.finished) onBack() }

    Column(Modifier.fillMaxSize()) {
        AimTopBar(
            // 有备注显示备注（仅自己可见），否则群名，最后兜底「群资料」
            title = s.remark.ifBlank { s.detail.group?.groupName?.ifBlank { "群资料" } ?: "群资料" },
            subtitle = s.detail.group?.let { if (it.memberCount > 0) "${it.memberCount} 名成员" else null },
            onBack = onBack,
            actions = { androidx.compose.material3.IconButton(onClick = viewModel::refresh) { Icon(Icons.Rounded.Refresh, contentDescription = "刷新") } },
        )
        when {
            s.detail.loading && s.detail.group == null -> AimLoading("正在加载群资料…")
            s.detail.error != null && s.detail.group == null -> AimErrorState(s.detail.error ?: "", onRetry = viewModel::refresh)
            s.detail.group == null -> AimEmptyState("未找到群资料", "当前账号可能已不在该群", Icons.Rounded.GroupAdd, actionLabel = "重试", onAction = viewModel::refresh)
            else -> {
                val group = s.detail.group!!
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (s.notice != null) AimInfoBanner(s.notice ?: "", tone = AimBannerTone.SUCCESS, actionLabel = "关闭", onAction = viewModel::clearMessage)
                    if (s.error != null) AimInfoBanner(s.error ?: "", tone = AimBannerTone.ERROR, actionLabel = "关闭", onAction = viewModel::clearMessage)

                    AimProfileHeaderCard(
                        // 未设置群名时统一显示「未设置」，与微信一致
                        title = group.groupName.ifBlank { "未设置" },
                        titleMuted = group.groupName.isBlank(),
                        avatar = {
                            // 群头像用成员前 4 人的头像拼图（微信式）
                            AimGroupAvatarGrid(
                                members = s.detail.members.take(4).map { it.displayName to it.faceURL },
                                size = 82.dp,
                            )
                        },
                        subtitles = buildList {
                            if (s.remark.isNotBlank()) add("备注：${s.remark}（仅自己可见）")
                            add("${group.memberCount} 名成员")
                            if (group.introduction.isNotBlank()) add(group.introduction)
                        },
                        actions = {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                AimSecondaryButton("发消息", { onOpenChat(ConversationIds.group(group.groupID)) }, modifier = Modifier.weight(1f), icon = Icons.Rounded.ChatBubble)
                                AimSecondaryButton("语音", { onStartGroupCall(group.groupID, false) }, modifier = Modifier.weight(1f), icon = Icons.Rounded.Call)
                                AimSecondaryButton("视频", { onStartGroupCall(group.groupID, true) }, modifier = Modifier.weight(1f), icon = Icons.Rounded.Videocam)
                            }
                        },
                    )

                    // 微信式：成员宫格紧跟头部卡片，成员只作为资料入口（点头像/昵称进个人资料页）
                    AimSectionCard(title = "群成员（${s.detail.members.size}）") {
                        if (s.detail.members.isEmpty()) {
                            Text("暂无成员列表", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else {
                            // 每行 4 个，最多显示前 11 个，第 12 格是「邀请」；成员更多时给入口看全部
                            val shownMembers = s.detail.members.take(11)
                            val cells: List<GroupMember?> = shownMembers + listOf(null)
                            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                cells.chunked(4).forEach { rowCells ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        rowCells.forEach { member ->
                                            Box(Modifier.weight(1f)) {
                                                when {
                                                    member == null -> GroupInviteCell {
                                                        inviteQuery = ""
                                                        inviteSelected = emptySet()
                                                        inviteReason = ""
                                                        showInvite = true
                                                    }
                                                    else -> GroupMemberCell(
                                                        member = member,
                                                        isMe = member.userID == s.myID,
                                                        onClick = { onOpenUser(member.userID) },
                                                    )
                                                }
                                            }
                                        }
                                        repeat(4 - rowCells.size) { Spacer(Modifier.weight(1f)) }
                                    }
                                }
                                if (s.detail.members.size > 11) {
                                    Row(
                                        Modifier.fillMaxWidth().clickable { showAllMembers = true }.padding(vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center,
                                    ) {
                                        Text(
                                            "查看更多群成员",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                        Icon(
                                            Icons.Rounded.ChevronRight,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    AimSectionCard(title = "群聊资料") {
                        AimSettingsRow(
                            icon = Icons.Rounded.QrCode2,
                            title = "群二维码",
                            subtitle = "邀请他人扫码加入群聊",
                            onClick = onOpenGroupQr,
                        )
                        AimSettingsRow(
                            icon = Icons.Rounded.Edit,
                            title = "群聊名称",
                            subtitle = "群内所有成员都可以修改",
                            trailing = {
                                Text(
                                    group.groupName.ifBlank { "未设置" },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            onClick = { renameText = group.groupName; showRename = true },
                        )
                        AimSettingsRow(
                            icon = Icons.Rounded.Label,
                            title = "备注",
                            subtitle = "仅自己可见，标题显示为「备注（人数）」",
                            trailing = {
                                Text(
                                    s.remark.ifBlank { "未设置" },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            onClick = { remarkText = s.remark; showRemark = true },
                        )
                        AimSettingsRow(
                            icon = Icons.Rounded.Badge,
                            title = "我在本群的昵称",
                            subtitle = "群内成员都能看到，不影响我的全局昵称",
                            trailing = {
                                Text(
                                    s.myNickname.ifBlank { "未设置" },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            onClick = { nicknameText = s.myNickname; showNickname = true },
                        )
                    }

                    AimSectionCard(title = "聊天设置") {
                        AimSettingsRow(
                            icon = Icons.Rounded.NotificationsOff,
                            title = "消息免打扰",
                            subtitle = if (s.muted) "已开启：仍接收消息并更新未读，不响铃/不振动通知；来电不受影响"
                            else "开启后本机对该群不播放普通消息提示音、不产生声音通知",
                            trailing = {
                                Switch(checked = s.muted, onCheckedChange = viewModel::setMuted)
                            },
                        )
                        AimSettingsRow(
                            icon = Icons.Rounded.PushPin,
                            title = "会话置顶",
                            subtitle = if (s.pinned) "已置顶到会话列表顶部" else "置顶后显示在会话列表顶部",
                            trailing = {
                                Switch(checked = s.pinned, onCheckedChange = viewModel::setPinned)
                            },
                        )
                        AimSettingsRow(
                            icon = Icons.Rounded.DeleteSweep,
                            title = "清空本机聊天记录",
                            subtitle = "仅清空本机记录，不删除服务端历史消息",
                            onClick = { showClearHistoryConfirm = true },
                        )
                    }

                    AimSectionCard(title = "群公告") {
                        if (group.notification.isBlank()) {
                            Text("暂无群公告", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else {
                            // 公告里的链接可点击，默认在 AIM 内置浏览器打开
                            AimLinkedText(
                                text = group.notification,
                                style = MaterialTheme.typography.bodyMedium,
                                onOpenUrl = { url -> LinkRouter.open(context, url) },
                            )
                        }
                    }

                    if (s.isAdmin) {
                        AimSectionCard(title = "群管理") {
                            AimSettingsRow(Icons.Rounded.Edit, "编辑群资料", "群名称、头像、简介、群公告", onClick = {
                                editName = group.groupName; editFace = group.faceURL; editIntro = group.introduction; editNotice = group.notification
                                showEdit = true
                            })
                            AimSettingsRow(Icons.Rounded.GroupAdd, "邀请成员", "从好友中选择成员加入本群", onClick = { inviteQuery = ""; inviteSelected = emptySet(); inviteReason = ""; showInvite = true })
                            // 管理员/群主能力集中到这里：设管理员、转让群主、移出群聊
                            AimSettingsRow(
                                Icons.Rounded.ManageAccounts,
                                "成员管理",
                                if (s.isOwner) "设置/取消管理员、转让群主、移出群聊" else "移出群聊、查看成员角色",
                                onClick = { showMemberManage = true },
                            )
                        }
                    }

                    // 微信式：解散 / 退出单独成块放在页面底部，红字居中
                    if (s.isOwner) {
                        AimProfileDangerAction("解散群聊", onClick = { showDismissConfirm = true })
                    }
                    AimProfileDangerAction(
                        if (s.isOwner) "退出群聊（需先转让群主）" else "退出群聊",
                        onClick = { showQuitConfirm = true },
                        enabled = !s.isOwner,
                    )
                    Spacer(Modifier.height(28.dp))
                }
            }
        }
    }

    if (showEdit) {
        AlertDialog(
            onDismissRequest = { showEdit = false },
            title = { Text("编辑群资料") },
            text = {
                Column {
                    AimTextField(editName, { editName = it }, label = "群名称")
                    Spacer(Modifier.height(6.dp))
                    AimTextField(editFace, { editFace = it }, label = "群头像 URL")
                    Spacer(Modifier.height(6.dp))
                    AimTextField(editIntro, { editIntro = it }, label = "群简介", singleLine = false)
                    Spacer(Modifier.height(6.dp))
                    AimTextField(editNotice, { editNotice = it }, label = "群公告", singleLine = false)
                }
            },
            confirmButton = { TextButton(enabled = !s.busy && editName.isNotBlank(), onClick = {
                viewModel.updateGroup(editName, editFace, editIntro, editNotice); showEdit = false
            }) { Text("保存") } },
            dismissButton = { TextButton(onClick = { showEdit = false }) { Text("取消") } },
            shape = AimShapes.lg,
        )
    }
    if (showInvite) {
        val existing = s.detail.members.map { it.userID }.toSet()
        val q = inviteQuery.trim()
        val candidates = s.friends.filter { f ->
            f.friendUserID !in existing && (
                q.isBlank() || f.displayName.contains(q, ignoreCase = true) || f.friendUserID.contains(q, ignoreCase = true)
                )
        }
        AlertDialog(
            onDismissRequest = { showInvite = false },
            title = { Text("邀请成员") },
            text = {
                Column {
                    AimTextField(inviteQuery, { inviteQuery = it }, label = "搜索好友", placeholder = "昵称、用户名或用户 ID")
                    Spacer(Modifier.height(8.dp))
                    when {
                        s.friends.isEmpty() -> Text(
                            "暂无可邀请的好友，请先在通讯录添加好友",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        candidates.isEmpty() -> Text(
                            "没有符合条件的好友",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        else -> LazyColumn(Modifier.fillMaxWidth().heightIn(max = 220.dp)) {
                            items(candidates, key = { it.friendUserID }) { friend ->
                                val checked = friend.friendUserID in inviteSelected
                                Row(
                                    modifier = Modifier.fillMaxWidth()
                                        .clickable {
                                            inviteSelected = if (checked) inviteSelected - friend.friendUserID else inviteSelected + friend.friendUserID
                                        }
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Checkbox(checked = checked, onCheckedChange = null)
                                    Spacer(Modifier.width(6.dp))
                                    AimAvatar(friend.displayName, friend.faceURL, size = 36.dp)
                                    Spacer(Modifier.width(8.dp))
                                    Text(friend.displayName, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    AimTextField(inviteReason, { inviteReason = it }, label = "邀请理由（可选）")
                }
            },
            confirmButton = { TextButton(enabled = !s.busy && inviteSelected.isNotEmpty(), onClick = { viewModel.invite(inviteSelected.toList(), inviteReason); showInvite = false }) { Text(if (inviteSelected.isEmpty()) "邀请" else "邀请 (${inviteSelected.size})") } },
            dismissButton = { TextButton(onClick = { showInvite = false }) { Text("取消") } },
            shape = AimShapes.lg,
        )
    }
    selectedMember?.let { m ->
        val isSelf = m.userID == s.myID
        AlertDialog(
            onDismissRequest = { selectedMember = null },
            title = { Text(m.displayName.ifBlank { m.userID }) },
            text = {
                Column {
                    Text("角色：${roleName(m.roleLevel)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(10.dp))
                    if (s.isOwner && !isSelf && m.roleLevel < 100) {
                        TextButton(onClick = { viewModel.setRole(m.userID, m.roleLevel < 60); selectedMember = null }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (m.roleLevel < 60) "设为管理员" else "取消管理员")
                        }
                        TextButton(onClick = { transferTarget = m; selectedMember = null }, modifier = Modifier.fillMaxWidth()) {
                            Text("转让群主给该成员", color = MaterialTheme.colorScheme.error)
                        }
                    }
                    if (viewModel.canKick(m)) {
                        TextButton(onClick = { kickTarget = m; selectedMember = null }, modifier = Modifier.fillMaxWidth()) {
                            Text("移出群聊", color = MaterialTheme.colorScheme.error)
                        }
                    }
                    if (!s.isOwner && (!s.isAdmin || isSelf || m.roleLevel >= 60)) {
                        Text("你没有管理该成员的权限", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { selectedMember = null }) { Text("关闭") } },
            shape = AimShapes.lg,
        )
    }
    kickTarget?.let { m ->
        AimConfirmDialog("移出群聊", "确定将「${m.displayName.ifBlank { m.userID }}」移出群聊？", "移出", danger = true, onConfirm = { viewModel.kick(m.userID); kickTarget = null }, onDismiss = { kickTarget = null })
    }
    transferTarget?.let { m ->
        AimConfirmDialog("转让群主", "确定将群主转让给「${m.displayName.ifBlank { m.userID }}」？转让后你将成为普通成员。", "确认转让", danger = true, onConfirm = { viewModel.transferOwner(m.userID); transferTarget = null }, onDismiss = { transferTarget = null })
    }
    if (showQuitConfirm) {
        AimConfirmDialog("退出群聊", "确定退出该群聊？", "退出", danger = true, onConfirm = { showQuitConfirm = false; viewModel.quit() }, onDismiss = { showQuitConfirm = false })
    }
    if (showClearHistoryConfirm) {
        AimConfirmDialog(
            title = "清空本机聊天记录",
            message = "仅清空本群保存在本机的聊天记录，不会删除服务端历史消息，其他设备不受影响。确定继续吗？",
            confirmText = "清空本机记录",
            danger = true,
            onConfirm = { viewModel.clearHistory(); showClearHistoryConfirm = false },
            onDismiss = { showClearHistoryConfirm = false },
        )
    }
    if (showDismissConfirm) {
        AimConfirmDialog("解散群聊", "确定解散该群聊？所有成员将被移出且无法恢复。", "解散", danger = true, onConfirm = { showDismissConfirm = false; viewModel.dismiss() }, onDismiss = { showDismissConfirm = false })
    }
    if (showRename) {
        AlertDialog(
            onDismissRequest = { showRename = false },
            title = { Text("修改群聊名称") },
            text = {
                Column {
                    AimTextField(renameText, { renameText = it }, label = "群名称")
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "群名称所有成员都能看到，也都能修改；清空后恢复显示「群聊（人数）」",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(enabled = !s.busy && renameText.isNotBlank(), onClick = {
                    viewModel.renameGroup(renameText); showRename = false
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { showRename = false }) { Text("取消") } },
            shape = AimShapes.lg,
        )
    }
    if (showRemark) {
        AlertDialog(
            onDismissRequest = { showRemark = false },
            title = { Text("设置备注") },
            text = {
                Column {
                    AimTextField(remarkText, { remarkText = it }, label = "备注名")
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "备注只保存在本机、只有你自己看得到，不会修改群名称，也不会通知群成员",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(enabled = !s.busy, onClick = { viewModel.setRemark(remarkText); showRemark = false }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { showRemark = false }) { Text("取消") } },
            shape = AimShapes.lg,
        )
    }
    if (showNickname) {
        AlertDialog(
            onDismissRequest = { showNickname = false },
            title = { Text("我在本群的昵称") },
            text = {
                Column {
                    AimTextField(nicknameText, { nicknameText = it }, label = "群昵称")
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "群内成员都会看到这个昵称；留空表示不设置，恢复为默认显示",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(enabled = !s.busy, onClick = { viewModel.setMyNickname(nicknameText); showNickname = false }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { showNickname = false }) { Text("取消") } },
            shape = AimShapes.lg,
        )
    }
    if (showAllMembers) {
        AlertDialog(
            onDismissRequest = { showAllMembers = false },
            title = { Text("群成员（${s.detail.members.size}）") },
            text = {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(s.detail.members, key = { it.userID }) { member ->
                        GroupMemberRow(
                            member = member,
                            isMe = member.userID == s.myID,
                            onClick = {
                                showAllMembers = false
                                onOpenUser(member.userID)
                            },
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showAllMembers = false }) { Text("关闭") } },
            shape = AimShapes.lg,
        )
    }
    // 成员管理：管理员/群主的能力入口，与「看资料」彻底分开
    if (showMemberManage) {
        AlertDialog(
            onDismissRequest = { showMemberManage = false },
            title = { Text("成员管理") },
            text = {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(s.detail.members, key = { it.userID }) { member ->
                        GroupMemberRow(
                            member = member,
                            isMe = member.userID == s.myID,
                            onClick = {
                                showMemberManage = false
                                selectedMember = member
                            },
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showMemberManage = false }) { Text("关闭") } },
            shape = AimShapes.lg,
        )
    }
}

/** 群成员头像格：头像 + 昵称，微信群资料的三/四列宫格样式 */
@Composable
private fun GroupMemberCell(member: GroupMember, isMe: Boolean, onClick: (() -> Unit)?) {
    Column(
        modifier = Modifier.fillMaxWidth().let { m -> if (onClick != null) m.clickable { onClick() } else m },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AimAvatar(member.displayName, member.faceURL, size = 46.dp)
        Spacer(Modifier.height(6.dp))
        Text(
            text = member.displayName.ifBlank { member.userID } + if (isMe) "（我）" else "",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}

/** 宫格最后一格：加号，点击邀请好友进群 */
@Composable
private fun GroupInviteCell(onClick: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().clickable { onClick() },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(androidx.compose.foundation.shape.CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.Add,
                contentDescription = "邀请成员",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp),
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "邀请",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 群成员列表行（查看更多群成员弹窗里用） */
@Composable
private fun GroupMemberRow(member: GroupMember, isMe: Boolean, onClick: (() -> Unit)?) {
    Row(
        Modifier
            .fillMaxWidth()
            .let { m -> if (onClick != null) m.clickable { onClick() } else m }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AimAvatar(member.displayName, member.faceURL, size = 42.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                member.displayName.ifBlank { member.userID } + if (isMe) "（我）" else "",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val memberSubtitle = buildList {
                if (isMe) add("我")
                if (member.muted) add("已禁言")
            }.joinToString(" · ")
            if (memberSubtitle.isNotBlank()) {
                Text(memberSubtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        RoleTag(member.roleLevel)
    }
}

@Composable
private fun RoleTag(level: Int) {
    val label = when { level >= 100 -> "群主"; level >= 60 -> "管理员"; else -> "成员" }
    val color = when { level >= 100 -> MaterialTheme.colorScheme.error; level >= 60 -> MaterialTheme.colorScheme.primary; else -> MaterialTheme.colorScheme.onSurfaceVariant }
    Text(label, style = MaterialTheme.typography.labelSmall, color = color, fontWeight = FontWeight.SemiBold)
}

private fun roleName(level: Int): String = when { level >= 100 -> "群主"; level >= 60 -> "管理员"; else -> "成员" }