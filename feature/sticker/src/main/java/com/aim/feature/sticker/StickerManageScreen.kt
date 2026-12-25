package com.aim.feature.sticker

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.aim.core.model.StickerPack
import kotlin.math.roundToInt

private const val TAB_INSTALLED = 0
private const val TAB_FAVORITES = 1
private const val TAB_RECENT = 2

/**
 * 表情管理中心：已安装（拖动排序 / 卸载 / 单包清理）、收藏、最近使用、缓存占用。
 * 卸载只删除安装关系与本地缓存，官方资源与历史消息引用保持有效。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StickerManageScreen(
    onBack: () -> Unit,
    onOpenMarket: () -> Unit,
    onOpenDetail: (String) -> Unit,
    viewModel: StickerMarketViewModel = hiltViewModel(),
) {
    val state by viewModel.manage.collectAsState()
    val repo = rememberStickerRepository()
    val snackbar = remember { SnackbarHostState() }
    var tab by remember { mutableStateOf(TAB_INSTALLED) }
    var pendingUninstall by remember { mutableStateOf<StickerPack?>(null) }

    LaunchedEffect(Unit) { viewModel.loadManage() }
    LaunchedEffect(state.message) {
        val msg = state.message
        if (msg != null) {
            snackbar.showSnackbar(msg)
            viewModel.consumeMessage()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("表情管理", fontWeight = FontWeight.SemiBold) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Rounded.ArrowBack, contentDescription = "返回") } },
                actions = { TextButton(onClick = onOpenMarket) { Text("去市场") } },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            // 缓存总览
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("表情缓存", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(formatStickerBytes(state.cacheBytes), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(onClick = { viewModel.clearAllCache() }) { Text("清理全部") }
                }
            }

            TabRow(selectedTabIndex = tab) {
                Tab(selected = tab == TAB_INSTALLED, onClick = { tab = TAB_INSTALLED }, text = { Text("已安装 ${state.installed.size}") })
                Tab(selected = tab == TAB_FAVORITES, onClick = { tab = TAB_FAVORITES }, text = { Text("收藏 ${state.favorites.size}") })
                Tab(selected = tab == TAB_RECENT, onClick = { tab = TAB_RECENT }, text = { Text("最近使用 ${state.recents.size}") })
            }

            when {
                state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                }

                state.error != null -> Column(
                    Modifier.fillMaxSize().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(state.error ?: "加载失败", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = { viewModel.loadManage() }) { Text("重试") }
                }

                tab == TAB_INSTALLED -> InstalledList(
                    packs = state.installed,
                    packBytes = state.packBytes,
                    repo = repo,
                    onMove = { from, to -> viewModel.movePack(from, to) },
                    onPreviewMove = { from, to -> viewModel.previewMovePack(from, to) },
                    onCommitOrder = { viewModel.commitPackOrder() },
                    onOpenDetail = onOpenDetail,
                    onClearCache = { viewModel.clearPackCache(it) },
                    onUninstall = { pendingUninstall = it },
                )

                tab == TAB_FAVORITES -> if (state.favorites.isEmpty()) {
                    EmptyHint("还没有收藏的表情", "在表情包详情里点击表情即可收藏")
                } else {
                    LazyColumn(contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp)) {
                        items(state.favorites, key = { it.asset.assetID }) { fav ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f),
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            ) {
                                Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    StickerAssetImage(repo, fav.asset, Modifier.size(52.dp))
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(fav.asset.altText, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            "${fav.asset.format}${if (fav.asset.animated) " · 动图" else ""}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    TextButton(onClick = { viewModel.removeFavorite(fav.asset.assetID) }) { Text("取消收藏") }
                                }
                            }
                        }
                    }
                }

                else -> if (state.recents.isEmpty()) {
                    EmptyHint("还没有使用记录", "在聊天里发送表情后会出现在这里")
                } else {
                    LazyColumn(contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp)) {
                        items(state.recents, key = { it.asset.assetID }) { recent ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                StickerAssetImage(repo, recent.asset, Modifier.size(48.dp))
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(recent.asset.altText, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        "使用 ${recent.useCount} 次 · ${recent.usedAt.replace('T', ' ').take(19)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val target = pendingUninstall
    if (target != null) {
        AlertDialog(
            onDismissRequest = { pendingUninstall = null },
            title = { Text("卸载「${target.name}」？") },
            text = { Text("会移除安装关系并清理本地缓存；历史消息里的表情仍可正常显示（需要时自动重新下载）。") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.uninstall(target.packID)
                    pendingUninstall = null
                }) { Text("卸载") }
            },
            dismissButton = { TextButton(onClick = { pendingUninstall = null }) { Text("取消") } },
        )
    }
}

@Composable
private fun EmptyHint(title: String, subtitle: String) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(6.dp))
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun InstalledList(
    packs: List<StickerPack>,
    packBytes: Map<String, Long>,
    repo: com.aim.core.sdk.StickerRepository,
    onMove: (Int, Int) -> Unit,
    onPreviewMove: (Int, Int) -> Unit,
    onCommitOrder: () -> Unit,
    onOpenDetail: (String) -> Unit,
    onClearCache: (String) -> Unit,
    onUninstall: (StickerPack) -> Unit,
) {
    if (packs.isEmpty()) {
        EmptyHint("还没有安装表情包", "去表情市场挑一套喜欢的吧")
        return
    }
    val density = LocalDensity.current
    val rowHeightPx = with(density) { ROW_HEIGHT.toPx() }
    var dragging by remember { mutableStateOf(-1) }
    var dragOffset by remember { mutableStateOf(0f) }

    LazyColumn(contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp)) {
        itemsIndexed(packs, key = { _, p -> p.packID }) { index, pack ->
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (dragging == index) 0.6f else 0.25f),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(ROW_HEIGHT)
                    .padding(vertical = 2.dp)
                    .pointerInput(pack.packID) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { dragging = index; dragOffset = 0f },
                            onDragEnd = { dragging = -1; dragOffset = 0f; onCommitOrder() },
                            onDragCancel = { dragging = -1; dragOffset = 0f; onCommitOrder() },
                            onDrag = { change, amount ->
                                change.consume()
                                if (dragging < 0) return@detectDragGesturesAfterLongPress
                                dragOffset += amount.y
                                val steps = (dragOffset / rowHeightPx).roundToInt()
                                if (steps != 0) {
                                    val target = (dragging + steps).coerceIn(0, packs.lastIndex)
                                    if (target != dragging) {
                                        onPreviewMove(dragging, target)
                                        dragging = target
                                        dragOffset -= steps * rowHeightPx
                                    }
                                }
                            },
                        )
                    }
                    .clickable { onOpenDetail(pack.packID) },
            ) {
                Row(Modifier.fillMaxSize().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.DragHandle, contentDescription = "长按拖动排序", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(8.dp))
                    StickerPackCover(repo, pack, Modifier.size(44.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(pack.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            listOfNotNull(
                                "${pack.stickerCount} 个",
                                pack.installedAt.replace('T', ' ').take(10).takeIf { it.isNotBlank() }?.let { "安装于 $it" },
                                formatStickerBytes(packBytes[pack.packID] ?: 0L),
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(onClick = { if (index > 0) onMove(index, index - 1) }) {
                        Icon(Icons.Rounded.ArrowUpward, contentDescription = "上移")
                    }
                    IconButton(onClick = { if (index < packs.lastIndex) onMove(index, index + 1) }) {
                        Icon(Icons.Rounded.ArrowDownward, contentDescription = "下移")
                    }
                    IconButton(onClick = { onClearCache(pack.packID) }) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "清理缓存")
                    }
                    TextButton(onClick = { onUninstall(pack) }) { Text("卸载") }
                }
            }
        }
    }
}

private val ROW_HEIGHT = 76.dp