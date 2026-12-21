package com.aim.core.sdk

import org.json.JSONObject

/** 账户中心（Logto）里的用户资料，用于同步到 AIM 个人资料（昵称 / 头像）。 */
data class LogtoProfile(
    val nickname: String = "",
    val avatarUrl: String = "",
    val username: String = "",
    val email: String = "",
)

/**
 * 解析 Logto userinfo（`GET /oidc/me`）返回的 JSON。
 *
 * 账户中心里不同用户填写的资料不一样，这里按可读性优先取昵称：
 * `name` → `nickname` → `username` / `preferred_username` → 邮箱前缀；
 * 头像取 OIDC 标准字段 `picture`（兼容 `avatar` 等别名）。
 */
object LogtoProfileParser {
    fun parse(json: String): LogtoProfile? {
        val obj = runCatching { JSONObject(json) }.getOrNull() ?: return null
        return fromJson(obj)
    }

    fun fromJson(obj: JSONObject): LogtoProfile {
        val name = firstText(obj, "name", "nickname", "display_name")
        val username = firstText(obj, "username", "preferred_username")
        val email = firstText(obj, "email")
        val nickname = name.ifBlank { username }.ifBlank { email.substringBefore('@') }
        val avatar = firstText(obj, "picture", "avatar", "avatar_url", "profile_image_url")
        return LogtoProfile(
            nickname = nickname.trim(),
            avatarUrl = avatar.trim(),
            username = username.trim(),
            email = email.trim(),
        )
    }

    private fun firstText(obj: JSONObject, vararg keys: String): String {
        for (key in keys) {
            if (!obj.has(key) || obj.isNull(key)) continue
            val value = obj.opt(key)
            if (value is String && value.trim().isNotBlank()) return value.trim()
        }
        return ""
    }
}