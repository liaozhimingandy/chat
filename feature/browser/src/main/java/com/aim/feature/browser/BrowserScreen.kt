package com.aim.feature.browser

import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

/**
 * 内置浏览器界面（AIM 原生 UI，不引入独立设计体系）。
 *
 * 顶栏：返回 / 关闭 / 标题 + 域名 + 安全状态 / 更多菜单，下面是 2dp 加载进度条。
 * 内容区：AgentWeb 容器（由 Activity 注入），失败时覆盖错误态并给出重试与「用系统浏览器打开」。
 */
@Composable
fun BrowserScreen(
    state: BrowserUiState,
    onBack: () -> Unit,
    onClose: () -> Unit,
    onReload: () -> Unit,
    onRetry: () -> Unit,
    onOpenInSystemBrowser: () -> Unit,
    onCopyLink: () -> Unit,
    onShareLink: () -> Unit,
    onGoBack: () -> Unit,
    onGoForward: () -> Unit,
    onAttachContainer: (ViewGroup) -> Unit,
    onConfirmCleartext: () -> Unit,
    onCancelCleartext: () -> Unit,
) {
    var menuVisible by remember { mutableStateOf(false) }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize()) {
            BrowserTopBar(
                state = state,
                onBack = onBack,
                onClose = onClose,
                onMore = { menuVisible = true },
            )
            // 进度条：加载中显示，加载完成后淡出并占位不跳动
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
            ) {
                if (state.progress in 1..99) {
                    Box(
                        Modifier
                            .fillMaxWidth(state.progress / 100f)
                            .height(2.dp)
                            .background(MaterialTheme.colorScheme.primary),
                    )
                }
            }
            Box(Modifier.fillMaxSize()) {
                // 容器只创建一次，AgentWeb 的 WebView 挂在这里，滚动位置不因重组丢失
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        // FrameLayout 作为 AgentWeb 的宿主容器；只创建一次，后续导航不重建 WebView
                        android.widget.FrameLayout(ctx).also { onAttachContainer(it) }
                    },
                )
                val error = state.error
                if (error != null) {
                    Surface(
                        Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.background,
                    ) {
                        Column(
                            Modifier.fillMaxSize().padding(horizontal = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            com.aim.core.design.components.AimErrorState(
                                message = error.message,
                                onRetry = if (error.ssl) null else onRetry,
                            )
                            Spacer(Modifier.height(10.dp))
                            com.aim.core.design.components.AimSecondaryButton(
                                text = "用系统浏览器打开",
                                onClick = onOpenInSystemBrowser,
                                icon = Icons.Rounded.OpenInBrowser,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = error.url,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                // 一次性轻提示：到点自动消失（时长见 AimHints，构建期可配），不用手动关
                val hint = state.hint
                if (hint != null) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 56.dp),
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.92f),
                        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                    ) {
                        Text(
                            text = hint,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        }
    }

    state.cleartext?.let { gate ->
        CleartextWarningDialog(gate = gate, onConfirm = onConfirmCleartext, onCancel = onCancelCleartext)
    }

    if (menuVisible) {
        BrowserMenu(
            canGoBack = state.canGoBack,
            canGoForward = state.canGoForward,
            onDismiss = { menuVisible = false },
            onGoBack = onGoBack,
            onGoForward = onGoForward,
            onReload = onReload,
            onCopyLink = onCopyLink,
            onShareLink = onShareLink,
            onOpenInSystemBrowser = onOpenInSystemBrowser,
        )
    }
}

@Composable
private fun CleartextWarningDialog(
    gate: CleartextGate,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onCancel,
        icon = { Icon(Icons.Rounded.WarningAmber, contentDescription = null) },
        title = { Text("不安全连接") },
        text = {
            Column {
                Text(
                    if (gate.allowedBySetting) {
                        "即将打开明文 HTTP 网页，传输内容不加密，可能被他人窃听或篡改。是否继续浏览？"
                    } else {
                        "该链接使用明文 HTTP（不加密），当前设置不允许打开明文网页。" +
                            "如需访问，请到「我的 - 设置 - 通用 - 浏览器」开启「允许打开明文网页」。"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = gate.url,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        confirmButton = {
            if (gate.allowedBySetting) {
                TextButton(onClick = onConfirm) { Text("继续访问") }
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel) { Text(if (gate.allowedBySetting) "取消" else "知道了") }
        },
    )
}

@Composable
private fun BrowserTopBar(
    state: BrowserUiState,
    onBack: () -> Unit,
    onClose: () -> Unit,
    onMore: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 1.dp) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(52.dp)
                .padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回", modifier = Modifier.size(22.dp))
            }
            IconButton(onClick = onClose) {
                Icon(Icons.Rounded.Close, contentDescription = "关闭", modifier = Modifier.size(22.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = state.displayTitle,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (state.secure) Icons.Rounded.Lock else Icons.Rounded.Language,
                        contentDescription = null,
                        modifier = Modifier.size(11.dp),
                        tint = if (state.secure) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                    Spacer(Modifier.width(3.dp))
                    Text(
                        text = if (state.host.isBlank()) state.securityLabel else "${state.host} · ${state.securityLabel}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(onClick = onMore) {
                Icon(Icons.Rounded.MoreHoriz, contentDescription = "更多", modifier = Modifier.size(22.dp))
            }
        }
    }
}
