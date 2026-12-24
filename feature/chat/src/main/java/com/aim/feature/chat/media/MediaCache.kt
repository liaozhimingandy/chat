package com.aim.feature.chat.media

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.aim.core.common.AimTls
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest

/**
 * 聊天媒体本地缓存（图片 / 视频 / 附件）。
 *
 * 设计目标：**第一次看过就落盘，之后断网也能看**。
 * - 键是「消息里那个稳定地址」（`api.aim.alsoapp.com/object/<name>` 或 `file.../aim/<key>`），
 *   不是预签名 URL —— 预签名每次都变，按它做键等于没有缓存。
 * - 落盘位置是 App 私有目录 `files/media_cache`（不是 cacheDir，避免系统清缓存后又要重下），
 *   总大小超过 512MB 时按最后访问时间淘汰。
 * - 下载复用 App 内置根证书（私有 CA 的 HTTPS 也能下）。
 */
object MediaDiskCache {
    private const val MAX_BYTES = 512L * 1024 * 1024
    private const val DIR_NAME = "media_cache"

    @Volatile
    private var httpClient: OkHttpClient? = null

    fun dir(context: Context): File =
        File(context.filesDir, DIR_NAME).apply { if (!exists()) mkdirs() }

    /** 远程 URL 对应的本地文件；非 http(s) 地址返回 null（本地文件本来就在本地）。 */
    fun fileFor(context: Context, url: String): File? {
        if (url.isBlank() || !url.startsWith("http", ignoreCase = true)) return null
        val ext = url.substringBefore('?').substringAfterLast('.', "")
            .takeIf { it.length in 1..5 && it.all { c -> c.isLetterOrDigit() } }
        val name = sha256(url) + (ext?.let { ".${it.lowercase()}" } ?: "")
        return File(dir(context), name)
    }

    /** 已缓存的本地文件；没有则 null。断网时优先用它。 */
    fun cached(context: Context, url: String): File? =
        fileFor(context, url)?.takeIf { it.isFile && it.length() > 0 }

    /**
     * 保证拿到本地文件：命中缓存直接返回；否则下载完整文件后落盘。
     * 失败（离线 / 403 / 网络错误）返回 null，由调用方决定降级展示。
     */
    suspend fun ensure(
        context: Context,
        url: String,
        onProgress: ((Int) -> Unit)? = null,
    ): File? = withContext(Dispatchers.IO) {
        cached(context, url)?.let { return@withContext it }
        val target = fileFor(context, url) ?: return@withContext null
        val tmp = File(target.parentFile, "${target.name}.part")
        val ok = runCatching {
            httpClient(context).newCall(Request.Builder().url(url).build()).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching false
                val body = resp.body ?: return@runCatching false
                val total = body.contentLength()
                body.byteStream().use { input ->
                    tmp.outputStream().use { output ->
                        val buf = ByteArray(64 * 1024)
                        var sum = 0L
                        var lastPct = -1
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            output.write(buf, 0, read)
                            sum += read
                            if (total > 0) {
                                val pct = (sum * 100 / total).toInt().coerceIn(0, 100)
                                if (pct != lastPct) {
                                    lastPct = pct
                                    onProgress?.invoke(pct)
                                }
                            }
                        }
                    }
                }
                true
            }
        }.getOrDefault(false)

        if (!ok || tmp.length() <= 0L) {
            tmp.delete()
            return@withContext null
        }
        if (target.exists()) target.delete()
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
        onProgress?.invoke(100)
        trim(context)
        target
    }

    /** 超过上限时按最后修改时间淘汰老文件。 */
    fun trim(context: Context) {
        runCatching {
            val files = dir(context).listFiles()?.filter { it.isFile && !it.name.endsWith(".part") } ?: return
            var total = files.sumOf { it.length() }
            if (total <= MAX_BYTES) return
            files.sortedBy { it.lastModified() }.forEach { f ->
                if (total <= MAX_BYTES) return@forEach
                val len = f.length()
                if (f.delete()) total -= len
            }
        }
    }

    private fun httpClient(context: Context): OkHttpClient =
        httpClient ?: synchronized(this) {
            httpClient ?: run {
                val material = AimTls.material(context)
                OkHttpClient.Builder()
                    .sslSocketFactory(material.socketFactory, material.trustManager)
                    .build()
                    .also { httpClient = it }
            }
        }

    private fun sha256(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }
}

/**
 * 「保存到本地」的统一执行入口：脱离 Composable 生命周期跑（切走页面也不会中断），
 * 完成后用 Toast 告知结果落点。
 */
object MediaSaveTask {
    private val scope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + Dispatchers.Main.immediate,
    )

    fun save(context: Context, url: String, displayName: String, mime: String) {
        val app = context.applicationContext
        if (url.isBlank()) {
            toast(app, "该消息没有可保存的地址")
            return
        }
        toast(app, "正在保存到本地…")
        scope.launch {
            val where = runCatching {
                when {
                    url.startsWith("http", ignoreCase = true) ->
                        MediaSaver.saveUrl(app, url, displayName, mime)
                    url.startsWith("content://") -> {
                        // 自己刚拍/刚选的图：content URI 先搬到临时文件再入库
                        val tmp = File(app.cacheDir, "save_${System.currentTimeMillis()}_$displayName")
                        val copied = runCatching {
                            app.contentResolver.openInputStream(android.net.Uri.parse(url))?.use { input ->
                                tmp.outputStream().use { input.copyTo(it) }
                            } != null
                        }.getOrDefault(false)
                        if (copied) MediaSaver.saveFile(app, tmp, displayName, mime).also { tmp.delete() } else null
                    }
                    else -> {
                        val f = File(url.removePrefix("file://"))
                        if (f.isFile) MediaSaver.saveFile(app, f, displayName, mime) else null
                    }
                }
            }.getOrNull()
            toast(
                app,
                when {
                    where == null -> "保存失败，请检查网络后重试"
                    mime.startsWith("image/") || mime.startsWith("video/") -> "已保存到相册（$where）"
                    else -> "已保存到 $where"
                },
            )
        }
    }

    private fun toast(context: Context, text: String) {
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            android.widget.Toast.makeText(context, text, android.widget.Toast.LENGTH_SHORT).show()
        }
    }
}

/**
 * 长按菜单里的「保存到本地」。
 *
 * - Android 10+：写 `MediaStore`，图片进 `Pictures/AIM`、视频进 `Movies/AIM`、其他进 `Download/AIM`，
 *   用户在相册/文件管理器里能直接找到，不需要任何运行时权限。
 * - Android 9 及以下：写 App 外部目录并触发媒体扫描（该版本写公共目录需要存储权限，
 *   这里不主动申请，避免打断聊天体验）。
 */
object MediaSaver {
    suspend fun saveUrl(
        context: Context,
        url: String,
        displayName: String,
        mime: String,
    ): String? = withContext(Dispatchers.IO) {
        val file = MediaDiskCache.ensure(context, url) ?: return@withContext null
        saveFile(context, file, displayName, mime)
    }

    suspend fun saveFile(
        context: Context,
        file: File,
        displayName: String,
        mime: String,
    ): String? = withContext(Dispatchers.IO) {
        val safeName = displayName.ifBlank { file.name }
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .take(120)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            saveViaMediaStore(context, file, safeName, mime)
        } else {
            saveLegacy(context, file, safeName, mime)
        }
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.Q)
    private fun collectionFor(mime: String): Pair<Uri, String> = when {
        mime.startsWith("image/") -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI to "${Environment.DIRECTORY_PICTURES}/AIM"
        mime.startsWith("video/") -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI to "${Environment.DIRECTORY_MOVIES}/AIM"
        else -> MediaStore.Downloads.EXTERNAL_CONTENT_URI to "${Environment.DIRECTORY_DOWNLOADS}/AIM"
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.Q)
    private fun saveViaMediaStore(context: Context, file: File, displayName: String, mime: String): String? {
        val (collection, relativeDir) = collectionFor(mime)
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, mime.ifBlank { "application/octet-stream" })
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativeDir)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = runCatching { resolver.insert(collection, values) }.getOrNull() ?: return null
        val ok = runCatching {
            resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } } != null
        }.getOrDefault(false)
        if (!ok) {
            runCatching { resolver.delete(uri, null, null) }
            return null
        }
        values.clear()
        values.put(MediaStore.MediaColumns.IS_PENDING, 0)
        runCatching { resolver.update(uri, values, null, null) }
        return relativeDir
    }

    private fun saveLegacy(context: Context, file: File, displayName: String, mime: String): String? {
        val dirName = when {
            mime.startsWith("image/") -> Environment.DIRECTORY_PICTURES
            mime.startsWith("video/") -> Environment.DIRECTORY_MOVIES
            else -> Environment.DIRECTORY_DOWNLOADS
        }
        val base = context.getExternalFilesDir(dirName) ?: File(context.filesDir, dirName)
        val target = File(base, displayName)
        runCatching {
            base.mkdirs()
            file.inputStream().use { input -> target.outputStream().use { input.copyTo(it) } }
            MediaScannerConnection.scanFile(context, arrayOf(target.absolutePath), arrayOf(mime), null)
        }.onFailure { return null }
        return target.absolutePath
    }
}