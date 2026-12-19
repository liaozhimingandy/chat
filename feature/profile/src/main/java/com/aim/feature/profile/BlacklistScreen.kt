package com.aim.feature.profile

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
import androidx.compose.material.icons.rounded.Block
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.aim.core.design.components.AimAvatar
import com.aim.core.design.components.AimBannerTone
import com.aim.core.design.components.AimEmptyState
import com.aim.core.design.components.AimInfoBanner
import com.aim.core.design.components.AimLoading
import com.aim.core.design.components.AimPrimaryButton
import com.aim.core.design.components.AimSectionCard
import com.aim.core.design.components.AimTextField
import com.aim.core.design.components.AimTopBar
import com.aim.core.design.theme.AimShapes

@Composable
fun BlacklistScreen(
    onBack: () -> Unit,
    viewModel: PrivacyViewModel = hiltViewModel(),
) {
    val s by viewModel.state.collectAsState()
    var showAddDialog by remember { mutableStateOf(false) }
    var inputUserID by remember { mutableStateOf("") }

    Column(Modifier.fillMaxSize()) {
        AimTopBar(title = "通讯录黑名单", onBack = onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            if (s.notice != null) {
                AimInfoBanner(s.notice ?: "", tone = AimBannerTone.SUCCESS, actionLabel = "关闭", onAction = viewModel::clearMessage, modifier = Modifier.padding(bottom = 8.dp))
            }
            if (s.error != null) {
                AimInfoBanner(s.error ?: "", tone = AimBannerTone.ERROR, actionLabel = "关闭", onAction = viewModel::clearMessage, modifier = Modifier.padding(bottom = 8.dp))
            }
            AimSectionCard(title = "黑名单", modifier = Modifier.padding(bottom = 12.dp)) {
                if (s.loading && s.blacklist.isEmpty()) {
                    AimLoading("正在加载黑名单…", modifier = Modifier.height(120.dp))
                } else if (s.blacklist.isEmpty()) {
                    AimEmptyState("黑名单为空", "加入黑名单的用户将无法向你发送消息", Icons.Rounded.Block)
                } else {
                    s.blacklist.forEach { user ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            AimAvatar(user.displayName, user.faceURL, size = 42.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(user.displayName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text("AIM ID：${user.userID}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            TextButton(enabled = !s.busy, onClick = { viewModel.removeBlack(user.userID) }) { Text("移出") }
                        }
                    }
                }
            }
            AimPrimaryButton(
                text = "添加黑名单",
                onClick = { inputUserID = ""; showAddDialog = true },
                enabled = !s.busy,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            Text("加入黑名单后，对方将无法向你发送消息。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
            Spacer(Modifier.height(24.dp))
        }
    }

    if (showAddDialog) {
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("添加黑名单") },
            text = {
                Column {
                    AimTextField(inputUserID, { inputUserID = it }, label = "AIM ID", placeholder = "输入要屏蔽的用户 AIM ID")
                    Spacer(Modifier.height(6.dp))
                    Text("加入后对方将无法向你发送消息。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = {
                TextButton(
                    enabled = inputUserID.isNotBlank() && !s.busy,
                    onClick = {
                        viewModel.addBlack(inputUserID)
                        showAddDialog = false
                    },
                ) { Text("添加") }
            },
            dismissButton = { TextButton(onClick = { showAddDialog = false }) { Text("取消") } },
            shape = AimShapes.lg,
        )
    }
}