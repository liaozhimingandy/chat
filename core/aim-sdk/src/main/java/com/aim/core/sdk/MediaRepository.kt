package com.aim.core.sdk

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.OpenableColumns
import com.aim.core.common.AimError
import com.aim.core.common.AimTls
import com.aim.core.model.UploadedMedia
import dagger.hilt.android.qualifiers.ApplicationContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MediaRepository @Inject constructor(
    private val sdk: AimSdkManager,
    private val auth: AuthRepository,
    private val authApi: AimAuthApi,
    @ApplicationContext private val context: Context,
) {
    suspend fun upload(uri: Uri): Result<UploadedMedia> = runCatching {
        if (sdk.currentUserID().isBlank()) throw AimError(AimError.AUTH, "未登录")
        val (name, size, mime) = queryFileMeta(uri)
        if (size > MAX_FILE_BYTES) throw AimError(400, "文件不能超过 50MB")
        val local = copyToCache(uri, name)
        if (local.length() > MAX_FILE_BYTES) {
            local.delete()
            throw AimError(400, "文件不能超过 50MB")
        }
        try {
            val result = sdk.ensureClient().im.uploadFile(local.absolutePath, name, mime)
            if (result.url.isBlank()) throw AimError(0, "SDK 上传结果缺少 URL", "upload")
            UploadedMedia(
                url = result.url,
                name = result.name.ifBlank { name },
                size = if (result.size > 0) result.size else size,
                mime = result.contentType.ifBlank { mime },
            )
        } finally {
            local.delete()
        }
    }

    /**
     * 上传本地已经处理好的图片（例如头像裁剪结果）。
     *
     * 与 [upload] 的区别：文件名与类型由调用方给定，不经 ContentResolver 查询，
     * 避免缓存文件被当成 `file` + `application/octet-stream` 上传。
     */
    suspend fun uploadImageFile(file: File, name: String, mime: String = "image/jpeg"): Result<UploadedMedia> = runCatching {
        if (sdk.currentUserID().isBlank()) throw AimError(AimError.AUTH, "未登录")
        if (!file.exists() || file.length() <= 0L) throw AimError(1001, "图片为空")
        if (file.length() > MAX_FILE_BYTES) throw AimError(400, "文件不能超过 50MB")
        val size = file.length()
        val result = sdk.ensureClient().im.uploadFile(file.absolutePath, name, mime)
        if (result.url.isBlank()) throw AimError(0, "SDK 上传结果缺少 URL", "upload")
        UploadedMedia(
            url = result.url,
            name = result.name.ifBlank { name },
            size = if (result.size > 0) result.size else size,
            mime = result.contentType.ifBlank { mime },
        )
    }

    /**
     * 上传头像图片（裁剪后的本地 JPEG）。
     *
     * 与 [uploadImageFile] 的差别只有落库分组：头像走服务端 `/object/avatar_upload`，
     * 对象以 `group_name = 'avatar'` 永久保留；通用上传的对象会跟聊天媒体一起按天过期。
     */
    suspend fun uploadAvatarImage(file: File, mime: String = "image/jpeg"): Result<UploadedMedia> = runCatching {
        if (sdk.currentUserID().isBlank()) throw AimError(AimError.AUTH, "未登录")
        if (!file.exists() || file.length() <= 0L) throw AimError(1001, "图片为空")
        val bytes = file.readBytes()
        if (bytes.size > MAX_AVATAR_BYTES) throw AimError(400, "头像图片不能超过 2MB")
        val apiUrl = sdk.currentApiUrl()
        if (apiUrl.isBlank()) throw AimError(0, "服务地址未就绪，请稍后重试", "upload")
        val token = (auth.state.value as? SessionState.SignedIn)?.session?.token.orEmpty()
        if (token.isBlank()) throw AimError(AimError.AUTH, "登录状态已失效，请重新登录")
        val data = authApi.uploadAvatar(apiUrl = apiUrl, accessToken = token, image = bytes, contentType = mime)
        val url = data.optString("url")
        if (url.isBlank()) throw AimError(0, "头像上传结果缺少 URL", "upload")
        UploadedMedia(
            url = url,
            name = data.optString("name").ifBlank { file.name },
            size = data.optLong("size", bytes.size.toLong()).let { if (it > 0) it else bytes.size.toLong() },
            mime = data.optString("contentType").ifBlank { mime },
        )
    }

    /** 后台下载收到的文件到 App 外部下载目录；复用 App 内置根证书，兼容私有 CA 的 HTTPS。 */
    fun enqueueSystemDownload(url: String, fileName: String, mime: String): Long {
        if (url.isBlank()) throw AimError(1001, "文件地址为空")
        val safeName = fileName.replace(Regex("[/\\\\]"), "_").ifBlank { "aim_file" }
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: File(context.cacheDir, "downloads")
        dir.mkdirs()
        val target = File(dir, safeName)
        val request = Request.Builder().url(url).build()
        Thread {
            runCatching {
                downloadClient.newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val body = resp.body ?: return@use
                    val tmp = File(dir, ".${safeName}.part")
                    body.byteStream().use { input -> tmp.outputStream().use { output -> input.copyTo(output) } }
                    if (tmp.length() > 0L) {
                        if (target.exists()) target.delete()
                        if (!tmp.renameTo(target)) {
                            tmp.copyTo(target, overwrite = true)
                            tmp.delete()
                        }
                    }
                }
            }
        }.start()
        return System.nanoTime()
    }

    private val downloadClient: OkHttpClient by lazy {
        val material = AimTls.material(context)
        OkHttpClient.Builder()
            .sslSocketFactory(material.socketFactory, material.trustManager)
            .build()
    }

    private fun queryFileMeta(uri: Uri): Triple<String, Long, String> {
        var name = "file"
        var size = 0L
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val si = c.getColumnIndex(OpenableColumns.SIZE)
                    if (ni >= 0) name = c.getString(ni) ?: name
                    if (si >= 0 && !c.isNull(si)) size = c.getLong(si)
                }
            }
        }
        val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
        return Triple(name, size, mime)
    }

    private fun copyToCache(uri: Uri, fileName: String): File {
        val safe = fileName.substringAfterLast('/').replace(Regex("[^A-Za-z0-9._\\-\\u4e00-\\u9fff]"), "_").take(80).ifBlank { "file" }
        val dir = File(context.cacheDir, "aim_upload").apply { mkdirs() }
        val target = File(dir, "${System.nanoTime()}_$safe")
        val input = context.contentResolver.openInputStream(uri) ?: throw AimError(1001, "无法读取所选文件")
        input.use { src -> FileOutputStream(target).use { dst -> src.copyTo(dst) } }
        if (!target.exists() || target.length() <= 0L) throw AimError(1001, "所选文件为空")
        return target
    }

    private companion object {
        const val MAX_FILE_BYTES = 50L * 1024L * 1024L
        /** 与服务端 `/object/avatar_upload` 的限制保持一致。 */
        const val MAX_AVATAR_BYTES = 2 * 1024 * 1024
    }
}