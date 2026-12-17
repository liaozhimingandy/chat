package com.aim.feature.chat

import android.content.Intent
import android.media.MediaPlayer
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material.icons.rounded.Videocam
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.aim.core.common.AimFormat
import com.aim.core.design.components.AimAvatar
import com.aim.core.design.components.AimMessageBubble
import com.aim.core.design.theme.AimColor
import com.aim.core.design.theme.AimShapes
import com.aim.core.model.ChatMessage
import com.aim.core.model.ContentTypes
import com.aim.core.model.MessageBody
import com.aim.core.model.MessageStatus
import kotlinx.coroutines.delay

@Composable
fun ChatMessageRow(
    message: ChatMessage,
    me: String,
    isGroup: Boolean,
    onLongClick: (ChatMessage) -> Unit,
    onDownloadFile: (String, String, String) -> Unit,
) {
    val body = remember(message.clientMsgID, message.content, message.contentType) { message.body }
    if (body is MessageBody.Notice) {
        Box(Modifier.fillMaxWidth().padding(vertical = 6.dp, horizontal = 32.dp), contentAlignment = Alignment.Center) {
            Surface(shape = RoundedCornerShape(999.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f)) {
                Text(
                    text = if (body.detail.isBlank()) body.label else "${body.label} · ${body.detail}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                )
            }
        }
        return
    }
    val isMine = message.sendID == me
    val footer = buildString {
        append(AimFormat.time(message.sendTime))
        if (isMine) {
            append(" · ")
            append(when (message.status) {
                MessageStatus.SENDING -> "发送中"
                MessageStatus.FAILED -> "发送失败"
                else -> "已发送"
            })
        }
    }
    AimMessageBubble(
        isMine = isMine,
        avatarName = message.senderNickname.ifBlank { message.sendID },
        avatarUrl = message.senderFaceURL,
        senderName = if (isGroup && !isMine) message.senderNickname.ifBlank { message.sendID } else null,
        showAvatar = true,
        footer = footer,
        onLongClick = { onLongClick(message) },
    ) {
        MessageBodyContent(body, isMine, onDownloadFile)
    }
}

@Composable
private fun MessageBodyContent(body: MessageBody, isMine: Boolean, onDownloadFile: (String, String, String) -> Unit) {
    val context = LocalContext.current
    when (body) {
        is MessageBody.Text -> Text(body.text, style = MaterialTheme.typography.bodyLarge)
        is MessageBody.Image -> ImageMessage(body)
        is MessageBody.Video -> VideoMessage(body)
        is MessageBody.Voice -> VoiceMessage(body)
        is MessageBody.File -> FileMessage(body, onDownloadFile)
        is MessageBody.Location -> Row(
            modifier = Modifier.clickable {
                runCatching {
                    val uri = Uri.parse("geo:${body.latitude},${body.longitude}?q=${body.latitude},${body.longitude}(${Uri.encode(body.description)})")
                    context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                }
            },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.LocationOn, contentDescription = null, tint = if (isMine) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
            Column {
                Text(body.description.ifBlank { "位置" }, style = MaterialTheme.typography.bodyLarge)
                Text("%.5f, %.5f".format(body.latitude, body.longitude), style = MaterialTheme.typography.labelSmall)
            }
        }
        is MessageBody.Quote -> Column {
            Surface(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f), shape = AimShapes.xs) {
                Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                    if (body.quotedSender.isNotBlank()) Text(body.quotedSender, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                    Text(body.quotedText.ifBlank { "引用内容" }, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(body.text.ifBlank { "[引用消息]" }, style = MaterialTheme.typography.bodyLarge)
        }
        is MessageBody.Merge -> Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Description, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(body.title.ifBlank { "聊天记录" }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
            if (body.summary.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                body.summary.take(3).forEach { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            Spacer(Modifier.height(4.dp))
            Text("共 ${body.count} 条消息", style = MaterialTheme.typography.labelSmall)
        }
        is MessageBody.Card -> Row(verticalAlignment = Alignment.CenterVertically) {
            AimAvatar(body.nickname.ifBlank { body.userID }, body.faceURL, size = 38.dp)
            Spacer(Modifier.width(8.dp))
            Column {
                Text(body.nickname.ifBlank { body.userID }, style = MaterialTheme.typography.titleSmall)
                Text("个人名片 · ${body.userID}", style = MaterialTheme.typography.labelSmall)
            }
            Spacer(Modifier.width(8.dp))
            Icon(Icons.Rounded.Person, contentDescription = null, modifier = Modifier.size(16.dp))
        }
        is MessageBody.Sticker -> AsyncImage(
            model = body.url, contentDescription = "表情",
            modifier = Modifier.size(110.dp).clip(AimShapes.sm), contentScale = ContentScale.Fit,
        )
        is MessageBody.CallRecord -> Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(if (body.video) Icons.Rounded.Videocam else Icons.Rounded.PhoneInTalk, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Column {
                Text(if (body.video) "视频通话" else "语音通话", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                val statusText = when (body.status) {
                    "completed" -> "已完成"; "cancelled" -> "已取消"; "rejected" -> "已拒绝"; "missed" -> "未接听"; "failed" -> "通话失败"; else -> body.status
                }
                val dur = if (body.durationSeconds > 0) " · ${AimFormat.duration(body.durationSeconds)}" else ""
                Text("$statusText$dur", style = MaterialTheme.typography.labelSmall)
            }
        }
        is MessageBody.Unsupported -> Text(body.text.ifBlank { "[暂不支持的消息类型 ${body.type}]" }, style = MaterialTheme.typography.bodyMedium)
        is MessageBody.Notice -> Text(body.label, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun ImageMessage(body: MessageBody.Image) {
    var full by remember { mutableStateOf(false) }
    val url = body.thumbUrl.ifBlank { body.url }
    if (url.isBlank()) {
        Text("[图片]", style = MaterialTheme.typography.bodyLarge)
        return
    }
    AsyncImage(
        model = url,
        contentDescription = "图片消息",
        contentScale = ContentScale.Crop,
        modifier = Modifier.widthIn(min = 140.dp, max = 230.dp).heightIn(min = 100.dp, max = 240.dp).clip(AimShapes.sm).clickable { full = true },
    )
    if (full) {
        AlertDialog(
            onDismissRequest = { full = false },
            confirmButton = { TextButton(onClick = { full = false }) { Text("关闭") } },
            text = {
                AsyncImage(model = body.url.ifBlank { url }, contentDescription = body.name, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp))
            },
        )
    }
}

@Composable
private fun VideoMessage(body: MessageBody.Video) {
    var play by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable(enabled = body.url.isNotBlank()) { play = true }) {
        Box(Modifier.size(width = 70.dp, height = 70.dp).clip(AimShapes.sm).background(Color.Black.copy(alpha = 0.25f)), contentAlignment = Alignment.Center) {
            if (body.thumbUrl.isNotBlank()) AsyncImage(model = body.thumbUrl, contentDescription = "视频封面", contentScale = ContentScale.Crop, modifier = Modifier.size(70.dp))
            Icon(Icons.Rounded.PlayArrow, contentDescription = "播放视频", tint = Color.White, modifier = Modifier.size(30.dp))
        }
        Spacer(Modifier.width(8.dp))
        Column {
            Text("视频", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(if (body.duration > 0) AimFormat.duration(body.duration.toLong()) else body.name, style = MaterialTheme.typography.labelSmall)
        }
    }
    if (play) VideoPlayerDialog(url = body.url, onDismiss = { play = false })
}

@Composable
private fun VideoPlayerDialog(url: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val player = remember(url) { ExoPlayer.Builder(context).build().apply { setMediaItem(MediaItem.fromUri(url)); prepare() } }
    DisposableEffect(player) { onDispose { player.release() } }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
        text = {
            AndroidView(
                factory = { ctx -> PlayerView(ctx).apply { this.player = player; useController = true } },
                modifier = Modifier.fillMaxWidth().height(220.dp).clip(AimShapes.sm),
            )
        },
    )
}

@Composable
private fun VoiceMessage(body: MessageBody.Voice) {
    var playing by remember { mutableStateOf(false) }
    var prepared by remember { mutableStateOf(false) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf((body.duration * 1000L).coerceAtLeast(0)) }
    val player = remember(body.url) {
        MediaPlayer().apply {
            runCatching {
                setDataSource(body.url)
                setOnPreparedListener { prepared = true; duration = it.duration.toLong(); it.start(); playing = true }
                setOnCompletionListener { position = 0; playing = false; it.seekTo(0) }
                setOnErrorListener { _, _, _ -> playing = false; prepared = false; true }
            }
        }
    }
    DisposableEffect(player) { onDispose { runCatching { player.release() } } }
    LaunchedEffect(playing) {
        while (playing) {
            runCatching { position = player.currentPosition.toLong() }
            delay(200)
        }
    }
    val toggle = {
        if (body.url.isBlank()) {
            // no playable URL
        } else runCatching {
            if (!prepared) player.prepareAsync()
            else if (player.isPlaying) { player.pause(); playing = false }
            else { player.start(); playing = true }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { toggle() }) {
        Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, contentDescription = if (playing) "暂停语音" else "播放语音", modifier = Modifier.size(28.dp))
        Spacer(Modifier.width(6.dp))
        Column {
            val total = duration.coerceAtLeast(body.duration * 1000L)
            Text("${AimFormat.duration((position / 1000).coerceAtLeast(if (prepared) 0 else body.duration.toLong()))} / ${AimFormat.duration(total / 1000)}", style = MaterialTheme.typography.bodyMedium)
            Box(Modifier.width(120.dp).height(3.dp).clip(CircleShape).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.2f))) {
                val frac = if (total > 0) (position.toFloat() / total).coerceIn(0f, 1f) else 0f
                Box(Modifier.fillMaxWidth(frac).height(3.dp).background(MaterialTheme.colorScheme.primary))
            }
        }
        Spacer(Modifier.width(6.dp))
        Icon(Icons.Rounded.Mic, contentDescription = null, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun FileMessage(body: MessageBody.File, onDownloadFile: (String, String, String) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).clip(AimShapes.sm).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Description, contentDescription = null, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f, fill = false)) {
            Text(body.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 150.dp))
            Text("${AimFormat.size(body.size)} · ${body.mime}", style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = { onDownloadFile(body.url, body.name, body.mime) }, enabled = body.url.isNotBlank()) {
            Icon(Icons.Rounded.Download, contentDescription = "下载文件")
        }
    }
}