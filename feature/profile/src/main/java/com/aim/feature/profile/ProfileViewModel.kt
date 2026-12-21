package com.aim.feature.profile

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aim.core.common.AimError
import com.aim.core.model.AppSession
import com.aim.core.model.ServerConfig
import com.aim.core.sdk.AimSdkManager
import com.aim.core.sdk.AuthRepository
import com.aim.core.sdk.MediaRepository
import com.aim.core.sdk.MessageRepository
import com.aim.core.sdk.SdkConnectionState
import com.aim.core.sdk.SessionState
import com.aim.core.storage.SessionVault
import com.aim.core.storage.SettingsStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ProfileUiState(
    val session: SessionState = SessionState.Loading,
    val accounts: List<AppSession> = emptyList(),
    val serverConfig: ServerConfig = ServerConfig("", "", ""),
    val themeMode: String = "system",
    val notificationsEnabled: Boolean = true,
    val dndEnabled: Boolean = false,
    val messageSoundEnabled: Boolean = true,
    val notificationPreviewEnabled: Boolean = true,
    val vibrationEnabled: Boolean = true,
    /** 内置浏览器是否允许打开明文 HTTP 站点（默认关闭） */
    val allowCleartextHttp: Boolean = false,
    val sdkVersion: String = "…",
    val connection: SdkConnectionState = SdkConnectionState.CLOSED,
    val notice: String? = null,
    val error: String? = null,
    val busy: Boolean = false,
) {
    val signedIn: Boolean get() = session is SessionState.SignedIn
}

private data class SettingsSnapshot(
    val config: ServerConfig = ServerConfig("", "", ""),
    val theme: String = "system",
    val notify: Boolean = true,
    val dnd: Boolean = false,
    val sound: Boolean = true,
    val preview: Boolean = true,
    val vibration: Boolean = true,
    val allowCleartext: Boolean = false,
)

@HiltViewModel
class ProfileViewModel @Inject constructor(
    private val auth: AuthRepository,
    private val sdk: AimSdkManager,
    private val messages: MessageRepository,
    private val mediaRepo: MediaRepository,
    private val settings: SettingsStore,
    private val vault: SessionVault,
) : ViewModel() {
    private val notice = MutableStateFlow<String?>(null)
    private val error = MutableStateFlow<String?>(null)
    private val busy = MutableStateFlow(false)
    private val sdkVersion = MutableStateFlow("…")
    private val accounts = MutableStateFlow<List<AppSession>>(emptyList())

    private val settingsFlow = combine(
        combine(
            settings.serverConfig, settings.themeMode, settings.notificationsEnabled,
            settings.dndEnabled, settings.allowCleartextHttp,
        ) { config, theme, notify, dnd, allowCleartext ->
            SettingsSnapshot(config, theme, notify, dnd, allowCleartext = allowCleartext)
        },
        settings.messageSoundEnabled, settings.notificationPreviewEnabled, settings.vibrationEnabled,
    ) { base, sound, preview, vibration ->
        base.copy(sound = sound, preview = preview, vibration = vibration)
    }

    private val core = combine(auth.state, settingsFlow, sdkVersion, sdk.connectionState) { session, snap, ver, conn ->
        Triple(session, snap, ver to conn)
    }

    val state: StateFlow<ProfileUiState> = combine(core, notice, error, busy, accounts) { c, n, e, b, accs ->
        ProfileUiState(
            session = c.first, accounts = accs, serverConfig = c.second.config, themeMode = c.second.theme,
            notificationsEnabled = c.second.notify, dndEnabled = c.second.dnd,
            messageSoundEnabled = c.second.sound, notificationPreviewEnabled = c.second.preview,
            vibrationEnabled = c.second.vibration,
            allowCleartextHttp = c.second.allowCleartext,
            sdkVersion = c.third.first, connection = c.third.second, notice = n, error = e, busy = b,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ProfileUiState())

    init {
        refreshAccounts()
        refreshSdkVersion()
    }

    fun refreshAccounts() { accounts.value = runCatching { vault.sessions() }.getOrDefault(emptyList()) }
    fun refreshSdkVersion() {
        viewModelScope.launch { sdkVersion.value = runCatching { sdk.sdkCoreVersion() }.getOrDefault(com.aim.core.sdk.AimSdkManager.FALLBACK_SDK_CORE_VERSION) }
    }
    fun clearMessage() { notice.value = null; error.value = null }
    fun showNotice(message: String) { error.value = null; notice.value = message }

    /** 从账户中心（Logto）同步昵称 / 头像到 AIM 个人资料（用户主动触发，覆盖式）。 */
    fun syncFromAccountCenter() {
        viewModelScope.launch {
            busy.value = true; notice.value = null; error.value = null
            auth.syncAccountCenterProfile(force = true)
                .onSuccess { msg -> notice.value = msg.ifBlank { "已从账户中心同步资料" } }
                .onFailure { e -> error.value = e.message ?: "从账户中心同步资料失败" }
            busy.value = false
            refreshAccounts()
        }
    }

    private fun runOp(success: String?, block: suspend () -> Result<Unit>) {
        viewModelScope.launch {
            busy.value = true; notice.value = null; error.value = null
            block().onSuccess { notice.value = success; refreshAccounts() }.onFailure { error.value = it.message }
            busy.value = false
        }
    }

    fun updateProfile(nickname: String, faceURL: String) = runOp("个人资料已更新") { auth.updateProfile(nickname, faceURL) }

    /** Uploads a locally picked avatar first; the profile is only updated after upload succeeds. */
    fun uploadAvatar(uri: Uri) = runOp("头像已更新") {
        val current = auth.state.value as? SessionState.SignedIn
            ?: return@runOp Result.failure(AimError(AimError.AUTH, "未登录"))
        val uploaded = mediaRepo.upload(uri).getOrThrow()
        auth.updateProfile(current.user.nickname.ifBlank { current.user.userID }, uploaded.url)
    }
    fun updateServerConfig(api: String, ws: String, broker: String) {
        viewModelScope.launch {
            notice.value = null; error.value = null
            val cfg = ServerConfig(api.trim().trimEnd('/'), ws.trim().trimEnd('/'), broker.trim().trimEnd('/'))
            if (cfg.apiUrl.isBlank() || cfg.wsUrl.isBlank()) { error.value = "服务地址与实时连接地址不能为空"; return@launch }
            settings.updateServerConfig(cfg)
            notice.value = "服务地址已保存，退出登录并重新登录后生效"
        }
    }
    fun setTheme(mode: String) { viewModelScope.launch { settings.setThemeMode(mode) } }
    fun setNotifications(enabled: Boolean) { viewModelScope.launch { settings.setNotificationsEnabled(enabled) } }
    fun setDnd(enabled: Boolean) { viewModelScope.launch { settings.setDndEnabled(enabled) } }
    fun setMessageSound(enabled: Boolean) { viewModelScope.launch { settings.setMessageSoundEnabled(enabled) } }
    fun setNotificationPreview(enabled: Boolean) { viewModelScope.launch { settings.setNotificationPreviewEnabled(enabled) } }
    fun setVibration(enabled: Boolean) { viewModelScope.launch { settings.setVibrationEnabled(enabled) } }

    /** 内置浏览器「允许打开明文 HTTP」总开关（默认关闭）。 */
    fun setAllowCleartextHttp(enabled: Boolean) {
        viewModelScope.launch { settings.setAllowCleartextHttp(enabled) }
    }
    fun updateToken(token: String) = runOp("访问令牌已更新") { auth.updateToken(token) }
    fun switchAccount(userID: String) = runOp("已切换账号") { auth.switchAccount(userID) }
    fun logout() {
        viewModelScope.launch {
            busy.value = true; error.value = null
            runCatching { auth.logout() }.onFailure { error.value = it.message }
            busy.value = false
        }
    }
}