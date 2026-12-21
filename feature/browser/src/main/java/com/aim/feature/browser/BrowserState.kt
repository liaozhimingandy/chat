package com.aim.feature.browser

import com.aim.core.navigation.BlockReason

/**
 * 浏览器 UI 状态。Activity/WebView 回调统一折算成这一份状态，
 * Compose 只渲染，不直接碰 AgentWeb。
 */
data class BrowserUiState(
    val url: String = "",
    val title: String = "",
    val host: String = "",
    val progress: Int = 0,
    val loading: Boolean = false,
    val secure: Boolean = false,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val error: BrowserError? = null,
    /** 一次性轻提示（复制成功等），到时间自动消失，时长见 AimHints.durationMs */
    val hint: String? = null,
    /** 明文 HTTP 闸门：非空时弹风险提示，用户决定是否继续 */
    val cleartext: CleartextGate? = null,
) {
    /** 标题优先，取不到就显示域名，避免顶栏一片空白。 */
    val displayTitle: String get() = title.ifBlank { host.ifBlank { "网页" } }

    /** HTTPS 状态文案，跟随安全状态变化。 */
    val securityLabel: String get() = if (secure) "安全连接" else "非安全连接"
}

/**
 * 打开明文 HTTP 页面前的确认闸门。
 *
 * - [allowedBySetting] = false 表示用户在设置里关掉了「允许打开明文网页」，这里只提示、不提供继续；
 * - [allowedBySetting] = true 时给出「取消 / 继续访问」，由用户自己决定。
 */
data class CleartextGate(
    val url: String,
    val host: String,
    val allowedBySetting: Boolean,
)

/** 页面级错误（加载失败 / SSL 拒绝）。 */
data class BrowserError(
    val url: String,
    val message: String,
    /** true = 证书错误，重试无意义，但允许换用系统浏览器 */
    val ssl: Boolean = false,
)

/** WebView 回调出口，由 BrowserActivity 实现并转发给 ViewModel。 */
interface BrowserListener {
    fun onProgressChanged(progress: Int)
    fun onTitleReceived(title: String)
    fun onPageStarted(url: String)
    fun onPageFinished(url: String)
    fun onHistoryChanged(canGoBack: Boolean, canGoForward: Boolean)
    fun onPageError(url: String, message: String, ssl: Boolean)
    fun onExternalLink(url: String)
    fun onBlockedLink(url: String, reason: BlockReason)

    /** 页内跳到明文 HTTP 地址：先过风险确认闸门，不直接加载 */
    fun onCleartextLink(url: String) {}
}
