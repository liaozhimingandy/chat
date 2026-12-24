package com.aim.feature.chat

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.Image as ComposeImage
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.aim.core.common.AimFormat
import com.aim.core.common.AimVoicePlayer
import com.aim.core.common.MediaUrl
import com.aim.core.design.components.AimAvatar
import com.aim.core.design.components.AimMessageBubble
import com.aim.core.design.theme.AimShapes
import com.aim.core.model.ChatMessage
import com.aim.core.model.MessageBody
import com.aim.core.model.MessageContent
import com.aim.core.model.MentionElem
import com.aim.core.model.MessageStatus
import com.aim.core.navigation.LinkRouter
import com.aim.feature.chat.media.MediaDiskCache
import com.aim.feature.chat.media.MediaSaveTask
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.LinkedHashMap
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
fun ChatMessageRow(
    message: ChatMessage,
    me: String,
    isGroup: Boolean,
    sendError: String? = null,
    sendProgress: Int? = null,
    mediaBaseUrl: String = "",
    onRetry: (() -> Unit)? = null,
    onLongClick: (ChatMessage) -> Unit,
    onDownloadFile: (String, String, String) -> Unit,
    onImageClick: ((MessageBody.Image) -> Unit)? = null,
    onAvatarClick: ((String) -> Unit)? = null,
    /** 点击气泡内 @ 片段（成员资料 / @所有人 提示） */
    onMentionClick: ((MentionElem) -> Unit)? = null,
    /** 长文本“更多”入口：(发送者名称, 全文内容) */
    onExpandText: ((String, String) -> Unit)? = null,
    /** 单聊对方标题，用于服务端没带 senderNickname 的消息（如通话记录）兜底头像/名字，避免露出用户 ID */
    peerName: String = "",
    stickerState: ChatUiState? = null,
    stickerViewModel: ChatViewModel? = null,
) {
    val body = remember(message.clientMsgID, message.content, message.contentType) { message.body }
    if (body is MessageBody.Notice) {
        val text = when (body.label) {
            "消息已撤回" -> MessageContent.revokedNoticeText(message, me, isGroup)
            "消息已删除" -> "消息已删除"
            else -> if (body.detail.isBlank()) body.label else "${body.label} · ${body.detail}"
        }
        Box(Modifier.fillMaxWidth().padding(vertical = 6.dp, horizontal = 32.dp), contentAlignment = Alignment.Center) {
            Surface(shape = RoundedCornerShape(999.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f)) {
                Text(
                    text = text,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                )
            }
        }
        return
    }
    val isMine = message.sendID == me
    val messageKey = message.clientMsgID.ifBlank { message.serverMsgID }
    val footer = buildString {
        append(AimFormat.time(message.sendTime))
        if (isMine) {
            append(" · ")
            append(when (message.status) {
                MessageStatus.SENDING -> if (sendProgress != null) "发送中… ${sendProgress}%" else "发送中…"
                MessageStatus.FAILED -> "发送失败"
                else -> "已发送"
            })
        }
    }
    // 图片和表情本身自带完整外观，走裸内容模式：气泡不再叠底色和内边距，
    // 表情像微信一样直接浮在聊天背景上，避免四周出现一块蓝色底板。
    val bareMedia = body is MessageBody.Image || body is MessageBody.Sticker || body is MessageBody.Video
    // 通话记录等系统类消息服务端不回 nickname，直接拿 sendID 当前两个字会露出用户 ID（如 "AI"）。
    // 兜底顺序：对方昵称（单聊用会话标题）→ 自己显示「我」→ 最后才退回 sendID。
    val senderLabel = message.senderNickname.ifBlank {
        when {
            isMine -> "我"
            !isGroup && peerName.isNotBlank() -> peerName
            else -> message.sendID
        }
    }
    AimMessageBubble(
        isMine = isMine,
        avatarName = senderLabel,
        avatarUrl = message.senderFaceURL,
        senderName = if (isGroup && !isMine) senderLabel else null,
        showAvatar = true,
        footer = footer,
        bareContent = bareMedia,
        footerContent = if (isMine && message.status == MessageStatus.FAILED) {
            {
                Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(top = 2.dp)) {
                    if (!sendError.isNullOrBlank()) {
                        Text(
                            text = sendError,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 232.dp).padding(horizontal = 4.dp),
                        )
                    }
                    if (onRetry != null) {
                        TextButton(
                            onClick = onRetry,
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.height(30.dp),
                        ) { Text("重发", style = MaterialTheme.typography.labelMedium) }
                    }
                }
            }
        } else null,
        onLongClick = { onLongClick(message) },
        onAvatarClick = if (onAvatarClick != null && message.sendID.isNotBlank()) ({ onAvatarClick(message.sendID) }) else null,
    ) {
        val expand: (String, Boolean) -> Unit = { text, mine ->
            onExpandText?.invoke(if (mine) "我" else message.senderNickname.ifBlank { message.sendID }, text)
        }
        MessageBodyContent(
            messageKey, body, isMine, mediaBaseUrl, onDownloadFile, onImageClick,
            uploadProgress = if (isMine && message.status == MessageStatus.SENDING) sendProgress else null,
            onExpandText = expand,
            onMentionClick = onMentionClick,
            stickerState = stickerState,
            stickerViewModel = stickerViewModel,
        )
    }
}

@Composable
private fun MessageBodyContent(
    messageKey: String,
    body: MessageBody,
    isMine: Boolean,
    mediaBaseUrl: String,
    onDownloadFile: (String, String, String) -> Unit,
    onImageClick: ((MessageBody.Image) -> Unit)?,
    uploadProgress: Int? = null,
    onExpandText: ((String, Boolean) -> Unit)? = null,
    onMentionClick: ((MentionElem) -> Unit)? = null,
    stickerState: ChatUiState? = null,
    stickerViewModel: ChatViewModel? = null,
) {
    val context = LocalContext.current
    val expand: (String, Boolean) -> Unit = { text, mine -> onExpandText?.invoke(text, mine) }
    when (body) {
        is MessageBody.Text -> TextMessageContent(body.text) { expand(it, isMine) }
        is MessageBody.AtText -> AtTextMessageContent(
            text = body.text.ifBlank { "[@消息]" },
            mentions = body.mentions,
            quotedSender = body.quotedSender,
            quotedText = body.quotedText,
            onMentionClick = onMentionClick,
            onExpand = { expand(it, isMine) },
        )
        is MessageBody.Image -> ImageMessage(messageKey, body, mediaBaseUrl, onImageClick, uploadProgress)
        is MessageBody.Video -> VideoMessage(body, mediaBaseUrl)
        is MessageBody.Voice -> VoiceMessage(messageKey, body, isMine, mediaBaseUrl)
        is MessageBody.File -> FileMessage(body, mediaBaseUrl, onDownloadFile)
        is MessageBody.Location -> LocationMessageCard(body, isMine)
        is MessageBody.Quote -> Column {
            Surface(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f), shape = AimShapes.xs) {
                Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                    if (body.quotedSender.isNotBlank()) Text(body.quotedSender, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                    Text(body.quotedText.ifBlank { "引用内容" }, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.height(6.dp))
            TextMessageContent(body.text.ifBlank { "[引用消息]" }) { expand(it, isMine) }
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
        is MessageBody.Sticker -> {
            if (stickerState != null && stickerViewModel != null && (body.assetID.isNotBlank() || body.url.isNotBlank())) {
                StickerBubbleBody(
                    body = body,
                    messageKey = messageKey,
                    state = stickerState,
                    viewModel = stickerViewModel,
                    mediaBaseUrl = mediaBaseUrl,
                )
            } else {
                // Legacy minimal sticker (url only): keep the historical image render path.
                val model = MediaUrl.resolve(body.url, mediaBaseUrl).ifBlank { body.url }
                if (model.isBlank()) {
                    Text("[表情] ${body.altText}".trim(), style = MaterialTheme.typography.bodySmall)
                } else {
                    AsyncImage(
                        model = model, contentDescription = body.altText.ifBlank { "表情" },
                        modifier = Modifier.size(110.dp).clip(AimShapes.sm), contentScale = ContentScale.Fit,
                    )
                }
            }
        }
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ImageMessage(
    messageKey: String,
    body: MessageBody.Image,
    mediaBaseUrl: String,
    onImageClick: ((MessageBody.Image) -> Unit)?,
    uploadProgress: Int? = null,
) {
    var retry by remember(messageKey) { mutableIntStateOf(0) }
    var loading by remember(messageKey) { mutableStateOf(true) }
    var failed by remember(messageKey) { mutableStateOf(false) }
    var menu by remember(messageKey) { mutableStateOf(false) }
    val context = LocalContext.current
    val localUri = body.localUri.trim()
    val hasLocal = localUri.isNotBlank() && !localUri.startsWith("http")
    val remote = MediaUrl.resolve(body.thumbUrl, mediaBaseUrl).ifBlank { MediaUrl.resolve(body.url, mediaBaseUrl) }
    val candidates = buildList {
        if (hasLocal) add(localUri)
        if (remote.isNotBlank()) add(remote)
        if (body.url.isNotBlank()) add(MediaUrl.resolve(body.url, mediaBaseUrl))
    }.distinct()
    val model = candidates.getOrNull(retry.coerceAtMost(candidates.lastIndex.coerceAtLeast(0))).orEmpty()
    // 微信式自适应：盒子严格按图片真实宽高比计算，宽度上限 220dp、高度上限 300dp；
    // 只有消息体自带真实像素尺寸时才做「不放大」限制，避免用解码缩略图尺寸把气泡算得过小。
    val density = LocalDensity.current.density
    var decoded by remember(messageKey) { mutableStateOf<IntSize?>(null) }
    val declared = if (body.width > 0 && body.height > 0) IntSize(body.width, body.height) else null
    val ratio = (declared ?: decoded)?.let { it.width.toFloat() / it.height.toFloat() }
    val (boxWidth, boxHeight) = remember(ratio, declared, density) {
        adaptiveMediaSize(ratio = ratio, naturalPx = declared, density = density, maxWidth = 220f, maxHeight = 300f)
    }

    if (candidates.isEmpty()) {
        FailedImageBox(width = 160.dp, height = 110.dp, text = "图片不可用")
        return
    }
    Box(
        modifier = Modifier
            .size(width = boxWidth, height = boxHeight)
            .clip(AimShapes.sm)
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f))
            .combinedClickable(
                onClick = { if (!failed) onImageClick?.invoke(body) },
                // 长按：保存原图到相册（缩略图不是原图，这里始终按原图地址取字节）
                onLongClick = { menu = true },
            ),
        contentAlignment = Alignment.Center,
    ) {
        key(retry) {
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current)
                    .data(model)
                    .crossfade(true)
                    .build(),
                contentDescription = "图片消息",
                // 始终等比完整显示：Crop 会把图片放大裁切，只剩中间一块，是「局部放大」的根因
                contentScale = ContentScale.Fit,
                onLoading = { loading = true; failed = false },
                onSuccess = { state ->
                    loading = false
                    failed = false
                    val d = state.result.drawable
                    if (d.intrinsicWidth > 0 && d.intrinsicHeight > 0) {
                        val px = IntSize(d.intrinsicWidth, d.intrinsicHeight)
                        if (px != decoded) decoded = px
                    }
                },
                onError = { loading = false; failed = true },
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (loading && !failed) {
            CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
        }
        if (uploadProgress != null) {
            Box(
                modifier = Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.42f)),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    CircularProgressIndicator(
                        progress = { uploadProgress.coerceIn(0, 100) / 100f },
                        modifier = Modifier.size(28.dp),
                        strokeWidth = 2.5.dp,
                        color = Color.White,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text("$uploadProgress%", style = MaterialTheme.typography.labelSmall, color = Color.White)
                }
            }
        }
        if (failed && uploadProgress == null) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("图片加载失败", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = {
                    retry += 1
                    loading = true
                    failed = false
                }) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("重试")
                }
            }
        }
        // 长按菜单：微信式「保存到手机」。菜单挂在气泡内，位置跟随被长按的图片。
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(
                text = { Text("保存到相册") },
                leadingIcon = { Icon(Icons.Rounded.Download, contentDescription = null) },
                onClick = {
                    menu = false
                    val source = listOf(
                        MediaUrl.resolve(body.url, mediaBaseUrl),
                        MediaUrl.resolve(body.thumbUrl, mediaBaseUrl),
                        localUri,
                    ).firstOrNull { it.isNotBlank() }
                    MediaSaveTask.save(
                        context = context,
                        url = source.orEmpty(),
                        displayName = body.name.ifBlank { "aim_image_${System.currentTimeMillis()}.jpg" },
                        mime = guessImageMime(body.name, source.orEmpty()),
                    )
                },
            )
        }
    }
}

private fun guessMediaMime(name: String, url: String, fallback: String): String {
    val ext = listOf(name, url.substringBefore('?')).firstNotNullOfOrNull { it.substringAfterLast('.', "") }
        ?.lowercase()
        ?.takeIf { it.length in 1..5 }
    return when (ext) {
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        "heic" -> "image/heic"
        "bmp" -> "image/bmp"
        "mp4" -> "video/mp4"
        "mov" -> "video/quicktime"
        "m4v" -> "video/x-m4v"
        "webm" -> "video/webm"
        "3gp" -> "video/3gpp"
        "mkv" -> "video/x-matroska"
        else -> fallback
    }
}

/** 图片消息保存用的 MIME：仍按扩展名猜，猜不到按 JPEG 入库（微信也是这个兜底）。 */
private fun guessImageMime(name: String, url: String): String =
    guessMediaMime(name, url, "image/jpeg")

@Composable
private fun FailedImageBox(width: androidx.compose.ui.unit.Dp, height: androidx.compose.ui.unit.Dp, text: String) {
    Box(
        modifier = Modifier.size(width, height).clip(AimShapes.sm).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * 微信式媒体展示尺寸（图片/视频封面共用）：
 * 1. 先按原始宽高比塞进 maxWidth × maxHeight 的可用区域（等比，不变形）；
 * 2. 如果已知原始像素尺寸，则绝不放大小图（避免小图被拉大、糊成「局部放大」）；
 * 3. 宽高比未知时退回 4:3 占位，等首帧/解码完成后自动按真实比例重算。
 */
internal fun adaptiveMediaSize(
    ratio: Float?,
    naturalPx: IntSize?,
    density: Float,
    maxWidth: Float = 220f,
    maxHeight: Float = 300f,
    fallbackRatio: Float = 4f / 3f,
): Pair<Dp, Dp> {
    val safeDensity = if (density > 0f && density.isFinite()) density else 1f
    val naturalRatio = naturalPx
        ?.takeIf { it.width > 0 && it.height > 0 }
        ?.let { it.width.toFloat() / it.height.toFloat() }
    val r = (ratio ?: naturalRatio)?.takeIf { it.isFinite() && it > 0f } ?: fallbackRatio

    // 等比塞进 maxWidth × maxHeight：宽图吃满宽度，长竖图吃满高度
    var w = min(maxWidth, maxHeight * r)
    var h = w / r
    // 不放大：显示尺寸不超过图片/封面自身的像素尺寸（换算成 dp）
    if (naturalPx != null && naturalPx.width > 0 && naturalPx.height > 0) {
        val nativeW = naturalPx.width / safeDensity
        val nativeH = naturalPx.height / safeDensity
        if (nativeW < w || nativeH < h) {
            val k = min(nativeW / w, nativeH / h)
            if (k > 0f && k.isFinite()) {
                w *= k
                h *= k
            }
        }
    }
    return w.coerceAtLeast(1f).dp to h.coerceAtLeast(1f).dp
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun VideoMessage(body: MessageBody.Video, mediaBaseUrl: String) {
    var play by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val context = LocalContext.current
    var natural by remember { mutableStateOf<IntSize?>(null) }
    val density = LocalDensity.current.density
    val thumb = MediaUrl.resolve(body.thumbUrl, mediaBaseUrl)
    val local = body.localUri.trim().takeIf { it.isNotBlank() && !it.startsWith("http") }
    val video = local ?: MediaUrl.resolve(body.url, mediaBaseUrl)
    // 服务端没给封面时，从本地文件或视频地址抽首帧，避免气泡里只剩一个播放图标
    val coverSource = if (thumb.isNotBlank()) null else (local ?: MediaUrl.resolve(body.url, mediaBaseUrl))
    val localFrameState by rememberVideoFirstFrame(coverSource)
    val localFrame = localFrameState
    val naturalFrame = localFrame?.let { IntSize(it.width, it.height) }
    val ratio = (natural ?: naturalFrame)?.let { it.width.toFloat() / it.height.toFloat() }
    val (boxWidth, boxHeight) = remember(ratio, natural, naturalFrame, density) {
        // 封面比例已知即可；视频气泡不做「不放大」限制（微信里视频默认占满宽度）
        adaptiveMediaSize(ratio = ratio, naturalPx = null, density = density, maxWidth = 220f, maxHeight = 276f)
    }
    val hasCover = thumb.isNotBlank() || localFrame != null
    Box(
        modifier = Modifier
            .size(width = boxWidth, height = boxHeight)
            .clip(AimShapes.sm)
            .background(Color.Black.copy(alpha = if (hasCover) 0.85f else 0.25f))
            .combinedClickable(
                enabled = video.isNotBlank(),
                onClick = { play = true },
                onLongClick = { menu = true },
            ),
        contentAlignment = Alignment.Center,
    ) {
        when {
            thumb.isNotBlank() -> AsyncImage(
                model = thumb,
                contentDescription = "视频封面",
                contentScale = ContentScale.Crop,
                onSuccess = { state ->
                    val d = state.result.drawable
                    if (d.intrinsicWidth > 0 && d.intrinsicHeight > 0) {
                        val px = IntSize(d.intrinsicWidth, d.intrinsicHeight)
                        if (px != natural) natural = px
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
            localFrame != null -> ComposeImage(
                bitmap = localFrame.asImageBitmap(),
                contentDescription = "视频封面",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        // 微信式：居中半透明圆形播放按钮
        Box(
            Modifier.size(if (hasCover) 44.dp else 40.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.35f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.PlayArrow,
                contentDescription = "播放视频",
                tint = Color.White,
                modifier = Modifier.size(if (hasCover) 28.dp else 26.dp),
            )
        }
        // 右下角时长角标
        if (body.duration > 0) {
            Text(
                AimFormat.duration(body.duration.toLong()),
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color.Black.copy(alpha = 0.45f))
                    .padding(horizontal = 5.dp, vertical = 1.dp),
            )
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(
                text = { Text("保存到相册") },
                leadingIcon = { Icon(Icons.Rounded.Download, contentDescription = null) },
                onClick = {
                    menu = false
                    val source = listOf(MediaUrl.resolve(body.url, mediaBaseUrl), local.orEmpty())
                        .firstOrNull { it.isNotBlank() }
                    MediaSaveTask.save(
                        context = context,
                        url = source.orEmpty(),
                        displayName = body.name.ifBlank { "aim_video_${System.currentTimeMillis()}.mp4" },
                        mime = guessMediaMime(body.name, source.orEmpty(), "video/mp4"),
                    )
                },
            )
        }
    }
    if (play) VideoPlayerDialog(url = video, onDismiss = { play = false })
}

/** 视频首帧小缓存：避免列表滚动时对同一视频反复抽帧（最多 24 张，抽取时已缩小到 480px 内）。 */
private object VideoFrameCache {
    private const val MAX = 24
    private val map = object : LinkedHashMap<String, Bitmap>(MAX, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?): Boolean = size > MAX
    }

    fun get(key: String): Bitmap? = synchronized(map) { map[key] }

    fun put(key: String, bitmap: Bitmap) {
        synchronized(map) { map[key] = bitmap }
    }
}

/**
 * 抽视频首帧作为封面：本地文件 / content URI 直接读，远端地址按 URL 读；
 * 没有封面时气泡不再是「只有一个播放图标」。
 */
@Composable
private fun rememberVideoFirstFrame(source: String?): androidx.compose.runtime.State<Bitmap?> {
    val context = LocalContext.current
    return produceState<Bitmap?>(initialValue = source?.let { VideoFrameCache.get(it) }, source) {
        val src = source?.trim().orEmpty()
        if (src.isEmpty()) {
            value = null
            return@produceState
        }
        VideoFrameCache.get(src)?.let {
            value = it
            return@produceState
        }
        val frame = withContext(Dispatchers.IO) {
            runCatching {
                val retriever = MediaMetadataRetriever()
                try {
                    when {
                        src.startsWith("content://") -> retriever.setDataSource(context, Uri.parse(src))
                        src.startsWith("http://") || src.startsWith("https://", ignoreCase = true) ->
                            retriever.setDataSource(src, emptyMap<String, String>())
                        else -> retriever.setDataSource(src.removePrefix("file://"))
                    }
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O_MR1) {
                        retriever.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 480, 480)
                    } else {
                        retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    }
                } finally {
                    runCatching { retriever.release() }
                }
            }.getOrNull()
        }
        if (frame != null) VideoFrameCache.put(src, frame)
        value = frame
    }
}

private fun buildVideoPlayer(context: android.content.Context, uri: Uri): ExoPlayer {
    val builder = ExoPlayer.Builder(context)
    if (uri.scheme.equals("https", ignoreCase = true)) {
        val material = com.aim.core.common.AimTls.material(context)
        val client = okhttp3.OkHttpClient.Builder()
            .sslSocketFactory(material.socketFactory, material.trustManager)
            .build()
        builder.setMediaSourceFactory(
            androidx.media3.exoplayer.source.DefaultMediaSourceFactory(
                androidx.media3.datasource.okhttp.OkHttpDataSource.Factory(client),
            ),
        )
    }
    return builder.build()
}

/**
 * 微信式全屏视频播放：整个屏幕黑底，视频等比自适应（FIT 不拉伸、不裁切），
 * 播放器自带控制条，点屏显隐；左上角关闭，系统返回键同样退出；加载失败给出重试。
 */
@Composable
private fun VideoPlayerDialog(url: String, onDismiss: () -> Unit) {
    if (url.isBlank()) return
    val context = LocalContext.current
    var retry by remember(url) { mutableIntStateOf(0) }
    var failed by remember(url) { mutableStateOf(false) }
    val isRemote = url.startsWith("http", ignoreCase = true)
    // 本地缓存优先：第一次看会整段下载落盘（显示百分比），之后无论联网与否都直接播本地文件，
    // 不再每次打开都从服务器重新拉一遍。
    var localFile by remember(url, retry) {
        mutableStateOf(if (isRemote) MediaDiskCache.cached(context, url) else null)
    }
    var cacheProgress by remember(url, retry) { mutableIntStateOf(-1) }
    LaunchedEffect(url, retry) {
        if (isRemote && localFile == null) {
            cacheProgress = 0
            val f = MediaDiskCache.ensure(context, url) { p -> cacheProgress = p }
            cacheProgress = -1
            if (f != null) localFile = f else failed = true
        }
    }
    val playableUri = when {
        localFile != null -> Uri.fromFile(localFile).toString()
        isRemote -> null
        else -> url
    }
    val player = remember(playableUri, retry) {
        playableUri?.let { src ->
            buildVideoPlayer(context, Uri.parse(src)).apply {
                setMediaItem(MediaItem.fromUri(src))
                playWhenReady = true
                prepare()
            }
        }
    }
    DisposableEffect(player) {
        if (player == null) return@DisposableEffect onDispose { }
        val listener = object : androidx.media3.common.Player.Listener {
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                failed = true
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == androidx.media3.common.Player.STATE_READY) failed = false
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }
    // 全屏沉浸：进入隐藏状态栏/导航栏，退出恢复（微信观感）
    val activity = context.findActivity()
    DisposableEffect(activity) {
        val window = activity?.window
        val bars = window?.let { androidx.core.view.WindowCompat.getInsetsController(it, it.decorView) }
        bars?.let {
            it.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            it.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        }
        onDispose { bars?.show(androidx.core.view.WindowInsetsCompat.Type.systemBars()) }
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnClickOutside = false,
        ),
    ) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            if (player != null) {
                key(retry) {
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                this.player = player
                                useController = true
                                // 微信式：控制条很快就隐，只留播放/进度/时间
                                controllerShowTimeoutMs = 2500
                                setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                                // 等比完整显示：宽高自适应屏幕，视频比例不变形
                                resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
                                listOf(
                                    androidx.media3.ui.R.id.exo_prev,
                                    androidx.media3.ui.R.id.exo_next,
                                    androidx.media3.ui.R.id.exo_rew,
                                    androidx.media3.ui.R.id.exo_ffwd,
                                    androidx.media3.ui.R.id.exo_settings,
                                ).forEach { id ->
                                    findViewById<android.view.View>(id)?.visibility = android.view.View.GONE
                                }
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            // 首次查看：先把整段视频落到本地缓存，再播放（进度可见，不再黑屏干等）
            if (player == null && cacheProgress >= 0 && !failed) {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    CircularProgressIndicator(
                        progress = { cacheProgress.coerceIn(0, 100) / 100f },
                        modifier = Modifier.size(42.dp),
                        strokeWidth = 3.dp,
                        color = Color.White,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "正在缓存到本地 $cacheProgress%",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.85f),
                    )
                }
            }
            // 轻量关闭按钮（不遮控制条）
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(top = 12.dp, start = 12.dp)
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.35f))
                    .clickable(onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.Close,
                    contentDescription = "关闭视频",
                    tint = Color.White,
                    modifier = Modifier.size(20.dp),
                )
            }
            if (failed) {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .clip(AimShapes.sm)
                        .background(Color.Black.copy(alpha = 0.55f))
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("视频加载失败", style = MaterialTheme.typography.bodyMedium, color = Color.White)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (isRemote) "本地还没有这段视频的缓存，请联网后重试" else "文件可能已被删除",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.7f),
                    )
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = {
                        failed = false
                        retry += 1
                    }) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("重试", color = Color.White)
                    }
                }
            }
        }
    }
}

private fun android.content.Context.findActivity(): android.app.Activity? {
    var ctx: android.content.Context? = this
    while (ctx is android.content.ContextWrapper) {
        if (ctx is android.app.Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

@Composable
private fun VoiceMessage(messageKey: String, body: MessageBody.Voice, isMine: Boolean, mediaBaseUrl: String) {
    val voiceState by AimVoicePlayer.state.collectAsState()
    val isCurrent = voiceState.messageID == messageKey
    val preparing = isCurrent && voiceState.preparing
    val playing = isCurrent && voiceState.playing
    val error = if (isCurrent) voiceState.error else null
    val unread = messageKey !in voiceState.playedIDs
    val totalMs = if (isCurrent && voiceState.durationMs > 0L) voiceState.durationMs else body.duration * 1000L
    val totalSec = (totalMs / 1000.0).roundToInt().coerceAtLeast(1)
    val progress = if (isCurrent && totalMs > 0L) (voiceState.positionMs.toFloat() / totalMs).coerceIn(0f, 1f) else 0f
    val contentColor = if (isMine) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    val subColor = contentColor.copy(alpha = 0.78f)
    val width = (110f + (totalSec.coerceIn(1, 60) - 1) * 1.8f).coerceIn(110f, 220f).dp

    Column(
        modifier = Modifier.width(width).clickable {
            val resolved = MediaUrl.resolve(body.url, mediaBaseUrl)
            AimVoicePlayer.toggle(messageKey, resolved, body.localPath)
        },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier.size(32.dp).clip(CircleShape).background(contentColor.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                if (preparing) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = contentColor)
                } else {
                    Icon(
                        imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (playing) "暂停语音" else "播放语音",
                        tint = contentColor,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            if (playing) {
                VoiceWaves(color = contentColor)
            } else {
                Icon(Icons.Rounded.Mic, contentDescription = null, tint = subColor, modifier = Modifier.size(16.dp))
            }
            Spacer(Modifier.weight(1f))
            Text(
                text = when {
                    preparing -> "加载中"
                    else -> "${totalSec}″"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = contentColor,
            )
            if (unread && error == null && !playing) {
                Spacer(Modifier.width(5.dp))
                Box(Modifier.size(7.dp).clip(CircleShape).background(MaterialTheme.colorScheme.error))
            }
            // 播放中显示倍速胶囊，点一下切换 1× → 1.5× → 2×（微信倍速）
            if (isCurrent && playing) {
                Spacer(Modifier.width(6.dp))
                val speedLabel = when {
                    voiceState.speed >= 1.95f -> "2×"
                    voiceState.speed >= 1.45f -> "1.5×"
                    else -> "1×"
                }
                Text(
                    text = speedLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = contentColor,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(contentColor.copy(alpha = 0.16f))
                        .clickable { AimVoicePlayer.cycleSpeed() }
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                )
            }
        }
        Spacer(Modifier.height(5.dp))
        Box(
            Modifier.fillMaxWidth().height(2.dp).clip(CircleShape).background(contentColor.copy(alpha = 0.22f)),
        ) {
            Box(Modifier.fillMaxWidth(progress).height(2.dp).background(contentColor.copy(alpha = 0.9f)))
        }
        if (!error.isNullOrBlank()) {
            Spacer(Modifier.height(3.dp))
            Text(error, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun VoiceWaves(color: Color) {
    val transition = rememberInfiniteTransition(label = "voiceWaves")
    val heights = listOf(0, 1, 2).map { idx ->
        val h by transition.animateFloat(
            initialValue = 4f + idx * 2f,
            targetValue = 14f - idx * 2f,
            animationSpec = infiniteRepeatable(tween(durationMillis = 420 + idx * 90), repeatMode = RepeatMode.Reverse),
            label = "wave$idx",
        )
        h
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        heights.forEach { h ->
            Box(Modifier.width(3.dp).height(h.dp).clip(CircleShape).background(color))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileMessage(body: MessageBody.File, mediaBaseUrl: String, onDownloadFile: (String, String, String) -> Unit) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    Box {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.combinedClickable(
                onClick = { if (body.url.isNotBlank()) onDownloadFile(body.url, body.name, body.mime) },
                onLongClick = { menu = true },
            ),
        ) {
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
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(
                text = { Text("保存到本地") },
                leadingIcon = { Icon(Icons.Rounded.Download, contentDescription = null) },
                onClick = {
                    menu = false
                    MediaSaveTask.save(
                        context = context,
                        url = MediaUrl.resolve(body.url, mediaBaseUrl),
                        displayName = body.name.ifBlank { "aim_file_${System.currentTimeMillis()}" },
                        mime = body.mime.ifBlank { "application/octet-stream" },
                    )
                },
            )
        }
    }
}

/**
 * 位置消息气泡卡片：名称/地址缺失时退化为坐标与通用描述，任何时候都能展示与跳转。
 * 点击打开地图 App 选择面板（按目标地图临时换算坐标系）。
 */
@Composable
private fun LocationMessageCard(body: MessageBody.Location, isMine: Boolean) {
    val context = LocalContext.current
    var showChooser by remember { mutableStateOf(false) }
    val onColor = if (isMine) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    val subColor = onColor.copy(alpha = 0.72f)

    Column(
        Modifier
            .widthIn(min = 180.dp, max = 240.dp)
            .clip(AimShapes.sm)
            .clickable { showChooser = true }
            .padding(vertical = 2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Rounded.LocationOn, contentDescription = "位置",
                tint = if (isMine) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                body.title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (body.address.isNotBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(
                body.address,
                style = MaterialTheme.typography.bodySmall,
                color = subColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 24.dp),
            )
        }
        Spacer(Modifier.height(6.dp))
        // 轻量位置条：不使用地图瓦片，只做定位标记与坐标说明。
        Surface(
            modifier = Modifier.fillMaxWidth().height(58.dp),
            shape = AimShapes.xs,
            color = if (isMine) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.12f)
            else MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(contentAlignment = Alignment.Center) {
                    Box(
                        Modifier.size(if (body.coarse) 30.dp else 22.dp).clip(CircleShape)
                            .background(if (isMine) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.18f)
                            else MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)),
                    )
                    Icon(
                        Icons.Rounded.LocationOn, contentDescription = null, modifier = Modifier.size(14.dp),
                        tint = if (isMine) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        body.coordinatesText,
                        style = MaterialTheme.typography.labelMedium,
                        color = onColor,
                        maxLines = 1,
                    )
                    Text(
                        "${body.accuracyText} · ${body.coordinateSystem}",
                        style = MaterialTheme.typography.labelSmall,
                        color = subColor,
                        maxLines = 1,
                    )
                }
                Icon(
                    Icons.Rounded.Map, contentDescription = "打开地图",
                    tint = if (isMine) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        if (body.coarse) {
            Spacer(Modifier.height(4.dp))
            Text(
                "该位置为粗略定位，可能不够准确",
                style = MaterialTheme.typography.labelSmall,
                color = subColor,
            )
        }
        Spacer(Modifier.height(2.dp))
        Text(
            "点击用地图 App 查看",
            style = MaterialTheme.typography.labelSmall,
            color = subColor,
        )
    }

    if (showChooser) {
        LocationMapChooserDialog(
            latitude = body.latitude,
            longitude = body.longitude,
            title = body.title,
            address = body.address,
            onDismiss = { showChooser = false },
        )
    }
}