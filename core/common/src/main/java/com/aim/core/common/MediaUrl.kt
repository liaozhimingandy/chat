package com.aim.core.common

/** Runtime media base URL updated whenever the configured server API address changes. */
object AimRuntimeConfig {
    @Volatile var mediaBaseUrl: String = ""
}

/**
 * Resolves media URLs returned by AIM messages/SDK without treating internal paths as public URLs.
 *
 * 处理三类历史脏数据（服务端早期用请求 Host 拼接，见 aim-server internal/api/third.go）：
 * 1. 相对路径 `/object/...`：拼到当前配置的 API Base 上；
 * 2. 回环地址（127.0.0.1 / localhost / 0.0.0.0）：换成 API Base 的 origin；
 * 3. 内网地址、容器名、Docker 网关（192.168.x / 10.x / 172.16-31.x / host.docker.internal /
 *    rustfs 等）且路径是 `/object/...`：换成 API Base 的 origin，避免换网络后图片/视频全裂。
 *
 * 公网 URL、content://、file:// 一律保持原样，不会把用户本来就正确的地址改坏。
 */
object MediaUrl {
    fun resolve(raw: String, apiBase: String): String {
        val value = raw.trim()
        if (value.isBlank()) return ""
        val base = apiBase.trim().trimEnd('/')
        if (value.startsWith("content://") || value.startsWith("file://")) return value
        if (value.startsWith("/")) return if (base.isNotEmpty()) "$base$value" else value
        if (!value.contains("://")) return if (base.isNotEmpty()) "$base/$value" else value

        val schemeEnd = value.indexOf("://") + 3
        val hostEnd = value.indexOf('/', schemeEnd).let { if (it < 0) value.length else it }
        val authority = value.substring(schemeEnd, hostEnd)
        val host = authority.substringBefore(':').lowercase()
        val path = value.substring(hostEnd)

        val isLoopback = host == "127.0.0.1" || host == "localhost" || host == "0.0.0.0" || host == "[::1]"
        val isInternal = isLoopback || isInternalHost(host)
        if (!isInternal) return value
        if (base.isEmpty() || !base.contains("://")) return value

        // 只有对象存储路径才改写，其他内部地址（比如调试用的本地接口）保持原样。
        if (!path.startsWith("/object/")) return value

        val baseSchemeEnd = base.indexOf("://") + 3
        val baseHostEnd = base.indexOf('/', baseSchemeEnd).let { if (it < 0) base.length else it }
        val baseOrigin = base.substring(0, baseHostEnd)
        return baseOrigin + path
    }

    /** 内网/容器/局域网私有地址判断，公网域名一律返回 false。 */
    private fun isInternalHost(host: String): Boolean {
        if (host == "host.docker.internal" || host == "gateway.docker.internal") return true
        if (host.endsWith(".local") || host.endsWith(".internal") || host.endsWith(".lan")) return true
        val parts = host.split('.')
        if (parts.size == 4 && parts.all { it.toIntOrNull() != null }) {
            val a = parts[0].toInt()
            val b = parts[1].toInt()
            return when {
                a == 10 -> true
                a == 172 && b in 16..31 -> true
                a == 192 && b == 168 -> true
                a == 169 && b == 254 -> true
                a == 100 && b in 64..127 -> true // CGNAT
                else -> false
            }
        }
        // 无点号的裸主机名基本都是容器名（rustfs、prod-aim-server-api-01 等）。
        return !host.contains('.')
    }
}