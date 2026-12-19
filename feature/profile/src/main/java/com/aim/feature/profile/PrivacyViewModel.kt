package com.aim.feature.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aim.core.model.AimUser
import com.aim.core.sdk.AimSdkManager
import com.aim.core.sdk.ContactRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class PrivacyUiState(
    val loading: Boolean = false,
    val blacklist: List<AimUser> = emptyList(),
    val busy: Boolean = false,
    val notice: String? = null,
    val error: String? = null,
)

@HiltViewModel
class PrivacyViewModel @Inject constructor(
    private val contacts: ContactRepository,
    private val sdk: AimSdkManager,
) : ViewModel() {
    private val notice = MutableStateFlow<String?>(null)
    private val error = MutableStateFlow<String?>(null)
    private val busy = MutableStateFlow(false)

    val state: StateFlow<PrivacyUiState> = combine(contacts.state, notice, error, busy) { repo, n, e, b ->
        PrivacyUiState(
            loading = repo.loading,
            blacklist = repo.blacklist,
            busy = b,
            notice = n,
            error = e ?: repo.error,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), PrivacyUiState())

    init {
        viewModelScope.launch { contacts.refresh() }
    }

    fun clearMessage() { notice.value = null; error.value = null }

    fun refresh() {
        viewModelScope.launch {
            notice.value = null; error.value = null
            contacts.refresh()
        }
    }

    private fun runOp(success: String, block: suspend () -> Result<Unit>) {
        viewModelScope.launch {
            busy.value = true; notice.value = null; error.value = null
            block().onSuccess { notice.value = success }.onFailure { error.value = sdk.mapError(it).message }
            busy.value = false
        }
    }

    fun addBlack(userID: String) {
        val target = userID.trim()
        if (target.isBlank()) {
            error.value = "请输入要屏蔽的用户 ID"
            return
        }
        runOp("已加入黑名单") { contacts.addBlack(target) }
    }

    fun removeBlack(userID: String) {
        runOp("已移出黑名单") { contacts.removeBlack(userID) }
    }
}