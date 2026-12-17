package com.aim.feature.discovery

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.MiscellaneousServices
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.aim.core.design.components.AimInfoBanner
import com.aim.core.design.components.AimBannerTone
import com.aim.core.design.components.AimSectionCard
import com.aim.core.design.theme.AimShapes

private data class DiscoveryEntry(
    val id: String,
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val available: Boolean,
)

private val entries = listOf(
    DiscoveryEntry("calls", "通话记录", "查看本机语音/视频通话记录", Icons.Rounded.Call, true),
    DiscoveryEntry("miniapps", "小程序", "开发中", Icons.Rounded.Apps, false),
    DiscoveryEntry("moments", "动态", "开发中", Icons.Rounded.CameraAlt, false),
    DiscoveryEntry("circles", "圈子", "开发中", Icons.Rounded.Groups, false),
    DiscoveryEntry("services", "服务", "开发中", Icons.Rounded.MiscellaneousServices, false),
    DiscoveryEntry("explore", "探索", "开发中", Icons.Rounded.Explore, false),
)

private fun entryOf(id: String): DiscoveryEntry? = entries.firstOrNull { it.id == id }

@Composable
fun DiscoveryScreen(
    onOpenCallHistory: () -> Unit,
    viewModel: DiscoveryViewModel = hiltViewModel(),
) {
    val s by viewModel.state.collectAsState()
    var showConfig by remember { mutableStateOf(false) }
    val visible = s.order.mapNotNull { entryOf(it) }.filterNot { it.id in s.hidden }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("发现", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = { showConfig = true }) {
                Icon(Icons.Rounded.Tune, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("管理入口")
            }
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            AimSectionCard {
                if (visible.isEmpty()) {
                    Text("所有入口已隐藏，可在“管理入口”中恢复。", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                visible.forEach { entry ->
                    Row(
                        Modifier.fillMaxWidth().clickable(enabled = entry.available) {
                            if (entry.id == "calls") onOpenCallHistory()
                        }.padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(42.dp)) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(entry.icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(entry.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                            Text(entry.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (!entry.available) {
                            Surface(shape = AimShapes.sm, color = MaterialTheme.colorScheme.surfaceVariant) {
                                Text("开发中", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                            }
                        }
                    }
                }
            }
            AimInfoBanner("发现页仅展示真实可用入口；未实现能力明确标注“开发中”，不提供假数据。", tone = AimBannerTone.INFO)
            Spacer(Modifier.height(16.dp))
        }
    }

    if (showConfig) {
        AlertDialog(
            onDismissRequest = { showConfig = false },
            title = { Text("管理发现入口") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("显示/隐藏与排序会保存在本机设置。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    s.order.forEachIndexed { index, id ->
                        val entry = entryOf(id) ?: return@forEachIndexed
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(entry.title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                            IconButton(onClick = { viewModel.move(id, -1) }, enabled = index > 0) {
                                Icon(Icons.Rounded.KeyboardArrowUp, "上移")
                            }
                            IconButton(onClick = { viewModel.move(id, 1) }, enabled = index < s.order.lastIndex) {
                                Icon(Icons.Rounded.KeyboardArrowDown, "下移")
                            }
                            Switch(checked = id !in s.hidden, onCheckedChange = { viewModel.toggleVisible(id) })
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showConfig = false }) { Text("完成") } },
            shape = AimShapes.lg,
        )
    }
}