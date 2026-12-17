package com.aim.core.sdk

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.aim.core.common.AimError
import com.aim.core.model.AimUser
import com.aim.core.model.Friend
import com.aim.core.model.FriendRequest
import com.aim.core.model.GroupInfo
import com.aim.core.model.GroupMember
import com.aim.core.model.UploadedMedia
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import okio.source
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

val AIM_API_BASE: String = if (BuildConfig.DEBUG) "http://192.168.0.105:10002" else "https://api-im.alsoapp.com"

@Singleton
class AimHttpApi @Inject constructor(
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
    private val seq = AtomicLong(0)

    @Volatile var baseUrl: String = AIM_API_BASE
    @Volatile var token: String = ""

    fun configure(baseUrl: String, token: String? = null) {
        this.baseUrl = baseUrl.trim().trimEnd('/')
        if (token != null) this.token = token
    }

    private fun opId(): String = "aim-android-${System.currentTimeMillis()}-${seq.incrementAndGet()}"

    suspend fun post(path: String, body: JSONObject, tokenOverride: String? = null): JSONObject = withContext(Dispatchers.IO) {
        val tok = tokenOverride ?: token
        if (tok.isBlank()) throw AimError(AimError.AUTH, "缺少登录 Token")
        val req = Request.Builder()
            .url(baseUrl + path)
            .header("token", tok)
            .header("operationID", opId())
            .post(body.toString().toRequestBody(jsonType))
            .build()
        try {
            clientFor(req.url.toString()).newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (resp.code == 401 || resp.code == 403) {
                    throw AimError(AimError.AUTH, "认证失败（HTTP ${resp.code}），请检查 Token 与用户身份", "auth", false)
                }
                if (!resp.isSuccessful) throw AimError(resp.code, "HTTP ${resp.code}：${text.take(180)}", "http", resp.code >= 500)
                val envelope = runCatching { JSONObject(text) }.getOrElse {
                    throw AimError(0, "服务端返回非 JSON：${text.take(120)}", "decode", false)
                }
                val code = envelope.optInt("errCode", 0)
                if (code != 0) {
                    throw AimError(code, envelope.optString("errMsg").ifBlank { "请求失败 ($code)" })
                }
                val data = envelope.opt("data")
                when (data) {
                    is JSONObject -> data
                    null, JSONObject.NULL -> JSONObject()
                    else -> JSONObject().put("value", data)
                }
            }
        } catch (e: AimError) {
            throw e
        } catch (e: IOException) {
            throw AimError(AimError.NETWORK, "网络异常：${e.message ?: "无法连接 AIM Server"}", "network", true)
        }
    }

    // ---------- Auth via Token Broker (mirrors Web Demo broker contract) ----------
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

    // ---------- User ----------
    suspend fun getUsersInfo(userIDs: List<String>, tokenOverride: String? = null): List<AimUser> {
        if (userIDs.isEmpty()) return emptyList()
        val data = post("/user/get_users_info", JSONObject().put("userIDs", JSONArray(userIDs)), tokenOverride)
        return parseUsers(data.optJSONArray("usersInfo"))
    }

    suspend fun updateProfile(userID: String, nickname: String, faceURL: String) {
        post("/user/update_user_info", JSONObject().put("userInfo", JSONObject()
            .put("userID", userID).put("nickname", nickname).put("faceURL", faceURL)))
    }

    private fun parseUsers(arr: JSONArray?): List<AimUser> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("userID")
            if (id.isBlank()) null else AimUser(id, o.optString("nickname"), o.optString("faceURL"), o.optLong("createTime"))
        }
    }

    // ---------- Friends ----------
    suspend fun getFriends(userID: String): List<Friend> {
        val data = post("/friend/get_friend_list", JSONObject().put("userID", userID)
            .put("pagination", JSONObject().put("pageNumber", 1).put("showNumber", 500)))
        val arr = data.optJSONArray("friendsInfo") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val friend = o.optJSONObject("friendUser")
            val id = o.optString("friendUserID").ifBlank { friend?.optString("userID").orEmpty() }
            if (id.isBlank()) null else Friend(
                friendUserID = id,
                nickname = o.optString("friendNickname").ifBlank { friend?.optString("nickname").orEmpty() },
                faceURL = o.optString("friendFaceURL").ifBlank { friend?.optString("faceURL").orEmpty() },
                remark = o.optString("remark"),
                isPinned = o.optBoolean("isPinned", false),
                ex = o.optString("ex"),
                createTime = o.optLong("createTime"),
            )
        }
    }

    suspend fun getFriendRequests(userID: String): List<FriendRequest> {
        val data = post("/friend/get_friend_apply_list", JSONObject().put("userID", userID)
            .put("pagination", JSONObject().put("pageNumber", 1).put("showNumber", 100)))
        val arr = data.optJSONArray("friendRequests") ?: data.optJSONArray("FriendRequests")
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val from = o.optString("fromUserID")
            if (from.isBlank()) null else FriendRequest(
                fromUserID = from,
                toUserID = o.optString("toUserID"),
                nickname = o.optString("fromNickname").ifBlank { o.optString("nickname") },
                faceURL = o.optString("fromFaceURL").ifBlank { o.optString("faceURL") },
                reqMsg = o.optString("reqMsg"),
                handleResult = o.optInt("handleResult", 0),
                createTime = o.optLong("createTime"),
            )
        }
    }

    suspend fun addFriend(fromUserID: String, toUserID: String, reqMsg: String) {
        post("/friend/add_friend", JSONObject().put("fromUserID", fromUserID).put("toUserID", toUserID).put("reqMsg", reqMsg))
    }

    suspend fun respondFriend(fromUserID: String, toUserID: String, handleResult: Int) {
        post("/friend/add_friend_response", JSONObject().put("fromUserID", fromUserID).put("toUserID", toUserID).put("handleResult", handleResult))
    }

    suspend fun deleteFriend(ownerUserID: String, friendUserID: String) {
        post("/friend/delete_friend", JSONObject().put("ownerUserID", ownerUserID).put("friendUserID", friendUserID))
    }

    suspend fun updateFriends(ownerUserID: String, friendUserID: String, remark: String? = null, isPinned: Boolean? = null, ex: String? = null) {
        val req = JSONObject().put("ownerUserID", ownerUserID).put("friendUserIDs", JSONArray(listOf(friendUserID)))
        if (remark != null) req.put("remark", remark.trim())
        if (isPinned != null) req.put("isPinned", isPinned)
        if (ex != null) req.put("ex", ex)
        post("/friend/update_friends", req)
    }

    suspend fun getBlacklist(userID: String): List<AimUser> {
        val data = post("/friend/get_black_list", JSONObject().put("userID", userID)
            .put("pagination", JSONObject().put("pageNumber", 1).put("showNumber", 200)))
        val arr = data.optJSONArray("blacks") ?: data.optJSONArray("blackList") ?: data.optJSONArray("blackInfos")
        return parseUsers(arr)
    }

    suspend fun addBlack(ownerUserID: String, blackUserID: String) {
        post("/friend/add_black", JSONObject().put("ownerUserID", ownerUserID).put("blackUserID", blackUserID))
    }

    suspend fun removeBlack(ownerUserID: String, blackUserID: String) {
        post("/friend/remove_black", JSONObject().put("ownerUserID", ownerUserID).put("blackUserID", blackUserID))
    }

    // ---------- Groups ----------
    suspend fun getJoinedGroups(userID: String): List<GroupInfo> {
        val data = post("/group/get_joined_group_list", JSONObject().put("fromUserID", userID)
            .put("pagination", JSONObject().put("pageNumber", 1).put("showNumber", 200)))
        return parseGroups(data.optJSONArray("groups"))
    }

    suspend fun getGroupsInfo(groupIDs: List<String>): List<GroupInfo> {
        if (groupIDs.isEmpty()) return emptyList()
        val data = post("/group/get_groups_info", JSONObject().put("groupIDs", JSONArray(groupIDs)))
        return parseGroups(data.optJSONArray("groupInfos"))
    }

    suspend fun createGroup(ownerUserID: String, groupName: String, memberUserIDs: List<String>): GroupInfo {
        val data = post("/group/create_group", JSONObject()
            .put("ownerUserID", ownerUserID)
            .put("memberUserIDs", JSONArray(memberUserIDs))
            .put("groupInfo", JSONObject().put("groupName", groupName).put("groupType", 0)))
        return parseGroup(data.optJSONObject("groupInfo") ?: JSONObject()) ?: GroupInfo("", groupName, ownerUserID = ownerUserID)
    }

    suspend fun getGroupMembers(groupID: String): List<GroupMember> {
        val data = post("/group/get_group_member_list", JSONObject().put("groupID", groupID)
            .put("pagination", JSONObject().put("pageNumber", 1).put("showNumber", 500)))
        val arr = data.optJSONArray("members") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val uid = o.optString("userID")
            if (uid.isBlank()) null else GroupMember(
                groupID = o.optString("groupID").ifBlank { groupID },
                userID = uid,
                nickname = o.optString("nickname"),
                faceURL = o.optString("faceURL"),
                roleLevel = o.optInt("roleLevel", 20),
                joinTime = o.optLong("joinTime"),
                muteEndTime = o.optLong("muteEndTime"),
            )
        }
    }

    suspend fun inviteGroupMembers(groupID: String, userIDs: List<String>, reason: String = "") {
        post("/group/invite_user_to_group", JSONObject().put("groupID", groupID)
            .put("invitedUserIDs", JSONArray(userIDs)).put("reason", reason))
    }

    suspend fun kickGroupMember(groupID: String, userID: String, reason: String = "") {
        post("/group/kick_group", JSONObject().put("groupID", groupID).put("kickedUserIDs", JSONArray(listOf(userID))).put("reason", reason))
    }

    suspend fun quitGroup(groupID: String, userID: String) {
        post("/group/quit_group", JSONObject().put("groupID", groupID).put("userID", userID))
    }

    suspend fun dismissGroup(groupID: String) {
        post("/group/dismiss_group", JSONObject().put("groupID", groupID).put("deleteMember", true))
    }

    suspend fun setGroupInfo(groupID: String, groupName: String? = null, faceURL: String? = null, introduction: String? = null, notification: String? = null) {
        val info = JSONObject().put("groupID", groupID)
        if (groupName != null) info.put("groupName", groupName)
        if (faceURL != null) info.put("faceURL", faceURL)
        if (introduction != null) info.put("introduction", introduction)
        if (notification != null) info.put("notification", notification)
        post("/group/set_group_info", JSONObject().put("groupInfoForSet", info))
    }

    suspend fun setGroupMemberRole(groupID: String, userID: String, roleLevel: Int) {
        post("/group/set_group_member_info", JSONObject().put("members", JSONArray(listOf(
            JSONObject().put("groupID", groupID).put("userID", userID).put("roleLevel", roleLevel),
        ))))
    }

    suspend fun transferGroupOwner(groupID: String, oldOwnerUserID: String, newOwnerUserID: String) {
        post("/group/transfer_group", JSONObject().put("groupID", groupID)
            .put("oldOwnerUserID", oldOwnerUserID).put("newOwnerUserID", newOwnerUserID))
    }

    private fun parseGroups(arr: JSONArray?): List<GroupInfo> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let(::parseGroup) }
    }

    private fun parseGroup(o: JSONObject): GroupInfo? {
        val id = o.optString("groupID")
        if (id.isBlank()) return null
        return GroupInfo(
            groupID = id,
            groupName = o.optString("groupName"),
            faceURL = o.optString("faceURL"),
            ownerUserID = o.optString("ownerUserID"),
            memberCount = o.optInt("memberCount"),
            introduction = o.optString("introduction"),
            notification = o.optString("notification"),
            createTime = o.optLong("createTime"),
            groupType = o.optInt("groupType"),
            status = o.optInt("status", 0),
        )
    }

    // ---------- Conversations ----------
    suspend fun markConversationRead(userID: String, conversationID: String) {
        post("/msg/mark_conversation_as_read", JSONObject().put("userID", userID).put("conversationID", conversationID))
    }

    suspend fun clearConversation(userID: String, conversationID: String) {
        post("/msg/clear_conversation_msg", JSONObject().put("userID", userID).put("conversationID", conversationID))
    }

    suspend fun setConversation(userID: String, conversationID: String, isPinned: Boolean? = null, recvMsgOpt: Int? = null) {
        val item = JSONObject().put("conversationID", conversationID)
        if (isPinned != null) item.put("isPinned", isPinned)
        if (recvMsgOpt != null) item.put("recvMsgOpt", recvMsgOpt)
        post("/conversation/set_conversations", JSONObject().put("userID", userID)
            .put("conversationList", JSONArray(listOf(item))))
    }

    // ---------- RustFS upload (same contract as Web Demo) ----------
    suspend fun uploadFile(userID: String, uri: Uri, displayName: String, size: Long, mime: String): UploadedMedia = withContext(Dispatchers.IO) {
        val safeName = displayName.replace(Regex("[^\\w.\\-\\u4e00-\\u9fa5]"), "_").ifBlank { "file_${System.currentTimeMillis()}" }
        val objectName = "$userID/${System.currentTimeMillis()}_$safeName"
        val init = post("/object/initiate_form_data", JSONObject()
            .put("name", objectName).put("size", size)
            .put("contentType", mime.ifBlank { "application/octet-stream" }).put("absolute", true))
        val uploadUrl = init.optString("url")
        val formData = init.optJSONObject("formData") ?: JSONObject()
        val fileField = init.optString("file").ifBlank { "file" }
        val id = init.optString("id")
        if (uploadUrl.isBlank() || id.isBlank()) throw AimError(0, "对象存储初始化返回缺少 url/id", "upload")

        val builder = MultipartBody.Builder().setType(MultipartBody.FORM)
        val keys = formData.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            builder.addFormDataPart(k, formData.optString(k))
        }
        val resolver = context.contentResolver
        val requestBody = object : RequestBody() {
            override fun contentType() = (mime.ifBlank { "application/octet-stream" }).toMediaType()
            override fun contentLength(): Long = size
            override fun writeTo(sink: BufferedSink) {
                resolver.openInputStream(uri)?.use { input -> sink.writeAll(input.source()) }
                    ?: throw IOException("无法读取所选文件")
            }
        }
        builder.addFormDataPart(fileField, displayName, requestBody)
        val req = Request.Builder().url(uploadUrl).post(builder.build()).build()
        try {
            clientFor(req.url.toString()).newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val errText = resp.body?.string().orEmpty().take(160)
                    throw AimError(resp.code, "文件上传失败（HTTP ${resp.code}）：$errText", "upload", resp.code >= 500)
                }
            }
        } catch (e: AimError) {
            throw e
        } catch (e: IOException) {
            throw AimError(AimError.NETWORK, "文件上传网络异常：${e.message}", "upload", true)
        }
        val completed = post("/object/complete_form_data", JSONObject().put("id", id))
        val url = completed.optString("url").ifBlank { uploadUrl }
        UploadedMedia(url, displayName, size, mime)
    }

    fun queryFileMeta(uri: Uri): Triple<String, Long, String> {
        var name = "file"
        var size = 0L
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val si = c.getColumnIndex(OpenableColumns.SIZE)
                    if (ni >= 0) name = c.getString(ni) ?: name
                    if (si >= 0 && !c.isNull(si)) size = c.getLong(si)
                }
            }
        }
        val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
        return Triple(name, size, mime)
    }
}