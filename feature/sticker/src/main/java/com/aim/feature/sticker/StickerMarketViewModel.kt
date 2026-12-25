package com.aim.feature.sticker

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aim.core.model.StickerCategory
import com.aim.core.model.StickerFavorite
import com.aim.core.model.StickerPack
import com.aim.core.model.StickerRecent
import com.aim.core.model.StickerSort
import com.aim.core.sdk.StickerRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** 单个表情包的安装状态（真实进度，不做假动画）。 */
sealed interface PackInstallState {
    data object Idle : PackInstallState
    data class Downloading(val done: Int, val total: Int, val stage: String) : PackInstallState {
        val progress: Float get() = if (total <= 0) 0f else done.toFloat() / total
    }
    data object Installed : PackInstallState
    data class Failed(val message: String) : PackInstallState
}

data class StickerMarketState(
    val loading: Boolean = true,
    val loadingMore: Boolean = false,
    val error: String? = null,
    val packs: List<StickerPack> = emptyList(),
    val categories: List<StickerCategory> = emptyList(),
    val selectedCategory: String = "",
    val keyword: String = "",
    val sort: StickerSort = StickerSort.Recommend,
    val total: Int = 0,
    val page: Int = 1,
    val hasMore: Boolean = false,
    val searchHistory: List<String> = emptyList(),
    /** 首页三个分区（官方精选 / 热门 / 最新），各自按对应排序实时请求。 */
    val featured: List<StickerPack> = emptyList(),
    val hot: List<StickerPack> = emptyList(),
    val newest: List<StickerPack> = emptyList(),
    val sectionsLoaded: Boolean = false,
)

data class StickerDetailState(
    val loading: Boolean = true,
    val pack: StickerPack? = null,
    val error: String? = null,
)

data class StickerManageState(
    val loading: Boolean = true,
    val installed: List<StickerPack> = emptyList(),
    val favorites: List<StickerFavorite> = emptyList(),
    val recents: List<StickerRecent> = emptyList(),
    val cacheBytes: Long = 0L,
    val packBytes: Map<String, Long> = emptyMap(),
    val error: String? = null,
    val message: String? = null,
)

/**
 * 表情市场 / 详情 / 管理三页共用的状态持有者。
 *
 * 数据全部来自 AIM Server 的 sticker 接口与本地真实缓存目录：
 * 分类、总数、排序都由服务端给出，安装进度来自逐张下载的真实回调。
 */
@HiltViewModel
class StickerMarketViewModel @Inject constructor(
    private val repo: StickerRepository,
    @ApplicationContext private val context: Context,
) : ViewModel() {

    private val _market = MutableStateFlow(StickerMarketState())
    val market: StateFlow<StickerMarketState> = _market.asStateFlow()

    private val _detail = MutableStateFlow(StickerDetailState())
    val detail: StateFlow<StickerDetailState> = _detail.asStateFlow()

    private val _manage = MutableStateFlow(StickerManageState())
    val manage: StateFlow<StickerManageState> = _manage.asStateFlow()

    private val _installs = MutableStateFlow<Map<String, PackInstallState>>(emptyMap())
    val installs: StateFlow<Map<String, PackInstallState>> = _installs.asStateFlow()

    private val prefs = context.getSharedPreferences("aim_sticker_market", Context.MODE_PRIVATE)

    init {
        _market.value = _market.value.copy(searchHistory = loadSearchHistory())
        loadMarket()
    }

    // ------------------------------------------------------------------ 市场 --

    fun loadMarket() {
        val s = _market.value
        _market.value = s.copy(loading = true, error = null)
        viewModelScope.launch {
            runCatching {
                repo.marketPacks(
                    category = s.selectedCategory,
                    keyword = s.keyword,
                    sort = s.sort,
                    page = 1,
                )
            }.onSuccess { page ->
                _market.value = _market.value.copy(
                    loading = false,
                    loadingMore = false,
                    error = null,
                    packs = page.packs,
                    categories = page.categories,
                    total = page.total,
                    page = page.page,
                    hasMore = page.hasMore,
                )
                // 无任何筛选时补拉三个首页分区；有筛选时分区不展示，避免无谓请求。
                val cur = _market.value
                if (cur.selectedCategory.isEmpty() && cur.keyword.isEmpty() && cur.sort == StickerSort.Recommend && cur.page == 1) {
                    loadSections()
                }
            }.onFailure { e ->
                _market.value = _market.value.copy(loading = false, error = friendly(e))
            }
        }
    }

    /** 官方精选 / 热门 / 最新三个分区，各自走服务端排序（真实下载量与上架时间）。 */
    private fun loadSections() {
        viewModelScope.launch {
            val featured = runCatching { repo.marketPacks(sort = StickerSort.Recommend, pageSize = SECTION_SIZE) }.getOrNull()
            val hot = runCatching { repo.marketPacks(sort = StickerSort.Hot, pageSize = SECTION_SIZE) }.getOrNull()
            val newest = runCatching { repo.marketPacks(sort = StickerSort.New, pageSize = SECTION_SIZE) }.getOrNull()
            _market.value = _market.value.copy(
                featured = featured?.packs?.filter { it.featured }.orEmpty().ifEmpty { featured?.packs.orEmpty() },
                hot = hot?.packs.orEmpty(),
                newest = newest?.packs.orEmpty(),
                sectionsLoaded = true,
            )
        }
    }

    fun loadMore() {
        val s = _market.value
        if (s.loading || s.loadingMore || !s.hasMore) return
        _market.value = s.copy(loadingMore = true)
        viewModelScope.launch {
            runCatching {
                repo.marketPacks(
                    category = s.selectedCategory,
                    keyword = s.keyword,
                    sort = s.sort,
                    page = s.page + 1,
                )
            }.onSuccess { page ->
                val cur = _market.value
                val merged = (cur.packs + page.packs).distinctBy { it.packID }
                _market.value = cur.copy(
                    loadingMore = false,
                    packs = merged,
                    page = page.page,
                    hasMore = page.hasMore,
                    total = page.total,
                    categories = if (page.categories.isEmpty()) cur.categories else page.categories,
                )
            }.onFailure { e ->
                _market.value = _market.value.copy(loadingMore = false, error = friendly(e))
            }
        }
    }

    fun selectCategory(key: String) {
        if (_market.value.selectedCategory == key) return
        _market.value = _market.value.copy(selectedCategory = key, packs = emptyList(), page = 1)
        loadMarket()
    }

    fun setSort(sort: StickerSort) {
        if (_market.value.sort == sort) return
        _market.value = _market.value.copy(sort = sort, packs = emptyList(), page = 1)
        loadMarket()
    }

    fun search(keyword: String) {
        val kw = keyword.trim()
        _market.value = _market.value.copy(keyword = kw, packs = emptyList(), page = 1)
        if (kw.isNotBlank()) {
            val history = buildList {
                add(kw)
                addAll(loadSearchHistory().filter { it != kw })
            }.take(MAX_SEARCH_HISTORY)
            saveSearchHistory(history)
            _market.value = _market.value.copy(searchHistory = history)
        }
        loadMarket()
    }

    fun clearSearch() {
        _market.value = _market.value.copy(keyword = "", packs = emptyList(), page = 1)
        loadMarket()
    }

    fun clearSearchHistory() {
        saveSearchHistory(emptyList())
        _market.value = _market.value.copy(searchHistory = emptyList())
    }

    // ------------------------------------------------------------------ 详情 --

    fun openDetail(packID: String) {
        _detail.value = StickerDetailState(loading = true)
        viewModelScope.launch {
            runCatching { repo.packDetail(packID) }
                .onSuccess { pack ->
                    _detail.value = if (pack == null) {
                        StickerDetailState(loading = false, error = "表情包不存在或已下架")
                    } else {
                        StickerDetailState(loading = false, pack = pack)
                    }
                }
                .onFailure { e -> _detail.value = StickerDetailState(loading = false, error = friendly(e)) }
        }
    }

    /** 安装 = 服务端写入安装关系 -> 拉取完整表情列表 -> 逐张下载并校验 -> 完成。 */
    fun install(packID: String) {
        if (_installs.value[packID] is PackInstallState.Downloading) return
        updateInstall(packID, PackInstallState.Downloading(0, 0, "准备下载"))
        viewModelScope.launch {
            try {
                repo.addPack(packID)
                updateInstall(packID, PackInstallState.Downloading(0, 0, "获取表情列表"))
                val pack = repo.packDetail(packID)
                    ?: throw IllegalStateException("服务端未返回表情包详情")
                val total = pack.stickers.count { it.assetID.isNotBlank() }
                updateInstall(packID, PackInstallState.Downloading(0, total, "下载中"))
                val fetched = repo.ensurePackDownloaded(pack) { done, size ->
                    updateInstall(packID, PackInstallState.Downloading(done, size, "下载中"))
                }
                if (total > 0 && fetched == 0) {
                    throw IllegalStateException("表情资源下载失败，请检查网络后重试")
                }
                updateInstall(packID, PackInstallState.Installed)
                markInstalledInLists(packID)
            } catch (e: Throwable) {
                updateInstall(packID, PackInstallState.Failed(friendly(e)))
            }
        }
    }

    fun uninstall(packID: String) {
        viewModelScope.launch {
            runCatching {
                val pack = repo.packDetail(packID)
                repo.removePack(packID)
                // 只清本地缓存，官方资源与历史消息引用保持有效；历史消息重新打开时会按 assetID 重新下载。
                if (pack != null) repo.clearPackCache(pack)
            }.onSuccess {
                updateInstall(packID, PackInstallState.Idle)
                markUninstalledInLists(packID)
                loadManage()
            }.onFailure { e ->
                _manage.value = _manage.value.copy(message = "卸载失败：${friendly(e)}")
            }
        }
    }

    // ------------------------------------------------------------------ 管理 --

    fun loadManage() {
        _manage.value = _manage.value.copy(loading = true, error = null)
        viewModelScope.launch {
            runCatching {
                val installed = repo.installedPacks()
                val favorites = repo.favorites()
                val recents = repo.recent()
                val cache = repo.cacheUsageBytes()
                val perPack = installed.associate { it.packID to repo.packCacheBytes(it) }
                Triple(installed, favorites, recents) to (cache to perPack)
            }.onSuccess { (lists, cache) ->
                val (installed, favorites, recents) = lists
                _manage.value = StickerManageState(
                    loading = false,
                    installed = installed,
                    favorites = favorites,
                    recents = recents,
                    cacheBytes = cache.first,
                    packBytes = cache.second,
                )
                _installs.value = _installs.value + installed.associate { it.packID to PackInstallState.Installed }
            }.onFailure { e ->
                _manage.value = _manage.value.copy(loading = false, error = friendly(e))
            }
        }
    }

    /** 上下移动 / 拖拽过程中的本地顺序调整：只改界面，等用户松手再由 [commitPackOrder] 提交。 */
    fun previewMovePack(from: Int, to: Int) {
        val list = _manage.value.installed.toMutableList()
        if (from !in list.indices || to !in list.indices || from == to) return
        val moved = list.removeAt(from)
        list.add(to, moved)
        _manage.value = _manage.value.copy(installed = list)
    }

    /** 把当前顺序提交服务端；聊天面板按同一顺序展示。失败会回滚并提示。 */
    fun commitPackOrder() {
        val ids = _manage.value.installed.map { it.packID }
        if (ids.isEmpty()) return
        viewModelScope.launch {
            runCatching { repo.reorderPacks(ids) }
                .onFailure { e ->
                    _manage.value = _manage.value.copy(message = "排序未保存：${friendly(e)}")
                    loadManage()
                }
        }
    }

    /** 按钮式移动（无障碍场景）：立刻提交。 */
    fun movePack(from: Int, to: Int) {
        previewMovePack(from, to)
        commitPackOrder()
    }

    fun toggleFavorite(pack: StickerPack, assetID: String) {
        val asset = pack.stickers.firstOrNull { it.assetID == assetID } ?: return
        viewModelScope.launch {
            val exists = _manage.value.favorites.any { it.asset.assetID == assetID }
            runCatching {
                if (exists) repo.removeFavorite(assetID) else repo.addFavorite(asset)
            }.onSuccess { loadManage() }
                .onFailure { e -> _manage.value = _manage.value.copy(message = "收藏失败：${friendly(e)}") }
        }
    }

    /** 直接从收藏列表取消收藏（无需停留在表情包详情）。 */
    fun removeFavorite(assetID: String) {
        viewModelScope.launch {
            runCatching { repo.removeFavorite(assetID) }
                .onSuccess { loadManage() }
                .onFailure { e -> _manage.value = _manage.value.copy(message = "取消收藏失败：${friendly(e)}") }
        }
    }

    fun clearPackCache(packID: String) {
        viewModelScope.launch {
            val pack = _manage.value.installed.firstOrNull { it.packID == packID } ?: return@launch
            runCatching { repo.clearPackCache(pack) }
                .onSuccess { loadManage() }
                .onFailure { e -> _manage.value = _manage.value.copy(message = "清理失败：${friendly(e)}") }
        }
    }

    fun clearAllCache() {
        viewModelScope.launch {
            runCatching { repo.clearCache() }
                .onSuccess { loadManage() }
                .onFailure { e -> _manage.value = _manage.value.copy(message = "清理失败：${friendly(e)}") }
        }
    }

    fun consumeMessage() {
        _manage.value = _manage.value.copy(message = null)
    }

    // ------------------------------------------------------------------ 内部 --

    private fun updateInstall(packID: String, state: PackInstallState) {
        _installs.value = _installs.value + (packID to state)
    }

    private fun markInstalledInLists(packID: String) {
        _market.value = _market.value.copy(
            packs = _market.value.packs.map { if (it.packID == packID) it.copy(installed = true) else it },
        )
        _detail.value = _detail.value.copy(
            pack = _detail.value.pack?.let { if (it.packID == packID) it.copy(installed = true) else it },
        )
    }

    private fun markUninstalledInLists(packID: String) {
        _market.value = _market.value.copy(
            packs = _market.value.packs.map { if (it.packID == packID) it.copy(installed = false) else it },
        )
        _detail.value = _detail.value.copy(
            pack = _detail.value.pack?.let { if (it.packID == packID) it.copy(installed = false) else it },
        )
    }

    private fun loadSearchHistory(): List<String> {
        val raw = prefs.getString(KEY_SEARCH_HISTORY, "").orEmpty()
        return raw.split('\n').map { it.trim() }.filter { it.isNotEmpty() }.take(MAX_SEARCH_HISTORY)
    }

    private fun saveSearchHistory(list: List<String>) {
        prefs.edit().putString(KEY_SEARCH_HISTORY, list.take(MAX_SEARCH_HISTORY).joinToString("\n")).apply()
    }

    private fun friendly(e: Throwable): String {
        val msg = e.message.orEmpty()
        return msg.ifBlank { "操作失败，请稍后重试" }
    }

    private companion object {
        const val KEY_SEARCH_HISTORY = "search_history"
        const val MAX_SEARCH_HISTORY = 10
        const val SECTION_SIZE = 6
    }
}