package com.aim.feature.qr.ui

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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.aim.core.design.components.AimAvatar
import com.aim.core.design.components.AimBannerTone
import com.aim.core.design.components.AimErrorState
import com.aim.core.design.components.AimInfoBanner
import com.aim.core.design.components.AimLoading
import com.aim.core.design.components.AimPrimaryButton
import com.aim.core.design.components.AimSectionCard
import com.aim.core.design.components.AimTopBar
import com.aim.feature.qr.data.InviteGroup
import com.aim.feature.qr.data.InviteRelation
import com.aim.feature.qr.data.InviteUser
import com.aim.feature.qr.data.ResolvedInvite
import kotlinx.coroutines.delay

/**
 * 扫码 / App Link 统一入口：先由 SDK ResolveInvite 获取公开资料，再按邀请类型展示预览，
 * 必须用户点击确认后才调用 AcceptFriendInvite / AcceptGroupInvite。
 */
@Composable
fun QRInvitePreviewScreen(
    onBack: () -> Unit,
    onOpenGroupChat: (String) -> Unit,
    viewModel: InvitePreviewViewModel = hiltViewModel(),
) {
    val s by viewModel.state.collectAsState()
    val resolved = s.resolved
    val title = when {
        resolved?.isFriendInvite == true -> "好友邀请"
        resolved?.isGroupInvite == true -> "群聊邀请"
        else -> "邀请预览"
    }

    Column(Modifier.fillMaxSize()) {
        AimTopBar(title = title, onBack = onBack)
        when {
            s.loading -> AimLoading("正在验证邀请…")
            resolved == null -> AimErrorState(
                message = s.error ?: "邀请链接无效或已失效",
                onRetry = viewModel::resolve,
            )
            resolved.isFriendInvite -> FriendInvitePreview(
                resolved = resolved,
                relation = s.relation,
                submitting = s.submitting,
                accepted = s.accepted,
                successMessage = s.successMessage,
                error = s.error,
                onAccept = { viewModel.acceptFriend() },
                onClearError = viewModel::clearError,
                onClearSuccess = viewModel::clearSuccess,
            )
            resolved.isGroupInvite -> GroupInvitePreview(
                resolved = resolved,
                relation = s.relation,
                submitting = s.submitting,
                accepted = s.accepted,
                joinedNow = s.joinedNow,
                successMessage = s.successMessage,
                error = s.error,
                onAccept = { viewModel.acceptGroup() },
                onOpenGroupChat = onOpenGroupChat,
                onJoinedHandled = viewModel::consumeJoinedNow,
                onClearError = viewModel::clearError,
                onClearSuccess = viewModel::clearSuccess,
            )
            else -> AimErrorState(message = "不支持的邀请类型", onRetry = null)
        }
    }
}

@Composable
private fun FriendInvitePreview(
    resolved: ResolvedInvite,
    relation: InviteRelation,
    submitting: Boolean,
    accepted: Boolean,
    successMessage: String?,
    error: String?,
    onAccept: () -> Unit,
    onClearError: () -> Unit,
    onClearSuccess: () -> Unit,
) {
    val user = resolved.user ?: InviteUser(userID = resolved.targetID, nickname = "AIM 用户")
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (!error.isNullOrBlank()) {
            AimInfoBanner(text = error, tone = AimBannerTone.ERROR, actionLabel = "知道了", onAction = onClearError)
            Spacer(Modifier.height(10.dp))
        }
        if (!successMessage.isNullOrBlank()) {
            AimInfoBanner(text = successMessage, tone = AimBannerTone.SUCCESS, actionLabel = "关闭", onAction = onClearSuccess)
            Spacer(Modifier.height(10.dp))
        }
        AimSectionCard(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                AimAvatar(name = user.displayName, url = user.faceURL, size = 84.dp)
                Spacer(Modifier.height(12.dp))
                Text(
                    text = user.displayName,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "AIM ID：${user.userID}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "扫描二维码，添加我为 AIM 好友",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(18.dp))
                when {
                    relation == InviteRelation.SELF -> {
                        AimInfoBanner(text = "这是你自己的二维码，不能添加自己为好友。", tone = AimBannerTone.WARNING)
                    }
                    relation == InviteRelation.FRIEND -> {
                        AimInfoBanner(text = "你们已经是好友，无需重复添加。", tone = AimBannerTone.INFO)
                    }
                    relation == InviteRelation.PENDING || accepted -> {
                        AimPrimaryButton(
                            text = "申请已发送",
                            onClick = {},
                            modifier = Modifier.fillMaxWidth(),
                            enabled = false,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "好友申请已发送，等待对方同意",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    else -> {
                        AimPrimaryButton(
                            text = "添加到通讯录",
                            onClick = onAccept,
                            modifier = Modifier.fillMaxWidth(),
                            loading = submitting,
                            enabled = !submitting,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "点击确认后将向对方发送好友申请",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun GroupInvitePreview(
    resolved: ResolvedInvite,
    relation: InviteRelation,
    submitting: Boolean,
    accepted: Boolean,
    joinedNow: Boolean,
    successMessage: String?,
    error: String?,
    onAccept: () -> Unit,
    onOpenGroupChat: (String) -> Unit,
    onJoinedHandled: () -> Unit,
    onClearError: () -> Unit,
    onClearSuccess: () -> Unit,
) {
    val group = resolved.group ?: InviteGroup(groupID = resolved.targetID, groupName = "群聊")
    val latestOpenGroupChat by rememberUpdatedState(onOpenGroupChat)
    val latestJoinedHandled by rememberUpdatedState(onJoinedHandled)
    LaunchedEffect(joinedNow, group.groupID) {
        if (joinedNow && group.groupID.isNotBlank()) {
            delay(300)
            latestJoinedHandled()
            latestOpenGroupChat(group.groupID)
        }
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (!error.isNullOrBlank()) {
            AimInfoBanner(text = error, tone = AimBannerTone.ERROR, actionLabel = "知道了", onAction = onClearError)
            Spacer(Modifier.height(10.dp))
        }
        if (!successMessage.isNullOrBlank()) {
            AimInfoBanner(text = successMessage, tone = AimBannerTone.SUCCESS, actionLabel = "关闭", onAction = onClearSuccess)
            Spacer(Modifier.height(10.dp))
        }
        AimSectionCard(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                AimAvatar(name = group.displayName, url = group.faceURL, size = 84.dp)
                Spacer(Modifier.height(12.dp))
                Text(
                    text = group.displayName,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (group.memberCount > 0) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "${group.memberCount} 名成员",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                val intro = group.introduction.trim()
                if (intro.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = intro,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(16.dp))
                InviteMetaRow("入群方式", if (resolved.approvalRequired) "需要管理员审核" else "无需审核，可直接加入")
                if (resolved.usageLimit > 0) {
                    val remaining = if (resolved.remainingUses >= 0) resolved.remainingUses else (resolved.usageLimit - 0).coerceAtLeast(0)
                    InviteMetaRow("剩余可用次数", "$remaining 次")
                }
                if (resolved.expireAt > 0) {
                    val expired = resolved.expireAt <= System.currentTimeMillis()
                    InviteMetaRow("邀请有效期", if (expired) "已过期" else "有效")
                }
                Spacer(Modifier.height(16.dp))
                when {
                    relation == InviteRelation.MEMBER -> {
                        AimPrimaryButton(
                            text = "进入群聊",
                            onClick = { if (group.groupID.isNotBlank()) latestOpenGroupChat(group.groupID) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (successMessage.isNullOrBlank()) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "你已经是该群成员",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    accepted -> {
                        AimPrimaryButton(
                            text = if (joinedNow) "进入群聊" else "申请已提交",
                            onClick = { if (joinedNow && group.groupID.isNotBlank()) latestOpenGroupChat(group.groupID) },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = joinedNow,
                        )
                        if (!joinedNow) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "入群申请已提交，等待管理员审核",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    else -> {
                        AimPrimaryButton(
                            text = if (resolved.approvalRequired) "申请加入群聊" else "加入群聊",
                            onClick = onAccept,
                            modifier = Modifier.fillMaxWidth(),
                            loading = submitting,
                            enabled = !submitting,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = if (resolved.approvalRequired) "点击确认后提交入群申请，需管理员审核" else "点击确认后将直接加入群聊",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun InviteMetaRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.End,
        )
    }
}