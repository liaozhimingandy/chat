package com.aim.core.sdk

import com.aim.core.model.RetainedGroup
import com.aim.core.storage.SettingsStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 「已经不属于我、但会话要不要留」的本地记忆，对齐微信：
 * - 群被解散：会话保留，只能查看/搜索历史消息；
 * - 被管理员移出群：同解散，会话保留只读；
 * - 自己主动退群：删除会话与聊天记录，不留入口。
 *
 * SDK 在这些事件后通常会把会话一起删掉，因此客户端自己记住状态，会话列表据此合成只读会话。
 */
@Singleton
class GroupDissolvedRegistry @Inject constructor(
    private val settings: SettingsStore,
) {
    private val _retained = MutableStateFlow<Map<String, RetainedGroup>>(emptyMap())
    val retained: StateFlow<Map<String, RetainedGroup>> = _retained.asStateFlow()

    /** 活跃会话里见过的群名，解散/被移出瞬间用来兜底标题（不进磁盘，避免与群资料双写） */
    private val knownNames = ConcurrentHashMap<String, String>()

    /** 本次登录里我自己退掉的群：不保留会话，也用来忽略随后的 joined_deleted 事件 */
    private val selfQuit = ConcurrentHashMap.newKeySet<String>()

    private val mutex = Mutex()
    private var loadedFor: String? = null

    fun isRetired(groupID: String): Boolean =
        groupID.isNotBlank() && _retained.value.containsKey(groupID)

    fun isKicked(groupID: String): Boolean = _retained.value[groupID]?.kicked == true

    /** 本次登录里自己退掉的群：会话与记录都要删掉 */
    fun isSelfQuit(groupID: String): Boolean = groupID.isNotBlank() && selfQuit.contains(groupID)

    fun nameOf(groupID: String): String =
        _retained.value[groupID]?.name?.takeIf { it.isNotBlank() }
            ?: knownNames[groupID].orEmpty()

    fun rememberGroup(groupID: String, groupName: String) {
        if (groupID.isBlank() || groupName.isBlank()) return
        knownNames[groupID] = groupName
    }

    fun markSelfQuit(groupID: String) {
        if (groupID.isBlank()) return
        selfQuit.add(groupID)
        knownNames.remove(groupID)
        // 退群要删除会话与记录：先摘掉本地只读记忆，避免刷新时被重新合成（持久层由 forget() 清理）
        _retained.value = _retained.value - groupID
    }

    suspend fun forget(userID: String, groupID: String) {
        if (userID.isBlank() || groupID.isBlank()) return
        mutex.withLock {
            if (!_retained.value.containsKey(groupID)) {
                val saved = runCatching { settings.retainedGroups(userID) }.getOrDefault(emptyMap())
                if (!saved.containsKey(groupID)) return
                val next = saved - groupID
                runCatching { settings.setRetainedGroups(userID, next) }
                return
            }
            val next = _retained.value - groupID
            _retained.value = next
            runCatching { settings.setRetainedGroups(userID, next) }
        }
    }

    suspend fun ensureLoaded(userID: String) {
        if (userID.isBlank()) return
        mutex.withLock {
            if (loadedFor == userID) return
            loadedFor = userID
            _retained.value = runCatching { settings.retainedGroups(userID) }.getOrDefault(emptyMap())
        }
    }

    suspend fun markDissolved(userID: String, groupID: String, groupName: String? = null) =
        markRetained(userID, groupID, groupName, kicked = false)

    suspend fun markKicked(userID: String, groupID: String, groupName: String? = null) =
        markRetained(userID, groupID, groupName, kicked = true)

    private suspend fun markRetained(userID: String, groupID: String, groupName: String?, kicked: Boolean) {
        if (userID.isBlank() || groupID.isBlank()) return
        // 自己刚退的群，随后收到的 joined_deleted 不能当成「被移出」把会话加回来
        if (selfQuit.contains(groupID)) return
        val name = (groupName ?: "").ifBlank { nameOf(groupID) }
        mutex.withLock {
            if (loadedFor != userID) {
                loadedFor = userID
                _retained.value = runCatching { settings.retainedGroups(userID) }.getOrDefault(emptyMap())
            }
            if (selfQuit.contains(groupID)) return
            val current = _retained.value[groupID]
            // 已按「群解散」记录过就保持解散语义，不因为随后的 joined_deleted 改成「被移出」
            if (current != null && !current.kicked && kicked) return
            val next = _retained.value + (groupID to RetainedGroup(name, kicked))
            _retained.value = next
            if (current == null || current.name != name || current.kicked != kicked) {
                runCatching { settings.setRetainedGroups(userID, next) }
            }
        }
    }

    fun reset() {
        loadedFor = null
        knownNames.clear()
        selfQuit.clear()
        _retained.value = emptyMap()
    }
}
