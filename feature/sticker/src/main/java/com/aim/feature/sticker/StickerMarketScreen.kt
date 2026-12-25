package com.aim.feature.sticker

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.aim.core.model.StickerCategory
import com.aim.core.model.StickerPack
import com.aim.core.model.StickerSort
import com.aim.core.sdk.StickerRepository

/**
 * 表情市场首页：搜索（含历史）、分类导航、推荐/热门/最新排序、官方精选/热门/最新分区，
 * 以及分页网格。所有内容来自 `/sticker/packs`，不做本地假数据。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StickerMarketScreen(
    onBack: () -> Unit,
    onOpenDetail: (String) -> Unit,
    onOpenManage: () -> Unit,
    viewModel: StickerMarketViewModel = hiltViewModel(),
) {
    val state by viewModel.market.collectAsState()
    val installs by viewModel.installs.collectAsState()
    val repo = rememberStickerRepository()
    var keyword by remember { mutableStateOf(state.keyword) }
    var searchFocused by remember { mutableStateOf(false) }

    LaunchedEffect(state.keyword) { keyword = state.keyword }

    val filtered = state.selectedCategory.isNotEmpty() || state.keyword.isNotEmpty()
    val showSections = !filtered && state.sort == StickerSort.Recommend

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("表情市场", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.Rounded.ArrowBack, contentDescription = "返回") }
                },
                actions = {
                    IconButton(onClick = onOpenManage) { Icon(Icons.Rounded.Tune, contentDescription = "表情管理") }
                },
            )
        },
    ) { padding ->
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            contentPadding = padding,
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 搜索框
            item(span = { GridItemSpan(maxLineSpan) }) {
                OutlinedTextField(
                    value = keyword,
                    onValueChange = { keyword = it },
                    placeholder = { Text("搜索表情包") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    trailingIcon = {
                        if (keyword.isNotEmpty()) {
                            IconButton(onClick = { keyword = ""; viewModel.clearSearch() }) {
                                Icon(Icons.Rounded.Close, contentDescription = "清除")
                            }
                        }
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { viewModel.search(keyword) }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                        .onFocusChanged { searchFocused = it.isFocused },
                )
            }

            // 搜索历史
            if (searchFocused && keyword.isBlank() && state.searchHistory.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(Modifier.padding(horizontal = 12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("搜索历史", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                            TextButton(onClick = { viewModel.clearSearchHistory() }) { Text("清除") }
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(state.searchHistory) { kw ->
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                    modifier = Modifier.clickable { keyword = kw; viewModel.search(kw) },
                                ) {
                                    Text(kw, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                                }
                            }
                        }
                    }
                }
            }

            // 排序
            item(span = { GridItemSpan(maxLineSpan) }) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    StickerSort.entries.forEach { sort ->
                        FilterChip(
                            selected = state.sort == sort,
                            onClick = { viewModel.setSort(sort) },
                            label = { Text(sort.label) },
                        )
                    }
                }
            }

            // 分类导航（来自服务端）
            item(span = { GridItemSpan(maxLineSpan) }) {
                LazyRow(
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item {
                        FilterChip(
                            selected = state.selectedCategory.isEmpty(),
                            onClick = { viewModel.selectCategory("") },
                            label = { Text("全部") },
                        )
                    }
                    items(state.categories, key = { it.key }) { cat: StickerCategory ->
                        FilterChip(
                            selected = state.selectedCategory == cat.key,
                            onClick = { viewModel.selectCategory(cat.key) },
                            label = { Text("${stickerCategoryLabel(cat.key)}${if (cat.count > 0) " ${cat.count}" else ""}") },
                        )
                    }
                }
            }

            if (showSections) {
                sectionRow("官方精选", repo, state.featured, installs, onOpenDetail) { viewModel.install(it) }
                sectionRow("热门表情包", repo, state.hot, installs, onOpenDetail) { viewModel.install(it) }
                sectionRow("最新上架", repo, state.newest, installs, onOpenDetail) { viewModel.install(it) }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        "全部表情包${if (state.total > 0) "（${state.total}）" else ""}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    )
                }
            }

            when {
                state.loading -> item(span = { GridItemSpan(maxLineSpan) }) {
                    Box(Modifier.fillMaxWidth().height(180.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(modifier = Modifier.size(26.dp), strokeWidth = 2.dp)
                    }
                }

                state.error != null -> item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(
                        Modifier.fillMaxWidth().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(state.error ?: "加载失败", style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(8.dp))
                        TextButton(onClick = { viewModel.loadMarket() }) { Text("重试") }
                    }
                }

                state.packs.isEmpty() -> item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(
                        Modifier.fillMaxWidth().padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            if (state.keyword.isNotBlank() || state.selectedCategory.isNotEmpty()) "没有找到相关表情包" else "表情市场暂时没有内容",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        if (state.keyword.isNotBlank() || state.selectedCategory.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            TextButton(onClick = { viewModel.clearSearch(); viewModel.selectCategory("") }) { Text("查看全部") }
                        }
                    }
                }

                else -> {
                    items(state.packs, key = { it.packID }) { pack ->
                        StickerPackCard(
                            repo = repo,
                            pack = pack,
                            installState = installs[pack.packID] ?: PackInstallState.Idle,
                            onClick = { onOpenDetail(pack.packID) },
                            onInstall = { viewModel.install(pack.packID) },
                        )
                    }
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                            when {
                                state.loadingMore -> CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                                state.hasMore -> TextButton(onClick = { viewModel.loadMore() }) { Text("加载更多") }
                                else -> Text("已经到底了", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.grid.LazyGridScope.sectionRow(
    title: String,
    repo: StickerRepository,
    packs: List<StickerPack>,
    installs: Map<String, PackInstallState>,
    onOpenDetail: (String) -> Unit,
    onInstall: (String) -> Unit,
) {
    if (packs.isEmpty()) return
    item(span = { GridItemSpan(maxLineSpan) }) {
        Column {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 4.dp),
            )
            LazyRow(
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(packs, key = { "section-${title}-${it.packID}" }) { pack ->
                    StickerSectionCard(
                        repo = repo,
                        pack = pack,
                        installState = installs[pack.packID] ?: PackInstallState.Idle,
                        onClick = { onOpenDetail(pack.packID) },
                        onInstall = { onInstall(pack.packID) },
                    )
                }
            }
        }
    }
}

@Composable
private fun StickerSectionCard(
    repo: StickerRepository,
    pack: StickerPack,
    installState: PackInstallState,
    onClick: () -> Unit,
    onInstall: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        modifier = Modifier.width(128.dp).clickable(onClick = onClick),
    ) {
        Column(Modifier.padding(8.dp)) {
            Box(
                Modifier.fillMaxWidth().height(84.dp)
                    .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center,
            ) {
                StickerPackCover(repo, pack, Modifier.size(72.dp))
            }
            Spacer(Modifier.height(6.dp))
            Text(pack.name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${pack.stickerCount} 个表情",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
            Spacer(Modifier.height(4.dp))
            StickerInstallButton(pack, installState, onInstall, compact = true)
        }
    }
}

@Composable
private fun StickerPackCard(
    repo: StickerRepository,
    pack: StickerPack,
    installState: PackInstallState,
    onClick: () -> Unit,
    onInstall: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        modifier = Modifier.padding(horizontal = 0.dp).clickable(onClick = onClick),
    ) {
        Column(Modifier.padding(10.dp)) {
            Box(
                Modifier.fillMaxWidth().height(112.dp)
                    .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center,
            ) {
                StickerPackCover(repo, pack, Modifier.size(96.dp))
            }
            Spacer(Modifier.height(8.dp))
            Text(pack.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(
                    pack.author.ifBlank { null },
                    "${pack.stickerCount} 个".takeIf { pack.stickerCount > 0 },
                    if (pack.downloadCount > 0) "${pack.downloadCount} 次下载" else null,
                ).joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (pack.description.isNotBlank()) {
                Text(
                    pack.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Spacer(Modifier.height(6.dp))
            StickerInstallButton(pack, installState, onInstall, compact = false)
        }
    }
}

/** 安装按钮：未安装→安装；下载中→真实进度；已安装→已安装；失败→重试。 */
@Composable
fun StickerInstallButton(
    pack: StickerPack,
    state: PackInstallState,
    onInstall: () -> Unit,
    compact: Boolean,
) {
    when (state) {
        is PackInstallState.Downloading -> Column(Modifier.fillMaxWidth()) {
            LinearProgressIndicator(
                progress = { state.progress },
                modifier = Modifier.fillMaxWidth().height(4.dp),
            )
            Text(
                if (state.total > 0) "${state.stage} ${(state.progress * 100).toInt()}%" else state.stage,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.padding(top = 2.dp),
            )
        }

        is PackInstallState.Installed -> Text(
            "已安装",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
        )

        is PackInstallState.Failed -> Column {
            Text(
                state.message,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            TextButton(onClick = onInstall, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                Text("重试", style = MaterialTheme.typography.labelMedium)
            }
        }

        PackInstallState.Idle -> TextButton(
            onClick = onInstall,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp, vertical = 0.dp),
        ) {
            Text(if (compact) "安装" else "安装表情包", style = MaterialTheme.typography.labelLarge)
        }
    }
}