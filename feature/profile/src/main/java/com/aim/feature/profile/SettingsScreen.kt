package com.aim.feature.profile

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VolunteerActivism
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.aim.core.design.components.AimBannerTone
import com.aim.core.design.components.AimInfoBanner
import com.aim.core.design.components.AimSettingItem
import com.aim.core.design.components.AimSettingsGroup
import com.aim.core.design.theme.AimShapes
import com.aim.core.design.components.AimTopBar

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenAccount: () -> Unit,
    onOpenNotifications: () -> Unit,
    onOpenChat: () -> Unit,
    onOpenPrivacy: () -> Unit,
    onOpenGeneral: () -> Unit,
    onOpenStorage: () -> Unit,
    onOpenHelp: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenServerConfig: () -> Unit = {},
    showServerConfig: Boolean = false,
    viewModel: ProfileViewModel = hiltViewModel(),
) {
    val s by viewModel.state.collectAsState()
    var showAccounts by remember { mutableStateOf(false) }
    val currentUserID = (s.session as? com.aim.core.sdk.SessionState.SignedIn)?.user?.userID
    Column(Modifier.fillMaxSize()) {
        AimTopBar(title = "设置", onBack = onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            if (s.notice != null) {
                AimInfoBanner(s.notice ?: "", tone = AimBannerTone.SUCCESS, actionLabel = "关闭", onAction = viewModel::clearMessage, modifier = Modifier.padding(bottom = 8.dp))
            }
            if (s.error != null) {
                AimInfoBanner(s.error ?: "", tone = AimBannerTone.ERROR, actionLabel = "关闭", onAction = viewModel::clearMessage, modifier = Modifier.padding(bottom = 8.dp))
            }
            AimSettingsGroup(
                title = "账号",
                items = listOf(
                    AimSettingItem(Icons.Rounded.Security, "账号与安全", onClick = onOpenAccount),
                    AimSettingItem(
                        icon = Icons.Rounded.Sync,
                        title = "从账户中心同步资料",
                        value = if (s.busy) "同步中…" else null,
                        onClick = { if (!s.busy) viewModel.syncFromAccountCenter() },
                    ),
                ),
                modifier = Modifier.padding(bottom = 18.dp),
            )
            AimSettingsGroup(
                title = "消息与隐私",
                items = listOf(
                    AimSettingItem(Icons.Rounded.Notifications, "通知", onClick = onOpenNotifications),
                    AimSettingItem(Icons.Rounded.ChatBubble, "聊天", onClick = onOpenChat),
                    AimSettingItem(Icons.Rounded.Lock, "隐私", onClick = onOpenPrivacy),
                ),
                modifier = Modifier.padding(bottom = 18.dp),
            )
            AimSettingsGroup(
                title = "通用",
                items = listOf(
                    AimSettingItem(Icons.Rounded.Tune, "通用", onClick = onOpenGeneral),
                    AimSettingItem(Icons.Rounded.Storage, "存储空间", onClick = onOpenStorage),
                ),
                modifier = Modifier.padding(bottom = 18.dp),
            )
            AimSettingsGroup(
                title = "支持",
                items = listOf(
                    AimSettingItem(Icons.Rounded.VolunteerActivism, "帮助与反馈", onClick = onOpenHelp),
                    AimSettingItem(Icons.Rounded.Info, "关于 AIM", onClick = onOpenAbout),
                ),
                modifier = Modifier.padding(bottom = 18.dp),
            )
            if (showServerConfig) {
                AimSettingsGroup(
                    title = "开发测试",
                    items = listOf(
                        AimSettingItem(Icons.Rounded.Language, "服务地址", onClick = onOpenServerConfig),
                    ),
                )
            }
            if (s.accounts.size > 1) {
                AimSettingsGroup(
                    items = listOf(
                        AimSettingItem(
                            icon = Icons.Rounded.SwapHoriz,
                            title = "切换帐号",
                            value = "${s.accounts.size} 个帐号",
                            onClick = { showAccounts = true },
                        ),
                    ),
                    modifier = Modifier.padding(bottom = 18.dp),
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (showAccounts) {
        AlertDialog(
            onDismissRequest = { showAccounts = false },
            title = { Text("切换帐号") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    s.accounts.forEach { account ->
                        val isCurrent = account.userID == currentUserID
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable(enabled = !isCurrent) {
                                    showAccounts = false
                                    viewModel.switchAccount(account.userID)
                                    onBack()
                                }
                                .padding(vertical = 10.dp, horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                account.nickname.ifBlank { "帐号" },
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.weight(1f),
                            )
                            if (isCurrent) {
                                Text(
                                    "当前",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showAccounts = false }) { Text("取消") } },
            shape = AimShapes.lg,
        )
    }
}
