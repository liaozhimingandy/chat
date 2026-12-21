package com.aim.core.sdk

import android.database.sqlite.SQLiteDatabase
import com.aim.core.common.groupTitle
import com.aim.core.model.ConversationIds
import com.aim.core.model.ConversationItem
import com.aim.core.model.MessageContent
import com.aim.core.model.MessageStatus
import com.aim.core.storage.AimSdkStorageConfig
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 只读访问 aim-sdk-core 自带的 SQLite 数据库（`<dataDir>/aim/accounts/<localAccountID>/aim.db`）。
 *
 * 为什么不让 App 自己再建一套库：SDK Core 已经把会话（`local_conversations`）、
 * 每个会话的聊天记录（`chat_logs_<conversationID>`）、好友/群资料都持久化在这一个库里，
 * 退出登录、被踢下线、断网都不会删库。App 只需要在「SDK 还没登录 / 本地库接口读不到」时
 * 以只读方式打开它渲染界面，就能做到「除非用户自己清数据，历史一直在」。
 *
 * 约定：
 * - 只读（[SQLiteDatabase.OPEN_READONLY]），绝不写 SDK 的库，避免和 SDK 自己写入冲突；
 * - 表名/列名严格对齐 SDK 的 model_struct 定义，换 SDK 版本时以 SDK 为准；
 * - 一切异常都返回空，不让「读本地库失败」影响正常登录后的链路。
 */
@Singleton
class SdkLocalDb @Inject constructor(
    private val storage: AimSdkStorageConfig,
) {
    private val ownerCache = ConcurrentHashMap<String, Pair<Long, String>>()
    private val fileCache = ConcurrentHashMap<String, String>()

    // ------------------------------------------------------------------ 对外接口

    /** 离线会话列表：置顶优先，其余按最后消息时间倒序（与在线排序一致）。 */
    fun conversations(userID: String): List<ConversationItem> = withDb(userID) { db ->
        readConversations(db, userID)
    } ?: emptyList()

    /**
     * 离线聊天记录：返回 SDK 原始消息 JSON 列表（按时间升序）与是否到底。
     * 解码交给 [MessageContent.decodeRawJson]，与在线读取走同一条路径。
     */
    fun history(
        userID: String,
        conversationID: String,
        startClientMsgID: String = "",
        count: Int = 30,
    ): Pair<List<String>, Boolean> = withDb(userID) { db ->
        readHistory(db, conversationID, startClientMsgID, count)
    } ?: (emptyList<String>() to true)

    /** 本地库文件是否存在（用于区分「本机确实没有历史数据」和「读库失败」）。 */
    fun hasLocalData(userID: String): Boolean = databaseFor(userID) != null

    // ------------------------------------------------------------------ 账号库定位

    /** SDK 的账号库目录：`<filesDir>/aim/accounts`，每个账号一个 uuid 目录。 */
    private fun accountsRoot(): File = File(File(storage.dataDir(), "aim"), "accounts")

    @Volatile
    private var lastScanAt: Long = 0L
    private var lastScanResult: List<File> = emptyList()

    private fun accountDatabases(): List<File> {
        val now = System.currentTimeMillis()
        // 目录扫描做 3 秒节流：消息页刷新频繁，避免每次 listFiles
        if (now - lastScanAt < 3_000L && lastScanResult.isNotEmpty()) return lastScanResult
        val dirs = runCatching {
            accountsRoot().listFiles()?.filter { it.isDirectory }
                ?.mapNotNull { dir -> File(dir, DB_NAME).takeIf { it.isFile && it.length() > 0 } }
                ?.sortedByDescending { it.lastModified() }
                .orEmpty()
        }.getOrDefault(emptyList())
        lastScanAt = now
        lastScanResult = dirs
        return dirs
    }

    /** 找到 [userID] 对应的 SDK 库：优先按库内自证账号（好友表 owner_user_id）匹配，其次退回最近使用的库。 */
    private fun databaseFor(userID: String): File? {
        val files = accountDatabases()
        if (files.isEmpty()) return null
        if (userID.isBlank()) return files.first()
        fileCache[userID]?.let { cached ->
            files.firstOrNull { it.absolutePath == cached && ownerOf(it) == userID }?.let { return it }
        }
        val matched = files.firstOrNull { ownerOf(it) == userID }
        val chosen = matched ?: files.firstOrNull { ownerOf(it).isBlank() } ?: files.first()
        fileCache[userID] = chosen.absolutePath
        return chosen
    }

    /**
     * 读库里属于哪个 AIM 账号。
     *
     * SDK 不落「当前账号 ID」到这个库，但好友表的主键第一列就是本人 user_id，
     * 所以用 `local_friends.owner_user_id` 自证；没有好友时再退到直聊会话里出现的人。
     */
    private fun ownerOf(db: File): String {
        val cached = ownerCache[db.absolutePath]
        if (cached != null && cached.first == db.lastModified()) return cached.second
        val owner = readOwner(db)
        ownerCache[db.absolutePath] = db.lastModified() to owner
        return owner
    }

    private fun readOwner(db: File): String {
        val database = openReadOnly(db) ?: return ""
        return try {
            readOwnerFrom(database)
        } catch (t: Throwable) {
            ""
        } finally {
            runCatching { database.close() }
        }
    }

    private fun readOwnerFrom(database: SQLiteDatabase): String {
        database.rawQuery(
            "SELECT owner_user_id FROM local_friends WHERE owner_user_id IS NOT NULL AND owner_user_id <> '' LIMIT 1",
            null,
        ).use { c -> if (c.moveToFirst()) return c.getString(0).orEmpty() }
        // 没有好友：从直聊会话的对方 ID 反推（会话 ID 是 si_<a>_<b>，user_id 列是对方）
        database.rawQuery(
            "SELECT conversation_id, user_id FROM local_conversations WHERE conversation_id LIKE 'si_%' LIMIT 20",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                val convID = c.getString(0).orEmpty()
                val peer = c.getString(1).orEmpty()
                val rest = convID.removePrefix("si_")
                if (peer.isNotBlank() && rest.startsWith("${peer}_")) {
                    return rest.removePrefix("${peer}_")
                }
                if (peer.isNotBlank() && rest.endsWith("_$peer")) {
                    return rest.removeSuffix("_$peer")
                }
            }
        }
        return ""
    }

    // ------------------------------------------------------------------ 会话列表

    private fun readConversations(database: SQLiteDatabase, userID: String): List<ConversationItem> {
        val friends = HashMap<String, LocalFriend>()
        database.rawQuery("SELECT friend_user_id, remark, name, face_url FROM local_friends", null).use { c ->
            while (c.moveToNext()) {
                val uid = c.getString(0).orEmpty()
                if (uid.isBlank()) continue
                friends[uid] = LocalFriend(c.getString(1).orEmpty(), c.getString(2).orEmpty(), c.getString(3).orEmpty())
            }
        }
        val groups = HashMap<String, LocalGroup>()
        database.rawQuery("SELECT group_id, name, face_url, member_count FROM local_groups", null).use { c ->
            while (c.moveToNext()) {
                val gid = c.getString(0).orEmpty()
                if (gid.isBlank()) continue
                groups[gid] = LocalGroup(c.getString(1).orEmpty(), c.getString(2).orEmpty(), c.getInt(3))
            }
        }

        val items = ArrayList<ConversationItem>()
        database.rawQuery(
            """
            SELECT conversation_id, show_name, face_url, recv_msg_opt, unread_count,
                   latest_msg, latest_msg_send_time, draft_text, is_pinned
            FROM local_conversations
            ORDER BY is_pinned DESC, latest_msg_send_time DESC
            """.trimIndent(),
            null,
        ).use { c ->
            while (c.moveToNext()) {
                val convID = c.getString(0).orEmpty()
                if (convID.isBlank()) continue
                val isGroup = convID.startsWith("sg_")
                val peerID = if (isGroup) convID.removePrefix("sg_")
                else ConversationIds.peerOf(convID, userID)
                if (peerID.isBlank()) continue
                val showName = c.getString(1).orEmpty()
                val rowFace = c.getString(2).orEmpty()
                val muted = c.getInt(3) == 1
                val unread = c.getInt(4)
                val latestRaw = c.getString(5).orEmpty()
                val latestTime = c.getLong(6)
                val draft = c.getString(7).orEmpty()
                val pinned = c.getInt(8) != 0

                val friend = friends[peerID]
                val group = groups[peerID]
                val title = (if (isGroup) {
                    groupTitle(peerID, group?.name.orEmpty().ifBlank { showName }, group?.memberCount ?: 0)
                } else {
                    friend?.let { it.remark.ifBlank { it.name } }.orEmpty().ifBlank { showName }
                }).ifBlank { peerID }
                val face = (if (isGroup) group?.faceURL.orEmpty().ifBlank { rowFace }
                else friend?.faceURL.orEmpty().ifBlank { rowFace }).ifBlank { "" }

                val latest = decodeLatest(latestRaw)
                items += ConversationItem(
                    conversationID = convID,
                    isGroup = isGroup,
                    peerID = peerID,
                    title = title,
                    faceURL = face,
                    unreadCount = unread,
                    isPinned = pinned,
                    muted = muted,
                    draft = draft,
                    preview = latest?.let { MessageContent.preview(it) }
                        ?: if (isGroup) "[群聊]" else "[会话]",
                    previewTime = latest?.sendTime ?: latestTime,
                    failed = latest?.status == MessageStatus.FAILED,
                )
            }
        }
        return items
    }

    private fun decodeLatest(raw: String) = raw.takeIf { it.isNotBlank() }
        ?.let { text -> runCatching { MessageContent.decodeRawJson(JSONObject(text)) }.getOrNull() }

    // ------------------------------------------------------------------ 聊天记录

    private fun readHistory(
        database: SQLiteDatabase,
        conversationID: String,
        startClientMsgID: String,
        count: Int,
    ): Pair<List<String>, Boolean> {
        if (conversationID.isBlank() || count <= 0) return emptyList<String>() to true
        // 表名来自会话 ID，做一次白名单校验，避免拼接出非法 SQL
        if (!conversationID.matches(SAFE_ID)) return emptyList<String>() to true
        val table = CHAT_LOG_PREFIX + conversationID
        if (!tableExists(database, table)) return emptyList<String>() to true

        var where = ""
        val args = ArrayList<String>()
        if (startClientMsgID.isNotBlank()) {
            val anchor = database.rawQuery(
                "SELECT send_time, rowid FROM `$table` WHERE client_msg_id = ? LIMIT 1",
                arrayOf(startClientMsgID),
            ).use { c -> if (c.moveToFirst()) c.getLong(0) to c.getLong(1) else null }
            if (anchor != null) {
                where = "WHERE (send_time < ? OR (send_time = ? AND rowid < ?))"
                args += anchor.first.toString()
                args += anchor.first.toString()
                args += anchor.second.toString()
            }
        }
        args += count.toString()
        val raws = ArrayList<String>()
        database.rawQuery(
            """
            SELECT client_msg_id, server_msg_id, send_id, recv_id, session_type, content_type,
                   content, send_time, status, sender_nick_name, sender_face_url, seq, is_read
            FROM `$table`
            $where
            ORDER BY send_time DESC, rowid DESC
            LIMIT ?
            """.trimIndent(),
            args.toTypedArray(),
        ).use { c ->
            while (c.moveToNext()) {
                raws += rowToJson(c)
            }
        }
        // 查询按时间倒序取最近一页，返回时翻转成升序（与在线 history 一致）
        raws.reverse()
        return raws to (raws.size < count)
    }

    private fun rowToJson(c: android.database.Cursor): String {
        val sendID = c.getString(2).orEmpty()
        val recvID = c.getString(3).orEmpty()
        val sessionType = c.getInt(4)
        return JSONObject()
            .put("clientMsgID", c.getString(0).orEmpty())
            .put("serverMsgID", c.getString(1).orEmpty())
            .put("sendID", sendID)
            .put("recvID", recvID)
            .put("groupID", if (sessionType == 3) recvID else "")
            .put("sessionType", sessionType)
            .put("contentType", c.getInt(5))
            .put("content", c.getString(6).orEmpty())
            .put("sendTime", c.getLong(7))
            .put("status", c.getInt(8))
            .put("senderNickname", c.getString(9).orEmpty())
            .put("senderFaceURL", c.getString(10).orEmpty())
            .put("seq", c.getLong(11))
            .put("isRead", c.getInt(12) != 0)
            .toString()
    }

    private fun tableExists(database: SQLiteDatabase, table: String): Boolean =
        database.rawQuery(
            "SELECT name FROM sqlite_master WHERE type='table' AND name=? LIMIT 1",
            arrayOf(table),
        ).use { c -> c.moveToFirst() }

    // ------------------------------------------------------------------ 打开 / 关闭

    private fun openReadOnly(file: File): SQLiteDatabase? = runCatching {
        SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
    }.getOrNull()

    private fun <T> withDb(userID: String, block: (SQLiteDatabase) -> T): T? {
        val file = databaseFor(userID) ?: return null
        val database = openReadOnly(file) ?: return null
        return try {
            block(database)
        } catch (t: Throwable) {
            null
        } finally {
            runCatching { database.close() }
        }
    }

    private data class LocalFriend(val remark: String, val name: String, val faceURL: String)
    private data class LocalGroup(val name: String, val faceURL: String, val memberCount: Int)

    private companion object {
        const val DB_NAME = "aim.db"
        /** 与 SDK Core 的 `ChatLogsTableNamePre` 保持一致。 */
        const val CHAT_LOG_PREFIX = "chat_logs_"
        val SAFE_ID = Regex("[A-Za-z0-9_\\-]+")
    }
}
