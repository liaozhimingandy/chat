package com.aim.feature.profile

import android.content.Context
import android.content.Intent
import android.net.Uri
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.aim.core.design.components.AimBannerTone
import com.aim.core.design.components.AimInfoBanner
import com.aim.core.design.components.AimPrimaryButton
import com.aim.core.design.components.AimSectionCard
import com.aim.core.design.components.AimSettingItem
import com.aim.core.design.components.AimSettingsGroup
import com.aim.core.design.components.AimTopBar

/**
 * 关于页面：展示应用名称（随构建环境配置，如 AIM测试版 / AIM）、软件版本、构建号、SDK Core 版本与运行环境，
 * 方便排查线上问题；底部提供「检测版本更新」，按远程 update.json 的字段适配强制/可选更新与跳过版本。
 * 不暴露服务地址等内部配置。
 */
@Composable
fun AboutScreen(
    appName: String,
    appVersion: String,
    sdkCoreVersion: String,
    envLabel: String,
    onBack: () -> Unit,
    onOpenTerms: () -> Unit = {},
    onOpenPrivacyPolicy: () -> Unit = {},
    buildNumber: String = "",
    updateState: AppUpdateState = AppUpdateState(),
    onCheckUpdate: () -> Unit = {},
    onSkipUpdate: () -> Unit = {},
    onDismissUpdate: () -> Unit = {},
    onReopenUpdate: () -> Unit = {},
    onClearUpdateMessage: () -> Unit = {},
) {
    val name = appName.ifBlank { "AIM" }
    val version = appVersion.ifBlank { "-" }
    val build = buildNumber.ifBlank { "-" }
    val core = sdkCoreVersion.ifBlank { "-" }
    val context = LocalContext.current
    var openError by remember { mutableStateOf<String?>(null) }
    // 应用名称来自构建配置（测试环境 "AIM测试版"、生产环境 "AIM"），字数不定：
    // 图标里按长度自适应字号，避免长名称溢出或挤成两三行。
    val iconFontSize = when {
        name.length > 6 -> 12.sp
        name.length > 4 -> 14.sp
        name.length > 3 -> 17.sp
        else -> 22.sp
    }
    Column(Modifier.fillMaxSize()) {
        AimTopBar(title = "关于 $name", onBack = onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            AimSectionCard(modifier = Modifier.padding(bottom = 12.dp)) {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(76.dp),
                    ) {
                        Box(Modifier.fillMaxSize().padding(4.dp), contentAlignment = Alignment.Center) {
                            Text(
                                text = name,
                                color = MaterialTheme.colorScheme.onPrimary,
                                fontSize = iconFontSize,
                                lineHeight = (iconFontSize.value + 2).sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    Text("安全、简洁的即时通讯客户端", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            updateState.message?.let { msg ->
                val skippedWithInfo = updateState.skipped && updateState.info != null
                AimInfoBanner(
                    text = msg,
                    tone = when {
                        updateState.messageIsError -> AimBannerTone.ERROR
                        updateState.skipped -> AimBannerTone.WARNING
                        else -> AimBannerTone.INFO
                    },
                    actionLabel = if (skippedWithInfo) "查看更新" else "关闭",
                    onAction = {
                        if (skippedWithInfo) onReopenUpdate() else onClearUpdateMessage()
                    },
                    modifier = Modifier.padding(bottom = 12.dp),
                )
            }
            openError?.let { msg ->
                AimInfoBanner(
                    text = msg,
                    tone = AimBannerTone.ERROR,
                    actionLabel = "关闭",
                    onAction = { openError = null },
                    modifier = Modifier.padding(bottom = 12.dp),
                )
            }
            AimSettingsGroup(
                items = listOf(
                    AimSettingItem(
                        icon = Icons.Rounded.Info,
                        title = "软件版本",
                        value = version,
                    ),
                    AimSettingItem(
                        icon = Icons.Rounded.Tag,
                        title = "构建号",
                        value = build,
                    ),
                    AimSettingItem(
                        icon = Icons.Rounded.Memory,
                        title = "SDK Core 版本",
                        value = core,
                    ),
                    AimSettingItem(Icons.Rounded.Language, "运行环境", envLabel.ifBlank { "正式环境" }),
                ),
                modifier = Modifier.padding(bottom = 18.dp),
            )
            AimSettingsGroup(
                items = listOf(
                    AimSettingItem(Icons.Rounded.Description, "用户协议", onClick = onOpenTerms),
                    AimSettingItem(Icons.Rounded.PrivacyTip, "隐私政策", onClick = onOpenPrivacyPolicy),
                ),
                modifier = Modifier.padding(bottom = 18.dp),
            )
            AimPrimaryButton(
                text = if (updateState.checking) "正在检测更新…" else "检测版本更新",
                onClick = onCheckUpdate,
                enabled = !updateState.checking,
                loading = updateState.checking,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                "© $name",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(24.dp))
        }
    }

    val info = updateState.info
    if (updateState.dialogVisible && info != null) {
        UpdateDialog(
            info = info,
            mandatory = updateState.mandatory,
            onDismiss = onDismissUpdate,
            onSkip = onSkipUpdate,
            onUpdate = {
                openError = if (launchUpdateUrl(context, info.url)) null
                else "无法打开下载链接，请检查网络或浏览器后重试"
            },
        )
    }
}

@Composable
private fun UpdateDialog(
    info: AndroidUpdateInfo,
    mandatory: Boolean,
    onDismiss: () -> Unit,
    onSkip: () -> Unit,
    onUpdate: () -> Unit,
) {
    val meta = buildList {
        formatUpdateSize(info.size).takeIf { it.isNotBlank() }?.let { add("安装包 $it") }
        formatPublishedAt(info.publishedAt).takeIf { it.isNotBlank() }?.let { add("发布于 $it") }
    }.joinToString(" · ")
    AlertDialog(
        onDismissRequest = { if (!mandatory) onDismiss() },
        properties = DialogProperties(
            dismissOnBackPress = !mandatory,
            dismissOnClickOutside = !mandatory,
        ),
        title = {
            Text(if (mandatory) "发现重要更新" else "发现新版本", fontWeight = FontWeight.SemiBold)
        },
        text = {
            Column {
                Text(
                    "v${info.version}（构建号 ${info.build}）",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                if (meta.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (mandatory) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "当前版本过低或此版本要求必须更新，完成更新后才能继续使用。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (info.releaseNotes.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            info.releaseNotes,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End) {
                if (!mandatory) {
                    TextButton(onClick = onDismiss) { Text("稍后") }
                    Spacer(Modifier.width(4.dp))
                }
                Button(onClick = onUpdate) { Text("立即更新") }
            }
        },
        dismissButton = if (mandatory) {
            null
        } else {
            {
                TextButton(onClick = onSkip) {
                    Text("跳过此版本", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        shape = RoundedCornerShape(20.dp),
    )
}

private fun launchUpdateUrl(context: Context, url: String): Boolean = runCatching {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    context.startActivity(intent)
}.isSuccess