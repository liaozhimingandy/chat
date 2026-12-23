package com.aim.core.model

import org.json.JSONArray
import org.json.JSONObject

/**
 * 单个 emoji 的回应汇总：服务端 `msgcontent.ReactionSummary` 的客户端镜像。
 *
 * count / userIDs 一律以服务端返回为准，客户端只在「乐观更新」期间用 [ReactionProtocol.apply]
 * 本地推导一份临时值，请求结束（成功或失败）必须用服务端结果或回滚后的旧值覆盖。
 */
data class ReactionSummary(
    val emoji: String,
    val count: Int,
    val userIDs: List<String>,
) {
    /** 当前用户是否已经回应过这个 emoji（uid 必须来自真实登录态）。 */
    fun mine(uid: String): Boolean = uid.isNotBlank() && userIDs.contains(uid)
}

/** 「谁回应了」列表的一行：用户资料来自服务端 usersInfo，缺失时由界面降级展示 uid。 */
data class ReactorUser(
    val userID: String,
    val nickname: String,
    val faceURL: String,
    val emoji: String,
) {
    val displayName: String get() = nickname.ifBlank { userID }
}

/**
 * Reaction 协议（与 Server `/msg/reaction` 三个接口及 SDK Core `sdk_struct.Reaction` 对齐）。
 *
 * 这里只做纯数据解析与纯函数计算，方便单测覆盖，不持有任何 Android 依赖。
 */
object ReactionProtocol {
    const val ACTION_ADD = "add"
    const val ACTION_REMOVE = "remove"

    /** SDK Core 定义的六种标准回应，顺序即长按快捷栏顺序。 */
    val ALLOWED: List<String> = listOf("👍", "❤️", "😂", "😮", "😢", "🙏")

    fun isAllowed(emoji: String): Boolean = ALLOWED.contains(emoji)

    /** 点击某个 emoji 该执行的动作：已回应则取消，否则添加。 */
    fun nextAction(current: List<ReactionSummary>, emoji: String, uid: String): String =
        if (current.any { it.emoji == emoji && it.mine(uid) }) ACTION_REMOVE else ACTION_ADD

    /**
     * 乐观更新：在本地推导点击后的汇总，供界面立即反馈。
     * 规则与服务端聚合一致：每人每 emoji 只算一次，按 [ALLOWED] 顺序输出。
     */
    fun apply(
        current: List<ReactionSummary>,
        emoji: String,
        uid: String,
        action: String,
    ): List<ReactionSummary> {
        if (emoji.isBlank() || uid.isBlank()) return current
        val map = LinkedHashMap<String, MutableList<String>>()
        current.forEach { summary ->
            if (summary.emoji.isBlank()) return@forEach
            val users = map.getOrPut(summary.emoji) { mutableListOf() }
            summary.userIDs.forEach { if (it.isNotBlank() && it !in users) users += it }
        }
        val users = map.getOrPut(emoji) { mutableListOf() }
        if (action == ACTION_REMOVE) users.remove(uid) else if (uid !in users) users += uid
        return order(map.map { (e, ids) -> ReactionSummary(e, ids.size, ids.toList()) })
    }

    /** 按白名单顺序排列，白名单外的历史表情追加在尾部（数量为 0 的直接隐藏）。 */
    fun order(list: List<ReactionSummary>): List<ReactionSummary> {
        val visible = list.filter { it.count > 0 && it.emoji.isNotBlank() }
        val byEmoji = visible.associateBy { it.emoji }
        val head = ALLOWED.mapNotNull { byEmoji[it] }
        val tail = visible.filter { it.emoji !in ALLOWED }
        return head + tail
    }

    /** 单条 ReactionSummary 解析：字段缺失或 count 非法时返回 null，异常数据不得让界面崩溃。 */
    fun parseSummary(obj: JSONObject?): ReactionSummary? {
        if (obj == null) return null
        val emoji = obj.optString("emoji")
        if (emoji.isBlank()) return null
        val count = obj.optInt("count", 0)
        val arr = obj.optJSONArray("userIDs") ?: JSONArray()
        val users = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) {
            val id = arr.optString(i, "")
            if (id.isNotBlank()) users += id
        }
        // 服务端 count 与 userIDs 由同一份数据聚合，理论上相等；以 count 为准但不得小于去重后人数。
        val realCount = maxOf(count, users.distinct().size)
        if (realCount <= 0) return null
        return ReactionSummary(emoji, realCount, users.distinct())
    }

    /** 解析 `{messageID, reactions: []}`（add / remove 的响应体）。 */
    fun parseMessageReactions(data: JSONObject?): List<ReactionSummary> {
        val arr = data?.optJSONArray("reactions") ?: return emptyList()
        val out = ArrayList<ReactionSummary>(arr.length())
        for (i in 0 until arr.length()) out += parseSummary(arr.optJSONObject(i)) ?: continue
        return order(out)
    }

    /** 解析 list 接口的 `{items: [{messageID, reactions: []}]}`。 */
    fun parseList(data: JSONObject?): Map<String, List<ReactionSummary>> {
        val items = data?.optJSONArray("items") ?: return emptyMap()
        val out = LinkedHashMap<String, List<ReactionSummary>>()
        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: continue
            val id = item.optString("messageID")
            if (id.isBlank()) continue
            out[id] = parseMessageReactions(item)
        }
        return out
    }

    /**
     * 哪些消息允许回应：必须已拿到服务端消息 ID（未发出的本地消息无法回应），且不是撤回/系统消息。
     */
    fun canReact(serverMsgID: String, revoked: Boolean): Boolean = serverMsgID.isNotBlank() && !revoked
}