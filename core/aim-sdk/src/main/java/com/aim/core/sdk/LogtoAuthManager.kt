package com.aim.core.sdk

import android.app.Activity
import android.app.Application
import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebStorage
import com.aim.core.common.AimError
import dagger.hilt.android.qualifiers.ApplicationContext
import io.logto.sdk.android.LogtoClient
import io.logto.sdk.android.exception.LogtoException
import io.logto.sdk.android.type.LogtoConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Logto 统一账户登录（只有 Android / iOS 允许直接登录）。
 *
 * 使用 Logto 官方 Android SDK：OIDC Authorization Code + PKCE，令牌由 SDK 保存在自己的
 * 持久化存储里（未授权客户端无法读取），登录过程使用 Logto 官方认证界面。
 *
 * 这里只负责「拿到 Logto Access Token」，不做任何 AIM 业务判断；拿到之后必须再调用
 * AIM Server 的 `/auth/logto/exchange`，身份最终只由服务端确认。
 */
@Singleton
class LogtoAuthManager @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val logtoConfig = LogtoConfig(
        endpoint = ENDPOINT,
        appId = APP_ID,
        scopes = listOf("openid", "profile", "offline_access"),
        resources = emptyList(),
        usingPersistStorage = true,
    )

    @Volatile private var clientInstance: LogtoClient? = null

    private fun client(): LogtoClient = clientInstance ?: synchronized(this) {
        clientInstance ?: LogtoClient(logtoConfig, context.applicationContext as Application).also {
            clientInstance = it
        }
    }

    private val httpClient = okhttp3.OkHttpClient.Builder()
        .connectTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
        .build()

    /**
     * 读取账户中心（Logto userinfo，`GET /oidc/me`）里的资料：昵称 / 头像等。
     *
     * 只有当前设备还保留着 Logto 登录态时才拿得到；返回 null 表示账户中心不可用或未登录，
     * 调用方按「无可同步资料」处理，不能因此影响 AIM 本身的功能。
     */
    suspend fun fetchProfile(): LogtoProfile? {
        val token = runCatching { accessToken() }.getOrNull()?.takeIf { it.isNotBlank() } ?: return null
        return withContext(Dispatchers.IO) {
            runCatching {
                val url = ENDPOINT.trimEnd('/') + "/oidc/me"
                val request = okhttp3.Request.Builder()
                    .url(url)
                    .header("Authorization", "Bearer $token")
                    .header("Accept", "application/json")
                    .get()
                    .build()
                httpClient.newCall(request).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        android.util.Log.w("LogtoAuth", "userinfo failed status=${resp.code}")
                        return@runCatching null
                    }
                    val profile = LogtoProfileParser.parse(body)
                    android.util.Log.i(
                        "LogtoAuth",
                        "userinfo nickname=${if (profile?.nickname.isNullOrBlank()) "empty" else "ok"} avatar=${if (profile?.avatarUrl.isNullOrBlank()) "empty" else "ok"}",
                    )
                    profile
                }
            }.onFailure { android.util.Log.w("LogtoAuth", "userinfo error: ${it.message}") }.getOrNull()
        }
    }

    fun isAuthenticated(): Boolean = runCatching { client().isAuthenticated }.getOrDefault(false)

    /**
     * 打开 Logto 登录页，成功后返回 Logto Access Token。
     *
     * @param activity 必须是 Activity：Logto SDK 需要它承载官方登录页并在返回时回传授权码。
     */
    suspend fun signIn(activity: Activity): String {
        val logtoClient = client()
        withContext(Dispatchers.Main) {
            suspendCancellableCoroutine<Unit> { cont ->
                runCatching {
                    logtoClient.signIn(activity, REDIRECT_URI) { exception: LogtoException? ->
                        android.util.Log.i("LogtoAuth", "signIn callback: ${exception?.message}")
                        if (exception == null) {
                            if (cont.isActive) cont.resume(Unit)
                        } else {
                            cont.resumeWithException(
                                if (exception.isCanceled()) {
                                    AimError(1001, "已取消 Logto 登录")
                                } else {
                                    AimError(AimError.AUTH, friendlyMessage(exception))
                                },
                            )
                        }
                    }
                }.onFailure { e ->
                    if (cont.isActive) cont.resumeWithException(AimError(AimError.AUTH, "无法启动 Logto 登录：${e.message}"))
                }
            }
        }
        return accessToken()
    }

    /** 取当前 Logto Access Token（SDK 会自动用 Refresh Token 续期）。 */
    suspend fun accessToken(): String = withContext(Dispatchers.IO) {
        suspendCancellableCoroutine { cont ->
            runCatching {
                client().getAccessToken { exception: LogtoException?, token ->
                    android.util.Log.i("LogtoAuth", "getAccessToken: ${exception?.message} token=${if (token?.token.isNullOrBlank()) "empty" else "ok"}")
                    if (exception == null && !token?.token.isNullOrBlank()) {
                        if (cont.isActive) cont.resume(token!!.token)
                    } else {
                        cont.resumeWithException(
                            AimError(
                                AimError.AUTH,
                                if (exception?.message == LogtoException.Type.NOT_AUTHENTICATED.name) "尚未登录 Logto" else "获取 Logto Token 失败：${exception?.message ?: "empty token"}",
                            ),
                        )
                    }
                }
            }.onFailure { e ->
                if (cont.isActive) cont.resumeWithException(AimError(AimError.AUTH, "获取 Logto Token 异常：${e.message}"))
            }
        }
    }

    /**
     * 退出 Logto：撤销令牌并清空 SDK 本地存储、内存实例以及 WebView 登录态。
     *
     * 用户退出 AIM 账号后必须彻底清掉账户中心缓存，否则下一次点击「使用 Alsoapp 账户登录」
     * 会被浏览器/Logto 旧 Cookie 自动静默登录回原账号，无法切换账号。撤销请求失败或超时
     * 也必须清理本地数据，因此清理逻辑放在 NonCancellable + finally 中。
     */
    suspend fun signOut() {
        val logtoClient = runCatching { client() }.getOrNull()
        try {
            if (logtoClient != null) {
                // LogtoClient.signOut() 会同步清空内存 token 与持久化 prefs、清 WebView Cookie，
                // 撤销令牌只是后台网络请求；不等待撤销回调，避免网络慢时延迟退出页或残留登录态。
                withContext(Dispatchers.IO) {
                    runCatching {
                        logtoClient.signOut { exception: LogtoException? ->
                            if (exception != null) {
                                android.util.Log.w("LogtoAuth", "signOut revoke failed: ${exception.message}")
                            }
                        }
                    }.onFailure { android.util.Log.w("LogtoAuth", "signOut failed: ${it.message}") }
                }
            }
        } finally {
            clearLocalSession()
        }
    }

    /** 清除本机全部 Logto 缓存：持久化 Token、内存中的 LogtoClient、WebView Cookie/本地存储。 */
    suspend fun clearLocalSession() {
        withContext(NonCancellable) {
            clientInstance = null
            runCatching {
                context.applicationContext
                    .getSharedPreferences("io.logto.client:$APP_ID", Context.MODE_PRIVATE)
                    .edit()
                    .clear()
                    .commit()
            }
            withContext(Dispatchers.Main) {
                runCatching {
                    CookieManager.getInstance().removeAllCookies(null)
                    CookieManager.getInstance().flush()
                    WebStorage.getInstance().deleteAllData()
                }
            }
        }
    }

    companion object {
        /** Logto 部署地址（来自真实 OIDC Discovery：https://account.alsoapp.com/oidc）。 */
        const val ENDPOINT = "https://account.alsoapp.com/"

        /** 移动端专用 Logto Application 的 App ID。 */
        const val APP_ID = "tgepy9wjp0tufuwnkl4o7"

        /**
         * 重定向 URI（自定义 scheme，仅移动端使用）。
         *
         * 命名规则：scheme 必须符合 RFC 3986（字母开头，可含字母/数字/`+`/`-`/`.`），
         * host 与 path 随意。Logto 对 Native 应用接受任意自定义 scheme，只要
         * **控制台登记值与这里逐字符一致**。
         *
         * 2026-12-21 起使用包名反向域名 + 用途的自定义 scheme。
         * 2026-12-22 Android 安装包名已统一为 `com.alsoapp.aim`，但 Logto 控制台当前
         * 只登记了旧的 `com.alsoapp.im.auth.logto://callback`。为避免线上登录被
         * INVALID_REDIRECT_URI 拒绝，本版本暂沿用旧回调；在 Logto 控制台补充登记
         * `com.alsoapp.aim.auth.logto://callback` 后，再同步修改这里即可。
         * 要彻底防劫持应改用 Android App Links（https + assetlinks.json）。
         */
        const val REDIRECT_URI = "com.alsoapp.im.auth.logto://callback"
    }
}

/**
 * LogtoException 只暴露 detail / message，错误类型编码在 message 里（SDK 构造函数传入 Type.name()）。
 * 因此用枚举名做比对，判断「用户主动取消」这一唯一需要区分对待的情况。
 */
private fun LogtoException.isCanceled(): Boolean =
    message == LogtoException.Type.USER_CANCELED.name || message?.contains(LogtoException.Type.USER_CANCELED.name) == true

/**
 * 把 Logto 的错误类型换成可执行的中文提示。
 * INVALID_REDIRECT_URI 是部署期问题（控制台没登记回调地址），必须直接告诉运维同学改哪里，
 * 否则用户只会看到一串英文错误码。
 */
private fun friendlyMessage(e: LogtoException): String {
    val code = e.message.orEmpty()
    return when {
        code.contains(LogtoException.Type.INVALID_REDIRECT_URI.name) ->
            "Logto 登录被拒绝：Logto 控制台里该 Application 未登记回调地址 ${LogtoAuthManager.REDIRECT_URI}"
        code.contains(LogtoException.Type.UNABLE_TO_FETCH_OIDC_CONFIG.name) ->
            "无法连接 Logto 服务（${LogtoAuthManager.ENDPOINT}），请检查网络后重试"
        else -> "Logto 登录失败：${code.ifBlank { "unknown" }}"
    }
}
