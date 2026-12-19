package com.aim.feature.discovery

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.aim.core.design.components.AimCenteredTopBar
import com.aim.core.design.components.AimEmptyState

@Composable
fun DiscoveryScreen() {
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        AimCenteredTopBar(title = "发现")
        AimEmptyState(
            title = "暂无新内容",
            message = "当前版本暂未提供可用的社交扩展与服务入口",
            icon = Icons.Rounded.Explore,
            modifier = Modifier.fillMaxWidth().padding(top = 48.dp),
        )
    }
}
