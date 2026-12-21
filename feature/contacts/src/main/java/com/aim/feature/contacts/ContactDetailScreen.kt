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
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Sell
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.aim.core.design.components.AimBannerTone
import com.aim.core.design.components.AimConfirmDialog
import com.aim.core.design.components.AimErrorState
import com.aim.core.design.components.AimInfoBanner
import com.aim.core.design.components.AimLoading
import com.aim.core.design.components.AimPrimaryButton
import com.aim.core.design.components.AimProfileDangerAction
import com.aim.core.design.components.AimProfileHeaderCard
import com.aim.core.design.components.AimSecondaryButton
import com.aim.core.design.components.AimSettingItem
import com.aim.core.design.components.AimSettingsGroup
import com.aim.core.design.components.AimTextField
import com.aim.core.design.components.AimTopBar
import com.aim.core.design.components.AimUserProfileAvatar
import com.aim.core.design.theme.AimShapes
import com.aim.core.navigation.LinkRouter

/**
 * 联系人资料页，参考微信资料页。
 *
 * 展示规则全部收敛在 [ContactProfile] 里：好友能看备注 / 标签 / 分组 / 聊天设置，
 * 非好友只展示公开资料（头像 + 昵称），标题栏与正文都不出现 userID 等内部标识。
 * 排版复用 [AimProfileHeaderCard] 等公共组件，与群资料页保持一致。
 */
@Composable
fun ContactDetailScreen(
    onBack: () -> Unit,
    onOpenChat: (String) -> Unit,
    onStartVoiceCall: (String) -> Unit,
    onStartVideoCall: (String) -> Unit,
    viewModel: ContactDetailViewModel = hiltViewModel(),
) {
    val s by viewModel.state.collectAsState()
    val profile = remember(s.friend, s.user) { ContactProfile.of(s.friend, s.user) }
    val context = LocalContext.current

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
        AimTopBar(title = "", onBack = onBack)
        if (s.loading) { AimLoading("正在加载资料…"); return@Column }
        if (s.error != null && s.user == null) { AimErrorState(s.error ?: "", onRetry = viewModel::refresh); return@Column }

        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (s.notice != null) AimInfoBanner(s.notice ?: "", tone = AimBannerTone.SUCCESS, actionLabel = "关闭", onAction = viewModel::clearMessage)
            if (s.error != null) AimInfoBanner(s.error ?: "", tone = AimBannerTone.ERROR, actionLabel = "关闭", onAction = viewModel::clearMessage)

            AimProfileHeaderCard(
                title = profile.displayName,
                avatar = { AimUserProfileAvatar(profile.avatarName, profile.avatarUrl) },
                subtitles = profile.subtitles,
                tags = profile.tagsForHeader,
                // 签名/简介里的链接统一交给 LinkRouter（默认 AIM 内置浏览器）
                onOpenUrl = { url -> LinkRouter.open(context, url) },
                actions = {
                    if (profile.isFriend) {
                        AimPrimaryButton("发消息", { onOpenChat(viewModel.conversationID()) }, modifier = Modifier.fillMaxWidth(), icon = Icons.Rounded.ChatBubble)
                        Spacer(Modifier.height(10.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AimSecondaryButton("语音通话", { onStartVoiceCall(viewModel.userID()) }, modifier = Modifier.weight(1f), icon = Icons.Rounded.Call)
                            AimSecondaryButton("视频通话", { onStartVideoCall(viewModel.userID()) }, modifier = Modifier.weight(1f), icon = Icons.Rounded.Videocam)
                        }
                    } else {
                        AimPrimaryButton("添加到通讯录", { showAddFriend = true }, modifier = Modifier.fillMaxWidth(), icon = Icons.Rounded.PersonAdd)
                    }
                },
            )

            if (profile.showsPrivateInfo) {
                FriendProfileSections(
                    profile = profile,
                    muted = s.muted,
                    pinned = s.pinned,
                    specialFollow = s.friend?.isPinned == true,
                    isBlack = s.isBlack,
                    onEditRemark = { remark = profile.remark; showRemark = true },
                    onEditTags = {
                        tagsText = profile.tagList.joinToString(",")
                        groupName = profile.groupName
                        showTags = true
                    },
                    onToggleMuted = viewModel::setMuted,
                    onTogglePinned = viewModel::setPinned,
                    onClearHistory = { showClearHistoryConfirm = true },
                    onToggleSpecialFollow = viewModel::setSpecialFollow,
                    onToggleBlacklist = { viewModel.toggleBlacklist(!s.isBlack) },
                )
                AimProfileDangerAction("删除好友", onClick = { showDeleteConfirm = true })
            } else {
                AimSettingsGroup(
                    title = "公开资料",
                    items = listOf(
                        AimSettingItem(icon = Icons.Rounded.Person, title = "昵称", value = profile.displayName),
                    ),
                    footer = "对方还不是你的好友，只能查看头像与昵称。备注、标签、分组和聊天设置属于个人数据，添加为好友后才会出现。",
                )
            }

            Spacer(Modifier.height(28.dp))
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
        AimConfirmDialog("删除好友", "确定删除好友「${profile.displayName}」？", "删除", danger = true, onConfirm = { viewModel.deleteFriend(); showDeleteConfirm = false }, onDismiss = { showDeleteConfirm = false })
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

/** 好友专属的资料 / 聊天设置 / 好友管理三组卡片。 */
@Composable
private fun FriendProfileSections(
    profile: ContactProfile,
    muted: Boolean,
    pinned: Boolean,
    specialFollow: Boolean,
    isBlack: Boolean,
    onEditRemark: () -> Unit,
    onEditTags: () -> Unit,
    onToggleMuted: (Boolean) -> Unit,
    onTogglePinned: (Boolean) -> Unit,
    onClearHistory: () -> Unit,
    onToggleSpecialFollow: (Boolean) -> Unit,
    onToggleBlacklist: () -> Unit,
) {
    AimSettingsGroup(
        title = "好友资料",
        items = buildList {
            add(AimSettingItem(Icons.Rounded.Edit, "备注名", profile.remarkLabel, onClick = onEditRemark))
            if (profile.showsNicknameRow) add(AimSettingItem(Icons.Rounded.Person, "昵称", profile.nickname))
            add(AimSettingItem(Icons.Rounded.Sell, "分组与标签", profile.groupAndTagsLabel, onClick = onEditTags))
        },
    )
    AimSettingsGroup(
        title = "聊天设置",
        items = listOf(
            AimSettingItem(Icons.Rounded.NotificationsOff, "消息免打扰", trailing = { Switch(checked = muted, onCheckedChange = onToggleMuted) }),
            AimSettingItem(Icons.Rounded.PushPin, "会话置顶", trailing = { Switch(checked = pinned, onCheckedChange = onTogglePinned) }),
            AimSettingItem(Icons.Rounded.DeleteSweep, "清空本机聊天记录", onClick = onClearHistory),
        ),
    )
    AimSettingsGroup(
        title = "好友管理",
        items = listOf(
            AimSettingItem(Icons.Rounded.PushPin, "特别关注", trailing = { Switch(checked = specialFollow, onCheckedChange = onToggleSpecialFollow) }),
            AimSettingItem(Icons.Rounded.Block, if (isBlack) "移出黑名单" else "加入黑名单", onClick = onToggleBlacklist),
        ),
    )
}
