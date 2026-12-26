package com.aim.core.sdk

import com.aim.core.common.AimError
import com.aim.core.model.ReactionProtocol
import com.aim.core.model.ReactionSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 消息回应（Reaction）仓储。
 *
 * 网络与协议已下沉到 SDK Core（`im.addReaction` / `im.removeReaction` / `im.reactionList`），
 * 这里只负责把 SDK 的强类型结果映射成 UI 模型，不再自己拼 HTTP、不再自己判错误码。
 *
 * - 身份只来自当前登录 Token，由 SDK 统一附带；
 * - 白名单与长度校验在 SDK 侧完成（与 sdk_struct 同源），端上不重复实现；
 * - Reaction 不是聊天消息：不写消息表、不占 seq、不影响未读与会话预览。
 */
@Singleton
class ReactionRepository @Inject constructor(
    private val sdk: AimSdkManager,
) {
    /** 添加或取消回应，返回该消息最新的服务端汇总。 */
    suspend fun toggle(
        conversationID: String,
        messageID: String,
        emoji: String,
        action: String,
    ): List<ReactionSummary> = withContext(Dispatchers.IO) {
        if (messageID.isBlank()) throw AimError(0, "消息尚未同步到服务端，无法回应")
        if (!ReactionProtocol.isAllowed(emoji)) throw AimError(0, "不支持的表情")
        val im = sdk.ensureClient().im
        val result = if (action == ReactionProtocol.ACTION_REMOVE) {
            im.removeReaction(conversationID, messageID, emoji)
        } else {
            im.addReaction(conversationID, messageID, emoji)
        }
        result.reactions.map { ReactionSummary(emoji = it.emoji, count = it.count, userIDs = it.userIDs) }
    }

    /**
     * 批量拉取指定消息的回应汇总（打开会话、下拉刷新时使用）。
     * 一次最多 100 条，避免大群全量扫描；返回 map 的 key 是服务端消息 ID。
     */
    suspend fun list(conversationID: String, messageIDs: List<String>): Map<String, List<ReactionSummary>> =
        withContext(Dispatchers.IO) {
            val ids = messageIDs.filter { it.isNotBlank() }.distinct().take(100)
            if (conversationID.isBlank() && ids.isEmpty()) return@withContext emptyMap()
            sdk.ensureClient().im.listReactions(conversationID, ids)
                .associate { entry ->
                    entry.messageID to entry.reactions.map {
                        ReactionSummary(emoji = it.emoji, count = it.count, userIDs = it.userIDs)
                    }
                }
        }
}
