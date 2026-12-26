package com.aim.core.sdk

import android.app.Application
import android.content.Context
import com.aim.core.common.AimError
import com.aim.core.model.AppSession
import com.aim.core.model.ServerConfig
import com.aim.core.sdk.event.AimConnectionListener
import com.aim.core.sdk.event.AimBusinessListener
import com.aim.core.sdk.event.AimConversationListener
import com.aim.core.sdk.event.AimErrorSource
import com.aim.core.sdk.event.AimFriendshipListener
import com.aim.core.sdk.event.AimGroupListener
import com.aim.core.sdk.event.AimLifecycleListener
import com.aim.core.sdk.event.AimMessageListener
import com.aim.core.sdk.event.AimRtcListener
import com.aim.core.sdk.event.AimSdkError
import com.aim.core.sdk.event.AimSdkEvent
import com.aim.core.sdk.event.AimSdkEventAdapter
import com.aim.core.sdk.event.AimUserListener
import com.aim.core.storage.AimSdkStorageConfig
import com.aim.core.storage.DeviceIdProvider
import com.aim.core.storage.EndpointHealer
import com.aim.core.storage.JwtUtils
import com.aim.core.storage.SettingsStore
import dagger.hilt.android.qualifiers.ApplicationContext
import im.aim.sdk.AIMClient
import im.aim.sdk.AIMConfig
import im.aim.sdk.AIMException
import im.aim.sdk.AIMIdentity
import im.aim.sdk.AIMLifecycle
import im.aim.sdk.AIMMediaEngine
import im.aim.sdk.AIMTokenClaims
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

enum class SdkConnectionState(val label: String) {
    CLOSED("未连接"), INITIALIZING("初始化中"), READY("已就绪"), CONNECTING("连接中"),
    RECONNECTING("重连中"), CONNECTED("已连接"), FAILED("连接失败"),
    TOKEN_EXPIRED("登录态失效"), DISCONNECTED("连接已断开"),
    KICKED("已在其他设备登录"), LOGGED_OUT("未登录"),
}

data class SdkSignal(
    val type: String,
    val key: String = "",
    val at: Long = 0,
    val payload: JSONObject? = null,
)

@Singleton
class AimSdkManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val storageConfig: AimSdkStorageConfig,
    private val deviceIdProvider: DeviceIdProvider,
    private val settingsStore: SettingsStore,
    private val eventAdapter: AimSdkEventAdapter,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val stateLock = Any()
    private val clientMutex = kotlinx.coroutines.sync.Mutex()
    private var client: AIMClient? = null
    /** 创建 [client] 时绑定的服务端地址；地址变化后必须重建客户端，不能继续复用旧句柄。 */
    private var clientConfig: ServerConfig? = null
    private var mediaEngine: AIMMediaEngine? = null
    private var lifecycle: AIMLifecycle? = null
    private var loginUserID: String = ""

    /**
     * 创建 native 客户端时使用的平台号。
     *
     * msggateway 会校验 WebSocket 请求里的 platformID 与 AIM Token 的 PlatformID claim 完全相等，
     * 不一致直接返回 `1502 TokenInvalidError token platform X != platformID Y`；SDK 收到 1502 会
     * 判定登录态失效并自动 logout，连带关闭本地 SQLite（消息页表现为 “database is closed”）。
     * 所以这里以 token 的 claim 为准（android=2 / ios=1 / web=5），缺省回退 Android。
     */
    private var clientPlatformID: Int = ANDROID_PLATFORM_ID

    val connectionState: StateFlow<SdkConnectionState> get() = eventAdapter.connectionState

    private val _identity = MutableStateFlow<AIMIdentity?>(null)
    val identity: StateFlow<AIMIdentity?> = _identity.asStateFlow()

    /** 已转换为 Kotlin 类型的统一事件流，供业务层直接 collect。 */
    val events: SharedFlow<AimSdkEvent> get() = eventAdapter.events

    /** 兼容旧调用方的信号流（新代码应直接使用 events / 各 Listener）。 */
    private val _signals = MutableSharedFlow<SdkSignal>(extraBufferCapacity = 128)
    val signals: SharedFlow<SdkSignal> = _signals.asSharedFlow()

    init {
        scope.launch {
            eventAdapter.events.collect { event ->
                _signals.emit(event.toSignal())
            }
        }
    }

    /** 当前实际生效的 HTTP API 地址；排障时用于在错误提示里显示，避免只看到“超时”不知道打向哪台服务器。 */
    fun currentApiUrl(): String = clientConfig?.apiUrl.orEmpty()

    fun addConnectionListener(listener: AimConnectionListener) = eventAdapter.addConnectionListener(listener)
    fun removeConnectionListener(listener: AimConnectionListener) = eventAdapter.removeConnectionListener(listener)
    fun addMessageListener(listener: AimMessageListener) = eventAdapter.addMessageListener(listener)
    fun removeMessageListener(listener: AimMessageListener) = eventAdapter.removeMessageListener(listener)
    fun addConversationListener(listener: AimConversationListener) = eventAdapter.addConversationListener(listener)
    fun removeConversationListener(listener: AimConversationListener) = eventAdapter.removeConversationListener(listener)
    fun addFriendshipListener(listener: AimFriendshipListener) = eventAdapter.addFriendshipListener(listener)
    fun removeFriendshipListener(listener: AimFriendshipListener) = eventAdapter.removeFriendshipListener(listener)
    fun addGroupListener(listener: AimGroupListener) = eventAdapter.addGroupListener(listener)
    fun removeGroupListener(listener: AimGroupListener) = eventAdapter.removeGroupListener(listener)
    fun addUserListener(listener: AimUserListener) = eventAdapter.addUserListener(listener)
    fun removeUserListener(listener: AimUserListener) = eventAdapter.removeUserListener(listener)
    fun addRtcListener(listener: AimRtcListener) = eventAdapter.addRtcListener(listener)
    fun removeRtcListener(listener: AimRtcListener) = eventAdapter.removeRtcListener(listener)
    fun addLifecycleListener(listener: AimLifecycleListener) = eventAdapter.addLifecycleListener(listener)
    fun removeLifecycleListener(listener: AimLifecycleListener) = eventAdapter.removeLifecycleListener(listener)
    fun addBusinessListener(listener: AimBusinessListener) = eventAdapter.addBusinessListener(listener)
    fun removeBusinessListener(listener: AimBusinessListener) = eventAdapter.removeBusinessListener(listener)

    fun currentUserID(): String = loginUserID
    fun currentClientOrNull(): AIMClient? = client

    /**
     * Public RTC surface: the LiveKit Room instance owned by the SDK's AIMMediaEngine.
     * No reflection is used; hosts attach native LiveKit renderers through AIMMediaEngine's public getters.
     */
    fun liveKitRoomOrNull(): io.livekit.android.room.Room? = mediaEngine?.currentRoom()

    /** Public access to the media engine for RTC track / participant / subscription inspection. */
    fun mediaEngineOrNull(): AIMMediaEngine? = mediaEngine

    private val coreVersionCache = java.util.concurrent.atomic.AtomicReference("")

    /**
     * SDK Core 版本号，例如 `v26.12.1-beta`（关于页展示，便于排查线上问题）。
     *
     * 优先调用 SDK Core native 的 `GetSdkVersion`（反映真正跑在设备上的 .so 版本，与 AAR 编译期常量可能不同），
     * 失败或返回结构不符合预期时回退到 [im.aim.sdk.AIMProtocol.SDK_VERSION]。
     */
    suspend fun sdkCoreVersion(): String {
        coreVersionCache.get().takeIf { it.isNotBlank() }?.let { return it }
        val detected = runCatching {
            val client = ensureClient()
            val res = withTimeout(2_000) { client.im.invoke("GetSdkVersion", "{}") }
            extractVersion(res)
        }.onFailure { android.util.Log.w("AimSdk", "GetSdkVersion failed: ${it.message}") }
            .getOrNull().orEmpty().ifBlank { FALLBACK_SDK_CORE_VERSION }
        coreVersionCache.compareAndSet("", detected)
        android.util.Log.i("AimSdk", "sdkCoreVersion=$detected")
        return detected
    }

    /** native 返回结构不固定（字符串 / {result}/{data}/{version}），做宽松提取。 */
    private fun extractVersion(obj: JSONObject?): String {
        if (obj == null) return ""
        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val v = obj.opt(key)
            if (v is String) {
                val s = v.trim()
                if (s.isNotEmpty() && s != "{}" && !s.startsWith("{") && !s.startsWith("[")) return s
            } else if (v is JSONObject) {
                val nested = extractVersion(v)
                if (nested.isNotBlank()) return nested
            }
        }
        return ""
    }

    private fun readBundledCaPem(): String? = runCatching {
        val app = context.applicationContext
        val resId = app.resources.getIdentifier("root", "raw", app.packageName)
        if (resId == 0) null else app.resources.openRawResource(resId).bufferedReader().use { it.readText() }
    }.getOrNull()
    suspend fun ensureClient(): AIMClient = clientMutex.withLock {
        ensureClientLocked(settingsStore.serverConfigOnce())
    }

    /** 调用方必须已持有 [clientMutex]。 */
    private suspend fun ensureClientLocked(cfg0: ServerConfig): AIMClient {
        // 离开局域网后，持久化的内网地址会直接 no route to host；建客户端前先做一次可达性自愈，
        // 避免登录/发起通话一开始就打在一台当前网络到不了的服务器上。
        val cfg = runCatching { EndpointHealer.heal(settingsStore, cfg0) }.getOrDefault(cfg0)
        client?.takeIf { clientConfig == cfg }?.let { return it }
        if (client != null) {
            // 服务地址变更：旧客户端仍绑定旧地址，必须释放后重建，否则登录后长连接会连到旧服务器。
            android.util.Log.i("AimSdk", "server config changed, rebuilding client")
            discardCurrentLocked(closeInBackground = true)
        }
        eventAdapter.updateConnectionState(SdkConnectionState.INITIALIZING)
        return try {
            // 创建客户端会安装 ProcessLifecycleOwner 观察者，SDK 要求必须在主线程执行；
            // 自动登录运行在后台调度器上，这里统一切回主线程，避免 "addObserver must be called on the main thread"。
            withContext(Dispatchers.Main.immediate) { createClient(cfg) }
        } catch (t: Throwable) {
            eventAdapter.updateConnectionState(SdkConnectionState.FAILED)
            throw mapError(t, AimErrorSource.INITIALIZATION)
        }
    }

    /** 调用方必须已持有 [clientMutex]。 */
    private suspend fun createClient(cfg: ServerConfig): AIMClient {
        val app = context.applicationContext as Application
        val config = AIMConfig(
            apiUrl = cfg.apiUrl,
            wsUrl = cfg.wsUrl,
            // 平台号必须与服务端签发 AIM Token 时写入的 claims 一致（android=2、ios=1、web=5），
            // 否则 msggateway 会以 `1502 TokenInvalidError token platform 2 != platformID 5`
            // 拒绝 WebSocket 握手，SDK 随即判定 token 失效并自动 logout（连带关闭本地 SQLite，
            // 表现为消息页 “database is closed”）。历史上这里误填了 Web 的 5。
            platformID = clientPlatformID,
            systemType = "Android",
            deviceID = deviceIdProvider.deviceId(),
            dataDir = storageConfig.dataDir(),
            logLevel = 3,
            logToStdout = false,
            engine = "remote",
            // 私有 CA 始终注入：媒体预签名地址（file.*）可能是 HTTPS，而 API 仍是内网
            // 明文 HTTP，只用 https 判断会导致上传分片 PUT 走系统根池、握手失败。
            // 明文端点不会触发 TLS 握手，注入不会产生副作用。
            tlsCaPem = readBundledCaPem(),
        )
        val created = AIMClient.create(config)
        val engine = AIMMediaEngine(context.applicationContext)
        created.setMediaEngine(engine)
        val lc = AIMLifecycle(app).also { it.install(created) }
        synchronized(stateLock) {
            client = created
            clientConfig = cfg
            mediaEngine = engine
            lifecycle = lc
        }
        android.util.Log.i("AimSdk", "client created platform=$clientPlatformID api=${cfg.apiUrl} ws=${cfg.wsUrl}")
        // 事件采集必须在登录前启动；Go 侧默认桥接也已在 Start 内安装。
        eventAdapter.attach(created, loginUserID)
        return created
    }

    /**
     * 摘除当前客户端并释放其 native 句柄。调用方必须已持有 [clientMutex]。
     *
     * 先同步清空 [client]/[clientConfig]/媒体/生命周期引用并解绑事件采集，再关闭旧句柄：
     * 任何随后进入的调用都只会拿到 null 或新建的客户端，不会拿到正在被关闭的句柄
     * （否则 Go 侧 `Core.get()` 会返回 `unknown handle: cN`）。
     */
    private suspend fun discardCurrentLocked(closeInBackground: Boolean, doLogout: Boolean = false) {
        val old: AIMClient?
        val engine: AIMMediaEngine?
        val lc: AIMLifecycle?
        synchronized(stateLock) {
            old = client
            client = null
            clientConfig = null
            engine = mediaEngine
            mediaEngine = null
            lc = lifecycle
            lifecycle = null
        }
        loginUserID = ""
        _identity.value = null
        eventAdapter.detach()
        lc?.let { runCatching { it.uninstall() } }
        if (old == null) {
            eventAdapter.updateConnectionState(SdkConnectionState.CLOSED)
            return
        }
        if (closeInBackground) {
            scope.launch(Dispatchers.IO) {
                runCatching { withTimeoutOrNull(30_000) { old.close() } }
                engine?.let { runCatching { withTimeoutOrNull(5_000) { it.release() } } }
            }
            eventAdapter.updateConnectionState(SdkConnectionState.CLOSED)
            return
        }
        // 前台登出/重建路径：即使外层超时取消，也要把旧句柄的清理动作完整跑完。
        withContext(NonCancellable) {
            if (doLogout) {
                runCatching { withTimeoutOrNull(4_000) { old.logout() } }
            }
            runCatching { withTimeoutOrNull(6_000) { old.close() } }
            engine?.let { runCatching { withTimeoutOrNull(5_000) { it.release() } } }
        }
        eventAdapter.updateConnectionState(SdkConnectionState.CLOSED)
    }

    private fun isUnknownHandle(t: Throwable): Boolean =
        t.message?.contains("unknown handle", ignoreCase = true) == true ||
            generateSequence<Throwable>(t) { it.cause }.any { it.message?.contains("unknown handle", ignoreCase = true) == true }

    suspend fun login(userID: String, token: String): AIMIdentity = clientMutex.withLock {
        alignPlatformLocked(token)
        var c = ensureClientLocked(settingsStore.serverConfigOnce())
        eventAdapter.setAccount(userID)
        return@withLock try {
            val id = try {
                c.login(userID, token)
            } catch (t: Throwable) {
                // 旧句柄若已被底层回收，丢弃并重建一次，避免把 technical handle 错误直接抛给登录页。
                if (!isUnknownHandle(t)) throw t
                android.util.Log.w("AimSdk", "login hit stale handle, rebuilding client: ${t.message}")
                discardCurrentLocked(closeInBackground = true)
                c = ensureClientLocked(settingsStore.serverConfigOnce())
                eventAdapter.setAccount(userID)
                c.login(userID, token)
            }
            loginUserID = userID
            _identity.value = id
            if (eventAdapter.connectionState.value !in setOf(
                    SdkConnectionState.CONNECTED, SdkConnectionState.CONNECTING, SdkConnectionState.RECONNECTING,
                )) {
                eventAdapter.updateConnectionState(SdkConnectionState.CONNECTING)
            }
            id
        } catch (t: Throwable) {
            eventAdapter.setAccount("")
            throw mapError(t, AimErrorSource.AUTH)
        }
    }

    suspend fun logout() = clientMutex.withLock {
        discardCurrentLocked(closeInBackground = false, doLogout = true)
    }

    /**
     * Token 失效后的「快速重建」：丢弃已经被 Go SDK 自行登出的 native Client，让下一次 [login]
     * 能重新创建干净的 Client 并重新打开本地 SQLite。
     *
     * Go SDK 收到 1501/1502/1505/1507 等 token 错误时会自行 logout：关闭 aim.db、重置 IM 资源、
     * loginStatus 回到未登录；但 native Client 的生命周期状态仍停留在「已登录」，直接再次 login
     * 会被拒绝（already logged in），只调用 setToken() 更不会重开数据库或恢复长连接。
     * 而旧 Client 的 logout()/close() 又会等待已经停止的长连接回包而阻塞到 20 秒超时，
     * 所以这里不走那条慢路径：直接解绑旧 Client，后台异步 close 释放原生资源
     * （每个 Client 持有独立的 LoginMgr 与数据库句柄，不影响新建的 Client）。
     */
    suspend fun resetForRelogin() = clientMutex.withLock {
        discardCurrentLocked(closeInBackground = true)
    }

    /**
     * 登录页保存服务地址后调用：若当前只有预热/未登录的客户端，立即释放旧配置客户端，
     * 确保下一次登录必然使用新地址创建客户端。已登录会话不打断，退出登录后生效。
     */
    suspend fun onServerConfigChanged() = clientMutex.withLock {
        val cfg = settingsStore.serverConfigOnce()
        val existing = client ?: return@withLock
        if (clientConfig == cfg) return@withLock
        if (loginUserID.isNotBlank()) return@withLock
        android.util.Log.i("AimSdk", "server config saved while idle, releasing prewarmed client")
        discardCurrentLocked(closeInBackground = true)
    }

    suspend fun setToken(token: String, expiresAt: Long = 0) {
        ensureClient().setToken(token, expiresAt)
    }

    /**
     * 让 native 客户端的平台号与即将使用的 Token 对齐。调用方必须已持有 [clientMutex]。
     *
     * AIMConfig 只在创建客户端时生效，平台号变化必须重建客户端；否则 web/其它平台的
     * 开发 Token 在移动端登录会被网关判为 platform 不匹配而直接失效。
     */
    private suspend fun alignPlatformLocked(token: String) {
        val pid = JwtUtils.platformId(token).takeIf { it > 0 } ?: ANDROID_PLATFORM_ID
        if (pid == clientPlatformID) return
        if (client != null) discardCurrentLocked(closeInBackground = false, doLogout = true)
        clientPlatformID = pid
    }

    /**
     * 解析 AIM Access Token 声明（不验签）。
     *
     * 端上不再自己 base64 解码 JWT：claim 的大小写、毫秒/秒级 exp、以及「这不是 JWT」的情况
     * 由 SDK 统一处理，端上只消费结果。登录前就能调用（util.parseToken 不要求已登录）。
     */
    suspend fun parseToken(token: String): AIMTokenClaims = ensureClient().util.parseToken(token)

    fun mapSdkError(
        t: Throwable,
        source: AimErrorSource? = null,
        correlationId: String? = null,
    ): AimSdkError {
        val uid = currentUserID()
        return when (t) {
            is AimSdkError -> t.copy(
                userId = t.userId.ifBlank { uid },
                correlationId = correctionId(correlationId, t.correlationId),
            )
            is AIMException -> {
                val src = source ?: when {
                    t.code == 1506 || t.code == 1507 || t.kind.contains("token") -> AimErrorSource.TOKEN
                    t.kind == "network" || t.kind == "timeout" -> AimErrorSource.NETWORK
                    else -> AimErrorSource.PROTOCOL
                }
                AimSdkError(src, t.code, friendlyMessage(t), userId = uid, correlationId = correlationId, cause = t)
            }
            is com.aim.core.common.AimError -> {
                val src = source ?: when (t.kind) {
                    "http", "broker", "upload" -> AimErrorSource.HTTP
                    "network" -> AimErrorSource.NETWORK
                    "auth" -> AimErrorSource.AUTH
                    "decode" -> AimErrorSource.PROTOCOL
                    "capability_unavailable" -> AimErrorSource.PROTOCOL
                    else -> null
                } ?: sourceOfErrorCode(t.code)
                AimSdkError(
                    source = src,
                    code = t.code,
                    message = t.message,
                    occurredAt = t.occurredAt,
                    userId = t.userId.ifBlank { uid },
                    correlationId = correctionId(correlationId, t.correlationId),
                    cause = t.cause ?: t,
                )
            }
            is java.util.concurrent.TimeoutException -> AimSdkError(
                source ?: AimErrorSource.NETWORK, AimError.NETWORK, "操作超时，请检查网络或服务端状态",
                userId = uid, correlationId = correlationId, cause = t,
            )
            is IOException -> AimSdkError(
                source ?: AimErrorSource.NETWORK, AimError.NETWORK,
                "网络异常：${t.message ?: "无法连接服务端"}",
                userId = uid, correlationId = correlationId, cause = t,
            )
            else -> AimSdkError(
                source ?: AimErrorSource.UNKNOWN, 0, t.message ?: "未知错误",
                userId = uid, correlationId = correlationId, cause = t,
            )
        }
    }

    private fun correctionId(primary: String?, fallback: String?): String? =
        primary?.takeIf { it.isNotBlank() } ?: fallback?.takeIf { it.isNotBlank() }

    private fun sourceOfErrorCode(code: Int): AimErrorSource = when (code) {
        AimError.NETWORK -> AimErrorSource.NETWORK
        AimError.AUTH, 1001, 1002 -> AimErrorSource.AUTH
        1506, 1507 -> AimErrorSource.TOKEN
        9003 -> AimErrorSource.PROTOCOL
        else -> AimErrorSource.UNKNOWN
    }

    fun mapError(
        t: Throwable,
        source: AimErrorSource? = null,
        correlationId: String? = null,
    ): com.aim.core.common.AimError = when (t) {
        is com.aim.core.common.AimError -> t
        is AimSdkError -> t.toAimError()
        is AIMException -> com.aim.core.common.AimError(
            code = t.code,
            message = friendlyMessage(t),
            kind = t.kind,
            retryable = t.retryable,
            source = (source ?: if (t.code == 1506 || t.code == 1507) AimErrorSource.TOKEN else AimErrorSource.PROTOCOL).name.lowercase(),
            userId = currentUserID(),
            correlationId = correlationId,
            cause = t,
        )
        else -> {
            val sdkErr = mapSdkError(t, source, correlationId)
            sdkErr.toAimError()
        }
    }

    private fun friendlyMessage(e: AIMException): String = when (e.code) {
        1506 -> "账号已在其他设备重新登录"
        1507 -> "登录态已失效，请重新登录"
        10003 -> "连接服务端超时，请检查网络与服务地址"
        1004 -> "目标用户或会话不存在，请确认对方账号已注册"
        1405 -> "对方尚未添加你为好友，请先发送好友申请并通过后再发送消息"
        1406 -> "消息被拒收（陌生人消息策略或黑名单）"
        1801 -> "通话不存在或已结束"
        1802 -> "通话状态已变化，请稍后重试"
        1803 -> "无权操作该通话"
        1804 -> "当前已有进行中的通话，请先结束原通话后再试"
        1805 -> "通话已结束"
        1806 -> "当前服务端未开启通话功能"
        1807 -> "通话参数有误，请稍后重试"
        1808 -> "当前设备未获准接入该通话"
        1810 -> "群通话人数已达上限"
        1404 -> "消息已撤回"
        4003 -> "尚未登录"
        4002 -> "SDK 尚未初始化"
        4005 -> "当前 SDK 未实现该接口"
        else -> when {
            e.message.contains("revoke window exceeded", ignoreCase = true) ->
                "已超过 2 分钟，无法撤回"
            e.message.contains("only send success message can be revoked", ignoreCase = true) ->
                "仅已发送成功的消息可以撤回"
            e.message.contains("only send by yourself message can be revoked", ignoreCase = true) ->
                "只能撤回自己发送的消息"
            e.message.contains("only group admin can revoke message", ignoreCase = true) ->
                "仅群管理员可撤回该消息"
            e.message.contains("seq is still 0", ignoreCase = true) ->
                "消息尚未同步完成，请稍后重试"
            e.message.contains("already revoke", ignoreCase = true) ||
                e.message.contains("alreadyrevoke", ignoreCase = true) ||
                e.message.contains("1404") ->
                "消息已撤回"
            e.message.contains("illegal call state transition", ignoreCase = true) ->
                "当前通话状态已变化，请稍后重试"
            e.message.contains("already in an active call", ignoreCase = true) ->
                "当前已有进行中的通话，请先结束原通话后再试"
            e.message.contains("no active call", ignoreCase = true) ->
                "当前没有进行中的通话"
            e.message.contains("device is not authorized", ignoreCase = true) ->
                "当前设备未获准接入该通话"
            // 登录态失效后 SDK 已自行登出并关闭本地 SQLite：不能再把 “sql: database is closed”
            // 这类底层报错直接抛给用户，统一提示为登录态失效。
            e.message.contains("database is closed", ignoreCase = true) ||
                e.message.contains("not logged in", ignoreCase = true) ->
                "登录状态已失效，请重新登录"
            else -> e.message.ifBlank { "AIM 错误 ${e.code}" }
        }
    }

    companion object {
        /** Android 平台号，与 aim-protocol 的 constant.AndroidPlatformID 及服务端签发规则一致。 */
        const val ANDROID_PLATFORM_ID = 2
        /** AAR 内置的 SDK Core 版本常量：native 版本读不到时兜底展示。 */
        val FALLBACK_SDK_CORE_VERSION: String get() = im.aim.sdk.AIMProtocol.SDK_VERSION
    }
}

private fun AimSdkEvent.toSignal(): SdkSignal = when (this) {
    is AimSdkEvent.MessageReceived -> SdkSignal(type, message.groupID.ifBlank { message.recvID }, receivedAt, null)
    is AimSdkEvent.MessageAction -> SdkSignal(type, readReceipt?.conversationID ?: revoked?.conversationID ?: deleted?.conversationID ?: message?.clientMsgID.orEmpty(), receivedAt, null)
    is AimSdkEvent.MessageSendStart -> SdkSignal(type, clientMsgID, receivedAt, null)
    is AimSdkEvent.MessageSendProgress -> SdkSignal(type, clientMsgID, receivedAt, null)
    is AimSdkEvent.MessageSendSuccess -> SdkSignal(type, clientMsgID, receivedAt, null)
    is AimSdkEvent.MessageSendFailed -> SdkSignal(type, clientMsgID, receivedAt, null)
    is AimSdkEvent.Conversation -> SdkSignal(type, conversationIDs.firstOrNull().orEmpty(), receivedAt, null)
    is AimSdkEvent.Friendship -> SdkSignal(type, data.userID, receivedAt, null)
    is AimSdkEvent.Group -> SdkSignal(type, groupID, receivedAt, null)
    is AimSdkEvent.User -> SdkSignal(type, userID, receivedAt, null)
    is AimSdkEvent.Rtc -> SdkSignal(type, callID, receivedAt, null)
    is AimSdkEvent.BusinessMessage -> SdkSignal(type, "", receivedAt, null)
    is AimSdkEvent.Connection -> SdkSignal(type, "", receivedAt, null)
    is AimSdkEvent.Lifecycle -> SdkSignal(type, accountID, receivedAt, null)
}