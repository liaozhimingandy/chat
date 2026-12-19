package com.aim.feature.profile

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VolunteerActivism
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.aim.core.design.components.AimSettingItem
import com.aim.core.design.components.AimSettingsGroup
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
) {
    Column(Modifier.fillMaxSize()) {
        AimTopBar(title = "设置", onBack = onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            AimSettingsGroup(
                title = "账号",
                items = listOf(
                    AimSettingItem(Icons.Rounded.Security, "账号与安全", onClick = onOpenAccount),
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
            Spacer(Modifier.height(24.dp))
        }
    }
}
