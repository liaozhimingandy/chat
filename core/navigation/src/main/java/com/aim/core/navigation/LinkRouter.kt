package com.aim.core.navigation

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast

/**
 * 全 App 唯一的链接分发入口。
 *
 * 业务页面（聊天、群公告、个人资料、通知……）一律调用 [open]，
 * 不允许自己 `startActivity(Intent(ACTION_VIEW, uri))` 打开普通 HTTP/HTTPS 链接。
 */
object LinkRouter {

    private var browserLauncher: ((Context, String) -> Unit)? = null

    /**
     * 注入内置浏览器实现（`feature:browser` 的 BrowserActivity）。
     * 用回调注入可以让 core:navigation 不反向依赖 feature 模块。
     */
    fun installBrowser(launcher: (Context, String) -> Unit) {
        browserLauncher = launcher
    }

    /**
     * 统一入口。
     *
     * @param forceExternal 用户主动选了「用系统浏览器打开」，或需要跳过内置浏览器时置 true。
     * @return 是否成功交给了某个处理方。
     */
    fun open(context: Context, rawUrl: String, forceExternal: Boolean = false): Boolean {
        return when (val target = LinkOpenStrategy.resolve(rawUrl, forceExternal)) {
            is LinkTarget.Browser -> openInAppBrowser(context, target.url)
            is LinkTarget.External -> openExternally(context, target.url)
            is LinkTarget.Blocked -> {
                toast(context, blockedMessage(target.reason))
                false
            }
        }
    }

    /** 强制用内置浏览器打开（浏览器菜单内部使用，不再走协议判定）。 */
    fun openInAppBrowser(context: Context, url: String): Boolean {
        val launcher = browserLauncher
        if (launcher == null) {
            toast(context, "内置浏览器未初始化")
            return false
        }
        return try {
            launcher.invoke(context, url)
            true
        } catch (e: Exception) {
            toast(context, "无法打开内置浏览器")
            false
        }
    }

    /** 用系统浏览器打开 http(s)（浏览器菜单「用系统浏览器打开」）。 */
    fun openInSystemBrowser(context: Context, url: String): Boolean {
        val target = LinkOpenStrategy.resolve(url, forceExternal = true)
        if (target !is LinkTarget.External) {
            toast(context, "该链接无法用系统浏览器打开")
            return false
        }
        return startSystemIntent(context, Intent(Intent.ACTION_VIEW, Uri.parse(target.url)))
    }

    /** 分享链接（系统分享面板）。 */
    fun share(context: Context, url: String, title: String? = null) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, url)
            if (!title.isNullOrBlank()) putExtra(Intent.EXTRA_SUBJECT, title)
        }
        startSystemIntent(context, Intent.createChooser(intent, "分享链接"))
    }

    private fun openExternally(context: Context, url: String): Boolean {
        val uri = runCatching { Uri.parse(url) }.getOrNull()
        if (uri == null) {
            toast(context, "链接格式不正确")
            return false
        }
        if (uri.scheme.equals("intent", ignoreCase = true)) {
            val intent = parseSafeIntent(context, url)
            if (intent == null) {
                toast(context, "该链接试图拉起未授权的应用")
                return false
            }
            return startSystemIntent(context, intent)
        }
        return startSystemIntent(context, Intent(Intent.ACTION_VIEW, uri))
    }

    /**
     * intent:// 的安全解析：
     * - 只接受 ACTION_VIEW + http(s) data；
     * - 必须带 package（由系统限定目标应用），包名需已安装；
     * - 清空 extras / selector / clipData / flags，避免网页夹带参数操纵目标 App。
     */
    private fun parseSafeIntent(context: Context, url: String): Intent? {
        val parsed = runCatching { Intent.parseUri(url, Intent.URI_INTENT_SCHEME) }.getOrNull() ?: return null
        val data = parsed.data ?: return null
        val scheme = data.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        if (parsed.action != null && parsed.action != Intent.ACTION_VIEW) return null
        val pkg = parsed.`package` ?: return null
        // 目标应用必须已安装，否则直接拒绝
        if (context.packageManager.getLaunchIntentForPackage(pkg) == null) return null
        parsed.action = Intent.ACTION_VIEW
        parsed.addCategory(Intent.CATEGORY_BROWSABLE)
        parsed.flags = 0
        parsed.selector = null
        parsed.clipData = null
        parsed.removeExtra("android.intent.extra.REFERRER")
        if (parsed.resolveActivity(context.packageManager) == null) return null
        return parsed
    }

    private fun startSystemIntent(context: Context, intent: Intent): Boolean {
        return try {
            context.startActivity(intent)
            true
        } catch (e: ActivityNotFoundException) {
            toast(context, "未安装可处理该链接的应用")
            false
        } catch (e: SecurityException) {
            toast(context, "该链接没有被系统放行")
            false
        } catch (e: Exception) {
            toast(context, "打开链接失败")
            false
        }
    }

    private fun blockedMessage(reason: BlockReason): String = when (reason) {
        BlockReason.EMPTY -> "链接为空"
        BlockReason.TOO_LONG -> "链接过长，已拒绝打开"
        BlockReason.INVALID_URL -> "链接格式不正确"
        BlockReason.FORBIDDEN_SCHEME -> "出于安全考虑，该链接已被禁止打开"
        BlockReason.UNSAFE_INTENT -> "该链接试图拉起未授权的应用"
    }

    private fun toast(context: Context, message: String) {
        runCatching { Toast.makeText(context, message, Toast.LENGTH_SHORT).show() }
    }
}
