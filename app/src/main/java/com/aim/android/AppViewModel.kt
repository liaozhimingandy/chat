package com.aim.android

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aim.core.rtc.CallRepository
import com.aim.core.rtc.CallsState
import com.aim.core.rtc.IncomingCallUi
import com.aim.core.sdk.AuthRepository
import com.aim.core.sdk.ConversationRepository
import com.aim.core.sdk.SessionState
import com.aim.core.storage.SettingsStore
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
    conversations: ConversationRepository,
    settings: SettingsStore,
) : ViewModel() {
    val session: StateFlow<SessionState> = auth.state
    val calls: StateFlow<CallsState> = callRepo.state
    val themeMode: StateFlow<String> = settings.themeMode.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "system")
    val totalUnread: StateFlow<Int> = conversations.state.map { it.totalUnread }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    /** Leave Server Test Mode: tear down real session before returning to Debug entry. */
    fun logoutCurrentSession() { viewModelScope.launch { runCatching { auth.logout() } } }
    fun startSingle(peerID: String, video: Boolean) { viewModelScope.launch { callRepo.startSingle(peerID, video) } }
    fun startGroup(groupID: String, video: Boolean) { viewModelScope.launch { callRepo.startGroup(groupID, emptyList(), video) } }
    fun acceptIncoming(incoming: IncomingCallUi) {
        viewModelScope.launch { if (incoming.groupCall) callRepo.acceptGroup(incoming.callID) else callRepo.acceptSingle(incoming.callID) }
    }
    fun rejectIncoming(incoming: IncomingCallUi) {
        viewModelScope.launch { if (incoming.groupCall) callRepo.rejectGroup(incoming.callID) else callRepo.rejectSingle(incoming.callID) }
    }
}