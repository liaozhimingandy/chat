package com.aim.core.common

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Single global voice-message player. Only one voice plays at a time; incoming thumbnails and voice
 * bubbles observe [state]. Handles lazy download/cache, AudioFocus, earpiece routing when no headset
 * is connected, proximity screen-off, and safe resource cleanup.
 */
object AimVoicePlayer {
    data class State(
        val messageID: String = "",
        val preparing: Boolean = false,
        val playing: Boolean = false,
        val positionMs: Long = 0L,
        val durationMs: Long = 0L,
        val error: String? = null,
        val playedIDs: Set<String> = emptySet(),
        /** 全局语音倍速：1.0 / 1.5 / 2.0（微信式倍速播放，仅本机生效） */
        val speed: Float = 1f,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private val scope by lazy { CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate) }
    private val handler by lazy { Handler(Looper.getMainLooper()) }
    @Volatile private var appContext: Context? = null
    private var player: MediaPlayer? = null
    private var currentID: String = ""
    private var requestSeq: Long = 0L
    private var focusHeld: Boolean = false
    private var focusRequest: AudioFocusRequest? = null
    private var usingEarpiece: Boolean = false
    private var proximityWakeLock: PowerManager.WakeLock? = null
    /** 听筒模式（微信默认开）：关掉后语音走扬声器外放 */
    @Volatile private var earpieceMode: Boolean = true

    fun setEarpieceMode(enabled: Boolean) {
        earpieceMode = enabled
    }

    private val ticker = object : Runnable {
        override fun run() {
            val p = player ?: return
            val playing = runCatching { p.isPlaying }.getOrDefault(false)
            if (!playing) return
            val pos = runCatching { p.currentPosition.toLong() }.getOrDefault(0L).coerceAtLeast(0L)
            val dur = runCatching { p.duration.toLong() }.getOrDefault(0L).takeIf { it > 0L } ?: _state.value.durationMs
            _state.update { it.copy(positionMs = pos, durationMs = dur) }
            handler.postDelayed(this, 180L)
        }
    }

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    fun toggle(messageID: String, url: String, localPath: String = "") {
        if (messageID.isBlank()) return
        val ctx = appContext ?: return
        if (currentID == messageID) {
            val p = player
            if (p != null) {
                val st = _state.value
                if (st.preparing) return
                val nowPlaying = runCatching { p.isPlaying }.getOrDefault(false)
                if (nowPlaying) {
                    runCatching { p.pause() }
                    handler.removeCallbacks(ticker)
                    val pos = runCatching { p.currentPosition.toLong() }.getOrDefault(0L)
                    _state.update { it.copy(playing = false, positionMs = pos, error = null) }
                } else if (st.durationMs > 0L && st.positionMs >= st.durationMs) {
                    runCatching { p.seekTo(0) }
                    startPlayback(messageID)
                } else {
                    startPlayback(messageID)
                }
                return
            }
            if (_state.value.preparing) return
            startNew(ctx, messageID, url, localPath)
            return
        }
        startNew(ctx, messageID, url, localPath)
    }

    fun stop() {
        cancelCurrent(resetMessage = true)
    }

    /** 倍速循环切换：1.0 → 1.5 → 2.0 → 1.0，正在播放时立即生效。 */
    fun cycleSpeed(): Float {
        val current = _state.value.speed
        val next = when {
            current < 1.35f -> 1.5f
            current < 1.85f -> 2.0f
            else -> 1.0f
        }
        setSpeed(next)
        return next
    }

    fun setSpeed(speed: Float) {
        val target = speed.coerceIn(0.5f, 2f)
        _state.update { it.copy(speed = target) }
        player?.let { applySpeed(it, target) }
    }

    /** MediaPlayer 只允许在已开始播放后调整速率，失败时保持原速即可。 */
    private fun applySpeed(p: MediaPlayer, speed: Float) {
        if (speed == 1f) {
            runCatching { p.playbackParams = p.playbackParams.setSpeed(1f) }
            return
        }
        runCatching { p.playbackParams = p.playbackParams.setSpeed(speed) }
    }

    /** Full session reset on logout/account switch: stops playback and clears played state. */
    fun reset() {
        stop()
        _state.value = State()
    }

    fun release() {
        stop()
        appContext = null
    }

    private fun startNew(ctx: Context, messageID: String, url: String, localPath: String) {
        cancelCurrent(resetMessage = false)
        val seq = requestSeq
        currentID = messageID
        _state.update { it.copy(messageID = messageID, preparing = true, playing = false, positionMs = 0L, durationMs = 0L, error = null) }

        val local = localFile(localPath)
        if (local != null) {
            prepareSource(seq, messageID, Uri.fromFile(local))
            return
        }
        val raw = url.trim()
        if (raw.isBlank()) {
            fail(seq, "语音文件不可用，点击重试")
            return
        }
        val uri = Uri.parse(raw)
        if (uri.scheme == null || uri.scheme == "file" || uri.scheme == "content") {
            val file = if (uri.scheme == null) File(raw) else null
            if (file != null && file.exists() && file.length() > 0) prepareSource(seq, messageID, Uri.fromFile(file))
            else if (uri.scheme == "file" || uri.scheme == "content") prepareSource(seq, messageID, uri)
            else fail(seq, "语音文件不可用，点击重试")
            return
        }
        if (uri.scheme != "http" && uri.scheme != "https") {
            fail(seq, "不支持的语音地址")
            return
        }
        scope.launch {
            val downloaded = withContext(Dispatchers.IO) { runCatching { downloadToCache(ctx, raw) } }
            if (seq != requestSeq) return@launch
            downloaded.onSuccess { file ->
                prepareSource(seq, messageID, Uri.fromFile(file))
            }.onFailure {
                fail(seq, "语音加载失败，点击重试")
            }
        }
    }

    private fun localFile(path: String): File? {
        val p = path.trim()
        if (p.isBlank()) return null
        val f = if (p.startsWith("file://")) runCatching { File(Uri.parse(p).path ?: "") }.getOrNull() else File(p)
        return f?.takeIf { it.exists() && it.length() > 0L }
    }

    private fun prepareSource(seq: Long, messageID: String, uri: Uri) {
        val ctx = appContext ?: return
        val mp = MediaPlayer()
        player = mp
        runCatching {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            mp.setDataSource(ctx, uri)
            mp.setOnPreparedListener { p ->
                if (seq != requestSeq) return@setOnPreparedListener
                val dur = runCatching { p.duration.toLong() }.getOrDefault(0L).takeIf { it > 0L } ?: _state.value.durationMs
                requestFocus()
                configureRoute()
                _state.update {
                    it.copy(
                        messageID = messageID, preparing = false, durationMs = dur, positionMs = 0L, error = null,
                        playedIDs = it.playedIDs + messageID,
                    )
                }
                startPlayback(messageID)
            }
            mp.setOnCompletionListener {
                if (seq != requestSeq) return@setOnCompletionListener
                handler.removeCallbacks(ticker)
                runCatching { it.seekTo(0) }
                _state.update { it.copy(playing = false, preparing = false, positionMs = 0L) }
                restoreAudio()
            }
            mp.setOnErrorListener { _, _, _ ->
                if (seq == requestSeq) fail(seq, "语音播放失败，点击重试")
                true
            }
            mp.prepareAsync()
        }.onFailure {
            fail(seq, "语音播放失败，点击重试")
        }
    }

    private fun startPlayback(messageID: String) {
        val p = player ?: return
        if (!requestFocus()) {
            fail(requestSeq, "无法获取音频焦点，请稍后重试")
            return
        }
        configureRoute()
        val started = runCatching { p.start() }.isSuccess
        if (!started) {
            fail(requestSeq, "语音播放失败，点击重试")
            return
        }
        applySpeed(p, _state.value.speed)
        _state.update {
            it.copy(messageID = messageID, preparing = false, playing = true, error = null, playedIDs = it.playedIDs + messageID)
        }
        handler.removeCallbacks(ticker)
        handler.post(ticker)
    }

    private fun fail(seq: Long, message: String) {
        if (seq != requestSeq) return
        cancelCurrent(resetMessage = false)
        _state.update { it.copy(messageID = currentID, preparing = false, playing = false, error = message) }
    }

    private fun cancelCurrent(resetMessage: Boolean) {
        requestSeq++
        handler.removeCallbacks(ticker)
        val p = player
        player = null
        if (p != null) {
            runCatching { p.stop() }
            runCatching { p.reset() }
            runCatching { p.release() }
        }
        restoreAudio()
        if (resetMessage) {
            currentID = ""
            _state.update { it.copy(messageID = "", preparing = false, playing = false, positionMs = 0L, durationMs = 0L, error = null) }
        } else {
            _state.update { it.copy(preparing = false, playing = false, positionMs = 0L) }
        }
    }

    private fun requestFocus(): Boolean {
        val ctx = appContext ?: return false
        if (focusHeld) return true
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return true
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val granted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val listener = AudioManager.OnAudioFocusChangeListener { change ->
                handler.post {
                    if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) pauseForFocusLoss()
                }
            }
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(attrs)
                .setOnAudioFocusChangeListener(listener)
                .build()
            focusRequest = req
            runCatching { am.requestAudioFocus(req) }.getOrDefault(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        } else {
            @Suppress("DEPRECATION")
            runCatching { am.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT) }
                .getOrDefault(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        }
        focusHeld = granted == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        return focusHeld
    }

    private fun pauseForFocusLoss() {
        val p = player ?: return
        if (runCatching { p.isPlaying }.getOrDefault(false)) {
            runCatching { p.pause() }
            handler.removeCallbacks(ticker)
            val pos = runCatching { p.currentPosition.toLong() }.getOrDefault(0L)
            _state.update { it.copy(playing = false, positionMs = pos) }
        }
    }

    private fun abandonFocus() {
        if (!focusHeld) return
        val ctx = appContext ?: return
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { runCatching { am.abandonAudioFocusRequest(it) } }
        } else {
            @Suppress("DEPRECATION")
            runCatching { am.abandonAudioFocus(null) }
        }
        focusRequest = null
        focusHeld = false
    }

    private fun configureRoute() {
        if (usingEarpiece) return
        // 关闭听筒模式：不切通信音频路由，直接用媒体音量外放
        if (!earpieceMode) return
        val ctx = appContext ?: return
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        val outputs = runCatching {
            @Suppress("DEPRECATION")
            am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()
        }.getOrDefault(emptyList())
        val hasHeadset = outputs.any {
            it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
        }
        if (hasHeadset) return
        usingEarpiece = true
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                am.mode = AudioManager.MODE_IN_COMMUNICATION
                val earpiece = am.availableCommunicationDevices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE }
                if (earpiece != null) am.setCommunicationDevice(earpiece)
            } else {
                @Suppress("DEPRECATION")
                am.mode = AudioManager.MODE_IN_COMMUNICATION
                @Suppress("DEPRECATION")
                am.isSpeakerphoneOn = false
            }
        }
        runCatching {
            val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return@runCatching
            val wl = pm.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "Aim:VoicePlayback")
            wl.setReferenceCounted(false)
            wl.acquire(10 * 60 * 1000L)
            proximityWakeLock = wl
        }
    }

    private fun restoreAudio() {
        abandonFocus()
        if (usingEarpiece) {
            usingEarpiece = false
            val ctx = appContext
            if (ctx != null) {
                val am = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                if (am != null) {
                    runCatching {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            am.clearCommunicationDevice()
                        } else {
                            @Suppress("DEPRECATION")
                            am.isSpeakerphoneOn = false
                        }
                        am.mode = AudioManager.MODE_NORMAL
                    }
                }
            }
        }
        runCatching { proximityWakeLock?.release() }
        proximityWakeLock = null
    }

    private fun downloadToCache(ctx: Context, url: String): File {
        val dir = File(ctx.cacheDir, "aim_voice_cache").apply { mkdirs() }
        val ext = runCatching { Uri.parse(url).lastPathSegment?.substringAfterLast('.', "") }.getOrNull()
            ?.takeIf { it.length in 1..5 && it.all(Char::isLetterOrDigit) } ?: "m4a"
        val target = File(dir, "${sha1(url)}.$ext")
        if (target.exists() && target.length() > 0L) return target
        val tmp = File(dir, "${target.name}.tmp")
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 20_000
            instanceFollowRedirects = true
            requestMethod = "GET"
        }
        try {
            conn.connect()
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("HTTP $code")
            conn.inputStream.use { input -> tmp.outputStream().use { output -> input.copyTo(output) } }
        } finally {
            runCatching { conn.disconnect() }
        }
        if (!tmp.exists() || tmp.length() <= 0L) throw IOException("empty voice file")
        if (target.exists()) target.delete()
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
        return target
    }

    private fun sha1(value: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(value.toByteArray())
        return digest.joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
    }
}