package com.aim.feature.discovery

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.aim.core.design.components.AimSettingItem
import com.aim.core.design.components.AimSettingsGroup
import com.aim.core.design.components.AimTopBar

/** 发现页中真实存在的入口 ID；后续新增入口只需在这里登记，管理开关自动出现。 */
const val DISCOVERY_SCAN = "scan"

/**
 * 发现页管理：对齐微信「设置 → 通用 → 发现页管理」，关闭的入口不在「发现」页展示。
 * 只登记当前真实可用的入口，避免出现开关关闭后仍在页面上显示的情况。
 */
@Composable
fun DiscoveryManageScreen(
    onBack: () -> Unit,
    viewModel: DiscoveryViewModel = hiltViewModel(),
) {
    val s by viewModel.state.collectAsState()
    Column(Modifier.fillMaxSize()) {
        AimTopBar(title = "发现页管理", onBack = onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            AimSettingsGroup(
                items = listOf(
                    AimSettingItem(
                        icon = Icons.Rounded.QrCodeScanner,
                        title = "扫一扫",
                        trailing = {
                            Switch(
                                checked = DISCOVERY_SCAN !in s.hidden,
                                onCheckedChange = { viewModel.toggleVisible(DISCOVERY_SCAN) },
                            )
                        },
                    ),
                ),
                footer = "关闭后该入口不再在「发现」页显示，随时可以在这里重新开启。",
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}
