package com.aim.core.sdk.event

/**
 * SDK 回调使用的 Kotlin 数据类。
 * 宿主只接触这些不可变模型，不直接接触 protobuf、JSON 对象或跨进程 Map。
 */

data class AimMessageReadReceipt(
    val conversationID: String = "",
    val messageIDs: List<String> = emptyList(),
    val readTime: Long = 0,
    val userID: String = "",
)

data class AimMessageRevoked(
    val conversationID: String = "",
    val clientMsgID: String = "",
    val serverMsgID: String = "",
    val sendID: String = "",
    val operatorID: String = "",
    val revokeTime: Long = 0,
)

data class AimMessageDeleted(
    val conversationID: String = "",
    val clientMsgID: String = "",
    val serverMsgID: String = "",
    val sendID: String = "",
    val operatorID: String = "",
    val deleteTime: Long = 0,
)

data class AimTypingStatus(
    val conversationID: String = "",
    val userID: String = "",
    val isTyping: Boolean = false,
)

data class AimFriendEvent(
    val userID: String = "",
    val fromUserID: String = "",
    val toUserID: String = "",
    val nickname: String = "",
    val faceURL: String = "",
    val remark: String = "",
    val reqMsg: String = "",
    val handleResult: Int = 0,
    val handleMsg: String = "",
)

data class AimGroupEvent(
    val groupID: String = "",
    val groupName: String = "",
    val faceURL: String = "",
    val ownerID: String = "",
    val memberUserID: String = "",
    val memberNickname: String = "",
    val memberFaceURL: String = "",
    val roleLevel: Int = 0,
    val applicantUserID: String = "",
    val reqMsg: String = "",
    val handleResult: Int = 0,
    val handleMsg: String = "",
)

data class AimUserEvent(
    val userID: String = "",
    val nickname: String = "",
    val faceURL: String = "",
    val status: Int = 0,
    val platformIDs: List<Int> = emptyList(),
    val commandID: String = "",
    val commandName: String = "",
    val commandDetail: String = "",
)

data class AimRtcParticipant(
    val userID: String = "",
    val deviceID: String = "",
    val identity: String = "",
    val isLocal: Boolean = false,
    val audio: Boolean = false,
    val video: Boolean = false,
)

data class AimRtcEventData(
    val callID: String = "",
    val groupID: String = "",
    val groupCall: Boolean = false,
    val callerID: String = "",
    val calleeID: String = "",
    val initiatorID: String = "",
    val callType: Int = 0,
    val video: Boolean = false,
    val state: Int = 0,
    val stateName: String = "",
    val reason: String = "",
    val mediaState: String = "",
    val trackSid: String = "",
    val tokenExpiresAt: Long = 0,
    val participant: AimRtcParticipant? = null,
    val participants: List<AimRtcParticipant> = emptyList(),
)