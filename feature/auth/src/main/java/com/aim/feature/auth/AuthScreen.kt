package com.aim.feature.auth

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.aim.core.design.components.AimAvatar
import com.aim.core.design.components.AimInfoBanner
import com.aim.core.design.components.AimLoading
import com.aim.core.design.components.AimPrimaryButton
import com.aim.core.design.components.AimTextField
import com.aim.core.design.theme.AimColor
import com.aim.core.design.theme.AimShapes
import com.aim.core.design.theme.AimSpacing
import com.aim.core.model.AppSession
import com.aim.core.sdk.SessionState

@Composable
fun AuthScreen(
    allowEndpointEdit: Boolean = false,
    viewModel: AuthViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    val form = state.form
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f), MaterialTheme.colorScheme.background, MaterialTheme.colorScheme.background))),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Surface(shape = AimShapes.md, color = MaterialTheme.colorScheme.primary, modifier = Modifier.size(54.dp)) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.ChatBubble, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(28.dp))
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                    Text("AIM", style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.onBackground)
                    Text("原生即时通讯客户端", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                // 仅测试（debug）包提供端内服务地址配置；生产包不出现任何环境配置入口。
                if (allowEndpointEdit) {
                    IconButton(onClick = viewModel::toggleServerConfig) {
                        Icon(Icons.Rounded.Tune, contentDescription = "服务地址设置")
                    }
                }
            }
            Spacer(Modifier.height(22.dp))

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = AimShapes.xl,
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 1.dp,
                shadowElevation = 2.dp,
            ) {
                Column(Modifier.padding(18.dp)) {
                    Text("登录 AIM", style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(4.dp))
                    Text("使用 AIM ID 或访问令牌登录，开始即时沟通", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(14.dp))

                    if (state.session is SessionState.Loading) {
                        AimLoading("正在校验登录态…", modifier = Modifier.height(180.dp))
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = form.mode == AuthMode.TOKEN,
                                onClick = { viewModel.setMode(AuthMode.TOKEN) },
                                label = { Text("令牌登录") },
                                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = MaterialTheme.colorScheme.primaryContainer, selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer),
                            )
                            FilterChip(
                                selected = form.mode == AuthMode.BROKER,
                                onClick = { viewModel.setMode(AuthMode.BROKER) },
                                label = { Text("账号登录") },
                                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = MaterialTheme.colorScheme.primaryContainer, selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer),
                            )
                        }
                        Spacer(Modifier.height(10.dp))

                        if (form.mode == AuthMode.TOKEN) {
                            AimTextField(value = form.userID, onValueChange = viewModel::setUserID, label = "AIM ID（可选）", leadingIcon = Icons.Rounded.Person)
                            Spacer(Modifier.height(10.dp))
                            AimTextField(
                                value = form.token, onValueChange = viewModel::setToken,
                                label = "访问令牌", placeholder = "粘贴访问令牌",
                                leadingIcon = Icons.Rounded.Settings, singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                            )
                        } else {
                            AimTextField(value = form.userID, onValueChange = viewModel::setUserID, label = "账号（AIM ID）", leadingIcon = Icons.Rounded.Person)
                            Spacer(Modifier.height(10.dp))
                            AimTextField(value = form.nickname, onValueChange = viewModel::setNickname, label = "昵称（新注册或更新展示）")
                            Spacer(Modifier.height(10.dp))
                            AimInfoBanner("输入 AIM ID 和昵称即可登录；首次使用会自动创建账号。", tone = com.aim.core.design.components.AimBannerTone.INFO)
                        }

                        val sessionError = (state.session as? SessionState.SignedOut)?.error
                        if (form.message != null || sessionError != null) {
                            Spacer(Modifier.height(10.dp))
                            AimInfoBanner(form.message ?: sessionError ?: "", tone = com.aim.core.design.components.AimBannerTone.ERROR, actionLabel = "关闭", onAction = viewModel::clearMessage)
                        }
                        if (form.info != null) {
                            Spacer(Modifier.height(10.dp))
                            AimInfoBanner(form.info ?: "", tone = com.aim.core.design.components.AimBannerTone.SUCCESS)
                        }

                        Spacer(Modifier.height(16.dp))
                        AimPrimaryButton(
                            text = if (form.busy) "登录中…" else "登录",
                            onClick = viewModel::login,
                            modifier = Modifier.fillMaxWidth(),
                            loading = form.busy,
                        )
                        if (form.mode == AuthMode.BROKER) {
                            Spacer(Modifier.height(4.dp))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                                TextButton(onClick = viewModel::register, enabled = !form.busy) { Text("没有账号？注册新账号") }
                            }
                        }
                    }
                }
            }

            if (allowEndpointEdit && form.showServerConfig) {
                Spacer(Modifier.height(14.dp))
                Surface(modifier = Modifier.fillMaxWidth(), shape = AimShapes.lg, color = MaterialTheme.colorScheme.surface) {
                    Column(Modifier.padding(16.dp)) {
                        Text("服务端地址", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(4.dp))
                        Text("正式环境默认使用安全加密连接；如需切换环境，可在下方修改服务地址。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(10.dp))
                        AimTextField(form.apiUrl, viewModel::setApiUrl, label = "HTTP API 地址")
                        Spacer(Modifier.height(8.dp))
                        AimTextField(form.wsUrl, viewModel::setWsUrl, label = "WebSocket 网关地址")
                        Spacer(Modifier.height(8.dp))
                        AimTextField(form.brokerUrl, viewModel::setBrokerUrl, label = "Token Broker 地址")
                        Spacer(Modifier.height(10.dp))
                        AimPrimaryButton("保存服务地址", viewModel::saveServerConfig, modifier = Modifier.fillMaxWidth())
                    }
                }
            }

            val saved = (state.session as? SessionState.SignedOut)?.saved.orEmpty()
            if (saved.isNotEmpty()) {
                Spacer(Modifier.height(18.dp))
                Text("已保存账号", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 4.dp))
                Spacer(Modifier.height(8.dp))
                saved.forEach { s -> SavedAccountCard(s, enabled = !form.busy, onSwitch = { viewModel.switchAccount(s.userID) }) }
            }
            Spacer(Modifier.height(28.dp))
            Text("AIM Android · 安全即时通讯", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.align(Alignment.CenterHorizontally))
        }
    }
}

@Composable
private fun SavedAccountCard(session: AppSession, enabled: Boolean, onSwitch: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        shape = AimShapes.lg,
        color = MaterialTheme.colorScheme.surface,
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            AimAvatar(session.nickname.ifBlank { session.userID }, session.faceURL, size = 42.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(session.nickname.ifBlank { session.userID }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(session.userID, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = onSwitch, enabled = enabled) { Text("切换登录") }
        }
    }
}