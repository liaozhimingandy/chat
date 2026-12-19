package com.aim.feature.profile

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Storage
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
import com.aim.core.design.components.AimPrimaryButton
import com.aim.core.design.components.AimSettingItem
import com.aim.core.design.components.AimSettingsGroup
import com.aim.core.design.components.AimTopBar

@Composable
fun StorageSettingsScreen(
    onBack: () -> Unit,
    viewModel: StorageSettingsViewModel = hiltViewModel(),
) {
    val s by viewModel.state.collectAsState()
    var showClearConfirm by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        AimTopBar(title = "存储空间", onBack = onBack)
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
                title = "可清理缓存",
                items = listOf(
                    AimSettingItem(Icons.Rounded.Folder, "语音播放缓存", StorageSettingsViewModel.formatBytes(s.voiceBytes)),
                    AimSettingItem(Icons.Rounded.Storage, "其他临时缓存", StorageSettingsViewModel.formatBytes(s.otherBytes)),
                ),
                footer = "合计 ${StorageSettingsViewModel.formatBytes(s.totalBytes)}，清理不影响聊天记录。",
                modifier = Modifier.padding(bottom = 18.dp),
            )
            AimPrimaryButton(
                text = if (s.busy) "处理中…" else "清理缓存",
                onClick = { showClearConfirm = true },
                enabled = !s.busy,
                loading = s.busy,
                icon = Icons.Rounded.DeleteSweep,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(24.dp))
        }
    }

    if (showClearConfirm) {
        AimConfirmDialog(
            title = "清理缓存",
            message = "将删除本机可再生成的临时缓存（当前约 ${StorageSettingsViewModel.formatBytes(s.totalBytes)}），不会删除服务端聊天记录、云端文件或待发送/重试消息文件。确定继续吗？",
            confirmText = "清理",
            danger = true,
            onConfirm = {
                showClearConfirm = false
                viewModel.clearCache()
            },
            onDismiss = { showClearConfirm = false },
        )
    }
}
