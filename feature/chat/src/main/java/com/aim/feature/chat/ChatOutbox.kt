package com.aim.feature.chat

import android.net.Uri
import com.aim.core.model.ChatMessage
import com.aim.core.model.OutboxEntry
import com.aim.core.sdk.AimSdkManager
import com.aim.core.sdk.MessageRepository
import com.aim.core.storage.SettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import javax.inject.Inject
import javax.inject.Singleton

sealed interface OutgoingPayload {
    data class Text(val text: String) : OutgoingPayload
    data class Quote(val text: String, val quoted: ChatMessage) : OutgoingPayload
    data class Image(val uri: Uri, val name: String) : OutgoingPayload
    data class Video(val uri: Uri, val name: String) : OutgoingPayload
    data class FileAttachment(val uri: Uri, val name: String) : OutgoingPayload
    data class Location(val description: String, val longitude: Double, val latitude: Double) : OutgoingPayload
    data class Card(val userID: String, val nickname: String, val faceURL: String) : OutgoingPayload
    data class Voice(val file: File, val duration: Long) : OutgoingPayload
}

sealed interface OutboxResult {
    val accountID: String
    val conversationID: String
    val localID: String

    data class Success(
        override val accountID: String,
        override val conversationID: String,
        override val localID: String,
        val message: ChatMessage,
    ) : OutboxResult

    data class Failure(
        override val accountID: String,
        override val conversationID: String,
        override val localID: String,
        val message: String,
    ) : OutboxResult
}

data class OutboxProgress(
    val accountID: String,
    val conversationID: String,
    val localID: String,
    val percent: Int,
)

/**
 * Application-scoped outgoing message dispatcher.
 *
 * It persists the optimistic message before calling SDK Core, survives ChatViewModel destruction
 * (leaving the chat does not cancel an in-flight send), serializes sends per conversation so upload
 * progress events cannot be attributed to the wrong bubble, and keeps failed entries for retry.
 */
@Singleton
class ChatOutboxDispatcher @Inject constructor(
    private val messageRepo: MessageRepository,
    private val settings: SettingsStore,
    private val sdk: AimSdkManager,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mutexes = ConcurrentHashMap<String, Mutex>()
    private val jobs = ConcurrentHashMap<String, CopyOnWriteArrayList<kotlinx.coroutines.Job>>()

    private val _results = MutableSharedFlow<OutboxResult>(extraBufferCapacity = 128)
    val results = _results.asSharedFlow()

    private val _progress = MutableSharedFlow<OutboxProgress>(extraBufferCapacity = 128)
    val progress = _progress.asSharedFlow()

    private fun key(accountID: String, conversationID: String) = "$accountID|$conversationID"
    private fun mutexFor(k: String): Mutex = mutexes.getOrPut(k) { Mutex() }

    fun enqueue(
        accountID: String,
        conversationID: String,
        localID: String,
        payload: OutgoingPayload,
        optimisticContent: String,
        sendTime: Long,
    ) {
        if (accountID.isBlank() || conversationID.isBlank() || localID.isBlank()) return
        val k = key(accountID, conversationID)
        val mutex = mutexFor(k)
        val entry = payload.toEntry(
            localID = localID,
            conversationID = conversationID,
            content = optimisticContent,
            sendTime = sendTime,
            status = com.aim.core.model.MessageStatus.SENDING,
            error = "",
        )
        val job = scope.launch {
            mutex.withLock {
                runCatching { settings.upsertOutboxEntry(accountID, entry) }
                try {
                    val sent = withContext(Dispatchers.IO) {
                        executeSend(conversationID, localID, accountID, payload)
                    }
                    currentCoroutineContext().ensureActive()
                    runCatching { settings.removeOutboxEntry(accountID, conversationID, localID) }
                    _results.emit(OutboxResult.Success(accountID, conversationID, localID, sent))
                } catch (c: CancellationException) {
                    throw c
                } catch (t: Throwable) {
                    currentCoroutineContext().ensureActive()
                    val friendly = friendlySendFailureMessage(t)
                    runCatching {
                        settings.upsertOutboxEntry(accountID, entry.copy(status = com.aim.core.model.MessageStatus.FAILED, error = friendly))
                    }
                    _results.emit(OutboxResult.Failure(accountID, conversationID, localID, friendly))
                }
            }
        }
        val list = jobs.getOrPut(k) { CopyOnWriteArrayList() }
        list.add(job)
        job.invokeOnCompletion { list.remove(job) }
    }

    /** Removes queued payloads and cancels in-flight sends for one conversation (clear local history). */
    fun clear(accountID: String, conversationID: String) {
        scope.launch { clearAndAwait(accountID, conversationID) }
    }

    suspend fun clearAndAwait(accountID: String, conversationID: String) {
        if (accountID.isBlank() || conversationID.isBlank()) return
        val k = key(accountID, conversationID)
        jobs[k]?.forEach { it.cancel() }
        jobs.remove(k)
        runCatching { settings.clearOutbox(accountID, conversationID) }
    }

    private suspend fun executeSend(
        conversationID: String,
        localID: String,
        accountID: String,
        payload: OutgoingPayload,
    ): ChatMessage {
        val onProgress: (Int) -> Unit = { percent ->
            _progress.tryEmit(OutboxProgress(accountID, conversationID, localID, percent.coerceIn(0, 100)))
        }
        return when (payload) {
            is OutgoingPayload.Text -> messageRepo.sendText(conversationID, payload.text)
            is OutgoingPayload.Quote -> messageRepo.sendQuote(conversationID, payload.text, payload.quoted)
            is OutgoingPayload.Image -> messageRepo.sendImage(conversationID, payload.uri, payload.name, onProgress)
            is OutgoingPayload.Video -> messageRepo.sendVideo(conversationID, payload.uri, payload.name, onProgress)
            is OutgoingPayload.FileAttachment -> messageRepo.sendFile(conversationID, payload.uri, payload.name, onProgress)
            is OutgoingPayload.Location -> messageRepo.sendLocation(conversationID, payload.description, payload.longitude, payload.latitude)
            is OutgoingPayload.Card -> messageRepo.sendCard(conversationID, payload.userID, payload.nickname, payload.faceURL)
            is OutgoingPayload.Voice -> messageRepo.sendVoice(conversationID, payload.file, payload.duration, onProgress)
        }
    }

    /**
     * Keeps send failures readable inside a bubble: network/upload errors often carry full
     * presigned URLs and low-level dial messages that wrap badly and leak internal addresses.
     */
    fun friendlySendFailureMessage(t: Throwable): String {
        val mapped = sdk.mapError(t)
        val raw = mapped.message.orEmpty().trim()
        val lower = raw.lowercase()
        return when {
            mapped.code == 1604 -> "当前已有进行中的通话，请先结束原通话后再试"
            raw.contains("http://", ignoreCase = true) || raw.contains("https://", ignoreCase = true) ||
                raw.contains("put \"", ignoreCase = true) || lower.contains("presigned") ||
                lower.contains("connection refused") || lower.contains("connect:") ||
                lower.contains("eof") || lower.contains("timeout") || lower.contains("timed out") ||
                lower.contains("unreachable") || lower.contains("no route") ->
                "发送失败：无法连接服务，请检查网络或服务地址后重试"
            raw.isBlank() || raw.length > 80 -> "发送失败，请稍后重试"
            else -> raw
        }
    }

    private fun OutgoingPayload.toEntry(
        localID: String,
        conversationID: String,
        content: String,
        sendTime: Long,
        status: Int,
        error: String,
    ): OutboxEntry = OutboxEntry(
        localID = localID,
        conversationID = conversationID,
        kind = when (this) {
            is OutgoingPayload.Text -> "text"
            is OutgoingPayload.Quote -> "quote"
            is OutgoingPayload.Image -> "image"
            is OutgoingPayload.Video -> "video"
            is OutgoingPayload.FileAttachment -> "file"
            is OutgoingPayload.Location -> "location"
            is OutgoingPayload.Card -> "card"
            is OutgoingPayload.Voice -> "voice"
        },
        text = when (this) {
            is OutgoingPayload.Text -> text
            is OutgoingPayload.Quote -> text
            is OutgoingPayload.Location -> description
            is OutgoingPayload.Card -> nickname
            else -> ""
        },
        uri = when (this) {
            is OutgoingPayload.Image -> uri.toString()
            is OutgoingPayload.Video -> uri.toString()
            is OutgoingPayload.FileAttachment -> uri.toString()
            else -> ""
        },
        fileName = when (this) {
            is OutgoingPayload.Image -> name
            is OutgoingPayload.Video -> name
            is OutgoingPayload.FileAttachment -> name
            else -> ""
        },
        localPath = if (this is OutgoingPayload.Voice) file.absolutePath else "",
        duration = if (this is OutgoingPayload.Voice) duration else 0L,
        longitude = if (this is OutgoingPayload.Location) longitude else 0.0,
        latitude = if (this is OutgoingPayload.Location) latitude else 0.0,
        quoted = if (this is OutgoingPayload.Quote) quoted else null,
        content = content,
        sendTime = sendTime,
        status = status,
        error = error,
    )
}