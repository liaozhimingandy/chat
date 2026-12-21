package com.aim.feature.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aim.core.design.components.AimSectionCard
import com.aim.core.design.components.AimTopBar
import com.aim.core.storage.SettingsStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 字体大小：对齐微信「我 → 设置 → 通用 → 字体大小」。
 * 只做全局字号缩放（0.85×–1.30×），实时预览，无需重启。
 */
@HiltViewModel
class FontSizeViewModel @Inject constructor(
    private val settings: SettingsStore,
) : ViewModel() {
    val scale: StateFlow<Float> = settings.fontScale.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 1f)
    /** 关怀模式：开启后字号统一放大到 130% */
    val careMode: StateFlow<Boolean> = settings.careMode.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    fun setCareMode(enabled: Boolean) {
        viewModelScope.launch { settings.setCareMode(enabled) }
    }

    fun setScale(value: Float) {
        viewModelScope.launch { settings.setFontScale(value) }
    }
}

@Composable
fun FontSizeScreen(
    onBack: () -> Unit,
    viewModel: FontSizeViewModel = hiltViewModel(),
) {
    val scale by viewModel.scale.collectAsState()
    val careMode by viewModel.careMode.collectAsState()

    Column(Modifier.fillMaxSize()) {
        AimTopBar(title = "字体大小", onBack = onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            AimSectionCard(title = "预览") {
                Text(
                    "今天天气不错，适合出去走走。",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "字号会应用到聊天、通讯录与设置等所有页面。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            AimSectionCard(title = "调整") {
                if (careMode) {
                    Text(
                        "关怀模式已开启，字号固定为 130%。关闭关怀模式后可在此单独调整。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("小", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        "${(scale * 100).toInt()}%",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text("大", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Slider(
                    value = scale,
                    onValueChange = { viewModel.setScale(it) },
                    valueRange = 0.85f..1.3f,
                    steps = 8,
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1f to "标准", 1.1f to "大", 1.2f to "较大", 1.3f to "超大").forEach { (value, label) ->
                        val selected = kotlin.math.abs(scale - value) < 0.005f
                        androidx.compose.material3.OutlinedButton(
                            onClick = { viewModel.setScale(value) },
                            modifier = Modifier.weight(1f),
                            border = androidx.compose.foundation.BorderStroke(
                                1.dp,
                                if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                            ),
                        ) { Text(label, maxLines = 1) }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
