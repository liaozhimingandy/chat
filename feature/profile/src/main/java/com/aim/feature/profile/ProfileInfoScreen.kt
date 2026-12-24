package com.aim.feature.profile

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import coil.compose.AsyncImage
import com.aim.core.design.components.AimAvatar
import com.aim.core.design.components.AimBannerTone
import com.aim.core.design.components.AimInfoBanner
import com.aim.core.design.components.AimPrimaryButton
import com.aim.core.design.components.AimSecondaryButton
import com.aim.core.design.components.AimSectionCard
import com.aim.core.design.components.AimTextField
import com.aim.core.design.components.AimTopBar
import com.aim.core.design.theme.AimShapes
import com.aim.core.sdk.SessionState

@Composable
fun ProfileInfoScreen(
    onBack: () -> Unit,
    onOpenMyQr: () -> Unit = {},
    viewModel: ProfileViewModel = hiltViewModel(),
) {
    val s by viewModel.state.collectAsState()
    val userNameUi by viewModel.userNameUi.collectAsState()
    val user = (s.session as? SessionState.SignedIn)?.user
    val clipboard = LocalClipboardManager.current
    var nickname by remember(user?.userID) { mutableStateOf(user?.nickname.orEmpty()) }
    var faceURL by remember(user?.userID) { mutableStateOf(user?.faceURL.orEmpty()) }
    var userNameDraft by remember { mutableStateOf("") }
    LaunchedEffect(userNameUi.userName) { userNameDraft = userNameUi.userName }
    // 选中的本地图片先进入预览，确认后才上传替换
    var pendingAvatar by remember { mutableStateOf<Uri?>(null) }
    LaunchedEffect(user?.nickname) {
        if (!user?.nickname.isNullOrBlank()) nickname = user?.nickname.orEmpty()
    }
    LaunchedEffect(user?.faceURL) {
        if (!user?.faceURL.isNullOrBlank()) faceURL = user?.faceURL.orEmpty()
    }
    val avatarPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) pendingAvatar = uri
    }
    val pickAvatar = {
        avatarPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        AimTopBar(title = "个人资料", onBack = onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            if (s.notice != null) {
                AimInfoBanner(s.notice ?: "", tone = AimBannerTone.SUCCESS, actionLabel = "关闭", onAction = viewModel::clearMessage, modifier = Modifier.padding(bottom = 8.dp))
            }
            if (s.error != null) {
                AimInfoBanner(s.error ?: "", tone = AimBannerTone.ERROR, actionLabel = "关闭", onAction = viewModel::clearMessage, modifier = Modifier.padding(bottom = 8.dp))
            }
            AimSectionCard {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
                    AimAvatar(
                        name = nickname.ifBlank { user?.displayName ?: "用户" },
                        url = faceURL.ifBlank { null },
                        size = 64.dp,
                        modifier = Modifier.clip(CircleShape).clickable(enabled = !s.busy) { pickAvatar() },
                    )
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(nickname.ifBlank { "未设置昵称" }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            if (user?.userName.isNullOrBlank()) "未设置用户名" else "@${user?.userName}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(2.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "用户 ID：${user?.userID.orEmpty()}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                enabled = !user?.userID.isNullOrBlank(),
                                onClick = {
                                    user?.userID?.takeIf { it.isNotBlank() }?.let {
                                        clipboard.setText(AnnotatedString(it))
                                        viewModel.showNotice("已复制用户 ID")
                                    }
                                },
                            ) { Icon(Icons.Rounded.ContentCopy, contentDescription = "复制用户 ID") }
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                Text("昵称", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(6.dp))
                AimTextField(nickname, { nickname = it }, label = "昵称", placeholder = "输入显示名称")
                Spacer(Modifier.height(6.dp))
                Text(
                    "未上传头像时，默认显示昵称前两个字。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(16.dp))
            // 用户名（user_name）：公开身份标识，可空、全局唯一、大小写不敏感。
            // 与昵称完全分开：昵称可重复，用户名不能；改用户名不影响用户 ID、好友、群组与历史消息。
            AimSectionCard(title = "用户名") {
                Text(
                    if (userNameUi.set) "当前用户名：@${userNameUi.userName}" else "当前未设置用户名",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "用户名用于好友精确搜索与名片展示，3–32 位，字母开头，只能包含英文字母、数字与下划线；不区分大小写，全局唯一。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                AimTextField(
                    value = userNameDraft,
                    onValueChange = {
                        userNameDraft = it
                        viewModel.onUserNameDraftChange(it)
                    },
                    label = "用户名",
                    placeholder = "例如 zhangsan",
                )
                if (userNameUi.hint != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        userNameUi.hint ?: "",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (userNameUi.hintOk) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth()) {
                    AimPrimaryButton(
                        text = if (userNameUi.busy) "保存中…" else if (userNameUi.set) "修改用户名" else "设置用户名",
                        onClick = { viewModel.saveUserName(userNameDraft) },
                        enabled = !userNameUi.busy && userNameDraft.isNotBlank(),
                        loading = userNameUi.busy,
                        modifier = Modifier.weight(1f),
                    )
                    if (userNameUi.set) {
                        Spacer(Modifier.width(10.dp))
                        AimSecondaryButton(
                            text = "清除",
                            onClick = { viewModel.saveUserName("") },
                            enabled = !userNameUi.busy,
                            modifier = Modifier.weight(0.45f),
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            AimPrimaryButton(
                text = if (s.busy) "处理中…" else "更换头像",
                onClick = pickAvatar,
                enabled = !s.busy,
                loading = false,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            AimPrimaryButton(
                text = if (s.busy) "保存中…" else "保存资料",
                onClick = { viewModel.updateProfile(nickname.trim(), faceURL.trim()) },
                enabled = nickname.isNotBlank() && !s.busy,
                loading = s.busy,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            // 把账户中心（Logto）里的昵称、头像同步到 AIM，覆盖当前已填内容
            AimSecondaryButton(
                text = if (s.busy) "同步中…" else "从账户中心同步资料",
                onClick = { viewModel.syncFromAccountCenter() },
                enabled = !s.busy,
                icon = Icons.Rounded.Sync,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            AimSecondaryButton(
                text = "我的二维码",
                onClick = onOpenMyQr,
                enabled = !user?.userID.isNullOrBlank(),
                icon = Icons.Rounded.QrCode2,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(24.dp))
        }
    }

    pendingAvatar?.let { uri ->
        AlertDialog(
            onDismissRequest = { pendingAvatar = null },
            title = { Text("头像预览") },
            text = {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    AsyncImage(
                        model = uri,
                        contentDescription = "新头像预览",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(148.dp).clip(CircleShape),
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "确认后才会替换当前头像",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val picked = uri
                    pendingAvatar = null
                    viewModel.uploadAvatar(picked)
                }) { Text("使用") }
            },
            dismissButton = { TextButton(onClick = { pendingAvatar = null }) { Text("取消") } },
            shape = AimShapes.lg,
        )
    }
}
