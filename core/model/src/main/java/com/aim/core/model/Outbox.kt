package com.aim.core.model

import org.json.JSONArray
import org.json.JSONObject

/**
 * One locally persisted outgoing message. The optimistic message content is kept verbatim so a
 * process restart can re-render the bubble, while the payload fields let the sender re-submit the
 * exact same request without rebuilding UI state.
 */
data class OutboxEntry(
    val localID: String,
    val conversationID: String,
    val kind: String,
    val text: String = "",
    val uri: String = "",
    val fileName: String = "",
    val localPath: String = "",
    val duration: Long = 0,
    val longitude: Double = 0.0,
    val latitude: Double = 0.0,
    val quoted: ChatMessage? = null,
    val content: String = "",
    val sendTime: Long = 0,
    val status: Int = MessageStatus.SENDING,
    val error: String = "",
)

/** Persisted outbox payloads never contain auth tokens; only the message the user chose to send. */
object OutboxCodec {
    fun encode(entries: List<OutboxEntry>): String {
        val arr = JSONArray()
        entries.sortedBy { it.sendTime }.forEach { arr.put(entryToJson(it)) }
        return arr.toString()
    }

    fun decode(raw: String): List<OutboxEntry> = runCatching {
        val arr = JSONArray(raw)
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val localID = o.optString("localID")
            val conversationID = o.optString("conversationID")
            val kind = o.optString("kind")
            if (localID.isBlank() || conversationID.isBlank() || kind.isBlank()) return@mapNotNull null
            OutboxEntry(
                localID = localID,
                conversationID = conversationID,
                kind = kind,
                text = o.optString("text"),
                uri = o.optString("uri"),
                fileName = o.optString("fileName"),
                localPath = o.optString("localPath"),
                duration = o.optLong("duration"),
                longitude = o.optDouble("longitude", 0.0),
                latitude = o.optDouble("latitude", 0.0),
                quoted = o.optJSONObject("quoted")?.let(::messageFromJson),
                content = o.optString("content"),
                sendTime = o.optLong("sendTime"),
                status = o.optInt("status", MessageStatus.SENDING),
                error = o.optString("error"),
            )
        }.sortedBy { it.sendTime }
    }.getOrDefault(emptyList())

    private fun entryToJson(e: OutboxEntry): JSONObject = JSONObject()
        .put("localID", e.localID)
        .put("conversationID", e.conversationID)
        .put("kind", e.kind)
        .put("text", e.text)
        .put("uri", e.uri)
        .put("fileName", e.fileName)
        .put("localPath", e.localPath)
        .put("duration", e.duration)
        .put("longitude", e.longitude)
        .put("latitude", e.latitude)
        .apply { e.quoted?.let { put("quoted", messageToJson(it)) } }
        .put("content", e.content)
        .put("sendTime", e.sendTime)
        .put("status", e.status)
        .put("error", e.error)

    private fun messageToJson(m: ChatMessage): JSONObject = JSONObject()
        .put("clientMsgID", m.clientMsgID)
        .put("serverMsgID", m.serverMsgID)
        .put("sendID", m.sendID)
        .put("recvID", m.recvID)
        .put("groupID", m.groupID)
        .put("sessionType", m.sessionType)
        .put("contentType", m.contentType)
        .put("content", m.content)
        .put("sendTime", m.sendTime)
        .put("status", m.status)
        .put("senderNickname", m.senderNickname)
        .put("senderFaceURL", m.senderFaceURL)
        .put("seq", m.seq)

    private fun messageFromJson(o: JSONObject): ChatMessage = ChatMessage(
        clientMsgID = o.optString("clientMsgID"),
        serverMsgID = o.optString("serverMsgID"),
        sendID = o.optString("sendID"),
        recvID = o.optString("recvID"),
        groupID = o.optString("groupID"),
        sessionType = o.optInt("sessionType"),
        contentType = o.optInt("contentType"),
        content = o.optString("content"),
        sendTime = o.optLong("sendTime"),
        status = o.optInt("status"),
        senderNickname = o.optString("senderNickname"),
        senderFaceURL = o.optString("senderFaceURL"),
        seq = o.optLong("seq"),
    )
}