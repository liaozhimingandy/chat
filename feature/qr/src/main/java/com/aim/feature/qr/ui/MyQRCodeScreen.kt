package com.aim.feature.qr.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import com.aim.core.design.components.AimErrorState
import com.aim.core.design.components.AimLoading
import com.aim.core.design.components.AimPrimaryButton
import com.aim.core.design.components.AimSectionCard
import com.aim.core.design.components.AimTopBar

@Composable
fun MyQRCodeScreen(
    onBack: () -> Unit,
    viewModel: MyQRCodeViewModel = hiltViewModel(),
) {
    val s by viewModel.state.collectAsState()
    var showRefreshConfirm by remember { mutableStateOf(false) }
    var localMessage by remember { mutableStateOf<String?>(null) }
    val invite = s.invite
    val qrBitmap = rememberQrBitmap(invite?.inviteUrl)
    val displayName = s.user?.displayName ?: "AIM 用户"
    val userName = s.user?.userName.orEmpty()
    val aimID = s.user?.userID.orEmpty()
    // 名片优先展示公开用户名；未设置用户名时退回内部用户 ID（不影响二维码本身的可用性）
    val cardSubtitle = when {
        userName.isNotBlank() -> "@$userName"
        aimID.isNotBlank() -> "用户 ID：$aimID"
        else -> ""
    }
    // 整张名片（头像+昵称+用户名+二维码）既是页面展示内容，也是保存/分享的图片
    val card = rememberQrNameCard(
        qr = qrBitmap,
        title = displayName,
        subtitle = cardSubtitle,
        footer = "扫一扫上面的二维码图案，加我为朋友",
        avatarUrl = s.user?.faceURL,
    )

    Column(Modifier.fillMaxSize()) {
        AimTopBar(title = "我的二维码", onBack = onBack)
        when {
            s.loading && invite == null -> AimLoading("正在生成个人二维码…")
            invite == null -> AimErrorState(
                message = s.error ?: "暂时无法生成个人二维码",
                onRetry = viewModel::retry,
            )
            else -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                AimSectionCard(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        QrNameCardImage(
                            bitmap = card,
                            description = "我的 AIM 好友二维码名片",
                            modifier = Modifier.fillMaxWidth(0.92f),
                        )
                        if (invite.expireAt > 0) {
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = invite.expiryStatusLabel(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.height(16.dp))
                        QrActionButtons(
                            bitmap = card,
                            inviteUrl = invite.inviteUrl,
                            imageFileName = "aim_friend_card.png",
                            onMessage = { localMessage = it },
                        )
                        Spacer(Modifier.height(10.dp))
                        AimPrimaryButton(
                            text = "刷新二维码",
                            onClick = { showRefreshConfirm = true },
                            modifier = Modifier.fillMaxWidth(),
                            loading = s.refreshing,
                            icon = Icons.Rounded.Refresh,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                QrMessageBanners(
                    error = s.error,
                    notice = s.notice,
                    onDismissError = viewModel::clearError,
                    onDismissNotice = viewModel::clearNotice,
                )
                if (!localMessage.isNullOrBlank()) {
                    Spacer(Modifier.height(8.dp))
                    QrMessageBanners(
                        error = null,
                        notice = localMessage,
                        onDismissError = {},
                        onDismissNotice = { localMessage = null },
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "保存或分享得到的就是上面这张名片；好友扫码并确认后会向你发送好友申请，刷新二维码后旧码将立即失效。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    if (showRefreshConfirm) {
        AimConfirmDialog(
            title = "刷新个人二维码？",
            message = "刷新后旧二维码将立即失效，之前保存或分享的旧码将无法继续添加你。",
            confirmText = "确认刷新",
            dismissText = "取消",
            onConfirm = {
                showRefreshConfirm = false
                viewModel.refreshInvite()
            },
            onDismiss = { showRefreshConfirm = false },
        )
    }
}