package com.aim.core.sdk

import android.content.Context
import com.aim.core.common.AimError
import com.aim.core.common.AimTls
import com.aim.core.model.AimUser
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * External Token Broker client only.
 *
 * This service issues AIM login tokens and is not part of the AIM IM protocol.
 * All IM business operations go through the SDK Core AAR public API instead.
 */
@Singleton
class AimTokenBrokerApi @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    /** Plain HTTP or system-CA HTTPS client; does not load res/raw/root.crt. */
    private val plainClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    /** HTTPS client pinned to system CAs + bundled AIM root CA. Lazily created only for https:// URLs. */
    private val tlsClient: OkHttpClient by lazy {
        val material = AimTls.material(context)
        OkHttpClient.Builder()
            .sslSocketFactory(material.socketFactory, material.trustManager)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    private fun clientFor(url: String): OkHttpClient = if (url.startsWith("https://", ignoreCase = true)) tlsClient else plainClient

    suspend fun brokerLogin(brokerUrl: String, userID: String, nickname: String): Pair<String, AimUser> = withContext(Dispatchers.IO) {
        val body = JSONObject().put("userID", userID).put("nickname", nickname)
        val data = brokerPost(brokerUrl.trimEnd('/') + "/api/login", body)
        val token = data.optString("token")
        if (token.isBlank()) throw AimError(AimError.AUTH, "Broker 未返回 token")
        val u = data.optJSONObject("user")
        Pair(token, AimUser(u?.optString("userID") ?: userID, u?.optString("nickname") ?: nickname, u?.optString("faceURL").orEmpty()))
    }

    suspend fun brokerRegister(brokerUrl: String, userID: String, nickname: String, faceURL: String): Pair<String, AimUser> = withContext(Dispatchers.IO) {
        val body = JSONObject().put("userID", userID).put("nickname", nickname).put("faceURL", faceURL)
        val data = brokerPost(brokerUrl.trimEnd('/') + "/api/register", body)
        val token = data.optString("token")
        if (token.isBlank()) throw AimError(AimError.AUTH, "Broker 未返回 token")
        val u = data.optJSONObject("user")
        Pair(token, AimUser(u?.optString("userID") ?: userID, u?.optString("nickname") ?: nickname, u?.optString("faceURL") ?: faceURL))
    }

    private fun brokerPost(url: String, body: JSONObject): JSONObject {
        val req = Request.Builder().url(url).post(body.toString().toRequestBody(jsonType)).build()
        try {
            clientFor(req.url.toString()).newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw AimError(AimError.NETWORK, "Token Broker 返回 HTTP ${resp.code}：${text.take(120)}", "broker", true)
                val env = runCatching { JSONObject(text) }.getOrElse { throw AimError(0, "Token Broker 返回非 JSON", "decode") }
                val code = env.optInt("errCode", 0)
                if (code != 0) throw AimError(code, env.optString("errMsg").ifBlank { "Broker 登录失败 ($code)" })
                return env.optJSONObject("data") ?: JSONObject()
            }
        } catch (e: AimError) {
            throw e
        } catch (e: IOException) {
            throw AimError(AimError.NETWORK, "无法连接 Token Broker：${e.message ?: url}", "network", true)
        }
    }
}