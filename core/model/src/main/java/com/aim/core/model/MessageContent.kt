package com.aim.core.model

import android.util.Base64
import org.json.JSONObject
import java.nio.charset.StandardCharsets

sealed interface MessageBody {
    data class Text(val text: String) : MessageBody
    data class AtText(
        val text: String,
        val mentions: List<MentionElem> = emptyList(),
        val quotedSender: String = "",
        val quotedText: String = "",
    ) : MessageBody
    data class Image(val url: String, val thumbUrl: String, val width: Int, val height: Int, val name: String, val localUri: String = "") : MessageBody
    data class Video(val url: String, val thumbUrl: String, val duration: Int, val name: String, val localUri: String = "") : MessageBody
    data class Voice(val url: String, val duration: Int, val localPath: String = "") : MessageBody
    data class File(val url: String, val name: String, val size: Long, val mime: String) : MessageBody
    data class Location(
        val latitude: Double,
        val longitude: Double,
        val description: String,
        /** 地点名称，可为空（不做强制地理编码）。 */
        val name: String = "",
        val address: String = "",
        /** 权威坐标系标签，见 CoordinateTransform；消息里坐标始终是 WGS84。 */
        val coordinateSystem: String = "WGS84",
        /** 水平精度（米），0 表示未知。 */
        val horizontalAccuracy: Double = 0.0,
        val locationType: String = "static",
    ) : MessageBody {
        val hasName: Boolean get() = name.isNotBlank()
        /** 卡片主标题：名称优先，其次描述，最后兜底文案。 */
        val title: String get() = name.ifBlank { description }.ifBlank { "位置" }
        val coordinatesText: String get() = String.format("%.5f, %.5f", latitude, longitude)
        /** 精度差于 100 米视为粗略定位，卡片上要明确标注；0 表示系统未上报，单独显示"精度未知"。 */
        val coarse: Boolean get() = horizontalAccuracy > 100.0
        val accuracyText: String get() = when {
            horizontalAccuracy <= 0.0 -> "精度未知"
            horizontalAccuracy < 1.0 -> "精度约 1 米内"
            horizontalAccuracy > 100.0 -> "粗略定位，约 ${horizontalAccuracy.toInt()} 米"
            else -> "精度约 ${horizontalAccuracy.toInt()} 米"
        }
    }
    data class Quote(val text: String, val quotedSender: String, val quotedText: String) : MessageBody
    data class Merge(val title: String, val summary: List<String>, val count: Int) : MessageBody
    data class Card(val userID: String, val nickname: String, val faceURL: String) : MessageBody
    data class Sticker(
        val packID: String = "",
        val stickerID: String = "",
        val assetID: String = "",
        val format: String = "png",
        val thumbnail: String = "",
        val altText: String = "表情",
        val version: Int = 1,
        val url: String = "",
    ) : MessageBody {
        val hasStableAsset: Boolean get() = assetID.isNotBlank()
        val animated: Boolean get() = format == "gif" || format == "webp_animated"
    }
    data class CallRecord(
        val callID: String,
        val video: Boolean,
        val status: String,
        val outgoing: Boolean,
        val durationSeconds: Long,
        val endReason: String,
    ) : MessageBody
    data class Notice(val label: String, val detail: String) : MessageBody
    data class Unsupported(val type: Int, val text: String) : MessageBody
}

object MessageContent {
    val notices: Map<Int, String> = mapOf(
        1201 to "好友已通过", 1202 to "好友申请被拒", 1203 to "好友申请",
        1501 to "群聊已创建", 1502 to "群资料变更", 1503 to "入群申请", 1504 to "成员退出群聊",
        1505 to "入群申请已通过", 1506 to "入群申请被拒绝", 1507 to "群主已转让", 1508 to "成员被移出群聊",
        1509 to "成员被邀请入群", 1510 to "新成员加入群聊", 1511 to "群聊已解散", 1512 to "成员被禁言",
        1513 to "成员已解除禁言", 1514 to "全员禁言已开启", 1515 to "全员禁言已关闭", 1516 to "群成员资料变更",
        1517 to "成员被设为管理员", 1518 to "成员被取消管理员", 1519 to "群公告已更新", 1520 to "群名称已更新",
        2101 to "消息已撤回", 2102 to "消息已删除",
    )

    private val pad = Regex("^[A-Za-z0-9+/=\\r\\n]+$")

    fun decodeUtf8(raw: String): String {
        if (raw.isBlank()) return ""
        val trimmed = raw.trim()
        val direct = normalizeTextPayload(trimmed)
        if (direct != trimmed) return direct
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) return raw
        if (trimmed.length >= 2 && trimmed.startsWith("\"") && trimmed.endsWith("\"")) {
            val unquoted = runCatching { JSONObject("{\"v\":$trimmed}").optString("v") }.getOrNull()
            if (!unquoted.isNullOrBlank()) return decodeUtf8(unquoted)
        }
        if (trimmed.length >= 8 && trimmed.length % 4 == 0 && pad.matches(trimmed)) {
            val decoded = runCatching {
                String(Base64.decode(trimmed, Base64.DEFAULT), StandardCharsets.UTF_8)
            }.getOrNull()
            if (!decoded.isNullOrBlank() && decoded.all { it == '\n' || it == '\r' || it == '\t' || it.code >= 32 }) {
                return normalizeTextPayload(decoded)
            }
        }
        return raw
    }

    private fun normalizeTextPayload(text: String): String {
        val trimmed = text.trim()
        if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) return text
        return runCatching {
            val obj = JSONObject(trimmed)
            if (obj.length() == 1 && obj.has("content") && obj.opt("content") is String) obj.optString("content") else text
        }.getOrDefault(text)
    }

    fun fallbackElemContent(raw: JSONObject): String {
        val elemKeys = listOf(
            "textElem" to "content", "atTextElem" to "text",
            "pictureElem" to "sourcePath", "videoElem" to "videoPath",
            "soundElem" to "soundPath", "fileElem" to "filePath",
        )
        for ((elem, key) in elemKeys) {
            val obj = raw.optJSONObject(elem) ?: continue
            val v = obj.optString(key)
            if (v.isNotBlank()) return v
        }
        return ""
    }

    private fun unwrapMediaElem(obj: JSONObject?): JSONObject? {
        if (obj == null) return null
        val key = listOf("pictureElem", "videoElem", "soundElem", "fileElem").firstOrNull { obj.has(it) } ?: return obj
        return obj.optJSONObject(key) ?: obj
    }

    fun decode(msg: ChatMessage): MessageBody {
        val raw = decodeUtf8(msg.content.ifBlank { fallbackElemContentFromMessage(msg) }).trim()
        val type = msg.contentType
        if (notices.containsKey(type)) {
            return MessageBody.Notice(notices.getValue(type), noticeDetail(raw))
        }
        return when (type) {
            ContentTypes.TEXT, ContentTypes.ADVANCED_TEXT, ContentTypes.MARKDOWN -> {
                val obj = parseObject(raw)
                if (obj != null && obj.has("content")) MessageBody.Text(obj.optString("content"))
                else if (obj != null && obj.has("text") && type != ContentTypes.TEXT) MessageBody.Text(obj.optString("text"))
                else MessageBody.Text(raw)
            }
            ContentTypes.AT_TEXT -> {
                val obj = parseObject(raw)
                val text = obj?.optString("text")?.takeIf { it.isNotEmpty() } ?: normalizeTextPayload(raw)
                val mentions = parseMentions(obj, text)
                val quoted = obj?.optJSONObject("quoteMessage")
                val quotedSender = quoted?.optString("senderNickname").orEmpty()
                val quotedText = quoted?.let {
                    val ct = it.optInt("contentType", ContentTypes.TEXT)
                    decode(ChatMessage("", "", "", "", "", 1, ct, it.optString("content"), 0, MessageStatus.SENT)).shortText()
                }.orEmpty()
                MessageBody.AtText(text, mentions, quotedSender, quotedText)
            }
            ContentTypes.PICTURE -> {
                val obj = unwrapMediaElem(parseObject(raw))
                val source = obj?.optJSONObject("sourcePicture")
                val big = obj?.optJSONObject("bigPicture")
                val snap = obj?.optJSONObject("snapshotPicture")
                val url = choose(source?.optString("url"), big?.optString("url"), obj?.optString("url"), raw.takeIf { it.startsWith("http") || it.startsWith("/") })
                val thumb = choose(source?.optString("url"), url, snap?.optString("url"), big?.optString("url"), obj?.optString("snapshotUrl"))
                MessageBody.Image(
                    url = url,
                    thumbUrl = thumb,
                    width = source?.optInt("width") ?: obj?.optInt("width") ?: 0,
                    height = source?.optInt("height") ?: obj?.optInt("height") ?: 0,
                    name = obj?.optString("fileName") ?: "图片",
                    localUri = obj?.optString("localUri").orEmpty(),
                )
            }
            ContentTypes.VIDEO -> {
                val obj = unwrapMediaElem(parseObject(raw))
                MessageBody.Video(
                    choose(obj?.optString("videoUrl"), obj?.optString("url"), raw.takeIf { it.startsWith("http") || it.startsWith("/") }),
                    choose(obj?.optString("snapshotUrl"), obj?.optString("thumbUrl")),
                    (obj?.optInt("duration") ?: 0),
                    obj?.optString("fileName") ?: "视频",
                    obj?.optString("localUri").orEmpty(),
                )
            }
            ContentTypes.VOICE -> {
                val obj = unwrapMediaElem(parseObject(raw))
                MessageBody.Voice(
                    url = choose(obj?.optString("sourceUrl"), obj?.optString("url"), raw.takeIf { it.startsWith("http") || it.startsWith("/") }),
                    duration = obj?.optInt("duration") ?: 0,
                    localPath = obj?.optString("localPath").orEmpty(),
                )
            }
            ContentTypes.FILE -> {
                val obj = unwrapMediaElem(parseObject(raw))
                MessageBody.File(
                    choose(obj?.optString("fileUrl"), obj?.optString("url"), obj?.optString("sourceUrl"), raw.takeIf { it.startsWith("http") }),
                    obj?.optString("fileName") ?: "文件",
                    (obj?.optLong("fileSize") ?: obj?.optLong("size") ?: 0L),
                    obj?.optString("fileType") ?: "application/octet-stream",
                )
            }
            ContentTypes.LOCATION -> {
                val obj = parseObject(raw)
                val lat = obj?.optString("latitude")?.toDoubleOrNull() ?: obj?.optDouble("latitude") ?: 0.0
                val lng = obj?.optString("longitude")?.toDoubleOrNull() ?: obj?.optDouble("longitude") ?: 0.0
                val name = obj?.optString("name").orEmpty()
                val description = obj?.optString("description").orEmpty()
                MessageBody.Location(
                    latitude = lat,
                    longitude = lng,
                    // 旧消息只有 description；新消息名称/描述可能都为空，卡片自行兜底。
                    description = description.ifBlank { name },
                    name = name,
                    address = obj?.optString("address").orEmpty(),
                    coordinateSystem = obj?.optString("coordinateSystem").orEmpty().ifBlank { "WGS84" }.uppercase(),
                    horizontalAccuracy = obj?.optString("horizontalAccuracy")?.toDoubleOrNull()
                        ?: obj?.optDouble("horizontalAccuracy", 0.0) ?: 0.0,
                    locationType = obj?.optString("locationType").orEmpty().ifBlank { "static" },
                )
            }
            ContentTypes.QUOTE -> {
                val obj = parseObject(raw)
                val quoted = obj?.optJSONObject("quoteMessage") ?: obj?.optJSONObject("message")
                val quotedSender = quoted?.optString("senderNickname").orEmpty()
                val quotedText = quoted?.let {
                    val ct = it.optInt("contentType", ContentTypes.TEXT)
                    decode(ChatMessage("", "", "", "", "", 1, ct, it.optString("content"), 0, MessageStatus.SENT)).shortText()
                }.orEmpty()
                MessageBody.Quote(obj?.optString("text") ?: raw, quotedSender, quotedText)
            }
            ContentTypes.MERGER -> {
                val obj = parseObject(raw)
                val summaryArr = obj?.optJSONArray("summaryList")
                val summary = if (summaryArr == null) emptyList() else (0 until summaryArr.length()).map { summaryArr.optString(it) }.filter { it.isNotBlank() }
                val count = obj?.optJSONArray("messageList")?.length() ?: obj?.optInt("count") ?: summary.size
                MessageBody.Merge(obj?.optString("title") ?: "聊天记录", summary, count)
            }
            ContentTypes.CARD -> {
                val obj = parseObject(raw)
                MessageBody.Card(obj?.optString("userID").orEmpty(), obj?.optString("nickname").orEmpty(), obj?.optString("faceURL").orEmpty())
            }
            ContentTypes.CUSTOM -> {
                val obj = parseObject(raw)
                val sticker = parseSticker(obj)
                if (sticker != null) sticker
                else MessageBody.Unsupported(type, obj?.optString("description") ?: raw.ifBlank { "[自定义消息]" })
            }
            ContentTypes.VOICE_CALL, ContentTypes.VIDEO_CALL -> {
                val obj = parseObject(raw)
                MessageBody.CallRecord(
                    callID = obj?.optString("callID").orEmpty(),
                    video = type == ContentTypes.VIDEO_CALL || obj?.optString("callType") == "video",
                    status = obj?.optString("status") ?: "completed",
                    outgoing = obj?.optBoolean("outgoing", false) ?: false,
                    durationSeconds = (obj?.optLong("duration") ?: 0L),
                    endReason = obj?.optString("endReason").orEmpty(),
                )
            }
            else -> MessageBody.Unsupported(type, raw.ifBlank { "[暂不支持的消息类型 $type]" })
        }
    }

    /**
     * Parses both the legacy top-level sticker shape and the standard SDK CustomElem envelope
     * `{data:"<payload json>", extension:"sticker", description:"[表情]"}`.
     */
    private fun parseSticker(obj: JSONObject?): MessageBody.Sticker? {
        obj ?: return null
        val candidates = ArrayList<JSONObject>(4)
        if (obj.optString("customType") == "sticker") candidates.add(obj)
        val ext = obj.optString("extension")
        obj.optJSONObject("data")?.let { candidates.add(it) }
        val dataStr = obj.opt("data") as? String
        if (!dataStr.isNullOrBlank() && dataStr.trimStart().startsWith("{")) {
            parseObject(dataStr.trim())?.let { candidates.add(it) }
        }
        obj.optJSONObject("sticker")?.let { candidates.add(it) }
        for (candidate in candidates) {
            val payload = StickerPayload.fromJson(candidate) ?: continue
            if (payload.assetID.isBlank() && payload.url.isBlank()) continue
            if (ext.isNotBlank() && ext != "sticker" && obj.optString("customType") != "sticker" && candidate === obj) continue
            return MessageBody.Sticker(
                packID = payload.packID,
                stickerID = payload.stickerID,
                assetID = payload.assetID,
                format = payload.format.ifBlank { "png" },
                thumbnail = payload.thumbnail,
                altText = payload.altText.ifBlank { "表情" },
                version = payload.version,
                url = payload.url,
            )
        }
        return null
    }

    /**
     * SendMessage callbacks return MsgStruct with `content` cleared but typed `*Elem` objects populated.
     * Rebuild the content payload from those elements so sent media/quote/notice messages render immediately.
     */
    private fun contentFromElem(raw: JSONObject, contentType: Int): String {
        if (contentType == ContentTypes.AT_TEXT) {
            raw.optJSONObject("atTextElem")?.let { return it.toString() }
        }
        if (contentType == ContentTypes.TEXT || contentType == ContentTypes.AT_TEXT || contentType == ContentTypes.ADVANCED_TEXT) {
            val text = raw.optJSONObject("textElem")?.optString("content")
                ?: raw.optJSONObject("atTextElem")?.optString("text")
                ?: raw.optJSONObject("advancedTextElem")?.optString("text")
            if (!text.isNullOrBlank()) return text
        }
        val key = when (contentType) {
            ContentTypes.PICTURE -> "pictureElem"
            ContentTypes.VOICE -> "soundElem"
            ContentTypes.VIDEO -> "videoElem"
            ContentTypes.FILE -> "fileElem"
            ContentTypes.LOCATION -> "locationElem"
            ContentTypes.QUOTE -> "quoteElem"
            ContentTypes.MERGER -> "mergeElem"
            ContentTypes.CARD -> "cardElem"
            ContentTypes.CUSTOM -> "customElem"
            ContentTypes.VOICE_CALL, ContentTypes.VIDEO_CALL -> "callRecordElem"
            else -> ""
        }
        if (key.isNotBlank()) {
            raw.optJSONObject(key)?.let { return it.toString() }
        }
        return fallbackElemContent(raw)
    }

    private fun fallbackElemContentFromMessage(msg: ChatMessage): String = ""

    fun decodeRawJson(obj: JSONObject): ChatMessage {
        val raw = if (obj.optInt("contentType", 0) == 0 && obj.optString("clientMsgID").isBlank()) {
            obj.optJSONObject("message") ?: obj
        } else obj
        val contentType = raw.optInt("contentType", 0)
        val content = raw.optString("content").ifBlank { contentFromElem(raw, contentType) }
        val sendTime = raw.optLong("sendTime").takeIf { it > 0 } ?: raw.optLong("createTime")
        return ChatMessage(
            clientMsgID = raw.optString("clientMsgID"),
            serverMsgID = raw.optString("serverMsgID"),
            sendID = raw.optString("sendID"),
            recvID = raw.optString("recvID"),
            groupID = raw.optString("groupID"),
            sessionType = raw.optInt("sessionType", if (raw.optString("groupID").isNotBlank()) 3 else 1),
            contentType = contentType,
            content = content,
            sendTime = if (sendTime in 1..9_999_999_999L) sendTime * 1000 else sendTime,
            status = raw.optInt("status", MessageStatus.SENT),
            senderNickname = raw.optString("senderNickname"),
            senderFaceURL = raw.optString("senderFaceUrl").ifBlank { raw.optString("senderFaceURL") },
            seq = raw.optLong("seq"),
        )
    }

    fun preview(msg: ChatMessage): String = msg.body.shortText()

    fun revokedNoticeContent(revokerID: String, revokerNickname: String = "", revokeTime: Long = System.currentTimeMillis()): String {
        val detail = JSONObject()
            .put("revokerID", revokerID)
            .put("revokerNickname", revokerNickname)
            .put("revokeTime", revokeTime)
            .toString()
        return JSONObject().put("detail", detail).toString()
    }

    fun asRevokedNotice(
        msg: ChatMessage,
        revokerID: String = msg.sendID,
        revokerNickname: String = msg.senderNickname,
        revokeTime: Long = System.currentTimeMillis(),
    ): ChatMessage = msg.copy(
        contentType = ContentTypes.REVOKE_NOTIFICATION,
        content = revokedNoticeContent(revokerID, revokerNickname, revokeTime),
    )

    /** 撤回提示只展示可读文案，禁止把 SDK 通知正文中的 JSON 细节直接暴露给用户。 */
    fun revokedNoticeText(message: ChatMessage, me: String, isGroup: Boolean): String {
        val detail = (decode(message) as? MessageBody.Notice)?.detail.orEmpty()
        val obj = parseObject(detail)
        val revokerID = choose(obj?.optString("revokerID"), obj?.optString("revokerId"), obj?.optString("operatorID"))
            .ifBlank { message.sendID }
        val revokerNickname = choose(obj?.optString("revokerNickname"), obj?.optString("operatorNickname"))
        val actor = when {
            revokerID.isNotBlank() && revokerID == me -> "你"
            !isGroup -> "对方"
            revokerNickname.isNotBlank() -> revokerNickname
            message.sendID == revokerID && message.senderNickname.isNotBlank() -> message.senderNickname
            else -> "群成员"
        }
        return "${actor}撤回了一条消息"
    }

    fun MessageBody.shortText(): String = when (this) {
        is MessageBody.Text -> text.replace("\n", " ")
        is MessageBody.AtText -> text.replace("\n", " ").ifBlank { "[@消息]" }
        is MessageBody.Image -> "[图片]"
        is MessageBody.Video -> "[视频]"
        is MessageBody.Voice -> "[语音]"
        is MessageBody.File -> "[文件] $name"
        is MessageBody.Location -> "[位置] $title".trim()
        is MessageBody.Quote -> text.replace("\n", " ").ifBlank { "[引用消息]" }
        is MessageBody.Merge -> "[聊天记录] $title"
        is MessageBody.Card -> "[名片] ${nickname.ifBlank { userID }}"
        is MessageBody.Sticker -> "[表情]"
        is MessageBody.CallRecord -> if (video) "视频通话" else "语音通话"
        is MessageBody.Notice -> label
        is MessageBody.Unsupported -> text.ifBlank { "[消息]" }
    }

    private fun parseMentions(obj: JSONObject?, text: String): List<MentionElem> {
        if (obj == null) return emptyList()
        val array = obj.optJSONArray("mentions")
        if (array != null && array.length() > 0) {
            val parsed = (0 until array.length()).mapNotNull { i ->
                val m = array.optJSONObject(i) ?: return@mapNotNull null
                val type = m.optString("type")
                if (type != MentionTypes.USER && type != MentionTypes.ALL) return@mapNotNull null
                val start = m.optInt("start", -1)
                val length = m.optInt("length", 0)
                if (start < 0 || length <= 0 || start + length > text.length) return@mapNotNull null
                val userID = m.optString("userID")
                val rawName = m.optString("displayName")
                val displayName = rawName.ifBlank { if (type == MentionTypes.ALL) MentionTypes.ALL_NAME else userID }
                MentionElem(
                    type = type,
                    userID = if (type == MentionTypes.ALL) "" else userID,
                    displayName = displayName,
                    start = start,
                    length = length,
                    order = m.optInt("order", i),
                )
            }.sortedBy { it.order }
            if (parsed.isNotEmpty()) return parsed
        }
        // 历史 AtText 只有 atUserList / atUsersInfo：按出现位置推导可点击区间用于展示。
        val users = obj.optJSONArray("atUserList")
        if (users == null || users.length() == 0) return emptyList()
        val names = mutableMapOf<String, String>()
        val infos = obj.optJSONArray("atUsersInfo")
        if (infos != null) {
            for (i in 0 until infos.length()) {
                val info = infos.optJSONObject(i) ?: continue
                val uid = info.optString("atUserID").ifBlank { info.optString("atUserId") }
                val nick = info.optString("groupNickname").ifBlank { info.optString("atUserNickname") }
                if (uid.isNotBlank() && nick.isNotBlank()) names[uid] = nick
            }
        }
        val result = mutableListOf<MentionElem>()
        var cursor = 0
        for (i in 0 until users.length()) {
            val uid = users.optString(i)
            if (uid.isBlank()) continue
            val isAll = uid == MentionTypes.ALL_TAG
            val name = if (isAll) MentionTypes.ALL_NAME else names[uid].orEmpty().ifBlank { uid }
            val label = "@$name"
            val start = text.indexOf(label, cursor)
            if (start < 0) continue
            result += MentionElem(
                type = if (isAll) MentionTypes.ALL else MentionTypes.USER,
                userID = if (isAll) "" else uid,
                displayName = name,
                start = start,
                length = label.length,
                order = result.size,
            )
            cursor = start + label.length
        }
        return result
    }

    private fun parseObject(raw: String): JSONObject? {
        val t = raw.trim()
        if (!t.startsWith("{")) return null
        return runCatching { JSONObject(t) }.getOrNull()
    }

    private fun choose(vararg values: String?): String =
        values.firstOrNull { !it.isNullOrBlank() && it.trim().lowercase() != "null" }?.trim().orEmpty()

    private fun noticeDetail(raw: String): String {
        val obj = parseObject(raw) ?: return ""
        return listOf("detail", "text", "content", "notification").firstNotNullOfOrNull { key ->
            obj.optString(key).takeIf { it.isNotBlank() }
        }.orEmpty()
    }
}