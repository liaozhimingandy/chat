package com.aim.feature.qr.util

import java.net.URI

sealed interface InviteParseResult {
    data class Valid(
        val token: String,
        val canonicalUrl: String,
        val rawInput: String,
    ) : InviteParseResult

    data class Invalid(val reason: String) : InviteParseResult
}

/**
 * 邀请链接/Token 的本地严格校验，规则与 AIM SDK Core 的 `qr.ParseInviteToken` 保持一致：
 * - 只接受 https 官方域名（im.alsoapp.com / www.alsoapp.com / aim.alsoapp.com / alsoapp.com）
 * - 路径必须是 /invite/{token}，最多允许一个尾斜杠
 * - Token 必须是 43 位 Base64URL（32 字节随机数的无填充编码）
 * - 拒绝 aim-qr://、http://、非白名单域名、端口、userinfo、额外路径
 *
 * 本地校验仅用于尽早拦截垃圾二维码，真实资料、有效期、撤销与使用次数仍由 SDK ResolveInvite
 * 调用服务端确认。
 */
object InviteQrParser {
    const val OFFICIAL_HOST = "im.alsoapp.com"
    private val officialHosts = setOf("aim.alsoapp.com", "www.alsoapp.com", "im.alsoapp.com", "alsoapp.com")
    private val tokenPattern = Regex("^[A-Za-z0-9_-]{43}$")

    fun buildInviteUrl(token: String): String = "https://$OFFICIAL_HOST/invite/$token/"

    fun parse(raw: String): InviteParseResult {
        val input = raw.trim()
        if (input.isEmpty()) return InviteParseResult.Invalid("二维码内容为空")

        val lower = input.lowercase()
        if (lower.startsWith("aim-qr://")) {
            return InviteParseResult.Invalid("旧版 aim-qr:// 二维码已停用，请使用新版 AIM 邀请二维码")
        }
        if (lower.startsWith("aim://")) {
            return InviteParseResult.Invalid("不是 AIM 邀请二维码")
        }

        if (input.startsWith("/")) {
            if (input.contains('?') || input.contains('#')) {
                return InviteParseResult.Invalid("邀请链接路径格式无效")
            }
            return tokenFromPath(input)?.let { valid(it, input) }
                ?: InviteParseResult.Invalid("邀请链接路径必须为 /invite/{token}")
        }

        if (lower.contains("://") || lower.startsWith("//")) {
            if (input.startsWith("//")) return InviteParseResult.Invalid("邀请链接必须使用 HTTPS")
            val uri = runCatching { URI(input) }.getOrNull()
                ?: return InviteParseResult.Invalid("邀请链接格式无效")
            if (!uri.scheme.equals("https", ignoreCase = true)) {
                return InviteParseResult.Invalid("邀请链接必须使用 HTTPS")
            }
            if (uri.rawUserInfo != null) {
                return InviteParseResult.Invalid("邀请链接不能包含用户信息")
            }
            val host = uri.host?.lowercase().orEmpty()
            if (host.isBlank()) return InviteParseResult.Invalid("邀请链接缺少域名")
            if (uri.port != -1) return InviteParseResult.Invalid("邀请链接不能包含端口")
            if (host !in officialHosts) {
                return InviteParseResult.Invalid("不是 AIM 官方邀请链接")
            }
            val token = tokenFromPath(uri.rawPath.orEmpty())
                ?: return InviteParseResult.Invalid("邀请链接路径必须为 /invite/{token}")
            return valid(token, input)
        }

        return if (tokenPattern.matches(input)) valid(input, input)
        else InviteParseResult.Invalid("不是有效的 AIM 邀请二维码")
    }

    fun extractToken(raw: String): String? = (parse(raw) as? InviteParseResult.Valid)?.token

    private fun tokenFromPath(path: String): String? {
        if (!path.startsWith("/invite/")) return null
        var rest = path.removePrefix("/invite/")
        if (rest.isEmpty()) return null
        if (rest.endsWith("/")) rest = rest.dropLast(1)
        if (rest.isEmpty() || rest.contains('/')) return null
        return rest.takeIf { tokenPattern.matches(it) }
    }

    private fun valid(token: String, raw: String): InviteParseResult.Valid = InviteParseResult.Valid(
        token = token,
        canonicalUrl = buildInviteUrl(token),
        rawInput = raw,
    )
}