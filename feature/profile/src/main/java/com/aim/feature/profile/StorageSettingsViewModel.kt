package com.aim.feature.profile

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

data class StorageUiState(
    val totalBytes: Long = 0L,
    val voiceBytes: Long = 0L,
    val otherBytes: Long = 0L,
    val busy: Boolean = false,
    val notice: String? = null,
    val error: String? = null,
)

@HiltViewModel
class StorageSettingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
) : ViewModel() {
    private val _state = MutableStateFlow(StorageUiState())
    val state: StateFlow<StorageUiState> = _state.asStateFlow()

    init { refresh() }

    fun refresh() {
        viewModelScope.launch {
            _state.value = _state.value.copy(busy = true, notice = null, error = null)
            val snap = withContext(Dispatchers.IO) { snapshot() }
            _state.value = _state.value.copy(totalBytes = snap.total, voiceBytes = snap.voice, otherBytes = snap.other, busy = false)
        }
    }

    fun clearCache() {
        viewModelScope.launch {
            _state.value = _state.value.copy(busy = true, notice = null, error = null)
            runCatching {
                withContext(Dispatchers.IO) {
                    val before = snapshot().total
                    safeChildren().forEach { runCatching { it.deleteRecursively() } }
                    val after = snapshot()
                    Triple(before, after, before - after.total)
                }
            }.onSuccess { (_, after, freed) ->
                _state.value = _state.value.copy(
                    totalBytes = after.total, voiceBytes = after.voice, otherBytes = after.other, busy = false,
                    notice = if (freed > 0) "已清理 ${formatBytes(freed)} 本机缓存" else "暂无可清理的缓存",
                )
            }.onFailure {
                _state.value = _state.value.copy(busy = false, error = "清理缓存失败：${it.message ?: "请稍后重试"}")
            }
        }
    }

    fun clearMessage() { _state.value = _state.value.copy(notice = null, error = null) }

    private fun cacheDir(): File = context.cacheDir

    private fun safeChildren(): List<File> =
        cacheDir().listFiles()?.filter { it.name !in PROTECTED_DIRS }.orEmpty()

    private fun snapshot(): CacheSnapshot {
        val voiceDir = File(cacheDir(), VOICE_CACHE_DIR)
        val voice = dirSize(voiceDir)
        val other = safeChildren().filter { it.name != VOICE_CACHE_DIR }.sumOf { dirSize(it) }
        return CacheSnapshot(total = voice + other, voice = voice, other = other)
    }

    private fun dirSize(file: File): Long {
        if (!file.exists()) return 0L
        if (file.isFile) return file.length()
        return file.listFiles()?.sumOf { dirSize(it) } ?: 0L
    }

    private data class CacheSnapshot(val total: Long, val voice: Long, val other: Long)

    companion object {
        private const val VOICE_CACHE_DIR = "aim_voice_cache"
        // Pending uploads/retries and active uploads must never be deleted by cache cleanup.
        private val PROTECTED_DIRS = setOf("aim_outbox", "aim_upload")

        fun formatBytes(bytes: Long): String = when {
            bytes >= 1024L * 1024L * 1024L -> "%.2f GB".format(bytes / (1024.0 * 1024.0 * 1024.0))
            bytes >= 1024L * 1024L -> "%.2f MB".format(bytes / (1024.0 * 1024.0))
            bytes >= 1024L -> "%.1f KB".format(bytes / 1024.0)
            else -> "$bytes B"
        }
    }
}