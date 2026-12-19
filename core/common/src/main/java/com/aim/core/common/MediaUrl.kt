package com.aim.core.common

/** Runtime media base URL updated whenever the configured server API address changes. */
object AimRuntimeConfig {
    @Volatile var mediaBaseUrl: String = ""
}

/**
 * Resolves media URLs returned by AIM messages/SDK without treating internal paths as public URLs.
 * - Relative object paths (e.g. `/object/...`) are joined to the configured API base.
 * - Loopback hosts (127.0.0.1/localhost) are rewritten to the API base host, since the server may
 *   generate a URL from an internal endpoint that is unreachable from a phone on the LAN.
 * - Local/content URIs and absolute public URLs are preserved.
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
        if ((host == "127.0.0.1" || host == "localhost" || host == "0.0.0.0") && base.contains("://")) {
            val baseSchemeEnd = base.indexOf("://") + 3
            val baseHostEnd = base.indexOf('/', baseSchemeEnd).let { if (it < 0) base.length else it }
            val baseOrigin = base.substring(0, baseHostEnd)
            return baseOrigin + value.substring(hostEnd)
        }
        return value
    }
}