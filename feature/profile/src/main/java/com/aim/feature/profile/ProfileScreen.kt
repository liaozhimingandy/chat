package com.aim.feature.profile

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExitToApp
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.aim.core.design.components.AimAvatar
import com.aim.core.design.components.AimBannerTone
import com.aim.core.design.components.AimConfirmDialog
import com.aim.core.design.components.AimInfoBanner
import com.aim.core.design.components.AimPrimaryButton
import com.aim.core.design.components.AimSecondaryButton
import com.aim.core.design.components.AimSectionCard
import com.aim.core.design.components.AimSettingsRow
import com.aim.core.design.components.AimTextField
import com.aim.core.design.theme.AimShapes
import com.aim.core.model.CapabilityNotes
import com.aim.core.sdk.SessionState

private data class CapabilityRow(val name: String, val status: String, val note: String)

private val capabilityRows = listOf(
    CapabilityRow("Token/Broker 登录、登出、保存账号", "PASS", "Token Broker(/api/login /api/register) 与手动 Token；AIM Server 无账号密码登录接口"),
    CapabilityRow("会话列表、未读数、最新消息预览", "PASS", "SDK im.conversations + HTTP 资料补全 + SDK 本地历史；事件触发刷新"),
    CapabilityRow("单聊文本发送与历史消息", "PASS", "im.sendText(recvID,text) / im.history"),
    CapabilityRow("群聊发送", "BLOCKED", "im.sendText 无 groupID，SendMessage 需回调未透传"),
    CapabilityRow("图片/视频/语音/文件/位置发送", "BLOCKED", "SendMessage/SendMessageNotOss 回调不可用；对象存储上传与历史渲染可用"),
    CapabilityRow("引用/转发/合并转发", "BLOCKED", "带回调 SendMessage 缺失；收到内容可渲染"),
    CapabilityRow("Reaction / 消息编辑", "BLOCKED", "SDK/Server 协议未提供 API"),
    CapabilityRow("输入状态 / 标记未读", "BLOCKED", "ChangeInputStates / SetConversation 为 callback 式 legacy API"),
    CapabilityRow("单条已读回执", "BLOCKED", "协议未提供单条已读事件，仅展示服务端已接收状态"),
    CapabilityRow("删除会话", "BLOCKED", "需 callback 式 DeleteConversationAndDeleteAllMsg/HideConversation"),
    CapabilityRow("好友/申请/黑名单/备注/特别关注/分组标签", "PASS", "AIM Server /friend/* HTTP API"),
    CapabilityRow("群组/成员/角色/邀请/踢出/退群/解散/转让群主", "PASS", "AIM Server /group/* HTTP API"),
    CapabilityRow("群主转让完整界面", "PASS", "群资料页成员操作 + 二次确认，服务端 /group/transfer_group 校验"),
    CapabilityRow("单聊/群语音视频通话信令与媒体控制", "PASS（画面渲染受限）", "AAR rtc/rtc.group/rtc.media；麦克风/摄像头/扬声器/切镜头"),
    CapabilityRow("LiveKit 视频画面渲染", "PASS（编译）", "复用 AIMMediaEngine 同一 LiveKit Room，使用官方 SurfaceViewRenderer 渲染本地/远端视频轨道；未真机联调"),
    CapabilityRow("本地通知 / 来电通知", "PASS（非 FCM）", "前台 SDK 事件触发本地通知；" + CapabilityNotes.FCM),
    CapabilityRow("本地消息全文搜索", "BLOCKED", CapabilityNotes.SEARCH_LOCAL),
    CapabilityRow("本地加密会话存储", "PASS", "EncryptedSharedPreferences + DataStore"),
)

@Composable
fun ProfileScreen(
    appVersion: String,
    onLogoutDone: () -> Unit,
    viewModel: ProfileViewModel = hiltViewModel(),
) {
    val s by viewModel.state.collectAsState()
    var showEditProfile by remember { mutableStateOf(false) }
    var showServer by remember { mutableStateOf(false) }
    var showToken by remember { mutableStateOf(false) }
    var showLogoutConfirm by remember { mutableStateOf(false) }
    var editNickname by remember { mutableStateOf("") }
    var editFace by remember { mutableStateOf("") }
    var api by remember { mutableStateOf("") }
    var ws by remember { mutableStateOf("") }
    var broker by remember { mutableStateOf("") }
    var tokenInput by remember { mutableStateOf("") }

    val user = (s.session as? SessionState.SignedIn)?.user

    Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("我的", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = viewModel::refreshSdkVersion) { Icon(Icons.Rounded.Refresh, null, modifier = Modifier.padding(end = 4.dp)); Text("刷新版本") }
        }
        if (s.notice != null) AimInfoBanner(s.notice ?: "", tone = AimBannerTone.SUCCESS, actionLabel = "关闭", onAction = viewModel::clearMessage)
        if (s.error != null) AimInfoBanner(s.error ?: "", tone = AimBannerTone.ERROR, actionLabel = "关闭", onAction = viewModel::clearMessage)

        AimSectionCard {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                AimAvatar(user?.displayName ?: "未登录", user?.faceURL, size = 68.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(user?.displayName ?: "未登录", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (user != null) "用户 ID：${user.userID}" else "请先登录", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("SDK 连接：${s.connection} · Token 过期时间戳 ${((s.session as? SessionState.SignedIn)?.session?.expiresAt ?: 0).let { if (it > 0) it.toString() else "未知" }}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            if (user != null) {
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AimSecondaryButton("编辑资料", {
                        editNickname = user.nickname; editFace = user.faceURL; showEditProfile = true
                    }, modifier = Modifier.weight(1f), icon = Icons.Rounded.Edit)
                    AimSecondaryButton("更新 Token", { tokenInput = ""; showToken = true }, modifier = Modifier.weight(1f), icon = Icons.Rounded.Key)
                }
            }
        }

        AimSectionCard(title = "外观") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.DarkMode, null, tint = MaterialTheme.colorScheme.primary)
                FilterChip(selected = s.themeMode == "system", onClick = { viewModel.setTheme("system") }, label = { Text("跟随系统") })
                FilterChip(selected = s.themeMode == "light", onClick = { viewModel.setTheme("light") }, label = { Text("浅色") })
                FilterChip(selected = s.themeMode == "dark", onClick = { viewModel.setTheme("dark") }, label = { Text("深色") })
            }
        }

        AimSectionCard(title = "通知") {
            AimSettingsRow(Icons.Rounded.Notifications, "本地消息通知", "仅前台 SDK 事件触发本地通知，未接入 FCM", trailing = { Switch(checked = s.notificationsEnabled, onCheckedChange = viewModel::setNotifications) })
            AimSettingsRow(Icons.Rounded.NotificationsOff, "免打扰", "开启后不弹出消息通知音/提醒", trailing = { Switch(checked = s.dndEnabled, onCheckedChange = viewModel::setDnd) })
        }

        AimSectionCard(title = "服务地址") {
            AimSettingsRow(Icons.Rounded.Language, "AIM API", s.serverConfig.apiUrl, onClick = {
                api = s.serverConfig.apiUrl; ws = s.serverConfig.wsUrl; broker = s.serverConfig.brokerUrl; showServer = true
            })
            AimSettingsRow(Icons.Rounded.Language, "AIM WebSocket", s.serverConfig.wsUrl)
            AimSettingsRow(Icons.Rounded.Language, "Token Broker", s.serverConfig.brokerUrl)
        }

        AimSectionCard(title = "多账号（本地加密保存）") {
            if (s.accounts.isEmpty()) {
                Text("暂无已保存账号", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                s.accounts.forEach { acc ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.AccountCircle, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(acc.nickname.ifBlank { acc.userID } + if (acc.userID == user?.userID) "（当前）" else "", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                            Text(acc.userID, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (acc.userID != user?.userID) {
                            TextButton(enabled = !s.busy, onClick = { viewModel.switchAccount(acc.userID) }) { Text("切换") }
                        }
                    }
                }
            }
        }

        AimSectionCard(title = "关于与能力矩阵") {
            AimSettingsRow(Icons.Rounded.Info, "应用版本", appVersion)
            AimSettingsRow(Icons.Rounded.Info, "AIM Android SDK 版本", "GetSdkVersion → ${s.sdkVersion}")
            AimSettingsRow(Icons.Rounded.Info, "AAR 构建", "b9d55e5 · 三 ABI(arm64-v8a/armeabi-v7a/x86_64) · LiveKit 2.4.0")
            Spacer(Modifier.height(4.dp))
            capabilityRows.forEach { row ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.Top) {
                    Icon(
                        when { row.status.startsWith("PASS") -> Icons.Rounded.Person; row.status == "BLOCKED" -> Icons.Rounded.NotificationsOff; else -> Icons.Rounded.Call },
                        null, modifier = Modifier.padding(top = 2.dp).width(18.dp),
                        tint = if (row.status == "BLOCKED") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.width(6.dp))
                    Column(Modifier.weight(1f)) {
                        Text("${row.name} — ${row.status}", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        Text(row.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        AimPrimaryButton("退出登录", { showLogoutConfirm = true }, modifier = Modifier.fillMaxWidth(), icon = Icons.Rounded.ExitToApp)
        Spacer(Modifier.height(28.dp))
    }

    if (showEditProfile && user != null) {
        AlertDialog(
            onDismissRequest = { showEditProfile = false }, title = { Text("编辑个人资料") },
            text = {
                Column {
                    AimTextField(editNickname, { editNickname = it }, label = "昵称")
                    Spacer(Modifier.height(8.dp))
                    AimTextField(editFace, { editFace = it }, label = "头像 URL")
                }
            },
            confirmButton = { TextButton(enabled = editNickname.isNotBlank() && !s.busy, onClick = { viewModel.updateProfile(editNickname, editFace); showEditProfile = false }) { Text("保存") } },
            dismissButton = { TextButton(onClick = { showEditProfile = false }) { Text("取消") } }, shape = AimShapes.lg,
        )
    }
    if (showServer) {
        AlertDialog(
            onDismissRequest = { showServer = false }, title = { Text("服务地址") },
            text = {
                Column {
                    AimTextField(api, { api = it }, label = "HTTP API", placeholder = "https://api-im.alsoapp.com")
                    Spacer(Modifier.height(6.dp))
                    AimTextField(ws, { ws = it }, label = "WebSocket Gateway", placeholder = "wss://api-ws.alsoapp.com")
                    Spacer(Modifier.height(6.dp))
                    AimTextField(broker, { broker = it }, label = "Token Broker", placeholder = "https://api-im.alsoapp.com")
                    Spacer(Modifier.height(6.dp))
                    Text("正式环境使用 https://api-im.alsoapp.com 与 wss://api-ws.alsoapp.com；修改后需重启应用或重新登录生效。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = { TextButton(onClick = { viewModel.updateServerConfig(api, ws, broker); showServer = false }) { Text("保存") } },
            dismissButton = { TextButton(onClick = { showServer = false }) { Text("取消") } }, shape = AimShapes.lg,
        )
    }
    if (showToken) {
        AlertDialog(
            onDismissRequest = { showToken = false }, title = { Text("更新 Token") },
            text = {
                Column {
                    AimTextField(tokenInput, { tokenInput = it }, label = "新的用户 Token")
                    Spacer(Modifier.height(6.dp))
                    AimInfoBanner(CapabilityNotes.TOKEN_REFRESH, tone = AimBannerTone.INFO)
                }
            },
            confirmButton = { TextButton(enabled = tokenInput.isNotBlank() && !s.busy, onClick = { viewModel.updateToken(tokenInput); showToken = false }) { Text("更新并校验") } },
            dismissButton = { TextButton(onClick = { showToken = false }) { Text("取消") } }, shape = AimShapes.lg,
        )
    }
    if (showLogoutConfirm) {
        AimConfirmDialog("退出登录", "退出后将清除本机保存的当前账号 Token 并断开 SDK 连接。", "退出", danger = true, onConfirm = {
            showLogoutConfirm = false
            viewModel.logout()
            onLogoutDone()
        }, onDismiss = { showLogoutConfirm = false })
    }
}