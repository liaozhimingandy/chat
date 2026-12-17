package com.aim.core.sdk

import com.aim.core.common.AimError
import com.aim.core.model.AppSession
import com.aim.core.model.AimUser
import com.aim.core.model.ServerConfig
import com.aim.core.storage.JwtUtils
import com.aim.core.storage.SessionVault
import com.aim.core.storage.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import javax.inject.Inject
import javax.inject.Singleton

sealed interface SessionState {
    data object Loading : SessionState
    data class SignedOut(val saved: List<AppSession>, val error: String? = null) : SessionState
    data class SignedIn(
        val user: AimUser,
        val session: AppSession,
        val switching: Boolean = false,
        val error: String? = null,
    ) : SessionState
}

@Singleton
class AuthRepository @Inject constructor(
    private val sdk: AimSdkManager,
    private val api: AimHttpApi,
    private val vault: SessionVault,
    private val settings: SettingsStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow<SessionState>(SessionState.Loading)
    val state: StateFlow<SessionState> = _state.asStateFlow()

    init {
        scope.launch {
            sdk.signals.collect { signal ->
                when (signal.type) {
                    "im.conn.kicked_offline" -> onKickedOffline()
                    "OnUserTokenExpired", "OnUserTokenInvalid", "im.conn.user_token_expired", "im.conn.user_token_invalid" -> onTokenExpired()
                    "rtc.token.expiring" -> Unit // LiveKit token refresh is owned by Core/Engine; no client token refresh endpoint.
                }
            }
        }
        scope.launch { bootstrap() }
    }

    suspend fun bootstrap() {
        val cfg = settings.serverConfigOnce()
        api.configure(cfg.apiUrl, null)
        _state.value = SessionState.Loading
        val active = vault.activeSession()
        if (active == null) {
            _state.value = SessionState.SignedOut(vault.sessions())
            return
        }
        try {
            val users = api.getUsersInfo(listOf(active.userID), active.token)
            val user = users.firstOrNull() ?: throw AimError(AimError.AUTH, "Token 与用户不匹配或用户不存在")
            api.configure(cfg.apiUrl, active.token)
            withTimeout(30_000) { sdk.login(active.userID, active.token) }
            val session = active.copy(nickname = user.nickname, faceURL = user.faceURL)
            vault.upsert(session, makeActive = true)
            _state.value = SessionState.SignedIn(user, session)
        } catch (e: Throwable) {
            val err = sdk.mapError(e)
            if (err.code == AimError.AUTH || err.code == 1507 || err.code == 1506) {
                vault.remove(active.userID)
                _state.value = SessionState.SignedOut(vault.sessions(), "已保存的登录已失效：${err.message}")
            } else {
                _state.value = SessionState.SignedOut(vault.sessions(), "自动登录失败：${err.message}")
            }
        }
    }

    suspend fun loginWithBroker(userID: String, nickname: String, register: Boolean = false): Result<Unit> = runCatching {
        val uid = userID.trim()
        if (uid.isBlank()) throw AimError(1001, "请输入账号（用户ID）")
        _state.value = SessionState.Loading
        try {
            val cfg = settings.serverConfigOnce()
            val (token, brokerUser) = if (register) {
                api.brokerRegister(cfg.brokerUrl, uid, nickname.trim().ifBlank { uid }, "")
            } else {
                api.brokerLogin(cfg.brokerUrl, uid, nickname.trim())
            }
            api.configure(cfg.apiUrl, token)
            val users = api.getUsersInfo(listOf(uid), token)
            val user = users.firstOrNull() ?: brokerUser.copy(userID = uid)
            completeLogin(cfg, user.copy(nickname = user.nickname.ifBlank { brokerUser.nickname }), token)
        } catch (e: Throwable) {
            _state.value = SessionState.SignedOut(vault.sessions(), sdk.mapError(e).message)
            throw e
        }
    }

    suspend fun loginWithToken(rawToken: String, userIDHint: String = ""): Result<Unit> = runCatching {
        val token = rawToken.trim().replace(Regex("^Bearer\\s+", RegexOption.IGNORE_CASE), "")
        if (token.isBlank()) throw AimError(1001, "请输入 Token")
        _state.value = SessionState.Loading
        try {
            val claimUserId = JwtUtils.userId(token)
            val uid = userIDHint.trim().ifBlank { claimUserId }
            if (uid.isBlank()) throw AimError(1001, "无法从 Token 解析 UserID，请同时填写用户 ID")
            if (JwtUtils.platformId(token) == 10) throw AimError(1001, "管理员 Token 不能直接登录，请使用用户 Token")
            val cfg = settings.serverConfigOnce()
            api.configure(cfg.apiUrl, token)
            val users = api.getUsersInfo(listOf(uid), token)
            val user = users.firstOrNull() ?: throw AimError(1002, "用户 $uid 不存在或 Token 不匹配")
            completeLogin(cfg, user, token)
        } catch (e: Throwable) {
            _state.value = SessionState.SignedOut(vault.sessions(), sdk.mapError(e).message)
            throw e
        }
    }

    private suspend fun completeLogin(cfg: ServerConfig, user: AimUser, token: String) {
        api.configure(cfg.apiUrl, token)
        withTimeout(30_000) { sdk.login(user.userID, token) }
        val session = AppSession(user.userID, token, user.nickname, user.faceURL, JwtUtils.expiresAt(token))
        vault.upsert(session, makeActive = true)
        _state.value = SessionState.SignedIn(user, session)
    }

    suspend fun switchAccount(userID: String): Result<Unit> = runCatching {
        val target = vault.sessions().firstOrNull { it.userID == userID } ?: throw AimError(AimError.AUTH, "账号不存在")
        val current = (_state.value as? SessionState.SignedIn)
        _state.value = current?.copy(switching = true, error = null) ?: SessionState.Loading
        try {
            withTimeout(10_000) { sdk.logout() }
            val cfg = settings.serverConfigOnce()
            api.configure(cfg.apiUrl, target.token)
            val users = api.getUsersInfo(listOf(target.userID), target.token)
            val user = users.firstOrNull() ?: throw AimError(AimError.AUTH, "保存的 Token 已失效，请重新登录")
            vault.setActive(target.userID)
            withTimeout(30_000) { sdk.login(target.userID, target.token) }
            val session = target.copy(nickname = user.nickname, faceURL = user.faceURL)
            vault.upsert(session, makeActive = true)
            _state.value = SessionState.SignedIn(user, session)
        } catch (e: Throwable) {
            val err = sdk.mapError(e)
            if (err.code == AimError.AUTH || err.code == 1507) vault.remove(target.userID)
            val previous = current ?: SessionState.SignedOut(vault.sessions(), err.message)
            _state.value = when (val p = previous) {
                is SessionState.SignedIn -> p.copy(error = "切换账号失败：${err.message}")
                is SessionState.SignedOut -> p.copy(error = "切换账号失败：${err.message}")
                else -> SessionState.SignedOut(vault.sessions(), "切换账号失败：${err.message}")
            }
            throw e
        }
    }

    suspend fun logout() {
        val current = _state.value as? SessionState.SignedIn
        try {
            sdk.logout()
        } finally {
            api.token = ""
            if (current != null) vault.remove(current.user.userID)
            _state.value = SessionState.SignedOut(vault.sessions())
        }
    }

    suspend fun updateToken(rawToken: String): Result<Unit> = runCatching {
        val current = _state.value as? SessionState.SignedIn ?: throw AimError(AimError.AUTH, "未登录")
        val token = rawToken.trim().replace(Regex("^Bearer\\s+", RegexOption.IGNORE_CASE), "")
        if (token.isBlank()) throw AimError(1001, "Token 不能为空")
        val cfg = settings.serverConfigOnce()
        api.configure(cfg.apiUrl, token)
        val users = api.getUsersInfo(listOf(current.user.userID), token)
        if (users.none { it.userID == current.user.userID }) throw AimError(AimError.AUTH, "Token 与当前用户不匹配")
        sdk.setToken(token, JwtUtils.expiresAt(token))
        vault.updateToken(current.user.userID, token)
        val updated = current.session.copy(token = token, expiresAt = JwtUtils.expiresAt(token))
        _state.value = current.copy(session = updated, error = null)
    }

    suspend fun updateProfile(nickname: String, faceURL: String): Result<Unit> = runCatching {
        val current = _state.value as? SessionState.SignedIn ?: throw AimError(AimError.AUTH, "未登录")
        api.updateProfile(current.user.userID, nickname.trim(), faceURL.trim())
        val user = current.user.copy(nickname = nickname.trim(), faceURL = faceURL.trim())
        val session = current.session.copy(nickname = user.nickname, faceURL = user.faceURL)
        vault.upsert(session, makeActive = true)
        _state.value = current.copy(user = user, session = session)
    }

    fun clearError() {
        when (val s = _state.value) {
            is SessionState.SignedOut -> _state.value = s.copy(error = null)
            is SessionState.SignedIn -> _state.value = s.copy(error = null)
            else -> Unit
        }
    }

    private suspend fun onKickedOffline() {
        val current = _state.value as? SessionState.SignedIn ?: return
        runCatching { sdk.logout() }
        vault.remove(current.user.userID)
        _state.value = SessionState.SignedOut(vault.sessions(), "账号已在其他设备登录，请重新登录")
    }

    /** AIM Server currently exposes no user-token refresh endpoint; fail closed and require re-authentication. */
    private suspend fun onTokenExpired() {
        val current = _state.value as? SessionState.SignedIn ?: return
        runCatching { sdk.logout() }
        vault.remove(current.user.userID)
        _state.value = SessionState.SignedOut(vault.sessions(), "登录 Token 已过期或失效，请重新登录")
    }
}