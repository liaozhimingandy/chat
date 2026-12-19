package com.aim.feature.profile

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Security
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.aim.core.design.components.AimSettingItem
import com.aim.core.design.components.AimSettingsGroup
import com.aim.core.design.components.AimTopBar

@Composable
fun PrivacySettingsScreen(
    onBack: () -> Unit,
    onOpenBlacklist: () -> Unit,
    onOpenPermissions: () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        AimTopBar(title = "隐私", onBack = onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            AimSettingsGroup(
                items = listOf(
                    AimSettingItem(Icons.Rounded.Block, "通讯录黑名单", onClick = onOpenBlacklist),
                    AimSettingItem(Icons.Rounded.Security, "权限管理", onClick = onOpenPermissions),
                ),
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}
