package com.alsoapp.im

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.hardware.Camera
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.aim.core.common.QrParseResult
import com.aim.core.common.QrProtocol
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Real camera QR scanner backed by ZXing core and the platform camera preview.
 * Every scan must pass QrProtocol validation and, for AIM payloads, server-side resolution.
 * Legacy `aim://user/<id>` / `aim://group/<id>` payloads are rejected as unsafe, and because the
 * current AIM SDK/Server exposes no QR resolve API, valid protocol tokens are blocked with a
 * clear notice instead of jumping directly to a user or group.
 */
@Suppress("UNUSED_PARAMETER")
@Composable
fun ScanScreen(
    onBack: () -> Unit,
    onOpenUser: (String) -> Unit,
    onOpenGroup: (String) -> Unit,
    onLoginTicket: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var granted by remember { mutableStateOf(context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    var result by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var torch by remember { mutableStateOf(false) }
    var galleryLoading by remember { mutableStateOf(false) }
    // 扫到登录二维码后导航到确认页期间保持暂停，避免相机在转场瞬间重复解码把同一张票扫两次
    var navigating by remember { mutableStateOf(false) }
    var torchControl by remember { mutableStateOf<((Boolean) -> Boolean)?>(null) }
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && navigating) {
                // 从登录确认页返回，恢复相机继续扫码
                navigating = false
                result = null
                error = null
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        if (!ok) error = "需要相机权限才能使用扫一扫"
    }
    val galleryPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            galleryLoading = true
            error = null
            scope.launch {
                val text = withContext(Dispatchers.IO) {
                    runCatching { decodeQrFromImage(context, uri) }.getOrNull()
                }
                galleryLoading = false
                if (text.isNullOrBlank()) {
                    error = "未在图片中识别到二维码，请换一张更清晰的图片"
                } else {
                    result = text
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        if (!granted) permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (granted) {
            QrCameraPreview(
                modifier = Modifier.fillMaxSize(),
                paused = result != null || navigating || galleryLoading,
                onTorchReady = { torchControl = it },
                onDecoded = { text -> if (result == null && !navigating && !galleryLoading) result = text },
                onError = { msg -> error = msg },
            )
        } else {
            Text(
                error ?: "正在请求相机权限…",
                color = Color.White,
                textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.Center).padding(32.dp),
            )
            TextButton(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }, modifier = Modifier.align(Alignment.Center).padding(top = 96.dp)) {
                Text("授予相机权限")
            }
        }

        // Top bar
        Column(Modifier.fillMaxWidth().statusBarsPadding()) {
            androidx.compose.foundation.layout.Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回", tint = Color.White) }
                Text("扫一扫", style = MaterialTheme.typography.titleLarge, color = Color.White, modifier = Modifier.weight(1f))
                // 从本地图库选择图片识别二维码（支持直接扫保存下来的登录二维码/聊天截图）
                IconButton(
                    onClick = {
                        if (!galleryLoading) {
                            error = null
                            galleryPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }
                    },
                    enabled = !galleryLoading,
                ) {
                    Icon(Icons.Rounded.PhotoLibrary, contentDescription = "从相册选择", tint = Color.White)
                }
                if (granted) {
                    IconButton(onClick = {
                        val next = !torch
                        val applied = torchControl?.invoke(next) ?: false
                        if (applied) torch = next else error = "当前设备不支持闪光灯"
                    }) {
                        Icon(if (torch) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff, contentDescription = "闪光灯", tint = Color.White)
                    }
                }
            }
        }

        // Viewfinder frame
        if (granted) {
            Box(
                Modifier.align(Alignment.Center).size(240.dp)
                    .border(2.dp, Color.White.copy(alpha = 0.9f), RoundedCornerShape(18.dp)),
            )
        }

        if (error != null && granted) {
            Text(
                error ?: "",
                color = Color.White,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 96.dp, start = 24.dp, end = 24.dp),
                textAlign = TextAlign.Center,
            )
        }
        if (granted) {
            // 提示文案压在实时预览上：加深色半透明底，避免浅色画面（白墙等）里白字看不见
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 52.dp, start = 32.dp, end = 32.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color.Black.copy(alpha = 0.35f))
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Text(
                    if (galleryLoading) "正在识别相册图片…" else "将二维码放入框内自动扫描，也可从右上角相册选图",
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }

    // 网页/桌面端登录二维码：aim://login?ticket=...。这类二维码不是好友/群码，
    // 必须交给服务端校验后再由用户确认，所以先跳转到确认页，不在这里展示内容。
    val loginTicket = remember(result) { result?.let { com.aim.core.common.LoginTicket.parse(it) } }
    LaunchedEffect(loginTicket) {
        if (!loginTicket.isNullOrBlank() && !navigating) {
            navigating = true
            error = null
            onLoginTicket(loginTicket)
        }
    }

    result?.takeIf { loginTicket.isNullOrBlank() }?.let { text ->
        val parsed = remember(text) { QrProtocol.parse(text) }
        AlertDialog(
            onDismissRequest = { result = null },
            title = {
                Text(
                    when (parsed) {
                        is QrParseResult.Valid -> if (parsed.type == com.aim.core.common.QrType.USER) "个人二维码" else "群聊二维码"
                        is QrParseResult.Invalid -> "无法识别二维码"
                    },
                )
            },
            text = {
                Column {
                    when (parsed) {
                        is QrParseResult.Valid -> {
                            Text("二维码协议格式有效（v${parsed.version}），但服务端尚未提供二维码解析与验证接口，无法安全确认真实用户或群资料，已阻止直接跳转。", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "需要 Server 提供 POST /qr/resolve（校验随机标识、签名、有效期、撤销状态并返回真实资料/关系）后才能继续。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                        is QrParseResult.Invalid -> {
                            Text(parsed.reason, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "为避免伪造或绕过好友/群权限，客户端不会仅凭二维码内容直接添加好友或加入群聊。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { result = null }) { Text("继续扫描") }
            },
            dismissButton = {
                TextButton(onClick = {
                    clipboard.setText(AnnotatedString(text.take(512)))
                    result = null
                }) { Text("复制内容") }
            },
            shape = RoundedCornerShape(20.dp),
        )
    }
}

/**
 * 选择相机预览尺寸。
 *
 * 规则（修复扫一扫「没反应」）：旧实现用 `预览.height / 预览.width` 去匹配竖屏控件的
 * `高 / 宽`，方向写反了，结果会选到 1728x1728 这类方形/高分辨率尺寸，再被拉伸铺满
 * 竖屏（约 2.2 倍纵向拉伸），二维码严重变形 + 解码耗时长，ZXing 一直识别不出来。
 *
 * 这里按正确方向计算：缓冲是横屏 W x H，旋转 90° 后显示的高宽比 = 长边 / 短边，
 * 与控件竖屏的 `高 / 宽` 越接近，拉伸越小；在比例接近的尺寸里选不超过 720p 的最大分辨率，
 * 保证画面清晰的同时每帧解码耗时可控。
 */
internal fun pickPreviewSize(sizes: List<Camera.Size>, viewWidth: Int, viewHeight: Int): Camera.Size? {
    val wanted = pickPreviewDimensions(sizes.map { it.width to it.height }, viewWidth, viewHeight) ?: return null
    return sizes.firstOrNull { it.width == wanted.first && it.height == wanted.second }
}

/** [pickPreviewSize] 的纯计算版本，便于单元测试。 */
internal fun pickPreviewDimensions(sizes: List<Pair<Int, Int>>, viewWidth: Int, viewHeight: Int): Pair<Int, Int>? {
    if (sizes.isEmpty()) return null
    if (viewWidth <= 0 || viewHeight <= 0) return sizes.first()
    val target = viewHeight.toFloat() / viewWidth.toFloat()
    class Cand(val size: Pair<Int, Int>, val long: Int, val short: Int, val aspect: Float, val area: Long)
    val all = sizes.filter { it.first > 0 && it.second > 0 }.map {
        val lw = maxOf(it.first, it.second)
        val sh = minOf(it.first, it.second)
        Cand(it, lw, sh, lw.toFloat() / sh.toFloat(), lw.toLong() * sh.toLong())
    }
    if (all.isEmpty()) return null
    // 单帧不超过 1080p，避免超高分辨率帧拖慢解码
    val capped = all.filter { it.long <= 1920 && it.short <= 1080 && it.area <= 1920L * 1080L }.ifEmpty { all }
    val bestScore = capped.minOf { kotlin.math.abs(it.aspect - target) }
    val near = capped.filter { kotlin.math.abs(it.aspect - target) <= bestScore + 0.05f }
    val fast = near.filter { it.area <= 1280L * 720L }
    return (fast.maxByOrNull { it.area } ?: near.minByOrNull { it.area } ?: capped.first()).size
}

@Composable
private fun QrCameraPreview(
    modifier: Modifier,
    paused: Boolean,
    onTorchReady: ((Boolean) -> Boolean) -> Unit,
    onDecoded: (String) -> Unit,
    onError: (String) -> Unit,
) {
    val pausedState = rememberUpdatedState(paused)
    val onDecodedState = rememberUpdatedState(onDecoded)
    val onErrorState = rememberUpdatedState(onError)
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    // 相机打开/配置/预览回调/ZXing 解码全部放在独立线程：旧实现在主线程打开相机，
    // setPreviewCallback 也回调到主线程，每 250ms 的大帧解码会卡住 UI。
    val cameraThread = remember { HandlerThread("aim-qr-camera").apply { start() } }
    val cameraHandler = remember { Handler(cameraThread.looper) }
    val cameraRef = remember { AtomicReference<Camera?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            cameraHandler.post {
                cameraRef.getAndSet(null)?.let { cam ->
                    runCatching { cam.setPreviewCallback(null) }
                    runCatching { cam.stopPreview() }
                    runCatching { cam.release() }
                }
            }
            cameraThread.quitSafely()
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            SurfaceView(ctx).apply {
                holder.addCallback(object : SurfaceHolder.Callback {
                    private var previewWidth = 0
                    private var previewHeight = 0
                    private val reader = MultiFormatReader().apply {
                        setHints(
                            mapOf(
                                DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                                DecodeHintType.TRY_HARDER to true,
                            ),
                        )
                    }
                    private val lastAttempt = AtomicLong(0L)
                    private val busy = AtomicBoolean(false)

                    @Volatile
                    private var surfaceAlive = false

                    private fun setupCamera(holder: SurfaceHolder) {
                        if (!surfaceAlive) return
                        try {
                            @Suppress("DEPRECATION")
                            val cam = Camera.open()
                            cameraRef.set(cam)
                            val params = cam.parameters
                            val size = pickPreviewSize(params.supportedPreviewSizes.orEmpty(), this@apply.width, this@apply.height)
                            if (size != null) {
                                previewWidth = size.width
                                previewHeight = size.height
                                params.setPreviewSize(size.width, size.height)
                            }
                            runCatching {
                                params.focusMode = if (params.supportedFocusModes?.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE) == true) {
                                    Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE
                                } else Camera.Parameters.FOCUS_MODE_AUTO
                            }
                            runCatching {
                                val info = Camera.CameraInfo()
                                Camera.getCameraInfo(0, info)
                                val display = if (info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT) {
                                    (360 - info.orientation) % 360
                                } else info.orientation
                                cam.setDisplayOrientation(display)
                            }
                            cam.parameters = params
                            cam.setPreviewDisplay(holder)
                            cam.setPreviewCallback { data, _ -> onPreviewFrame(data) }
                            cam.startPreview()
                            android.util.Log.i("QrScan", "camera ready preview=${previewWidth}x$previewHeight view=${this@apply.width}x${this@apply.height}")
                            mainHandler.post {
                                onTorchReady { on ->
                                    cameraHandler.post {
                                        runCatching {
                                            val p = cam.parameters
                                            p.flashMode = if (on) Camera.Parameters.FLASH_MODE_TORCH else Camera.Parameters.FLASH_MODE_OFF
                                            cam.parameters = p
                                        }
                                    }
                                    true
                                }
                            }
                        } catch (t: Throwable) {
                            android.util.Log.w("QrScan", "open camera failed: ${t.message}")
                            mainHandler.post { onErrorState.value("打开相机失败：${t.message ?: "设备不支持或权限被拒绝"}") }
                        }
                    }

                    private fun onPreviewFrame(data: ByteArray?) {
                        if (pausedState.value || data == null || previewWidth == 0 || previewHeight == 0) return
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastAttempt.get() < 250L) return
                        lastAttempt.set(now)
                        if (!busy.compareAndSet(false, true)) return
                        try {
                            val ySize = previewWidth * previewHeight
                            if (data.size < ySize) return
                            val source = PlanarYUVLuminanceSource(data, previewWidth, previewHeight, 0, 0, previewWidth, previewHeight, false)
                            val text = decodeQrFrame(reader, source)
                            if (!text.isNullOrBlank()) {
                                android.util.Log.i("QrScan", "decoded len=${text.length}")
                                mainHandler.post { onDecodedState.value(text) }
                            }
                        } catch (_: Throwable) {
                            // 解码失败（多半是当前帧没有二维码）直接忽略，等下一帧
                        } finally {
                            busy.set(false)
                        }
                    }

                    override fun surfaceCreated(holder: SurfaceHolder) {
                        surfaceAlive = true
                        cameraHandler.post { setupCamera(holder) }
                    }

                    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                        // 预览尺寸已按控件宽高比在 setupCamera 里选好，这里只确保预览处于运行状态
                        cameraHandler.post {
                            cameraRef.get()?.let { cam -> runCatching { cam.startPreview() } }
                        }
                    }

                    override fun surfaceDestroyed(holder: SurfaceHolder) {
                        surfaceAlive = false
                        cameraHandler.post {
                            cameraRef.getAndSet(null)?.let { cam ->
                                runCatching { cam.setPreviewCallback(null) }
                                runCatching { cam.stopPreview() }
                                runCatching { cam.setPreviewDisplay(null) }
                                runCatching { cam.release() }
                            }
                        }
                    }
                })
            }
        },
    )
}

/** 从本地图库图片识别二维码：先降采样避免大图 OOM，再依次尝试 0/90/180/270 度旋转。 */
internal fun decodeQrFromImage(context: Context, uri: Uri): String? {
    val resolver = context.contentResolver
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    runCatching { resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) } }
    var sample = 1
    val longEdge = maxOf(bounds.outWidth, bounds.outHeight)
    while (longEdge / sample > 1600) sample *= 2
    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
    val decoded = runCatching { resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } }.getOrNull() ?: return null
    val reader = MultiFormatReader().apply {
        setHints(
            mapOf(
                DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                DecodeHintType.TRY_HARDER to true,
            ),
        )
    }
    var current: Bitmap = decoded
    try {
        repeat(4) { attempt ->
            val w = current.width
            val h = current.height
            if (w > 0 && h > 0) {
                val pixels = IntArray(w * h)
                current.getPixels(pixels, 0, w, 0, 0, w, h)
                val source = RGBLuminanceSource(w, h, pixels)
                val text = runCatching {
                    reader.decodeWithState(BinaryBitmap(HybridBinarizer(source))).text?.trim()
                }.getOrNull()
                if (!text.isNullOrBlank()) return text
                runCatching { reader.reset() }
            }
            if (attempt < 3) {
                val rotated = runCatching {
                    Bitmap.createBitmap(current, 0, 0, w, h, Matrix().apply { postRotate(90f) }, true)
                }.getOrNull() ?: return@repeat
                if (rotated !== current && current !== decoded) current.recycle()
                current = rotated
            }
        }
    } finally {
        if (current !== decoded) runCatching { current.recycle() }
        runCatching { decoded.recycle() }
    }
    return null
}

/** 依次尝试 0° / 90° / 180° / 270°，兼容横屏缓冲与竖屏画面（相机传感器通常旋转 90°）。 */
internal fun decodeQrFrame(reader: MultiFormatReader, source: PlanarYUVLuminanceSource): String? {
    var current: com.google.zxing.LuminanceSource = source
    repeat(4) { attempt ->
        runCatching {
            val bitmap = BinaryBitmap(HybridBinarizer(current))
            reader.decodeWithState(bitmap).text?.trim()
        }.getOrNull()?.takeIf { it.isNotBlank() }?.let { return it }
        runCatching { reader.reset() }
        if (attempt < 3) current = current.rotateCounterClockwise()
    }
    return null
}