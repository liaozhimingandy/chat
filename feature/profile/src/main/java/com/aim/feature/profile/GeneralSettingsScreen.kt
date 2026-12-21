package com.aim.feature.profile

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Accessibility
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.aim.core.design.components.AimSettingItem
import com.aim.core.design.components.AimSettingsGroup
import com.aim.core.design.components.AimTopBar

@Composable
fun GeneralSettingsScreen(
    onBack: () -> Unit,
    onOpenFontSize: () -> Unit = {},
    onOpenDiscoveryManage: () -> Unit = {},
    viewModel: ProfileViewModel = hiltViewModel(),
) {
    val s by viewModel.state.collectAsState()
    val fontSizeVm: FontSizeViewModel = hiltViewModel()
    val fontScale by fontSizeVm.scale.collectAsState()
    val careMode by fontSizeVm.careMode.collectAsState()
    val themes = listOf(
        Triple("system", "跟随系统", Icons.Rounded.Contrast),
        Triple("light", "浅色", Icons.Rounded.LightMode),
        Triple("dark", "深色", Icons.Rounded.DarkMode),
    )

    Column(Modifier.fillMaxSize()) {
        AimTopBar(title = "通用", onBack = onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            AimSettingsGroup(
                title = "外观",
                items = themes.map { (value, label, icon) ->
                    AimSettingItem(
                        icon = icon,
                        title = label,
                        onClick = { viewModel.setTheme(value) },
                        trailing = {
                            if (s.themeMode == value) {
                                Icon(
                                    Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(start = 4.dp).then(Modifier),
                                )
                            }
                        },
                    )
                },
            )
            Spacer(Modifier.height(16.dp))
            AimSettingsGroup(
                title = "显示",
                items = listOf(
                    AimSettingItem(
                        icon = Icons.Rounded.Accessibility,
                        title = "关怀模式",
                        value = if (careMode) "已开启" else null,
                        onClick = { fontSizeVm.setCareMode(!careMode) },
                        trailing = {
                            androidx.compose.material3.Switch(
                                checked = careMode,
                                onCheckedChange = { fontSizeVm.setCareMode(it) },
                            )
                        },
                    ),
                    AimSettingItem(
                        icon = Icons.Rounded.FormatSize,
                        title = "字体大小",
                        onClick = onOpenFontSize,
                        trailing = {
                            Text(
                                "${(fontScale * 100).toInt()}%",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                    ),
                ),
                footer = "关怀模式会统一放大字号到 130%，便于长辈阅读；关闭后恢复手动设置的字体大小。",
            )
            Spacer(Modifier.height(16.dp))
            AimSettingsGroup(
                title = "浏览器",
                items = listOf(
                    AimSettingItem(
                        icon = Icons.Rounded.Language,
                        title = "允许打开明文网页",
                        onClick = { viewModel.setAllowCleartextHttp(!s.allowCleartextHttp) },
                        trailing = {
                            androidx.compose.material3.Switch(
                                checked = s.allowCleartextHttp,
                                onCheckedChange = { viewModel.setAllowCleartextHttp(it) },
                            )
                        },
                    ),
                ),
                footer = "明文 HTTP 不加密传输，内容可能被窃听或篡改，默认关闭。" +
                    "开启后每一次打开 http 网页都会先提示风险，由你决定是否继续。",
            )
            Spacer(Modifier.height(16.dp))
            AimSettingsGroup(
                title = "发现页",
                items = listOf(
                    AimSettingItem(
                        icon = Icons.Rounded.Explore,
                        title = "发现页管理",
                        onClick = onOpenDiscoveryManage,
                    ),
                ),
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}
