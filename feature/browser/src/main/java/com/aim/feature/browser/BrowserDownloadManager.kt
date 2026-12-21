package com.aim.feature.browser

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.URLUtil
import android.widget.Toast
import com.aim.core.navigation.LinkOpenStrategy
import com.aim.core.navigation.LinkTarget
import java.net.URLDecoder

/**
 * 网页下载：只用系统 DownloadManager，不自己写文件。
 *
 * 安全约束：
 * - 只接受 http/https（`blob:`、`data:`、`file:` 一律拒绝）；
 * - 文件名做清洗（去路径、去控制字符、限长），扩展名必须在白名单内；
 * - 单文件超过 512MB 直接拒绝；
 * - Android 9 及以下下载到公共目录需要存储权限，缺失时向用户申请一次。
 */
class BrowserDownloadManager(
    private val context: Context,
    private val requestStoragePermission: ((onGranted: () -> Unit) -> Unit)? = null,
) : DownloadListener {

    override fun onDownloadStart(
        url: String?,
        userAgent: String?,
        contentDisposition: String?,
        mimetype: String?,
        contentLength: Long,
    ) {
        val target = LinkOpenStrategy.resolve(url.orEmpty())
        if (target !is LinkTarget.Browser) {
            toast("只允许下载 http/https 链接")
            return
        }
        if (contentLength > BrowserConfig.MAX_DOWNLOAD_BYTES) {
            toast("文件超过 ${BrowserConfig.MAX_DOWNLOAD_BYTES / 1024 / 1024}MB，已取消下载")
            return
        }
        val fileName = resolveFileName(target.url, contentDisposition, mimetype)
        if (!BrowserConfig.isSafeDownload(fileName, mimetype)) {
            toast("出于安全考虑，该文件类型不允许下载")
            return
        }
        val job = { enqueue(target.url, fileName, userAgent, mimetype) }
        if (needStoragePermission()) {
            val requester = requestStoragePermission
            if (requester == null) {
                toast("需要存储权限才能下载")
            } else {
                requester(job)
            }
        } else {
            job()
        }
    }

    private fun enqueue(url: String, fileName: String, userAgent: String?, mimetype: String?) {
        runCatching {
            val request = DownloadManager.Request(Uri.parse(url)).apply {
                setTitle(fileName)
                setDescription("来自 AIM 内置浏览器")
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "${BrowserConfig.DOWNLOAD_SUBDIR}/$fileName")
                mimetype?.takeIf { it.isNotBlank() }?.let { setMimeType(it) }
                userAgent?.takeIf { it.isNotBlank() }?.let { addRequestHeader("User-Agent", it) }
                // 带上当前站点在该域名下的 Cookie，保证需要登录态的资源也能下载；
                // 只读取 WebView 已经持有的 Cookie，不额外写入任何 AIM 凭证。
                CookieManager.getInstance().getCookie(url)
                    ?.takeIf { it.isNotBlank() }
                    ?.let { addRequestHeader("Cookie", it) }
            }
            val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            manager.enqueue(request)
            toast("已开始下载：$fileName")
        }.onFailure {
            toast("下载失败，请稍后重试")
        }
    }

    /** 从 Content-Disposition 或 URL 里取文件名并清洗。 */
    private fun resolveFileName(url: String, contentDisposition: String?, mimetype: String?): String {
        val fromHeader = contentDisposition?.let { parseDisposition(it) }
        val raw = fromHeader
            ?: runCatching { URLUtil.guessFileName(url, contentDisposition, mimetype) }.getOrNull()
            ?: url.substringAfterLast('/').substringBefore('?')
        return sanitize(raw.ifBlank { "download" }, mimetype)
    }

    private fun parseDisposition(disposition: String): String? {
        // filename*=UTF-8''xx 优先，其次 filename="xx"
        Regex("filename\\*=([^']*)'[^']*'([^;]+)", RegexOption.IGNORE_CASE).find(disposition)?.let { m ->
            runCatching { URLDecoder.decode(m.groupValues[2].trim(), m.groupValues[1].ifBlank { "UTF-8" }) }
                .getOrNull()?.let { return it }
        }
        Regex("filename=\"?([^\";]+)\"?", RegexOption.IGNORE_CASE).find(disposition)?.let { m ->
            return m.groupValues[1].trim()
        }
        return null
    }

    private fun sanitize(name: String, mimetype: String?): String {
        var cleaned = name.substringAfterLast('/').substringAfterLast('\\')
        cleaned = cleaned.filter { it.code >= 0x20 && it.code != 0x7F && it !in "\\/:*?\"<>|" }
        cleaned = cleaned.trim().trimStart('.')
        if (cleaned.isBlank()) cleaned = "download"
        if (cleaned.length > 96) {
            val ext = cleaned.substringAfterLast('.', "")
            cleaned = if (ext.isBlank()) cleaned.take(96) else cleaned.dropLast(ext.length + 1).take(88) + "." + ext
        }
        if (!cleaned.contains('.')) {
            val ext = mimetype?.lowercase()?.let { BrowserConfig.MIME_EXTENSIONS[it] }
            if (!ext.isNullOrBlank()) cleaned = "$cleaned.$ext"
        }
        return cleaned
    }

    private fun needStoragePermission(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return false
        val granted = context.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        return !granted
    }

    private fun toast(message: String) {
        runCatching { Toast.makeText(context, message, Toast.LENGTH_SHORT).show() }
    }
}
