package com.aim.feature.browser

import android.graphics.Bitmap
import android.net.http.SslError
import android.os.Build
import android.webkit.SslErrorHandler
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView

/**
 * 页面加载状态回调（标题 / 进度 / 历史 / 失败）。
 *
 * 作为 AgentWeb 客户端链的最后一环：AgentWeb 自己处理不掉的回调会落到这里，
 * 我们只做状态上报，不改变加载行为。
 */
class BrowserWebViewClient(
    private val listener: BrowserListener,
) : com.just.agentweb.WebViewClient() {

    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
        super.onPageStarted(view, url, favicon)
        listener.onPageStarted(url.orEmpty())
        listener.onHistoryChanged(view?.canGoBack() == true, view?.canGoForward() == true)
    }

    override fun onPageFinished(view: WebView?, url: String?) {
        super.onPageFinished(view, url)
        listener.onPageFinished(url.orEmpty())
        listener.onHistoryChanged(view?.canGoBack() == true, view?.canGoForward() == true)
    }

    override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
        super.doUpdateVisitedHistory(view, url, isReload)
        listener.onHistoryChanged(view?.canGoBack() == true, view?.canGoForward() == true)
    }

    override fun onReceivedError(
        view: WebView?,
        request: WebResourceRequest?,
        error: WebResourceError?,
    ) {
        super.onReceivedError(view, request, error)
        // 只关心主文档失败，子资源失败（图片、埋点）不打断用户
        if (request?.isForMainFrame != true) return
        listener.onPageError(
            url = request.url?.toString().orEmpty(),
            message = describeError(error?.errorCode ?: 0, error?.description?.toString().orEmpty()),
            ssl = false,
        )
    }

    @Deprecated("Android 6.0 以下只有旧回调")
    override fun onReceivedError(view: WebView?, errorCode: Int, description: String?, failingUrl: String?) {
        super.onReceivedError(view, errorCode, description, failingUrl)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) return
        listener.onPageError(
            url = failingUrl.orEmpty(),
            message = describeError(errorCode, description.orEmpty()),
            ssl = false,
        )
    }

    /**
     * 证书错误一律拒绝继续访问：不弹「是否继续」、不调用 handler.proceed()。
     * AgentWeb 默认会弹带「继续」的对话框，这里在 UI 控制器侧已经拦掉，
     * 这里再兜一层，保证任何链路都不会放行。
     */
    override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
        handler?.cancel()
        listener.onPageError(
            url = error?.url.orEmpty(),
            message = "网站证书校验失败，已停止访问",
            ssl = true,
        )
    }

    private fun describeError(code: Int, raw: String): String {
        val known = when (code) {
            android.webkit.WebViewClient.ERROR_HOST_LOOKUP -> "找不到服务器，请检查网络或网址"
            android.webkit.WebViewClient.ERROR_CONNECT -> "无法连接到服务器"
            android.webkit.WebViewClient.ERROR_TIMEOUT -> "连接超时，请稍后重试"
            android.webkit.WebViewClient.ERROR_FAILED_SSL_HANDSHAKE -> "安全连接建立失败"
            android.webkit.WebViewClient.ERROR_UNKNOWN -> "页面加载失败"
            else -> ""
        }
        if (known.isNotEmpty()) return known
        // 明文被系统策略拦截时给一句人话，避免用户看到 net::ERR_CLEARTEXT_NOT_PERMITTED
        if (raw.contains("CLEARTEXT", ignoreCase = true)) {
            return "该网站只支持不安全的 HTTP，已被系统策略拦截"
        }
        return raw.ifBlank { "页面加载失败" }
    }
}
