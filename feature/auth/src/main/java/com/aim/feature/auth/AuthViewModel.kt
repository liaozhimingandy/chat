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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class AuthMode { TOKEN, BROKER }

data class AuthFormState(
    val mode: AuthMode = AuthMode.TOKEN,
    val userID: String = "",
    val nickname: String = "",
    val token: String = "",
    val busy: Boolean = false,
    /** 登录前必须勾选《用户协议》《隐私政策》 */
    val privacyAccepted: Boolean = false,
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
    /** 用户是否已手动修改过地址输入框；避免异步读取已保存配置时覆盖正在输入的内容。 */
    private var endpointsDirty = false

    init {
        viewModelScope.launch {
            val cfg = settings.serverConfigOnce()
            if (!endpointsDirty) {
                form.update { it.copy(apiUrl = cfg.apiUrl, wsUrl = cfg.wsUrl, brokerUrl = cfg.brokerUrl) }
            }
        }
    }

    val state: StateFlow<AuthUiState> = combine(auth.state, form, settings.serverConfig) { session, f, cfg ->
        AuthUiState(
            session = session,
            connection = SdkConnectionState.CLOSED,
            form = f,
            savedSessions = session.let { when (it) { is SessionState.SignedOut -> it.saved; is SessionState.SignedIn -> emptyList(); else -> emptyList() } },
            config = cfg,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AuthUiState())

    val passwordAuthNote: String = CapabilityNotes.PASSWORD_AUTH

    fun setMode(mode: AuthMode) { form.value = form.value.copy(mode = mode, message = null, info = null) }
    fun setUserID(v: String) { form.value = form.value.copy(userID = v) }
    fun setNickname(v: String) { form.value = form.value.copy(nickname = v) }
    fun setToken(v: String) { form.value = form.value.copy(token = v) }
    fun setPrivacyAccepted(v: Boolean) {
        form.value = form.value.copy(privacyAccepted = v, message = if (v) null else form.value.message)
    }
    fun requirePrivacyConsent() {
        form.value = form.value.copy(message = "请先阅读并同意《用户协议》和《隐私政策》")
    }
    fun toggleServerConfig() { form.value = form.value.copy(showServerConfig = !form.value.showServerConfig, message = null) }
    fun setApiUrl(v: String) { endpointsDirty = true; form.value = form.value.copy(apiUrl = v) }
    fun setWsUrl(v: String) { endpointsDirty = true; form.value = form.value.copy(wsUrl = v) }
    fun setBrokerUrl(v: String) { endpointsDirty = true; form.value = form.value.copy(brokerUrl = v) }
    fun clearMessage() { form.value = form.value.copy(message = null, info = null); auth.clearError() }

    fun saveServerConfig() {
        val f = form.value
        if (f.apiUrl.isBlank() || f.wsUrl.isBlank() || f.brokerUrl.isBlank()) {
            form.value = f.copy(message = "API / WebSocket / Broker 地址均不能为空"); return
        }
        val normalized = ServerConfig(
            apiUrl = f.apiUrl.trim().trimEnd('/'),
            wsUrl = f.wsUrl.trim().trimEnd('/'),
            brokerUrl = f.brokerUrl.trim().trimEnd('/'),
        )
        viewModelScope.launch {
            settings.updateServerConfig(normalized)
            auth.onServerConfigChanged()
            form.update {
                it.copy(
                    apiUrl = normalized.apiUrl,
                    wsUrl = normalized.wsUrl,
                    brokerUrl = normalized.brokerUrl,
                    info = "服务地址已保存",
                    message = null,
                    showServerConfig = false,
                )
            }
            endpointsDirty = false
        }
    }

    fun login() {
        val f = form.value
        if (f.busy) return
        if (!f.privacyAccepted) {
            requirePrivacyConsent()
            return
        }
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

    /**
     * Logto 登录（Android 唯一允许的账户登录方式）。
     * 成功后本地只保存 AIM Token；Logto Token 只用于一次服务端交换。
     */
    fun loginWithLogto(activity: android.app.Activity) {
        if (form.value.busy) return
        if (!form.value.privacyAccepted) {
            requirePrivacyConsent()
            return
        }
        form.value = form.value.copy(busy = true, message = null, info = null)
        viewModelScope.launch {
            val version = runCatching {
                activity.packageManager.getPackageInfo(activity.packageName, 0).versionName.orEmpty()
            }.getOrDefault("")
            val result = auth.loginWithLogto(activity, version)
            form.value = form.value.copy(
                busy = false,
                message = result.exceptionOrNull()?.message,
                info = if (result.isSuccess) "Logto 登录成功" else null,
            )
        }
    }

    fun onLogtoUnavailable() {
        form.value = form.value.copy(message = "无法打开 Logto 登录页：当前界面不是 Activity")
    }

    fun retryBootstrap() {
        viewModelScope.launch { auth.bootstrap() }
    }
}