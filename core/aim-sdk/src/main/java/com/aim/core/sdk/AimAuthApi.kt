package com.aim.core.sdk

import android.content.Context
import com.aim.core.common.AimError
import com.aim.core.common.AimTls
import com.aim.core.model.AimDevice
import com.aim.core.model.AimDeviceEvent
import com.aim.core.model.AimDeviceEventsPage
import com.aim.core.model.AimTokens
import com.aim.core.model.QrLoginTarget
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * AIM 认证中心客户端（AIM Server 的 `/auth` 系列接口）。
 *
 * 这是「AIM Token 层」：Logto 只负责证明「这个人是谁」，把 Logto Access Token 交出去之后，
 * 客户端只使用 AIM Server 自己签发的 Access / Refresh Token。SDK 不依赖 Logto。
 */
@Singleton
class AimAuthApi @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    private val plainClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private val tlsClient: OkHttpClient by lazy {
        val material = AimTls.material(context)
        OkHttpClient.Builder()
            .sslSocketFactory(material.socketFactory, material.trustManager)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    private fun clientFor(url: String): OkHttpClient =
        if (url.startsWith("https://", ignoreCase = true)) tlsClient else plainClient

    /** 用 Logto Access Token 换取 AIM Token（只有 android/ios 允许调用）。 */
    suspend fun exchangeLogto(
        apiUrl: String,
        logtoAccessToken: String,
        device: Map<String, String>,
    ): AimTokens = withContext(Dispatchers.IO) {
        val body = JSONObject().apply { device.forEach { (k, v) -> put(k, v) } }
        val data = request(
            url = endpoint(apiUrl, "/auth/logto/exchange"),
            method = "POST",
            body = body,
            bearer = logtoAccessToken,
        )
        data.toTokens()
    }

    /** 刷新 AIM Token。每次刷新服务端都会轮换 Refresh Token。 */
    suspend fun refresh(apiUrl: String, refreshToken: String, deviceId: String): AimTokens = withContext(Dispatchers.IO) {
        val body = JSONObject().put("refresh_token", refreshToken).put("device_id", deviceId)
        val data = request(endpoint(apiUrl, "/auth/token/refresh"), "POST", body, bearer = null)
        data.toTokens()
    }

    suspend fun listDevices(apiUrl: String, accessToken: String): List<AimDevice> = withContext(Dispatchers.IO) {
        val data = request(endpoint(apiUrl, "/auth/devices"), "GET", null, bearer = accessToken)
        val arr = data.optJSONArray("devices") ?: return@withContext emptyList()
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            AimDevice(
                deviceID = o.optString("device_id"),
                deviceType = o.optString("device_type"),
                deviceName = o.optString("device_name"),
                platform = o.optString("platform"),
                lastActiveAt = o.optString("last_active_at"),
                status = o.optString("status"),
                isCurrent = o.optBoolean("is_current"),
                lastLoginAt = o.optString("last_login_at"),
                firstLoginAt = o.optString("first_login_at"),
                osVersion = o.optString("os_version"),
                appVersion = o.optString("app_version"),
            )
        }
    }

    /** 补偿查询：实时 BusinessNotification 丢失时，用游标拉取其它设备的登录事件。 */
    suspend fun listDeviceEvents(apiUrl: String, accessToken: String, sinceMs: Long): AimDeviceEventsPage =
        withContext(Dispatchers.IO) {
            val path = endpoint(apiUrl, "/auth/devices/events")
            val url = if (sinceMs > 0) "$path?since_ms=$sinceMs" else path
            val data = request(url, "GET", null, bearer = accessToken)
            val arr = data.optJSONArray("events")
            val events = if (arr == null) emptyList() else (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                AimDeviceEvent(
                    eventID = o.optString("eventID"),
                    action = o.optString("action"),
                    deviceID = o.optString("device_id"),
                    deviceType = o.optString("device_type"),
                    deviceName = o.optString("device_name"),
                    platform = o.optString("platform"),
                    osVersion = o.optString("os_version"),
                    appVersion = o.optString("app_version"),
                    timestamp = o.optLong("timestamp"),
                )
            }
            AimDeviceEventsPage(events = events, serverTime = data.optLong("server_time"))
        }

    suspend fun revokeDevice(apiUrl: String, accessToken: String, deviceId: String) = withContext(Dispatchers.IO) {
        request(endpoint(apiUrl, "/auth/devices/$deviceId/revoke"), "POST", JSONObject(), bearer = accessToken)
        Unit
    }

    /** 扫码：把二维码内容交给服务端校验，返回目标设备信息（不自动登录）。 */
    suspend fun scanQr(apiUrl: String, accessToken: String, qrContent: String): QrLoginTarget = withContext(Dispatchers.IO) {
        val body = JSONObject().apply {
            put("qr_code", qrContent)
            put("ticket", qrContent)
        }
        val data = request(endpoint(apiUrl, "/auth/qr/scan"), "POST", body, bearer = accessToken)
        QrLoginTarget(
            qrLoginID = data.optString("qr_login_id"),
            status = data.optString("status"),
            deviceType = data.optString("device_type"),
            deviceName = data.optString("device_name"),
            platform = data.optString("platform"),
            osVersion = data.optString("os_version"),
            appVersion = data.optString("app_version"),
            requestedAt = data.optString("created_at"),
            expiresIn = data.optLong("expires_in", 0),
        )
    }

    /** 确认授权：approve / reject。授权成功后 Token 由目标设备自行轮询领取，不经过移动端。 */
    suspend fun confirmQr(apiUrl: String, accessToken: String, qrLoginID: String, approve: Boolean): String =
        withContext(Dispatchers.IO) {
            val body = JSONObject()
                .put("qr_login_id", qrLoginID)
                .put("action", if (approve) "approve" else "reject")
            val data = request(endpoint(apiUrl, "/auth/qr/confirm"), "POST", body, bearer = accessToken)
            data.optString("status")
        }

    /** 撤销当前用户全部设备的会话；返回被撤销的会话数。 */
    suspend fun logoutAll(apiUrl: String, accessToken: String): Int = withContext(Dispatchers.IO) {
        val data = request(endpoint(apiUrl, "/auth/logout-all"), "POST", JSONObject(), bearer = accessToken)
        data.optInt("revoked_sessions", 0)
    }

    /** 下线除当前手机外的其它设备，当前手机保持登录；返回被撤销的设备数。 */
    suspend fun logoutOtherDevices(apiUrl: String, accessToken: String): Int = withContext(Dispatchers.IO) {
        val data = request(endpoint(apiUrl, "/auth/devices/revoke-others"), "POST", JSONObject(), bearer = accessToken)
        data.optInt("revoked_devices", 0)
    }

    /** 读取服务端保存的用户设置（im_user.ex.settings）：{version, updated_at, values}。 */
    suspend fun getUserSettings(apiUrl: String, accessToken: String): JSONObject = withContext(Dispatchers.IO) {
        request(endpoint(apiUrl, "/auth/settings"), "GET", null, bearer = accessToken)
    }

    /** 上传本机设置到服务端并返回服务端文档（含统一 generated updated_at）。 */
    suspend fun saveUserSettings(apiUrl: String, accessToken: String, values: JSONObject): JSONObject =
        withContext(Dispatchers.IO) {
            val body = JSONObject().put("values", values)
            request(endpoint(apiUrl, "/auth/settings"), "POST", body, bearer = accessToken)
        }

    /**
     * 上传头像（AIM Server 的 `/object/avatar_upload`）。
     *
     * 走服务端代理上传而不是 SDK 的 `im.uploadFile`：服务端会给头像单独打分组
     * `group_name = 'avatar'`，该分组的对象永久保留、不参与按天清理。
     * 图片按 base64 放在 JSON 里（裁剪后 640px 方形 JPEG 通常 30~120KB），
     * 省掉两端各自实现 multipart 直传 S3 的复杂度；服务端限制 2MB 并校验文件头。
     */
    suspend fun uploadAvatar(
        apiUrl: String,
        accessToken: String,
        image: ByteArray,
        contentType: String = "image/jpeg",
    ): JSONObject = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("contentType", contentType)
            .put("data", android.util.Base64.encodeToString(image, android.util.Base64.NO_WRAP))
        request(endpoint(apiUrl, "/object/avatar_upload"), "POST", body, bearer = accessToken)
    }

    private fun endpoint(apiUrl: String, path: String): String = apiUrl.trimEnd('/') + path

    private fun request(url: String, method: String, body: JSONObject?, bearer: String?): JSONObject {
        // AIM Server 的全局中间件要求每个 POST 都带 operationID 头，缺失时统一返回
        // 1001 ArgsError（客户端表现为「参数错误」）。这里对每个请求生成唯一值，
        // 与 SDK Core 内部 REST 层的行为保持一致。
        val builder = Request.Builder().url(url).header("operationID", UUID.randomUUID().toString())
        if (bearer != null) {
            builder.header("Authorization", "Bearer $bearer")
            // 兼容部分旧网关/中间件：它们只认 token 头。白名单路由不会因多带这个头受影响。
            builder.header("token", bearer)
        }
        if (method == "GET") {
            builder.get()
        } else {
            builder.post((body ?: JSONObject()).toString().toRequestBody(jsonType))
        }
        try {
            clientFor(url).newCall(builder.build()).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw AimError(AimError.NETWORK, "认证服务返回 HTTP ${resp.code}：${text.take(120)}", "auth", resp.code >= 500)
                }
                val env = runCatching { JSONObject(text) }.getOrElse { throw AimError(0, "认证服务返回非 JSON", "decode") }
                val code = env.optInt("errCode", 0)
                if (code != 0) {
                    val msg = env.optString("errMsg").ifBlank { "认证失败 ($code)" }
                    val dlt = env.optString("errDlt")
                    // 服务端 errDlt 带的是可直接定位问题的细节（例如缺哪个 header / qr 状态冲突），
                    // 不进 UI 原文，但转成可操作的中文提示，否则线上只看到「参数错误」无从排查。
                    android.util.Log.w("AimAuthApi", "auth failed url=$url code=$code errMsg=$msg errDlt=$dlt")
                    val friendly = when {
                        dlt.contains("qr login state transition rejected", ignoreCase = true) ->
                            "二维码已失效或已被处理，请在网页端刷新二维码后重新扫描"
                        dlt.contains("qr login not found or expired", ignoreCase = true) ->
                            "二维码已过期，请在网页端刷新后重新扫描"
                        dlt.contains("qr login is not owned", ignoreCase = true) ->
                            "该二维码不是由当前账号扫描的，请重新扫描"
                        dlt.contains("header must have token", ignoreCase = true) ->
                            "登录状态校验失败，请稍后重试"
                        dlt.contains("invalid body", ignoreCase = true) ->
                            "登录请求参数异常，请重试"
                        dlt.isNotBlank() && (msg.isBlank() || msg.contains("ArgsError", ignoreCase = true) || msg.contains("参数错误")) ->
                            dlt
                        else -> msg
                    }
                    throw AimError(code, friendly)
                }
                return env.optJSONObject("data") ?: JSONObject()
            }
        } catch (e: AimError) {
            throw e
        } catch (e: IOException) {
            throw AimError(AimError.NETWORK, "无法连接认证服务：${e.message ?: url}", "network", true)
        }
    }

    private fun JSONObject.toTokens(): AimTokens = AimTokens(
        userID = optString("user_id"),
        deviceID = optString("device_id"),
        accessToken = optString("access_token"),
        refreshToken = optString("refresh_token"),
        expiresIn = optLong("expires_in", 0),
        refreshExpiresIn = optLong("refresh_expires_in", 0),
    )
}
