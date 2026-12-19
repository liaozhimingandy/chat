package com.aim.core.storage

import android.content.Context
import androidx.datastore.core.DataStore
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

    val discoveryOrder: Flow<List<String>> = store.data.map { p ->
        val saved = p[KEY_DISCOVERY_ORDER]?.split(",")?.filter { it.isNotBlank() }.orEmpty()
        val merged = saved.filter { it in DEFAULT_DISCOVERY_ORDER }.toMutableList()
        DEFAULT_DISCOVERY_ORDER.filterNot { it in merged }.forEach { merged += it }
        merged
    }
    val discoveryHidden: Flow<Set<String>> = store.data.map { p ->
        p[KEY_DISCOVERY_HIDDEN]?.split(",")?.filter { it.isNotBlank() }?.toSet().orEmpty()
    }
    suspend fun setDiscoveryOrder(order: List<String>) { store.edit { it[KEY_DISCOVERY_ORDER] = order.joinToString(",") } }
    suspend fun setDiscoveryHidden(hidden: Set<String>) { store.edit { it[KEY_DISCOVERY_HIDDEN] = hidden.joinToString(",") } }

    suspend fun serverConfigOnce(): ServerConfig = serverConfig.first()

    suspend fun updateServerConfig(config: ServerConfig) {
        store.edit {
            it[KEY_API] = config.apiUrl.trim().trimEnd('/')
            it[KEY_WS] = config.wsUrl.trim().trimEnd('/')
            it[KEY_BROKER] = config.brokerUrl.trim().trimEnd('/')
        }
    }

    suspend fun setThemeMode(mode: String) { store.edit { it[KEY_THEME] = mode } }
    suspend fun setNotificationsEnabled(enabled: Boolean) { store.edit { it[KEY_NOTIFY] = enabled } }
    suspend fun setDndEnabled(enabled: Boolean) { store.edit { it[KEY_DND] = enabled } }
    suspend fun setMessageSoundEnabled(enabled: Boolean) { store.edit { it[KEY_MESSAGE_SOUND] = enabled } }
    suspend fun setNotificationPreviewEnabled(enabled: Boolean) { store.edit { it[KEY_NOTIFY_PREVIEW] = enabled } }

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
        private val KEY_DISCOVERY_ORDER = stringPreferencesKey("discovery_order")
        private val KEY_DISCOVERY_HIDDEN = stringPreferencesKey("discovery_hidden")
        val DEFAULT_DISCOVERY_ORDER = listOf("calls", "miniapps", "moments", "circles", "services", "explore")
    }
}
