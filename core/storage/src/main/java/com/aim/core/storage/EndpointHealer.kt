package com.aim.core.storage

import com.aim.core.model.ServerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI

/**
 * 服务地址自愈。
 *
 * 端上会把服务地址持久化在本地，历史包/联调时写进去的内网地址（`http://192.168.x.x:1000x`）
 * 会一直生效。一旦离开那台服务器所在的局域网，请求直接 `connect: no route to host`
 * （`ENETUNREACH`），表现为发消息失败、发起通话“超时”。
 *
 * 这里在创建 SDK 客户端之前做一次 TCP 可达性探测：
 * - 已配置的是官方域名 → 不动；
 * - 自定义地址当前可达（还在局域网联调）→ 不动；
 * - 自定义地址不可达、而官方域名可达 → 自动回落到官方地址并写回本地。
 */
object EndpointHealer {

    /** 探测超时。取 1.2s：内网/公网握手足够，又不会把启动拖得明显可感。 */
    private const val PROBE_TIMEOUT_MS = 1200

    /** 同一地址的探测结果缓存时长，避免每次建客户端都探一次。 */
    private const val PROBE_CACHE_MS = 30_000L

    /**
     * AIM 内部服务端口：这些端口只在 docker 网络里给 nginx 用。
     * 端上直连它们会绕过 nginx 的 Host 分流与 TLS，外网也一定不可达，所以持久化里出现就直接判为非法。
     */
    private val BACKEND_PORTS = setOf(10001, 10002, 10005, 7880, 7881, 7882, 9000, 9001)

    private val officialConfig = ServerConfig(
        apiUrl = SettingsStore.DEFAULT_API,
        wsUrl = SettingsStore.DEFAULT_WS,
        brokerUrl = SettingsStore.DEFAULT_BROKER,
    )

    @Volatile private var cachedUrl: String = ""
    @Volatile private var cachedReachable: Boolean = false
    @Volatile private var cachedAt: Long = 0L

    /**
     * 返回“实际应该使用”的配置；发生回落时会写回本地设置。
     * 探测失败（例如整体离线）时保持原配置，不把用户手动填的地址悄悄改掉。
     */
    suspend fun heal(settings: SettingsStore, current: ServerConfig): ServerConfig {
        val decision = withContext(Dispatchers.IO) { decide(current) { reachable(it) } } ?: return current
        runCatching { settings.updateServerConfig(decision) }
        return decision
    }

    /**
     * 纯判定逻辑，便于单测。返回 null 表示保持原配置。
     */
    fun decide(current: ServerConfig, reachable: (String) -> Boolean): ServerConfig? {
        if (isOfficialHost(current.apiUrl)) return null
        // 直连后端端口（http://192.168.x.x:10002 这种）：绕过了 nginx 的 TLS 与域名入口，
        // 无论当前是否可达都不该留在端上——正式链路只有 https 域名这一条。
        if (isDirectBackendPort(current.apiUrl)) return officialConfig
        if (reachable(current.apiUrl)) return null
        if (!reachable(officialConfig.apiUrl)) return null
        return officialConfig
    }

    /** 是否是 AIM 内部服务端口（10001/10002/10005/788x/900x）：端上不应直连。 */
    fun isDirectBackendPort(url: String): Boolean = portOf(url) in BACKEND_PORTS

    /** 官方域名（alsoapp.com / *.alsoapp.com）判定。 */
    fun isOfficialHost(url: String): Boolean {
        val host = hostOf(url) ?: return false
        return host == "alsoapp.com" || host.endsWith(".alsoapp.com")
    }

    /**
     * 内网地址判定（10/8、172.16/12、192.168/16、127/8、169.254/16、localhost、IPv6 本地地址）。
     * 用于把 "no route to host" 翻译成"这个地址只能在局域网里访问"。
     */
    fun isPrivateHost(url: String): Boolean {
        val host = hostOf(url)?.lowercase() ?: return false
        if (host == "localhost" || host.endsWith(".local")) return true
        val parts = host.split('.')
        if (parts.size == 4 && parts.all { (it.toIntOrNull() ?: -1) in 0..255 }) {
            val a = parts[0].toInt()
            val b = parts[1].toInt()
            return a == 10 || a == 127 ||
                (a == 192 && b == 168) ||
                (a == 172 && b in 16..31) ||
                (a == 169 && b == 254)
        }
        // IPv6：fc00::/7 唯一本地地址、fe80::/10 链路本地地址
        return host.startsWith("fc") || host.startsWith("fd") || host.startsWith("fe80")
    }

    /** TCP 连接探测：比 HTTP 请求更轻，也不依赖服务端一定存在某个探活路径。 */
    fun reachable(url: String, timeoutMs: Int = PROBE_TIMEOUT_MS): Boolean {
        val now = System.currentTimeMillis()
        if (url == cachedUrl && now - cachedAt < PROBE_CACHE_MS) return cachedReachable
        val host = hostOf(url) ?: return false.also { caches(url, false, now) }
        val port = portOf(url)
        val ok = runCatching {
            Socket().use { socket -> socket.connect(InetSocketAddress(host, port), timeoutMs) }
            true
        }.getOrDefault(false)
        caches(url, ok, now)
        return ok
    }

    private fun caches(url: String, ok: Boolean, at: Long) {
        cachedUrl = url
        cachedReachable = ok
        cachedAt = at
    }

    private fun hostOf(url: String): String? = runCatching {
        URI(url.trim()).host?.takeIf { it.isNotBlank() }
    }.getOrNull()

    private fun portOf(url: String): Int = runCatching {
        val uri = URI(url.trim())
        if (uri.port > 0) uri.port else if (uri.scheme.equals("https", true) || uri.scheme.equals("wss", true)) 443 else 80
    }.getOrDefault(80)
}