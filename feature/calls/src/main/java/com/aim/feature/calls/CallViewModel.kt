package com.aim.feature.calls

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aim.core.rtc.CallRepository
import com.aim.core.rtc.CallsState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class CallViewModel @Inject constructor(
    private val repo: CallRepository,
) : ViewModel() {
    val state: StateFlow<CallsState> = repo.state

    private fun launchOp(block: suspend () -> Result<Unit>) {
        viewModelScope.launch {
            block().onFailure { e -> repo.setError(e.message ?: "通话操作失败") }
        }
    }

    fun startSingle(peerID: String, video: Boolean) = launchOp { repo.startSingle(peerID, video) }
    fun acceptSingle(callID: String) = launchOp { repo.acceptSingle(callID) }
    fun rejectSingle(callID: String) = launchOp { repo.rejectSingle(callID) }
    fun cancelSingle(callID: String) = launchOp { repo.cancelSingle(callID) }
    fun endSingle(callID: String) = launchOp { repo.endSingle(callID) }
    fun startGroup(groupID: String, video: Boolean) = launchOp { repo.startGroup(groupID, emptyList(), video) }
    fun acceptGroup(callID: String) = launchOp { repo.acceptGroup(callID) }
    fun rejectGroup(callID: String) = launchOp { repo.rejectGroup(callID) }
    fun joinGroup(callID: String) = launchOp { repo.joinGroup(callID) }
    fun leaveGroup(callID: String) = launchOp { repo.leaveGroup(callID) }
    fun endGroup(callID: String) = launchOp { repo.endGroup(callID) }
    fun invite(callID: String, usersCSV: String) = launchOp { repo.groupInvite(callID, usersCSV.split(",", "，", " ", "\n")) }
    fun removeParticipant(callID: String, userID: String) = launchOp { repo.removeGroupParticipant(callID, userID) }
    fun toggleMic(enabled: Boolean) = launchOp { repo.toggleMicrophone(enabled) }
    fun toggleCamera(enabled: Boolean) = launchOp { repo.toggleCamera(enabled) }
    fun toggleSpeaker(enabled: Boolean) = launchOp { repo.toggleSpeaker(enabled) }
    fun switchCamera() = launchOp { repo.switchCamera() }
    fun refreshParticipants() { viewModelScope.launch { repo.refreshParticipants() } }
    fun deleteHistory(callID: String) {
        viewModelScope.launch { runCatching { repo.deleteHistoryEntry(callID) }.onFailure { repo.setError(it.message ?: "删除通话记录失败") } }
    }
    fun clearHistory() {
        viewModelScope.launch { runCatching { repo.clearHistory() }.onFailure { repo.setError(it.message ?: "清空通话记录失败") } }
    }
    fun clearError() = repo.clearError()
}