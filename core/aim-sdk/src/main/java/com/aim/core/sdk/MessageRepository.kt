package com.aim.core.sdk

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.aim.core.common.AimError
import com.aim.core.model.CapabilityNotes
import com.aim.core.model.ChatMessage
import com.aim.core.model.ConversationIds
import com.aim.core.model.MessageBody
import com.aim.core.model.MessageContent
import com.aim.core.model.MessagePage
import com.aim.core.model.MessageStatus
import com.aim.core.sdk.event.AimErrorSource
import com.aim.core.sdk.event.AimSdkError
import com.aim.core.sdk.event.AimSdkEvent
import com.aim.core.sdk.event.AimSendCallback
import dagger.hilt.android.qualifiers.ApplicationContext
import im.aim.sdk.AIMProtocol
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MessageRepository @Inject constructor(
    private val sdk: AimSdkManager,
    @ApplicationContext private val context: Context,
) {
    private val sendMutexes = ConcurrentHashMap<String, Mutex>()

    private fun sendMutex(conversationID: String): Mutex = sendMutexes.getOrPut(conversationID) { Mutex() }

    /** Returns the cached chat media/cache directories that are safe to clean on cold process start. */
    fun cleanupStaleTemporaryFiles() {
        listOf("aim_outbox", "aim_upload").forEach { folder ->
            val dir = File(context.cacheDir, folder)
            dir.listFiles()?.forEach { f -> runCatching { f.deleteRecursively() } }
        }
    }

    /** 撤回逻辑由 SDK Core 统一封装：时间窗口、服务端撤回、本地缓存更新和事件通知都在 Core 内完成。 */
    suspend fun revokeMessage(conversationID: String, clientMsgID: String) = withContext(Dispatchers.IO) {
        if (conversationID.isBlank() || clientMsgID.isBlank()) {
            throw AimError(1001, "消息尚未同步完成，请稍后重试", source = "message")
        }
        sdk.ensureClient().im.revokeMessage(conversationID, clientMsgID)
    }

    suspend fun loadHistory(conversationID: String, startClientMsgID: String = "", count: Int = 30): MessagePage {
        val raw = withContext(Dispatchers.IO) {
            sdk.ensureClient().im.historyRaw(conversationID, startClientMsgID, count)
        }
        val arr = raw.optJSONArray("messageList")
        val rawLength = arr?.length() ?: 0
        val messages = if (arr == null) emptyList() else (0 until arr.length())
            .mapNotNull { i -> arr.optJSONObject(i)?.let(MessageContent::decodeRawJson) }
            .sortedBy { it.sendTime }
        val nextCursor = messages.firstOrNull()?.clientMsgID.orEmpty()
        val isEnd = raw.optBoolean("isEnd", rawLength < count) || rawLength < count || nextCursor.isBlank()
        return MessagePage(messages, isEnd, nextCursor)
    }

    /**
     * Sends any SDK draft through the unified `im.sendMessage` entry. The Go runtime supports
     * single/group targets and text/image/video/sound/file/location/quote draft types.
     */
    suspend fun sendDraft(
        conversationID: String,
        draft: JSONObject,
        callback: AimSendCallback? = null,
    ): ChatMessage = sendMutex(conversationID).withLock {
        sendDraftLocked(conversationID, draft, callback)
    }

    private suspend fun sendDraftLocked(
        conversationID: String,
        draft: JSONObject,
        callback: AimSendCallback? = null,
    ): ChatMessage {
        val uid = sdk.currentUserID().ifBlank { throw AimError(AimError.AUTH, "未登录", source = "auth") }
        val isGroup = ConversationIds.isGroup(conversationID)
        val groupID = if (isGroup) ConversationIds.groupIdOf(conversationID) else ""
        val peer = if (isGroup) "" else ConversationIds.peerOf(conversationID, uid)
        if (!isGroup && peer.isBlank()) throw AimError(1001, "无法解析单聊会话对端")
        if (isGroup && groupID.isBlank()) throw AimError(1001, "无法解析群聊 ID")

        // clientMsgID 由 SDK Core 的消息构建器统一生成；Android 不自行生成或推断消息状态。
        callback?.onStart()
        return coroutineScope {
            var resolvedId = ""
            val progressJob = if (callback != null) {
                launch(start = CoroutineStart.UNDISPATCHED) {
                    sdk.events.filterIsInstance<AimSdkEvent.MessageSendProgress>()
                        .collect {
                            if (resolvedId.isEmpty() || it.clientMsgID == resolvedId) {
                                runCatching { callback.onProgress(it.progress) }
                            }
                        }
                }
            } else null
            try {
                val raw = try {
                    withContext(Dispatchers.IO) {
                        sdk.ensureClient().im.sendMessage(
                            draft = draft,
                            recvID = if (isGroup) "" else peer,
                            groupID = groupID,
                        )
                    }
                } catch (e: Throwable) {
                    throw sdk.mapError(e, AimErrorSource.MESSAGE)
                }
                if (raw.length() == 0) {
                    throw AimError(AimError.CAPABILITY, "发送结果为空：服务端或 SDK 未返回消息记录", source = "message")
                }
                val sdkClientMsgID = raw.optString("clientMsgID")
                resolvedId = sdkClientMsgID
                val decoded = MessageContent.decodeRawJson(raw)
                val terminalStatus = when (raw.optString("status")) {
                    "sent" -> MessageStatus.SENT
                    "failed" -> MessageStatus.FAILED
                    else -> decoded.status
                }
                val result = decoded.copy(
                    clientMsgID = decoded.clientMsgID.ifBlank { sdkClientMsgID },
                    serverMsgID = decoded.serverMsgID.ifBlank { raw.optString("serverMsgID") },
                    sendID = decoded.sendID.ifBlank { uid },
                    recvID = decoded.recvID.ifBlank { peer },
                    groupID = decoded.groupID.ifBlank { groupID },
                    sessionType = decoded.sessionType.takeIf { it > 0 } ?: if (isGroup) 3 else 1,
                    status = terminalStatus,
                )
                runCatching { callback?.onSuccess(result) }
                result
            } catch (e: Throwable) {
                val mapped = if (e is AimError) e else sdk.mapError(e, AimErrorSource.MESSAGE)
                runCatching { callback?.onError(AimSdkError.from(mapped, AimErrorSource.MESSAGE, resolvedId.takeIf { it.isNotBlank() })) }
                throw mapped
            } finally {
                progressJob?.cancel()
            }
        }
    }

    suspend fun sendText(conversationID: String, text: String): ChatMessage {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) throw AimError(1001, "消息内容不能为空")
        return sendDraft(conversationID, JSONObject().put("type", "text").put("text", trimmed))
    }

    suspend fun sendQuote(conversationID: String, text: String, quoted: ChatMessage): ChatMessage {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) throw AimError(1001, "消息内容不能为空")
        val quote = quotedDraftMessage(quoted)
        return sendDraft(
            conversationID,
            JSONObject()
                .put("type", "quote")
                .put("text", trimmed)
                .put("quoteMessage", quote),
        )
    }

    private fun progressCallback(onProgress: ((Int) -> Unit)?): AimSendCallback? {
        if (onProgress == null) return null
        return object : AimSendCallback {
            override fun onProgress(percent: Int) = onProgress(percent)
            override fun onSuccess(message: ChatMessage) = Unit
            override fun onError(error: AimSdkError) = Unit
        }
    }

    suspend fun sendImage(
        conversationID: String,
        uri: Uri,
        name: String,
        onProgress: ((Int) -> Unit)? = null,
    ): ChatMessage {
        val file = cacheUri(uri, name.ifBlank { "image.jpg" }, "image")
        try {
            if (file.length() > 25L * 1024 * 1024) {
                throw AimError(1001, "图片超过 25MB，暂时无法发送")
            }
            val draft = JSONObject()
                .put("type", "image")
                .put("path", file.absolutePath)
                .put("fileName", name.ifBlank { file.name })
            return sendDraft(conversationID, draft, progressCallback(onProgress))
        } finally {
            // The optimistic bubble keeps the app-private cached path/original URI, so the staging
            // copy in cache/aim_outbox is only needed for the duration of this request.
            runCatching { file.delete() }
        }
    }

    suspend fun sendVideo(
        conversationID: String,
        uri: Uri,
        name: String,
        onProgress: ((Int) -> Unit)? = null,
    ): ChatMessage {
        val videoFile = cacheUri(uri, name.ifBlank { "video.mp4" }, "video")
        val snapshot = extractVideoSnapshot(videoFile)
        val metaRetriever = MediaMetadataRetriever()
        val durationSeconds = try {
            runCatching {
                metaRetriever.setDataSource(videoFile.absolutePath)
                val ms = metaRetriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                (ms / 1000L).coerceAtLeast(1L)
            }.getOrDefault(1L)
        } finally {
            runCatching { metaRetriever.release() }
        }
        val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull().orEmpty().ifBlank { "video/mp4" }
        val draft = JSONObject()
            .put("type", "video")
            .put("path", videoFile.absolutePath)
            .put("snapshotPath", snapshot.absolutePath)
            .put("videoType", mime)
            .put("duration", durationSeconds)
            .put("fileName", name.ifBlank { videoFile.name })
        return try {
            sendDraft(conversationID, draft, progressCallback(onProgress))
        } finally {
            runCatching { videoFile.delete() }
            runCatching { snapshot.delete() }
        }
    }

    suspend fun sendFile(
        conversationID: String,
        uri: Uri,
        name: String,
        onProgress: ((Int) -> Unit)? = null,
    ): ChatMessage {
        val file = cacheUri(uri, name.ifBlank { "file" }, "file")
        val draft = JSONObject()
            .put("type", "file")
            .put("path", file.absolutePath)
            .put("fileName", name.ifBlank { file.name })
        return try {
            sendDraft(conversationID, draft, progressCallback(onProgress))
        } finally {
            runCatching { file.delete() }
        }
    }

    suspend fun sendLocation(conversationID: String, description: String, longitude: Double, latitude: Double): ChatMessage {
        if (longitude !in -180.0..180.0 || latitude !in -90.0..90.0) {
            throw AimError(1001, "位置坐标超出范围，请检查经纬度")
        }
        val draft = JSONObject()
            .put("type", "location")
            .put("description", description.trim().ifBlank { "位置" })
            .put("longitude", longitude)
            .put("latitude", latitude)
        return sendDraft(conversationID, draft)
    }

    suspend fun sendVoice(
        conversationID: String,
        file: File,
        durationSeconds: Long,
        onProgress: ((Int) -> Unit)? = null,
    ): ChatMessage {
        if (!file.exists() || file.length() < 128L) throw AimError(1001, "录音文件为空，请重新录制")
        val realDuration = durationSeconds.takeIf { it > 0 } ?: runCatching {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(file.absolutePath)
                ((retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) / 1000L)
            } finally {
                runCatching { retriever.release() }
            }
        }.getOrDefault(1L).coerceAtLeast(1L)
        val draft = JSONObject()
            .put("type", "sound")
            .put("path", file.absolutePath)
            .put("duration", realDuration)
        return sendDraft(conversationID, draft, progressCallback(onProgress))
    }

    fun mediaSendUnavailable(): Nothing = throw AimError(AimError.CAPABILITY, CapabilityNotes.MEDIA_SEND, "capability_unavailable")
    fun forwardUnavailable(): Nothing = throw AimError(AimError.CAPABILITY, CapabilityNotes.FORWARD_SEND, "capability_unavailable")
    fun reactionEditUnavailable(): Nothing = throw AimError(AimError.CAPABILITY, CapabilityNotes.REACTION_EDIT, "capability_unavailable")
    fun typingUnavailable(): Nothing = throw AimError(AimError.CAPABILITY, CapabilityNotes.TYPING, "capability_unavailable")
    fun markUnreadUnavailable(): Nothing = throw AimError(AimError.CAPABILITY, CapabilityNotes.MARK_UNREAD, "capability_unavailable")

    suspend fun sdkVersion(): String = AIMProtocol.SDK_VERSION.ifBlank { "unknown" }

    private fun cacheUri(uri: Uri, fileName: String, folder: String): File {
        val safe = fileName.substringAfterLast('/').replace(Regex("[^A-Za-z0-9._\\-\\u4e00-\\u9fff]"), "_").take(80)
            .ifBlank { folder }
        val dir = File(context.cacheDir, "aim_outbox").apply { mkdirs() }
        val target = File(dir, "${System.nanoTime()}_$safe")
        val input = context.contentResolver.openInputStream(uri)
            ?: throw AimError(1001, "无法读取所选文件（$folder）")
        input.use { src -> FileOutputStream(target).use { dst -> src.copyTo(dst) } }
        if (!target.exists() || target.length() <= 0L) throw AimError(1001, "所选文件为空")
        return target
    }

    private fun extractVideoSnapshot(video: File): File {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(video.absolutePath)
            val frame = retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.frameAtTime
                ?: throw AimError(1001, "无法生成视频封面")
            val out = File(video.parentFile, "${video.nameWithoutExtension}_snapshot.jpg")
            FileOutputStream(out).use { stream -> frame.compress(Bitmap.CompressFormat.JPEG, 85, stream) }
            out
        } catch (e: Throwable) {
            if (e is AimError) throw e
            throw AimError(1001, "无法解析视频：${e.message ?: "格式不受支持"}")
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun quotedDraftMessage(msg: ChatMessage): JSONObject {
        val body = MessageContent.decode(msg)
        val json = JSONObject()
            .put("clientMsgID", msg.clientMsgID)
            .put("serverMsgID", msg.serverMsgID)
            .put("sendID", msg.sendID)
            .put("recvID", msg.recvID)
            .put("groupID", msg.groupID)
            .put("sessionType", msg.sessionType)
            .put("contentType", msg.contentType)
            .put("content", msg.content)
            .put("sendTime", msg.sendTime)
            .put("createTime", msg.sendTime)
            .put("senderNickname", msg.senderNickname)
            .put("senderFaceUrl", msg.senderFaceURL)
        when (body) {
            is MessageBody.Text -> json.put("textElem", JSONObject().put("content", body.text))
            is MessageBody.Quote -> json.put("textElem", JSONObject().put("content", body.text))
            else -> Unit
        }
        return json
    }
}