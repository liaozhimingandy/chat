package com.aim.core.sdk

import android.app.Activity

import com.aim.core.common.AimError
import com.aim.core.common.NetworkStatus
import com.aim.core.common.AimVoicePlayer
import com.aim.core.model.AimDevice
import com.aim.core.model.AimDeviceEvent
import com.aim.core.model.AimDeviceEventsPage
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.json.JSONObject
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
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

    /** 后台周期续期任务：登录后常驻，登出 / 被踢 / 会话失效时取消（对齐 iOS 的 token refresh loop）。 */
    private var tokenRefreshJob: Job? = null

    /** Token 失效自动恢复的频次保护：窗口内最多恢复 [MAX_TOKEN_RECOVER] 次。 */
    private var tokenRecoverCount = 0
    private var tokenRecoverWindowStart = 0L

    /** 会话代际：登出/被踢/失效恢复接管时 +1，用于作废仍在途的登录写回，避免旧会话把登录页顶掉。 */
    private val sessionEpoch = java.util.concurrent.atomic.AtomicLong(0)

    /** 账号内设备事件（网页端登录 / 某端被退出）的数据载荷，供消息页即时刷新设备提示。 */
    private val _deviceEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val deviceEvents: SharedFlow<String> = _deviceEvents.asSharedFlow()

    /** 设置同步：同一时刻只跑一次；记录已同步到的时间戳避免把拉取结果再回传成新修改。 */
    private val settingsSyncMutex = Mutex()
    @Volatile private var settingsSyncedUserID: String = ""
    @Volatile private var lastSyncedSettingsAt: Long = -1L

    init {
        scope.launch {
            sdk.events.collect { event ->
                when (event) {
                    is AimSdkEvent.Connection -> when (event.state) {
                        SdkConnectionState.KICKED -> onKickedOffline()
                        // 恢复过程要等网络刷新 Token，单独起协程，避免阻塞事件收集
                        SdkConnectionState.TOKEN_EXPIRED -> scope.launch { onTokenExpired() }
                        else -> Unit
                    }
                    is AimSdkEvent.User -> if (event.type == "im.user.self_updated") refreshSelf()
                    is AimSdkEvent.Rtc -> if (event.type == "rtc.token.expiring") Unit // LiveKit token refresh is owned by Core/Engine.
                    is AimSdkEvent.BusinessMessage -> handleBusinessEvent(event.raw)
                    else -> Unit
                }
            }
        }
        // 本机设置发生变化后自动上传；拉取/上传完成后对齐时间戳，避免回环。
        scope.launch {
            settings.syncUpdatedAt.distinctUntilChanged().collectLatest { ts ->
                if (ts <= 0) return@collectLatest
                kotlinx.coroutines.delay(700)
                val current = _state.value as? SessionState.SignedIn ?: return@collectLatest
                if (ts <= lastSyncedSettingsAt) return@collectLatest
                if (settingsSyncedUserID != current.user.userID) {
                    ensureSettingsSynced()
                    return@collectLatest
                }
                if (settings.syncUpdatedAtOnce() != ts) return@collectLatest
                runCatching { pushSettings(current) }
                    .onFailure { android.util.Log.w("AuthRepo", "settings auto upload failed uid=${current.user.userID} msg=${it.message}") }
            }
        }
        // 断网期间修改或登录的设置，在网络恢复后补一次同步。
        scope.launch {
            NetworkStatus.online.collect { online ->
                if (online) runCatching { ensureSettingsSynced() }
            }
        }
        scope.launch { bootstrap() }
    }

    private fun handleBusinessEvent(raw: String) {
        val obj = runCatching { JSONObject(raw) }.getOrNull()
        android.util.Log.i("AuthRepo", "business event raw=$raw parsed=${obj != null}")
        if (obj == null || obj.optString("key") != "auth.device") return
        val data = obj.optString("data")
        if (data.isNotBlank()) _deviceEvents.tryEmit(data)
    }

    /**
     * 登录后把 im_user.ex.settings 与本机设置对齐：
     * - 云端有配置且不旧于本机：拉取并覆盖本机（换机/重装后无缝恢复）；
     * - 云端为空或本机修改更新：上传本机配置。
     * 同步失败不影响登录，等网络恢复或下次修改时重试。
     */
    private suspend fun ensureSettingsSynced() {
        val current = _state.value as? SessionState.SignedIn ?: return
        if (!NetworkStatus.online.value) return
        settingsSyncMutex.withLock {
            val cur = _state.value as? SessionState.SignedIn ?: return
            val uid = cur.user.userID
            runCatching {
                val remote = sdkClient().auth.settings()
                val remoteAt = remote.updatedAt
                val values = remote.values.takeIf { it.length() > 0 }
                val localAt = settings.syncUpdatedAtOnce()
                // 换账号登录时，本机 settings_sync_updated_at 属于上一个账号，不能拿它和当前账号云端比新旧。
                val sameAccount = settings.syncOwnerOnce() == uid
                if (remoteAt > 0 && values != null && (!sameAccount || remoteAt >= localAt)) {
                    settings.applyRemoteSync(values, remoteAt)
                    lastSyncedSettingsAt = remoteAt
                    android.util.Log.i("AuthRepo", "settings pulled uid=$uid updatedAt=$remoteAt")
                } else {
                    val saved = sdkClient().auth.saveSettings(settings.syncSnapshot())
                    val savedAt = saved.updatedAt.takeIf { it > 0 } ?: System.currentTimeMillis()
                    val latest = settings.syncUpdatedAtOnce()
                    if (latest == localAt) settings.markSyncUpdatedAt(savedAt)
                    lastSyncedSettingsAt = savedAt
                    android.util.Log.i("AuthRepo", "settings uploaded uid=$uid updatedAt=$savedAt")
                }
                settings.markSyncOwner(uid)
                settingsSyncedUserID = uid
            }.onFailure {
                android.util.Log.w("AuthRepo", "settings sync failed uid=$uid msg=${it.message}")
            }
        }
    }

    private suspend fun pushSettings(current: SessionState.SignedIn) {
        val snapshotAt = settings.syncUpdatedAtOnce()
        val saved = sdkClient().auth.saveSettings(settings.syncSnapshot())
        val savedAt = saved.updatedAt.takeIf { it > 0 } ?: System.currentTimeMillis()
        // 上传期间用户又改了设置：保留更新的本机时间戳，让下一轮上传新值。
        if (settings.syncUpdatedAtOnce() == snapshotAt) settings.markSyncUpdatedAt(savedAt)
        lastSyncedSettingsAt = savedAt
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
                    // 后台的 token 失效恢复可能已经接管并给出了更明确的原因（如「登录已过期，请重新登录」）
                    val handled = _state.value as? SessionState.SignedOut
                    lastError = handled?.error ?: "已保存的登录已失效：${err.message}"
                    continue
                }
                // 网络/服务端瞬时错误：保持登录态并提示重连，绝不把用户退回登录页。
                val saved = vault.sessions().firstOrNull { it.userID == candidate.userID }
                if (saved != null) {
                    _state.value = SessionState.SignedIn(
                        AimUser(saved.userID, saved.nickname.ifBlank { saved.userID }, saved.faceURL),
                        saved,
                        // 离线冷启动属于预期场景：消息页已有断网横幅，不再叠加一条“网络异常”错误。
                        error = if (NetworkStatus.online.value) "网络异常，正在重连…" else null,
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
        // 离线启动时不尝试续期请求：直接沿用本地会话打开本地 SQLite，等待联网后再恢复。
        if (!NetworkStatus.online.value) return session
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

    /**
     * 启动后台周期续期（对齐 iOS：每 60 秒检查一次，剩余不足 2 分钟就主动刷新）。
     *
     * 只有冷启动与 TOKEN_EXPIRED 两条续期路径时，Access Token 两小时一到、恰好又发生
     * 断线重连，SDK 会先判定过期并登出再靠恢复重建会话，用户能感知到一次闪断。
     * 这里提前续期把这种情况消掉；续期失败不改变登录态，仍由 TOKEN_EXPIRED 兜底。
     */
    private fun ensureTokenRefreshLoop() {
        if (tokenRefreshJob?.isActive == true) return
        tokenRefreshJob = scope.launch {
            while (isActive) {
                delay(TOKEN_REFRESH_CHECK_INTERVAL_MS)
                runCatching { refreshTokenIfExpiringSoon() }
                    .onFailure { android.util.Log.w("AuthRepo", "periodic token refresh failed msg=${it.message}") }
            }
        }
    }

    private fun stopTokenRefreshLoop() {
        tokenRefreshJob?.cancel()
        tokenRefreshJob = null
    }

    /**
     * 剩余有效期不足 [TOKEN_REFRESH_AHEAD_MS] 时用 Refresh Token 换新令牌。
     * 与 [onTokenExpired] 共用 [refreshMutex]：恢复流程已经在跑就跳过，避免同一个 Refresh Token 被并发轮换。
     */
    private suspend fun refreshTokenIfExpiringSoon() {
        val current = _state.value as? SessionState.SignedIn ?: return
        if (!NetworkStatus.online.value) return
        val saved = vault.sessions().firstOrNull { it.userID == current.user.userID } ?: return
        if (saved.expiresAt <= 0L) return
        if (saved.expiresAt - System.currentTimeMillis() > TOKEN_REFRESH_AHEAD_MS) return
        if (saved.refreshToken.isBlank()) return
        if (!refreshMutex.tryLock()) return
        try {
            val epoch = sessionEpoch.get()
            val tokens = refreshTokenWithRetry(saved.refreshToken, saved.deviceId.ifBlank { device.deviceId() })
            // 刷新期间会话被登出 / 被踢 / 恢复流程接管：这次结果作废，不能写回旧会话。
            if (sessionEpoch.get() != epoch) return
            val renewed = saved.copy(
                token = tokens.accessToken,
                refreshToken = tokens.refreshToken.ifBlank { saved.refreshToken },
                expiresAt = JwtUtils.expiresAt(tokens.accessToken),
                deviceId = tokens.deviceID.ifBlank { saved.deviceId },
            )
            // 只更新会话记录，不改「最后在主页运行的账号」指针。
            vault.upsert(renewed, makeActive = false)
            sdk.setToken(renewed.token, renewed.expiresAt)
            val latest = _state.value as? SessionState.SignedIn
            if (latest != null && latest.user.userID == renewed.userID) {
                _state.value = latest.copy(session = renewed)
            }
            android.util.Log.i("AuthRepo", "periodic token refreshed uid=${renewed.userID} exp=${renewed.expiresAt}")
        } finally {
            refreshMutex.unlock()
        }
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
            // 先让 SDK 解析声明（claim 大小写、exp 单位、非 JWT 都由它兜住），
            // 失败才回落到本机解析，避免一次解析异常直接把用户挡在登录页外。
            val claims = runCatching { sdk.parseToken(token) }.getOrNull()
            val claimUserId = claims?.userID?.takeIf { it.isNotBlank() } ?: JwtUtils.userId(token)
            val uid = userIDHint.trim().ifBlank { claimUserId }
            if (uid.isBlank()) throw AimError(1001, "无法从 Token 解析 UserID，请同时填写用户 ID")
            val platformID = claims?.platformID?.takeIf { it > 0 } ?: JwtUtils.platformId(token)
            if (platformID == 10) throw AimError(1001, "管理员 Token 不能直接登录，请使用用户 Token")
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
        val epoch = sessionEpoch.get()
        withTimeout(30_000) { sdk.login(uid, token) }
        // Cold-start profile fetch can return empty/fail before user sync completes. Login itself has
        // succeeded, so fall back to the saved identity instead of dropping the user back to AuthScreen;
        // refreshSelf() fills in the latest nickname/faceURL asynchronously.
        // 无网络时直接跳过这次资料 RPC，避免无谓的 6 秒超时与请求尝试。
        val fetched = if (!NetworkStatus.online.value) null else runCatching {
            withTimeoutOrNull(6_000) { fetchUser(uid) }
        }.getOrNull()
        val user = fetched ?: hint.copy(nickname = hint.nickname.ifBlank { uid })
        // 登录过程中会话已被登出 / 被踢 / token 失效恢复接管：这次登录的结果作废，
        // 不能把旧会话重新写回 vault 和登录态（否则会出现「SDK 已失效但界面还停在主页面」）。
        if (sessionEpoch.get() != epoch) throw AimError(AimError.AUTH, "登录状态已失效，请重新登录")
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
        settingsSyncedUserID = ""
        lastSyncedSettingsAt = -1L
        _state.value = SessionState.SignedIn(user, session)
        // 登录成功后常驻后台续期，避免 Access Token 到点后因断线重连闪断一次。
        ensureTokenRefreshLoop()
        // 登录流程不等待设置同步；后台拉取云端配置或上传本机配置。
        scope.launch { runCatching { ensureSettingsSynced() } }
        if (fetched == null && NetworkStatus.online.value) {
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
            val user = completeLogin(
                AimUser(tokens.userID, tokens.userID),
                tokens.accessToken,
                refreshToken = tokens.refreshToken,
                deviceId = tokens.deviceID.ifBlank { device.deviceId() },
            )
            // 注册/首次登录：AIM 侧还没有昵称、头像时自动从账户中心同步一次。
            // 放后台执行，不拖慢登录；失败也不影响进入消息页（下次登录还会再试）。
            if (user.nickname.isBlank() || user.nickname == user.userID || user.faceURL.isBlank()) {
                scope.launch {
                    runCatching { withTimeoutOrNull(8_000) { syncAccountCenterProfile(force = false) } }
                }
            }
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

    /** 取 SDK 客户端：设备与设置都在「已登录」之后调用，Token 由 SDK 统一附带。 */
    private suspend fun sdkClient() = sdk.ensureClient()

    suspend fun devices(): Result<List<AimDevice>> = runCatching {
        _state.value as? SessionState.SignedIn ?: throw AimError(AimError.AUTH, "未登录")
        sdkClient().auth.devices().map { d ->
            AimDevice(
                deviceID = d.deviceID,
                deviceType = d.deviceType,
                deviceName = d.deviceName,
                platform = d.platform,
                lastActiveAt = d.lastActiveAt,
                status = d.status,
                isCurrent = d.isCurrent,
                lastLoginAt = d.lastLoginAt,
                firstLoginAt = d.firstLoginAt,
                osVersion = d.osVersion,
                appVersion = d.appVersion,
            )
        }
    }

    /** 补偿查询其它设备的登录事件；sinceMs=0 用于首次建立游标。 */
    suspend fun deviceLoginEvents(sinceMs: Long): Result<AimDeviceEventsPage> = runCatching {
        _state.value as? SessionState.SignedIn ?: throw AimError(AimError.AUTH, "未登录")
        val page = sdkClient().auth.deviceEvents(sinceMs)
        AimDeviceEventsPage(
            events = page.events.map { e ->
                AimDeviceEvent(
                    eventID = e.eventID,
                    action = e.action,
                    deviceID = e.deviceID,
                    deviceType = e.deviceType,
                    deviceName = e.deviceName,
                    platform = e.platform,
                    osVersion = e.osVersion,
                    appVersion = e.appVersion,
                    timestamp = e.timestamp,
                )
            },
            serverTime = page.serverTime,
        )
    }

    suspend fun revokeDevice(deviceId: String): Result<Unit> = runCatching {
        val current = _state.value as? SessionState.SignedIn ?: throw AimError(AimError.AUTH, "未登录")
        sdkClient().auth.revokeDevice(deviceId)
        // 撤销的正是当前设备：本地会话立即失效，不再尝试刷新。
        if (deviceId == current.session.deviceId) {
            sessionEpoch.incrementAndGet()
            try {
                runCatching { sdk.logout() }
            } finally {
                clearLocalLoginState("当前设备已退出登录")
            }
        }
    }

    suspend fun logoutAllDevices(): Result<Int> = runCatching {
        _state.value as? SessionState.SignedIn ?: throw AimError(AimError.AUTH, "未登录")
        val revoked = sdkClient().auth.logoutAll()
        sessionEpoch.incrementAndGet()
        try {
            runCatching { sdk.logout() }
        } finally {
            clearLocalLoginState("已退出全部设备")
        }
        revoked
    }

    /** 下线除当前手机外的其它设备，当前手机保持登录。 */
    suspend fun logoutOtherDevices(): Result<Int> = runCatching {
        _state.value as? SessionState.SignedIn ?: throw AimError(AimError.AUTH, "未登录")
        sdkClient().auth.revokeOtherDevices()
    }

    // ------------------------------------------------------------- 扫码授权 ---

    /** 扫码登录第 1 步：把二维码交给服务端，返回目标设备信息（不自动登录）。 */
    suspend fun scanLoginQr(qrContent: String): Result<QrLoginTarget> = runCatching {
        _state.value as? SessionState.SignedIn ?: throw AimError(AimError.AUTH, "请先登录后再扫码")
        val res = sdkClient().auth.qrScan(qrContent)
        QrLoginTarget(
            qrLoginID = res.qrLoginID,
            status = res.status,
            deviceType = res.deviceType,
            deviceName = res.deviceName,
            platform = res.platform,
            // 扫码接口不返回客户端版本，这里保持空串，与之前一致。
            osVersion = "",
            appVersion = "",
            requestedAt = res.createdAt,
            // 服务端只给到期时间点，这里换算成剩余秒数，供倒计时使用。
            expiresIn = runCatching {
                val expiresAt = java.time.OffsetDateTime.parse(res.expiresAt)
                (expiresAt.toInstant().toEpochMilli() - System.currentTimeMillis()) / 1000
            }.getOrDefault(0L).coerceAtLeast(0L),
        )
    }

    /** 扫码登录第 2 步：用户明确确认授权或拒绝。目标设备的 Token 由它自己轮询领取。 */
    suspend fun confirmLoginQr(qrLoginId: String, approve: Boolean): Result<String> = runCatching {
        _state.value as? SessionState.SignedIn ?: throw AimError(AimError.AUTH, "请先登录后再确认")
        sdkClient().auth.qrConfirm(qrLoginId, approve)
    }

    /**
     * 从账户中心（Logto）同步个人资料到 AIM：昵称 + 头像。
     *
     * @param force false = 只在 AIM 资料缺失（昵称空/等于 AIM ID，或头像为空）时补齐，
     *              用于注册/首次登录自动同步；true = 用户在「设置 / 个人资料」里主动同步，
     *              用账户中心里的昵称、头像覆盖 AIM 当前资料（账户中心没填的字段保持不动）。
     * @return 可直接展示给用户的提示文案；无需更新时返回空串。
     */
    suspend fun syncAccountCenterProfile(force: Boolean): Result<String> = runCatching {
        val current = _state.value as? SessionState.SignedIn ?: throw AimError(AimError.AUTH, "未登录")
        if (!logto.isAuthenticated()) {
            if (!force) return@runCatching ""
            throw AimError(AimError.AUTH, "当前账号不是通过账户中心登录的，无法同步资料")
        }
        val profile = logto.fetchProfile() ?: throw AimError(AimError.NETWORK, "未能从账户中心获取到资料，请检查网络后重试")
        val uid = current.user.userID
        val curNick = current.user.nickname.trim()
        val curFace = current.user.faceURL.trim()
        val srcNick = profile.nickname.trim()
        val srcFace = profile.avatarUrl.trim()
        val nickMissing = curNick.isBlank() || curNick == uid
        val wantNick = when {
            srcNick.isBlank() -> curNick.ifBlank { uid }
            force -> srcNick
            nickMissing -> srcNick
            else -> curNick
        }
        val wantFace = when {
            srcFace.isBlank() -> curFace
            force -> srcFace
            curFace.isBlank() -> srcFace
            else -> curFace
        }
        if (wantNick == curNick && wantFace == curFace) {
            return@runCatching when {
                force && srcNick.isBlank() && srcFace.isBlank() -> "账户中心还没有填写昵称或头像"
                force -> "账户中心资料与当前资料一致，无需更新"
                else -> ""
            }
        }
        updateProfile(wantNick, wantFace).getOrThrow()
        android.util.Log.i("AuthRepo", "account center profile synced uid=$uid force=$force nick=${wantNick != curNick} face=${wantFace != curFace}")
        if (force) "已从账户中心同步资料" else ""
    }

    /** 退出时同时撤销服务端会话并清理本地 Logto 状态。 */
    suspend fun signOutEverywhere() {
        runCatching { logoutAllDevices() }
        runCatching { logto.signOut() }
        runCatching { logout() }
    }

    private suspend fun fetchUser(userID: String): AimUser? {
        val profile = sdk.ensureClient().user.usersInfo(listOf(userID)).firstOrNull { it.userID == userID } ?: return null
        return AimUser(profile.userID, profile.nickname, profile.faceURL, profile.createTime, profile.userName)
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

    /** 登录页修改服务地址后调用：释放仍绑定旧地址的预热客户端，避免登录后连到旧服务器。 */
    suspend fun onServerConfigChanged() {
        sdk.onServerConfigChanged()
    }

    suspend fun logout() {
        sessionEpoch.incrementAndGet()
        stopTokenRefreshLoop()
        try {
            sdk.logout()
        } finally {
            clearLocalLoginState()
        }
    }

    /**
     * 退出登录后的统一本地清理：
     * - 清空 SessionVault 中保存的全部账号会话，避免登录页/冷启动继续用旧缓存自动登录；
     * - 清理 Logto SDK 持久化 Token、内存实例与 WebView 登录态，下一次登录必须重新选择/输入账号；
     * - 切回未登录状态（不再携带残留的已保存账号列表）。
     */
    private suspend fun clearLocalLoginState(message: String? = null) = withContext(NonCancellable) {
        settingsSyncedUserID = ""
        lastSyncedSettingsAt = -1L
        runCatching { AimVoicePlayer.reset() }
        vault.clear()
        runCatching { logto.signOut() }
        _state.value = SessionState.SignedOut(emptyList(), message)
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

    // ---- 公开用户名（user_name）----
    //
    // 约定：用户名可空、全局唯一、大小写不敏感；唯一性与格式由服务端判定，
    // 这里只透传结果并同步本地用户资料，不在客户端实现第二套规则。

    /** 读取自己的用户名；空串表示未设置（不是错误）。 */
    suspend fun loadUserName(): Result<String> = runCatching {
        val current = _state.value as? SessionState.SignedIn ?: throw AimError(AimError.AUTH, "未登录")
        val state = sdk.ensureClient().user.userName()
        val name = if (state.set) state.userName else ""
        if (current.user.userName != name) {
            _state.value = current.copy(user = current.user.copy(userName = name))
        }
        name
    }

    /**
     * 设置或修改自己的用户名；[userName] 传空串表示清除。
     * 失败（格式非法 / 重名 / 保留字）时抛错，原用户名保持不变。
     */
    suspend fun setUserName(userName: String): Result<String> = runCatching {
        val current = _state.value as? SessionState.SignedIn ?: throw AimError(AimError.AUTH, "未登录")
        val state = sdk.ensureClient().user.setUserName(userName.trim())
        val name = if (state.set) state.userName else ""
        _state.value = current.copy(user = current.user.copy(userName = name))
        // 用户名不影响 user_id / account_id / 好友 / 群组 / 历史消息；
        // 这里只回读一次公开资料，保证改了名之后本端展示与其它端一致。
        runCatching { refreshSelf() }
        name
    }

    /** 用户名可用性检查（交互辅助）；返回 available/reason/normalized。 */
    suspend fun checkUserName(userName: String): Result<im.aim.sdk.AIMUserNameCheck> = runCatching {
        sdk.ensureClient().user.checkUserName(userName.trim())
    }

    /** 按用户名精确搜索用户；未命中返回 null。 */
    suspend fun findUserByUserName(userName: String): Result<AimUser?> = runCatching {
        val profile = sdk.ensureClient().user.findByUserName(userName.trim()) ?: return@runCatching null
        AimUser(profile.userID, profile.nickname, profile.faceURL, profile.createTime, profile.userName)
    }

    fun clearError() {
        when (val s = _state.value) {
            is SessionState.SignedOut -> _state.value = s.copy(error = null)
            is SessionState.SignedIn -> _state.value = s.copy(error = null)
            else -> Unit
        }
    }

    private suspend fun refreshSelf() {
        if (!NetworkStatus.online.value) return
        val current = _state.value as? SessionState.SignedIn ?: return
        val epoch = sessionEpoch.get()
        runCatching { fetchUser(current.user.userID) }
            .onSuccess { user ->
                if (user == null) return@onSuccess
                // 资料回写期间会话可能已被登出 / token 失效恢复接管：不能把旧会话写回去
                if (sessionEpoch.get() != epoch) return@onSuccess
                val session = current.session.copy(nickname = user.nickname, faceURL = user.faceURL)
                runCatching { vault.upsert(session, makeActive = true) }
                _state.value = current.copy(user = user, session = session, error = null)
            }
    }

    private suspend fun onKickedOffline() {
        val current = _state.value as? SessionState.SignedIn ?: return
        sessionEpoch.incrementAndGet()
        stopTokenRefreshLoop()
        settingsSyncedUserID = ""
        lastSyncedSettingsAt = -1L
        runCatching { sdk.logout() }
        withContext(NonCancellable) {
            vault.remove(current.user.userID)
            // 被其他设备顶下线后不再保留账户中心（Logto）登录态，否则本机点登录会直接静默
            // 复用旧的 Logto Token 回到原账号，既绕过了账户中心重新认证，也无法切换账号。
            runCatching { logto.signOut() }
        }
        _state.value = SessionState.SignedOut(vault.sessions(), "账号已在其他设备登录，请重新登录")
    }

    /**
     * AIM Access Token 过期 / 失效（网关握手或接口返回 1501/1502/1505/1507 等）。
     *
     * Go SDK 收到这类错误后会在内部自行登出：关闭本地 SQLite（aim.db）、重置 IM 资源，
     * 旧的 native Client 生命周期却仍停留在「已登录」，既不能再次 login 也没有重开数据库。
     * 之前这里只调用 setToken() 续期，SDK 实际上已经登出，界面却留在消息页继续读已关闭的
     * SQLite，于是「登录态失效」被表现成了 “sql: database is closed” 的 SQL 报错。
     *
     * 现在的处理：
     * 1. 用本地 Refresh Token 换新 Token（服务端同时轮换 Refresh Token）；
     * 2. 丢弃已失效的 native Client，用新 Token 重新登录（重新打开本地库、恢复长连接），
     *    成功后页面不变、用户无感；
     * 3. Refresh Token 也不可用时才回到登录页并给出明确原因；
     *    网络类错误保留本地会话，下次冷启动仍可自动恢复。
     */
    private suspend fun onTokenExpired() {
        // 离线属于正常场景：保留本地登录态和会话库，等网络恢复后再由网关重新校验。
        if (!NetworkStatus.online.value) return
        // 同一时刻只跑一次恢复：网关拒连时可能连续发出多次 token 失效事件
        if (!refreshMutex.tryLock()) return
        try {
            val current = _state.value as? SessionState.SignedIn ?: return
            val uid = current.user.userID
            val now = System.currentTimeMillis()
            if (now - tokenRecoverWindowStart > TOKEN_RECOVER_WINDOW_MS) {
                tokenRecoverWindowStart = now
                tokenRecoverCount = 0
            }
            android.util.Log.i("AuthRepo", "token expired uid=$uid recoverCount=$tokenRecoverCount")
            if (tokenRecoverCount >= MAX_TOKEN_RECOVER) {
                // 连续恢复后又被判定失效（服务端持续拒绝）：不再「恢复→失效」死循环，回到登录页
                android.util.Log.w("AuthRepo", "token recover gave up uid=$uid")
                abandonSession(uid, "登录已过期，请重新登录", keepSaved = false)
                return
            }
            tokenRecoverCount++

            val saved = vault.sessions().firstOrNull { it.userID == uid }
            val refreshToken = saved?.refreshToken.orEmpty()
            val deviceId = saved?.deviceId?.ifBlank { device.deviceId() } ?: device.deviceId()
            if (refreshToken.isBlank()) {
                android.util.Log.w("AuthRepo", "token recover failed uid=$uid reason=no_refresh_token")
                abandonSession(uid, "登录已过期，请重新登录", keepSaved = false)
                return
            }
            val recovered = runCatching {
                val tokens = refreshTokenWithRetry(refreshToken, deviceId)
                // Go SDK 已自行登出并关闭本地 SQLite，旧 Client 不能复用：
                // 丢弃后重新创建干净的 Client，用新 Token 重新登录（重新打开本地库、恢复长连接）。
                sdk.resetForRelogin()
                completeLogin(
                    current.user,
                    tokens.accessToken,
                    refreshToken = tokens.refreshToken.ifBlank { refreshToken },
                    deviceId = tokens.deviceID.ifBlank { saved?.deviceId.orEmpty() }.ifBlank { deviceId },
                )
            }
            recovered.onSuccess {
                android.util.Log.i("AuthRepo", "token recovered uid=$uid")
            }.onFailure { e ->
                val err = sdk.mapError(e)
                android.util.Log.w("AuthRepo", "token recover failed uid=$uid code=${err.code} msg=${err.message}", e)
                if (isTransientError(err)) {
                    // 网络类错误：Refresh Token 未必真的失效，保留本地会话，下次冷启动仍可自动恢复
                    abandonSession(uid, "网络异常，登录状态已失效，请检查网络后重新登录", keepSaved = true)
                } else {
                    abandonSession(uid, "登录已过期，请重新登录", keepSaved = false)
                }
            }
        } finally {
            refreshMutex.unlock()
        }
    }

    /** 当前会话已不可恢复：丢弃失效的 SDK 客户端并回到登录页（绝不清理本地聊天数据库）。 */
    private suspend fun abandonSession(uid: String, message: String, keepSaved: Boolean) {
        sessionEpoch.incrementAndGet()
        stopTokenRefreshLoop()
        settingsSyncedUserID = ""
        lastSyncedSettingsAt = -1L
        runCatching { sdk.resetForRelogin() }
        if (!keepSaved) {
            withContext(NonCancellable) {
                vault.remove(uid)
                // 登录态确定失效时同步清掉 Logto 账户中心缓存，重新登录必须重新走账户中心认证。
                runCatching { logto.signOut() }
            }
        }
        _state.value = SessionState.SignedOut(vault.sessions(), message)
    }

    /** 用 Refresh Token 换新 Token；网络类错误重试一次，认证类错误立即失败。 */
    private suspend fun refreshTokenWithRetry(refreshToken: String, deviceId: String): AimTokens {
        var last: Throwable? = null
        for (attempt in 0 until 2) {
            try {
                val cfg = settings.serverConfigOnce()
                val tokens = authApi.refresh(cfg.apiUrl, refreshToken, deviceId)
                if (tokens.accessToken.isBlank()) throw AimError(AimError.AUTH, "刷新未返回新的 Access Token")
                return tokens
            } catch (e: Throwable) {
                last = e
                if (attempt == 1 || !isTransientError(sdk.mapError(e))) throw e
                kotlinx.coroutines.delay(1_500)
            }
        }
        throw last ?: AimError(AimError.NETWORK, "刷新登录态失败")
    }

    private fun isTransientError(err: AimError): Boolean =
        err.kind == "network" || err.code == AimError.NETWORK || err.retryable

    private companion object {
        /** 短时间内允许的 token 自动恢复次数：防止服务端持续拒绝时无限「恢复→失效」循环 */
        const val MAX_TOKEN_RECOVER = 3
        const val TOKEN_RECOVER_WINDOW_MS = 60_000L

        /** 周期续期检查间隔（与 iOS 对齐：60 秒一次）。 */
        const val TOKEN_REFRESH_CHECK_INTERVAL_MS = 60_000L

        /** 距过期不足该时长就提前续期（Access Token 有效期 120 分钟）。 */
        const val TOKEN_REFRESH_AHEAD_MS = 120_000L
    }
}