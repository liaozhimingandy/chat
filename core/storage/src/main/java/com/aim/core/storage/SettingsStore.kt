package com.aim.core.storage

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.aim.core.model.CallHistoryEntry
import com.aim.core.model.OutboxCodec
import com.aim.core.model.OutboxEntry
import com.aim.core.model.ServerConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

private val Context.aimDataStore: DataStore<Preferences> by preferencesDataStore(name = "aim_settings")

data class CardPrefs(val isPinned: Boolean = false)

@Singleton
class SettingsStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val store get() = context.aimDataStore

    val serverConfig: Flow<ServerConfig> = store.data.map { p ->
        ServerConfig(
            apiUrl = p[KEY_API] ?: DEFAULT_API,
            wsUrl = p[KEY_WS] ?: DEFAULT_WS,
            brokerUrl = p[KEY_BROKER] ?: DEFAULT_BROKER,
        )
    }
    val themeMode: Flow<String> = store.data.map { it[KEY_THEME] ?: "system" }
    val notificationsEnabled: Flow<Boolean> = store.data.map { it[KEY_NOTIFY] ?: true }
    val dndEnabled: Flow<Boolean> = store.data.map { it[KEY_DND] ?: false }
    val messageSoundEnabled: Flow<Boolean> = store.data.map { it[KEY_MESSAGE_SOUND] ?: true }
    val notificationPreviewEnabled: Flow<Boolean> = store.data.map { it[KEY_NOTIFY_PREVIEW] ?: true }
    /** 新消息通知是否振动（微信「设置 → 消息通知 → 振动」） */
    val vibrationEnabled: Flow<Boolean> = store.data.map { it[KEY_VIBRATION] ?: true }
    /** 用户选择「跳过此版本」的远端构建号；相同 build 不再自动打扰，手动检测时可重新查看 */
    val skippedUpdateBuild: Flow<Long> = store.data.map { p -> p[KEY_SKIPPED_UPDATE_BUILD]?.toLongOrNull() ?: 0L }
    /** 关怀模式：字重与字号整体放大，便于长辈阅读 */
    val careMode: Flow<Boolean> = store.data.map { it[KEY_CARE_MODE] ?: false }
    /** 听筒模式：语音消息默认贴耳播放（关闭后走扬声器） */
    val earpieceMode: Flow<Boolean> = store.data.map { it[KEY_EARPIECE] ?: true }
    /** 全局默认聊天背景：0 = 跟随主题，其余为预设索引（单会话设置优先） */
    val defaultChatBackground: Flow<Int> = store.data.map { p ->
        (p[KEY_DEFAULT_CHAT_BG]?.toIntOrNull() ?: 0).coerceIn(0, 5)
    }
    /**
     * 是否允许内置浏览器打开明文 HTTP 网站。
     *
     * 默认关闭（和过去「全局禁明文」一致）；开启后每一次打开 http 页面仍会先弹风险提示，
     * 由用户自己决定是否继续，见 `BrowserActivity` 的明文闸门。
     */
    val allowCleartextHttp: Flow<Boolean> = store.data.map { it[KEY_ALLOW_CLEARTEXT_HTTP] ?: false }

    /** 用户主动修改了需要跨端同步的配置；时间戳用于登录时与云端比较新旧。 */
    private fun MutablePreferences.touchSyncUpdatedAt(now: Long = System.currentTimeMillis()) {
        this[KEY_SYNC_UPDATED_AT] = now.toString()
    }

    /** 本机设置最近一次修改时间（毫秒）；0 表示还没改过。 */
    val syncUpdatedAt: Flow<Long> = store.data.map { it[KEY_SYNC_UPDATED_AT]?.toLongOrNull() ?: 0L }
    suspend fun syncUpdatedAtOnce(): Long = syncUpdatedAt.first()
    /** 与服务端 updated_at 对齐，不改变设置内容。 */
    suspend fun markSyncUpdatedAt(value: Long) {
        store.edit { it[KEY_SYNC_UPDATED_AT] = value.coerceAtLeast(0L).toString() }
    }
    /** 本机设置时间戳归属的账号；换账号登录时不能拿上个账号的时间戳覆盖新账号云端配置。 */
    suspend fun syncOwnerOnce(): String = store.data.first()[KEY_SYNC_OWNER].orEmpty()
    suspend fun markSyncOwner(userID: String) {
        store.edit { it[KEY_SYNC_OWNER] = userID }
    }

    /** 导出可跨端同步的本机设置（写入服务端 im_user.ex.settings）。 */
    suspend fun syncSnapshot(): JSONObject {
        val p = store.data.first()
        return JSONObject()
            .put("theme_mode", p[KEY_THEME] ?: "system")
            .put("notifications_enabled", p[KEY_NOTIFY] ?: true)
            .put("dnd_enabled", p[KEY_DND] ?: false)
            .put("message_sound_enabled", p[KEY_MESSAGE_SOUND] ?: true)
            .put("notification_preview_enabled", p[KEY_NOTIFY_PREVIEW] ?: true)
            .put("vibration_enabled", p[KEY_VIBRATION] ?: true)
            .put("care_mode", p[KEY_CARE_MODE] ?: false)
            .put("earpiece_mode", p[KEY_EARPIECE] ?: true)
            .put("default_chat_background", (p[KEY_DEFAULT_CHAT_BG]?.toIntOrNull() ?: 0).coerceIn(0, 5))
            .put("allow_cleartext_http", p[KEY_ALLOW_CLEARTEXT_HTTP] ?: false)
            .put("discovery_order", p[KEY_DISCOVERY_ORDER] ?: DEFAULT_DISCOVERY_ORDER.joinToString(","))
            .put("discovery_hidden", p[KEY_DISCOVERY_HIDDEN] ?: "")
            .put("font_scale", (p[KEY_FONT_SCALE]?.toFloatOrNull() ?: 1f).coerceIn(0.85f, 1.3f))
    }

    /** 应用云端设置到本机；不触发 touch，避免登录拉取又被当成新的本机修改再次上传。 */
    suspend fun applyRemoteSync(values: JSONObject, remoteUpdatedAt: Long) {
        store.edit { p ->
            if (values.has("theme_mode")) {
                values.optString("theme_mode").takeIf { it.isNotBlank() }?.let { p[KEY_THEME] = it }
            }
            if (values.has("notifications_enabled")) p[KEY_NOTIFY] = values.optBoolean("notifications_enabled", true)
            if (values.has("dnd_enabled")) p[KEY_DND] = values.optBoolean("dnd_enabled", false)
            if (values.has("message_sound_enabled")) p[KEY_MESSAGE_SOUND] = values.optBoolean("message_sound_enabled", true)
            if (values.has("notification_preview_enabled")) {
                p[KEY_NOTIFY_PREVIEW] = values.optBoolean("notification_preview_enabled", true)
            }
            if (values.has("vibration_enabled")) p[KEY_VIBRATION] = values.optBoolean("vibration_enabled", true)
            if (values.has("care_mode")) p[KEY_CARE_MODE] = values.optBoolean("care_mode", false)
            if (values.has("earpiece_mode")) p[KEY_EARPIECE] = values.optBoolean("earpiece_mode", true)
            if (values.has("default_chat_background")) {
                p[KEY_DEFAULT_CHAT_BG] = values.optInt("default_chat_background", 0).coerceIn(0, 5).toString()
            }
            if (values.has("allow_cleartext_http")) {
                p[KEY_ALLOW_CLEARTEXT_HTTP] = values.optBoolean("allow_cleartext_http", false)
            }
            if (values.has("discovery_order")) p[KEY_DISCOVERY_ORDER] = values.optString("discovery_order")
            if (values.has("discovery_hidden")) p[KEY_DISCOVERY_HIDDEN] = values.optString("discovery_hidden")
            if (values.has("font_scale")) {
                p[KEY_FONT_SCALE] = values.optDouble("font_scale", 1.0).toFloat().coerceIn(0.85f, 1.3f).toString()
            }
            p[KEY_SYNC_UPDATED_AT] = remoteUpdatedAt.coerceAtLeast(0L).toString()
        }
    }

    suspend fun setAllowCleartextHttp(enabled: Boolean) {
        store.edit { it[KEY_ALLOW_CLEARTEXT_HTTP] = enabled; it.touchSyncUpdatedAt() }
    }
    suspend fun setVibrationEnabled(enabled: Boolean) {
        store.edit { it[KEY_VIBRATION] = enabled; it.touchSyncUpdatedAt() }
    }
    suspend fun setSkippedUpdateBuild(build: Long) {
        store.edit { it[KEY_SKIPPED_UPDATE_BUILD] = build.coerceAtLeast(0L).toString() }
    }
    suspend fun setCareMode(enabled: Boolean) {
        store.edit { it[KEY_CARE_MODE] = enabled; it.touchSyncUpdatedAt() }
    }
    suspend fun setEarpieceMode(enabled: Boolean) {
        store.edit { it[KEY_EARPIECE] = enabled; it.touchSyncUpdatedAt() }
    }
    suspend fun setDefaultChatBackground(index: Int) {
        store.edit { it[KEY_DEFAULT_CHAT_BG] = index.coerceIn(0, 5).toString(); it.touchSyncUpdatedAt() }
    }

    val discoveryOrder: Flow<List<String>> = store.data.map { p ->
        val saved = p[KEY_DISCOVERY_ORDER]?.split(",")?.filter { it.isNotBlank() }.orEmpty()
        val merged = saved.filter { it in DEFAULT_DISCOVERY_ORDER }.toMutableList()
        DEFAULT_DISCOVERY_ORDER.filterNot { it in merged }.forEach { merged += it }
        merged
    }
    val discoveryHidden: Flow<Set<String>> = store.data.map { p ->
        p[KEY_DISCOVERY_HIDDEN]?.split(",")?.filter { it.isNotBlank() }?.toSet().orEmpty()
    }
    suspend fun setDiscoveryOrder(order: List<String>) {
        store.edit { it[KEY_DISCOVERY_ORDER] = order.joinToString(","); it.touchSyncUpdatedAt() }
    }
    suspend fun setDiscoveryHidden(hidden: Set<String>) {
        store.edit { it[KEY_DISCOVERY_HIDDEN] = hidden.joinToString(","); it.touchSyncUpdatedAt() }
    }

    suspend fun serverConfigOnce(): ServerConfig = serverConfig.first()

    /** 全局字号缩放（微信「通用 → 字体大小」），1.0 = 标准 */
    val fontScale: Flow<Float> = store.data.map { p ->
        (p[KEY_FONT_SCALE]?.toFloatOrNull() ?: 1f).coerceIn(0.85f, 1.3f)
    }

    suspend fun setFontScale(value: Float) {
        store.edit { it[KEY_FONT_SCALE] = value.coerceIn(0.85f, 1.3f).toString(); it.touchSyncUpdatedAt() }
    }

    /** 本机已删除的会话（微信「删除该聊天」：列表里不再出现，新消息进来才回来） */
    suspend fun hiddenConversations(userID: String): Set<String> =
        (store.data.map { it[hiddenKey(userID)].orEmpty() }.first())
            .split(",").filter { it.isNotBlank() }.toSet()

    suspend fun setHiddenConversations(userID: String, ids: Set<String>) {
        store.edit { it[hiddenKey(userID)] = ids.joinToString(",") }
    }

    /** 手动「标为未读」的会话，保持红点直到打开会话 */
    suspend fun manualUnreadConversations(userID: String): Set<String> =
        (store.data.map { it[unreadKey(userID)].orEmpty() }.first())
            .split(",").filter { it.isNotBlank() }.toSet()

    suspend fun setManualUnreadConversations(userID: String, ids: Set<String>) {
        store.edit { it[unreadKey(userID)] = ids.joinToString(",") }
    }

    /**
     * 定时免打扰：conversationID -> 到期时间戳（毫秒）。
     * 0 表示「永久免打扰」，不需要本机计时；到期的会话在刷新会话列表时自动恢复通知。
     */
    suspend fun mutedUntil(userID: String): Map<String, Long> {
        val raw = store.data.map { it[muteKey(userID)].orEmpty() }.first()
        if (raw.isBlank()) return emptyMap()
        return runCatching {
            raw.split(",").mapNotNull { entry ->
                val parts = entry.split(":")
                val id = parts.getOrNull(0).orEmpty().trim()
                val until = parts.getOrNull(1)?.trim()?.toLongOrNull() ?: 0L
                if (id.isBlank()) null else id to until
            }.toMap()
        }.getOrDefault(emptyMap())
    }

    suspend fun setMutedUntil(userID: String, mapping: Map<String, Long>) {
        val raw = mapping.entries.joinToString(",") { "${it.key}:${it.value}" }
        store.edit { it[muteKey(userID)] = raw }
    }

    /** 聊天背景预设索引（0 = 跟随主题），按会话记忆 */
    fun chatBackground(userID: String, conversationID: String): Flow<Int> = store.data.map { p ->
        p[chatBackgroundKey(userID, conversationID)]?.toIntOrNull() ?: 0
    }

    suspend fun setChatBackground(userID: String, conversationID: String, index: Int) {
        if (userID.isBlank() || conversationID.isBlank()) return
        store.edit { it[chatBackgroundKey(userID, conversationID)] = index.toString() }
    }

    /**
     * 已解散 / 被移出但仍需保留会话入口的群：groupID -> 最后已知群名 + 原因。
     * 自己主动退群不走这里（退群会删除会话与历史）。
     */
    suspend fun retainedGroups(userID: String): Map<String, com.aim.core.model.RetainedGroup> {
        val raw = store.data.map { it[retainedKey(userID)].orEmpty() }.first()
        if (raw.isBlank()) return emptyMap()
        return runCatching {
            val arr = JSONArray(raw)
            buildMap {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id").trim()
                    if (id.isNotBlank()) {
                        put(id, com.aim.core.model.RetainedGroup(o.optString("name"), o.optBoolean("kicked", false)))
                    }
                }
            }
        }.getOrDefault(emptyMap())
    }

    suspend fun setRetainedGroups(userID: String, groups: Map<String, com.aim.core.model.RetainedGroup>) {
        val arr = JSONArray()
        groups.forEach { (id, group) ->
            arr.put(JSONObject().put("id", id).put("name", group.name).put("kicked", group.kicked))
        }
        store.edit { it[retainedKey(userID)] = arr.toString() }
    }

    suspend fun updateServerConfig(config: ServerConfig) {
        store.edit {
            it[KEY_API] = config.apiUrl.trim().trimEnd('/')
            it[KEY_WS] = config.wsUrl.trim().trimEnd('/')
            it[KEY_BROKER] = config.brokerUrl.trim().trimEnd('/')
        }
    }

    suspend fun setThemeMode(mode: String) {
        store.edit { it[KEY_THEME] = mode; it.touchSyncUpdatedAt() }
    }
    suspend fun setNotificationsEnabled(enabled: Boolean) {
        store.edit { it[KEY_NOTIFY] = enabled; it.touchSyncUpdatedAt() }
    }
    suspend fun setDndEnabled(enabled: Boolean) {
        store.edit { it[KEY_DND] = enabled; it.touchSyncUpdatedAt() }
    }
    suspend fun setMessageSoundEnabled(enabled: Boolean) {
        store.edit { it[KEY_MESSAGE_SOUND] = enabled; it.touchSyncUpdatedAt() }
    }
    suspend fun setNotificationPreviewEnabled(enabled: Boolean) {
        store.edit { it[KEY_NOTIFY_PREVIEW] = enabled; it.touchSyncUpdatedAt() }
    }

    fun cardPrefs(userID: String): Flow<CardPrefs> = store.data.map { p ->
        runCatching { JSONObject(p[cardKey(userID)] ?: "{}") }.getOrDefault(JSONObject()).let {
            CardPrefs(it.optBoolean("isPinned", false))
        }
    }

    suspend fun setCardPinned(userID: String, pinned: Boolean) {
        store.edit { it[cardKey(userID)] = JSONObject().put("isPinned", pinned).toString() }
    }

    fun callHistory(userID: String): Flow<List<CallHistoryEntry>> = store.data.map { p ->
        val raw = p[callKey(userID)] ?: "[]"
        runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                CallHistoryEntry(
                    callID = o.optString("callID"),
                    peerID = o.optString("peerID"),
                    peerName = o.optString("peerName"),
                    groupID = o.optString("groupID"),
                    groupName = o.optString("groupName"),
                    video = o.optBoolean("video"),
                    outgoing = o.optBoolean("outgoing", true),
                    groupCall = o.optBoolean("groupCall"),
                    status = o.optString("status", "ended"),
                    startedAt = o.optLong("startedAt"),
                    endedAt = o.optLong("endedAt"),
                    durationSeconds = o.optLong("durationSeconds"),
                    endReason = o.optString("endReason"),
                )
            }
        }.getOrDefault(emptyList()).sortedByDescending { it.startedAt }
    }

    suspend fun saveCallHistoryEntry(userID: String, entry: CallHistoryEntry) {
        store.edit { p ->
            val key = callKey(userID)
            val list = runCatching { JSONArray(p[key] ?: "[]") }.getOrElse { JSONArray() }
            val next = JSONArray()
            next.put(entryToJson(entry))
            for (i in 0 until list.length()) {
                val o = list.optJSONObject(i) ?: continue
                if (o.optString("callID") != entry.callID) next.put(o)
            }
            val capped = JSONArray()
            for (i in 0 until minOf(next.length(), 100)) capped.put(next.get(i))
            p[key] = capped.toString()
        }
    }

    suspend fun removeCallHistoryEntry(userID: String, callID: String) {
        store.edit { p ->
            val key = callKey(userID)
            val list = runCatching { JSONArray(p[key] ?: "[]") }.getOrElse { JSONArray() }
            val next = JSONArray()
            for (i in 0 until list.length()) {
                val o = list.optJSONObject(i) ?: continue
                if (o.optString("callID") != callID) next.put(o)
            }
            p[key] = next.toString()
        }
    }

    suspend fun clearCallHistory(userID: String) {
        store.edit { p -> p.remove(callKey(userID)) }
    }

    /** Locally queued outgoing messages for one account + conversation. */
    fun outbox(userID: String, conversationID: String): Flow<List<OutboxEntry>> = store.data.map { p ->
        OutboxCodec.decode(p[outboxKey(userID, conversationID)] ?: "[]")
    }

    suspend fun outboxOnce(userID: String, conversationID: String): List<OutboxEntry> {
        val key = outboxKey(userID, conversationID)
        return OutboxCodec.decode(store.data.first()[key] ?: "[]")
    }

    suspend fun upsertOutboxEntry(userID: String, entry: OutboxEntry) {
        if (userID.isBlank() || entry.conversationID.isBlank() || entry.localID.isBlank()) return
        store.edit { p ->
            val key = outboxKey(userID, entry.conversationID)
            val current = OutboxCodec.decode(p[key] ?: "[]")
            val next = (current.filterNot { it.localID == entry.localID } + entry)
                .sortedBy { it.sendTime }
                .takeLast(100)
            p[key] = OutboxCodec.encode(next)
        }
    }

    suspend fun removeOutboxEntry(userID: String, conversationID: String, localID: String) {
        if (userID.isBlank() || conversationID.isBlank() || localID.isBlank()) return
        store.edit { p ->
            val key = outboxKey(userID, conversationID)
            val current = OutboxCodec.decode(p[key] ?: "[]")
            if (current.none { it.localID == localID }) return@edit
            val next = current.filterNot { it.localID == localID }
            if (next.isEmpty()) p.remove(key) else p[key] = OutboxCodec.encode(next)
        }
    }

    suspend fun clearOutbox(userID: String, conversationID: String) {
        if (userID.isBlank() || conversationID.isBlank()) return
        store.edit { p -> p.remove(outboxKey(userID, conversationID)) }
    }

    /** 当前账号在消息列表里清除「系统通知 / 登录提醒」的时间；仅本地生效，下一次新设备登录会再次提醒。 */
    suspend fun systemNoticeDismissedAtOnce(userID: String): Long {
        if (userID.isBlank()) return 0L
        return store.data.first()[systemNoticeDismissedKey(userID)]?.toLongOrNull() ?: 0L
    }

    suspend fun dismissSystemNotice(userID: String, timestamp: Long) {
        if (userID.isBlank()) return
        store.edit { it[systemNoticeDismissedKey(userID)] = timestamp.coerceAtLeast(0L).toString() }
    }

    private fun entryToJson(e: CallHistoryEntry): JSONObject = JSONObject()
        .put("callID", e.callID).put("peerID", e.peerID).put("peerName", e.peerName)
        .put("groupID", e.groupID).put("groupName", e.groupName).put("video", e.video)
        .put("outgoing", e.outgoing).put("groupCall", e.groupCall).put("status", e.status)
        .put("startedAt", e.startedAt).put("endedAt", e.endedAt)
        .put("durationSeconds", e.durationSeconds).put("endReason", e.endReason)

    private fun hash(s: String): String = MessageDigest.getInstance("SHA-256").digest(s.toByteArray())
        .joinToString("") { "%02x".format(it) }.take(16)

    private fun cardKey(userID: String) = stringPreferencesKey("card_${hash(userID)}")
    private fun callKey(userID: String) = stringPreferencesKey("calls_${hash(userID)}")
    private fun outboxKey(userID: String, conversationID: String) =
        stringPreferencesKey("outbox_${hash(userID)}_${hash(conversationID)}")
    private fun retainedKey(userID: String) = stringPreferencesKey("dissolved_groups_${hash(userID)}")
    private fun hiddenKey(userID: String) = stringPreferencesKey("hidden_conversations_${hash(userID)}")
    private fun unreadKey(userID: String) = stringPreferencesKey("manual_unread_${hash(userID)}")
    private fun muteKey(userID: String) = stringPreferencesKey("muted_until_${hash(userID)}")
    private fun chatBackgroundKey(userID: String, conversationID: String) =
        stringPreferencesKey("chat_bg_${hash(userID)}_${hash(conversationID)}")
    private fun systemNoticeDismissedKey(userID: String) =
        stringPreferencesKey("system_notice_dismissed_${hash(userID)}")

    companion object {
        val DEFAULT_API: String = if (BuildConfig.DEBUG) "http://192.168.0.105:10002" else "https://api-im.alsoapp.com"
        val DEFAULT_WS: String = if (BuildConfig.DEBUG) "ws://192.168.0.105:10001" else "wss://api-ws.alsoapp.com"
        val DEFAULT_BROKER: String = if (BuildConfig.DEBUG) "http://192.168.0.105:10002" else "https://api-im.alsoapp.com"
        private val KEY_API = stringPreferencesKey("server_api")
        private val KEY_WS = stringPreferencesKey("server_ws")
        private val KEY_BROKER = stringPreferencesKey("server_broker")
        private val KEY_THEME = stringPreferencesKey("theme_mode")
        private val KEY_NOTIFY = booleanPreferencesKey("notifications_enabled")
        private val KEY_DND = booleanPreferencesKey("dnd_enabled")
        private val KEY_MESSAGE_SOUND = booleanPreferencesKey("message_sound_enabled")
        private val KEY_NOTIFY_PREVIEW = booleanPreferencesKey("notification_preview_enabled")
    private val KEY_VIBRATION = booleanPreferencesKey("notification_vibration_enabled")
    private val KEY_CARE_MODE = booleanPreferencesKey("care_mode_enabled")
    private val KEY_EARPIECE = booleanPreferencesKey("earpiece_mode_enabled")
    private val KEY_DEFAULT_CHAT_BG = stringPreferencesKey("default_chat_background")
        private val KEY_ALLOW_CLEARTEXT_HTTP = booleanPreferencesKey("browser_allow_cleartext_http")
        private val KEY_DISCOVERY_ORDER = stringPreferencesKey("discovery_order")
        private val KEY_DISCOVERY_HIDDEN = stringPreferencesKey("discovery_hidden")
        private val KEY_FONT_SCALE = stringPreferencesKey("font_scale")
        private val KEY_SKIPPED_UPDATE_BUILD = stringPreferencesKey("skipped_update_build")
        private val KEY_SYNC_UPDATED_AT = stringPreferencesKey("settings_sync_updated_at")
        private val KEY_SYNC_OWNER = stringPreferencesKey("settings_sync_owner")
        val DEFAULT_DISCOVERY_ORDER = listOf("calls", "miniapps", "moments", "circles", "services", "explore")
    }
}
