package com.aim.feature.profile

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Collections
import androidx.compose.material.icons.rounded.EmojiEmotions
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.aim.core.design.components.AimAvatar
import com.aim.core.design.components.AimSectionCard
import com.aim.core.design.components.AimSettingItem
import com.aim.core.design.components.AimSettingsGroup
import com.aim.core.design.components.AimSettingsRow
import com.aim.core.sdk.SessionState

@Composable
fun ProfileScreen(
    onOpenSettings: () -> Unit,
    onOpenProfileInfo: () -> Unit,
    onOpenMyQr: () -> Unit,
    onOpenCallHistory: () -> Unit,
    onOpenScan: () -> Unit,
    onOpenStickerMarket: () -> Unit = {},
    onOpenStickerManage: () -> Unit = {},
    viewModel: ProfileViewModel = hiltViewModel(),
) {
    val s by viewModel.state.collectAsState()
    val user = (s.session as? SessionState.SignedIn)?.user

    Column(
        Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("我的", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        }

        AimSectionCard(modifier = Modifier.padding(bottom = 18.dp)) {
            Row(
                Modifier.fillMaxWidth().clickable(enabled = user != null, onClick = onOpenProfileInfo).padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AimAvatar(user?.displayName ?: "未登录", user?.faceURL, size = 68.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(user?.displayName ?: "未登录", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(2.dp))
                    Text(if (user != null) "用户 ID：${user.userID}" else "请先登录", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(Icons.Rounded.ChevronRight, contentDescription = "个人资料", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp)
                    .height(1.dp)
                    .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
            )
            AimSettingsRow(
                icon = Icons.Rounded.QrCode2,
                title = "我的二维码",
                subtitle = "扫描二维码添加我为好友",
                onClick = onOpenMyQr,
            )
        }

        AimSettingsGroup(
            items = listOf(
                AimSettingItem(Icons.Rounded.EmojiEmotions, "表情市场", onClick = onOpenStickerMarket),
                AimSettingItem(Icons.Rounded.Collections, "表情管理", onClick = onOpenStickerManage),
            ),
        )
        Spacer(Modifier.height(12.dp))

        AimSettingsGroup(
            items = listOf(
                AimSettingItem(Icons.Rounded.Call, "通话记录", onClick = onOpenCallHistory),
                AimSettingItem(Icons.Rounded.Settings, "设置", onClick = onOpenSettings),
            ),
        )
        Spacer(Modifier.height(24.dp))
    }
}
