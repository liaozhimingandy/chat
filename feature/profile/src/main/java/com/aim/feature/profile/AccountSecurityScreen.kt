package com.aim.feature.profile

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.aim.core.design.components.AimAvatar
import com.aim.core.design.components.AimBannerTone
import com.aim.core.design.components.AimConfirmDialog
import com.aim.core.design.components.AimInfoBanner
import com.aim.core.design.components.AimSectionCard
import com.aim.core.design.components.AimSettingItem
import com.aim.core.design.components.AimSettingsGroup
import com.aim.core.design.components.AimTextField
import com.aim.core.design.components.AimTopBar
import com.aim.core.design.theme.AimShapes
import com.aim.core.model.AppSession
import com.aim.core.sdk.SessionState

@Composable
fun AccountSecurityScreen(
    onBack: () -> Unit,
    onOpenProfileInfo: () -> Unit,
    onOpenDevices: () -> Unit = {},
    viewModel: ProfileViewModel = hiltViewModel(),
) {
    val s by viewModel.state.collectAsState()
    val user = (s.session as? SessionState.SignedIn)?.user
    var showTokenDialog by remember { mutableStateOf(false) }
    var showLogoutConfirm by remember { mutableStateOf(false) }
    var token by remember { mutableStateOf("") }

    Column(Modifier.fillMaxSize().imePadding()) {
        AimTopBar(title = "账号与安全", onBack = onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            if (s.notice != null) {
                AimInfoBanner(s.notice ?: "", tone = AimBannerTone.SUCCESS, actionLabel = "关闭", onAction = viewModel::clearMessage, modifier = Modifier.padding(bottom = 8.dp))
            }
            if (s.error != null) {
                AimInfoBanner(s.error ?: "", tone = AimBannerTone.ERROR, actionLabel = "关闭", onAction = viewModel::clearMessage, modifier = Modifier.padding(bottom = 8.dp))
            }
            AimSectionCard(title = "当前账号", modifier = Modifier.padding(bottom = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
                    AimAvatar(user?.displayName ?: "未登录", user?.faceURL, size = 52.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(user?.displayName ?: "未登录", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(user?.let { "AIM ID：${it.userID}" } ?: "请先登录", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            AimSettingsGroup(
                title = "账号",
                items = listOf(
                    AimSettingItem(Icons.Rounded.Person, "个人资料", onClick = onOpenProfileInfo),
                    AimSettingItem(Icons.Rounded.Key, "更新访问令牌", onClick = { token = ""; showTokenDialog = true }),
                    AimSettingItem(Icons.Rounded.Devices, "登录过的设备", onClick = onOpenDevices),
                ),
                modifier = Modifier.padding(bottom = 18.dp),
            )
            AimSectionCard(title = "多账号", modifier = Modifier.padding(bottom = 18.dp)) {
                val accounts = s.accounts
                if (accounts.isEmpty()) {
                    Text("暂无其他已保存账号", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    accounts.forEach { account ->
                        SavedAccountRow(
                            session = account,
                            checked = account.userID == user?.userID,
                            enabled = !s.busy,
                            onSwitch = { if (account.userID != user?.userID) viewModel.switchAccount(account.userID) },
                        )
                    }
                }
            }
            AimSettingsGroup(
                items = listOf(
                    AimSettingItem(Icons.AutoMirrored.Rounded.Logout, "退出登录", onClick = { showLogoutConfirm = true }),
                ),
            )
            Spacer(Modifier.height(24.dp))
        }
    }

    if (showLogoutConfirm) {
        AimConfirmDialog(
            title = "退出登录",
            message = "确定退出当前账号「${user?.displayName ?: "未登录"}」吗？退出后将清除本机保存的登录凭证并断开连接。",
            confirmText = "退出登录",
            danger = true,
            onConfirm = {
                showLogoutConfirm = false
                viewModel.logout()
            },
            onDismiss = { showLogoutConfirm = false },
        )
    }

    if (showTokenDialog) {
        AlertDialog(
            onDismissRequest = { showTokenDialog = false },
            title = { Text("更新访问令牌") },
            text = {
                Column {
                    AimTextField(
                        value = token,
                        onValueChange = { token = it },
                        label = "新的访问令牌",
                        placeholder = "粘贴访问令牌",
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                    )
                    Spacer(Modifier.height(6.dp))
                    Text("更新后将立即校验令牌有效性。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = {
                TextButton(
                    enabled = token.isNotBlank() && !s.busy,
                    onClick = {
                        viewModel.updateToken(token.trim())
                        showTokenDialog = false
                    },
                ) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { showTokenDialog = false }) { Text("取消") } },
            shape = AimShapes.lg,
        )
    }
}

@Composable
private fun SavedAccountRow(session: AppSession, checked: Boolean, enabled: Boolean, onSwitch: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        AimAvatar(session.nickname.ifBlank { session.userID }, session.faceURL, size = 40.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(session.nickname.ifBlank { session.userID }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(session.userID, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, enabled = enabled && !checked, onCheckedChange = { if (it) onSwitch() })
    }
}