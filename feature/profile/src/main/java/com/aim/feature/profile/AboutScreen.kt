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
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.aim.core.design.components.AimSectionCard
import com.aim.core.design.components.AimSettingItem
import com.aim.core.design.components.AimSettingsGroup
import com.aim.core.design.components.AimTopBar

/**
 * 关于页面：只展示对用户有意义的软件版本与运行环境，不暴露服务地址、组件版本等内部信息。
 */
@Composable
fun AboutScreen(
    appVersion: String,
    appBuild: String,
    envLabel: String,
    onBack: () -> Unit,
    onOpenTerms: () -> Unit = {},
    onOpenPrivacyPolicy: () -> Unit = {},
) {
    Column(Modifier.fillMaxSize()) {
        AimTopBar(title = "关于 AIM", onBack = onBack)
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
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("AIM", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Text("AIM", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    Text("安全、简洁的即时通讯客户端", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            AimSettingsGroup(
                items = listOf(
                    AimSettingItem(
                        icon = Icons.Rounded.Info,
                        title = "软件版本",
                        value = if (appBuild.isBlank()) appVersion.ifBlank { "-" } else "${appVersion.ifBlank { "-" }} (${appBuild})",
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
                "© AIM",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}
