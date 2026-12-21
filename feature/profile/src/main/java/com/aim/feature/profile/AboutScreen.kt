package com.aim.feature.profile

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aim.core.design.components.AimSectionCard
import com.aim.core.design.components.AimSettingItem
import com.aim.core.design.components.AimSettingsGroup
import com.aim.core.design.components.AimTopBar

/**
 * 关于页面：展示应用名称（随构建环境配置，如 AIM测试版 / AIM）、软件版本、SDK Core 版本与运行环境，
 * 方便排查线上问题；不暴露服务地址等内部配置。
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
) {
    val name = appName.ifBlank { "AIM" }
    val version = appVersion.ifBlank { "-" }
    val core = sdkCoreVersion.ifBlank { "-" }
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
            AimSettingsGroup(
                items = listOf(
                    AimSettingItem(
                        icon = Icons.Rounded.Info,
                        title = "软件版本",
                        value = version,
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
            Text(
                "© $name",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}