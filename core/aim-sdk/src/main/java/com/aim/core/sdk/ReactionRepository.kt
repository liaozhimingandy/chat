package com.aim.core.sdk

import android.content.Context
import com.aim.core.common.AimError
import com.aim.core.common.AimTls
import com.aim.core.model.ReactionProtocol
import com.aim.core.model.ReactionSummary
import com.aim.core.storage.SettingsStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 消息回应（Reaction）的真实网络仓储。
 *
 * - 协议由 SDK Core `sdk_struct/reaction.go` 与 Server `/msg/reaction` 三个接口定义；这里只做 HTTP 薄封装。
 * - 身份只来自当前登录 Token（Authorization / token 头），不接受任何调用方自报 userID。
 * - 没有任何本地假数据：失败一律抛 [AimError]，由 ViewModel 回滚并提示。
 * - Reaction 不是聊天消息：本仓储不写消息表、不占 seq、不影响未读与会话预览。
 */
@Singleton
class ReactionRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val auth: AuthRepository,
    private val settings: SettingsStore,
) {
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    private val client: OkHttpClient by lazy {
        val material = AimTls.material(context)
        OkHttpClient.Builder()
            .sslSocketFactory(material.socketFactory, material.trustManager)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    private fun requireSession(): String {
        val signed = auth.state.value as? SessionState.SignedIn
            ?: throw AimError(AimError.AUTH, "未登录，无法提交回应")
        val token = signed.session.token
        if (token.isBlank()) throw AimError(AimError.AUTH, "登录态失效，请重新登录")
        return token
    }

    private suspend fun apiBase(): String = settings.serverConfigOnce().apiUrl.trimEnd('/')

    private suspend fun post(path: String, body: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        val token = requireSession()
        val url = apiBase() + path
        val request = Request.Builder()
            .url(url)
            .header("operationID", UUID.randomUUID().toString())
            .header("Authorization", "Bearer $token")
            .header("token", token)
            .post(body.toString().toRequestBody(jsonType))
            .build()
        try {
            client.newCall(request).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw AimError(AimError.NETWORK, "回应服务返回 HTTP ${resp.code}", "reaction", resp.code >= 500)
                }
                val env = runCatching { JSONObject(text) }
                    .getOrElse { throw AimError(0, "回应服务返回非 JSON", "decode") }
                val code = env.optInt("errCode", 0)
                if (code != 0) {
                    val msg = env.optString("errMsg").ifBlank { "回应请求失败" }
                    val dlt = env.optString("errDlt")
                    throw AimError(code, if (dlt.isNotBlank() && msg.contains("参数错误")) dlt else msg, "reaction")
                }
                env.optJSONObject("data") ?: JSONObject()
            }
        } catch (e: AimError) {
            throw e
        } catch (e: IOException) {
            throw AimError(AimError.NETWORK, "回应服务暂不可用：${e.message ?: "网络异常"}", "network", true)
        }
    }

    /** 添加或取消回应，返回该消息最新的服务端汇总。 */
    suspend fun toggle(
        conversationID: String,
        messageID: String,
        emoji: String,
        action: String,
    ): List<ReactionSummary> {
        if (messageID.isBlank()) throw AimError(0, "消息尚未同步到服务端，无法回应")
        if (!ReactionProtocol.isAllowed(emoji)) throw AimError(0, "不支持的表情")
        val path = if (action == ReactionProtocol.ACTION_REMOVE) "/msg/reaction/remove" else "/msg/reaction/add"
        val body = JSONObject()
            .put("conversationID", conversationID)
            .put("messageID", messageID)
            .put("emoji", emoji)
        return ReactionProtocol.parseMessageReactions(post(path, body))
    }

    /**
     * 批量拉取指定消息的回应汇总（打开会话、下拉刷新时使用）。
     * 一次请求最多 100 条，避免大群全量扫描；返回 map 的 key 是服务端消息 ID。
     */
    suspend fun list(conversationID: String, messageIDs: List<String>): Map<String, List<ReactionSummary>> {
        val ids = messageIDs.filter { it.isNotBlank() }.distinct().take(100)
        val body = JSONObject().put("conversationID", conversationID)
        if (ids.isNotEmpty()) body.put("messageIDs", JSONArray(ids))
        if (conversationID.isBlank() && ids.isEmpty()) return emptyMap()
        return ReactionProtocol.parseList(post("/msg/reaction/list", body))
    }
}