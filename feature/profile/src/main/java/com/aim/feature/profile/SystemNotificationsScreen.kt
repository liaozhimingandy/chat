package com.aim.feature.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.aim.core.common.AimFormat
import com.aim.core.design.components.AimBannerTone
import com.aim.core.design.components.AimConfirmDialog
import com.aim.core.design.components.AimInfoBanner
import com.aim.core.design.components.AimLoading
import com.aim.core.design.components.AimSectionCard
import com.aim.core.design.components.AimTopBar
import com.aim.core.model.AimDevice

/**
 * 系统通知（账号登录提醒）：消息列表里的「系统通知」会话点进来后展示。
 *
 * 数据直接来自服务端设备记录（im_device）：
 * - 新设备（尤其是 Web 端扫码）登录后会产生最新一条通知；
 * - 在线设备可在这里直接「退出登录」（剔除），退出后记录仍保留为历史。
 */
@Composable
fun SystemNotificationsScreen(
    onBack: () -> Unit,
    viewModel: DevicesViewModel = hiltViewModel(),
) {
    val s by viewModel.state.collectAsState()
    var pendingRevoke by remember { mutableStateOf<AimDevice?>(null) }

    LaunchedEffect(Unit) { viewModel.load() }

    val notices = remember(s.devices) {
        s.devices
            .filter { !it.isCurrent && noticeTime(it) > 0 }
            .sortedByDescending { noticeTime(it) }
    }

    Column(Modifier.fillMaxSize()) {
        AimTopBar(title = "系统通知", onBack = onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            if (s.notice != null) {
                AimInfoBanner(
                    s.notice ?: "",
                    tone = AimBannerTone.SUCCESS,
                    actionLabel = "关闭",
                    onAction = viewModel::clearMessage,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
            if (s.error != null) {
                AimInfoBanner(
                    s.error ?: "",
                    tone = AimBannerTone.ERROR,
                    actionLabel = "关闭",
                    onAction = viewModel::clearMessage,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
            AimSectionCard(title = "登录提醒", modifier = Modifier.padding(bottom = 12.dp)) {
                when {
                    s.loading && notices.isEmpty() -> AimLoading("正在读取登录记录…", modifier = Modifier.height(120.dp))
                    notices.isEmpty() -> Text(
                        "暂无其他设备的登录记录。Web 端或桌面端扫码登录后，这里会收到系统通知。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    else -> notices.forEach { device -> NoticeRow(device = device, enabled = !s.busy, onRevoke = { pendingRevoke = device }) }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    pendingRevoke?.let { device ->
        AimConfirmDialog(
            title = "退出该端登录",
            message = "确定退出「${device.deviceName.ifBlank { device.deviceID }}」吗？退出后该设备需要重新扫码登录。",
            confirmText = "退出登录",
            danger = true,
            onConfirm = {
                pendingRevoke = null
                viewModel.revoke(device.deviceID)
            },
            onDismiss = { pendingRevoke = null },
        )
    }
}

@Composable
private fun NoticeRow(device: AimDevice, enabled: Boolean, onRevoke: () -> Unit) {
    val active = device.status == "active"
    val label = when {
        device.deviceType.equals("web", true) || device.platform.equals("web", true) -> "Web 端"
        device.deviceType.equals("desktop", true) || device.platform.equals("desktop", true) -> "桌面端"
        else -> device.typeLabel
    }
    val name = device.deviceName.ifBlank { device.deviceID }
    val ts = noticeTime(device)
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(
            if (active) Icons.Rounded.Devices else Icons.AutoMirrored.Rounded.Logout,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                if (active) "$label 已登录" else "$label 已退出登录",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
            Text(
                buildString {
                    if (ts > 0) append(AimFormat.time(ts))
                    if (device.status.isNotBlank()) {
                        if (isNotEmpty()) append(" · ")
                        append(if (active) "当前在线" else "已退出")
                    }
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (active) {
            TextButton(onClick = onRevoke, enabled = enabled) { Text("退出登录") }
        }
    }
}

private fun noticeTime(d: AimDevice): Long {
    val login = AimFormat.parseIsoMillis(d.lastLoginAt)
    if (login > 0) return login
    val active = AimFormat.parseIsoMillis(d.lastActiveAt)
    if (active > 0) return active
    return AimFormat.parseIsoMillis(d.firstLoginAt)
}