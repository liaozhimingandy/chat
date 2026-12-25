package com.aim.feature.chat

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.EmojiEmotions
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImage
import com.aim.core.design.theme.AimShapes
import com.aim.core.model.ChatMessage
import com.aim.core.model.MessageBody
import com.aim.core.model.MessageContent
import com.aim.core.model.MessageStatus
import com.aim.core.model.StickerAsset
import com.aim.core.model.StickerPack
import java.io.File

private val EMOJIS = listOf(
    "😀","😄","😁","😅","😂","🤣","😊","😇","🙂","🙃","😉","😍","🥰","😘","😜","🤗",
    "🤔","🤭","😐","😴","😢","😭","😡","🤯","👍","👎","👏","🙏","💪","❤️","🔥","🎉",
    "🌹","☕","✅","❌","👌","🤝","✨","🚀","😎","🤩","😋","😬","🥳","😔","😤","🙌","💯","⭐",
)

private data class StickerTab(val id: String, val label: String)

private val TABS = listOf(
    StickerTab("emoji", "Emoji"),
    StickerTab("recent", "最近"),
    StickerTab("favorites", "收藏"),
    StickerTab("packs", "我的"),
    StickerTab("discover", "添加"),
)

/**
 * WeChat/Telegram-style sticker drawer. Docked below the input bar (does not cover messages).
 * Keeps existing Unicode emoji as ordinary text and adds real cross-platform Sticker packs.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun StickerPanel(
    state: ChatUiState,
    viewModel: ChatViewModel,
    canSendText: Boolean,
    onOpenStickerMarket: () -> Unit = {},
    onOpenStickerManage: () -> Unit = {},
) {
    var detailPack by remember { mutableStateOf<StickerPack?>(null) }
    val activePack = remember(state.installedStickerPacks, state.stickerActivePackID) {
        state.installedStickerPacks.firstOrNull { it.packID == state.stickerActivePackID }
    }
    val preview = state.stickerPreview

    Surface(color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().height(310.dp).padding(start = 8.dp, end = 8.dp, top = 4.dp),
        ) {
            // Horizontal category switcher
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items(TABS, key = { it.id }) { tab ->
                    val selected = state.stickerTab == tab.id
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                        modifier = Modifier.clip(RoundedCornerShape(14.dp)).clickable {
                            viewModel.selectStickerTab(tab.id)
                            if (tab.id == "packs" && state.stickerActivePackID.isBlank()) {
                                state.installedStickerPacks.firstOrNull()?.let { viewModel.selectStickerPack(it.packID) }
                            }
                        },
                    ) {
                        Text(
                            tab.label,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                item {
                    IconButton(onClick = viewModel::loadStickerState, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "刷新表情包", modifier = Modifier.size(18.dp))
                    }
                }
                // 快速进入表情市场 / 表情管理（与管理页排序保持同一份服务端状态）
                item {
                    Text(
                        "市场",
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onOpenStickerMarket() }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                item {
                    Text(
                        "管理",
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onOpenStickerManage() }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (tabNeedsClear(state.stickerTab)) {
                    item {
                        IconButton(onClick = viewModel::clearStickerCache, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Rounded.DeleteSweep, contentDescription = "清理表情缓存", modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            val error = state.stickerError
            if (!error.isNullOrBlank()) {
                Text(
                    error,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(vertical = 2.dp),
                )
            } else if (state.stickerOffline) {
                Text(
                    "离线模式：展示本机已下载的表情包，联网后自动同步",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(vertical = 2.dp),
                )
            }

            Box(Modifier.weight(1f).fillMaxWidth().padding(top = 4.dp)) {
                when (state.stickerTab) {
                    "emoji" -> EmojiTab(state, viewModel, canSendText)
                    "recent" -> AssetGrid(
                        assets = state.stickerRecents.map { it.asset },
                        state = state, viewModel = viewModel,
                        emptyText = "发送过的表情会出现在这里",
                    )
                    "favorites" -> AssetGrid(
                        assets = state.stickerFavorites.map { it.asset },
                        state = state, viewModel = viewModel,
                        emptyText = "长按聊天图片或收藏表情后会出现在这里",
                    )
                    "packs" -> PacksTab(state, viewModel, activePack)
                    else -> DiscoverTab(state, viewModel) { detailPack = it }
                }
            }
        }
    }

    detailPack?.let { pack ->
        StickerPackDetailDialog(
            pack = pack,
            installed = state.installedStickerPacks.any { it.packID == pack.packID },
            onDismiss = { detailPack = null },
            onAdd = { viewModel.addStickerPack(pack.packID); detailPack = null },
            onRemove = { viewModel.removeStickerPack(pack.packID); detailPack = null },
        )
    }

    preview?.let { asset ->
        val favorite = state.stickerFavorites.any { it.asset.assetID == asset.assetID }
        StickerPreviewDialog(
            asset = asset,
            state = state,
            viewModel = viewModel,
            isFavorite = favorite,
            onDismiss = { viewModel.previewSticker(null) },
            onSend = { viewModel.sendSticker(asset); viewModel.previewSticker(null) },
        )
    }
}

private fun tabNeedsClear(tab: String): Boolean = tab == "packs" || tab == "favorites"

@Composable
private fun EmojiTab(state: ChatUiState, viewModel: ChatViewModel, canSendText: Boolean) {
    Column(Modifier.fillMaxWidth()) {
        LazyVerticalGrid(columns = GridCells.Fixed(8), modifier = Modifier.weight(1f).fillMaxWidth()) {
            items(EMOJIS) { e ->
                Box(
                    Modifier.padding(2.dp).aspectRatio(1f).clip(AimShapes.sm).clickable { viewModel.appendEmoji(e) },
                    contentAlignment = Alignment.Center,
                ) { Text(e, fontSize = 24.sp) }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("系统 Emoji 作为普通文本发送", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = viewModel::send, enabled = canSendText) { Text("发送") }
        }
    }
}

@Composable
private fun AssetGrid(
    assets: List<StickerAsset>,
    state: ChatUiState,
    viewModel: ChatViewModel,
    emptyText: String,
    columns: Int = 4,
) {
    if (assets.isEmpty()) {
        Box(Modifier.fillMaxWidth().height(190.dp), contentAlignment = Alignment.Center) {
            Text(emptyText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    LazyVerticalGrid(columns = GridCells.Fixed(columns), modifier = Modifier.fillMaxWidth()) {
        items(assets, key = { it.assetID }) { asset ->
            StickerCell(asset = asset, state = state, viewModel = viewModel)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun StickerCell(asset: StickerAsset, state: ChatUiState, viewModel: ChatViewModel) {
    // 始终用原始素材，动态表情（GIF / 动态 WebP）才能在面板里保持动画
    val thumbnail = false
    val path = rememberCachedStickerPath(asset, state, viewModel, forceThumbnail = thumbnail)
    val favorite = state.stickerFavorites.any { it.asset.assetID == asset.assetID }
    Box(
        modifier = Modifier
            .padding(4.dp)
            .aspectRatio(1f)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.6f))
            .combinedClickable(
                onClick = { viewModel.sendSticker(asset) },
                onLongClick = { viewModel.previewSticker(asset) },
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (path.isNotBlank() && File(path).exists()) {
            AsyncImage(
                model = File(path),
                contentDescription = asset.altText,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxWidth().aspectRatio(1f).padding(4.dp),
            )
        } else if (!state.stickerSending.contains(asset.assetID)) {
            // Loading / degraded state: never crash, show a readable fallback.
            Text(
                if (state.stickerFailed.contains(asset.assetID)) "[表情]" else "…",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (state.stickerSending.contains(asset.assetID)) {
            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
        }
        if (favorite) {
            Icon(
                Icons.Rounded.Star,
                contentDescription = "已收藏",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.align(Alignment.TopEnd).padding(2.dp).size(14.dp),
            )
        }
    }
}

@Composable
fun rememberCachedStickerPath(
    asset: StickerAsset,
    state: ChatUiState,
    viewModel: ChatViewModel,
    forceThumbnail: Boolean = false,
): String {
    // 动态表情不再强制用静态缩略图，否则 GIF / 动态 WebP 会变成一张静止图
    val useThumb = forceThumbnail
    val key = if (useThumb) "${asset.assetID}|thumb" else asset.assetID
    val path = state.stickerFiles[key].orEmpty()
    LaunchedEffect(asset.assetID, useThumb) {
        viewModel.ensureStickerCached(
            assetID = asset.assetID,
            format = asset.format,
            thumbnail = useThumb,
            sha256 = if (useThumb) "" else asset.sha256,
        )
    }
    return path
}

@Composable
private fun PacksTab(state: ChatUiState, viewModel: ChatViewModel, activePack: StickerPack?) {
    val packs = state.installedStickerPacks
    if (packs.isEmpty()) {
        Column(Modifier.fillMaxWidth().padding(top = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("还没有添加表情包", style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(8.dp))
            Button(onClick = { viewModel.selectStickerTab("discover") }) { Text("去添加表情包") }
        }
        return
    }
    Column(Modifier.fillMaxWidth()) {
        LazyRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(packs, key = { it.packID }) { pack ->
                val selected = pack.packID == activePack?.packID
                AssistChip(
                    onClick = { viewModel.selectStickerPack(pack.packID) },
                    label = { Text(pack.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingIcon = if (selected) ({ Icon(Icons.Rounded.EmojiEmotions, contentDescription = null, modifier = Modifier.size(16.dp)) }) else null,
                )
            }
        }
        if (activePack != null) {
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${activePack.name} · ${activePack.stickers.size} 个 · v${activePack.version} · ${activePack.license}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { viewModel.moveStickerPack(activePack.packID, up = true) }) { Text("前移") }
                TextButton(onClick = { viewModel.moveStickerPack(activePack.packID, up = false) }) { Text("后移") }
                TextButton(onClick = { viewModel.removeStickerPack(activePack.packID) }) { Text("移除") }
            }
            if (activePack.stickers.isEmpty()) {
                Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
                    Text("该表情包暂无可用表情，点击刷新重试", style = MaterialTheme.typography.bodySmall)
                }
            } else {
                AssetGrid(activePack.stickers, state, viewModel, emptyText = "暂无表情")
            }
        }
    }
}

@Composable
private fun DiscoverTab(state: ChatUiState, viewModel: ChatViewModel, onDetail: (StickerPack) -> Unit) {
    if (state.stickerCatalog.isEmpty() && state.stickerLoading) {
        Box(Modifier.fillMaxWidth().height(190.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
        }
        return
    }
    if (state.stickerCatalog.isEmpty()) {
        Box(Modifier.fillMaxWidth().height(190.dp), contentAlignment = Alignment.Center) {
            Text(
                if (state.stickerOffline) "当前离线，已下载的表情包仍可在「我的」使用" else "表情包服务暂不可用，不影响聊天",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        return
    }
    LazyColumn(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(state.stickerCatalog, key = { it.packID }) { pack ->
            val installed = state.installedStickerPacks.any { it.packID == pack.packID }
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().clickable { onDetail(pack) },
            ) {
                Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    PackCover(pack = pack, state = state, viewModel = viewModel)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(pack.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(pack.description, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${pack.author} · ${pack.stickerCount} 个 · ${pack.license} · ${formatBytes(pack.downloadSize)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (installed) {
                        OutlinedButton(onClick = { viewModel.removeStickerPack(pack.packID) }) { Text("移除") }
                    } else {
                        FilledTonalButton(onClick = { viewModel.addStickerPack(pack.packID) }) { Text("添加") }
                    }
                }
            }
        }
    }
}

@Composable
private fun PackCover(pack: StickerPack, state: ChatUiState, viewModel: ChatViewModel) {
    val asset = StickerAsset(
        assetID = pack.coverAssetID,
        packID = pack.packID,
        stickerID = "${pack.packID}_cover",
        altText = pack.name,
        format = "png",
        source = "official",
    )
    val path = rememberCachedStickerPath(asset, state, viewModel, forceThumbnail = true)
    Box(
        Modifier.size(52.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        if (path.isNotBlank() && File(path).exists()) {
            AsyncImage(model = File(path), contentDescription = pack.name, contentScale = ContentScale.Fit, modifier = Modifier.size(44.dp))
        } else {
            Text("🧩", fontSize = 24.sp)
        }
    }
}

@Composable
private fun StickerPackDetailDialog(
    pack: StickerPack,
    installed: Boolean,
    onDismiss: () -> Unit,
    onAdd: () -> Unit,
    onRemove: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(pack.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(pack.description, style = MaterialTheme.typography.bodyMedium)
                Text("作者/来源：${pack.author} (${pack.sourceURL})", style = MaterialTheme.typography.bodySmall)
                Text("授权：${pack.license} · ${pack.attribution}", style = MaterialTheme.typography.bodySmall)
                Text(
                    "商用：${yesNo(pack.commercialUse)} · 可修改：${yesNo(pack.modificationAllowed)} · 可再分发：${yesNo(pack.redistributionAllowed)}",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    "版本 v${pack.version} · ${pack.stickerCount} 张 · ${formatBytes(pack.downloadSize)} · 更新 ${pack.updatedAt}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            if (installed) OutlinedButton(onClick = onRemove) { Text("移除表情包") }
            else Button(onClick = onAdd) { Text("添加表情包") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}

@Composable
private fun StickerPreviewDialog(
    asset: StickerAsset,
    state: ChatUiState,
    viewModel: ChatViewModel,
    isFavorite: Boolean,
    onDismiss: () -> Unit,
    onSend: () -> Unit,
) {
    val path = rememberCachedStickerPath(asset, state, viewModel, forceThumbnail = false)
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface) {
            Column(
                Modifier.padding(18.dp).width(270.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.size(190.dp), contentAlignment = Alignment.Center) {
                    if (path.isNotBlank() && File(path).exists()) {
                        AsyncImage(model = File(path), contentDescription = asset.altText, contentScale = ContentScale.Fit, modifier = Modifier.size(190.dp))
                    } else {
                        Text(asset.altText, style = MaterialTheme.typography.titleMedium)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(asset.altText, style = MaterialTheme.typography.titleSmall)
                Text(
                    "${asset.format} · v${asset.version}${if (asset.animated) " · 动态表情" else ""}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = { viewModel.toggleStickerFavorite(asset) }) {
                        Icon(if (isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (isFavorite) "取消收藏" else "收藏")
                    }
                    Button(onClick = onSend) { Text("发送") }
                }
                TextButton(onClick = onDismiss) { Text("关闭") }
            }
        }
    }
}

private fun yesNo(v: Boolean): String = if (v) "允许" else "不允许"

private fun formatBytes(bytes: Long): String = when {
    bytes <= 0 -> "0 KB"
    bytes < 1024 * 1024 -> "${(bytes / 1024).coerceAtLeast(1)} KB"
    else -> "%.1f MB".format(bytes / 1024.0 / 1024.0)
}

/**
 * Chat bubble sticker image: prefers cached original (so GIF/animated WebP plays), falls back to
 * thumbnail/legacy URL, and finally to a readable text fallback. Callers pass a keyed state so
 * offscreen LazyColumn items dispose Coil's drawable and pause animation.
 */
@Composable
fun StickerBubbleBody(
    body: MessageBody.Sticker,
    messageKey: String,
    state: ChatUiState,
    viewModel: ChatViewModel,
    mediaBaseUrl: String,
    modifier: Modifier = Modifier,
) {
    val asset = remember(body.assetID, body.format, body.thumbnail, body.url, body.altText, body.version) {
        StickerAsset(
            assetID = body.assetID,
            packID = body.packID,
            stickerID = body.stickerID,
            altText = body.altText,
            format = body.format,
            thumbnail = body.thumbnail,
            version = body.version,
            source = if (body.assetID.startsWith("custom_")) "custom" else "official",
        )
    }
    val path = if (body.assetID.isNotBlank()) rememberCachedStickerPath(asset, state, viewModel, forceThumbnail = false) else ""
    val key = if (body.animated) "${body.assetID}|thumb" else body.assetID
    val fallbackThumb = state.stickerFiles[key].orEmpty()
    val remote = remember(body.url, body.thumbnail, mediaBaseUrl) {
        com.aim.core.common.MediaUrl.resolve(body.url.ifBlank { body.thumbnail }, mediaBaseUrl).ifBlank { body.url }
    }
    val model: Any? = when {
        path.isNotBlank() && File(path).exists() -> File(path)
        fallbackThumb.isNotBlank() && File(fallbackThumb).exists() -> File(fallbackThumb)
        remote.isNotBlank() -> remote
        else -> null
    }
    Box(
        modifier = modifier.size(128.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (model != null) {
            AsyncImage(
                model = model,
                contentDescription = body.altText.ifBlank { "表情" },
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(128.dp),
            )
        } else {
            Text(
                "[表情] ${body.altText}".trim(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}