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

/** 用户名区域状态；[set] 为 false 表示未设置用户名（空状态）。 */
data class UserNameUiState(
    val userName: String = "",
    val set: Boolean = false,
    val busy: Boolean = false,
    val draft: String = "",
    val hint: String? = null,
    val hintOk: Boolean = false,
)

/** 与服务端 username 包一致的输入格式（仅用于输入时的即时提示）。 */
private val USERNAME_INPUT_REGEX = Regex("^[A-Za-z][A-Za-z0-9_]{2,31}$")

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
        loadUserName()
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

    // ---- 公开用户名（user_name）----
    //
    // 用户名与昵称是两件事：昵称可重复、用户名全局唯一且可空；
    // 用户名为空时不影响登录、聊天、好友与群组。

    private val userName = MutableStateFlow("")
    private val userNameBusy = MutableStateFlow(false)
    private val userNameDraft = MutableStateFlow("")
    private val userNameHint = MutableStateFlow<Pair<String, Boolean>?>(null) // (提示文案, 是否可用)

    /** 用户名区域状态：当前值、草稿、可用性提示。 */
    val userNameUi: StateFlow<UserNameUiState> =
        combine(userName, userNameBusy, userNameDraft, userNameHint) { name, busy, draft, hint ->
            UserNameUiState(
                userName = name,
                set = name.isNotBlank(),
                busy = busy,
                draft = draft,
                hint = hint?.first,
                hintOk = hint?.second ?: false,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserNameUiState())

    init {
        refreshAccounts()
        refreshSdkVersion()
        loadUserName()
    }

    /** 读取自己的用户名（空串表示未设置，是正常状态而不是错误）。 */
    fun loadUserName() {
        viewModelScope.launch {
            auth.loadUserName().onSuccess { name ->
                userName.value = name
                userNameDraft.value = name
            }
        }
    }

    /** 用户输入：先做本地格式提示，再由服务端检查是否被占用（交互辅助）。 */
    fun onUserNameDraftChange(text: String) {
        userNameDraft.value = text.trim()
        userNameHint.value = null
        val draft = userNameDraft.value
        if (draft.isBlank()) return
        if (!USERNAME_INPUT_REGEX.matches(draft)) {
            userNameHint.value = "用户名需 3–32 位，字母开头，只能包含英文字母、数字与下划线" to false
            return
        }
        viewModelScope.launch {
            auth.checkUserName(draft).onSuccess { result ->
                if (userNameDraft.value != draft) return@onSuccess
                when {
                    result.available -> userNameHint.value = "用户名可用" to true
                    result.reason == "taken" -> userNameHint.value = "该用户名已被占用" to false
                    result.reason == "reserved" -> userNameHint.value = "该用户名为系统保留字" to false
                    result.reason == "empty" -> userNameHint.value = null
                    else -> userNameHint.value = "用户名格式不正确" to false
                }
            }
        }
    }

    /** 保存用户名；传空串表示清除（释放该用户名，其它用户可再次使用）。 */
    fun saveUserName(name: String) {
        viewModelScope.launch {
            userNameBusy.value = true
            auth.setUserName(name)
                .onSuccess { saved ->
                    userName.value = saved
                    userNameDraft.value = saved
                    userNameHint.value = if (saved.isBlank()) null else "用户名已保存" to true
                    notice.value = if (saved.isBlank()) "已清除用户名" else "用户名已更新为 @$saved"
                    error.value = null
                }
                .onFailure { e ->
                    // 失败时服务端不落库，原用户名保持不变；这里只提示，不改本地值
                    error.value = e.message ?: "用户名保存失败"
                    loadUserName()
                }
            userNameBusy.value = false
        }
    }

    /** Uploads a locally picked avatar first; the profile is only updated after upload succeeds. */
    fun uploadAvatar(uri: Uri) = runOp("头像已更新") {
        val current = auth.state.value as? SessionState.SignedIn
            ?: return@runOp Result.failure(AimError(AimError.AUTH, "未登录"))
        val uploaded = mediaRepo.upload(uri).getOrThrow()
        auth.updateProfile(current.user.nickname.ifBlank { current.user.userID }, uploaded.url)
    }

    /**
     * 上传微信式头像预览页裁剪出来的图片。
     *
     * [file] 是裁剪+压缩后的本地 JPEG（缓存目录），上传成功后立即删除，
     * 只把服务端返回的 URL 写进个人资料。
     */
    fun uploadAvatarImage(file: java.io.File) = runOp("头像已更新") {
        val current = auth.state.value as? SessionState.SignedIn
            ?: return@runOp Result.failure(AimError(AimError.AUTH, "未登录"))
        try {
            val uploaded = mediaRepo.uploadImageFile(
                file = file,
                name = "avatar_${System.currentTimeMillis()}.jpg",
                mime = "image/jpeg",
            ).getOrThrow()
            auth.updateProfile(current.user.nickname.ifBlank { current.user.userID }, uploaded.url)
        } finally {
            runCatching { file.delete() }
        }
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