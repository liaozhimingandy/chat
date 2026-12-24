package com.aim.core.model

import org.json.JSONObject

data class AimUser(
    val userID: String,
    val nickname: String = "",
    val faceURL: String = "",
    val createTime: Long = 0,
    /** 公开用户名（user_name）：可空、全局唯一、大小写不敏感。空串表示未设置。 */
    val userName: String = "",
) {
    val displayName: String get() = nickname.ifBlank { userID }

    /** 有用户名时展示「用户名」，否则展示用户 ID —— 用户名不等于昵称，也不替代用户 ID。 */
    val identityLabel: String get() = if (userName.isNotBlank()) "@$userName" else userID
}

object MentionTypes {
    const val USER = "user"
    const val ALL = "all"
    const val ALL_NAME = "所有人"
    const val ALL_TAG = "AtAllTag"
    const val MAX_COUNT = 10
    const val SCHEMA_VERSION = 1
}

/**
 * Structured @ segment. [start]/[length] use UTF-16 code units, matching Kotlin String indices
 * and the SDK/Server protocol.
 */
data class MentionElem(
    val type: String,
    val userID: String = "",
    val displayName: String = "",
    val start: Int,
    val length: Int,
    val order: Int = 0,
) {
    val isAll: Boolean get() = type == MentionTypes.ALL
    val end: Int get() = start + length
    val label: String get() = "@" + displayName.ifBlank { if (isAll) MentionTypes.ALL_NAME else userID }
}

data class AppSession(
    val userID: String,
    val token: String,
    val nickname: String = "",
    val faceURL: String = "",
    val expiresAt: Long = 0,
    /** AIM Refresh Token：只保存在 Keystore 加密的 SessionVault 里，用于 Access Token 过期后自动续期。 */
    val refreshToken: String = "",
    /** 登录时使用的稳定设备 ID（服务端 devices.device_id），刷新与设备管理都依赖它。 */
    val deviceId: String = "",
)

/** AIM Server 签发的一对 Token（Logto 换取的 AIM 凭证，或者扫码授权后目标设备领取的凭证）。 */
data class AimTokens(
    val userID: String,
    val deviceID: String,
    val accessToken: String,
    val refreshToken: String,
    val expiresIn: Long = 0,
    val refreshExpiresIn: Long = 0,
)

/** 认证中心设备列表项（GET /auth/devices）。 */
data class AimDevice(
    val deviceID: String,
    val deviceType: String,
    val deviceName: String,
    val platform: String,
    val lastActiveAt: String,
    val status: String,
    val isCurrent: Boolean,
    val lastLoginAt: String = "",
    val firstLoginAt: String = "",
    val osVersion: String = "",
    val appVersion: String = "",
) {
    val typeLabel: String
        get() = when (deviceType) {
            "android" -> "Android"
            "ios" -> "iOS"
            "web" -> "网页"
            "desktop" -> "桌面端"
            else -> deviceType.ifBlank { "未知设备" }
        }
}

/** 认证中心设备登录事件（补偿接口 GET /auth/devices/events 与 IM 推送 auth.device 共用载荷）。 */
data class AimDeviceEvent(
    val eventID: String = "",
    val action: String = "",
    val deviceID: String = "",
    val deviceType: String = "",
    val deviceName: String = "",
    val platform: String = "",
    val osVersion: String = "",
    val appVersion: String = "",
    val timestamp: Long = 0L,
)

data class AimDeviceEventsPage(
    val events: List<AimDeviceEvent> = emptyList(),
    val serverTime: Long = 0L,
)

/** 扫码登录时展示给移动端用户的目标设备信息（POST /auth/qr/scan 的返回）。 */
data class QrLoginTarget(
    val qrLoginID: String,
    val status: String,
    val deviceType: String,
    val deviceName: String,
    val platform: String,
    val osVersion: String,
    val appVersion: String,
    val requestedAt: String,
    val expiresIn: Long,
)

data class ServerConfig(
    val apiUrl: String,
    val wsUrl: String,
    val brokerUrl: String,
)

object ConversationIds {
    fun direct(a: String, b: String): String {
        val pair = listOf(a, b).sorted()
        return "si_${pair[0]}_${pair[1]}"
    }

    fun group(groupID: String): String = "sg_$groupID"

    fun isGroup(conversationID: String): Boolean = conversationID.startsWith("sg_")

    fun peerOf(conversationID: String, me: String): String {
        if (!conversationID.startsWith("si_")) return ""
        val rest = conversationID.removePrefix("si_")
        if (me.isNotBlank()) {
            // User IDs may contain '_' (e.g. demo_probe_d / probe_d_u_local_b), so match the
            // known self ID as a whole token before falling back to a fixed split.
            if (rest.startsWith("${me}_")) return rest.removePrefix("${me}_")
            if (rest.endsWith("_$me")) return rest.removeSuffix("_$me")
        }
        val names = rest.split("_", limit = 2)
        return when {
            names.size < 2 -> ""
            names[0] == me -> names[1]
            names[1] == me -> names[0]
            else -> names.getOrElse(1) { "" }
        }
    }

    fun groupIdOf(conversationID: String): String =
        if (isGroup(conversationID)) conversationID.removePrefix("sg_") else ""
}

data class ConversationItem(
    val conversationID: String,
    val isGroup: Boolean,
    val peerID: String,
    val title: String,
    val faceURL: String = "",
    val unreadCount: Int = 0,
    val isPinned: Boolean = false,
    val muted: Boolean = false,
    val draft: String = "",
    val preview: String = "",
    val previewTime: Long = 0,
    val failed: Boolean = false,
    val memberNames: List<String> = emptyList(),
    // 已解散的群聊仍保留会话入口，只能查看历史消息（微信行为）
    val dissolved: Boolean = false,
    // 手动「标为未读」：无新消息时也保持一个红点
    val manualUnread: Boolean = false,
    // 系统通知会话（账号登录记录等）：在消息列表按普通会话参与时间排序
    val isSystem: Boolean = false,
    // 群聊 @ 提醒状态：0 无，1 @我，2 @所有人，3 @我且@所有人，4 群通知
    val groupAtType: Int = 0,
) {
    /** 会话列表 @ 提醒文案；仅真实被 @ 的群聊提醒展示，不伪造通知。 */
    val mentionLabel: String
        get() = when (groupAtType) {
            1, 3 -> "[有人@我]"
            2 -> "[@所有人]"
            else -> ""
        }
    val hasMentionReminder: Boolean get() = mentionLabel.isNotBlank()
}

data class Friend(
    val friendUserID: String,
    val nickname: String = "",
    val faceURL: String = "",
    val remark: String = "",
    val isPinned: Boolean = false,
    val ex: String = "",
    val createTime: Long = 0,
) {
    val displayName: String get() = remark.ifBlank { nickname.ifBlank { friendUserID } }
    val tags: List<String>
        get() = runCatching {
            val obj = JSONObject(ex)
            val arr = obj.optJSONArray("tags") ?: return@runCatching emptyList()
            (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotBlank() }
        }.getOrDefault(emptyList())
    val groupName: String
        get() = runCatching { JSONObject(ex).optString("groupName") }.getOrDefault("")
}

data class FriendRequest(
    val fromUserID: String,
    val toUserID: String,
    val nickname: String = "",
    val faceURL: String = "",
    val reqMsg: String = "",
    val handleResult: Int = 0,
    val createTime: Long = 0,
) {
    val pending: Boolean get() = handleResult == 0
}

data class GroupInfo(
    val groupID: String,
    val groupName: String = "",
    val faceURL: String = "",
    val ownerUserID: String = "",
    val memberCount: Int = 0,
    val introduction: String = "",
    val notification: String = "",
    val createTime: Long = 0,
    val groupType: Int = 0,
    val status: Int = 0,
) {
    // 群名允许为空：对外统一显示「群聊」，群 ID 只用于内部通信，绝不作为展示名
    val displayName: String get() = groupName.trim().ifBlank { "群聊" }
}

data class GroupMember(
    val groupID: String,
    val userID: String,
    val nickname: String = "",
    val faceURL: String = "",
    val roleLevel: Int = 20,
    val joinTime: Long = 0,
    val muteEndTime: Long = 0,
) {
    val displayName: String get() = nickname.ifBlank { userID }
    val isOwner: Boolean get() = roleLevel == 100
    val isAdmin: Boolean get() = roleLevel == 60
    val roleLabel: String get() = when (roleLevel) { 100 -> "群主"; 60 -> "管理员"; else -> "成员" }
    val muted: Boolean get() = muteEndTime > System.currentTimeMillis()
}

data class UploadedMedia(
    val url: String,
    val name: String,
    val size: Long,
    val mime: String,
)

data class CallHistoryEntry(
    val callID: String,
    val peerID: String = "",
    val peerName: String = "",
    val groupID: String = "",
    val groupName: String = "",
    val video: Boolean = false,
    val outgoing: Boolean = true,
    val groupCall: Boolean = false,
    val status: String = "ended",
    val startedAt: Long = System.currentTimeMillis(),
    val endedAt: Long = 0,
    val durationSeconds: Long = 0,
    val endReason: String = "",
)

object ContentTypes {
    const val TEXT = 101
    const val PICTURE = 102
    const val VOICE = 103
    const val VIDEO = 104
    const val FILE = 105
    const val AT_TEXT = 106
    const val MERGER = 107
    const val CARD = 108
    const val LOCATION = 109
    const val CUSTOM = 110
    const val REVOKE = 111
    const val TYPING = 113
    const val QUOTE = 114
    const val ADVANCED_TEXT = 117
    const val MARKDOWN = 118
    const val VOICE_CALL = 123
    const val VIDEO_CALL = 124
    const val REVOKE_NOTIFICATION = 2101
    const val DELETE_NOTIFICATION = 2102
}

object MessageStatus {
    const val SENDING = 1
    const val SENT = 2
    const val FAILED = 3
}

data class ChatMessage(
    val clientMsgID: String,
    val serverMsgID: String,
    val sendID: String,
    val recvID: String,
    val groupID: String,
    val sessionType: Int,
    val contentType: Int,
    val content: String,
    val sendTime: Long,
    val status: Int,
    val senderNickname: String = "",
    val senderFaceURL: String = "",
    val seq: Long = 0,
) {
    val isMine: Boolean = false
    val isGroup: Boolean get() = sessionType == 3 || groupID.isNotBlank()
    val isRevoked: Boolean get() = contentType == ContentTypes.REVOKE_NOTIFICATION || contentType == ContentTypes.REVOKE
    val body: MessageBody get() = MessageContent.decode(this)
    val preview: String get() = MessageContent.preview(this)
}

/**
 * 已不参与、但保留会话入口的群（微信行为）：可以进入查看/搜索历史消息，不能发消息。
 * - [kicked] = true 表示被管理员移出；false 表示群已解散。
 */
data class RetainedGroup(
    val name: String = "",
    val kicked: Boolean = false,
)

data class MessagePage(
    val messages: List<ChatMessage>,
    val isEnd: Boolean,
    val nextCursor: String = "",
)

object CapabilityNotes {
    const val GROUP_SEND = "群聊消息通过 im.sendMessage(groupID) 发送"
    const val MEDIA_SEND = "图片/视频/语音/文件/位置等消息通过 im.sendMessage 草稿发送"
    const val FORWARD_SEND = "引用消息通过 im.sendMessage(quote) 发送；合并转发仍受服务端能力限制"
    const val REACTION_EDIT = "当前 AIM SDK/Server 协议未提供消息 Reaction 与消息编辑 API"
    const val TYPING = "ChangeInputStates/GetInputStates 为 callback 式 legacy API，AAR 的 im.invoke 未透传回调，输入状态不可用"
    const val READ_RECEIPT = "协议未提供单条消息已读回执事件，界面只显示发送中/服务端已接收/发送失败，不将送达或已读伪造为已完成"
    const val MARK_UNREAD = "MarkConversationMessageAsRead/SetConversation 为 callback 式 API，AAR 未透传回调；服务端标记未读/草稿同步受限"
    const val DELETE_CONVERSATION = "删除会话需要 callback 式 DeleteConversationAndDeleteAllMsg/HideConversation，AAR 未透传回调"
    const val RESOURCE_PIPELINE = "AAR 未公开 CacheManager/DownloadManager/SDK Storage Path Provider 路径 API；仅使用 SDK 内部 dataDir 存储，资源下载使用系统 DownloadManager/Coil/Media3"
    const val PASSWORD_AUTH = "AIM Server 未提供账号密码登录接口；当前使用 Token Broker(userID+nickname) 或手动 Token 登录"
    const val TOKEN_REFRESH = "Server 无用户 Token 刷新接口；Token 过期需通过 Broker 重新登录或手动更新 Token"
    const val FCM = "存储库未包含 google-services.json，FCM 推送未配置；本地通知只由前台 SDK 事件触发，不代表 FCM 推送"
    const val QR_CODE = "AIM SDK AAR 与 Server 未提供二维码签发/解析/撤销接口：需要 POST /user/qrcode、POST /group/{id}/qrcode、POST /qr/resolve、POST /qr/group/join 等服务端安全令牌与校验接口；客户端禁止用内部用户 ID/MD5 伪造二维码或绕过好友/群权限"
    const val CALL_CONNECTED_AT = "Server 通话状态仅返回 answered_time（接听时刻），没有媒体真正连通后的 connected_at；客户端需在服务端 accepted 状态与 LiveKit Room/参与者真正连接后才进入 CONNECTED，并等待 Server 增加 connected_at 字段/事件以彻底统一双方计时"
    const val VIDEO_RENDER = "AAR 的 AIMMediaEngine 未暴露 LiveKit Room/Track/VideoRenderer，视频通话采集与信令可用但本地/远端画面渲染受阻"
    const val SEARCH_LOCAL = "消息全文搜索受 SDK 回调限制：SearchLocalMessages 为 callback 式 legacy API，AAR 未透传回调；当前搜索范围仅好友、群组与已加载会话标题/最新预览，不代表消息全文搜索"
    const val CALL_HISTORY = "通话历史按账号保存在本机 DataStore，用于本地回看；AIM Server 未提供通话历史查询接口"
}