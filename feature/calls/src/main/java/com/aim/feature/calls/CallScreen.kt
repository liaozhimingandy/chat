package com.aim.feature.calls

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.CallReceived
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import com.aim.core.common.AimFormat
import com.aim.core.design.components.AimAvatar
import com.aim.core.design.components.AimBannerTone
import com.aim.core.design.components.AimConfirmDialog
import com.aim.core.design.components.AimInfoBanner
import com.aim.core.design.components.AimTextField
import com.aim.core.design.theme.AimShapes
import com.aim.core.rtc.ActiveCallUi
import com.aim.core.rtc.CallParticipantUi
import com.aim.core.rtc.IncomingCallUi
import com.aim.core.rtc.LiveVideoTrack
import io.livekit.android.renderer.SurfaceViewRenderer
import io.livekit.android.room.Room
import io.livekit.android.room.track.VideoTrack
import kotlinx.coroutines.delay

@Composable
fun CallScreen(
    onBack: () -> Unit,
    viewModel: CallViewModel = hiltViewModel(),
) {
    val s by viewModel.state.collectAsState()
    val active = s.active
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var showInvite by remember { mutableStateOf(false) }
    var inviteIDs by remember { mutableStateOf("") }
    var removeTarget by remember { mutableStateOf<CallParticipantUi?>(null) }

    LaunchedEffect(active?.callID) {
        if (active != null) {
            while (true) { now = System.currentTimeMillis(); delay(1000) }
        }
    }
    LaunchedEffect(active == null) { if (active == null) onBack() }
    if (active == null) return

    val elapsed = ((now - (active.answeredAt.takeIf { it > 0 } ?: active.startedAt)) / 1000).coerceAtLeast(0)
    val statusLine = when {
        active.connected -> "已接通 · ${AimFormat.duration(elapsed)}"
        active.outgoing -> "正在呼叫${if (active.groupCall) "群成员" else ""}… ${AimFormat.duration(elapsed)}"
        else -> "等待接听…"
    }

    Box(Modifier.fillMaxSize().background(Color(0xFF101418))) {
        Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        active.displayTitle,
                        style = MaterialTheme.typography.headlineSmall,
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        (if (active.groupCall) "群通话 · " else if (active.video) "视频通话 · " else "语音通话 · ") + statusLine,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.78f),
                    )
                    Text(
                        "业务状态：${active.businessStateName.ifBlank { "-" }} · 媒体：${if (active.mediaConnected) "已连接" else "连接中/未连接"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.55f),
                    )
                }
                IconButton(onClick = onBack) { Icon(Icons.Rounded.Close, contentDescription = "最小化/返回", tint = Color.White) }
            }

            if (s.error != null) {
                Spacer(Modifier.height(6.dp))
                AimInfoBanner(s.error ?: "", tone = AimBannerTone.ERROR, actionLabel = "关闭", onAction = viewModel::clearError)
            }

            Spacer(Modifier.height(12.dp))

            if (active.video) {
                VideoCallStage(active, Modifier.fillMaxWidth().weight(1f))
            } else {
                Column(Modifier.fillMaxWidth().weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    AimAvatar(active.peerName.ifBlank { active.peerID }, null, size = 110.dp)
                    Spacer(Modifier.height(14.dp))
                    Text(active.peerName.ifBlank { active.peerID }, color = Color.White, style = MaterialTheme.typography.titleLarge)
                }
            }

            if (active.groupCall) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "参与者 ${active.participants.size}/${active.maxParticipants}（点击非本人成员可尝试移出，由服务端权限校验）",
                    color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelMedium,
                )
                Spacer(Modifier.height(6.dp))
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    modifier = Modifier.fillMaxWidth().height(118.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(active.participants, key = { it.userID + "_" + it.deviceID }) { p ->
                        val track = trackFor(active, p)
                        ParticipantCard(p, video = active.video, track = track, room = active.mediaRoom) {
                            if (!p.isLocal) removeTarget = p
                        }
                    }
                }
            }

            Row(
                Modifier.fillMaxWidth().padding(vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CallControl(Icons.Rounded.VolumeUp, if (active.speakerEnabled) "扬声器开" else "扬声器关", active = active.speakerEnabled) { viewModel.toggleSpeaker(!active.speakerEnabled) }
                CallControl(if (active.localAudioEnabled) Icons.Rounded.Mic else Icons.Rounded.MicOff, if (active.localAudioEnabled) "麦克风开" else "已静音", active = active.localAudioEnabled) { viewModel.toggleMic(!active.localAudioEnabled) }
                if (active.video) {
                    CallControl(if (active.localVideoEnabled) Icons.Rounded.Videocam else Icons.Rounded.VideocamOff, if (active.localVideoEnabled) "摄像头开" else "摄像头关", active = active.localVideoEnabled) { viewModel.toggleCamera(!active.localVideoEnabled) }
                    CallControl(Icons.Rounded.Cameraswitch, "切换镜头", active = false) { viewModel.switchCamera() }
                }
                if (active.groupCall) {
                    CallControl(Icons.Rounded.PersonAdd, "邀请", active = false) { showInvite = true }
                }
                CallControl(
                    Icons.Rounded.CallEnd,
                    if (active.groupCall && !active.outgoing) "离开" else "挂断",
                    active = true, danger = true,
                ) {
                    if (active.groupCall) {
                        if (active.connected) viewModel.leaveGroup(active.callID)
                        else if (active.outgoing) viewModel.endGroup(active.callID)
                        else viewModel.leaveGroup(active.callID)
                    } else {
                        if (active.connected || !active.outgoing) viewModel.endSingle(active.callID) else viewModel.cancelSingle(active.callID)
                    }
                }
            }
        }
    }

    if (showInvite) {
        AlertDialog(
            onDismissRequest = { showInvite = false },
            title = { Text("邀请成员加入群通话") },
            text = { AimTextField(inviteIDs, { inviteIDs = it }, label = "用户 ID（逗号分隔）", placeholder = "u1,u2") },
            confirmButton = { TextButton(enabled = inviteIDs.isNotBlank(), onClick = { viewModel.invite(active.callID, inviteIDs); showInvite = false }) { Text("邀请") } },
            dismissButton = { TextButton(onClick = { showInvite = false }) { Text("取消") } },
            shape = AimShapes.lg,
        )
    }
    removeTarget?.let { p ->
        AimConfirmDialog("移出通话成员", "确定将「${p.userID}」移出群通话？（由服务端校验发起人权限）", "移出", danger = true, onConfirm = { viewModel.removeParticipant(active.callID, p.userID); removeTarget = null }, onDismiss = { removeTarget = null })
    }
}

@Composable
private fun VideoCallStage(active: ActiveCallUi, modifier: Modifier = Modifier) {
    val remote = active.remoteVideoTracks.firstOrNull()
    Box(modifier.background(Color(0xFF0B0F13), AimShapes.lg), contentAlignment = Alignment.Center) {
        if (remote != null) {
            LiveKitVideoSurface(remote.track, active.mediaRoom, Modifier.fillMaxSize(), mirror = false)
            Text(
                "远端 · ${remote.identity}",
                color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.align(Alignment.TopStart).padding(8.dp),
            )
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(16.dp)) {
                AimAvatar(active.peerName.ifBlank { active.peerID }, null, size = 96.dp)
                Spacer(Modifier.height(8.dp))
                Text(
                    if (active.mediaConnected) "等待远端视频轨道…" else "正在连接 LiveKit 媒体…",
                    color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    active.peerName.ifBlank { active.peerID },
                    color = Color.White.copy(alpha = 0.55f), style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        if (active.localVideoTrack != null) {
            Box(
                Modifier.align(Alignment.BottomEnd).padding(10.dp).size(width = 96.dp, height = 136.dp)
                    .clip(RoundedCornerShape(10.dp)).background(Color(0xFF1B2228)),
            ) {
                LiveKitVideoSurface(active.localVideoTrack, active.mediaRoom, Modifier.fillMaxSize(), mirror = true)
                Text(
                    "我", color = Color.White, style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.align(Alignment.BottomStart).padding(4.dp),
                )
            }
        }
    }
}

private fun trackFor(active: ActiveCallUi, p: CallParticipantUi): VideoTrack? {
    if (!active.video) return null
    if (p.isLocal) return active.localVideoTrack
    val remote: LiveVideoTrack? = active.remoteVideoTracks.firstOrNull {
        it.identity == p.identity || (p.identity.isNotBlank() && it.identity == p.identity) || it.identity.startsWith(p.userID)
    }
    return remote?.track
}

@Composable
private fun LiveKitVideoSurface(
    track: VideoTrack?,
    room: Room?,
    modifier: Modifier = Modifier,
    mirror: Boolean = false,
) {
    var renderer by remember { mutableStateOf<SurfaceViewRenderer?>(null) }
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            SurfaceViewRenderer(ctx).also { view ->
                runCatching {
                    view.setMirror(mirror)
                    view.setEnableHardwareScaler(true)
                    room?.initVideoRenderer(view)
                }
                renderer = view
            }
        },
        update = { view ->
            runCatching { view.setMirror(mirror) }
        },
    )
    DisposableEffect(track, renderer) {
        val r = renderer
        if (track != null && r != null) runCatching { track.addRenderer(r) }
        onDispose { if (track != null && r != null) runCatching { track.removeRenderer(r) } }
    }
    DisposableEffect(Unit) {
        onDispose {
            runCatching { renderer?.release() }
            renderer = null
        }
    }
}

@Composable
private fun ParticipantCard(p: CallParticipantUi, video: Boolean, track: VideoTrack?, room: Room?, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Color(0xFF1B2228),
        modifier = Modifier.fillMaxWidth().height(118.dp).clickable(enabled = !p.isLocal, onClick = onClick),
    ) {
        Box(Modifier.fillMaxSize()) {
            if (video && track != null) {
                LiveKitVideoSurface(track, room, Modifier.fillMaxSize(), mirror = p.isLocal)
            } else {
                Column(Modifier.fillMaxSize().padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    AimAvatar(p.userID, null, size = 46.dp)
                    if (video) Text("等待视频…", color = Color.White.copy(alpha = 0.5f), style = MaterialTheme.typography.labelSmall, fontSize = 10.sp)
                }
            }
            Text(
                (if (p.isLocal) "我" else p.userID) + if (p.stateName.isNotBlank()) " · ${p.stateName}" else "",
                color = Color.White, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomStart).padding(6.dp),
            )
        }
    }
}

@Composable
private fun CallControl(icon: ImageVector, label: String, active: Boolean, danger: Boolean = false, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(
            shape = CircleShape,
            color = when { danger -> Color(0xFFE53935); active -> Color.White; else -> Color.White.copy(alpha = 0.16f) },
            modifier = Modifier.size(54.dp).clickable(onClick = onClick),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = label, tint = if (active && !danger) Color(0xFF101418) else Color.White, modifier = Modifier.size(24.dp))
            }
        }
        Spacer(Modifier.height(5.dp))
        Text(label, color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelSmall, fontSize = 10.sp)
    }
}

/** 全屏来电提醒覆盖层：应用根页面在任意界面都能看到来电，并允许接听/拒绝。 */
@Composable
fun IncomingCallOverlay(
    incoming: IncomingCallUi,
    onAccept: () -> Unit,
    onReject: () -> Unit,
) {
    Box(Modifier.fillMaxSize().background(Color(0xFF0E1318)), contentAlignment = Alignment.Center) {
        Column(Modifier.fillMaxSize().statusBarsPadding().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            AimAvatar(incoming.peerName.ifBlank { incoming.peerID }, null, size = 110.dp)
            Spacer(Modifier.height(16.dp))
            Text(incoming.peerName.ifBlank { incoming.peerID }, color = Color.White, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(
                if (incoming.groupCall) "邀请你加入群${if (incoming.video) "视频" else "语音"}通话" else "邀请你进行${if (incoming.video) "视频" else "语音"}通话",
                color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "来电方 ${incoming.peerID.ifBlank { "-" }} · 状态 ${incoming.businessStateName.ifBlank { "-" }}",
                color = Color.White.copy(alpha = 0.55f), style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(48.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                CallControl(Icons.Rounded.CallEnd, "拒绝", active = true, danger = true, onClick = onReject)
                CallControl(Icons.Rounded.CallReceived, if (incoming.video) "接听视频" else "接听", active = true, onClick = onAccept)
            }
        }
    }
}