package com.aim.core.common

/**
 * 网页 / 桌面端扫码登录的二维码内容解析。
 *
 * 服务端签发的二维码形如 `aim://login?ticket=<一次性随机凭证>`。
 * 客户端只负责把 ticket 原样转交给服务端校验，绝不根据二维码内容自行决定登录谁：
 * ticket 是否有效、是否过期、被谁扫过，全部由服务端状态机判断。
 *
 * 这里刻意不用 android.net.Uri：Uri 对畸形输入过于宽松，且无法在纯 JVM 单测里覆盖。
 */
object LoginTicket {
    private const val SCHEME_HOST = "aim://login"

    /** 返回 ticket；不是登录二维码时返回 null。 */
    fun parse(raw: String): String? {
        val text = raw.trim()
        if (!text.startsWith(SCHEME_HOST, ignoreCase = true)) return null
        val rest = text.substring(SCHEME_HOST.length)
        // 只接受 `?query` 或 `/` 之后的内容，避免 aim://loginfoo 之类的前缀误判。
        if (rest.isNotEmpty() && rest[0] != '?' && rest[0] != '/') return null
        val query = rest.substringBefore('#').substringAfter('?', "")
        if (query.isEmpty()) return null
        var ticket: String? = null
        for (pair in query.split('&')) {
            if (pair.isEmpty()) continue
            val key = pair.substringBefore('=', "")
            if (!key.equals("ticket", ignoreCase = true)) continue
            ticket = decode(pair.substringAfter('=', ""))
            break
        }
        val value = ticket?.trim().orEmpty()
        // 一次性凭证只允许受限字符集，避免把任意文本当二维码内容转发给服务端。
        if (value.isEmpty() || value.length > 256) return null
        if (!value.all { it.isLetterOrDigit() || it == '-' || it == '_' }) return null
        return value
    }

    private fun decode(v: String): String {
        if (!v.contains('%') && !v.contains('+')) return v
        return runCatching { java.net.URLDecoder.decode(v, "UTF-8") }.getOrDefault(v)
    }
}
