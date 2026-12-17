package com.aim.feature.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aim.core.model.AppSession
import com.aim.core.model.CapabilityNotes
import com.aim.core.model.ServerConfig
import com.aim.core.sdk.AuthRepository
import com.aim.core.sdk.SdkConnectionState
import com.aim.core.sdk.SessionState
import com.aim.core.storage.SettingsStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class AuthMode { TOKEN, BROKER }

data class AuthFormState(
    val mode: AuthMode = AuthMode.TOKEN,
    val userID: String = "",
    val nickname: String = "",
    val token: String = "",
    val busy: Boolean = false,
    val showServerConfig: Boolean = false,
    val apiUrl: String = SettingsStore.DEFAULT_API,
    val wsUrl: String = SettingsStore.DEFAULT_WS,
    val brokerUrl: String = SettingsStore.DEFAULT_BROKER,
    val message: String? = null,
    val info: String? = null,
)

data class AuthUiState(
    val session: SessionState = SessionState.Loading,
    val connection: SdkConnectionState = SdkConnectionState.CLOSED,
    val form: AuthFormState = AuthFormState(),
    val savedSessions: List<AppSession> = emptyList(),
    val config: ServerConfig = ServerConfig(SettingsStore.DEFAULT_API, SettingsStore.DEFAULT_WS, SettingsStore.DEFAULT_BROKER),
)

@HiltViewModel
class AuthViewModel @Inject constructor(
    private val auth: AuthRepository,
    private val settings: SettingsStore,
) : ViewModel() {
    private val form = MutableStateFlow(AuthFormState())

    val state: StateFlow<AuthUiState> = combine(auth.state, form, settings.serverConfig) { session, f, cfg ->
        AuthUiState(
            session = session,
            connection = SdkConnectionState.CLOSED,
            form = f.copy(apiUrl = f.apiUrl.takeIf { it != SettingsStore.DEFAULT_API } ?: cfg.apiUrl, wsUrl = f.wsUrl.takeIf { it != SettingsStore.DEFAULT_WS } ?: cfg.wsUrl, brokerUrl = f.brokerUrl.takeIf { it != SettingsStore.DEFAULT_BROKER } ?: cfg.brokerUrl),
            savedSessions = session.let { when (it) { is SessionState.SignedOut -> it.saved; is SessionState.SignedIn -> emptyList(); else -> emptyList() } },
            config = cfg,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AuthUiState())

    val passwordAuthNote: String = CapabilityNotes.PASSWORD_AUTH

    fun setMode(mode: AuthMode) { form.value = form.value.copy(mode = mode, message = null, info = null) }
    fun setUserID(v: String) { form.value = form.value.copy(userID = v) }
    fun setNickname(v: String) { form.value = form.value.copy(nickname = v) }
    fun setToken(v: String) { form.value = form.value.copy(token = v) }
    fun toggleServerConfig() { form.value = form.value.copy(showServerConfig = !form.value.showServerConfig, message = null) }
    fun setApiUrl(v: String) { form.value = form.value.copy(apiUrl = v) }
    fun setWsUrl(v: String) { form.value = form.value.copy(wsUrl = v) }
    fun setBrokerUrl(v: String) { form.value = form.value.copy(brokerUrl = v) }
    fun clearMessage() { form.value = form.value.copy(message = null, info = null); auth.clearError() }

    fun saveServerConfig() {
        val f = form.value
        if (f.apiUrl.isBlank() || f.wsUrl.isBlank() || f.brokerUrl.isBlank()) {
            form.value = f.copy(message = "API / WebSocket / Broker 地址均不能为空"); return
        }
        viewModelScope.launch {
            settings.updateServerConfig(ServerConfig(f.apiUrl, f.wsUrl, f.brokerUrl))
            form.value = form.value.copy(info = "服务地址已保存", message = null, showServerConfig = false)
        }
    }

    fun login() {
        val f = form.value
        if (f.busy) return
        form.value = f.copy(busy = true, message = null, info = null)
        viewModelScope.launch {
            val result = when (f.mode) {
                AuthMode.TOKEN -> auth.loginWithToken(f.token, f.userID)
                AuthMode.BROKER -> auth.loginWithBroker(f.userID, f.nickname, register = false)
            }
            val error = result.exceptionOrNull()?.message
            form.value = form.value.copy(busy = false, message = error, token = if (result.isSuccess) "" else form.value.token)
        }
    }

    fun register() {
        val f = form.value
        if (f.busy) return
        if (f.mode != AuthMode.BROKER) {
            form.value = f.copy(message = "注册需使用 Token Broker 模式（当前 AIM Server 无密码注册协议）"); return
        }
        form.value = f.copy(busy = true, message = null, info = null)
        viewModelScope.launch {
            val r = auth.loginWithBroker(f.userID, f.nickname, register = true)
            form.value = form.value.copy(busy = false, message = r.exceptionOrNull()?.message, token = if (r.isSuccess) "" else form.value.token)
        }
    }

    fun switchAccount(userID: String) {
        if (form.value.busy) return
        form.value = form.value.copy(busy = true, message = null, info = null)
        viewModelScope.launch {
            val r = auth.switchAccount(userID)
            form.value = form.value.copy(busy = false, message = r.exceptionOrNull()?.message)
        }
    }

    fun retryBootstrap() {
        viewModelScope.launch { auth.bootstrap() }
    }
}