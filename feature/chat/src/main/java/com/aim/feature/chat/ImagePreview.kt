package com.aim.feature.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.aim.core.common.MediaUrl
import com.aim.core.model.MessageBody

/**
 * Full-screen image viewer: pinch to zoom, drag to pan, double-tap to zoom/reset, switch to the
 * original image, with loading placeholder and retry on failure.
 */
@Composable
fun ImagePreviewDialog(body: MessageBody.Image, mediaBaseUrl: String, onDismiss: () -> Unit) {
    val local = body.localUri.trim()
    val previewUrl = MediaUrl.resolve(body.thumbUrl, mediaBaseUrl).ifBlank { MediaUrl.resolve(body.url, mediaBaseUrl) }
    val originalUrl = MediaUrl.resolve(body.url, mediaBaseUrl).ifBlank { previewUrl }
    val localPreview = local.isNotBlank() && !local.startsWith("http")
    val previewModel = if (localPreview) local else previewUrl
    var originalMode by remember(body.url, body.localUri) { mutableStateOf(false) }
    val hasDistinctOriginal = originalUrl.isNotBlank() && (originalUrl != previewUrl || localPreview)
    val model = if (originalMode && originalUrl.isNotBlank()) originalUrl else previewModel.ifBlank { originalUrl }

    var retry by remember(model) { mutableIntStateOf(0) }
    var loading by remember(model) { mutableStateOf(true) }
    var failed by remember(model) { mutableStateOf(false) }

    var scale by remember(model) { mutableStateOf(1f) }
    var offset by remember(model) { mutableStateOf(Offset.Zero) }
    var container by remember { mutableStateOf(IntSize.Zero) }

    fun clampOffset(raw: Offset, s: Float): Offset {
        if (s <= 1f) return Offset.Zero
        val maxX = (container.width * (s - 1f)) / 2f
        val maxY = (container.height * (s - 1f)) / 2f
        return Offset(raw.x.coerceIn(-maxX, maxX), raw.y.coerceIn(-maxY, maxY))
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .onSizeChanged { container = it },
        ) {
            if (model.isBlank()) {
                Text("图片不可用", color = Color.White, modifier = Modifier.align(Alignment.Center))
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val newScale = (scale * zoom).coerceIn(1f, 4f)
                                scale = newScale
                                offset = if (newScale <= 1f) Offset.Zero else clampOffset(offset + pan, newScale)
                            }
                        }
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onTap = {
                                    // Tap outside a zoomed image closes the viewer; when zoomed, the
                                    // user can pan/double-tap to reset instead.
                                    if (scale <= 1.01f) onDismiss()
                                },
                                onDoubleTap = {
                                    if (scale > 1.05f) {
                                        scale = 1f
                                        offset = Offset.Zero
                                    } else {
                                        scale = 2.5f
                                        offset = Offset.Zero
                                    }
                                },
                            )
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    key(retry, model) {
                        AsyncImage(
                            model = ImageRequest.Builder(LocalContext.current).data(model).crossfade(true).build(),
                            contentDescription = body.name.ifBlank { "图片预览" },
                            contentScale = ContentScale.Fit,
                            onLoading = { loading = true; failed = false },
                            onSuccess = { loading = false; failed = false },
                            onError = { loading = false; failed = true },
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer(
                                    scaleX = scale,
                                    scaleY = scale,
                                    translationX = offset.x,
                                    translationY = offset.y,
                                ),
                        )
                    }
                }
                if (loading && !failed) CircularProgressIndicator(color = Color.White, modifier = Modifier.align(Alignment.Center))
                if (failed) {
                    androidx.compose.foundation.layout.Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.align(Alignment.Center),
                    ) {
                        Text("图片加载失败", color = Color.White)
                        TextButton(onClick = {
                            retry += 1
                            loading = true
                            failed = false
                        }) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("重试", color = Color.White)
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "关闭预览", tint = Color.White)
                }
                Spacer(Modifier.weight(1f))
                if (hasDistinctOriginal) {
                    Surface(color = Color.Black.copy(alpha = 0.45f), shape = MaterialTheme.shapes.small) {
                        TextButton(onClick = {
                            originalMode = !originalMode
                            scale = 1f
                            offset = Offset.Zero
                        }) {
                            Text(if (originalMode) "查看预览" else "查看原图", color = Color.White)
                        }
                    }
                }
            }

            Text(
                text = "双指缩放 · 拖动查看 · 双击放大/复位",
                color = Color.White.copy(alpha = 0.65f),
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 18.dp),
            )
        }
    }
}