package com.aim.feature.browser

import android.annotation.SuppressLint
import android.webkit.WebResourceRequest
import android.webkit.WebView
import com.aim.core.navigation.LinkOpenStrategy
import com.aim.core.navigation.LinkTarget
import com.just.agentweb.MiddlewareWebClientBase

/**
 * 协议闸门：AgentWeb 客户端链最前面的一环，所有页面跳转先过这里。
 *
 * - http / https：交回 AgentWeb 继续在页内加载；
 * - tel / mailto / geo / sms / 校验通过的 intent：交给系统应用；
 * - file / content / javascript 等：直接拒绝并提示。
 *
 * 这样即使网页通过 `location.href='file:///...'` 或重定向换协议，也无法绕过。
 */
class BrowserSchemeGuard(
    private val listener: BrowserListener,
    /** 该明文站点本次会话是否已被用户批准；未批准的先拦下问一次 */
    private val isCleartextApproved: (String) -> Boolean = { false },
) : MiddlewareWebClientBase() {

    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
        if (request == null) return false
        // 子 iframe 跳转仍交给 WebView 自己处理，只拦主文档
        if (!request.isForMainFrame) return false
        return handle(request.url?.toString().orEmpty())
    }

    @Deprecated("Android 7.0 以下走字符串版本")
    @SuppressLint("WebViewClientOnReceivedSslError")
    override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
        return handle(url.orEmpty())
    }

    private fun handle(url: String): Boolean {
        if (url.isBlank()) return false
        return when (val target = LinkOpenStrategy.resolve(url)) {
            is LinkTarget.Browser -> {
                // 页内跳到明文 HTTP：不直接放行，先交回界面走风险确认闸门。
                // 继续用 resolve 后的 url 让 WebView 自己加载会绕过确认，所以这里必须拦下。
                if (BrowserConfig.isCleartext(target.url) && !isCleartextApproved(target.url)) {
                    listener.onCleartextLink(target.url)
                    return true
                }
                // 继续让 AgentWeb/WebView 加载。注意这里不能用 resolve 后的 url 替换，
                // 否则会丢掉站点的相对路径语义；协议已校验过。
                false
            }

            is LinkTarget.External -> {
                listener.onExternalLink(target.url)
                true
            }

            is LinkTarget.Blocked -> {
                listener.onBlockedLink(target.url, target.reason)
                true
            }
        }
    }
}
