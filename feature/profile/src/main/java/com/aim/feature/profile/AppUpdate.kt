package com.aim.feature.profile

import com.aim.core.common.NetworkStatus
import com.aim.core.storage.SettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.inject.Inject
import javax.inject.Singleton

/** `/static/im/update.json` 中 `platforms.android` 的版本信息。 */
data class AndroidUpdateInfo(
    val version: String,
    val build: Long,
    val minBuild: Long,
    val forceUpdate: Boolean,
    val publishedAt: String?,
    val url: String,
    val size: Long,
    val sha256: String,
    val releaseNotes: String,
)

/** 版本检测结果：是否强制更新、是否属于用户已跳过的构建号。 */
data class UpdateEvaluation(
    val available: Boolean,
    val mandatory: Boolean = false,
    val skipped: Boolean = false,
)

data class AppUpdateState(
    val checking: Boolean = false,
    val dialogVisible: Boolean = false,
    val info: AndroidUpdateInfo? = null,
    val mandatory: Boolean = false,
    val skipped: Boolean = false,
    val message: String? = null,
    val messageIsError: Boolean = false,
)

/** 解析更新清单里的 Android 平台配置；平台未启用或字段不完整时返回 null。 */
fun parseAndroidUpdateInfo(json: String): AndroidUpdateInfo? {
    val root = runCatching { JSONObject(json) }.getOrNull() ?: return null
    val platform = root.optJSONObject("platforms")?.optJSONObject("android") ?: return null
    if (!platform.optBoolean("enabled", false)) return null
    val build = platform.optLong("build", 0L)
    val url = platform.optString("url", "").trim()
    if (build <= 0L || !(url.startsWith("https://") || url.startsWith("http://"))) return null
    return AndroidUpdateInfo(
        version = platform.optString("version", "").trim().ifBlank { "新版本" },
        build = build,
        minBuild = platform.optLong("min_build", 0L).coerceAtLeast(0L),
        forceUpdate = platform.optBoolean("force_update", false),
        publishedAt = platform.optString("published_at", "")
            .trim()
            .takeIf { it.isNotEmpty() && it != "null" },
        url = url,
        size = platform.optLong("size", 0L).coerceAtLeast(0L),
        sha256 = platform.optString("sha256", "").trim().takeIf { it != "null" }.orEmpty(),
        releaseNotes = platform.optString("release_notes", "").trim().takeIf { it != "null" }.orEmpty(),
    )
}

/**
 * 版本比较规则：
 * - 远端 build 大于当前 build 才算有更新；
 * - `force_update=true`，或当前 build 低于 `min_build`，必须强制更新（不允许跳过/稍后）；
 * - 其余情况属于可选更新，允许用户跳过当前远端 build。
 */
fun evaluateUpdate(currentBuild: Long, info: AndroidUpdateInfo?, skippedBuild: Long = 0L): UpdateEvaluation {
    if (info == null || info.build <= currentBuild) return UpdateEvaluation(available = false)
    val mandatory = info.forceUpdate || (info.minBuild > 0L && currentBuild < info.minBuild)
    return UpdateEvaluation(
        available = true,
        mandatory = mandatory,
        skipped = !mandatory && skippedBuild == info.build,
    )
}

fun formatUpdateSize(bytes: Long): String {
    if (bytes <= 0L) return ""
    val kb = 1024.0
    val mb = kb * 1024.0
    return when {
        bytes >= mb -> String.format(Locale.US, "%.1f MB", bytes / mb)
        bytes >= kb -> String.format(Locale.US, "%.1f KB", bytes / kb)
        else -> "$bytes B"
    }
}

/** 把 `published_at`（UTC ISO-8601）转成本地可读时间；格式不识别时原样返回。 */
fun formatPublishedAt(raw: String?): String {
    val text = raw?.trim().orEmpty()
    if (text.isEmpty()) return ""
    return runCatching {
        val parser = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val date: Date = parser.parse(text) ?: return text
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(date)
    }.getOrDefault(text)
}

@Singleton
class UpdateRepository @Inject constructor(
    private val settings: SettingsStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(AppUpdateState())
    val state: StateFlow<AppUpdateState> = _state.asStateFlow()

    fun check(currentBuild: Long, manifestUrl: String) {
        if (_state.value.checking) return
        _state.update {
            it.copy(checking = true, message = null, messageIsError = false)
        }
        scope.launch {
            try {
                if (!NetworkStatus.online.value) {
                    finishError("当前网络不可用，请检查网络后重试")
                    return@launch
                }
                val body = fetchManifest(manifestUrl)
                val remote = parseAndroidUpdateInfo(body)
                val skippedBuild = runCatching { settings.skippedUpdateBuild.first() }.getOrDefault(0L)
                val evaluation = evaluateUpdate(currentBuild, remote, skippedBuild)
                if (remote == null || !evaluation.available) {
                    _state.value = AppUpdateState(
                        checking = false,
                        message = "当前已是最新版本（构建号 $currentBuild）",
                    )
                    return@launch
                }
                val skipped = evaluation.skipped
                _state.value = AppUpdateState(
                    checking = false,
                    dialogVisible = !skipped,
                    info = remote,
                    mandatory = evaluation.mandatory,
                    skipped = skipped,
                    message = if (skipped) {
                        "已跳过版本 ${remote.version}（构建号 ${remote.build}）"
                    } else {
                        null
                    },
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                finishError("检查更新失败：${e.message ?: "请稍后重试"}")
            }
        }
    }

    /** 用户选择跳过当前远端版本：持久化构建号，后续检测不再自动弹出。 */
    fun skipCurrentVersion() {
        val state = _state.value
        val info = state.info ?: return
        if (state.mandatory) return
        scope.launch {
            runCatching { settings.setSkippedUpdateBuild(info.build) }
            _state.update {
                it.copy(
                    dialogVisible = false,
                    skipped = true,
                    message = "已跳过版本 ${info.version}（构建号 ${info.build}），后续不再提示",
                    messageIsError = false,
                )
            }
        }
    }

    /** 非强制更新选择「稍后」：本次关闭弹窗，不写入跳过记录。 */
    fun dismissDialog() {
        if (_state.value.mandatory) return
        _state.update {
            it.copy(dialogVisible = false, info = null, mandatory = false, skipped = false)
        }
    }

    /** 已跳过的版本在关于页横幅点「查看更新」时重新打开弹窗。 */
    fun reopenUpdate() {
        _state.update {
            if (it.info == null) it
            else it.copy(dialogVisible = true, skipped = false, message = null)
        }
    }

    fun clearMessage() {
        _state.update { it.copy(message = null, messageIsError = false) }
    }

    private fun finishError(message: String) {
        _state.update {
            it.copy(
                checking = false,
                dialogVisible = false,
                message = message,
                messageIsError = true,
            )
        }
    }

    private fun fetchManifest(url: String): String {
        if (!(url.startsWith("https://") || url.startsWith("http://"))) {
            throw IOException("更新地址配置无效")
        }
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 10_000
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "AIM-Android")
        }
        return try {
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("HTTP $code")
            val stream = conn.inputStream
            val text = stream.bufferedReader(Charsets.UTF_8).use { reader ->
                val buf = StringBuilder()
                val chunk = CharArray(4096)
                while (true) {
                    val n = reader.read(chunk)
                    if (n < 0) break
                    buf.append(chunk, 0, n)
                    if (buf.length > MAX_MANIFEST_CHARS) throw IOException("更新配置过大")
                }
                buf.toString()
            }
            text
        } finally {
            conn.disconnect()
        }
    }

    private companion object {
        const val MAX_MANIFEST_CHARS = 256 * 1024
    }
}