package com.aim.feature.qr.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.aim.core.design.components.AimAvatar
import com.aim.core.design.components.AimConfirmDialog
import com.aim.core.design.components.AimEmptyState
import com.aim.core.design.components.AimLoading
import com.aim.core.design.components.AimPrimaryButton
import com.aim.core.design.components.AimSectionCard
import com.aim.core.design.components.AimSecondaryButton
import com.aim.core.design.components.AimTopBar
import com.aim.feature.qr.data.GroupInviteConfig
import com.aim.feature.qr.data.InviteExpiryOption
import com.aim.feature.qr.data.InviteUsageOption

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupQRCodeScreen(
    onBack: () -> Unit,
    viewModel: GroupQRCodeViewModel = hiltViewModel(),
) {
    val s by viewModel.state.collectAsState()
    val invite = s.invite
    val bitmap = rememberQrBitmap(invite?.inviteUrl)
    var showConfigSheet by remember { mutableStateOf(false) }
    var pendingRegenerateConfig by remember { mutableStateOf<GroupInviteConfig?>(null) }
    var showRegenerateConfirm by remember { mutableStateOf(false) }
    var showRevokeConfirm by remember { mutableStateOf(false) }
    var localMessage by remember { mutableStateOf<String?>(null) }
    val hasExistingInvite = invite != null

    Column(Modifier.fillMaxSize()) {
        AimTopBar(
            title = "群二维码",
            onBack = onBack,
            actions = {
                IconButton(
                    onClick = viewModel::refreshStatus,
                    enabled = !s.busy && !s.loading,
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "刷新二维码状态")
                }
            },
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val bannerError = if (s.permissionDenied && invite == null) null else s.error
            if (!bannerError.isNullOrBlank() || !s.notice.isNullOrBlank()) {
                QrMessageBanners(
                    error = bannerError,
                    notice = s.notice,
                    onDismissError = viewModel::clearError,
                    onDismissNotice = viewModel::clearNotice,
                )
                Spacer(Modifier.height(10.dp))
            }
            if (!localMessage.isNullOrBlank()) {
                QrMessageBanners(
                    error = null,
                    notice = localMessage,
                    onDismissError = {},
                    onDismissNotice = { localMessage = null },
                )
                Spacer(Modifier.height(10.dp))
            }

            AimSectionCard(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    AimAvatar(
                        name = s.group?.displayName ?: "群聊",
                        url = s.group?.faceURL,
                        size = 76.dp,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = s.group?.displayName ?: "群聊",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val memberCount = s.group?.memberCount ?: 0
                    if (memberCount > 0) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "$memberCount 名成员",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    val intro = s.group?.introduction.orEmpty().trim()
                    if (intro.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = intro,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(18.dp))
                    when {
                        s.loading || (s.busy && invite == null && s.error == null) -> AimLoading("正在生成群二维码…", Modifier.height(280.dp))
                        invite == null && s.permissionDenied -> {
                            AimEmptyState(
                                title = "暂无权限生成群二维码",
                                message = s.error ?: "仅群主或管理员可以生成群二维码，请让群主或管理员分享群二维码。",
                                icon = Icons.Rounded.Lock,
                                actionLabel = "重新检查",
                                onAction = viewModel::refreshStatus,
                            )
                        }
                        invite == null -> {
                            AimEmptyState(
                                title = "暂无有效的群二维码",
                                message = if (s.error.isNullOrBlank()) "当前没有可展示的群邀请二维码，可重新生成。" else "生成失败，请检查网络后重试。",
                                icon = Icons.Rounded.QrCode2,
                                actionLabel = "生成群二维码",
                                onAction = { showConfigSheet = true },
                            )
                        }
                        else -> {
                            QrCodeCard(
                                bitmap = bitmap,
                                description = "群聊邀请二维码",
                                modifier = Modifier.fillMaxWidth(0.74f),
                            )
                            Spacer(Modifier.height(12.dp))
                            Text(
                                text = "扫描二维码加入群聊",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "有效期：${invite.expiryDurationLabel()}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            if (invite != null) {
                Spacer(Modifier.height(12.dp))
                AimSectionCard(title = "当前群邀请", modifier = Modifier.fillMaxWidth()) {
                    if (s.busy) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(10.dp))
                    }
                    GroupInfoRow("状态", invite.statusLabel())
                    GroupInfoRow("有效期", invite.expiryStatusLabel())
                    GroupInfoRow("使用次数", invite.usageLabel())
                    GroupInfoRow("入群审核", invite.approvalLabel())
                    Spacer(Modifier.height(8.dp))
                    QrActionButtons(
                        bitmap = bitmap,
                        inviteUrl = invite.inviteUrl,
                        imageFileName = "aim_group_qr.png",
                        onMessage = { localMessage = it },
                    )
                    Spacer(Modifier.height(10.dp))
                    AimSecondaryButton(
                        text = "重新生成邀请",
                        onClick = { showConfigSheet = true },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !s.busy,
                        icon = Icons.Rounded.Refresh,
                    )
                    Spacer(Modifier.height(8.dp))
                    AimSecondaryButton(
                        text = "撤销当前邀请",
                        onClick = { showRevokeConfirm = true },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !s.busy,
                        icon = Icons.Rounded.DeleteOutline,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(
                text = "重新生成或撤销后，旧二维码和链接将立即失效；使用次数与有效期由服务端实时校验。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
            Spacer(Modifier.height(24.dp))
        }
    }

    if (showConfigSheet) {
        GroupInviteConfigSheet(
            initial = GroupInviteConfig.DEFAULT,
            isRegenerate = hasExistingInvite,
            onDismiss = { showConfigSheet = false },
            onConfirm = { config ->
                showConfigSheet = false
                if (hasExistingInvite) {
                    pendingRegenerateConfig = config
                    showRegenerateConfirm = true
                } else {
                    viewModel.regenerate(config)
                }
            },
        )
    }

    if (showRegenerateConfirm) {
        AimConfirmDialog(
            title = "重新生成群二维码？",
            message = "生成新二维码后，当前二维码和邀请链接将立即失效，已分享的旧码将无法继续邀请他人入群。",
            confirmText = "重新生成",
            dismissText = "取消",
            onConfirm = {
                showRegenerateConfirm = false
                pendingRegenerateConfig?.let(viewModel::regenerate)
                pendingRegenerateConfig = null
            },
            onDismiss = {
                showRegenerateConfirm = false
                pendingRegenerateConfig = null
            },
        )
    }

    if (showRevokeConfirm) {
        AimConfirmDialog(
            title = "撤销群二维码？",
            message = "撤销后当前群二维码和邀请链接将立即失效，已保存或分享的二维码将无法继续使用。",
            confirmText = "确认撤销",
            dismissText = "取消",
            danger = true,
            onConfirm = {
                showRevokeConfirm = false
                viewModel.revoke()
            },
            onDismiss = { showRevokeConfirm = false },
        )
    }
}

@Composable
private fun GroupInfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(76.dp),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GroupInviteConfigSheet(
    initial: GroupInviteConfig,
    isRegenerate: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (GroupInviteConfig) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var expiry by remember { mutableStateOf(initial.expiry) }
    var usage by remember { mutableStateOf(initial.usage) }
    var approval by remember { mutableStateOf(initial.approvalRequired) }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
        ) {
            Text(
                text = if (isRegenerate) "重新生成群二维码" else "生成群二维码",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(16.dp))

            Text("有效期", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                InviteExpiryOption.entries.forEach { option ->
                    FilterChip(
                        selected = expiry == option,
                        onClick = { expiry = option },
                        label = { Text(option.label) },
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            Text("使用次数", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                InviteUsageOption.entries.forEach { option ->
                    FilterChip(
                        selected = usage == option,
                        onClick = { usage = option },
                        label = { Text(option.label) },
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("入群需要管理员审核", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "开启后，扫码申请需要管理员审核通过才能加入群聊",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Switch(checked = approval, onCheckedChange = { approval = it })
            }

            if (isRegenerate) {
                Spacer(Modifier.height(16.dp))
                Text(
                    text = "重新生成后，旧二维码和邀请链接将立即失效。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Spacer(Modifier.height(20.dp))
            AimPrimaryButton(
                text = if (isRegenerate) "生成新二维码" else "生成二维码",
                onClick = { onConfirm(GroupInviteConfig(expiry, usage, approval)) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}