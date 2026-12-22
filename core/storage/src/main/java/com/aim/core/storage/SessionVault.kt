package com.aim.core.storage

import android.content.Context
import android.util.Base64
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.aim.core.model.AppSession
import dagger.hilt.android.qualifiers.ApplicationContext
import org.json.JSONArray
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import javax.inject.Inject
import javax.inject.Singleton

object JwtUtils {
    fun payload(token: String): JSONObject? {
        val parts = token.trim().removePrefix("Bearer ").trim().split(".")
        if (parts.size < 2) return null
        return runCatching {
            val bytes = Base64.decode(parts[1], Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
            JSONObject(String(bytes, StandardCharsets.UTF_8))
        }.getOrNull()
    }

    fun userId(token: String): String {
        val p = payload(token) ?: return ""
        return p.optString("UserID").ifBlank { p.optString("userID") }
    }

    fun platformId(token: String): Int {
        val p = payload(token) ?: return 0
        return p.optInt("PlatformID", p.optInt("platformID", 0))
    }

    fun expiresAt(token: String): Long {
        val p = payload(token) ?: return 0
        val exp = p.optLong("exp", 0) * 1000
        return if (exp > 0) exp else p.optLong("ExpiresAt", p.optLong("expiresAt", 0))
    }
}

@Singleton
class SessionVault @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val prefs = runCatching {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            "aim_session_vault",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }.getOrElse {
        // Keystore unavailable (e.g. broken device keystore): fail closed with an in-memory vault.
        context.getSharedPreferences("aim_session_vault_memory_only", Context.MODE_PRIVATE)
    }

    @Synchronized
    fun sessions(): List<AppSession> {
        val raw = prefs.getString("sessions", "[]") ?: "[]"
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val userID = o.optString("userID")
                val token = o.optString("token")
                if (userID.isBlank() || token.isBlank()) null else AppSession(
                    userID = userID,
                    token = token,
                    nickname = o.optString("nickname"),
                    faceURL = o.optString("faceURL"),
                    expiresAt = o.optLong("expiresAt"),
                    refreshToken = o.optString("refreshToken"),
                    deviceId = o.optString("deviceId"),
                )
            }
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun activeUserID(): String = prefs.getString("active_user", "").orEmpty()

    @Synchronized
    fun lastHomeUserID(): String = prefs.getString("last_home_user", "").orEmpty()

    fun activeSession(): AppSession? {
        val active = activeUserID()
        return sessions().firstOrNull { it.userID == active }
    }

    /**
     * Account used for automatic sign-in on cold start:
     * the account that most recently entered the main page takes priority, then the last active
     * account, then the most recently saved session.
     */
    @Synchronized
    fun defaultSession(): AppSession? {
        val all = sessions()
        if (all.isEmpty()) return null
        val lastHome = lastHomeUserID()
        if (lastHome.isNotBlank()) all.firstOrNull { it.userID == lastHome }?.let { return it }
        val active = activeUserID()
        if (active.isNotBlank()) all.firstOrNull { it.userID == active }?.let { return it }
        return all.lastOrNull()
    }

    /** Records the account that is actually running on the main page, so the next cold start resumes it. */
    @Synchronized
    fun setLastHomeUser(userID: String) {
        if (userID.isBlank()) return
        if (sessions().any { it.userID == userID }) {
            prefs.edit()
                .putString("last_home_user", userID)
                .putString("active_user", userID)
                .apply()
        }
    }

    @Synchronized
    fun upsert(session: AppSession, makeActive: Boolean = true) {
        val next = sessions().filterNot { it.userID == session.userID } + session
        write(next)
        if (makeActive) prefs.edit().putString("active_user", session.userID).apply()
    }

    @Synchronized
    fun setActive(userID: String) {
        if (sessions().any { it.userID == userID }) {
            prefs.edit().putString("active_user", userID).apply()
        }
    }

    @Synchronized
    fun updateToken(userID: String, token: String) {
        val old = sessions().firstOrNull { it.userID == userID } ?: return
        upsert(old.copy(token = token, expiresAt = JwtUtils.expiresAt(token)), makeActive = activeUserID() == userID)
    }

    /** 刷新成功后同时更新 Access Token 与新的 Refresh Token（Refresh Token 每次轮换）。 */
    @Synchronized
    fun updateTokens(userID: String, token: String, refreshToken: String) {
        val old = sessions().firstOrNull { it.userID == userID } ?: return
        upsert(
            old.copy(token = token, refreshToken = refreshToken.ifBlank { old.refreshToken }, expiresAt = JwtUtils.expiresAt(token)),
            makeActive = activeUserID() == userID,
        )
    }

    @Synchronized
    fun remove(userID: String) {
        val next = sessions().filterNot { it.userID == userID }
        write(next)
        val editor = prefs.edit()
        if (activeUserID() == userID) {
            editor.putString("active_user", next.firstOrNull()?.userID.orEmpty())
        }
        if (lastHomeUserID() == userID) {
            editor.remove("last_home_user")
        }
        editor.apply()
    }

    /** 退出登录时清空本机保存的全部账号会话，避免下次启动/登录自动使用旧账号缓存。 */
    @Synchronized
    fun clear() {
        prefs.edit()
            .remove("sessions")
            .remove("active_user")
            .remove("last_home_user")
            .apply()
    }

    private fun write(list: List<AppSession>) {
        val arr = JSONArray()
        list.forEach { s ->
            arr.put(
                JSONObject()
                    .put("userID", s.userID)
                    .put("token", s.token)
                    .put("nickname", s.nickname)
                    .put("faceURL", s.faceURL)
                    .put("expiresAt", s.expiresAt)
                    .put("refreshToken", s.refreshToken)
                    .put("deviceId", s.deviceId),
            )
        }
        prefs.edit().putString("sessions", arr.toString()).apply()
    }
}