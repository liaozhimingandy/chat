package com.aim.feature.calls

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.CallReceived
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.FlipCameraAndroid
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import com.aim.core.design.components.AimAvatar
import com.aim.core.design.components.AimBannerTone
import com.aim.core.design.components.AimConfirmDialog
import com.aim.core.design.components.AimInfoBanner
import com.aim.core.design.components.AimTextField
import com.aim.core.design.theme.AimColor
import com.aim.core.design.theme.AimShapes
import com.aim.core.rtc.ActiveCallUi
import com.aim.core.rtc.CallParticipantUi
import com.aim.core.rtc.CallPhase
import com.aim.core.rtc.CallStateRules
import com.aim.core.rtc.IncomingCallUi
import com.aim.core.rtc.LiveVideoTrack
import io.livekit.android.renderer.TextureViewRenderer
import io.livekit.android.room.Room
import io.livekit.android.room.track.VideoTrack
import kotlinx.coroutines.delay
import livekit.org.webrtc.RendererCommon
import kotlin.math.roundToInt

/**
 * CONNECTING 阶段的文案：媒体已经进房、但房间里还没有其他参与者时，说明本地链路是通的，
 * 只是在等对方（或群成员）加入。现场很容易把“正在连接…”误读成网络没通，所以区分开。
 */
private fun connectingText(active: ActiveCallUi): String = when {
    active.mediaConnected && active.groupCall -> "已进入通话，等待成员加入…"
    active.mediaConnected -> "已进入通话，等待对方接听…"
    else -> "正在连接…"
}

/** 结束态文案：振铃超时属于“无人接听”，不是网络异常。 */
private fun endText(active: ActiveCallUi): String {
    val reason = active.endReason.lowercase()
    val elapsed = if (active.connectedMonoBase > 0L) {
        CallStateRules.elapsedSeconds(SystemClock.elapsedRealtime(), active.connectedMonoBase)
    } else active.finalDurationSeconds
    return when {
        elapsed > 0 -> "通话已结束 · ${CallStateRules.formatDuration(elapsed)}"
        reason.contains("timeout") -> "无人接听"
        reason.isBlank() -> "通话已结束"
        else -> "通话已结束"
    }
}

@Composable
fun CallScreen(
    onBack: () -> Unit,
    viewModel: CallViewModel = hiltViewModel(),
) {
    val s by viewModel.state.collectAsState()
    val active = s.active
    var nowElapsed by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    var showInvite by remember { mutableStateOf(false) }
    var inviteIDs by remember { mutableStateOf("") }

    LaunchedEffect(active?.callID, active?.phase) {
        if (active != null && active.phase == CallPhase.CONNECTED) {
            while (true) {
                nowElapsed = SystemClock.elapsedRealtime()
                delay(500)
            }
        }
    }
    LaunchedEffect(active == null) { if (active == null) onBack() }
    if (active == null) return

    val elapsed = if (active.phase == CallPhase.CONNECTED) {
        CallStateRules.elapsedSeconds(nowElapsed, active.connectedMonoBase)
    } else active.finalDurationSeconds

    val statusText = when (active.phase) {
        CallPhase.OUTGOING -> if (active.groupCall) "正在发起群通话…" else "正在呼叫…"
        CallPhase.INCOMING, CallPhase.RINGING -> "来电"
        CallPhase.CONNECTING -> connectingText(active)
        CallPhase.CONNECTED -> CallStateRules.formatDuration(elapsed)
        CallPhase.RECONNECTING -> "网络重连中…"
        CallPhase.ENDING -> "正在结束…"
        CallPhase.ENDED, CallPhase.FAILED -> endText(active)
        CallPhase.IDLE -> ""
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(AimColor.CallBackground)) {
        // 横竖屏自适应：以实际可用尺寸判断，分屏/小窗场景同样生效。
        val landscape = maxWidth > maxHeight
        if (active.video) {
            if (active.groupCall) {
                GroupVideoStage(active, Modifier.fillMaxSize())
            } else {
                VideoCallStage(active, modifier = Modifier.fillMaxSize())
            }
        } else if (active.groupCall) {
            GroupVoiceStage(active, modifier = Modifier.fillMaxSize())
        } else {
            VoiceCallStage(active, modifier = Modifier.fillMaxSize())
        }

        // Top bar: only peer name and necessary call status/timer.
        Column(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .padding(horizontal = 16.dp, vertical = if (landscape) 4.dp else 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.IconButton(onClick = onBack) {
                    Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "最小化", tint = Color.White)
                }
                if (landscape) {
                    // 横屏空间以横向为主：昵称与状态并排，压缩高度给画面。
                    Row(
                        Modifier.weight(1f),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            active.displayTitle,
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            statusText,
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.82f),
                            maxLines = 1,
                        )
                    }
                } else {
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            active.displayTitle,
                            style = MaterialTheme.typography.titleLarge,
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            statusText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.82f),
                        )
                    }
                }
                Spacer(Modifier.width(48.dp))
            }
            if (s.error != null && !active.phase.isTerminal) {
                Spacer(Modifier.height(6.dp))
                AimInfoBanner(s.error ?: "", tone = AimBannerTone.ERROR, actionLabel = "关闭", onAction = viewModel::clearError)
            }
        }

        // Bottom controls: only core call actions; hidden once the call reaches a terminal state.
        if (!active.phase.isTerminal) {
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                    .padding(vertical = if (landscape) 6.dp else 14.dp, horizontal = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (active.groupCall) {
                    Text(
                        "参与者 ${active.participants.size}/${active.maxParticipants}",
                        color = Color.White.copy(alpha = 0.65f),
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CallControl(
                        if (active.localAudioEnabled) Icons.Rounded.Mic else Icons.Rounded.MicOff,
                        if (active.localAudioEnabled) "麦克风" else "已静音",
                        active = active.localAudioEnabled,
                        compact = landscape,
                    ) { viewModel.toggleMic(!active.localAudioEnabled) }

                    if (active.video) {
                        CallControl(
                            if (active.localVideoEnabled) Icons.Rounded.Videocam else Icons.Rounded.VideocamOff,
                            if (active.localVideoEnabled) "摄像头" else "已关闭",
                            active = active.localVideoEnabled,
                            compact = landscape,
                        ) { viewModel.toggleCamera(!active.localVideoEnabled) }
                        if (!active.groupCall) {
                            CallControl(Icons.Rounded.Cameraswitch, "翻转", active = false, compact = landscape) { viewModel.switchCamera() }
                        }
                    }

                    CallControl(
                        if (active.speakerEnabled) Icons.Rounded.VolumeUp else Icons.Rounded.VolumeOff,
                        if (active.speakerEnabled) "扬声器" else "听筒",
                        active = active.speakerEnabled,
                        compact = landscape,
                    ) { viewModel.toggleSpeaker(!active.speakerEnabled) }

                    if (active.groupCall) {
                        CallControl(Icons.Rounded.PersonAdd, "邀请", active = false, compact = landscape) { showInvite = true }
                    }

                    CallControl(
                        Icons.Rounded.CallEnd,
                        if (active.groupCall && active.accepted) "离开" else "挂断",
                        active = true, danger = true, compact = landscape,
                    ) {
                        if (active.groupCall) {
                            if (active.outgoing && active.phase == CallPhase.OUTGOING) viewModel.endGroup(active.callID)
                            else viewModel.leaveGroup(active.callID)
                        } else {
                            if (active.phase == CallPhase.OUTGOING && !active.accepted) viewModel.cancelSingle(active.callID)
                            else viewModel.endSingle(active.callID)
                        }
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
            confirmButton = {
                TextButton(enabled = inviteIDs.isNotBlank(), onClick = {
                    viewModel.invite(active.callID, inviteIDs); showInvite = false
                }) { Text("邀请") }
            },
            dismissButton = { TextButton(onClick = { showInvite = false }) { Text("取消") } },
            shape = AimShapes.lg,
        )
    }
    }

@Composable
private fun VoiceCallStage(active: ActiveCallUi, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        AimAvatar(active.peerName.ifBlank { active.peerID }, null, size = 112.dp)
        Spacer(Modifier.height(14.dp))
        Text(
            active.peerName.ifBlank { active.peerID },
            color = Color.White,
            style = MaterialTheme.typography.titleLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun VideoCallStage(
    active: ActiveCallUi,
    modifier: Modifier = Modifier,
) {
    val remote = active.remoteVideoTracks.firstOrNull()
    val localTrack = if (active.localVideoEnabled) active.localVideoTrack else null
    // 大小画面互换：false = 对方主画面 + 我方小窗；true = 我方主画面 + 对方小窗。
    var swapped by rememberSaveable(active.callID) { mutableStateOf(false) }
    LaunchedEffect(localTrack == null) { if (localTrack == null) swapped = false }

    BoxWithConstraints(modifier.background(AimColor.CallBackground)) {
        val density = LocalDensity.current
        val landscape = maxWidth > maxHeight
        val bigIsLocal = swapped && localTrack != null
        val bigTrack = if (bigIsLocal) localTrack else remote?.track
        val smallTrack = if (bigIsLocal) remote?.track else localTrack
        val smallIsLocal = !bigIsLocal
        val peerName = active.peerName.ifBlank { active.peerID }
        val canSwap = remote != null && localTrack != null

        if (bigTrack != null) {
            LiveKitVideoSurface(
                bigTrack,
                active.mediaRoom,
                Modifier.fillMaxSize(),
                mirror = bigIsLocal,
            )
        } else {
            Column(
                Modifier.fillMaxSize().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                AimAvatar(peerName, null, size = if (landscape) 88.dp else 104.dp)
                Spacer(Modifier.height(10.dp))
                Text(
                    peerName,
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    when (active.phase) {
                        CallPhase.CONNECTED -> "对方未开启摄像头"
                        CallPhase.RECONNECTING -> "网络重连中…"
                        CallPhase.OUTGOING -> if (active.groupCall) "正在发起群通话…" else "正在呼叫…"
                        CallPhase.INCOMING, CallPhase.RINGING -> "来电"
                        CallPhase.CONNECTING -> connectingText(active)
                        CallPhase.ENDING -> "正在结束…"
                        CallPhase.ENDED, CallPhase.FAILED -> endText(active)
                        CallPhase.IDLE -> "通话已结束"
                    },
                    color = Color.White.copy(alpha = 0.65f),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        // 悬浮小窗：竖屏偏窄高、横屏按可用高度收缩，避开顶部信息与底部控制区；可拖动、点击互换。
        if (!active.phase.isTerminal && (remote != null || localTrack != null)) {
            val previewHeight = if (landscape) {
                (maxHeight * 0.46f).coerceIn(88.dp, 152.dp)
            } else {
                (maxWidth * 0.40f).coerceIn(112.dp, 170.dp)
            }
            val previewWidth = previewHeight * 0.70f
            val edge = 12.dp
            val topReserve = if (landscape) 56.dp else 92.dp
            val bottomReserve = if (landscape) 88.dp else 158.dp
            val maxWidthPx = with(density) { maxWidth.toPx() }
            val maxHeightPx = with(density) { maxHeight.toPx() }
            val previewWPx = with(density) { previewWidth.toPx() }
            val previewHPx = with(density) { previewHeight.toPx() }
            val edgePx = with(density) { edge.toPx() }
            val topPx = with(density) { topReserve.toPx() }
            val bottomPx = with(density) { bottomReserve.toPx() }
            val travelX = (maxWidthPx - previewWPx - edgePx * 2).coerceAtLeast(0f)
            val travelY = (maxHeightPx - previewHPx - bottomPx - topPx - edgePx).coerceAtLeast(0f)
            var drag by remember(active.callID) { mutableStateOf(Offset.Zero) }
            val offsetX = drag.x.coerceIn(-travelX, 0f)
            val offsetY = drag.y.coerceIn(-travelY, 0f)

            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = edge, bottom = bottomReserve)
                    .offset { IntOffset(offsetX.roundToInt(), offsetY.roundToInt()) }
                    .size(width = previewWidth, height = previewHeight)
                    .clip(RoundedCornerShape(12.dp))
                    .background(AimColor.CallSurface)
                    .clickable(
                        enabled = canSwap,
                        onClickLabel = if (canSwap) "切换大小画面" else null,
                        onClick = { swapped = !swapped },
                    )
                    .pointerInput(active.callID, landscape) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            drag = Offset(
                                x = (drag.x + dragAmount.x).coerceIn(-travelX, 0f),
                                y = (drag.y + dragAmount.y).coerceIn(-travelY, 0f),
                            )
                        }
                    },
            ) {
                if (smallTrack != null) {
                    LiveKitVideoSurface(
                        smallTrack,
                        active.mediaRoom,
                        Modifier.fillMaxSize(),
                        mirror = smallIsLocal,
                    )
                } else {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            AimAvatar(if (smallIsLocal) "我" else peerName, null, size = if (landscape) 32.dp else 40.dp)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                if (smallIsLocal) "摄像头已关" else "未开启摄像头",
                                color = Color.White.copy(alpha = 0.8f),
                                style = MaterialTheme.typography.labelSmall,
                                fontSize = 10.sp,
                            )
                        }
                    }
                }
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.42f))
                        .padding(horizontal = 6.dp, vertical = 3.dp),
                ) {
                    Text(
                        if (smallIsLocal) "我" else peerName,
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (canSwap) {
                    Box(
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(4.dp)
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.45f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Rounded.FlipCameraAndroid,
                            contentDescription = "切换大小画面",
                            tint = Color.White,
                            modifier = Modifier.size(13.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GroupVoiceStage(active: ActiveCallUi, modifier: Modifier = Modifier) {
    val participants = active.participants.ifEmpty {
        listOf(CallParticipantUi(userID = "我", isLocal = true))
    }
    BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        val landscape = maxWidth > maxHeight
        val availableHeight = maxHeight - if (landscape) 140.dp else 190.dp
        val cols = when {
            participants.size <= 1 -> 1
            landscape && participants.size <= 6 -> 3
            landscape -> 4
            participants.size <= 4 -> 2
            else -> 3
        }
        val rows = ((participants.size + cols - 1) / cols).coerceAtLeast(1)
        val spacing = 10.dp
        val tileHeight = with(density) {
            ((availableHeight - spacing * (rows - 1)) / rows).toPx().coerceIn(110.dp.toPx(), 180.dp.toPx()).toDp()
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(cols),
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    top = if (landscape) 62.dp else 86.dp,
                    bottom = if (landscape) 92.dp else 150.dp,
                    start = 14.dp,
                    end = 14.dp,
                ),
            horizontalArrangement = Arrangement.spacedBy(spacing),
            verticalArrangement = Arrangement.spacedBy(spacing),
        ) {
            // key 里带下标：服务端偶尔会下发 userID/deviceID/identity 都为空的占位参与者，
            // 只用字段拼接会得到重复的 "__" 并让 LazyVerticalGrid 崩溃。
            itemsIndexed(participants, key = { index, p -> "$index|${p.userID}|${p.deviceID}|${p.identity}" }) { _, p ->
                val speaking = p.isSpeaking(active)
                SurfaceCard(
                    p = p,
                    track = null,
                    room = active.mediaRoom,
                    localVideoEnabled = false,
                    height = tileHeight,
                    speaking = speaking,
                    videoTile = false,
                )
            }
        }
    }
}

@Composable
private fun GroupVideoStage(active: ActiveCallUi, modifier: Modifier = Modifier) {
    val participants = active.participants.ifEmpty {
        listOf(CallParticipantUi(userID = "我", isLocal = true)) +
            active.remoteVideoTracks.map { CallParticipantUi(userID = it.identity.ifBlank { "成员" }, identity = it.identity) }
    }
    BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        val landscape = maxWidth > maxHeight
        val cols = when {
            participants.size <= 1 -> 1
            landscape && participants.size <= 6 -> 3
            landscape -> 4
            participants.size <= 4 -> 2
            else -> 3
        }
        val rows = ((participants.size + cols - 1) / cols).coerceAtLeast(1)
        val spacing = 6.dp
        val available = maxHeight - if (landscape) 154.dp else 196.dp
        val cardHeight = with(density) {
            ((available - spacing * (rows - 1)) / rows).toPx().coerceIn(110.dp.toPx(), 300.dp.toPx()).toDp()
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(cols),
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    top = if (landscape) 62.dp else 86.dp,
                    bottom = if (landscape) 88.dp else 110.dp,
                    start = 8.dp,
                    end = 8.dp,
                ),
            horizontalArrangement = Arrangement.spacedBy(spacing),
            verticalArrangement = Arrangement.spacedBy(spacing),
        ) {
            itemsIndexed(participants, key = { index, p -> "$index|${p.userID}|${p.deviceID}|${p.identity}" }) { _, p ->
                val track = trackFor(active, p)
                SurfaceCard(
                    p = p,
                    track = track,
                    room = active.mediaRoom,
                    localVideoEnabled = active.localVideoEnabled,
                    height = cardHeight,
                    speaking = p.isSpeaking(active),
                    videoTile = true,
                )
            }
        }
    }
}

private fun CallParticipantUi.isSpeaking(active: ActiveCallUi): Boolean {
    if (active.speakingIdentities.isEmpty()) return false
    return (identity.isNotBlank() && identity in active.speakingIdentities) || userID in active.speakingIdentities
}

private fun participantStateLabel(stateName: String): String {
    val s = stateName.trim()
    if (s.isBlank()) return ""
    return when (s.lowercase()) {
        "joined", "connected", "in_call", "incall" -> "已加入"
        "invited", "inviting", "ringing" -> "已邀请"
        "rejected", "declined" -> "已拒绝"
        "left", "leaved" -> "已离开"
        "missed", "timeout" -> "未接听"
        else -> s
    }
}

@Composable
private fun SurfaceCard(
    p: CallParticipantUi,
    track: VideoTrack?,
    room: Room?,
    localVideoEnabled: Boolean,
    height: androidx.compose.ui.unit.Dp,
    speaking: Boolean,
    videoTile: Boolean,
) {
    val borderColor = if (speaking) AimColor.CallSuccess else Color.Transparent
    val stateLabel = participantStateLabel(p.stateName)
    Box(
        Modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(14.dp))
            .background(AimColor.CallSurface)
            .then(
                if (speaking) Modifier.background(AimColor.CallSuccess.copy(alpha = 0.14f)) else Modifier,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (track != null) {
            LiveKitVideoSurface(track, room, Modifier.fillMaxSize(), mirror = p.isLocal)
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                AimAvatar(p.displayName, p.faceURL, size = if (videoTile) 54.dp else 46.dp)
                if (videoTile) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        when {
                            p.isLocal && !localVideoEnabled -> "摄像头已关"
                            p.isLocal -> "连接中…"
                            else -> "等待视频…"
                        },
                        color = Color.White.copy(alpha = 0.55f),
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        }
        if (speaking) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(6.dp).size(8.dp).clip(CircleShape).background(AimColor.CallSuccess),
            )
        }
        Column(
            Modifier.align(Alignment.BottomStart).padding(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (speaking) {
                    Text("正在发言", color = AimColor.CallSuccess, style = MaterialTheme.typography.labelSmall, fontSize = 9.sp)
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    p.displayName,
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (stateLabel.isNotBlank() && !p.isLocal) {
                Text(stateLabel, color = Color.White.copy(alpha = 0.65f), style = MaterialTheme.typography.labelSmall, fontSize = 9.sp)
            }
        }
        if (speaking) {
            // Lightweight visual ring without affecting measurement.
            Box(
                Modifier.matchParentSize().clip(RoundedCornerShape(14.dp)).background(Color.Transparent),
            )
        }
    }
}

private fun trackFor(active: ActiveCallUi, p: CallParticipantUi): VideoTrack? {
    if (!active.video) return null
    if (p.isLocal) return if (active.localVideoEnabled) active.localVideoTrack else null
    val remote: LiveVideoTrack? = active.remoteVideoTracks.firstOrNull {
        it.identity == p.identity || it.identity.startsWith(p.userID)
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
    // TextureView（而不是 SurfaceView）渲染：SurfaceView 独立成层，无法被 Compose 的圆角裁剪/叠放约束，
    // 拖动小窗、大小画面互换、横竖屏切换时会出现穿透与错位；TextureView 参与 View 层级绘制，表现稳定。
    var renderer by remember { mutableStateOf<TextureViewRenderer?>(null) }
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            TextureViewRenderer(ctx).also { view ->
                runCatching { view.setMirror(mirror) }
                runCatching { view.setEnableHardwareScaler(true) }
                runCatching { view.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL) }
                renderer = view
            }
        },
        update = { view ->
            runCatching { view.setMirror(mirror) }
            runCatching { view.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL) }
        },
    )
    // Initialize the renderer against the current LiveKit Room's EglBase before binding a track.
    DisposableEffect(room, renderer) {
        val r = renderer
        if (room != null && r != null) runCatching { room.initVideoRenderer(r) }
        onDispose { }
    }
    // Bind/unbind when the subscribed VideoTrack changes (reconnect / track recovery / camera toggle).
    DisposableEffect(track, renderer) {
        val r = renderer
        if (track != null && r != null) runCatching { track.addRenderer(r) }
        onDispose {
            if (track != null && r != null) runCatching { track.removeRenderer(r) }
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            val r = renderer
            runCatching { r?.release() }
            renderer = null
        }
    }
}

@Composable
private fun CallControl(
    icon: ImageVector,
    label: String,
    active: Boolean,
    danger: Boolean = false,
    compact: Boolean = false,
    onClick: () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        androidx.compose.material3.Surface(
            shape = CircleShape,
            color = when {
                danger -> AimColor.CallDanger
                active -> Color.White
                else -> Color.White.copy(alpha = 0.18f)
            },
            modifier = Modifier.size(if (compact) 46.dp else 54.dp).clickable(onClick = onClick),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    icon, contentDescription = label,
                    tint = if (active && !danger) AimColor.CallIconOnActive else Color.White,
                    modifier = Modifier.size(if (compact) 21.dp else 24.dp),
                )
            }
        }
        Spacer(Modifier.height(if (compact) 3.dp else 5.dp))
        Text(label, color = Color.White.copy(alpha = 0.82f), style = MaterialTheme.typography.labelSmall, fontSize = if (compact) 9.sp else 10.sp)
    }
}

/** Full-screen incoming call overlay; shows only peer identity and call type/actions. */
@Composable
fun IncomingCallOverlay(
    incoming: IncomingCallUi,
    onAccept: () -> Unit,
    onReject: () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize().background(AimColor.CallBackgroundAlt), contentAlignment = Alignment.Center) {
        val landscape = maxWidth > maxHeight
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .padding(if (landscape) 16.dp else 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            AimAvatar(incoming.peerName.ifBlank { incoming.peerID }, null, size = if (landscape) 84.dp else 112.dp)
            Spacer(Modifier.height(if (landscape) 10.dp else 16.dp))
            Text(
                incoming.peerName.ifBlank { incoming.peerID },
                color = Color.White,
                style = if (landscape) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.headlineMedium,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                if (incoming.groupCall) {
                    "邀请你加入群${if (incoming.video) "视频" else "语音"}通话"
                } else {
                    if (incoming.video) "视频来电" else "语音来电"
                },
                color = Color.White.copy(alpha = 0.8f),
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.height(if (landscape) 24.dp else 56.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                CallControl(Icons.Rounded.CallEnd, "拒绝", active = true, danger = true, onClick = onReject)
                CallControl(Icons.Rounded.CallReceived, "接听", active = true, onClick = onAccept)
            }
        }
    }
}

/**
 * In-app floating call window shown above the navigation host when the call is minimized/active on
 * another route. It is NOT a system overlay window and requires no special permission. It never
 * owns call lifecycle: tapping restores the full call screen, hang-up uses the same repository path.
 */
@Composable
fun FloatingCallWindow(
    active: ActiveCallUi,
    onRestore: () -> Unit,
    onHangup: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var nowElapsed by remember(active.callID) { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(active.callID, active.phase) {
        if (active.phase == CallPhase.CONNECTED || active.phase == CallPhase.RECONNECTING) {
            while (true) {
                nowElapsed = SystemClock.elapsedRealtime()
                delay(500)
            }
        }
    }
    val elapsed = if (active.connectedMonoBase > 0L) {
        CallStateRules.elapsedSeconds(nowElapsed, active.connectedMonoBase)
    } else active.finalDurationSeconds
    val timer = CallStateRules.formatDuration(elapsed)
    val statusLine = when (active.phase) {
        CallPhase.OUTGOING -> if (active.groupCall) "发起群通话…" else "正在呼叫…"
        CallPhase.INCOMING, CallPhase.RINGING -> "来电"
        CallPhase.CONNECTING -> connectingText(active)
        CallPhase.CONNECTED -> timer
        CallPhase.RECONNECTING -> "重连中…"
        CallPhase.ENDING -> "正在结束…"
        CallPhase.ENDED, CallPhase.FAILED -> "已结束"
        CallPhase.IDLE -> ""
    }
    val title = active.displayTitle

    BoxWithConstraints(modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val isVideo = active.video
        val w = if (isVideo) 112.dp else 178.dp
        val h = if (isVideo) 168.dp else 66.dp
        val wPx = with(density) { w.toPx() }
        val hPx = with(density) { h.toPx() }
        val margin = with(density) { 12.dp.toPx() }
        // Keep clear of the bottom navigation bar (about 80dp + system nav inset).
        val bottomSafe = with(density) { 92.dp.toPx() }
        val topSafe = with(density) { 76.dp.toPx() }
        val maxX = (constraints.maxWidth - wPx - margin).coerceAtLeast(0f)
        val maxY = (constraints.maxHeight - hPx - bottomSafe).coerceAtLeast(topSafe)
        var offset by remember(active.callID) { mutableStateOf<Offset?>(null) }
        // 旋转/分屏后可用区域会变，落点需要重新夹紧，避免小窗被挤出屏幕。
        val rawPosition = offset ?: Offset(maxX, maxY)
        val position = Offset(
            rawPosition.x.coerceIn(0f, maxX),
            rawPosition.y.coerceIn(topSafe, maxY.coerceAtLeast(topSafe)),
        )
        val shape = RoundedCornerShape(if (isVideo) 14.dp else 33.dp)

        Box(
            modifier = Modifier
                .offset { IntOffset(position.x.roundToInt(), position.y.roundToInt()) }
                .size(width = w, height = h)
                .clip(shape)
                .background(AimColor.CallOverlay)
                .pointerInput(active.callID, maxX, maxY) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        val cur = offset ?: position
                        offset = Offset(
                            x = (cur.x + dragAmount.x).coerceIn(0f, maxX),
                            y = (cur.y + dragAmount.y).coerceIn(topSafe, maxY),
                        )
                    }
                }
                .clickable(onClick = onRestore),
            contentAlignment = Alignment.Center,
        ) {
            if (isVideo) {
                val remote = active.remoteVideoTracks.firstOrNull()
                if (remote != null) {
                    LiveKitVideoSurface(remote.track, active.mediaRoom, Modifier.fillMaxSize(), mirror = false)
                } else {
                    Box(Modifier.fillMaxSize().background(AimColor.CallSurface), contentAlignment = Alignment.Center) {
                        AimAvatar(title, null, size = 46.dp)
                    }
                }
                Column(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.46f))
                        .padding(horizontal = 7.dp, vertical = 5.dp),
                ) {
                    Text(title, color = Color.White, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (active.phase == CallPhase.CONNECTED) {
                            Box(Modifier.size(6.dp).clip(CircleShape).background(AimColor.CallSuccess))
                            Spacer(Modifier.width(4.dp))
                        }
                        Text(statusLine, color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelSmall, fontSize = 10.sp)
                    }
                }
                SmallHangupButton(
                    onClick = onHangup,
                    modifier = Modifier.align(Alignment.TopEnd).padding(5.dp),
                )
                Icon(
                    Icons.Rounded.OpenInFull,
                    contentDescription = "恢复通话",
                    tint = Color.White.copy(alpha = 0.85f),
                    modifier = Modifier.align(Alignment.TopStart).padding(6.dp).size(14.dp),
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxSize().padding(start = 8.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AimAvatar(title, null, size = 40.dp)
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(title, color = Color.White, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (active.phase == CallPhase.CONNECTED) {
                                Box(Modifier.size(6.dp).clip(CircleShape).background(AimColor.CallSuccess))
                                Spacer(Modifier.width(4.dp))
                            }
                            Text(statusLine, color = Color.White.copy(alpha = 0.82f), style = MaterialTheme.typography.labelSmall, fontSize = 10.sp)
                            Spacer(Modifier.width(3.dp))
                            Icon(Icons.Rounded.OpenInFull, contentDescription = "恢复通话", tint = Color.White.copy(alpha = 0.75f), modifier = Modifier.size(11.dp))
                        }
                    }
                    SmallHangupButton(onClick = onHangup)
                }
            }
        }
    }
}

@Composable
private fun SmallHangupButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(32.dp)
            .clip(CircleShape)
            .background(AimColor.CallDanger)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Rounded.CallEnd, contentDescription = "挂断", tint = Color.White, modifier = Modifier.size(17.dp))
    }
}