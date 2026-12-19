package com.aim.feature.contacts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.aim.core.design.components.AimAvatar
import com.aim.core.design.components.AimBannerTone
import com.aim.core.design.components.AimConfirmDialog
import com.aim.core.design.components.AimErrorState
import com.aim.core.design.components.AimInfoBanner
import com.aim.core.design.components.AimLoading
import com.aim.core.design.components.AimPrimaryButton
import com.aim.core.design.components.AimSecondaryButton
import com.aim.core.design.components.AimSectionCard
import com.aim.core.design.components.AimSettingsRow
import com.aim.core.design.components.AimTextField
import com.aim.core.design.components.AimTopBar
import com.aim.core.design.theme.AimShapes

@Composable
fun ContactDetailScreen(
    onBack: () -> Unit,
    onOpenChat: (String) -> Unit,
    onStartVoiceCall: (String) -> Unit,
    onStartVideoCall: (String) -> Unit,
    viewModel: ContactDetailViewModel = hiltViewModel(),
) {
    val s by viewModel.state.collectAsState()
    var showRemark by remember { mutableStateOf(false) }
    var showTags by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showAddFriend by remember { mutableStateOf(false) }
    var showClearHistoryConfirm by remember { mutableStateOf(false) }
    var remark by remember { mutableStateOf("") }
    var tagsText by remember { mutableStateOf("") }
    var groupName by remember { mutableStateOf("") }
    var addMsg by remember { mutableStateOf("你好，我想加你为好友") }

    Column(Modifier.fillMaxSize()) {
        AimTopBar(title = s.friend?.displayName ?: s.user?.displayName ?: viewModel.userID(), onBack = onBack)
        if (s.loading) { AimLoading("正在加载资料…"); return@Column }
        if (s.error != null && s.user == null) { AimErrorState(s.error ?: "", onRetry = viewModel::refresh); return@Column }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (s.notice != null) AimInfoBanner(s.notice ?: "", tone = AimBannerTone.SUCCESS, actionLabel = "关闭", onAction = viewModel::clearMessage)
            if (s.error != null) AimInfoBanner(s.error ?: "", tone = AimBannerTone.ERROR, actionLabel = "关闭", onAction = viewModel::clearMessage)

            AimSectionCard {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    AimAvatar(s.friend?.displayName ?: s.user?.displayName ?: viewModel.userID(), s.user?.faceURL ?: s.friend?.faceURL, size = 82.dp)
                    Spacer(Modifier.height(10.dp))
                    Text(s.friend?.displayName ?: s.user?.displayName ?: viewModel.userID(), style = MaterialTheme.typography.headlineSmall)
                    Text("AIM ID：${viewModel.userID()}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (s.friend?.tags?.isNotEmpty() == true) {
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            s.friend?.tags?.forEach { tag -> Text("#$tag", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium) }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    if (s.friend != null) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AimSecondaryButton("消息", { onOpenChat(viewModel.conversationID()) }, modifier = Modifier.weight(1f), icon = Icons.Rounded.ChatBubble)
                            AimSecondaryButton("语音", { onStartVoiceCall(viewModel.userID()) }, modifier = Modifier.weight(1f), icon = Icons.Rounded.Call)
                            AimSecondaryButton("视频", { onStartVideoCall(viewModel.userID()) }, modifier = Modifier.weight(1f), icon = Icons.Rounded.Videocam)
                        }
                    } else {
                        AimPrimaryButton("添加好友", { showAddFriend = true }, modifier = Modifier.fillMaxWidth(), icon = Icons.Rounded.PersonAdd)
                    }
                }
            }

            if (s.friend != null) {
                AimSectionCard(title = "聊天设置") {
                    AimSettingsRow(Icons.Rounded.NotificationsOff, "消息免打扰", if (s.muted) "已开启：仍接收消息，不播放普通消息通知音" else "关闭普通消息通知音与提醒", trailing = {
                        androidx.compose.material3.Switch(checked = s.muted, onCheckedChange = viewModel::setMuted)
                    })
                    AimSettingsRow(Icons.Rounded.PushPin, "会话置顶", if (s.pinned) "已置顶到会话列表顶部" else "置顶后显示在会话列表顶部", trailing = {
                        androidx.compose.material3.Switch(checked = s.pinned, onCheckedChange = viewModel::setPinned)
                    })
                    AimSettingsRow(Icons.Rounded.DeleteSweep, "清空本机聊天记录", "仅清空本机记录，不删除服务端历史消息", onClick = { showClearHistoryConfirm = true })
                }
                AimSectionCard(title = "好友设置") {
                    AimSettingsRow(Icons.Rounded.Edit, "好友备注", s.friend?.remark?.ifBlank { "未设置" } ?: "未设置", onClick = { remark = s.friend?.remark.orEmpty(); showRemark = true })
                    AimSettingsRow(Icons.Rounded.PushPin, "特别关注", "开启后好友将在通讯录中优先展示", trailing = {
                        Switch(checked = s.friend?.isPinned == true, onCheckedChange = viewModel::setSpecialFollow)
                    })
                    AimSettingsRow(Icons.Rounded.Edit, "好友分组与标签", "分组：${s.friend?.groupName?.ifBlank { "未分组" } ?: "未分组"} · 标签 ${s.friend?.tags?.size ?: 0} 个", onClick = {
                        tagsText = s.friend?.tags?.joinToString(",").orEmpty()
                        groupName = s.friend?.groupName.orEmpty()
                        showTags = true
                    })
                    AimSettingsRow(Icons.Rounded.Block, if (s.isBlack) "移出黑名单" else "加入黑名单", if (s.isBlack) "移出后对方可以重新向你发送消息" else "加入后对方将无法向你发送消息", onClick = { viewModel.toggleBlacklist(!s.isBlack) })
                    AimSettingsRow(Icons.Rounded.Delete, "删除好友", "删除后将从好友列表中移除", onClick = { showDeleteConfirm = true })
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (showRemark) {
        AlertDialog(
            onDismissRequest = { showRemark = false }, title = { Text("设置好友备注") },
            text = { AimTextField(remark, { remark = it }, label = "备注名") },
            confirmButton = { TextButton(onClick = { viewModel.updateRemark(remark); showRemark = false }) { Text("保存") } },
            dismissButton = { TextButton(onClick = { showRemark = false }) { Text("取消") } }, shape = AimShapes.lg,
        )
    }
    if (showTags) {
        AlertDialog(
            onDismissRequest = { showTags = false }, title = { Text("好友分组与标签") },
            text = {
                Column {
                    AimTextField(groupName, { groupName = it }, label = "好友分组名称")
                    Spacer(Modifier.height(8.dp))
                    AimTextField(tagsText, { tagsText = it }, label = "标签（逗号分隔）", placeholder = "同事,重要客户")
                }
            },
            confirmButton = { TextButton(onClick = {
                viewModel.updateTags(tagsText.split(",", "，").map { it.trim() }.filter { it.isNotBlank() }, groupName.trim())
                showTags = false
            }) { Text("保存") } },
            dismissButton = { TextButton(onClick = { showTags = false }) { Text("取消") } }, shape = AimShapes.lg,
        )
    }
    if (showDeleteConfirm) {
        AimConfirmDialog("删除好友", "确定删除好友「${s.friend?.displayName ?: viewModel.userID()}」？", "删除", danger = true, onConfirm = { viewModel.deleteFriend(); showDeleteConfirm = false }, onDismiss = { showDeleteConfirm = false })
    }
    if (showClearHistoryConfirm) {
        AimConfirmDialog(
            title = "清空本机聊天记录",
            message = "仅清空与该联系人的本机聊天记录，不会删除服务端历史消息，其他设备不受影响。确定继续吗？",
            confirmText = "清空本机记录",
            danger = true,
            onConfirm = { viewModel.clearHistory(); showClearHistoryConfirm = false },
            onDismiss = { showClearHistoryConfirm = false },
        )
    }
    if (showAddFriend) {
        AlertDialog(
            onDismissRequest = { showAddFriend = false }, title = { Text("添加好友") },
            text = { AimTextField(addMsg, { addMsg = it }, label = "验证消息", singleLine = false) },
            confirmButton = { TextButton(enabled = !s.busy, onClick = { viewModel.addFriend(addMsg); showAddFriend = false }) { Text("发送申请") } },
            dismissButton = { TextButton(onClick = { showAddFriend = false }) { Text("取消") } }, shape = AimShapes.lg,
        )
    }
}

