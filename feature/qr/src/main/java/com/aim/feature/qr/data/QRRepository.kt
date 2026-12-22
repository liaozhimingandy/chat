package com.aim.feature.qr.data

import com.aim.core.common.AimError
import com.aim.core.common.NetworkStatus
import com.aim.core.sdk.AimSdkManager
import com.aim.feature.qr.util.InviteParseResult
import com.aim.feature.qr.util.InviteQrParser
import im.aim.sdk.AIMException
import im.aim.sdk.AIMInviteAcceptGroupResult
import im.aim.sdk.AIMInviteAcceptFriendResult
import im.aim.sdk.AIMInviteCode
import im.aim.sdk.AIMInviteCreateResult
import im.aim.sdk.AIMInviteGroupProfile
import im.aim.sdk.AIMInviteResolveResult
import im.aim.sdk.AIMInviteUserProfile
import kotlinx.coroutines.CancellationException
import javax.inject.Inject
import javax.inject.Singleton

class QRException(
    message: String,
    val code: Int = 0,
    cause: Throwable? = null,
) : Exception(message, cause)

/**
 * QR / Invite 唯一业务入口：所有邀请创建、刷新、解析、接受、撤销都调用 AIM SDK Core，
 * 不直接访问 Server HTTP API，不在 Android 内复制邀请业务逻辑。
 */
@Singleton
class QRRepository @Inject constructor(
    private val sdk: AimSdkManager,
    private val cache: QRInviteCache,
) {
    fun currentUserId(): String = sdk.currentUserID()

    fun cachedFriendInvite(): QrInvite? {
        val uid = currentUserId()
        return cache.getFriend(uid)?.takeIf { it.isUsable() }
    }

    fun cachedGroupInvite(groupID: String): QrInvite? {
        val uid = currentUserId()
        return cache.getGroup(uid, groupID)?.takeIf { it.isUsable() }
    }

    suspend fun createFriendInvite(): Result<QrInvite> = sdkCall {
        val uid = requireUser()
        val result = sdk.ensureClient().im.createFriendInvite()
        result.toQrInvite().also { cache.saveFriend(uid, it) }
    }

    suspend fun refreshFriendInvite(): Result<QrInvite> = sdkCall {
        val uid = requireUser()
        val result = sdk.ensureClient().im.refreshFriendInvite()
        result.toQrInvite().also { cache.saveFriend(uid, it) }
    }

    /**
     * 创建群邀请。replaceExisting=true 时先撤销该群所有有效邀请（包括本机缓存里的当前邀请），
     * 再创建新邀请，确保重新生成后旧二维码立即失效。
     */
    suspend fun createGroupInvite(
        groupID: String,
        config: GroupInviteConfig,
        replaceExisting: Boolean = true,
    ): Result<QrInvite> = sdkCall {
        val uid = requireUser()
        if (groupID.isBlank()) throw QRException("群 ID 为空", 4001)
        val client = sdk.ensureClient()
        if (replaceExisting) {
            val cached = cache.getGroup(uid, groupID)
            val active = client.im.getInviteList(page = 1, pageSize = 100, inviteType = InviteType.GROUP, status = InviteStatus.ACTIVE)
                .list
                .filter { it.inviteType == InviteType.GROUP && it.targetID == groupID }
            val ids = buildList {
                active.forEach { add(it.id) }
                cached?.inviteId?.takeIf { it > 0 }?.let { add(it) }
            }.filter { it > 0 }.distinct()
            ids.forEach { id ->
                client.im.revokeInvite(id)
                if (cached?.inviteId == id) cache.clearGroup(uid, groupID)
            }
        }
        val result = client.im.createGroupInvite(
            groupID = groupID,
            expireSeconds = config.expiry.seconds,
            usageLimit = config.usage.limit,
            approvalRequired = config.approvalRequired,
        )
        result.toQrInvite().also { cache.saveGroup(uid, groupID, it) }
    }

    /** 查询服务端最新次数/状态；返回 null 表示邀请已撤销/过期/用完或不存在。 */
    suspend fun syncGroupInvite(groupID: String, current: QrInvite): Result<QrInvite?> = sdkCall {
        val uid = requireUser()
        val list = sdk.ensureClient().im.getInviteList(page = 1, pageSize = 100, inviteType = InviteType.GROUP, status = 0).list
        val matched = list.firstOrNull { it.id == current.inviteId }
            ?: return@sdkCall null.also { cache.clearGroup(uid, groupID) }
        val updated = current.copy(
            inviteId = matched.id,
            inviteType = matched.inviteType,
            targetId = matched.targetID,
            expireAt = matched.expireAt,
            usageLimit = matched.usageLimit,
            usageCount = matched.usageCount,
            approvalRequired = matched.approvalRequired,
            status = matched.status,
            statusName = matched.statusName,
            createdAt = matched.createdAt,
            updatedAt = matched.updatedAt,
        )
        if (updated.isUsable()) {
            cache.saveGroup(uid, groupID, updated)
            updated
        } else {
            cache.clearGroup(uid, groupID)
            null
        }
    }

    suspend fun revokeGroupInvite(groupID: String, inviteId: Long): Result<Boolean> = sdkCall {
        val uid = requireUser()
        val revoked = sdk.ensureClient().im.revokeInvite(inviteId).revoked
        if (revoked) cache.clearGroup(uid, groupID)
        revoked
    }

    suspend fun resolveInvite(tokenOrUrl: String): Result<ResolvedInvite> = sdkCall {
        requireUser()
        sdk.ensureClient().im.resolveInvite(tokenOrUrl).toResolvedInvite()
    }

    suspend fun acceptFriendInvite(tokenOrUrl: String, reqMsg: String = ""): Result<FriendAcceptResult> = sdkCall {
        requireUser()
        val res = sdk.ensureClient().im.acceptFriendInvite(tokenOrUri = tokenOrUrl, reqMsg = reqMsg)
        res.toAcceptResult()
    }

    suspend fun acceptGroupInvite(tokenOrUrl: String, reqMsg: String = ""): Result<GroupAcceptResult> = sdkCall {
        requireUser()
        val res = sdk.ensureClient().im.acceptGroupInvite(tokenOrUri = tokenOrUrl, reqMsg = reqMsg)
        res.toAcceptResult()
    }

    /** 通过 SDK 查询当前用户与邀请目标的关系，避免重复申请/重复入群。 */
    suspend fun friendRelation(targetUserID: String): InviteRelation {
        if (targetUserID.isBlank()) return InviteRelation.NONE
        if (targetUserID == currentUserId()) return InviteRelation.SELF
        return try {
            val im = sdk.ensureClient().im
            if (im.friends().any { it.friendUserID == targetUserID }) return InviteRelation.FRIEND
            val me = currentUserId()
            val pending = im.friendApplications().any { req ->
                req.handleResult == 0 && (
                    (req.fromUserID == me && req.toUserID == targetUserID) ||
                        (req.fromUserID == targetUserID && req.toUserID == me)
                    )
            }
            if (pending) InviteRelation.PENDING else InviteRelation.NONE
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            InviteRelation.NONE
        }
    }

    suspend fun groupRelation(groupID: String): InviteRelation {
        if (groupID.isBlank()) return InviteRelation.NONE
        return try {
            val member = sdk.ensureClient().im.groups().any { it.groupID == groupID }
            if (member) InviteRelation.MEMBER else InviteRelation.NONE
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            InviteRelation.NONE
        }
    }

    private fun requireUser(): String {
        val uid = currentUserId()
        if (uid.isBlank()) throw QRException("登录状态已失效，请重新登录", 4003)
        if (!NetworkStatus.online.value) throw QRException("当前网络不可用，请检查网络后重试", AimError.NETWORK)
        return uid
    }

    private suspend fun <T> sdkCall(block: suspend () -> T): Result<T> {
        return try {
            Result.success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            val code = errorCode(t)
            Result.failure(QRException(describeError(t), code, t))
        }
    }

    fun describeError(t: Throwable): String {
        val code = errorCode(t)
        val message = when (code) {
            1901 -> "邀请不存在或链接无效"
            1902 -> "邀请已过期，请联系对方重新生成"
            1903 -> "邀请已被撤销，请联系对方获取新的二维码"
            1904 -> "邀请使用次数已用完"
            1905 -> "仅群主或管理员可以生成群二维码"
            1906 -> "邀请对应的用户或群不存在"
            1907 -> "已有待处理的好友申请，请勿重复发送"
            1908 -> "你已经是该群成员"
            1909 -> "群成员已满，暂时无法加入"
            1910 -> "你已被禁止加入该群"
            4001 -> "邀请链接格式无效"
            4003 -> "登录状态已失效，请重新登录"
            1301 -> "不能添加自己为好友"
            1302 -> "对方拒绝接收你的好友申请"
            1304 -> "你们已经是好友"
            1101 -> "用户不存在"
            1201 -> "群聊不存在"
            1204 -> "群聊已解散"
            AimError.NETWORK -> "当前网络不可用，请检查网络后重试"
            else -> if (t is QRException) t.message ?: "操作失败" else sdk.mapError(t).message
        }
        return message.ifBlank { "操作失败，请稍后重试" }
    }

    private fun errorCode(t: Throwable): Int = when (t) {
        is QRException -> t.code
        is AimError -> t.code
        is AIMException -> t.code
        else -> 0
    }

    private fun AIMInviteCreateResult.toQrInvite(): QrInvite {
        val code = invite
        val fullUrl = normalizeInviteUrl(uri, token)
        if (token.isBlank() || fullUrl.isBlank()) throw QRException("服务端未返回有效的邀请链接", 4001)
        return QrInvite(
            token = token,
            inviteUrl = fullUrl,
            inviteId = code?.id ?: 0L,
            inviteType = code?.inviteType ?: 0,
            targetId = code?.targetID.orEmpty(),
            expireAt = code?.expireAt ?: 0L,
            usageLimit = code?.usageLimit ?: 0,
            usageCount = code?.usageCount ?: 0,
            approvalRequired = code?.approvalRequired ?: false,
            status = code?.status ?: InviteStatus.ACTIVE,
            statusName = code?.statusName.orEmpty(),
            createdAt = code?.createdAt ?: 0L,
            updatedAt = code?.updatedAt ?: 0L,
            reused = reused,
            revokedOld = revokedOld,
        )
    }

    private fun AIMInviteResolveResult.toResolvedInvite(): ResolvedInvite = ResolvedInvite(
        inviteType = inviteType,
        inviteTypeName = inviteTypeName,
        inviteStatus = inviteStatus,
        targetID = targetID,
        user = user?.toAppModel(),
        group = group?.toAppModel(),
        approvalRequired = approvalRequired,
        expireAt = expireAt,
        usageLimit = usageLimit,
        remainingUses = remainingUses,
    )

    private fun AIMInviteUserProfile.toAppModel(): InviteUser = InviteUser(
        userID = userID,
        nickname = nickname,
        faceURL = faceURL,
    )

    private fun AIMInviteGroupProfile.toAppModel(): InviteGroup = InviteGroup(
        groupID = groupID,
        groupName = groupName,
        faceURL = faceURL,
        notification = notification,
        introduction = introduction,
        ownerUserID = ownerUserID,
        memberCount = memberCount,
        status = status,
        needVerification = needVerification,
    )

    private fun AIMInviteAcceptFriendResult.toAcceptResult(): FriendAcceptResult = FriendAcceptResult(
        status = status,
        targetUserID = targetUserID,
        needApproval = needApproval,
    )

    private fun AIMInviteAcceptGroupResult.toAcceptResult(): GroupAcceptResult = GroupAcceptResult(
        status = status,
        groupID = groupID,
        needApproval = needApproval,
    )

    private fun normalizeInviteUrl(uri: String, token: String): String {
        val raw = uri.trim()
        if (raw.startsWith("https://", ignoreCase = true)) {
            val parsed = InviteQrParser.parse(raw)
            if (parsed is InviteParseResult.Valid) return raw
        }
        val fromUri = InviteQrParser.extractToken(raw)
        val resolvedToken = fromUri?.takeIf { it.isNotBlank() } ?: token.trim()
        return if (resolvedToken.isNotBlank()) InviteQrParser.buildInviteUrl(resolvedToken) else ""
    }
}