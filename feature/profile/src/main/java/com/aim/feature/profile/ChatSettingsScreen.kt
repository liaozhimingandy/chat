package com.aim.feature.profile

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.aim.core.design.components.AimBannerTone
import com.aim.core.design.components.AimConfirmDialog
import com.aim.core.design.components.AimInfoBanner
import com.aim.core.design.components.AimSettingItem
import com.aim.core.design.components.AimSettingsGroup
import com.aim.core.design.components.AimTopBar

@Composable
fun ChatSettingsScreen(
    onBack: () -> Unit,
    viewModel: ChatSettingsViewModel = hiltViewModel(),
) {
    val s by viewModel.state.collectAsState()
    var showClearConfirm by remember { mutableStateOf(false) }
    var showBgPicker by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        AimTopBar(title = "聊天", onBack = onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            if (s.notice != null) {
                AimInfoBanner(s.notice ?: "", tone = AimBannerTone.SUCCESS, actionLabel = "关闭", onAction = viewModel::clearMessage, modifier = Modifier.padding(bottom = 18.dp))
            }
            if (s.error != null) {
                AimInfoBanner(s.error ?: "", tone = AimBannerTone.ERROR, actionLabel = "关闭", onAction = viewModel::clearMessage, modifier = Modifier.padding(bottom = 18.dp))
            }
            AimSettingsGroup(
                items = listOf(
                    AimSettingItem(
                        icon = Icons.Rounded.Wallpaper,
                        title = "聊天背景",
                        value = com.aim.core.design.components.AIM_CHAT_BACKGROUND_PRESETS.getOrElse(s.defaultBackground) { "默认" },
                        onClick = { showBgPicker = true },
                    ),
                    AimSettingItem(
                        icon = Icons.Rounded.Hearing,
                        title = "听筒模式",
                        value = if (s.earpieceMode) "开" else "关",
                        onClick = { viewModel.setEarpieceMode(!s.earpieceMode) },
                    ),
                ),
                footer = "聊天背景仅在本机生效；单会话可单独设置，未设置时使用这里的默认背景。听筒模式下语音消息贴近耳朵播放，关闭后外放。",
                modifier = Modifier.padding(bottom = 18.dp),
            )
            AimSettingsGroup(
                items = listOf(
                    AimSettingItem(
                        icon = Icons.Rounded.DeleteSweep,
                        title = "清空本机聊天记录",
                        value = if (s.busy) "正在清理…" else "${s.conversationCount} 个会话",
                        onClick = if (!s.busy) ({ showClearConfirm = true }) else null,
                    ),
                ),
                footer = "仅清理本机记录，不删除服务端历史消息。",
            )
            Spacer(Modifier.height(24.dp))
        }
    }

    if (showBgPicker) {
        com.aim.core.design.components.AimChatBackgroundDialog(
            current = s.defaultBackground,
            title = "默认聊天背景",
            description = "对所有未单独设置背景的会话生效，仅在本机保存。",
            onDismiss = { showBgPicker = false },
            onPick = { index ->
                showBgPicker = false
                viewModel.setDefaultBackground(index)
            },
        )
    }

    if (showClearConfirm) {
        AimConfirmDialog(
            title = "清空所有本机聊天记录",
            message = "将清空当前账号保存在本机的所有会话聊天记录（共 ${s.conversationCount} 个会话）。服务端历史消息和其他设备不受影响，本机记录清空后不可恢复。确定继续吗？",
            confirmText = "清空本机记录",
            danger = true,
            onConfirm = {
                showClearConfirm = false
                viewModel.clearAllLocalHistory()
            },
            onDismiss = { showClearConfirm = false },
        )
    }
}
