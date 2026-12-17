package com.aim.core.model

import android.util.Base64
import org.json.JSONObject
import java.nio.charset.StandardCharsets

sealed interface MessageBody {
    data class Text(val text: String) : MessageBody
    data class Image(val url: String, val thumbUrl: String, val width: Int, val height: Int, val name: String) : MessageBody
    data class Video(val url: String, val thumbUrl: String, val duration: Int, val name: String) : MessageBody
    data class Voice(val url: String, val duration: Int) : MessageBody
    data class File(val url: String, val name: String, val size: Long, val mime: String) : MessageBody
    data class Location(val latitude: Double, val longitude: Double, val description: String) : MessageBody
    data class Quote(val text: String, val quotedSender: String, val quotedText: String) : MessageBody
    data class Merge(val title: String, val summary: List<String>, val count: Int) : MessageBody
    data class Card(val userID: String, val nickname: String, val faceURL: String) : MessageBody
    data class Sticker(val url: String) : MessageBody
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
        if (trimmed.startsWith("{") || trimmed.startsWith("[") || trimmed.startsWith("\"")) return raw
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
                MessageBody.Text(obj?.optString("text") ?: normalizeTextPayload(raw))
            }
            ContentTypes.PICTURE -> {
                val obj = parseObject(raw)
                val source = obj?.optJSONObject("sourcePicture")
                val big = obj?.optJSONObject("bigPicture")
                val snap = obj?.optJSONObject("snapshotPicture")
                val url = choose(obj?.optString("url"), source?.optString("url"), big?.optString("url"), raw.takeIf { it.startsWith("http") })
                val thumb = choose(obj?.optString("snapshotUrl"), snap?.optString("url"), source?.optString("url"), url)
                MessageBody.Image(url, thumb, source?.optInt("width") ?: obj?.optInt("width") ?: 0,
                    source?.optInt("height") ?: obj?.optInt("height") ?: 0, obj?.optString("fileName") ?: "图片")
            }
            ContentTypes.VIDEO -> {
                val obj = parseObject(raw)
                MessageBody.Video(
                    choose(obj?.optString("videoUrl"), obj?.optString("url"), raw.takeIf { it.startsWith("http") }),
                    choose(obj?.optString("snapshotUrl"), obj?.optString("thumbUrl")),
                    (obj?.optInt("duration") ?: 0),
                    obj?.optString("fileName") ?: "视频",
                )
            }
            ContentTypes.VOICE -> {
                val obj = parseObject(raw)
                MessageBody.Voice(choose(obj?.optString("sourceUrl"), obj?.optString("url"), raw.takeIf { it.startsWith("http") }), obj?.optInt("duration") ?: 0)
            }
            ContentTypes.FILE -> {
                val obj = parseObject(raw)
                MessageBody.File(
                    choose(obj?.optString("fileUrl"), obj?.optString("url"), obj?.optString("sourceUrl"), raw.takeIf { it.startsWith("http") }),
                    obj?.optString("fileName") ?: "文件",
                    (obj?.optLong("fileSize") ?: obj?.optLong("size") ?: 0L),
                    obj?.optString("fileType") ?: "application/octet-stream",
                )
            }
            ContentTypes.LOCATION -> {
                val obj = parseObject(raw)
                MessageBody.Location(
                    obj?.optString("latitude")?.toDoubleOrNull() ?: obj?.optDouble("latitude") ?: 0.0,
                    obj?.optString("longitude")?.toDoubleOrNull() ?: obj?.optDouble("longitude") ?: 0.0,
                    obj?.optString("description") ?: "位置",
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
                val isSticker = obj?.optString("customType") == "sticker" && !obj.optString("url").isNullOrBlank()
                if (isSticker) MessageBody.Sticker(obj?.optString("url").orEmpty())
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

    private fun fallbackElemContentFromMessage(msg: ChatMessage): String = ""

    fun decodeRawJson(raw: JSONObject): ChatMessage {
        val contentType = raw.optInt("contentType", 0)
        val content = raw.optString("content").ifBlank { fallbackElemContent(raw) }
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

    fun MessageBody.shortText(): String = when (this) {
        is MessageBody.Text -> text.replace("\n", " ")
        is MessageBody.Image -> "[图片]"
        is MessageBody.Video -> "[视频]"
        is MessageBody.Voice -> "[语音]"
        is MessageBody.File -> "[文件] $name"
        is MessageBody.Location -> "[位置] $description"
        is MessageBody.Quote -> text.replace("\n", " ").ifBlank { "[引用消息]" }
        is MessageBody.Merge -> "[聊天记录] $title"
        is MessageBody.Card -> "[名片] ${nickname.ifBlank { userID }}"
        is MessageBody.Sticker -> "[表情]"
        is MessageBody.CallRecord -> if (video) "视频通话" else "语音通话"
        is MessageBody.Notice -> label
        is MessageBody.Unsupported -> text.ifBlank { "[消息]" }
    }

    private fun parseObject(raw: String): JSONObject? {
        val t = raw.trim()
        if (!t.startsWith("{")) return null
        return runCatching { JSONObject(t) }.getOrNull()
    }

    private fun choose(vararg values: String?): String = values.firstOrNull { !it.isNullOrBlank() && !it.startsWith("/") }.orEmpty()

    private fun noticeDetail(raw: String): String {
        val obj = parseObject(raw) ?: return ""
        return listOf("detail", "text", "content", "notification").firstNotNullOfOrNull { key ->
            obj.optString(key).takeIf { it.isNotBlank() }
        }.orEmpty()
    }
}