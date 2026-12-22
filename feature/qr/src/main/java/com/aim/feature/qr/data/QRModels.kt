package com.aim.feature.qr.data

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max

object InviteType {
    const val FRIEND = 1
    const val GROUP = 2
}

object InviteStatus {
    const val ACTIVE = 1
    const val REVOKED = 2
    const val EXPIRED = 3
    const val EXHAUSTED = 4
}

/**
 * 客户端展示用的邀请凭证模型。所有字段均来自 AIM SDK Core 的邀请接口，
 * 客户端不自行生成 Token，也不自行判断邀请是否有效。
 */
data class QrInvite(
    val token: String,
    val inviteUrl: String,
    val inviteId: Long = 0,
    val inviteType: Int = 0,
    val targetId: String = "",
    val expireAt: Long = 0,
    val usageLimit: Int = 0,
    val usageCount: Int = 0,
    val approvalRequired: Boolean = false,
    val status: Int = InviteStatus.ACTIVE,
    val statusName: String = "",
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
    val reused: Boolean = false,
    val revokedOld: Int = 0,
) {
    fun isUsable(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (status == InviteStatus.REVOKED || status == InviteStatus.EXPIRED || status == InviteStatus.EXHAUSTED) return false
        if (expireAt > 0 && expireAt <= nowMs) return false
        if (usageLimit > 0 && usageCount >= usageLimit) return false
        return token.isNotBlank()
    }

    /** 有效期配置：优先按 createdAt → expireAt 计算配置时长，离开创建时刻后仍显示「7 天」而不是「6 天」。 */
    fun expiryDurationLabel(nowMs: Long = System.currentTimeMillis()): String {
        if (expireAt <= 0) return "永久有效"
        val span = when {
            createdAt > 0 && expireAt > createdAt -> expireAt - createdAt
            else -> expireAt - nowMs
        }
        if (span <= 0) return "已过期"
        val minutes = max(1, span / 60_000L)
        return when {
            minutes >= 24 * 60 -> {
                val days = (minutes + 24 * 60 - 1) / (24 * 60)
                if (days == 1L) "1 天" else "$days 天"
            }
            minutes >= 60 -> "${(minutes + 59) / 60} 小时"
            else -> "$minutes 分钟"
        }
    }

    fun expireAtLabel(): String {
        if (expireAt <= 0) return "永久有效"
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA)
        return fmt.format(Date(expireAt))
    }

    fun expiryStatusLabel(nowMs: Long = System.currentTimeMillis()): String = when {
        expireAt <= 0 -> "永久有效"
        expireAt <= nowMs -> "已过期"
        else -> "有效期至 ${expireAtLabel()}"
    }

    fun usageLabel(): String {
        if (usageLimit <= 0) {
            return if (usageCount > 0) "不限次数（已使用 $usageCount 次）" else "不限次数"
        }
        return "$usageCount / $usageLimit"
    }

    fun approvalLabel(): String = if (approvalRequired) "需要管理员审核" else "无需审核"

    fun statusLabel(): String = when (status) {
        InviteStatus.ACTIVE -> "有效"
        InviteStatus.REVOKED -> "已撤销"
        InviteStatus.EXPIRED -> "已过期"
        InviteStatus.EXHAUSTED -> "已用完"
        else -> statusName.ifBlank { "未知" }
    }
}

data class InviteUser(
    val userID: String,
    val nickname: String = "",
    val faceURL: String = "",
) {
    val displayName: String get() = nickname.ifBlank { userID }
}

data class InviteGroup(
    val groupID: String,
    val groupName: String = "",
    val faceURL: String = "",
    val notification: String = "",
    val introduction: String = "",
    val ownerUserID: String = "",
    val memberCount: Int = 0,
    val status: Int = 0,
    val needVerification: Int = 0,
) {
    val displayName: String get() = groupName.trim().ifBlank { "群聊" }
}

data class ResolvedInvite(
    val inviteType: Int,
    val inviteTypeName: String = "",
    val inviteStatus: Int = 0,
    val targetID: String = "",
    val user: InviteUser? = null,
    val group: InviteGroup? = null,
    val approvalRequired: Boolean = false,
    val expireAt: Long = 0,
    val usageLimit: Int = 0,
    val remainingUses: Int = 0,
) {
    val isFriendInvite: Boolean get() = inviteType == InviteType.FRIEND
    val isGroupInvite: Boolean get() = inviteType == InviteType.GROUP
}

enum class InviteRelation {
    NONE,
    SELF,
    FRIEND,
    PENDING,
    MEMBER,
}

data class FriendAcceptResult(
    val status: String,
    val targetUserID: String = "",
    val needApproval: Boolean = true,
)

data class GroupAcceptResult(
    val status: String,
    val groupID: String = "",
    val needApproval: Boolean = false,
) {
    val joined: Boolean get() = status == "joined" && !needApproval
    val pendingApproval: Boolean get() = needApproval || status == "pending_approval"
}

enum class InviteExpiryOption(val label: String, val seconds: Long) {
    PERMANENT("永久有效", 0L),
    ONE_DAY("1 天", 24L * 60 * 60),
    SEVEN_DAYS("7 天", 7L * 24 * 60 * 60),
    THIRTY_DAYS("30 天", 30L * 24 * 60 * 60),
}

enum class InviteUsageOption(val label: String, val limit: Int) {
    UNLIMITED("不限次数", 0),
    TEN("10 次", 10),
    FIFTY("50 次", 50),
    HUNDRED("100 次", 100),
    FIVE_HUNDRED("500 次", 500),
}

data class GroupInviteConfig(
    val expiry: InviteExpiryOption = InviteExpiryOption.SEVEN_DAYS,
    val usage: InviteUsageOption = InviteUsageOption.HUNDRED,
    val approvalRequired: Boolean = false,
) {
    companion object {
        /** 第一版默认值：7 天、100 次、无需审核，与产品要求一致。 */
        val DEFAULT = GroupInviteConfig()
    }
}