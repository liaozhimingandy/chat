package com.aim.core.sdk

import com.aim.core.common.AimError
import com.aim.core.common.AimVoicePlayer
import com.aim.core.model.AppSession
import com.aim.core.model.AimUser
import com.aim.core.sdk.event.AimSdkEvent
import com.aim.core.storage.JwtUtils
import com.aim.core.storage.SessionVault
import com.aim.core.storage.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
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
    private val broker: AimTokenBrokerApi,
    private val vault: SessionVault,
    private val settings: SettingsStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow<SessionState>(SessionState.Loading)
    val state: StateFlow<SessionState> = _state.asStateFlow()

    init {
        scope.launch {
            sdk.events.collect { event ->
                when (event) {
                    is AimSdkEvent.Connection -> when (event.state) {
                        SdkConnectionState.KICKED -> onKickedOffline()
                        SdkConnectionState.TOKEN_EXPIRED -> onTokenExpired()
                        else -> Unit
                    }
                    is AimSdkEvent.User -> if (event.type == "im.user.self_updated") refreshSelf()
                    is AimSdkEvent.Rtc -> if (event.type == "rtc.token.expiring") Unit // LiveKit token refresh is owned by Core/Engine.
                    else -> Unit
                }
            }
        }
        scope.launch { bootstrap() }
    }

    suspend fun bootstrap() {
        _state.value = SessionState.Loading
        val all = vault.sessions()
        if (all.isEmpty()) {
            _state.value = SessionState.SignedOut(emptyList())
            return
        }
        // 默认账号 = 最后在主页运行的账号；若它已失效，再按最近保存顺序尝试其他已保存账号。
        val candidates = buildList {
            vault.defaultSession()?.let { add(it) }
            all.asReversed().forEach { s -> if (none { it.userID == s.userID }) add(s) }
        }
        var lastError: String? = null
        for (candidate in candidates) {
            try {
                completeLogin(AimUser(candidate.userID, candidate.nickname, candidate.faceURL), candidate.token)
                return
            } catch (e: Throwable) {
                val err = sdk.mapError(e)
                runCatching { withTimeoutOrNull(4_000) { sdk.logout() } }
                if (err.code == AimError.AUTH || err.code == 1507 || err.code == 1506) {
                    vault.remove(candidate.userID)
                    lastError = "已保存的登录已失效：${err.message}"
                    continue
                }
                // 网络/服务端瞬时错误：保留已保存登录，避免下次重启丢失自动登录信息。
                _state.value = SessionState.SignedOut(vault.sessions(), "自动登录失败：${err.message}")
                return
            }
        }
        _state.value = SessionState.SignedOut(vault.sessions(), lastError ?: "没有可用的已保存登录")
    }

    /** 主页面真正展示当前账号时调用，持久化“最后在主页运行的账号”。 */
    fun onHomeEntered(userID: String) {
        if (userID.isNotBlank()) vault.setLastHomeUser(userID)
    }

    suspend fun loginWithBroker(userID: String, nickname: String, register: Boolean = false): Result<Unit> = runCatching {
        val uid = userID.trim()
        if (uid.isBlank()) throw AimError(1001, "请输入账号（用户ID）")
        _state.value = SessionState.Loading
        try {
            val cfg = settings.serverConfigOnce()
            val (token, brokerUser) = if (register) {
                broker.brokerRegister(cfg.brokerUrl, uid, nickname.trim().ifBlank { uid }, "")
            } else {
                broker.brokerLogin(cfg.brokerUrl, uid, nickname.trim())
            }
            completeLogin(brokerUser.copy(userID = uid), token)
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
            completeLogin(AimUser(uid, uid), token)
        } catch (e: Throwable) {
            _state.value = SessionState.SignedOut(vault.sessions(), sdk.mapError(e).message)
            throw e
        }
    }

    /**
     * Login is owned by SDK Core. After auth.login succeeds, the profile is read
     * from the SDK Core public user API; the broker response is only used as the
     * identity hint passed into login.
     */
    private suspend fun completeLogin(hint: AimUser, token: String): AimUser {
        val uid = hint.userID
        withTimeout(30_000) { sdk.login(uid, token) }
        // Cold-start profile fetch can return empty/fail before user sync completes. Login itself has
        // succeeded, so fall back to the saved identity instead of dropping the user back to AuthScreen;
        // refreshSelf() fills in the latest nickname/faceURL asynchronously.
        val fetched = runCatching {
            withTimeoutOrNull(6_000) { fetchUser(uid) }
        }.getOrNull()
        val user = fetched ?: hint.copy(nickname = hint.nickname.ifBlank { uid })
        val session = AppSession(user.userID, token, user.nickname, user.faceURL, JwtUtils.expiresAt(token))
        vault.upsert(session, makeActive = true)
        vault.setLastHomeUser(user.userID)
        _state.value = SessionState.SignedIn(user, session)
        if (fetched == null) {
            scope.launch { runCatching { refreshSelf() } }
        }
        return user
    }

    private suspend fun fetchUser(userID: String): AimUser? {
        val profile = sdk.ensureClient().user.usersInfo(listOf(userID)).firstOrNull { it.userID == userID } ?: return null
        return AimUser(profile.userID, profile.nickname, profile.faceURL, profile.createTime)
    }

    suspend fun switchAccount(userID: String): Result<Unit> = runCatching {
        val target = vault.sessions().firstOrNull { it.userID == userID } ?: throw AimError(AimError.AUTH, "账号不存在")
        val current = (_state.value as? SessionState.SignedIn)
        // Drop straight to Loading so the previous account's composables/repositories are disposed
        // before the SDK logs out; no old-account data stays visible during or after the switch.
        _state.value = SessionState.Loading
        try {
            withTimeout(10_000) { sdk.logout() }
            val hint = AimUser(target.userID, target.nickname, target.faceURL)
            completeLogin(hint, target.token)
        } catch (e: Throwable) {
            val err = sdk.mapError(e)
            if (err.code == AimError.AUTH || err.code == 1507) vault.remove(target.userID)
            val message = "切换账号失败：${err.message}"
            if (current != null) {
                // sdk.logout() may already have run, so restore the previous account with a real
                // login instead of showing a SignedIn UI backed by a logged-out SDK.
                val restored = runCatching {
                    completeLogin(AimUser(current.user.userID, current.user.nickname, current.user.faceURL), current.session.token)
                }
                if (restored.isSuccess) {
                    (_state.value as? SessionState.SignedIn)?.let { _state.value = it.copy(error = message) }
                } else {
                    runCatching { sdk.logout() }
                    _state.value = SessionState.SignedOut(
                        vault.sessions(),
                        "$message；恢复原账号失败，请重新登录",
                    )
                }
            } else {
                _state.value = SessionState.SignedOut(vault.sessions(), message)
            }
            throw e
        }
    }

    suspend fun logout() {
        val current = _state.value as? SessionState.SignedIn
        try {
            sdk.logout()
        } finally {
            runCatching { AimVoicePlayer.reset() }
            if (current != null) vault.remove(current.user.userID)
            _state.value = SessionState.SignedOut(vault.sessions())
        }
    }

    suspend fun updateToken(rawToken: String): Result<Unit> = runCatching {
        val current = _state.value as? SessionState.SignedIn ?: throw AimError(AimError.AUTH, "未登录")
        val token = rawToken.trim().replace(Regex("^Bearer\\s+", RegexOption.IGNORE_CASE), "")
        if (token.isBlank()) throw AimError(1001, "Token 不能为空")
        val expiresAt = JwtUtils.expiresAt(token)
        sdk.setToken(token, expiresAt)
        try {
            val user = fetchUser(current.user.userID) ?: throw AimError(AimError.AUTH, "Token 与当前用户不匹配")
            if (user.userID != current.user.userID) throw AimError(AimError.AUTH, "Token 与当前用户不匹配")
        } catch (e: Throwable) {
            runCatching { sdk.setToken(current.session.token, current.session.expiresAt) }
            throw e
        }
        vault.updateToken(current.user.userID, token)
        val updated = current.session.copy(token = token, expiresAt = expiresAt)
        _state.value = current.copy(session = updated, error = null)
    }

    suspend fun updateProfile(nickname: String, faceURL: String): Result<Unit> = runCatching {
        val current = _state.value as? SessionState.SignedIn ?: throw AimError(AimError.AUTH, "未登录")
        sdk.ensureClient().user.updateSelfInfo(nickname.trim(), faceURL.trim())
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

    private suspend fun refreshSelf() {
        val current = _state.value as? SessionState.SignedIn ?: return
        runCatching { fetchUser(current.user.userID) }
            .onSuccess { user ->
                if (user == null) return@onSuccess
                val session = current.session.copy(nickname = user.nickname, faceURL = user.faceURL)
                runCatching { vault.upsert(session, makeActive = true) }
                _state.value = current.copy(user = user, session = session, error = null)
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