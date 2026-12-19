package com.aim.core.model

/** 消息撤回业务规则：只允许撤回自己在 2 分钟内发送成功的消息。 */
object MessageRevokePolicy {
    const val WINDOW_MS = 120_000L

    fun canRevoke(
        message: ChatMessage,
        me: String,
        nowMillis: Long = System.currentTimeMillis(),
    ): Boolean {
        if (me.isBlank() || message.sendID != me) return false
        if (message.status != MessageStatus.SENT) return false
        val id = message.clientMsgID
        if (id.isBlank() || id.startsWith("local_")) return false
        if (message.isRevoked || message.contentType == ContentTypes.DELETE_NOTIFICATION) return false
        if (MessageContent.notices.containsKey(message.contentType)) return false
        if (message.sendTime <= 0L) return false
        val elapsed = nowMillis - message.sendTime
        return elapsed in 0..WINDOW_MS
    }
}