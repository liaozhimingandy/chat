package com.aim.core.sdk

import android.app.Activity

import com.aim.core.common.AimError
import com.aim.core.common.AimVoicePlayer
import com.aim.core.model.AimDevice
import com.aim.core.model.AimTokens
import com.aim.core.model.AppSession
import com.aim.core.model.AimUser
import com.aim.core.model.QrLoginTarget
import com.aim.core.sdk.event.AimSdkEvent
import com.aim.core.storage.DeviceIdentity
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
    private val authApi: AimAuthApi,
    private val logto: LogtoAuthManager,
    private val device: DeviceIdentity,
    private val vault: SessionVault,
    private val settings: SettingsStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow<SessionState>(SessionState.Loading)
    val state: StateFlow<SessionState> = _state.asStateFlow()

    /** 同一时刻只允许一个刷新请求，避免 TOKEN_EXPIRED 事件风暴把 Refresh Token 轮换用旧。 */
    private val refreshMutex = Mutex()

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
        val all = vault.sessions()
        // 冷启动排障用：能看到是「没有本地会话」还是「SDK 登录失败」
        android.util.Log.i("AimBoot", "bootstrap sessions=${all.size}")
        if (all.isEmpty()) {
            _state.value = SessionState.SignedOut(emptyList())
            return
        }
        // 默认账号 = 最后在主页运行的账号；若它已失效，再按最近保存顺序尝试其他已保存账号。
        val candidates = buildList {
            vault.defaultSession()?.let { add(it) }
            all.asReversed().forEach { s -> if (none { it.userID == s.userID }) add(s) }
        }
        // 微信式登录态：只要用户没主动退出，就直接用本地会话进入主界面，SDK 登录在后台完成。
        // 这样冷启动/后台进程被回收后返回前台，都不会再闪「正在恢复登录状态」。
        candidates.firstOrNull()?.let { cached ->
            _state.value = SessionState.SignedIn(
                AimUser(cached.userID, cached.nickname.ifBlank { cached.userID }, cached.faceURL),
                cached,
            )
        }
        var lastError: String? = null
        for (candidate in candidates) {
            try {
                // 冷启动时 Access Token 可能已过期：先用 Refresh Token 续期，避免把用户退回登录页。
                val ready = renewIfExpired(candidate)
                completeLogin(
                    AimUser(ready.userID, ready.nickname, ready.faceURL),
                    ready.token,
                    refreshToken = ready.refreshToken,
                    deviceId = ready.deviceId,
                )
                android.util.Log.i("AimBoot", "login ok uid=${ready.userID} sdkUser=${sdk.currentUserID()}")
                return
            } catch (e: Throwable) {
                val err = sdk.mapError(e)
                android.util.Log.w("AimBoot", "login failed uid=${candidate.userID} code=${err.code} msg=${err.message}", e)
                runCatching { withTimeoutOrNull(4_000) { sdk.logout() } }
                if (err.code == AimError.AUTH || err.code == 1507 || err.code == 1506) {
                    vault.remove(candidate.userID)
                    lastError = "已保存的登录已失效：${err.message}"
                    continue
                }
                // 网络/服务端瞬时错误：保持登录态并提示重连，绝不把用户退回登录页。
                val saved = vault.sessions().firstOrNull { it.userID == candidate.userID }
                if (saved != null) {
                    _state.value = SessionState.SignedIn(
                        AimUser(saved.userID, saved.nickname.ifBlank { saved.userID }, saved.faceURL),
                        saved,
                        error = "网络异常，正在重连…",
                    )
                } else {
                    _state.value = SessionState.SignedOut(vault.sessions(), "自动登录失败：${err.message}")
                }
                return
            }
        }
        _state.value = SessionState.SignedOut(vault.sessions(), lastError ?: "没有可用的已保存登录")
    }

    /** 主页面真正展示当前账号时调用，持久化“最后在主页运行的账号”。 */
    fun onHomeEntered(userID: String) {
        if (userID.isNotBlank()) vault.setLastHomeUser(userID)
    }

    /**
     * 冷启动续期：只对「Access Token 已过期或 60 秒内过期，且本地有 Refresh Token」的会话调用。
     * 续期成功后把新 Token 写回本地会话，其它情况原样返回。
     */
    private suspend fun renewIfExpired(session: AppSession): AppSession {
        val expiringSoon = session.expiresAt in 1..(System.currentTimeMillis() + 60_000)
        if (!expiringSoon || session.refreshToken.isBlank()) return session
        return runCatching {
            val cfg = settings.serverConfigOnce()
            val tokens = authApi.refresh(cfg.apiUrl, session.refreshToken, session.deviceId)
            val renewed = session.copy(
                token = tokens.accessToken,
                refreshToken = tokens.refreshToken.ifBlank { session.refreshToken },
                expiresAt = JwtUtils.expiresAt(tokens.accessToken),
                deviceId = tokens.deviceID.ifBlank { session.deviceId },
            )
            vault.upsert(renewed, makeActive = false)
            renewed
        }.getOrDefault(session)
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
    private suspend fun completeLogin(hint: AimUser, token: String, refreshToken: String = "", deviceId: String = ""): AimUser {
        val uid = hint.userID
        withTimeout(30_000) { sdk.login(uid, token) }
        // Cold-start profile fetch can return empty/fail before user sync completes. Login itself has
        // succeeded, so fall back to the saved identity instead of dropping the user back to AuthScreen;
        // refreshSelf() fills in the latest nickname/faceURL asynchronously.
        val fetched = runCatching {
            withTimeoutOrNull(6_000) { fetchUser(uid) }
        }.getOrNull()
        val user = fetched ?: hint.copy(nickname = hint.nickname.ifBlank { uid })
        val session = AppSession(
            userID = user.userID,
            token = token,
            nickname = user.nickname,
            faceURL = user.faceURL,
            expiresAt = JwtUtils.expiresAt(token),
            refreshToken = refreshToken,
            deviceId = deviceId,
        )
        vault.upsert(session, makeActive = true)
        vault.setLastHomeUser(user.userID)
        _state.value = SessionState.SignedIn(user, session)
        if (fetched == null) {
            scope.launch { runCatching { refreshSelf() } }
        }
        return user
    }

    // ------------------------------------------------------------------ Logto ---

    /**
     * Android 唯一的账户登录入口：Logto（OIDC + PKCE）→ AIM Server 换取 AIM Token → SDK 登录。
     *
     * 登录成功后本地只保存 AIM Access / Refresh Token、DeviceID 与 AIM UserID；
     * Logto Token 交给服务端验证后即被丢弃，不进入 IM 业务链路。
     */
    suspend fun loginWithLogto(activity: Activity, appVersion: String): Result<Unit> = runCatching {
        _state.value = SessionState.Loading
        try {
            val logtoToken = logto.signIn(activity)
            val cfg = settings.serverConfigOnce()
            val tokens = authApi.exchangeLogto(cfg.apiUrl, logtoToken, device.describe(appVersion))
            if (tokens.userID.isBlank() || tokens.accessToken.isBlank()) {
                throw AimError(AimError.AUTH, "认证服务未返回 AIM Token")
            }
            completeLogin(
                AimUser(tokens.userID, tokens.userID),
                tokens.accessToken,
                refreshToken = tokens.refreshToken,
                deviceId = tokens.deviceID.ifBlank { device.deviceId() },
            )
        } catch (e: Throwable) {
            _state.value = SessionState.SignedOut(vault.sessions(), sdk.mapError(e).message)
            throw e
        }
    }

    /**
     * 用 AIM Refresh Token 换新的 Access Token（服务端会轮换 Refresh Token）。
     * 失败即认为会话不可恢复，调用方需要提示重新登录。
     */
    suspend fun refreshAimToken(): Result<Unit> = refreshMutex.withLock {
        runCatching {
            val current = _state.value as? SessionState.SignedIn ?: throw AimError(AimError.AUTH, "未登录")
            val saved = vault.sessions().firstOrNull { it.userID == current.user.userID }
            val refreshToken = saved?.refreshToken.orEmpty()
            val deviceId = saved?.deviceId?.ifBlank { device.deviceId() } ?: device.deviceId()
            if (refreshToken.isBlank()) throw AimError(AimError.AUTH, "本地没有 Refresh Token")
            val cfg = settings.serverConfigOnce()
            val tokens = authApi.refresh(cfg.apiUrl, refreshToken, deviceId)
            if (tokens.accessToken.isBlank()) throw AimError(AimError.AUTH, "刷新未返回新的 Access Token")
            sdk.setToken(tokens.accessToken, JwtUtils.expiresAt(tokens.accessToken))
            vault.updateTokens(current.user.userID, tokens.accessToken, tokens.refreshToken)
            val session = current.session.copy(
                token = tokens.accessToken,
                refreshToken = tokens.refreshToken.ifBlank { refreshToken },
                expiresAt = JwtUtils.expiresAt(tokens.accessToken),
            )
            _state.value = current.copy(session = session, error = null)
        }
    }

    // ------------------------------------------------------------- 设备管理 ---

    suspend fun devices(): Result<List<AimDevice>> = runCatching {
        val current = _state.value as? SessionState.SignedIn ?: throw AimError(AimError.AUTH, "未登录")
        val cfg = settings.serverConfigOnce()
        authApi.listDevices(cfg.apiUrl, current.session.token)
    }

    suspend fun revokeDevice(deviceId: String): Result<Unit> = runCatching {
        val current = _state.value as? SessionState.SignedIn ?: throw AimError(AimError.AUTH, "未登录")
        val cfg = settings.serverConfigOnce()
        authApi.revokeDevice(cfg.apiUrl, current.session.token, deviceId)
        // 撤销的正是当前设备：本地会话立即失效，不再尝试刷新。
        if (deviceId == current.session.deviceId) {
            runCatching { sdk.logout() }
            vault.remove(current.user.userID)
            _state.value = SessionState.SignedOut(vault.sessions(), "当前设备已退出登录")
        }
    }

    suspend fun logoutAllDevices(): Result<Int> = runCatching {
        val current = _state.value as? SessionState.SignedIn ?: throw AimError(AimError.AUTH, "未登录")
        val cfg = settings.serverConfigOnce()
        val revoked = authApi.logoutAll(cfg.apiUrl, current.session.token)
        runCatching { sdk.logout() }
        vault.remove(current.user.userID)
        _state.value = SessionState.SignedOut(vault.sessions(), "已退出全部设备")
        revoked
    }

    // ------------------------------------------------------------- 扫码授权 ---

    /** 扫码登录第 1 步：把二维码交给服务端，返回目标设备信息（不自动登录）。 */
    suspend fun scanLoginQr(qrContent: String): Result<QrLoginTarget> = runCatching {
        val current = _state.value as? SessionState.SignedIn ?: throw AimError(AimError.AUTH, "请先登录后再扫码")
        val cfg = settings.serverConfigOnce()
        authApi.scanQr(cfg.apiUrl, current.session.token, qrContent)
    }

    /** 扫码登录第 2 步：用户明确确认授权或拒绝。目标设备的 Token 由它自己轮询领取。 */
    suspend fun confirmLoginQr(qrLoginId: String, approve: Boolean): Result<String> = runCatching {
        val current = _state.value as? SessionState.SignedIn ?: throw AimError(AimError.AUTH, "请先登录后再确认")
        val cfg = settings.serverConfigOnce()
        authApi.confirmQr(cfg.apiUrl, current.session.token, qrLoginId, approve)
    }

    /** 退出时同时撤销服务端会话并清理本地 Logto 状态。 */
    suspend fun signOutEverywhere() {
        runCatching { logoutAllDevices() }
        runCatching { logto.signOut() }
        runCatching { logout() }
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
            completeLogin(hint, target.token, refreshToken = target.refreshToken, deviceId = target.deviceId)
        } catch (e: Throwable) {
            val err = sdk.mapError(e)
            if (err.code == AimError.AUTH || err.code == 1507) vault.remove(target.userID)
            val message = "切换账号失败：${err.message}"
            if (current != null) {
                // sdk.logout() may already have run, so restore the previous account with a real
                // login instead of showing a SignedIn UI backed by a logged-out SDK.
                val restored = runCatching {
                    completeLogin(
                        AimUser(current.user.userID, current.user.nickname, current.user.faceURL),
                        current.session.token,
                        refreshToken = current.session.refreshToken,
                        deviceId = current.session.deviceId,
                    )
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

    /** AIM Access Token 过期：先用 AIM Refresh Token 自动续期，刷新失败才要求重新登录。 */
    private suspend fun onTokenExpired() {
        val current = _state.value as? SessionState.SignedIn ?: return
        if (refreshAimToken().isSuccess) return
        val refreshed = vault.sessions().firstOrNull { it.userID == current.user.userID }
        if (refreshed != null && refreshed.refreshToken.isNotBlank()) {
            // 刷新失败可能只是网络问题：保持登录态并提示，不把用户直接踢回登录页。
            _state.value = current.copy(error = "Token 刷新失败，请检查网络")
            return
        }
        runCatching { sdk.logout() }
        vault.remove(current.user.userID)
        _state.value = SessionState.SignedOut(vault.sessions(), "登录已过期，请重新登录")
    }
}