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
    val bitmap = rememberQrBitmap(invite?.inviteUrl)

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
                        AimAvatar(
                            name = s.user?.displayName ?: "AIM 用户",
                            url = s.user?.faceURL,
                            size = 76.dp,
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = s.user?.displayName ?: "AIM 用户",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "AIM ID：${s.user?.userID.orEmpty()}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "扫描二维码，添加我为 AIM 好友",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(18.dp))
                        QrCodeCard(
                            bitmap = bitmap,
                            description = "我的 AIM 好友二维码",
                            modifier = Modifier.fillMaxWidth(0.74f),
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
                            bitmap = bitmap,
                            inviteUrl = invite.inviteUrl,
                            imageFileName = "aim_friend_qr.png",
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
                    text = "好友扫码并确认后，会向你发送好友申请；刷新二维码后旧码将立即失效。",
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