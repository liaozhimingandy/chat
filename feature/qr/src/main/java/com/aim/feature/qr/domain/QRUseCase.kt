package com.aim.feature.qr.domain

import com.aim.feature.qr.data.FriendAcceptResult
import com.aim.feature.qr.data.GroupAcceptResult
import com.aim.feature.qr.data.GroupInviteConfig
import com.aim.feature.qr.data.InviteRelation
import com.aim.feature.qr.data.QRRepository
import com.aim.feature.qr.data.QrInvite
import com.aim.feature.qr.data.ResolvedInvite
import javax.inject.Inject
import javax.inject.Singleton

/**
 * QR 用例层：ViewModel 只依赖用例，用例再转交 QRRepository 调用 AIM SDK Core。
 * 不包含任何网络实现或邀请业务规则（规则由 SDK Core + Server 维护）。
 */
@Singleton
class QRUseCase @Inject constructor(
    private val repository: QRRepository,
) {
    fun currentUserId(): String = repository.currentUserId()
    fun cachedFriendInvite(): QrInvite? = repository.cachedFriendInvite()
    fun cachedGroupInvite(groupID: String): QrInvite? = repository.cachedGroupInvite(groupID)

    suspend fun createFriendInvite(): Result<QrInvite> = repository.createFriendInvite()
    suspend fun refreshFriendInvite(): Result<QrInvite> = repository.refreshFriendInvite()

    suspend fun createGroupInvite(
        groupID: String,
        config: GroupInviteConfig,
        replaceExisting: Boolean = true,
    ): Result<QrInvite> = repository.createGroupInvite(groupID, config, replaceExisting)

    suspend fun syncGroupInvite(groupID: String, current: QrInvite): Result<QrInvite?> =
        repository.syncGroupInvite(groupID, current)

    suspend fun revokeGroupInvite(groupID: String, inviteId: Long): Result<Boolean> =
        repository.revokeGroupInvite(groupID, inviteId)

    suspend fun resolveInvite(tokenOrUrl: String): Result<ResolvedInvite> = repository.resolveInvite(tokenOrUrl)

    suspend fun acceptFriendInvite(tokenOrUrl: String, reqMsg: String = ""): Result<FriendAcceptResult> =
        repository.acceptFriendInvite(tokenOrUrl, reqMsg)

    suspend fun acceptGroupInvite(tokenOrUrl: String, reqMsg: String = ""): Result<GroupAcceptResult> =
        repository.acceptGroupInvite(tokenOrUrl, reqMsg)

    suspend fun friendRelation(targetUserID: String): InviteRelation = repository.friendRelation(targetUserID)
    suspend fun groupRelation(groupID: String): InviteRelation = repository.groupRelation(groupID)

    fun describeError(t: Throwable): String = repository.describeError(t)
}