package com.aim.feature.profile

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DoNotDisturb
import androidx.compose.material.icons.automirrored.rounded.Message
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.hilt.navigation.compose.hiltViewModel
import com.aim.core.design.components.AimBannerTone
import com.aim.core.design.components.AimInfoBanner
import com.aim.core.design.components.AimSettingItem
import com.aim.core.design.components.AimSettingsGroup
import com.aim.core.design.components.AimTopBar

@Composable
fun NotificationSettingsScreen(
    onBack: () -> Unit,
    viewModel: ProfileViewModel = hiltViewModel(),
) {
    val s by viewModel.state.collectAsState()
    val context = LocalContext.current
    val resumedTick = rememberResumedTick()
    var permissionTick by remember { mutableIntStateOf(0) }
    val permissionName = notificationPermission()
    val runtimeGranted = remember(resumedTick, permissionTick, permissionName) {
        permissionName == null || isPermissionGranted(context, permissionName)
    }
    val systemEnabled = remember(resumedTick, permissionTick) {
        NotificationManagerCompat.from(context).areNotificationsEnabled()
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        permissionTick++
    }

    Column(Modifier.fillMaxSize()) {
        AimTopBar(title = "通知", onBack = onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            if (!runtimeGranted || !systemEnabled) {
                AimInfoBanner(
                    text = when {
                        !runtimeGranted -> "系统通知权限未开启，无法收到新消息与来电提醒。"
                        else -> "系统已关闭 AIM 的通知，应用内开关无法覆盖。"
                    },
                    tone = AimBannerTone.WARNING,
                    actionLabel = if (!runtimeGranted && permissionName != null) "开启" else "系统设置",
                    onAction = {
                        if (!runtimeGranted && permissionName != null) permissionLauncher.launch(permissionName)
                        else openAppSystemSettings(context)
                    },
                    modifier = Modifier.padding(bottom = 18.dp),
                )
            }
            AimSettingsGroup(
                items = listOf(
                    AimSettingItem(
                        icon = Icons.Rounded.Notifications,
                        title = "新消息通知",
                        trailing = {
                            Switch(
                                checked = s.notificationsEnabled,
                                onCheckedChange = viewModel::setNotifications,
                            )
                        },
                    ),
                    AimSettingItem(
                        icon = Icons.Rounded.DoNotDisturb,
                        title = "免打扰",
                        trailing = {
                            Switch(
                                checked = s.dndEnabled,
                                enabled = s.notificationsEnabled,
                                onCheckedChange = viewModel::setDnd,
                            )
                        },
                    ),
                    AimSettingItem(
                        icon = Icons.AutoMirrored.Rounded.Message,
                        title = "消息提示音",
                        trailing = {
                            Switch(
                                checked = s.messageSoundEnabled,
                                enabled = s.notificationsEnabled && !s.dndEnabled,
                                onCheckedChange = viewModel::setMessageSound,
                            )
                        },
                    ),
                    AimSettingItem(
                        icon = Icons.Rounded.Vibration,
                        title = "振动",
                        trailing = {
                            Switch(checked = s.vibrationEnabled, enabled = s.notificationsEnabled && !s.dndEnabled, onCheckedChange = { viewModel.setVibration(it) })
                        },
                    ),
                    AimSettingItem(
                        icon = Icons.Rounded.VisibilityOff,
                        title = "显示消息预览",
                        trailing = {
                            Switch(
                                checked = s.notificationPreviewEnabled,
                                enabled = s.notificationsEnabled,
                                onCheckedChange = viewModel::setNotificationPreview,
                            )
                        },
                    ),
                ),
                footer = "新消息使用 message.wav，语音/视频来电使用 live.wav。",
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}
