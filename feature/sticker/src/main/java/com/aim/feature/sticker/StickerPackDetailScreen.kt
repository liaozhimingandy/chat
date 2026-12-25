package com.aim.feature.sticker

import android.content.Intent
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.hilt.navigation.compose.hiltViewModel
import com.aim.core.model.StickerAsset
import com.aim.core.model.StickerPack

/** 表情包详情：封面、元数据、真实安装进度、表情网格与放大预览。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StickerPackDetailScreen(
    packID: String,
    onBack: () -> Unit,
    viewModel: StickerMarketViewModel = hiltViewModel(),
) {
    val detail by viewModel.detail.collectAsState()
    val installs by viewModel.installs.collectAsState()
    val repo = rememberStickerRepository()
    val context = LocalContext.current
    var preview by remember { mutableStateOf<StickerAsset?>(null) }

    androidx.compose.runtime.LaunchedEffect(packID) { viewModel.openDetail(packID) }

    val pack: StickerPack? = detail.pack
    val install = installs[packID] ?: if (pack?.installed == true) PackInstallState.Installed else PackInstallState.Idle

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(pack?.name ?: "表情包", maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.Rounded.ArrowBack, contentDescription = "返回") }
                },
                actions = {
                    if (pack != null) {
                        IconButton(onClick = {
                            val text = "我在 AIM 发现表情包「${pack.name}」" +
                                (if (pack.author.isNotBlank()) "（作者：${pack.author}）" else "") +
                                "，${pack.stickerCount} 个表情。"
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, text)
                            }
                            runCatching { context.startActivity(Intent.createChooser(intent, "分享表情包")) }
                        }) { Icon(Icons.Rounded.Share, contentDescription = "分享") }
                    }
                },
            )
        },
    ) { padding ->
        when {
            detail.loading -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(modifier = Modifier.size(26.dp), strokeWidth = 2.dp)
            }

            detail.error != null -> Column(
                Modifier.fillMaxSize().padding(padding).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(detail.error ?: "加载失败", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = { viewModel.openDetail(packID) }) { Text("重试") }
            }

            pack != null -> LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                contentPadding = padding,
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Row {
                            Box(
                                Modifier.size(96.dp)
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f), RoundedCornerShape(18.dp)),
                                contentAlignment = Alignment.Center,
                            ) {
                                StickerPackCover(repo, pack, Modifier.size(80.dp))
                            }
                            Spacer(Modifier.size(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(pack.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                                if (pack.author.isNotBlank()) {
                                    Text("作者：${pack.author}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Text(
                                    buildMetaLine(pack),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (pack.downloadCount > 0) {
                                    Text("下载 ${pack.downloadCount} 次", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        if (pack.description.isNotBlank()) {
                            Text(pack.description, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 10.dp))
                        }
                        Spacer(Modifier.height(12.dp))
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(12.dp)) {
                                StickerInstallButton(pack, install, onInstall = { viewModel.install(pack.packID) }, compact = false)
                                if (install is PackInstallState.Installed) {
                                    Row(Modifier.padding(top = 4.dp)) {
                                        TextButton(onClick = { viewModel.install(pack.packID) }) { Text("重新下载 / 校验资源") }
                                    }
                                }
                            }
                        }
                        Text(
                            "表情预览（${pack.stickers.size} 个）",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = 14.dp, bottom = 4.dp),
                        )
                    }
                }

                items(pack.stickers, key = { it.assetID }) { asset ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f),
                        modifier = Modifier.height(96.dp).clickable { preview = asset },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            StickerAssetImage(repo, asset, Modifier.size(76.dp))
                        }
                    }
                }

                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        if (pack.license.isNotBlank() || pack.attribution.isNotBlank()) {
                            Text(
                                "来源与授权：${pack.license.ifBlank { "未标注" }}" +
                                    (if (pack.attribution.isNotBlank()) " · ${pack.attribution}" else ""),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            "资产ID: ${pack.stickers.firstOrNull()?.assetID.orEmpty().take(40)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                        )
                    }
                }
            }
        }
    }

    val p = preview
    if (p != null) {
        Dialog(onDismissRequest = { preview = null }) {
            Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface) {
                Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    StickerAssetImage(repo, p, Modifier.size(220.dp))
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "${p.altText} · ${p.format}${if (p.animated) " · 动图" else ""}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

private fun buildMetaLine(pack: StickerPack): String {
    val parts = buildList {
        if (pack.stickerCount > 0) add("${pack.stickerCount} 个表情")
        if (pack.downloadSize > 0) add(formatStickerBytes(pack.downloadSize))
        add("v${pack.version}")
    }
    return parts.joinToString(" · ")
}