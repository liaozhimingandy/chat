package com.alsoapp.aim

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aim.core.common.AimRuntimeConfig
import com.aim.core.notification.NotificationCoordinator
import com.aim.core.notification.NotificationHelper
import com.aim.core.rtc.CallPhase
import com.aim.core.rtc.CallRepository
import com.aim.core.rtc.CallsState
import com.aim.core.rtc.IncomingCallUi
import com.aim.core.sdk.AuthRepository
import com.aim.core.sdk.ConversationRepository
import com.aim.core.sdk.SessionState
import com.aim.core.storage.SettingsStore
import com.aim.feature.profile.AppUpdateState
import com.aim.feature.profile.UpdateRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class AppViewModel @Inject constructor(
    private val auth: AuthRepository,
    private val callRepo: CallRepository,
    private val notifications: NotificationHelper,
    private val notificationCoordinator: NotificationCoordinator,
    conversations: ConversationRepository,
    private val settings: SettingsStore,
    private val sdk: com.aim.core.sdk.AimSdkManager,
    private val updateRepository: UpdateRepository,
) : ViewModel() {
    init {
        viewModelScope.launch {
            settings.serverConfig.collect { AimRuntimeConfig.mediaBaseUrl = it.apiUrl }
        }
        // 听筒模式：语音消息播放路由跟随设置
        viewModelScope.launch {
            settings.earpieceMode.collect { com.aim.core.common.AimVoicePlayer.setEarpieceMode(it) }
        }
    }
    val session: StateFlow<SessionState> = auth.state
    val calls: StateFlow<CallsState> = callRepo.state
    val themeMode: StateFlow<String> = settings.themeMode.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "system")
    /** 全局字号缩放（微信「通用 → 字体大小」） */
    val fontScale: StateFlow<Float> = settings.fontScale.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 1f)
    /** 关怀模式（微信「设置 → 关怀模式」）：开启后全局字号放大到 130% */
    val careMode: StateFlow<Boolean> = settings.careMode.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)
    /** 实际生效的字号：关怀模式优先于手动字号 */
    val effectiveFontScale: StateFlow<Float> = kotlinx.coroutines.flow.combine(settings.careMode, settings.fontScale) { care, scale ->
        if (care) 1.3f else scale
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 1f)
    val totalUnread: StateFlow<Int> = conversations.state.map { it.totalUnread }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    fun logoutCurrentSession() { viewModelScope.launch { runCatching { auth.logout() } } }

    private val _sdkCoreVersion = kotlinx.coroutines.flow.MutableStateFlow(com.aim.core.sdk.AimSdkManager.FALLBACK_SDK_CORE_VERSION)
    /** SDK Core 版本号（关于页展示）：先显示 AAR 内置常量，打开关于页时再向 native 查询真实运行版本 */
    val sdkCoreVersion: StateFlow<String> = _sdkCoreVersion
    fun refreshSdkCoreVersion() {
        viewModelScope.launch {
            _sdkCoreVersion.value = runCatching { sdk.sdkCoreVersion() }.getOrDefault(com.aim.core.sdk.AimSdkManager.FALLBACK_SDK_CORE_VERSION)
        }
    }

    /** 关于页版本检测：请求静态 update.json，按构建号/强制更新/跳过版本字段驱动界面。 */
    val updateState: StateFlow<AppUpdateState> = updateRepository.state
    fun checkForUpdates() = updateRepository.check(
        currentBuild = BuildConfig.AIM_BUILD_NUMBER_VALUE,
        manifestUrl = BuildConfig.AIM_UPDATE_URL,
    )
    fun skipUpdateVersion() = updateRepository.skipCurrentVersion()
    fun dismissUpdateDialog() = updateRepository.dismissDialog()
    fun reopenUpdateDialog() = updateRepository.reopenUpdate()
    fun clearUpdateMessage() = updateRepository.clearMessage()
    fun onHomeEntered(userID: String) { auth.onHomeEntered(userID) }
    fun startSingle(peerID: String, video: Boolean) {
        viewModelScope.launch {
            callRepo.clearError()
            callRepo.startSingle(peerID, video).onFailure { e ->
                callRepo.setError(callRepo.describeError(e))
            }
        }
    }
    fun startGroup(groupID: String, video: Boolean) = startGroup(groupID, emptyList(), video)
    fun startGroup(groupID: String, inviteUserIDs: List<String>, video: Boolean) {
        viewModelScope.launch {
            callRepo.clearError()
            callRepo.startGroup(groupID, inviteUserIDs, video).onFailure { e ->
                val raw = e.message.orEmpty()
                val friendly = when {
                    raw.contains("404") || raw.contains("not found", ignoreCase = true) ->
                        "群通话发起失败：当前服务端未提供群通话接口（HTTP 404），请升级服务端后再试"
                    raw.isBlank() -> "群通话发起失败，请稍后重试"
                    else -> "群通话发起失败：$raw"
                }
                callRepo.setError(friendly)
            }
        }
    }
    fun hangupActive() {
        val active = callRepo.state.value.active ?: return
        if (active.phase.isTerminal) return
        viewModelScope.launch {
            if (active.groupCall) {
                if (active.outgoing && active.phase == CallPhase.OUTGOING) callRepo.endGroup(active.callID)
                else callRepo.leaveGroup(active.callID)
            } else {
                if (active.phase == CallPhase.OUTGOING && !active.accepted) callRepo.cancelSingle(active.callID)
                else callRepo.endSingle(active.callID)
            }
        }
    }
    fun clearCallError() { callRepo.clearError() }
    fun acceptIncoming(incoming: IncomingCallUi) {
        val uid = (session.value as? SessionState.SignedIn)?.user?.userID.orEmpty()
        if (uid.isNotBlank()) notifications.cancelIncomingCall(uid)
        viewModelScope.launch {
            val r = if (incoming.groupCall) callRepo.acceptGroup(incoming.callID) else callRepo.acceptSingle(incoming.callID)
            r.onFailure { callRepo.setError(callRepo.describeError(it)) }
        }
    }
    fun rejectIncoming(incoming: IncomingCallUi) {
        val uid = (session.value as? SessionState.SignedIn)?.user?.userID.orEmpty()
        if (uid.isNotBlank()) notifications.cancelIncomingCall(uid)
        viewModelScope.launch {
            val r = if (incoming.groupCall) callRepo.rejectGroup(incoming.callID) else callRepo.rejectSingle(incoming.callID)
            r.onFailure { callRepo.setError(callRepo.describeError(it)) }
        }
    }
    fun acceptFromNotification(accountID: String, callID: String, groupCall: Boolean) {
        viewModelScope.launch { callRepo.acceptFromNotification(accountID, callID, groupCall) }
    }
    fun clearConversationNotification(accountID: String, conversationID: String) {
        notificationCoordinator.clearConversation(accountID, conversationID)
    }
}