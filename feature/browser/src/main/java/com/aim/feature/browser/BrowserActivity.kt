package com.aim.feature.browser

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.lifecycle.lifecycleScope
import com.aim.core.design.theme.AimTheme
import com.aim.core.navigation.BlockReason
import com.aim.core.navigation.LinkOpenStrategy
import com.aim.core.navigation.LinkRouter
import com.aim.core.navigation.LinkTarget
import com.aim.core.storage.SettingsStore
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * AIM 内置浏览器（单 Activity + Compose 顶栏 + AgentWeb 渲染区）。
 *
 * 职责边界：
 * - Activity 只做生命周期转发、容器创建、系统级动作（剪贴板/分享/下载权限）；
 * - 网页状态收敛在 [BrowserViewModel]；
 * - WebView 的创建、Cookie、文件选择、视频全屏、销毁全部交给 [BrowserAgent]（AgentWeb）。
 */
@AndroidEntryPoint
class BrowserActivity : ComponentActivity(), BrowserListener {

    @Inject lateinit var settingsStore: SettingsStore

    private val viewModel: BrowserViewModel by viewModels()

    private var agent: BrowserAgent? = null
    private var pendingUrl: String = ""
    private var downloadManager: BrowserDownloadManager? = null
    private var pendingDownload: (() -> Unit)? = null

    /** 待创建 AgentWeb 的容器（明文闸门未放行前先拿在手里，不提前加载） */
    private var pendingContainer: ViewGroup? = null

    /** 设置里「允许打开明文网页」的当前值，创建时读一次，改动后下次开浏览器生效 */
    private var allowCleartext: Boolean = false
    private var settingsLoaded: Boolean = false

    /** 本次会话内已被用户批准继续访问的明文站点（按 host 记忆，避免每页都弹） */
    private val approvedCleartextHosts = mutableSetOf<String>()

    /** Android 9 及以下下载到公共目录需要存储权限，这里只申请一次，拒绝就明确提示。 */
    private val storagePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val action = pendingDownload
        pendingDownload = null
        if (granted) action?.invoke() else toast("需要存储权限才能下载")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        downloadManager = BrowserDownloadManager(this) { onGranted ->
            pendingDownload = onGranted
            storagePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }

        val start = resolveStartUrl(intent)
        if (start == null) {
            // 非法协议不允许进入浏览器，直接退出，不在 App 内打开恶意地址
            toast("链接无效，已取消打开")
            finish()
            return
        }
        pendingUrl = start
        viewModel.reset(start)

        // 明文 HTTP 不再全局硬禁：是否允许看设置，但每个站点仍要用户自己确认一次
        lifecycleScope.launch { ensureCleartextSetting() }

        // 硬件返回键：先收键盘，再回退网页历史，没有历史才关闭浏览器
        onBackPressedDispatcher.addCallback(this) {
            if (hideKeyboardIfShown()) return@addCallback
            if (agent?.goBack() == true) return@addCallback
            finish()
        }

        setContent {
            val themeMode by settingsStore.themeMode.collectAsState(initial = "system")
            val fontScale by settingsStore.fontScale.collectAsState(initial = 1f)
            val darkTheme = when (themeMode) {
                "light" -> false
                "dark" -> true
                else -> isSystemInDarkTheme()
            }
            val state by viewModel.state.collectAsState()
            AimTheme(darkTheme = darkTheme, fontScale = fontScale) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    BrowserScreen(
                        state = state,
                        onBack = { if (agent?.goBack() != true) finish() },
                        onClose = { finish() },
                        onReload = ::reload,
                        onRetry = ::retry,
                        onOpenInSystemBrowser = { LinkRouter.openInSystemBrowser(this, currentUrl()) },
                        onCopyLink = ::copyLink,
                        onShareLink = { LinkRouter.share(this, currentUrl(), viewModel.state.value.title) },
                        onGoBack = ::goBack,
                        onGoForward = { agent?.goForward() },
                        onAttachContainer = ::attachContainer,
                        onConfirmCleartext = ::approveCleartext,
                        onCancelCleartext = ::cancelCleartext,
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val url = resolveStartUrl(intent) ?: return
        pendingUrl = url
        val existing = agent
        if (existing == null) {
            viewModel.reset(url)
        }
        if (gateCleartext(url)) return
        if (existing == null) {
            // 容器还没就绪就先记下地址，等 attachContainer 到了再建
            pendingContainer?.let { startAgent(it, url) }
        } else {
            // 页面跳转不重复创建 Activity：同一个实例换地址
            viewModel.onPageStarted(url)
            existing.loadUrl(url)
        }
    }

    /**
     * 容器就绪后创建 AgentWeb。只创建一次：后续重组/页面跳转都复用同一个 WebView，
     * 保证滚动位置与页面状态不丢。
     */
    private fun attachContainer(container: ViewGroup) {
        if (agent != null) return
        pendingContainer = container
        val url = pendingUrl.ifBlank { currentUrl() }
        if (!settingsLoaded) {
            // 设置还没读到就先不判断，读完再回到这里（避免把用户的开启误判成关闭）
            lifecycleScope.launch {
                ensureCleartextSetting()
                attachContainer(container)
            }
            return
        }
        // 明文 HTTP 未获批准前不启动 AgentWeb，避免先加载再拦
        if (gateCleartext(url)) return
        startAgent(container, url)
    }

    /** 读一次设置即可，改动在下次打开浏览器时生效。 */
    private suspend fun ensureCleartextSetting() {
        if (settingsLoaded) return
        allowCleartext = runCatching { settingsStore.allowCleartextHttp.first() }.getOrDefault(false)
        settingsLoaded = true
    }

    private fun startAgent(container: ViewGroup, url: String) {
        val manager = downloadManager ?: return
        val created = BrowserAgent(
            activity = this,
            container = container,
            listener = this,
            downloadListener = manager,
            // 页内跳转时由协议闸门判断该明文站点是否已批准，避免批准后同站链接仍被拦死
            isCleartextApproved = { target -> approvedCleartextHosts.contains(BrowserViewModel.hostOf(target)) },
        )
        agent = created
        created.start(url)
    }

    /**
     * 明文 HTTP 闸门：需要用户确认时返回 true（本次不加载）。
     *
     * - 设置里关掉「允许打开明文网页」：只提示风险，只能退出 / 留在原页；
     * - 设置开启：弹「继续访问 / 取消」，同一 host 在本次浏览器会话内只问一次。
     */
    private fun gateCleartext(url: String): Boolean {
        if (!BrowserConfig.isCleartext(url)) return false
        // 用和界面一致的 host（含端口）做键，避免 10.0.2.2 与 10.0.2.2:18080 被当成两个站点反复弹窗
        if (approvedCleartextHosts.contains(BrowserViewModel.hostOf(url))) return false
        viewModel.askCleartext(url, allowCleartext)
        return true
    }

    /** 用户选择继续：记住这个站点的批准，再真正加载。 */
    private fun approveCleartext() {
        val gate = viewModel.state.value.cleartext ?: return
        approvedCleartextHosts += gate.host
        viewModel.dismissCleartext()
        pendingUrl = gate.url
        val existing = agent
        if (existing != null) {
            viewModel.onPageStarted(gate.url)
            existing.loadUrl(gate.url)
        } else {
            pendingContainer?.let { startAgent(it, gate.url) }
        }
    }

    /** 用户选择取消：初始加载直接退出浏览器，页内跳转则留在原页。 */
    private fun cancelCleartext() {
        val existing = agent
        if (existing == null) {
            viewModel.dismissCleartext()
            finish()
            return
        }
        // 留在原页：顶栏地址要回到实际停留的页面，不能显示被拦下的 http 目标
        viewModel.restorePage(existing.currentUrl())
    }

    private fun hostOf(url: String): String = BrowserViewModel.hostOf(url)

    private fun currentUrl(): String = agent?.currentUrl()?.takeIf { it.isNotBlank() } ?: pendingUrl

    private fun reload() {
        viewModel.clearError()
        agent?.reload()
    }

    /** 失败重试：优先重新加载失败的那个地址，拿不到地址就刷新当前页。 */
    private fun retry() {
        val failedUrl = viewModel.state.value.error?.url.orEmpty()
        viewModel.clearError()
        val web = agent ?: return
        if (failedUrl.isNotBlank()) web.loadUrl(failedUrl) else web.reload()
    }

    private fun goBack() {
        if (agent?.goBack() != true) finish()
    }

    /**
     * 网页输入框正在用键盘时，返回键先收键盘（和系统浏览器一致），
     * 否则用户按一次返回就被带回上一个网页，输入内容丢失。
     */
    private fun hideKeyboardIfShown(): Boolean {
        val imm = getSystemService(InputMethodManager::class.java) ?: return false
        if (!imm.isAcceptingText) return false
        imm.hideSoftInputFromWindow(window.decorView.windowToken, 0)
        return true
    }

    private fun copyLink() {
        val url = currentUrl()
        if (url.isBlank()) return
        runCatching {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("链接", url))
            // Android 13 起系统自己会弹一个自动消失的「已复制」浮层，避免重复；
            // 13 以下由 App 自己提示，同样 2s 自动消失（时长见 AimHints）。
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) viewModel.showHint("链接已复制")
        }.onFailure { viewModel.showHint("复制失败") }
    }

    // ---- 生命周期：全部转发给 AgentWeb，避免自己再维护一套 WebView 生命周期 ----

    override fun onResume() {
        super.onResume()
        agent?.onResume()
    }

    override fun onPause() {
        agent?.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        agent?.destroy()
        agent = null
        super.onDestroy()
    }

    // ---- BrowserListener：网页回调 → ViewModel 状态 ----

    override fun onProgressChanged(progress: Int) = viewModel.onProgress(progress)

    override fun onTitleReceived(title: String) = viewModel.onTitle(title)

    override fun onPageStarted(url: String) {
        // 兜底：重定向等场景可能绕过 shouldOverrideUrlLoading 直接开始加载明文页面，
        // 这里先停掉，未批准的站点仍然要走风险确认。
        if (BrowserConfig.isCleartext(url) && !approvedCleartextHosts.contains(hostOf(url))) {
            agent?.stopLoading()
            if (gateCleartext(url)) return
        }
        pendingUrl = url
        viewModel.onPageStarted(url)
    }

    override fun onPageFinished(url: String) = viewModel.onPageFinished(url)

    override fun onHistoryChanged(canGoBack: Boolean, canGoForward: Boolean) =
        viewModel.onHistory(canGoBack, canGoForward)

    override fun onPageError(url: String, message: String, ssl: Boolean) =
        viewModel.onError(url, message, ssl)

    /** 页内出现 tel/mailto/sms 等协议：交给系统应用，浏览器停在本页。 */
    override fun onExternalLink(url: String) {
        LinkRouter.open(this, url)
        viewModel.onExternalLinkHandled(url)
    }

    /** 页内出现 file/intent 等被禁止的跳转：由 LinkRouter 统一给出中文提示。 */
    override fun onBlockedLink(url: String, reason: BlockReason) {
        LinkRouter.open(this, url)
    }

    /** 页内跳到明文 HTTP：拦在本页，交给用户确认后再加载。 */
    override fun onCleartextLink(url: String) {
        gateCleartext(url)
    }

    private fun toast(message: String) {
        runCatching { Toast.makeText(this, message, Toast.LENGTH_SHORT).show() }
    }

    private fun resolveStartUrl(intent: Intent?): String? {
        val raw = intent?.getStringExtra(BrowserConfig.EXTRA_URL).orEmpty()
        if (raw.isBlank()) return null
        // 入口再校验一次协议：只有 http/https 允许进入内置浏览器
        val target = LinkOpenStrategy.resolve(raw)
        return if (target is LinkTarget.Browser) target.url else null
    }

    companion object {
        /**
         * 全 App 唯一的启动入口。由 `AimApplication` 注入到 [LinkRouter]，
         * 业务页面永远不需要直接 new Intent 打开浏览器。
         */
        fun start(context: Context, url: String) {
            val intent = Intent(context, BrowserActivity::class.java).apply {
                putExtra(BrowserConfig.EXTRA_URL, url)
                if (context !is ComponentActivity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(intent) }.onFailure {
                Toast.makeText(context, "无法打开内置浏览器", Toast.LENGTH_SHORT).show()
            }
        }
    }
}
