package com.aim.feature.browser

import android.net.http.SslError
import android.webkit.SslErrorHandler
import android.webkit.WebView
import com.just.agentweb.AgentWebUIControllerImplBase

/**
 * 接管 AgentWeb 自带的弹窗：
 *
 * - 证书错误：AgentWeb 默认会弹「继续访问」，这里直接取消，绝不放行；
 * - 主文档错误：不再显示 AgentWeb 的英文错误页，交给 Compose 的错误态；
 * - 普通 JS 弹窗仍沿用默认实现。
 */
class BrowserUIController(
    private val listener: BrowserListener,
) : AgentWebUIControllerImplBase() {

    override fun onShowSslCertificateErrorDialog(
        view: WebView?,
        handler: SslErrorHandler?,
        error: SslError?,
    ) {
        handler?.cancel()
        listener.onPageError(
            url = error?.url.orEmpty(),
            message = "网站证书校验失败，已停止访问",
            ssl = true,
        )
    }

    override fun onMainFrameError(view: WebView?, errorCode: Int, description: String?, failingUrl: String?) {
        listener.onPageError(
            url = failingUrl.orEmpty(),
            message = description?.takeIf { it.isNotBlank() } ?: "页面加载失败",
            ssl = false,
        )
    }
}
