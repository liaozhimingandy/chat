package com.alsoapp.im

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.aim.core.design.components.AimAvatar
import com.aim.core.design.components.AimBannerTone
import com.aim.core.design.components.AimEmptyState
import com.aim.core.design.components.AimGroupAvatar
import com.aim.core.design.components.AimInfoBanner
import com.aim.core.design.components.AimLoading
import com.aim.core.design.components.AimSecondaryButton
import com.aim.core.design.components.AimSectionCard
import com.aim.core.design.components.AimTopBar
import com.aim.core.model.CapabilityNotes
import com.aim.core.sdk.SessionState
import com.aim.feature.contacts.GroupDetailViewModel
import com.aim.feature.profile.ProfileViewModel

@Composable
fun ProfileQrScreen(
    onBack: () -> Unit,
    onOpenScan: () -> Unit,
    viewModel: ProfileViewModel = hiltViewModel(),
) {
    val s by viewModel.state.collectAsState()
    val user = (s.session as? SessionState.SignedIn)?.user

    Column(Modifier.fillMaxSize()) {
        AimTopBar(title = "我的二维码", onBack = onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AimSectionCard(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    AimAvatar(user?.displayName ?: "未登录", user?.faceURL, size = 76.dp)
                    Spacer(Modifier.height(10.dp))
                    Text(
                        user?.displayName ?: "未登录",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "AIM ID：${user?.userID.orEmpty()}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(18.dp))
                    Box(
                        Modifier.fillMaxWidth(0.72f).aspectRatio(1f)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(18.dp)) {
                            Icon(Icons.Rounded.QrCode2, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(84.dp).height(84.dp))
                            Spacer(Modifier.height(10.dp))
                            Text("暂无法生成安全二维码", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "AIM SDK/Server 尚未提供二维码签发与验证接口，客户端不会用内部用户 ID 或 MD5 伪造二维码。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        AimSecondaryButton("保存", {}, modifier = Modifier.weight(1f), enabled = false)
                        AimSecondaryButton("分享", {}, modifier = Modifier.weight(1f), enabled = false)
                        AimSecondaryButton("扫一扫", onOpenScan, modifier = Modifier.weight(1f), icon = Icons.Rounded.QrCodeScanner)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            AimInfoBanner(text = CapabilityNotes.QR_CODE, tone = AimBannerTone.INFO)
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
fun GroupQrScreen(
    groupID: String,
    onBack: () -> Unit,
    onOpenScan: () -> Unit,
    viewModel: GroupDetailViewModel = hiltViewModel(),
) {
    val s by viewModel.state.collectAsState()
    val group = s.detail.group
    val isMember = s.myID.isNotBlank() && s.detail.members.any { it.userID == s.myID }

    Column(Modifier.fillMaxSize()) {
        AimTopBar(title = "群二维码", onBack = onBack)
        when {
            s.detail.loading && group == null -> AimLoading("正在加载群资料…")
            group == null -> AimEmptyState("无法获取群资料", "请确认你仍是该群成员，或稍后重试", Icons.Rounded.QrCode2, actionLabel = "重试", onAction = viewModel::refresh)
            else -> Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                AimSectionCard(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        AimGroupAvatar(listOf(group.groupName.ifBlank { "群" }), size = 76.dp)
                        Spacer(Modifier.height(10.dp))
                        Text(group.groupName.ifBlank { groupID }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(4.dp))
                        Text("${group.memberCount} 名成员", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(18.dp))
                        Box(
                            Modifier.fillMaxWidth(0.72f).aspectRatio(1f)
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(18.dp)) {
                                Icon(Icons.Rounded.QrCode2, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(84.dp).height(84.dp))
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    if (!isMember) "仅群成员可生成和分享群二维码" else "暂无法生成安全群二维码",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    textAlign = TextAlign.Center,
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    if (!isMember) "当前账号不在该群内，无法获取群邀请资格。" else "服务端尚未提供群邀请令牌签发、过期/撤销校验与扫码入群接口，客户端不会直接使用群 ID 伪造二维码。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                        Spacer(Modifier.height(18.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            AimSecondaryButton("保存", {}, modifier = Modifier.weight(1f), enabled = false)
                            AimSecondaryButton("分享", {}, modifier = Modifier.weight(1f), enabled = false)
                            AimSecondaryButton("扫一扫", onOpenScan, modifier = Modifier.weight(1f), icon = Icons.Rounded.QrCodeScanner)
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                AimInfoBanner(text = CapabilityNotes.QR_CODE, tone = AimBannerTone.INFO)
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}