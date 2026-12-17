package com.aim.feature.discovery

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aim.core.storage.SettingsStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class DiscoveryUiState(
    val order: List<String> = SettingsStore.DEFAULT_DISCOVERY_ORDER,
    val hidden: Set<String> = emptySet(),
)

@HiltViewModel
class DiscoveryViewModel @Inject constructor(
    private val settings: SettingsStore,
) : ViewModel() {
    val state: StateFlow<DiscoveryUiState> = combine(settings.discoveryOrder, settings.discoveryHidden) { order, hidden ->
        DiscoveryUiState(order, hidden)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DiscoveryUiState())

    fun toggleVisible(id: String) {
        val current = state.value.hidden
        viewModelScope.launch { settings.setDiscoveryHidden(if (id in current) current - id else current + id) }
    }

    fun move(id: String, delta: Int) {
        val list = state.value.order.toMutableList()
        val index = list.indexOf(id)
        val target = index + delta
        if (index < 0 || target !in list.indices) return
        val item = list.removeAt(index)
        list.add(target, item)
        viewModelScope.launch { settings.setDiscoveryOrder(list) }
    }
}