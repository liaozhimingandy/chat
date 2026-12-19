package com.aim.core.common

import java.net.URI
import java.net.URLDecoder

enum class QrType { USER, GROUP }

sealed interface QrParseResult {
    data class Valid(
        val type: QrType,
        val version: Int,
        val token: String,
        val signature: String,
        val expiresAt: Long,
    ) : QrParseResult

    data class Invalid(val reason: String) : QrParseResult
}

/**
 * Validates the signed, opaque AIM QR envelope:
 *   aim-qr://v1/{user|group}?token=<opaque-random>&sig=<server-signature>[&exp=<epoch-ms>]
 *
 * Legacy `aim://user/<id>` and `aim://group/<id>` payloads expose internal IDs without a
 * server signature and are rejected. A syntactically valid envelope is still only accepted as
 * input to a server-side resolve API; the Android client never trusts it as proof of identity.
 */
object QrProtocol {
    const val SCHEME = "aim-qr"
    const val VERSION = 1
    const val VERSION_HOST = "v1"

    fun parse(raw: String, nowMs: Long = System.currentTimeMillis()): QrParseResult {
        val text = raw.trim()
        if (text.isBlank()) return QrParseResult.Invalid("二维码内容为空")
        if (text.startsWith("aim://", ignoreCase = true)) {
            return QrParseResult.Invalid("检测到旧版不安全二维码，已停用")
        }
        if (!text.startsWith("$SCHEME://", ignoreCase = true)) {
            return QrParseResult.Invalid("不是 AIM 支持的二维码")
        }
        val uri = runCatching { URI(text) }.getOrNull()
            ?: return QrParseResult.Invalid("二维码格式无效")
        if (!uri.scheme.equals(SCHEME, ignoreCase = true)) {
            return QrParseResult.Invalid("不支持的二维码协议")
        }
        if (!uri.host.equals(VERSION_HOST, ignoreCase = true)) {
            return QrParseResult.Invalid("不支持的二维码版本")
        }
        val type = when (uri.path?.trim('/')?.lowercase()) {
            "user" -> QrType.USER
            "group" -> QrType.GROUP
            else -> return QrParseResult.Invalid("未知的二维码类型")
        }
        val params = parseQuery(uri.rawQuery)
        // Sensitive/legacy fields must never be carried in a QR payload.
        listOf("userid", "uid", "phone", "mobile", "token", "password", "md5").forEach { forbidden ->
            if (forbidden == "token") return@forEach
            if (params.containsKey(forbidden)) {
                return QrParseResult.Invalid("二维码包含不安全的敏感字段")
            }
        }
        val token = params["token"].orEmpty()
        val signature = params["sig"].orEmpty()
        if (token.length < 16 || token.all { it.isDigit() }) {
            return QrParseResult.Invalid("二维码标识无效或过短")
        }
        if (isMd5Hex(token)) {
            return QrParseResult.Invalid("禁止使用 MD5 作为二维码安全机制")
        }
        if (signature.length < 16) {
            return QrParseResult.Invalid("二维码缺少服务端签名")
        }
        val expRaw = params["exp"].orEmpty()
        val expiresAt = if (expRaw.isBlank()) {
            0L
        } else {
            val v = expRaw.toLongOrNull() ?: return QrParseResult.Invalid("二维码有效期格式无效")
            if (v <= 0L || v <= nowMs) return QrParseResult.Invalid("二维码已过期")
            v
        }
        return QrParseResult.Valid(type, VERSION, token, signature, expiresAt)
    }

    private fun parseQuery(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        val map = LinkedHashMap<String, String>()
        rawQuery.split('&').forEach { pair ->
            if (pair.isBlank()) return@forEach
            val idx = pair.indexOf('=')
            val key = if (idx >= 0) pair.substring(0, idx) else pair
            val value = if (idx >= 0) pair.substring(idx + 1) else ""
            val decodedKey = runCatching { URLDecoder.decode(key, "UTF-8") }.getOrDefault(key).lowercase()
            val decodedValue = runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)
            map[decodedKey] = decodedValue
        }
        return map
    }

    private fun isMd5Hex(value: String): Boolean =
        value.length == 32 && value.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
}