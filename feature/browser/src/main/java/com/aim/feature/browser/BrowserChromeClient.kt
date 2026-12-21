package com.aim.feature.browser

import android.webkit.WebView

/**
 * 标题与进度回调。
 *
 * 文件选择、视频全屏、权限拦截由 AgentWeb 的 DefaultChromeClient 负责，
 * 这里不重写，避免绕过 AgentWeb 自己的生命周期管理。
 */
class BrowserChromeClient(
    private val listener: BrowserListener,
) : com.just.agentweb.WebChromeClient() {

    override fun onProgressChanged(view: WebView?, newProgress: Int) {
        super.onProgressChanged(view, newProgress)
        listener.onProgressChanged(newProgress)
    }

    override fun onReceivedTitle(view: WebView?, title: String?) {
        super.onReceivedTitle(view, title)
        title?.let(listener::onTitleReceived)
    }
}
