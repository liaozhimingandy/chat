package com.aim.core.sdk

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import com.aim.core.common.AimError
import com.aim.core.model.UploadedMedia
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MediaRepository @Inject constructor(
    private val api: AimHttpApi,
    private val sdk: AimSdkManager,
    @ApplicationContext private val context: Context,
) {
    suspend fun upload(uri: Uri): Result<UploadedMedia> = runCatching {
        val uid = sdk.currentUserID().ifBlank { throw AimError(AimError.AUTH, "未登录") }
        val (name, size, mime) = api.queryFileMeta(uri)
        api.uploadFile(uid, uri, name, size, mime)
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
}