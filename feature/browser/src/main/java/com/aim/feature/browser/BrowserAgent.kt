package com.aim.feature.browser

import android.app.Activity
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.WebView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.just.agentweb.AgentWeb
import com.just.agentweb.AgentWebSettingsImpl
import com.just.agentweb.DefaultWebClient

/**
 * AgentWeb 的唯一持有者：创建、配置、生命周期、导航命令都收在这里。
 *
 * 不在 Compose 里直接 new WebView，是为了让 AgentWeb 负责 WebView 的
 * 创建/复用/销毁、Cookie、文件选择、视频全屏等既有能力。
 */
class BrowserAgent(
    private val activity: Activity,
    private val container: ViewGroup,
    private val listener: BrowserListener,
    private val downloadListener: DownloadListener,
    /** 明文站点是否已获用户批准：由 Activity 维护，页内跳转时动态判断 */
    private val isCleartextApproved: (String) -> Boolean = { false },
) {

    private var agentWeb: AgentWeb? = null

    val webView: WebView? get() = agentWeb?.webCreator?.webView

    val isReady: Boolean get() = agentWeb != null

    fun start(startUrl: String) {
        val existing = agentWeb
        if (existing != null) {
            existing.urlLoader.loadUrl(startUrl)
            return
        }
        val settings = AgentWebSettingsImpl()
        val created = AgentWeb.with(activity)
            .setAgentWebParent(container, ViewGroup.LayoutParams(-1, -1))
            // 顶部进度条由 Compose 自绘，关掉 AgentWeb 自带的指示器避免两条进度条
            .closeIndicator()
            .setWebChromeClient(BrowserChromeClient(listener))
            .setWebViewClient(BrowserWebViewClient(listener))
            .useMiddlewareWebClient(BrowserSchemeGuard(listener, isCleartextApproved))
            // 严格模式：只放行 http/https，其余协议在 AgentWeb 内部就被挡下
            .setSecurityType(AgentWeb.SecurityType.STRICT_CHECK)
            // 未知协议不询问用户、不交给第三方 App，统一由 BrowserSchemeGuard 决定
            .setOpenOtherPageWays(DefaultWebClient.OpenOtherPageWays.DISALLOW)
            .isInterceptUnkownUrl(true)
            .setPermissionInterceptor(BrowserPermissionInterceptor(activity))
            .setAgentWebUIController(BrowserUIController(listener))
            .setAgentWebWebSettings(settings)
            .createAgentWeb()
            .ready()
            .go(startUrl)
        agentWeb = created
        configure(created)
    }

    private fun configure(agent: AgentWeb) {
        val view = agent.webCreator.webView
        view.setDownloadListener(downloadListener)
        // 统一在这里落安全基线：JS、文件访问、混合内容、UA、Safe Browsing
        BrowserConfig.applySecurity(view)
        // Cookie：保留 WebView 自身的域名隔离与既有 Cookie；
        // 只关闭第三方 Cookie 共享，不写入任何 AIM 登录凭证。
        runCatching {
            CookieManager.getInstance().apply {
                setAcceptCookie(true)
                setAcceptThirdPartyCookies(view, false)
            }
        }
        runCatching {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.START_SAFE_BROWSING)) {
                WebViewCompat.startSafeBrowsing(activity.application) { /* 异步初始化，成功后 WebView 自动启用检测 */ }
            }
        }
        view.setBackgroundColor(android.graphics.Color.WHITE)
        view.isVerticalScrollBarEnabled = true
    }

    fun loadUrl(url: String) {
        agentWeb?.urlLoader?.loadUrl(url) ?: start(url)
    }

    fun reload() {
        agentWeb?.urlLoader?.reload()
    }

    /** 拦下正在进行的加载：明文 HTTP 未获用户确认时用来中止页面渲染。 */
    fun stopLoading() {
        runCatching { agentWeb?.webCreator?.webView?.stopLoading() }
    }

    fun canGoBack(): Boolean = agentWeb?.webCreator?.webView?.canGoBack() == true

    fun canGoForward(): Boolean = agentWeb?.webCreator?.webView?.canGoForward() == true

    fun goBack(): Boolean {
        val web = agentWeb ?: return false
        if (web.webCreator.webView.canGoBack()) {
            web.webCreator.webView.goBack()
            return true
        }
        return false
    }

    fun goForward() {
        val web = agentWeb?.webCreator?.webView ?: return
        if (web.canGoForward()) web.goForward()
    }

    fun currentUrl(): String = agentWeb?.webCreator?.webView?.url.orEmpty()

    fun onResume() {
        runCatching { agentWeb?.webLifeCycle?.onResume() }
    }

    fun onPause() {
        runCatching { agentWeb?.webLifeCycle?.onPause() }
    }

    /** AgentWeb 的 destroy() 内部已经按 onDestroy → clearWebView(销毁 WebView) 顺序收尾，调用一次即可。 */
    fun destroy() {
        runCatching { agentWeb?.destroy() }
        agentWeb = null
        runCatching { container.removeAllViews() }
        // 把 Cookie 落盘，保证下次打开同一站点仍是登录态；不清除用户 Cookie。
        runCatching { CookieManager.getInstance().flush() }
    }

    fun clearCache(includeDiskFiles: Boolean = true) {
        runCatching {
            val web = agentWeb?.webCreator?.webView ?: return
            web.clearCache(includeDiskFiles)
            web.clearFormData()
        }
    }

    fun clearHistory() {
        runCatching { agentWeb?.webCreator?.webView?.clearHistory() }
    }
}
