package com.aim.core.sdk.event

import com.aim.core.model.ChatMessage

/**
 * 各业务监听器均提供默认空实现，宿主只需覆盖关心的方法。
 * 回调参数全部是 Kotlin 原生数据类 / 业务模型，不暴露 protobuf 或 JSON。
 * 回调在主线程派发，单个监听器异常不会影响其他监听器。
 */
interface AimConnectionListener {
    fun onConnecting() {}
    fun onConnected() {}
    fun onReconnecting() {}
    fun onReconnectSuccess() {}
    fun onReconnectFailed(error: AimSdkError?) {}
    fun onDisconnected(error: AimSdkError?) {}
    fun onConnectFailed(error: AimSdkError) {}
    fun onTokenExpired(error: AimSdkError?) {}
    fun onKickedOffline() {}
    fun onError(error: AimSdkError) {}
}

interface AimLifecycleListener {
    fun onInitialized() {}
    fun onInitFailed(error: AimSdkError) {}
    fun onLogin(userID: String) {}
    fun onLoginFailed(error: AimSdkError, userID: String) {}
    fun onLogout() {}
    fun onClosed() {}
    fun onRtcReady() {}
}

interface AimMessageListener {
    fun onRecvNewMessage(message: ChatMessage) {}
    fun onRecvOfflineMessage(message: ChatMessage) {}
    fun onRecvMessageReadReceipt(receipt: AimMessageReadReceipt) {}
    fun onRecvMessageRevoked(revoked: AimMessageRevoked) {}
    fun onRecvMessageDeleted(deleted: AimMessageDeleted) {}
    fun onRecvOnlineOnlyMessage(message: ChatMessage) {}
    fun onMessageSendStart(clientMsgID: String, recvID: String, groupID: String) {}
    fun onMessageSendProgress(clientMsgID: String, progress: Int) {}
    fun onMessageSendSuccess(clientMsgID: String, message: ChatMessage?) {}
    fun onMessageSendFailed(clientMsgID: String, error: AimSdkError) {}
}

interface AimBusinessListener {
    fun onCustomBusinessMessage(raw: String) {}
}

interface AimConversationListener {
    fun onNewConversation(conversationIDs: List<String>) {}
    fun onConversationChanged(conversationIDs: List<String>) {}
    fun onTotalUnreadMessageCountChanged(totalUnread: Int) {}
    fun onConversationSyncStarted() {}
    fun onConversationSyncProgress(progress: Int) {}
    fun onConversationSyncFinished() {}
    fun onConversationSyncFailed(error: AimSdkError) {}
    fun onConversationTypingChanged(typing: AimTypingStatus) {}
}

interface AimFriendshipListener {
    fun onFriendApplicationAdded(event: AimFriendEvent) {}
    fun onFriendApplicationDeleted(event: AimFriendEvent) {}
    fun onFriendApplicationAccepted(event: AimFriendEvent) {}
    fun onFriendApplicationRejected(event: AimFriendEvent) {}
    fun onFriendAdded(event: AimFriendEvent) {}
    fun onFriendDeleted(event: AimFriendEvent) {}
    fun onFriendInfoChanged(event: AimFriendEvent) {}
    fun onBlackAdded(event: AimFriendEvent) {}
    fun onBlackDeleted(event: AimFriendEvent) {}
}

interface AimGroupListener {
    fun onJoinedGroupAdded(event: AimGroupEvent) {}
    fun onJoinedGroupDeleted(event: AimGroupEvent) {}
    fun onGroupMemberAdded(event: AimGroupEvent) {}
    fun onGroupMemberDeleted(event: AimGroupEvent) {}
    fun onGroupApplicationAdded(event: AimGroupEvent) {}
    fun onGroupApplicationDeleted(event: AimGroupEvent) {}
    fun onGroupInfoChanged(event: AimGroupEvent) {}
    fun onGroupDismissed(event: AimGroupEvent) {}
    fun onGroupMemberInfoChanged(event: AimGroupEvent) {}
    fun onGroupApplicationAccepted(event: AimGroupEvent) {}
    fun onGroupApplicationRejected(event: AimGroupEvent) {}
}

interface AimUserListener {
    fun onSelfInfoChanged(event: AimUserEvent) {}
    fun onUserOnlineStatusChanged(event: AimUserEvent) {}
    fun onUserCommandAdded(event: AimUserEvent) {}
    fun onUserCommandDeleted(event: AimUserEvent) {}
    fun onUserCommandUpdated(event: AimUserEvent) {}
}

/** RTC 信令与媒体连接事件，回调在主线程派发。 */
interface AimRtcListener {
    fun onCallStarted(data: AimRtcEventData) {}
    fun onIncomingCall(data: AimRtcEventData) {}
    fun onCallAccepted(data: AimRtcEventData) {}
    fun onCallRejected(data: AimRtcEventData) {}
    fun onCallConnected(data: AimRtcEventData) {}
    fun onCallReconnecting(data: AimRtcEventData) {}
    fun onCallReconnected(data: AimRtcEventData) {}
    fun onCallEnded(data: AimRtcEventData) {}
    fun onCallFailed(data: AimRtcEventData) {}
    fun onParticipantJoined(data: AimRtcEventData) {}
    fun onParticipantLeft(data: AimRtcEventData) {}
    fun onCallTrackSubscribed(data: AimRtcEventData) {}
    fun onGroupCallStarted(data: AimRtcEventData) {}
    fun onGroupCallIncoming(data: AimRtcEventData) {}
    fun onGroupCallInvited(data: AimRtcEventData) {}
    fun onGroupCallAccepted(data: AimRtcEventData) {}
    fun onGroupCallRejected(data: AimRtcEventData) {}
    fun onGroupCallJoined(data: AimRtcEventData) {}
    fun onGroupCallLeft(data: AimRtcEventData) {}
    fun onGroupCallEnded(data: AimRtcEventData) {}
    fun onGroupCallParticipantJoined(data: AimRtcEventData) {}
    fun onGroupCallParticipantLeft(data: AimRtcEventData) {}
    fun onGroupCallParticipantRemoved(data: AimRtcEventData) {}
    fun onGroupCallFull(data: AimRtcEventData) {}
    fun onGroupCallStateChanged(data: AimRtcEventData) {}
    fun onGroupCallParticipantTrackSubscribed(data: AimRtcEventData) {}
    fun onGroupCallPeerJoined(data: AimRtcEventData) {}
    fun onGroupCallPeerLeft(data: AimRtcEventData) {}
    fun onMediaConnected(data: AimRtcEventData) {}
    fun onMediaDisconnected(data: AimRtcEventData) {}
    fun onMediaFailed(data: AimRtcEventData) {}
    fun onTokenExpiring(data: AimRtcEventData) {}
    fun onGroupMediaConnected(data: AimRtcEventData) {}
    fun onGroupMediaDisconnected(data: AimRtcEventData) {}
    fun onGroupMediaReconnecting(data: AimRtcEventData) {}
    fun onGroupMediaReconnected(data: AimRtcEventData) {}
    fun onGroupMediaFailed(data: AimRtcEventData) {}
    fun onGroupTokenExpiring(data: AimRtcEventData) {}
}

/** 单次消息发送请求的独立回调，与全局事件互不依赖。 */
interface AimSendCallback {
    fun onStart() {}
    fun onProgress(percent: Int) {}
    fun onSuccess(message: ChatMessage)
    fun onError(error: AimSdkError)
}