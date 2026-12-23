package com.aim.feature.profile

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.aim.core.design.components.AimBannerTone
import com.aim.core.design.components.AimInfoBanner
import com.aim.core.design.components.AimPrimaryButton
import com.aim.core.design.components.AimSectionCard
import com.aim.core.design.components.AimTextField
import com.aim.core.design.components.AimTopBar

@Composable
fun ServerConfigScreen(
    onBack: () -> Unit,
    viewModel: ProfileViewModel = hiltViewModel(),
) {
    val s by viewModel.state.collectAsState()
    var api by remember { mutableStateOf("") }
    var ws by remember { mutableStateOf("") }
    var broker by remember { mutableStateOf("") }
    var initialized by remember { mutableStateOf(false) }

    LaunchedEffect(s.serverConfig) {
        if (!initialized) {
            api = s.serverConfig.apiUrl
            ws = s.serverConfig.wsUrl
            broker = s.serverConfig.brokerUrl
            initialized = true
        }
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        AimTopBar(title = "服务地址", onBack = onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            if (s.notice != null) {
                AimInfoBanner(s.notice ?: "", tone = AimBannerTone.SUCCESS, actionLabel = "关闭", onAction = viewModel::clearMessage, modifier = Modifier.padding(bottom = 8.dp))
            }
            if (s.error != null) {
                AimInfoBanner(s.error ?: "", tone = AimBannerTone.ERROR, actionLabel = "关闭", onAction = viewModel::clearMessage, modifier = Modifier.padding(bottom = 8.dp))
            }
            AimSectionCard(title = "连接状态", modifier = Modifier.padding(bottom = 12.dp)) {
                Text("当前状态：${s.connection.label}", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(4.dp))
                Text("保存后退出登录并重新登录生效。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            AimSectionCard(title = "服务端地址") {
                AimTextField(api, { api = it }, label = "HTTP API", placeholder = "https://api.aim.alsoapp.com")
                Spacer(Modifier.height(10.dp))
                AimTextField(ws, { ws = it }, label = "WebSocket Gateway", placeholder = "wss://ws.aim.alsoapp.com")
                Spacer(Modifier.height(10.dp))
                AimTextField(broker, { broker = it }, label = "Token Broker", placeholder = "https://api.aim.alsoapp.com")
                Spacer(Modifier.height(14.dp))
                AimPrimaryButton(
                    text = "保存服务地址",
                    onClick = { viewModel.updateServerConfig(api, ws, broker) },
                    enabled = !s.busy,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}