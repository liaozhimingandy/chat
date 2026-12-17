package com.aim.feature.calls

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallMade
import androidx.compose.material.icons.rounded.CallReceived
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.aim.core.common.AimFormat
import com.aim.core.design.components.AimAvatar
import com.aim.core.design.components.AimEmptyState
import com.aim.core.model.CallHistoryEntry

@Composable
fun CallHistoryScreen(
    onCallBack: (peerID: String, video: Boolean) -> Unit,
    onBack: (() -> Unit)? = null,
    viewModel: CallViewModel = hiltViewModel(),
) {
    val s by viewModel.state.collectAsState()
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) {
                androidx.compose.material3.IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                }
            }
            Column(Modifier.weight(1f).padding(horizontal = if (onBack != null) 0.dp else 8.dp)) {
                Text("通话", style = MaterialTheme.typography.headlineMedium)
                Text("最近 ${s.history.size} 条本地通话记录 · 按账号保存在本机 DataStore", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (s.history.isEmpty()) {
            AimEmptyState("暂无通话记录", "语音/视频通话结束后会记录在这里（按账号保存在本机）", Icons.Rounded.Call)
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                itemsIndexed(s.history, key = { _, e -> "${e.callID}_${e.startedAt}" }) { _, e ->
                    HistoryRow(e) {
                        if (!e.groupCall && e.peerID.isNotBlank()) onCallBack(e.peerID, e.video)
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryRow(e: CallHistoryEntry, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = !e.groupCall && e.peerID.isNotBlank(), onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (e.groupCall) {
            com.aim.core.design.components.AimGroupAvatar(listOf(e.groupName.ifBlank { "群" }), size = 44.dp)
        } else {
            AimAvatar(e.peerName.ifBlank { e.peerID }, null, size = 44.dp)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            val title = if (e.groupCall) e.groupName.ifBlank { e.groupID } else e.peerName.ifBlank { e.peerID }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (e.groupCall) Icon(Icons.Rounded.Groups, null, modifier = Modifier.size(15.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                else Icon(if (e.outgoing) Icons.Rounded.CallMade else Icons.Rounded.CallReceived, null, modifier = Modifier.size(15.dp), tint = if (e.status == "missed") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(4.dp))
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
            val statusText = when (e.status) {
                "completed" -> if (e.durationSeconds > 0) "已接通 · ${AimFormat.duration(e.durationSeconds)}" else if (e.outgoing) "已取消" else "未接听"
                "cancelled" -> "已取消"
                "missed" -> "未接听"
                else -> e.status
            }
            Text(
                statusText + " · " + AimFormat.fullTime(e.startedAt) + if (e.video) " · 视频" else " · 语音",
                style = MaterialTheme.typography.bodySmall, color = if (e.status == "missed") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(if (e.video) Icons.Rounded.Videocam else Icons.Rounded.Call, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
    }
}