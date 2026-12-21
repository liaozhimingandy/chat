package com.aim.feature.browser

import android.annotation.SuppressLint
import android.content.pm.ApplicationInfo
import android.webkit.WebSettings
import android.webkit.WebView

/**
 * 内置浏览器的固定配置与安全基线。
 *
 * 这里只放「不随页面变化」的策略，避免散落在 Activity 里。
 */
object BrowserConfig {

    /** 打开浏览器时携带目标地址的 Intent extra。 */
    const val EXTRA_URL = "com.aim.feature.browser.EXTRA_URL"

    /** 追加到系统默认 UA 之后，方便站点识别；不伪装成 Chrome。 */
    private const val UA_SUFFIX = " AIMBrowser/1.0"

    /** 单条链接最大长度，与 LinkOpenStrategy 保持一致。 */
    const val MAX_URL_LENGTH = 4096

    /** 单个下载文件的上限（512MB）。 */
    const val MAX_DOWNLOAD_BYTES = 512L * 1024 * 1024

    /** 下载落到公共 Downloads/AIM 目录。 */
    const val DOWNLOAD_SUBDIR = "AIM"

    /**
     * 允许下载的扩展名白名单。
     * 刻意不含 apk / dex / sh 等可执行类型，避免网页诱导安装。
     */
    val SAFE_EXTENSIONS = setOf(
        "pdf", "txt", "md", "csv", "json", "xml",
        "doc", "docx", "xls", "xlsx", "ppt", "pptx",
        "zip", "rar", "7z", "gz", "tar",
        "png", "jpg", "jpeg", "gif", "webp", "bmp", "heic",
        "mp3", "m4a", "aac", "wav", "amr", "ogg",
        "mp4", "mov", "m4v", "webm", "3gp",
        "epub",
    )

    /** 无扩展名时用 MIME 反查兜底。 */
    val MIME_EXTENSIONS = mapOf(
        "application/pdf" to "pdf",
        "text/plain" to "txt",
        "image/jpeg" to "jpg",
        "image/png" to "png",
        "image/gif" to "gif",
        "image/webp" to "webp",
        "audio/mpeg" to "mp3",
        "audio/mp4" to "m4a",
        "video/mp4" to "mp4",
        "application/zip" to "zip",
        "application/msword" to "doc",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document" to "docx",
    )

    /** 是否为明文 HTTP 地址（需要走风险确认闸门）。 */
    fun isCleartext(url: String): Boolean =
        url.trim().startsWith("http://", ignoreCase = true)

    /** 应用是否可调试（debug 包才允许 WebView 远程调试）。 */
    fun isDebuggable(webView: WebView): Boolean =
        (webView.context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0

    /**
     * 应用 WebView 安全基线：
     * - 开 JS（普通网页必需）但禁用 JS 弹窗与多窗口；
     * - 关闭 file/content 访问与 file 跨域访问，阻止网页读本地文件；
     * - 混合内容一律禁止（HTTPS 页面不允许加载 HTTP 资源）；
     * - 打开 Safe Browsing。
     *
     * 注意：这里不注入任何 JavascriptInterface，也不写任何 Cookie。
     */
    @SuppressLint("SetJavaScriptEnabled")
    fun applySecurity(webView: WebView) {
        val debug = isDebuggable(webView)
        WebView.setWebContentsDebuggingEnabled(debug)
        webView.settings.apply {
            javaScriptEnabled = true
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            @Suppress("DEPRECATION")
            allowFileAccessFromFileURLs = false
            @Suppress("DEPRECATION")
            allowUniversalAccessFromFileURLs = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            mediaPlaybackRequiresUserGesture = true
            cacheMode = WebSettings.LOAD_DEFAULT
            setGeolocationEnabled(false)
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            useWideViewPort = true
            loadWithOverviewMode = true
            // Android 8.0+ 才有 Safe Browsing 开关
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                safeBrowsingEnabled = true
            }
            val base = userAgentString ?: ""
            if (!base.contains("AIMBrowser")) userAgentString = base + UA_SUFFIX
        }
    }

    /** 下载文件名是否放行。 */
    fun isSafeDownload(fileName: String, mimeType: String?): Boolean {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        if (ext.isNotBlank() && ext in SAFE_EXTENSIONS) return true
        if (ext.isBlank()) {
            val byMime = MIME_EXTENSIONS[mimeType?.lowercase()]
            if (byMime != null) return true
        }
        return false
    }
}
