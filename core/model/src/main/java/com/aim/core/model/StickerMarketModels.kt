package com.aim.core.model

/** 服务端返回的表情分类（key 与 im_sticker_pack.category 一致，count 为该分类下已发布表情包数量）。 */
data class StickerCategory(
    val key: String,
    val count: Int = 0,
)

/** 表情市场列表的一页数据：分页、分类与总数全部来自服务端。 */
data class StickerCatalogPage(
    val packs: List<StickerPack> = emptyList(),
    val categories: List<StickerCategory> = emptyList(),
    val total: Int = 0,
    val page: Int = 1,
    val pageSize: Int = 20,
    val hasMore: Boolean = false,
)

/** 市场排序方式，wire 值与服务端 `/sticker/packs` 的 sort 参数一致。 */
enum class StickerSort(val wire: String, val label: String) {
    Recommend("recommend", "推荐"),
    Hot("hot", "热门"),
    New("new", "最新"),
}