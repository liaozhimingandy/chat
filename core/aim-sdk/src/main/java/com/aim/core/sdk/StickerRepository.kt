package com.aim.core.sdk

import android.content.Context
import com.aim.core.common.AimError
import com.aim.core.common.AimTls
import com.aim.core.model.StickerAsset
import com.aim.core.model.StickerCatalogPage
import com.aim.core.model.StickerCategory
import com.aim.core.model.StickerFavorite
import com.aim.core.model.StickerPack
import com.aim.core.model.StickerRecent
import com.aim.core.model.StickerSort
import com.aim.core.storage.SettingsStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Real network-backed Sticker catalog + per-account file cache.
 *
 * - Metadata/favorites/recent come from AIM Server `/sticker/...` APIs authenticated by the AIM token.
 * - Official artwork is resolved by stable assetID -> short-lived signed URL -> cached bytes.
 * - Cache layout: `filesDir/sticker_cache/<accountHash>/` (account isolated, 50 MiB LRU, clearable).
 * - No mock data, no fake success: every error is surfaced to callers.
 */
@Singleton
class StickerRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val auth: AuthRepository,
    private val settings: SettingsStore,
) {
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    private val client: OkHttpClient by lazy {
        val material = AimTls.material(context)
        OkHttpClient.Builder()
            .sslSocketFactory(material.socketFactory, material.trustManager)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    private data class SignedUrl(val url: String, val expiresAtMs: Long)
    private val urlCache = ConcurrentHashMap<String, SignedUrl>()

    /** Installed packs whose artwork must survive LRU eviction (offline availability). */
    @Volatile
    private var pinnedPacks: List<StickerPack> = emptyList()

    private fun requireSession(): Pair<String, String> {
        val signed = auth.state.value as? SessionState.SignedIn
            ?: throw AimError(AimError.AUTH, "未登录，无法使用表情包", "sticker")
        val token = signed.session.token
        if (token.isBlank()) throw AimError(AimError.AUTH, "登录态缺失", "sticker")
        return signed.session.userID.ifBlank { "anonymous" } to token
    }

    private suspend fun apiBase(): String = settings.serverConfigOnce().apiUrl.trimEnd('/')

    private fun absoluteUrl(base: String, raw: String): String {
        val u = raw.trim()
        if (u.isBlank()) return ""
        if (u.startsWith("http://", true) || u.startsWith("https://", true)) return u
        if (u.startsWith("/")) return base + u
        return "$base/$u"
    }

    private suspend fun post(path: String, body: JSONObject = JSONObject()): JSONObject = withContext(Dispatchers.IO) {
        val (_, token) = requireSession()
        val base = apiBase()
        val url = base + path
        val builder = Request.Builder().url(url)
            .header("operationID", UUID.randomUUID().toString())
            .header("Authorization", "Bearer $token")
            .header("token", token)
            .post(body.toString().toRequestBody(jsonType))
        try {
            client.newCall(builder.build()).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw AimError(AimError.NETWORK, "表情服务返回 HTTP ${resp.code}", "sticker", resp.code >= 500)
                }
                val env = runCatching { JSONObject(text) }.getOrElse { throw AimError(0, "表情服务返回非 JSON", "decode") }
                val code = env.optInt("errCode", 0)
                if (code != 0) {
                    val msg = env.optString("errMsg").ifBlank { "表情服务请求失败" }
                    val dlt = env.optString("errDlt")
                    throw AimError(code, if (dlt.isNotBlank() && (msg.isBlank() || msg.contains("参数错误"))) dlt else msg, "sticker")
                }
                env.optJSONObject("data") ?: JSONObject()
            }
        } catch (e: AimError) {
            throw e
        } catch (e: IOException) {
            throw AimError(AimError.NETWORK, "表情服务暂不可用：${e.message ?: "网络异常"}", "network", true)
        }
    }

    suspend fun listPacks(category: String = ""): List<StickerPack> {
        val data = post("/sticker/packs", JSONObject().put("category", category))
        return parsePacks(data.optJSONArray("packs"))
    }

    /**
     * 表情市场列表：分类 / 关键词 / 推荐·热门·最新 / 服务端分页。
     * 分类导航与总数都由服务端返回，客户端不再维护自己的分类表。
     */
    suspend fun marketPacks(
        category: String = "",
        keyword: String = "",
        sort: StickerSort = StickerSort.Recommend,
        page: Int = 1,
        pageSize: Int = 20,
    ): StickerCatalogPage {
        val body = JSONObject()
            .put("category", category)
            .put("keyword", keyword)
            .put("sort", sort.wire)
            .put("page", page)
            .put("pageSize", pageSize)
        val data = post("/sticker/packs", body)
        val categories = buildList {
            data.optJSONArray("categoryCounts")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val key = o.optString("key")
                    if (key.isNotBlank()) add(StickerCategory(key, o.optInt("count")))
                }
            }
            if (isEmpty()) {
                data.optJSONArray("categories")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val key = arr.optString(i)
                        if (key.isNotBlank()) add(StickerCategory(key))
                    }
                }
            }
        }
        return StickerCatalogPage(
            packs = parsePacks(data.optJSONArray("packs")),
            categories = categories,
            total = data.optInt("total"),
            page = data.optInt("page", page),
            pageSize = data.optInt("pageSize", pageSize),
            hasMore = data.optBoolean("hasMore"),
        )
    }

    suspend fun installedPacks(): List<StickerPack> {
        val data = post("/sticker/user/packs")
        return parsePacks(data.optJSONArray("packs"))
    }

    suspend fun packDetail(packID: String): StickerPack? {
        val data = post("/sticker/pack/detail", JSONObject().put("packID", packID))
        return data.optJSONObject("pack")?.let(StickerPack::fromJson)
    }

    suspend fun addPack(packID: String): StickerPack? {
        val data = post("/sticker/user/add_pack", JSONObject().put("packID", packID))
        return data.optJSONObject("pack")?.let(StickerPack::fromJson)
    }

    suspend fun removePack(packID: String) {
        post("/sticker/user/remove_pack", JSONObject().put("packID", packID))
    }

    suspend fun reorderPacks(packIDs: List<String>) {
        post("/sticker/user/reorder_packs", JSONObject().put("packIDs", JSONArray(packIDs)))
    }

    suspend fun favorites(): List<StickerFavorite> {
        val data = post("/sticker/favorites")
        val arr = data.optJSONArray("favorites") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let(StickerFavorite::fromJson) }
    }

    suspend fun addFavorite(asset: StickerAsset): StickerAsset {
        val data = post(
            "/sticker/favorite/add",
            JSONObject()
                .put("assetID", asset.assetID)
                .put("packID", asset.packID)
                .put("stickerID", asset.stickerID),
        )
        return data.optJSONObject("asset")?.let(StickerAsset::fromJson) ?: asset
    }

    suspend fun removeFavorite(assetID: String) {
        post("/sticker/favorite/remove", JSONObject().put("assetID", assetID))
    }

    suspend fun recent(): List<StickerRecent> {
        val data = post("/sticker/recent")
        val arr = data.optJSONArray("recent") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let(StickerRecent::fromJson) }
    }

    suspend fun reportRecent(asset: StickerAsset) {
        post(
            "/sticker/recent/report",
            JSONObject()
                .put("assetID", asset.assetID)
                .put("packID", asset.packID)
                .put("stickerID", asset.stickerID),
        )
    }

    suspend fun createCustomAsset(
        url: String,
        format: String,
        altText: String,
        width: Int = 0,
        height: Int = 0,
        size: Long = 0,
        sha256: String = "",
        sourceType: String = "chat_image",
    ): StickerAsset {
        val data = post(
            "/sticker/custom/create",
            JSONObject()
                .put("url", url)
                .put("format", format)
                .put("altText", altText)
                .put("width", width)
                .put("height", height)
                .put("size", size)
                .put("sha256", sha256)
                .put("sourceType", sourceType),
        )
        val asset = data.optJSONObject("asset")?.let(StickerAsset::fromJson)
            ?: throw AimError(0, "创建自定义表情失败：服务端未返回资源信息", "sticker")
        if (asset.assetID.isBlank()) throw AimError(0, "创建自定义表情失败：资源 ID 为空", "sticker")
        return asset
    }

    private fun parsePacks(arr: JSONArray?): List<StickerPack> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let(StickerPack::fromJson) }
            .filter { it.packID.isNotBlank() }
            .sortedBy { it.sortOrder }
    }

    // ---------------------------------------------------------------------
    // Asset resolution + account-isolated cache
    // ---------------------------------------------------------------------

    suspend fun resolveAssetURL(assetID: String, thumbnail: Boolean): String = withContext(Dispatchers.IO) {
        if (assetID.isBlank()) return@withContext ""
        val key = "$assetID|$thumbnail"
        val now = System.currentTimeMillis()
        urlCache[key]?.takeIf { it.expiresAtMs > now }?.let { return@withContext it.url }
        val data = post("/sticker/asset_url", JSONObject().put("assetID", assetID).put("thumbnail", thumbnail))
        val raw = data.optString("url")
        if (raw.isBlank()) {
            if (data.optString("status") == "unavailable") {
                throw AimError(404, "表情资源已失效", "sticker")
            }
            throw AimError(0, "表情资源地址为空", "sticker")
        }
        val base = apiBase()
        val url = absoluteUrl(base, raw)
        val ttl = data.optLong("expiresIn", 900).coerceAtLeast(60) * 1000L
        urlCache[key] = SignedUrl(url, now + ttl - 60_000L)
        url
    }

    private fun accountCacheDir(): Pair<String, File> {
        val (uid, _) = requireSession()
        val hash = MessageDigest.getInstance("SHA-256").digest(uid.toByteArray())
            .joinToString("") { "%02x".format(it) }.take(24)
        val dir = File(File(context.filesDir, "sticker_cache"), hash).apply { mkdirs() }
        return uid to dir
    }

    private fun safeName(assetID: String): String {
        val lower = assetID.lowercase()
        return lower.replace(Regex("[^a-z0-9._-]"), "_").take(120).ifBlank { "sticker" }
    }

    private fun extension(format: String, thumbnail: Boolean): String = when {
        thumbnail -> "png"
        format == "gif" -> "gif"
        format == "webp" || format == "webp_animated" -> "webp"
        else -> "png"
    }

    private fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * Returns a local cached file for the asset. A locally present copy always wins (offline-ready);
     * it is only re-downloaded when [forceRefresh] is set or the SHA-256 check fails while online.
     * Thumbnail is preferred for grids; original is downloaded on demand for sending or display.
     */
    suspend fun cachedAsset(
        assetID: String,
        format: String,
        thumbnail: Boolean = false,
        expectedSha256: String = "",
        forceRefresh: Boolean = false,
    ): File = withContext(Dispatchers.IO) {
        val (_, dir) = accountCacheDir()
        val suffix = if (thumbnail) "_thumb" else ""
        val target = File(dir, "${safeName(assetID)}$suffix.${extension(format, thumbnail)}")
        val existing = target.takeIf { it.exists() && it.length() > 0 }
        if (!forceRefresh && existing != null &&
            (expectedSha256.isBlank() || thumbnail || sha256(existing).equals(expectedSha256, ignoreCase = true))
        ) {
            existing.setLastModified(System.currentTimeMillis())
            return@withContext existing
        }
        val url = resolveAssetURL(assetID, thumbnail)
        var lastError: Throwable? = null
        repeat(3) { attempt ->
            try {
                val request = Request.Builder().url(url).get().build()
                client.newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
                    val body = resp.body ?: throw IOException("empty body")
                    val part = File(dir, ".${target.name}.part")
                    body.byteStream().use { input -> FileOutputStream(part).use { out -> input.copyTo(out) } }
                    if (part.length() <= 0L) {
                        part.delete()
                        throw IOException("empty sticker file")
                    }
                    if (!thumbnail && expectedSha256.isNotBlank() && !sha256(part).equals(expectedSha256, ignoreCase = true)) {
                        part.delete()
                        throw IOException("sticker checksum mismatch")
                    }
                    if (target.exists()) target.delete()
                    if (!part.renameTo(target)) {
                        part.copyTo(target, overwrite = true)
                        part.delete()
                    }
                    target.setLastModified(System.currentTimeMillis())
                    trimCache(dir)
                    return@withContext target
                }
            } catch (t: Throwable) {
                lastError = t
                urlCache.remove("$assetID|$thumbnail")
            }
        }
        // Offline / server hiccup: a stale-but-readable local copy beats an empty bubble.
        if (existing != null) {
            existing.setLastModified(System.currentTimeMillis())
            return@withContext existing
        }
        throw AimError(AimError.NETWORK, "表情下载失败：${lastError?.message ?: "请稍后重试"}", "sticker", true)
    }

    /** Used when converting a chat image into a personal sticker; returns a temp file for SDK upload. */
    suspend fun downloadRaw(url: String, fileName: String): File = withContext(Dispatchers.IO) {
        val (_, token) = requireSession()
        val base = apiBase()
        val absolute = absoluteUrl(base, url)
        if (absolute.isBlank()) throw AimError(1001, "图片地址为空", "sticker")
        val dir = File(context.cacheDir, "sticker_image").apply { mkdirs() }
        val safe = safeName(fileName.ifBlank { "image.png" }).let {
            if (it.contains('.')) it else "$it.png"
        }
        val target = File(dir, "${System.nanoTime()}_$safe")
        var last: Throwable? = null
        repeat(2) {
            try {
                val req = Request.Builder().url(absolute).header("Authorization", "Bearer $token").header("token", token).get().build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
                    val body = resp.body ?: throw IOException("empty body")
                    body.byteStream().use { input -> FileOutputStream(target).use { out -> input.copyTo(out) } }
                    if (target.length() <= 0L) throw IOException("empty image")
                    return@withContext target
                }
            } catch (t: Throwable) {
                last = t
                target.delete()
            }
        }
        throw AimError(AimError.NETWORK, "图片下载失败：${last?.message ?: "请稍后重试"}", "sticker", true)
    }

    /** Keeps cache bounded (256 MiB) by evicting least-recently-used files, never pinned pack assets. */
    private fun trimCache(dir: File, maxBytes: Long = 256L * 1024L * 1024L) {
        val files = dir.listFiles()?.filter { it.isFile && !it.name.endsWith(".part") } ?: return
        var total = files.sumOf { it.length() }
        if (total <= maxBytes) return
        val pinned = pinnedFileNames()
        files.sortedBy { it.lastModified() }.forEach { f ->
            if (total > maxBytes && f.name !in pinned) {
                val len = f.length()
                if (f.delete()) total -= len
            }
        }
    }

    /** Files belonging to installed packs are kept on device so the drawer works offline. */
    private fun pinnedFileNames(): Set<String> {
        val pinned = HashSet<String>()
        pinnedPacks.forEach { pack ->
            pack.stickers.forEach { a -> pinned += "${safeName(a.assetID)}.${extension(a.format, thumbnail = false)}" }
            if (pack.coverAssetID.isNotBlank()) pinned += "${safeName(pack.coverAssetID)}_thumb.png"
        }
        return pinned
    }

    suspend fun cacheUsageBytes(): Long = withContext(Dispatchers.IO) {
        val (_, dir) = accountCacheDir()
        dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    /** Clears only the current account's sticker cache. */
    suspend fun clearCache() = withContext(Dispatchers.IO) {
        val (_, dir) = accountCacheDir()
        dir.listFiles()?.forEach { it.deleteRecursively() }
        urlCache.clear()
        pinnedPacks = emptyList()
    }

    // ---------------------------------------------------------------------
    // Offline catalog snapshot + pack pre-download
    // ---------------------------------------------------------------------

    /** Last successful catalog/user state, persisted per account so the drawer works with no network. */
    data class StickerSnapshot(
        val catalog: List<StickerPack> = emptyList(),
        val installed: List<StickerPack> = emptyList(),
        val favorites: List<StickerFavorite> = emptyList(),
        val recents: List<StickerRecent> = emptyList(),
        val savedAtMs: Long = 0L,
    )

    private fun snapshotFile(): File = File(accountCacheDir().second, "catalog.json")

    private fun packsJson(list: List<StickerPack>): JSONArray {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        return arr
    }

    private fun objectsJson(list: List<org.json.JSONObject>): JSONArray {
        val arr = JSONArray()
        list.forEach { arr.put(it) }
        return arr
    }

    /**
     * Persists the catalog + installed packs + favorites + recents. Written atomically so a killed
     * process never leaves a half file behind. Also remembers installed packs for cache pinning.
     */
    suspend fun saveSnapshot(snapshot: StickerSnapshot) = withContext(Dispatchers.IO) {
        pinnedPacks = snapshot.installed
        runCatching {
            val obj = JSONObject()
                .put("schema", 1)
                .put("savedAt", System.currentTimeMillis())
                .put("catalog", packsJson(snapshot.catalog))
                .put("installed", packsJson(snapshot.installed))
                .put("favorites", objectsJson(snapshot.favorites.map { it.toJson() }))
                .put("recents", objectsJson(snapshot.recents.map { it.toJson() }))
            val target = snapshotFile()
            val tmp = File(target.parentFile, "${target.name}.tmp")
            FileOutputStream(tmp).use { out -> out.write(obj.toString().toByteArray()) }
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        }
        Unit
    }

    /** Reads the on-device snapshot; null when never saved or unreadable. */
    suspend fun loadSnapshot(): StickerSnapshot? = withContext(Dispatchers.IO) {
        runCatching {
            val file = snapshotFile()
            if (!file.exists() || file.length() <= 0) return@runCatching null
            val obj = JSONObject(file.readText())
            fun packs(key: String): List<StickerPack> {
                val arr = obj.optJSONArray(key) ?: return emptyList()
                return (0 until arr.length()).mapNotNull { i ->
                    arr.optJSONObject(i)?.let(StickerPack::fromJson)?.takeIf { it.packID.isNotBlank() }
                }
            }
            val favorites = obj.optJSONArray("favorites")?.let { arr ->
                (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let(StickerFavorite::fromJson) }
            }.orEmpty()
            val recents = obj.optJSONArray("recents")?.let { arr ->
                (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let(StickerRecent::fromJson) }
            }.orEmpty()
            val installed = packs("installed")
            pinnedPacks = installed
            StickerSnapshot(
                catalog = packs("catalog"),
                installed = installed,
                favorites = favorites,
                recents = recents,
                savedAtMs = obj.optLong("savedAt"),
            )
        }.getOrNull()
    }

    /**
     * Downloads every original asset of a pack into the per-account cache so the pack keeps working
     * offline (and keeps animating, since originals are stored instead of flattened thumbnails).
     * Returns the number of files fetched; failures are skipped, never thrown.
     */
    suspend fun ensurePackDownloaded(
        pack: StickerPack,
        limit: Int = 300,
        onProgress: ((done: Int, total: Int) -> Unit)? = null,
    ): Int = withContext(Dispatchers.IO) {
        val targets = pack.stickers.filter { it.assetID.isNotBlank() }.take(limit)
        val total = targets.size
        if (total == 0) return@withContext 0
        var fetched = 0
        targets.forEachIndexed { index, asset ->
            val ok = runCatching { cachedAsset(asset.assetID, asset.format, thumbnail = false, expectedSha256 = asset.sha256) }
            if (ok.isSuccess) fetched++
            // 进度按「已处理 / 总数」回调，已缓存的文件同样计入，保证进度条真实推进且不会回退。
            onProgress?.invoke(index + 1, total)
        }
        fetched
    }

    /** 单个表情包在本地占用的字节数（原图 + 缩略图）。 */
    suspend fun packCacheBytes(pack: StickerPack): Long = withContext(Dispatchers.IO) {
        val (_, dir) = accountCacheDir()
        val prefixes = packCachePrefixes(pack)
        dir.listFiles()
            ?.filter { it.isFile && prefixes.any { p -> it.name.startsWith("$p.") } }
            ?.sumOf { it.length() } ?: 0L
    }

    /**
     * 只删除这个表情包的本地缓存文件。
     * 官方资源本身不会被删除（对象存储里的资源与历史消息引用都保持有效），
     * 历史消息再次打开时会按 assetID 重新下载。
     */
    suspend fun clearPackCache(pack: StickerPack) = withContext(Dispatchers.IO) {
        val (_, dir) = accountCacheDir()
        val prefixes = packCachePrefixes(pack)
        dir.listFiles()
            ?.filter { it.isFile && prefixes.any { p -> it.name.startsWith("$p.") } }
            ?.forEach { it.delete() }
        pack.stickers.forEach { asset ->
            urlCache.remove("${asset.assetID}|false")
            urlCache.remove("${asset.assetID}|true")
        }
        Unit
    }

    private fun packCachePrefixes(pack: StickerPack): List<String> =
        pack.stickers.filter { it.assetID.isNotBlank() }
            .flatMap { listOf(safeName(it.assetID), "${safeName(it.assetID)}_thumb") }
            .distinct()

    /** True when this asset already has a usable local original (used for offline-first rendering). */
    suspend fun hasLocalOriginal(assetID: String, format: String): Boolean = withContext(Dispatchers.IO) {
        if (assetID.isBlank()) return@withContext false
        val (_, dir) = accountCacheDir()
        File(dir, "${safeName(assetID)}.${extension(format, thumbnail = false)}").let { it.exists() && it.length() > 0 }
    }}
