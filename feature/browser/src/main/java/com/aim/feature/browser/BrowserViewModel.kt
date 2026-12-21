package com.aim.feature.browser

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aim.core.common.AimHints
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.net.URI

/**
 * 内置浏览器状态机：只做状态收敛，不持有 WebView/AgentWeb，
 * 这样旋转、重建都不会因为持有 View 而泄漏。
 */
class BrowserViewModel : ViewModel() {

    private val _state = MutableStateFlow(BrowserUiState())
    val state: StateFlow<BrowserUiState> = _state.asStateFlow()

    /** 轻提示自动消失的计时任务，重复提示时覆盖上一个 */
    private var hintJob: Job? = null

    /**
     * 一次性轻提示（「链接已复制」这类）：[com.aim.core.common.AimHints.durationMs] 后自己消失，
     * 不让用户手动关。时长在构建期统一配置，见 gradle.properties 的 aimHintDurationMs。
     */
    fun showHint(text: String) {
        if (text.isBlank()) return
        hintJob?.cancel()
        _state.update { it.copy(hint = text) }
        hintJob = viewModelScope.launch {
            delay(AimHints.duration)
            _state.update { it.copy(hint = null) }
        }
    }

    fun dismissHint() {
        hintJob?.cancel()
        _state.update { it.copy(hint = null) }
    }

    /** 需要打开明文 HTTP 前先挂起，交给用户确认。 */
    fun askCleartext(url: String, allowedBySetting: Boolean) {
        _state.update {
            it.copy(
                url = url,
                host = hostOf(url),
                secure = false,
                loading = false,
                progress = 0,
                cleartext = CleartextGate(url = url, host = hostOf(url), allowedBySetting = allowedBySetting),
            )
        }
    }

    fun dismissCleartext() {
        _state.update { it.copy(cleartext = null) }
    }

    /**
     * 取消明文确认后，顶栏要回到用户实际停留的那一页（不是被拦下的目标地址）。
     * 纯状态回填，不触发任何加载。
     */
    fun restorePage(url: String) {
        if (url.isBlank()) {
            dismissCleartext()
            return
        }
        _state.update {
            it.copy(
                url = url,
                host = hostOf(url),
                secure = isSecure(url),
                loading = false,
                progress = 100,
                cleartext = null,
            )
        }
    }

    fun reset(startUrl: String) {
        hintJob?.cancel()
        _state.value = BrowserUiState(
            url = startUrl,
            host = hostOf(startUrl),
            secure = isSecure(startUrl),
            loading = true,
        )
    }

    fun onPageStarted(url: String) {
        _state.update {
            it.copy(
                url = url,
                host = hostOf(url),
                secure = isSecure(url),
                progress = it.progress.coerceAtMost(10),
                loading = true,
                error = null,
            )
        }
    }

    fun onProgress(progress: Int) {
        _state.update { it.copy(progress = progress.coerceIn(0, 100), loading = progress < 100) }
    }

    fun onTitle(title: String) {
        val trimmed = title.trim()
        if (trimmed.isBlank()) return
        // 加载失败时 WebView 会把标题设成它内部错误页的 <title>（如 "Webpage not available"），
        // 对用户没有意义：丢弃后顶栏自动回退显示域名。
        if (isErrorPageTitle(trimmed)) return
        _state.update { it.copy(title = trimmed) }
    }

    fun onPageFinished(url: String) {
        _state.update {
            it.copy(
                url = url.ifBlank { it.url },
                host = hostOf(url.ifBlank { it.url }),
                secure = isSecure(url.ifBlank { it.url }),
                loading = false,
                progress = 100,
            )
        }
    }

    fun onHistory(canGoBack: Boolean, canGoForward: Boolean) {
        _state.update { it.copy(canGoBack = canGoBack, canGoForward = canGoForward) }
    }

    fun onError(url: String, message: String, ssl: Boolean) {
        _state.update {
            it.copy(
                loading = false,
                // 错误态下不保留网页标题，顶栏回到域名，避免出现 "Webpage not available"
                title = "",
                error = BrowserError(url = url, message = message, ssl = ssl),
            )
        }
    }

    fun clearError() {
        _state.update { it.copy(error = null, loading = true) }
    }

    fun onExternalLinkHandled(url: String) {
        // 外链交给系统应用后浏览器保持原页面，这里只把加载态收回来
        _state.update { it.copy(loading = false, progress = 100) }
    }

    companion object {
        /** WebView 自带错误页的标题，出现这些说明页面没真正加载成功。 */
        private val ERROR_PAGE_TITLES = listOf(
            "webpage not available",
            "webpage is not available",
            "web page not available",
            "网页无法打开",
            "网页不可用",
            "无法显示此网页",
            "about:blank",
        )

        internal fun isErrorPageTitle(title: String): Boolean {
            val lower = title.lowercase()
            return ERROR_PAGE_TITLES.any { lower == it || lower.startsWith("$it ") }
        }

        /** 从 URL 里取域名（含端口），失败时退回原串，保证顶栏始终有内容。 */
        fun hostOf(url: String): String {
            if (url.isBlank()) return ""
            return runCatching {
                val uri = URI(url)
                val host = uri.host.orEmpty()
                if (host.isBlank()) return@runCatching url.substringAfter("://").substringBefore('/')
                val port = if (uri.port > 0 && uri.port != 80 && uri.port != 443) ":${uri.port}" else ""
                host.lowercase() + port
            }.getOrElse {
                url.substringAfter("://").substringBefore('/')
            }
        }

        fun isSecure(url: String): Boolean = url.startsWith("https://", ignoreCase = true)
    }
}
