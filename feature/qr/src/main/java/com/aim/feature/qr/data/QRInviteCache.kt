package com.aim.feature.qr.data

import android.content.Context
import android.content.SharedPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 邀请明文 Token 的本地缓存。服务端只在创建/刷新接口返回一次明文 Token，
 * 客户端需要在重新进入页面时展示同一个二维码，因此按当前登录用户隔离缓存。
 * 缓存只是展示副本，有效期/撤销/次数仍以 SDK 调用服务端的结果为准。
 */
@Singleton
class QRInviteCache @Inject constructor(@ApplicationContext context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences("aim_qr_invite_cache", Context.MODE_PRIVATE)

    fun getFriend(userID: String): QrInvite? {
        if (userID.isBlank()) return null
        return decode(prefs.getString(friendKey(userID), null))
    }

    fun saveFriend(userID: String, invite: QrInvite) {
        if (userID.isBlank() || invite.token.isBlank()) return
        prefs.edit().putString(friendKey(userID), encode(invite)).apply()
    }

    fun clearFriend(userID: String) {
        if (userID.isBlank()) return
        prefs.edit().remove(friendKey(userID)).apply()
    }

    fun getGroup(userID: String, groupID: String): QrInvite? {
        if (userID.isBlank() || groupID.isBlank()) return null
        return decode(prefs.getString(groupKey(userID, groupID), null))
    }

    fun saveGroup(userID: String, groupID: String, invite: QrInvite) {
        if (userID.isBlank() || groupID.isBlank() || invite.token.isBlank()) return
        prefs.edit().putString(groupKey(userID, groupID), encode(invite)).apply()
    }

    fun clearGroup(userID: String, groupID: String) {
        if (userID.isBlank() || groupID.isBlank()) return
        prefs.edit().remove(groupKey(userID, groupID)).apply()
    }

    private fun friendKey(userID: String) = "friend_$userID"

    private fun groupKey(userID: String, groupID: String) = "group_${userID}_$groupID"

    private fun encode(invite: QrInvite): String = JSONObject().apply {
        put("token", invite.token)
        put("inviteUrl", invite.inviteUrl)
        put("inviteId", invite.inviteId)
        put("inviteType", invite.inviteType)
        put("targetId", invite.targetId)
        put("expireAt", invite.expireAt)
        put("usageLimit", invite.usageLimit)
        put("usageCount", invite.usageCount)
        put("approvalRequired", invite.approvalRequired)
        put("status", invite.status)
        put("statusName", invite.statusName)
        put("createdAt", invite.createdAt)
        put("updatedAt", invite.updatedAt)
        put("reused", invite.reused)
        put("revokedOld", invite.revokedOld)
    }.toString()

    private fun decode(raw: String?): QrInvite? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            val o = JSONObject(raw)
            val token = o.optString("token")
            val url = o.optString("inviteUrl")
            if (token.isBlank() || url.isBlank()) return null
            QrInvite(
                token = token,
                inviteUrl = url,
                inviteId = o.optLong("inviteId"),
                inviteType = o.optInt("inviteType"),
                targetId = o.optString("targetId"),
                expireAt = o.optLong("expireAt"),
                usageLimit = o.optInt("usageLimit"),
                usageCount = o.optInt("usageCount"),
                approvalRequired = o.optBoolean("approvalRequired"),
                status = o.optInt("status", InviteStatus.ACTIVE),
                statusName = o.optString("statusName"),
                createdAt = o.optLong("createdAt"),
                updatedAt = o.optLong("updatedAt"),
                reused = o.optBoolean("reused"),
                revokedOld = o.optInt("revokedOld"),
            )
        }.getOrNull()
    }
}