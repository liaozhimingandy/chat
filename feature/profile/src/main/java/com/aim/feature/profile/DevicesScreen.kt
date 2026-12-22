package com.aim.feature.profile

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
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.QrCodeScanner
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
import com.aim.core.design.components.AimBannerTone
import com.aim.core.design.components.AimConfirmDialog
import com.aim.core.design.components.AimInfoBanner
import com.aim.core.design.components.AimLoading
import com.aim.core.design.components.AimSectionCard
import com.aim.core.design.components.AimSettingItem
import com.aim.core.design.components.AimSettingsGroup
import com.aim.core.design.components.AimTopBar
import com.aim.core.model.AimDevice

/**
 * 设备管理页：显示当前账户在服务端登记的所有设备，并支持逐台撤销 / 全部退出。
 *
 * 这里展示的是 AIM Server 的真实设备记录（devices 表），不是本地缓存，
 * 因此 Web / 桌面端扫码登录后出现的设备也会出现在这个列表里。
 */
@Composable
fun DevicesScreen(
    onBack: () -> Unit,
    onOpenScanLogin: () -> Unit,
    viewModel: DevicesViewModel = hiltViewModel(),
) {
    val s by viewModel.state.collectAsState()
    var pendingRevoke by remember { mutableStateOf<AimDevice?>(null) }
    var showLogoutAll by remember { mutableStateOf(false) }
    var showLogoutOthers by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { viewModel.load() }

    Column(Modifier.fillMaxSize()) {
        AimTopBar(title = "登录过的设备", onBack = onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            if (s.notice != null) {
                AimInfoBanner(s.notice ?: "", tone = AimBannerTone.SUCCESS, actionLabel = "关闭", onAction = viewModel::clearMessage, modifier = Modifier.padding(bottom = 8.dp))
            }
            if (s.error != null) {
                AimInfoBanner(s.error ?: "", tone = AimBannerTone.ERROR, actionLabel = "关闭", onAction = viewModel::clearMessage, modifier = Modifier.padding(bottom = 8.dp))
            }

            AimSectionCard(title = "登录过的设备", modifier = Modifier.padding(bottom = 12.dp)) {
                when {
                    s.loading && s.devices.isEmpty() -> AimLoading("正在读取设备列表…", modifier = Modifier.height(120.dp))
                    s.devices.isEmpty() -> Text(
                        "还没有设备记录。使用 Logto 登录后，当前手机会自动登记为一台设备。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    else -> s.devices.forEach { device ->
                        DeviceRow(
                            device = device,
                            enabled = !s.busy,
                            onRevoke = { pendingRevoke = device },
                        )
                    }
                }
            }

            AimSettingsGroup(
                title = "扫码授权",
                items = listOf(
                    AimSettingItem(Icons.Rounded.QrCodeScanner, "扫描网页/桌面登录二维码", onClick = onOpenScanLogin),
                ),
                modifier = Modifier.padding(bottom = 12.dp),
            )

            AimSettingsGroup(
                title = "设备下线",
                items = buildList {
                    if (s.devices.any { it.status == "active" && !it.isCurrent }) {
                        add(AimSettingItem(Icons.Rounded.Devices, "退出其他设备", onClick = { showLogoutOthers = true }))
                    }
                    add(AimSettingItem(Icons.AutoMirrored.Rounded.Logout, "退出全部设备", onClick = { showLogoutAll = true }))
                },
            )
            Spacer(Modifier.height(24.dp))
        }
    }

    if (s.loading && s.devices.isNotEmpty()) {
        AimLoading("正在刷新…", modifier = Modifier.fillMaxWidth().height(48.dp))
    }

    pendingRevoke?.let { device ->
        AimConfirmDialog(
            title = "退出该设备",
            message = "确定剔除「${device.deviceName.ifBlank { device.deviceID }}」吗？该设备的会话与刷新令牌会立即失效，连接也会被断开。",
            confirmText = "剔除设备",
            danger = true,
            onConfirm = {
                pendingRevoke = null
                viewModel.revoke(device.deviceID)
            },
            onDismiss = { pendingRevoke = null },
        )
    }

    if (showLogoutOthers) {
        AimConfirmDialog(
            title = "退出其他设备",
            message = "当前的网页端、桌面端和其它手机将全部退出登录，当前手机会保持登录。",
            confirmText = "退出其他设备",
            danger = true,
            onConfirm = {
                showLogoutOthers = false
                viewModel.logoutOthers()
            },
            onDismiss = { showLogoutOthers = false },
        )
    }

    if (showLogoutAll) {
        AimConfirmDialog(
            title = "退出全部设备",
            message = "所有设备（包括当前手机、网页和桌面端）都会退出登录，需要重新登录才能继续使用。",
            confirmText = "全部退出",
            danger = true,
            onConfirm = {
                showLogoutAll = false
                viewModel.logoutAll()
            },
            onDismiss = { showLogoutAll = false },
        )
    }
}

@Composable
private fun DeviceRow(device: AimDevice, enabled: Boolean, onRevoke: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.material3.Icon(
            Icons.Rounded.Devices,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    device.deviceName.ifBlank { device.deviceID },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                if (device.isCurrent) {
                    Spacer(Modifier.width(6.dp))
                    Text("当前设备", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
            }
            val loginAt = com.aim.core.common.AimFormat.parseIsoMillis(device.lastLoginAt)
                .takeIf { it > 0 }
                ?: com.aim.core.common.AimFormat.parseIsoMillis(device.lastActiveAt)
            val timeText = when {
                loginAt > 0 -> "最近登录：${com.aim.core.common.AimFormat.time(loginAt)}"
                device.lastActiveAt.isNotBlank() -> "最近活跃：${device.lastActiveAt}"
                else -> "最近活跃：—"
            }
            Text(
                listOf(device.typeLabel, device.platform.takeIf { it.isNotBlank() } ?: "", timeText)
                    .filter { it.isNotBlank() }
                    .joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (device.status != "active") {
                Text("已退出登录", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        // 当前设备不提供「剔除」入口，避免误把自己踢下线；其它在线设备（Web/桌面/其他手机）可逐台剔除
        if (device.status == "active" && !device.isCurrent) {
            TextButton(onClick = onRevoke, enabled = enabled) { Text("剔除") }
        }
    }
}
