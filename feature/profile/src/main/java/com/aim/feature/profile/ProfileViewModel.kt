package com.aim.feature.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aim.core.model.AppSession
import com.aim.core.model.ServerConfig
import com.aim.core.sdk.AimSdkManager
import com.aim.core.sdk.AuthRepository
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
)

@HiltViewModel
class ProfileViewModel @Inject constructor(
    private val auth: AuthRepository,
    private val sdk: AimSdkManager,
    private val messages: MessageRepository,
    private val settings: SettingsStore,
    private val vault: SessionVault,
) : ViewModel() {
    private val notice = MutableStateFlow<String?>(null)
    private val error = MutableStateFlow<String?>(null)
    private val busy = MutableStateFlow(false)
    private val sdkVersion = MutableStateFlow("…")
    private val accounts = MutableStateFlow<List<AppSession>>(emptyList())

    private val settingsFlow = combine(settings.serverConfig, settings.themeMode, settings.notificationsEnabled, settings.dndEnabled) { config, theme, notify, dnd ->
        SettingsSnapshot(config, theme, notify, dnd)
    }

    private val core = combine(auth.state, settingsFlow, sdkVersion, sdk.connectionState) { session, snap, ver, conn ->
        Triple(session, snap, ver to conn)
    }

    val state: StateFlow<ProfileUiState> = combine(core, notice, error, busy, accounts) { c, n, e, b, accs ->
        ProfileUiState(
            session = c.first, accounts = accs, serverConfig = c.second.config, themeMode = c.second.theme,
            notificationsEnabled = c.second.notify, dndEnabled = c.second.dnd,
            sdkVersion = c.third.first, connection = c.third.second, notice = n, error = e, busy = b,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ProfileUiState())

    init {
        refreshAccounts()
        refreshSdkVersion()
    }

    fun refreshAccounts() { accounts.value = runCatching { vault.sessions() }.getOrDefault(emptyList()) }
    fun refreshSdkVersion() {
        viewModelScope.launch { sdkVersion.value = runCatching { messages.sdkVersion() }.getOrDefault("unknown") }
    }
    fun clearMessage() { notice.value = null; error.value = null }

    private fun runOp(success: String?, block: suspend () -> Result<Unit>) {
        viewModelScope.launch {
            busy.value = true; notice.value = null; error.value = null
            block().onSuccess { notice.value = success; refreshAccounts() }.onFailure { error.value = it.message }
            busy.value = false
        }
    }

    fun updateProfile(nickname: String, faceURL: String) = runOp("个人资料已更新（服务端）") { auth.updateProfile(nickname, faceURL) }
    fun updateServerConfig(api: String, ws: String, broker: String) {
        viewModelScope.launch {
            notice.value = null; error.value = null
            val cfg = ServerConfig(api.trim().trimEnd('/'), ws.trim().trimEnd('/'), broker.trim().trimEnd('/'))
            if (cfg.apiUrl.isBlank() || cfg.wsUrl.isBlank()) { error.value = "API 与 WS 地址不能为空"; return@launch }
            settings.updateServerConfig(cfg)
            notice.value = "服务地址已保存为 ${cfg.apiUrl}（退出后重新登录生效；HTTP 客户端在下次登录时按新地址重建）"
        }
    }
    fun setTheme(mode: String) { viewModelScope.launch { settings.setThemeMode(mode) } }
    fun setNotifications(enabled: Boolean) { viewModelScope.launch { settings.setNotificationsEnabled(enabled) } }
    fun setDnd(enabled: Boolean) { viewModelScope.launch { settings.setDndEnabled(enabled) } }
    fun updateToken(token: String) = runOp("Token 已更新并校验生效") { auth.updateToken(token) }
    fun switchAccount(userID: String) = runOp("已切换账号") { auth.switchAccount(userID) }
    fun logout() {
        viewModelScope.launch {
            busy.value = true; error.value = null
            runCatching { auth.logout() }.onFailure { error.value = it.message }
            busy.value = false
        }
    }
}