package com.aim.core.sdk

import com.aim.core.common.NetworkStatus
import com.aim.core.sdk.event.AimSdkEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 群头像数据源：取群成员前 4 人（昵称 + 头像），供界面拼微信那种「九宫格」群头像。
 *
 * 只缓存运行时的展示数据，不落盘；成员变动事件会失效对应群，下次展示时重新拉。
 */
@Singleton
class GroupAvatarRepository @Inject constructor(
    private val sdk: AimSdkManager,
) {
    private val _avatars = MutableStateFlow<Map<String, List<Pair<String, String>>>>(emptyMap())

    /** groupID -> 前 4 个成员的 (昵称, 头像地址)，按群成员顺序。 */
    val avatars: StateFlow<Map<String, List<Pair<String, String>>>> = _avatars.asStateFlow()

    private val loadedAt = ConcurrentHashMap<String, Long>()
    private val inFlight = ConcurrentHashMap<String, Boolean>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val ttlMs = 3 * 60 * 1000L

    init {
        scope.launch {
            sdk.connectionState.collect { state ->
                if (state == SdkConnectionState.CLOSED || state == SdkConnectionState.LOGGED_OUT ||
                    state == SdkConnectionState.KICKED || state == SdkConnectionState.TOKEN_EXPIRED
                ) {
                    loadedAt.clear()
                    _avatars.value = emptyMap()
                }
            }
        }
        scope.launch {
            sdk.events.collect { event ->
                if (event is AimSdkEvent.Group && event.groupID.isNotBlank()) {
                    when (event.type) {
                        "im.group.member_added", "im.group.member_deleted", "im.group.member_info_changed",
                        "im.group.info_changed", "im.group.joined_added", "im.group.dismissed",
                        -> invalidate(event.groupID)
                    }
                }
            }
        }
    }

    /** 补齐缺失/过期的群头像；已缓存且未过期的群直接跳过。无网络时不请求群成员接口。 */
    suspend fun ensure(groupIDs: Collection<String>) {
        if (!NetworkStatus.online.value) return
        val now = System.currentTimeMillis()
        val ids = groupIDs.asSequence()
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .filter { id ->
                val at = loadedAt[id]
                at == null || now - at > ttlMs
            }
            .filter { id -> inFlight.putIfAbsent(id, true) == null }
            .toList()
        if (ids.isEmpty()) return
        try {
            // 并发度控制在 4，避免会话多时一次性打满 RPC
            ids.chunked(4).forEach { chunk ->
                coroutineScope { chunk.map { id -> async { loadOne(id) } }.awaitAll() }
            }
        } finally {
            ids.forEach { inFlight.remove(it) }
        }
    }

    fun invalidate(groupID: String) {
        loadedAt.remove(groupID)
        val current = _avatars.value
        if (current.containsKey(groupID)) _avatars.value = current - groupID
    }

    private suspend fun loadOne(groupID: String) {
        if (!NetworkStatus.online.value) return
        val members = try {
            sdk.ensureClient().im.groupMembers(groupID, count = 4)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            return
        }
        val list = members.take(4).map { it.nickname.trim() to it.faceURL.trim() }
        loadedAt[groupID] = System.currentTimeMillis()
        _avatars.value = _avatars.value + (groupID to list)
    }
}
