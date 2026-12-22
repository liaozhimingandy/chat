package com.aim.core.sdk

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.OpenableColumns
import com.aim.core.common.AimError
import com.aim.core.model.UploadedMedia
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MediaRepository @Inject constructor(
    private val sdk: AimSdkManager,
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

    /** Enqueue a real system download for a received file URL; no private duplicate cache is introduced. */
    fun enqueueSystemDownload(url: String, fileName: String, mime: String): Long {
        if (url.isBlank()) throw AimError(1001, "文件地址为空")
        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val request = DownloadManager.Request(Uri.parse(url))
            .setTitle(fileName)
            .setDescription("AIM 文件下载")
            .setMimeType(mime.ifBlank { "application/octet-stream" })
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, fileName.replace(Regex("[/\\\\]"), "_"))
        return manager.enqueue(request)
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
    }
}