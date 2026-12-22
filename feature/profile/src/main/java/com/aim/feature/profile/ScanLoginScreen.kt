package com.aim.feature.profile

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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.aim.core.design.components.AimBannerTone
import com.aim.core.design.components.AimInfoBanner
import com.aim.core.design.components.AimLoading
import com.aim.core.design.components.AimPrimaryButton
import com.aim.core.design.components.AimSectionCard
import com.aim.core.design.components.AimTopBar
import com.aim.core.design.theme.AimShapes

/**
 * 扫码登录确认页。
 *
 * 流程：扫码 → 服务端把二维码推进到 SCANNED 并返回目标设备信息 → 用户在这里看清楚
 * 「哪台设备、什么系统、什么时候发起」之后，才自己决定允许或拒绝。
 * 移动端永远不会把目标设备的 Token 交还给自己，目标设备必须自行轮询领取。
 */
@Composable
fun ScanLoginScreen(
    ticket: String,
    onBack: () -> Unit,
    viewModel: ScanLoginViewModel = hiltViewModel(),
) {
    val s by viewModel.state.collectAsState()

    LaunchedEffect(ticket) {
        if (ticket.isNotBlank()) viewModel.scan("aim://login?ticket=$ticket")
    }

    Column(Modifier.fillMaxSize()) {
        AimTopBar(title = "网页登录确认", onBack = onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            if (s.error != null) {
                AimInfoBanner(s.error ?: "", tone = AimBannerTone.ERROR, modifier = Modifier.padding(bottom = 4.dp))
                if (ticket.isNotBlank() && s.target == null && !s.loading) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                        TextButton(onClick = { viewModel.retry("aim://login?ticket=$ticket") }) { Text("重新校验") }
                    }
                }
            }
            if (s.confirmed != null) {
                AimInfoBanner(s.confirmed ?: "", tone = AimBannerTone.SUCCESS, modifier = Modifier.padding(bottom = 8.dp))
            }
            if (ticket.isBlank()) {
                AimInfoBanner("二维码内容不完整，请重新扫描。", tone = AimBannerTone.ERROR)
                return@Column
            }

            val target = s.target
            if (target == null) {
                if (s.loading) {
                    AimLoading("正在校验二维码…", modifier = Modifier.height(160.dp))
                } else if (s.confirmed == null && s.error == null) {
                    AimInfoBanner("二维码已失效或状态不再允许授权，请在网页端刷新二维码后重新扫描。", tone = AimBannerTone.INFO)
                }
                return@Column
            }

            AimSectionCard(title = "登录请求来自", modifier = Modifier.padding(bottom = 12.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    InfoLine("设备名称", target.deviceName.ifBlank { "未命名设备" })
                    InfoLine("设备类型", target.deviceType.ifBlank { "—" })
                    InfoLine("系统平台", target.platform.ifBlank { "—" })
                    if (target.osVersion.isNotBlank()) InfoLine("系统版本", target.osVersion)
                    if (target.appVersion.isNotBlank()) InfoLine("客户端版本", target.appVersion)
                    if (target.requestedAt.isNotBlank()) InfoLine("发起时间", target.requestedAt)
                }
            }

            AimInfoBanner(
                "确认后，这台设备将获得你自己的 AIM 登录凭证，可以收发你的消息。请确认是你本人发起的登录。",
                tone = AimBannerTone.WARNING,
            )
            Spacer(Modifier.height(16.dp))
            AimPrimaryButton(
                text = if (s.busy) "处理中…" else "允许登录",
                onClick = { viewModel.confirm(true) },
                modifier = Modifier.fillMaxWidth(),
                loading = s.busy,
            )
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                TextButton(onClick = { viewModel.confirm(false) }, enabled = !s.busy) { Text("拒绝登录") }
            }
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
}
