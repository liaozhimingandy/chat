package com.aim.feature.calls

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallMade
import androidx.compose.material.icons.rounded.CallReceived
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.aim.core.common.AimFormat
import com.aim.core.design.components.AimAvatar
import com.aim.core.design.components.AimConfirmDialog
import com.aim.core.design.components.AimEmptyState
import com.aim.core.design.components.AimTopBar
import com.aim.core.model.CallHistoryEntry

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun CallHistoryScreen(
    onBack: () -> Unit,
    onOpenContact: (String) -> Unit,
    onOpenGroup: (String) -> Unit,
    onCallBack: (peerID: String, video: Boolean) -> Unit,
    viewModel: CallViewModel = hiltViewModel(),
) {
    val s by viewModel.state.collectAsState()
    var deleteTarget by remember { mutableStateOf<CallHistoryEntry?>(null) }
    var showClearConfirm by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        AimTopBar(
            title = "通话记录",
            subtitle = "最近 ${s.history.size} 条本机通话记录",
            onBack = onBack,
            actions = {
                if (s.history.isNotEmpty()) {
                    IconButton(onClick = { showClearConfirm = true }) {
                        Icon(Icons.Rounded.DeleteSweep, contentDescription = "清空通话记录")
                    }
                }
            },
        )
        if (s.history.isEmpty()) {
            AimEmptyState("暂无通话记录", "语音和视频通话结束后会记录在这里", Icons.Rounded.Call)
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                itemsIndexed(s.history, key = { _, e -> "${e.callID}_${e.startedAt}" }) { _, e ->
                    HistoryRow(
                        e = e,
                        onClick = {
                            if (e.groupCall && e.groupID.isNotBlank()) onOpenGroup(e.groupID)
                            else if (!e.groupCall && e.peerID.isNotBlank()) onOpenContact(e.peerID)
                        },
                        onVoiceCall = if (!e.groupCall && e.peerID.isNotBlank()) ({ onCallBack(e.peerID, false) }) else null,
                        onVideoCall = if (!e.groupCall && e.peerID.isNotBlank()) ({ onCallBack(e.peerID, true) }) else null,
                        onDelete = { deleteTarget = e },
                    )
                }
            }
        }
    }

    deleteTarget?.let { target ->
        val name = if (target.groupCall) target.groupName.ifBlank { target.groupID } else target.peerName.ifBlank { target.peerID }
        AimConfirmDialog(
            title = "删除通话记录",
            message = "仅删除本机保存的「$name」这条通话记录，不影响其他设备或服务端数据。",
            confirmText = "删除",
            danger = true,
            onConfirm = {
                target.callID.takeIf { it.isNotBlank() }?.let(viewModel::deleteHistory)
                deleteTarget = null
            },
            onDismiss = { deleteTarget = null },
        )
    }
    if (showClearConfirm) {
        AimConfirmDialog(
            title = "清空通话记录",
            message = "仅清空当前账号保存在本机的全部通话记录，不影响其他设备或服务端数据。",
            confirmText = "清空",
            danger = true,
            onConfirm = {
                viewModel.clearHistory()
                showClearConfirm = false
            },
            onDismiss = { showClearConfirm = false },
        )
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun HistoryRow(
    e: CallHistoryEntry,
    onClick: () -> Unit,
    onVoiceCall: (() -> Unit)?,
    onVideoCall: (() -> Unit)?,
    onDelete: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onDelete)
            .padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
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
                style = MaterialTheme.typography.bodySmall,
                color = if (e.status == "missed") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (onVoiceCall != null) {
            IconButton(onClick = onVoiceCall) {
                Icon(Icons.Rounded.Call, contentDescription = "重新发起语音通话", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            }
        }
        if (onVideoCall != null) {
            IconButton(onClick = onVideoCall) {
                Icon(Icons.Rounded.Videocam, contentDescription = "重新发起视频通话", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
            }
        }
        IconButton(onClick = onDelete) {
            Icon(Icons.Rounded.DeleteOutline, contentDescription = "删除这条通话记录", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
        }
    }
}