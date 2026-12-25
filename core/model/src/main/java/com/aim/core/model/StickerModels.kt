package com.aim.core.model

import org.json.JSONArray
import org.json.JSONObject

/** Structured sticker payload shared with SDK Core / Server / iOS (CustomElem.Data JSON). */
data class StickerPayload(
    val customType: String = "sticker",
    val schema: Int = 1,
    val packID: String = "",
    val stickerID: String = "",
    val assetID: String = "",
    val format: String = "png",
    val thumbnail: String = "",
    val altText: String = "",
    val version: Int = 1,
    val url: String = "",
) {
    fun toJson(): JSONObject = JSONObject()
        .put("customType", customType)
        .put("schema", schema)
        .put("packID", packID)
        .put("stickerID", stickerID)
        .put("assetID", assetID)
        .put("format", format)
        .put("thumbnail", thumbnail)
        .put("altText", altText)
        .put("version", version)

    companion object {
        fun fromJson(obj: JSONObject): StickerPayload? {
            val type = obj.optString("customType")
            val assetID = obj.optString("assetID")
            val url = obj.optString("url")
            // Legacy minimal sticker: {customType:"sticker", url:"..."}
            if (type == "sticker" && assetID.isBlank() && url.isNotBlank()) {
                return StickerPayload(url = url, altText = obj.optString("altText").ifBlank { "表情" })
            }
            if (type != "sticker" && assetID.isBlank()) return null
            if (assetID.isBlank()) return null
            return StickerPayload(
                customType = "sticker",
                schema = obj.optInt("schema", 1),
                packID = obj.optString("packID"),
                stickerID = obj.optString("stickerID"),
                assetID = assetID,
                format = obj.optString("format", "png").ifBlank { "png" },
                thumbnail = obj.optString("thumbnail"),
                altText = obj.optString("altText").ifBlank { "表情" },
                version = obj.optInt("version", 1).coerceAtLeast(0),
                url = url,
            )
        }
    }
}

data class StickerAsset(
    val assetID: String,
    val packID: String = "",
    val stickerID: String = "",
    val altText: String = "表情",
    val format: String = "png",
    val thumbnail: String = "",
    val version: Int = 1,
    val width: Int = 0,
    val height: Int = 0,
    val frameCount: Int = 1,
    val durationMs: Long = 0,
    val size: Long = 0,
    val sha256: String = "",
    val source: String = "official",
) {
    val animated: Boolean get() = format == "gif" || format == "webp_animated"
    val isCustom: Boolean get() = source == "custom"

    /** Round-trips through [fromJson]; used by the on-device catalog snapshot for offline use. */
    fun toJson(): JSONObject = JSONObject()
        .put("assetID", assetID)
        .put("packID", packID)
        .put("stickerID", stickerID)
        .put("altText", altText)
        .put("format", format)
        .put("thumbnail", thumbnail)
        .put("version", version)
        .put("width", width)
        .put("height", height)
        .put("frameCount", frameCount)
        .put("durationMs", durationMs)
        .put("size", size)
        .put("sha256", sha256)
        .put("source", source)

    companion object {
        fun fromJson(o: JSONObject): StickerAsset = StickerAsset(
            assetID = o.optString("assetID"),
            packID = o.optString("packID"),
            stickerID = o.optString("stickerID"),
            altText = o.optString("altText").ifBlank { "表情" },
            format = o.optString("format", "png").ifBlank { "png" },
            thumbnail = o.optString("thumbnail"),
            version = o.optInt("version", 1),
            width = o.optInt("width"),
            height = o.optInt("height"),
            frameCount = o.optInt("frameCount", 1),
            durationMs = o.optLong("durationMs"),
            size = o.optLong("size"),
            sha256 = o.optString("sha256"),
            source = o.optString("source", "official").ifBlank { "official" },
        )
    }
}

data class StickerPack(
    val packID: String,
    val name: String,
    val description: String = "",
    val category: String = "",
    val coverAssetID: String = "",
    val version: Int = 1,
    val author: String = "",
    val sourceURL: String = "",
    val license: String = "",
    val attribution: String = "",
    val licenseNotes: String = "",
    val commercialUse: Boolean = false,
    val modificationAllowed: Boolean = false,
    val redistributionAllowed: Boolean = false,
    val downloadSize: Long = 0,
    val stickerCount: Int = 0,
    val createdAt: String = "",
    val updatedAt: String = "",
    val installed: Boolean = false,
    val sortOrder: Int = 0,
    /** 市场运营字段：官方精选标记（服务端 im_sticker_pack.featured）。 */
    val featured: Boolean = false,
    /** 真实下载量（服务端首次安装累加，用于「热门」展示）。 */
    val downloadCount: Long = 0,
    /** 本用户安装时间（ISO8601，未安装为空）。 */
    val installedAt: String = "",
    val stickers: List<StickerAsset> = emptyList(),
) {
    fun toJson(): JSONObject {
        val stickersArr = JSONArray()
        stickers.forEach { stickersArr.put(it.toJson()) }
        return JSONObject()
            .put("packID", packID)
            .put("name", name)
            .put("description", description)
            .put("category", category)
            .put("coverAssetID", coverAssetID)
            .put("version", version)
            .put("author", author)
            .put("sourceURL", sourceURL)
            .put("license", license)
            .put("attribution", attribution)
            .put("licenseNotes", licenseNotes)
            .put("commercialUse", commercialUse)
            .put("modificationAllowed", modificationAllowed)
            .put("redistributionAllowed", redistributionAllowed)
            .put("downloadSize", downloadSize)
            .put("stickerCount", stickerCount)
            .put("createdAt", createdAt)
            .put("updatedAt", updatedAt)
            .put("installed", installed)
            .put("sortOrder", sortOrder)
            .put("featured", featured)
            .put("downloadCount", downloadCount)
            .put("installedAt", installedAt)
            .put("stickers", stickersArr)
    }

    companion object {
        fun fromJson(o: JSONObject): StickerPack = StickerPack(
            packID = o.optString("packID"),
            name = o.optString("name").ifBlank { o.optString("packID") },
            description = o.optString("description"),
            category = o.optString("category"),
            coverAssetID = o.optString("coverAssetID"),
            version = o.optInt("version", 1),
            author = o.optString("author"),
            sourceURL = o.optString("sourceURL"),
            license = o.optString("license"),
            attribution = o.optString("attribution"),
            licenseNotes = o.optString("licenseNotes"),
            commercialUse = o.optBoolean("commercialUse"),
            modificationAllowed = o.optBoolean("modificationAllowed"),
            redistributionAllowed = o.optBoolean("redistributionAllowed"),
            downloadSize = o.optLong("downloadSize"),
            stickerCount = o.optInt("stickerCount"),
            createdAt = o.optString("createdAt"),
            updatedAt = o.optString("updatedAt"),
            installed = o.optBoolean("installed"),
            sortOrder = o.optInt("sortOrder"),
            featured = o.optBoolean("featured"),
            downloadCount = o.optLong("downloadCount"),
            installedAt = o.optString("installedAt"),
            stickers = o.optJSONArray("stickers")?.let { arr ->
                (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let(StickerAsset::fromJson) }
            }.orEmpty(),
        )
    }
}

data class StickerFavorite(
    val asset: StickerAsset,
    val createdAt: String = "",
) {
    fun toJson(): JSONObject = asset.toJson().put("createdAt", createdAt)

    companion object {
        fun fromJson(o: JSONObject): StickerFavorite? {
            val asset = StickerAsset.fromJson(o).takeIf { it.assetID.isNotBlank() } ?: return null
            return StickerFavorite(asset, o.optString("createdAt"))
        }
    }
}

data class StickerRecent(
    val asset: StickerAsset,
    val usedAt: String = "",
    val useCount: Int = 1,
) {
    fun toJson(): JSONObject = asset.toJson().put("usedAt", usedAt).put("useCount", useCount)

    companion object {
        fun fromJson(o: JSONObject): StickerRecent? {
            val asset = StickerAsset.fromJson(o).takeIf { it.assetID.isNotBlank() } ?: return null
            return StickerRecent(asset, o.optString("usedAt"), o.optInt("useCount", 1))
        }
    }
}