package com.aim.feature.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aim.core.model.AimDevice
import com.aim.core.model.QrLoginTarget
import com.aim.core.sdk.AuthRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class DevicesUiState(
    val loading: Boolean = false,
    val devices: List<AimDevice> = emptyList(),
    val error: String? = null,
    val notice: String? = null,
    val busy: Boolean = false,
)

/**
 * 设备管理（服务端 `/auth/devices`）：列出当前账户所有设备，可撤销任意一台或全部退出。
 * 撤销后服务端会撤会话、撤销 Refresh Token 并踢掉对应 WebSocket。
 */
@HiltViewModel
class DevicesViewModel @Inject constructor(
    private val auth: AuthRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(DevicesUiState())
    val state: StateFlow<DevicesUiState> = _state.asStateFlow()

    fun load() {
        if (_state.value.loading) return
        _state.value = _state.value.copy(loading = true, error = null)
        viewModelScope.launch {
            val r = auth.devices()
            _state.value = _state.value.copy(
                loading = false,
                devices = r.getOrDefault(_state.value.devices),
                error = r.exceptionOrNull()?.message,
            )
        }
    }

    fun revoke(deviceId: String) {
        if (_state.value.busy) return
        _state.value = _state.value.copy(busy = true, error = null, notice = null)
        viewModelScope.launch {
            val r = auth.revokeDevice(deviceId)
            if (r.isSuccess) {
                _state.value = _state.value.copy(busy = false, notice = "设备已退出")
                load()
            } else {
                _state.value = _state.value.copy(busy = false, error = r.exceptionOrNull()?.message)
            }
        }
    }

    fun logoutAll() {
        if (_state.value.busy) return
        _state.value = _state.value.copy(busy = true, error = null, notice = null)
        viewModelScope.launch {
            val r = auth.logoutAllDevices()
            _state.value = _state.value.copy(
                busy = false,
                notice = r.getOrNull()?.let { "已退出全部设备（$it 个会话）" },
                error = r.exceptionOrNull()?.message,
            )
        }
    }

    /** 微信式「退出其他设备」：只下线除当前手机外的其它端，本机保持登录。 */
    fun logoutOthers() {
        if (_state.value.busy) return
        _state.value = _state.value.copy(busy = true, error = null, notice = null)
        viewModelScope.launch {
            val r = auth.logoutOtherDevices()
            if (r.isSuccess) {
                _state.value = _state.value.copy(
                    busy = false,
                    notice = "已退出其他设备（${r.getOrDefault(0)} 台）",
                )
                load()
            } else {
                _state.value = _state.value.copy(busy = false, error = r.exceptionOrNull()?.message)
            }
        }
    }

    fun clearMessage() {
        _state.value = _state.value.copy(error = null, notice = null)
    }
}

data class ScanLoginUiState(
    val loading: Boolean = false,
    val target: QrLoginTarget? = null,
    val error: String? = null,
    val confirmed: String? = null,
    val busy: Boolean = false,
)

/**
 * 扫码登录的「确认授权」一步。
 *
 * 扫码只是把二维码交给服务端校验并把状态推进到 SCANNED；
 * 必须由用户在这里明确点「允许登录」，才进入 CONFIRMED，目标设备随后自己轮询领取 Token。
 */
@HiltViewModel
class ScanLoginViewModel @Inject constructor(
    private val auth: AuthRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(ScanLoginUiState())
    val state: StateFlow<ScanLoginUiState> = _state.asStateFlow()

    fun scan(qrContent: String) {
        if (_state.value.loading || _state.value.target != null) return
        _state.value = _state.value.copy(loading = true, error = null)
        viewModelScope.launch {
            val r = auth.scanLoginQr(qrContent)
            _state.value = _state.value.copy(
                loading = false,
                target = r.getOrNull(),
                error = r.exceptionOrNull()?.message,
            )
        }
    }

    fun retry(qrContent: String) {
        if (_state.value.loading || _state.value.busy) return
        _state.value = _state.value.copy(target = null, error = null, confirmed = null)
        scan(qrContent)
    }

    fun confirm(approve: Boolean) {
        val target = _state.value.target ?: return
        if (_state.value.busy) return
        _state.value = _state.value.copy(busy = true, error = null)
        viewModelScope.launch {
            val r = auth.confirmLoginQr(target.qrLoginID, approve)
            _state.value = _state.value.copy(
                busy = false,
                confirmed = r.getOrNull() ?: if (approve) "已允许登录" else "已拒绝登录",
                error = r.exceptionOrNull()?.message,
                target = if (r.isSuccess) null else target,
            )
        }
    }
}
