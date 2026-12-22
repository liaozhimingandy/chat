package com.aim.feature.qr.util

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream

/** 二维码保存到相册 / 分享工具。不写日志、不把邀请 Token 输出到 logcat。 */
object QRShareUtils {
    fun needsLegacyStoragePermission(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q

    fun hasLegacyStoragePermission(context: Context): Boolean =
        !needsLegacyStoragePermission() ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    /**
     * 保存 PNG 到系统相册。Android 10+ 通过 MediaStore + RELATIVE_PATH 写入，不需要存储权限；
     * Android 9 及以下写入公共 Pictures/AIM 目录，需调用方先取得 WRITE_EXTERNAL_STORAGE。
     */
    fun saveToGallery(context: Context, bitmap: Bitmap, fileName: String): Result<Uri> = runCatching {
        if (!hasLegacyStoragePermission(context)) {
            throw SecurityException("需要存储权限才能保存到相册，请授予后重试")
        }
        val safeName = if (fileName.endsWith(".png", ignoreCase = true)) fileName else "$fileName.png"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            saveWithMediaStore(context, bitmap, safeName)
        } else {
            saveLegacy(context, bitmap, safeName)
        }
    }

    private fun saveWithMediaStore(context: Context, bitmap: Bitmap, fileName: String): Uri {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/AIM")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("无法创建相册文件")
        try {
            resolver.openOutputStream(uri)?.use { out ->
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                    throw IllegalStateException("二维码图片写入失败")
                }
            } ?: throw IllegalStateException("无法打开相册输出流")
            val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
            return uri
        } catch (t: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw t
        }
    }

    @Suppress("DEPRECATION")
    private fun saveLegacy(context: Context, bitmap: Bitmap, fileName: String): Uri {
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "AIM")
        if (!dir.exists() && !dir.mkdirs()) throw IllegalStateException("无法创建相册目录")
        val file = File(dir, fileName)
        FileOutputStream(file).use { out ->
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                throw IllegalStateException("二维码图片写入失败")
            }
        }
        MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf("image/png"), null)
        return Uri.fromFile(file)
    }

    /** 使用系统 Sharesheet 分享二维码图片。图片先写入 cache/qr，再经 FileProvider 授权给接收方。 */
    fun shareImage(context: Context, bitmap: Bitmap, fileName: String, chooserTitle: String = "分享二维码"): Result<Unit> = runCatching {
        val dir = File(context.cacheDir, "qr").apply { if (!exists()) mkdirs() }
        val file = File(dir, fileName)
        FileOutputStream(file).use { out ->
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                throw IllegalStateException("二维码图片写入失败")
            }
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, "AIM 邀请二维码")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = android.content.ClipData.newUri(context.contentResolver, "AIM 邀请二维码", uri)
        }
        context.startActivity(Intent.createChooser(send, chooserTitle))
    }

    /** 使用系统 Sharesheet 分享邀请链接。 */
    fun shareLink(context: Context, url: String, chooserTitle: String = "分享邀请链接"): Result<Unit> = runCatching {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, url)
        }
        context.startActivity(Intent.createChooser(send, chooserTitle))
    }
}