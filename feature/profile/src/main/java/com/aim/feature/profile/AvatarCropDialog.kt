package com.aim.feature.profile

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * 微信式头像预览/裁剪页。
 *
 * 视觉参照微信「选择头像后」的页面：整屏黑底、中间圆形取景框、图片可拖动与双指缩放、
 * 右下角白色「使用」按钮、左上角关闭。确认后由 [onConfirm] 拿到已裁剪压缩的本地 JPEG。
 */
@Composable
fun AvatarCropDialog(
    uri: Uri,
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (File) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var bitmap by remember(uri) { mutableStateOf<Bitmap?>(null) }
    var failure by remember(uri) { mutableStateOf<String?>(null) }
    var preparing by remember(uri) { mutableStateOf(false) }
    var scale by remember(uri) { mutableFloatStateOf(1f) }
    var offset by remember(uri) { mutableStateOf(Offset.Zero) }
    // 取景框边长（像素），由 BoxWithConstraints 量出来后给底部「使用」按钮复用
    var containerPx by remember(uri) { mutableFloatStateOf(0f) }

    LaunchedEffect(uri) {
        val decoded = withContext(Dispatchers.IO) { decodeForCrop(context, uri) }
        if (decoded == null) failure = "图片读取失败，请重新选择" else bitmap = decoded
    }

    Dialog(
        onDismissRequest = { if (!preparing && !busy) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Column(Modifier.fillMaxSize().background(Color.Black)) {
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp, vertical = 4.dp)) {
                IconButton(onClick = { if (!preparing && !busy) onDismiss() }) {
                    Icon(Icons.Rounded.Close, contentDescription = "取消", tint = Color.White)
                }
                Spacer(Modifier.weight(1f))
            }

            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    val side = minOf(maxWidth - 40.dp, maxHeight - 40.dp)
                    val sidePx = with(LocalDensity.current) { side.toPx() }
                    LaunchedEffect(sidePx) { containerPx = sidePx }
                    val bmp = bitmap
                    if (bmp == null) {
                        if (failure != null) {
                            Text(failure ?: "", color = Color.White)
                        } else {
                            CircularProgressIndicator(color = Color.White)
                        }
                    } else {
                        val baseScale = if (sidePx > 0f) sidePx / minOf(bmp.width, bmp.height).toFloat() else 1f
                        Box(
                            Modifier
                                .size(side)
                                .clip(CircleShape)
                                .pointerInput(bmp, sidePx) {
                                    detectTransformGestures { centroid, pan, zoom, _ ->
                                        val oldEff = baseScale * scale
                                        val newScale = (scale * zoom).coerceIn(1f, 6f)
                                        val newEff = baseScale * newScale
                                        if (oldEff <= 0f || newEff <= 0f) return@detectTransformGestures
                                        val k = newEff / oldEff
                                        val center = Offset(sidePx / 2f, sidePx / 2f)
                                        val rel = centroid - center
                                        val anchored = rel - (rel - offset) * k
                                        val maxX = ((bmp.width * newEff - sidePx) / 2f).coerceAtLeast(0f)
                                        val maxY = ((bmp.height * newEff - sidePx) / 2f).coerceAtLeast(0f)
                                        scale = newScale
                                        offset = Offset(
                                            (anchored.x + pan.x).coerceIn(-maxX, maxX),
                                            (anchored.y + pan.y).coerceIn(-maxY, maxY),
                                        )
                                    }
                                }
                                .pointerInput(bmp) {
                                    detectTapGestures(onDoubleTap = {
                                        scale = 1f
                                        offset = Offset.Zero
                                    })
                                },
                        ) {
                            ComposeCanvas(Modifier.fillMaxSize()) {
                                val eff = baseScale * scale
                                withTransform({
                                    translate(sidePx / 2f + offset.x, sidePx / 2f + offset.y)
                                    scale(eff, eff, pivot = Offset.Zero)
                                    translate(-bmp.width / 2f, -bmp.height / 2f)
                                }) {
                                    drawImage(bmp.asImageBitmap(), topLeft = Offset.Zero)
                                }
                            }
                        }
                    }
                }
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "拖动或双指缩放调整范围",
                    color = Color.White.copy(alpha = 0.7f),
                    fontWeight = FontWeight.Normal,
                )
                Spacer(Modifier.weight(1f))
                val working = preparing || busy
                TextButton(
                    onClick = {
                        val bmp = bitmap ?: return@TextButton
                        if (working) return@TextButton
                        preparing = true
                        scope.launch {
                            val eff = baseScaleOf(containerPx, bmp) * scale
                            val cropped = withContext(Dispatchers.IO) {
                                runCatching { writeCroppedAvatar(context, bmp, containerPx, eff, offset) }.getOrNull()
                            }
                            preparing = false
                            if (cropped == null) failure = "头像处理失败，请重试" else onConfirm(cropped)
                        }
                    },
                    enabled = bitmap != null && !working,
                    shape = RoundedCornerShape(50),
                    colors = androidx.compose.material3.ButtonDefaults.textButtonColors(
                        containerColor = Color.White,
                        contentColor = Color.Black,
                        disabledContainerColor = Color.White.copy(alpha = 0.4f),
                        disabledContentColor = Color.Black.copy(alpha = 0.5f),
                    ),
                ) {
                    if (working) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = Color.Black,
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(if (working) "上传中" else "使用", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

private fun baseScaleOf(containerPx: Float, bitmap: Bitmap): Float =
    if (containerPx <= 0f) 1f else containerPx / minOf(bitmap.width, bitmap.height).toFloat()

/** 用 Coil 解码，保持与聊天图片一致的方向（EXIF）处理；限制到 2048 像素避免大图 OOM。 */
private suspend fun decodeForCrop(context: Context, uri: Uri): Bitmap? = runCatching {
    val request = ImageRequest.Builder(context)
        .data(uri)
        .size(2048)
        .allowHardware(false)
        .build()
    val drawable = (context.imageLoader.execute(request) as? SuccessResult)?.drawable ?: return null
    drawable.toSoftwareBitmap()
}.getOrNull()

private fun Drawable.toSoftwareBitmap(): Bitmap? {
    if (this is BitmapDrawable && bitmap != null) return bitmap
    val width = intrinsicWidth
    val height = intrinsicHeight
    if (width <= 0 || height <= 0) return null
    val target = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(target)
    setBounds(0, 0, width, height)
    draw(canvas)
    return target
}

/**
 * 按当前缩放/平移把圆形取景框内的区域裁成正方形 JPEG。
 *
 * 屏幕坐标与位图坐标的关系：`screen = center + (bmp - bmpCenter) * eff + offset`。
 */
private fun writeCroppedAvatar(
    context: Context,
    src: Bitmap,
    containerPx: Float,
    eff: Float,
    offset: Offset,
): File? {
    if (eff <= 0f || containerPx <= 0f) return null
    val sideBmp = containerPx / eff
    val side = floor(sideBmp).toInt().coerceIn(1, minOf(src.width, src.height))
    val leftF = src.width / 2f + (-containerPx / 2f - offset.x) / eff
    val topF = src.height / 2f + (-containerPx / 2f - offset.y) / eff
    val left = leftF.roundToInt().coerceIn(0, src.width - side)
    val top = topF.roundToInt().coerceIn(0, src.height - side)

    val crop = Bitmap.createBitmap(src, left, top, side, side)
    val target = minOf(640, side)
    val output = if (side == target) crop else Bitmap.createScaledBitmap(crop, target, target, true)

    val dir = File(context.cacheDir, "aim_avatar").apply { mkdirs() }
    val file = File(dir, "avatar_${System.currentTimeMillis()}.jpg")
    FileOutputStream(file).use { output.compress(Bitmap.CompressFormat.JPEG, 90, it) }

    if (output !== crop) output.recycle()
    if (crop !== src) crop.recycle()
    return file.takeIf { it.exists() && it.length() > 0L }
}