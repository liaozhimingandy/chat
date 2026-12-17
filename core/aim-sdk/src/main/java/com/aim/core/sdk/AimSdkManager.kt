package com.aim.core.sdk

import android.app.Application
import android.content.Context
import com.aim.core.model.AppSession
import com.aim.core.model.ServerConfig
import com.aim.core.storage.AimSdkStorageConfig
import com.aim.core.storage.DeviceIdProvider
import com.aim.core.storage.SettingsStore
import dagger.hilt.android.qualifiers.ApplicationContext
import im.aim.sdk.AIMClient
import im.aim.sdk.AIMConfig
import im.aim.sdk.AIMException
import im.aim.sdk.AIMIdentity
import im.aim.sdk.AIMLifecycle
import im.aim.sdk.AIMMediaEngine
import im.aim.sdk.AimNative
import im.aim.sdk.AimResultCallback
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

enum class SdkConnectionState(val label: String) {
    CLOSED("未连接"), INITIALIZING("初始化中"), READY("已就绪"), CONNECTING("连接中"),
    CONNECTED("已连接"), FAILED("连接失败"), KICKED("已在其他设备登录"), LOGGED_OUT("未登录"),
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
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val stateLock = Any()
    private val clientMutex = kotlinx.coroutines.sync.Mutex()
    private var client: AIMClient? = null
    private var mediaEngine: AIMMediaEngine? = null
    private var lifecycle: AIMLifecycle? = null
    private var eventJob: Job? = null
    private var loginUserID: String = ""

    private val _connectionState = MutableStateFlow(SdkConnectionState.CLOSED)
    val connectionState: StateFlow<SdkConnectionState> = _connectionState.asStateFlow()

    private val _identity = MutableStateFlow<AIMIdentity?>(null)
    val identity: StateFlow<AIMIdentity?> = _identity.asStateFlow()

    private val _signals = MutableSharedFlow<SdkSignal>(extraBufferCapacity = 64)
    val signals: SharedFlow<SdkSignal> = _signals.asSharedFlow()

    fun currentUserID(): String = loginUserID
    fun currentClientOrNull(): AIMClient? = client

    /**
     * Public RTC surface: the LiveKit Room instance owned by the SDK's AIMMediaEngine.
     * No reflection is used; hosts attach native LiveKit renderers through AIMMediaEngine's public getters.
     */
    fun liveKitRoomOrNull(): io.livekit.android.room.Room? = mediaEngine?.currentRoom()

    /** Public access to the media engine for RTC track / participant / subscription inspection. */
    fun mediaEngineOrNull(): AIMMediaEngine? = mediaEngine

    private fun readBundledCaPem(): String? = runCatching {
        val app = context.applicationContext
        val resId = app.resources.getIdentifier("root", "raw", app.packageName)
        if (resId == 0) null else app.resources.openRawResource(resId).bufferedReader().use { it.readText() }
    }.getOrNull()
    suspend fun ensureClient(): AIMClient = clientMutex.withLock {
        client?.let { return@withLock it }
        synchronized(stateLock) { _connectionState.value = SdkConnectionState.INITIALIZING }
        return@withLock try {
            val cfg = settingsStore.serverConfigOnce()
            val app = context.applicationContext as Application
            val config = AIMConfig(
                apiUrl = cfg.apiUrl,
                wsUrl = cfg.wsUrl,
                platformID = 5,
                systemType = "Android",
                deviceID = deviceIdProvider.deviceId(),
                dataDir = storageConfig.dataDir(),
                logLevel = 3,
                logToStdout = false,
                engine = "remote",
                // Formal HTTPS/WSS: pass bundled root CA to Go Core via tlsCaPem. Local HTTP/WS test does not load it.
                tlsCaPem = if (cfg.apiUrl.startsWith("https://", true) || cfg.wsUrl.startsWith("wss://", true)) readBundledCaPem() else null,
            )
            val created = AIMClient.create(config)
            val engine = AIMMediaEngine(context.applicationContext)
            created.setMediaEngine(engine)
            val lc = AIMLifecycle(app).also { it.install(created) }
            synchronized(stateLock) {
                client = created
                mediaEngine = engine
                lifecycle = lc
                _connectionState.value = SdkConnectionState.READY
            }
            startEventCollector(created)
            created
        } catch (t: Throwable) {
            _connectionState.value = SdkConnectionState.FAILED
            throw mapError(t)
        }
    }

    suspend fun login(userID: String, token: String): AIMIdentity {
        val c = ensureClient()
        return try {
            val id = c.login(userID, token)
            loginUserID = userID
            _identity.value = id
            _connectionState.value = SdkConnectionState.CONNECTING
            id
        } catch (t: Throwable) {
            throw mapError(t)
        }
    }

    suspend fun logout() {
        val c = client
        loginUserID = ""
        _identity.value = null
        if (c != null) {
            runCatching { withTimeout(8_000) { c.logout() } }
            runCatching { withTimeout(8_000) { c.close() } }
        }
        try { mediaEngine?.release() } catch (_: Throwable) { }
        try { mediaEngine?.release() } catch (_: Throwable) { }
        eventJob?.cancel()
        eventJob = null
        synchronized(stateLock) {
            lifecycle?.uninstall()
            lifecycle = null
            mediaEngine = null
            client = null
        }
        _connectionState.value = SdkConnectionState.CLOSED
    }

    suspend fun setToken(token: String, expiresAt: Long = 0) {
        ensureClient().setToken(token, expiresAt)
    }

    /** Direct raw envelope call; needed for methods whose result is a JSON string rather than object. */
    suspend fun rawCallString(method: String, args: JSONObject = JSONObject()): String {
        val handle = ensureClient().core.handle
        return suspendCancellableCoroutine { cont ->
            try {
                AimNative.nativeCall(handle, method, args.toString(), AimResultCallback { code, data, err ->
                    if (code == 0) cont.resume(data ?: "") else cont.resumeWithException(AIMException.parse(err))
                })
            } catch (t: Throwable) {
                cont.resumeWithException(mapError(t))
            }
        }
    }

    suspend fun rawCallJson(method: String, args: JSONObject = JSONObject()): JSONObject =
        runCatching { JSONObject(rawCallString(method, args)) }.getOrElse { JSONObject() }

    /** Calls a synchronous legacy registry method through im.invoke and returns its JSON object result. */
    suspend fun invokeSyncJson(method: String, argsJson: String = "[]"): JSONObject =
        rawCallJson("im.invoke", JSONObject().put("method", method).put("args", argsJson))

    suspend fun invokeSyncString(method: String, argsJson: String = "[]"): String =
        rawCallString("im.invoke", JSONObject().put("method", method).put("args", argsJson))

    private fun startEventCollector(c: AIMClient) {
        eventJob?.cancel()
        eventJob = scope.launch {
            runCatching {
                c.events().collect { evt ->
                    when (evt.type) {
                        "im.conn.connecting" -> _connectionState.value = SdkConnectionState.CONNECTING
                        "im.conn.connected" -> _connectionState.value = SdkConnectionState.CONNECTED
                        "im.conn.failed" -> _connectionState.value = SdkConnectionState.FAILED
                        "im.conn.kicked_offline" -> _connectionState.value = SdkConnectionState.KICKED
                        "sdk.logout" -> _connectionState.value = SdkConnectionState.LOGGED_OUT
                        "sdk.closed" -> _connectionState.value = SdkConnectionState.CLOSED
                    }
                    _signals.tryEmit(SdkSignal(evt.type, evt.key, evt.at, evt.payload))
                }
            }
        }
    }

    fun mapError(t: Throwable): com.aim.core.common.AimError = when (t) {
        is AIMException -> com.aim.core.common.AimError(
            code = t.code,
            message = friendlyMessage(t),
            kind = t.kind,
            retryable = t.retryable,
        )
        is java.util.concurrent.TimeoutException -> com.aim.core.common.AimError(
            com.aim.core.common.AimError.NETWORK, "操作超时，请检查网络或服务端状态", "timeout", true,
        )
        is IOException -> com.aim.core.common.AimError(
            com.aim.core.common.AimError.NETWORK, "网络异常：${t.message ?: "无法连接服务端"}", "network", true,
        )
        is com.aim.core.common.AimError -> t
        else -> com.aim.core.common.AimError(0, t.message ?: "未知错误", "internal", false)
    }

    private fun friendlyMessage(e: AIMException): String = when (e.code) {
        1506 -> "账号已在其他设备重新登录"
        1507 -> "登录态已失效，请重新登录"
        10003 -> "连接服务端超时，请检查网络与服务地址"
        1406 -> "消息被拒收（陌生人消息策略或黑名单）"
        1810 -> "群通话人数已达上限"
        4003 -> "尚未登录"
        4002 -> "SDK 尚未初始化"
        4005 -> "当前 SDK 未实现该接口"
        else -> e.message.ifBlank { "AIM 错误 ${e.code}" }
    }
}