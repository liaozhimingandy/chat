package com.alsoapp.im

import android.Manifest
import android.content.pm.PackageManager
import android.hardware.Camera
import android.os.Handler
import android.os.Looper
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.compose.rememberLauncherForActivityResult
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
import androidx.compose.runtime.setValue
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
import com.google.zxing.common.HybridBinarizer
import java.util.concurrent.atomic.AtomicBoolean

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
    var torchControl by remember { mutableStateOf<((Boolean) -> Boolean)?>(null) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        if (!ok) error = "需要相机权限才能使用扫一扫"
    }

    LaunchedEffect(Unit) {
        if (!granted) permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (granted) {
            QrCameraPreview(
                modifier = Modifier.fillMaxSize(),
                paused = result != null,
                onTorchReady = { torchControl = it },
                onDecoded = { text -> if (result == null) result = text },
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
                    "将二维码放入框内，即可自动扫描",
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
        if (!loginTicket.isNullOrBlank()) {
            result = null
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

@Composable
private fun QrCameraPreview(
    modifier: Modifier,
    paused: Boolean,
    onTorchReady: ((Boolean) -> Boolean) -> Unit,
    onDecoded: (String) -> Unit,
    onError: (String) -> Unit,
) {
    val context = LocalContext.current
    val reader = remember {
        MultiFormatReader().apply {
            setHints(
                mapOf(
                    DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                    DecodeHintType.TRY_HARDER to true,
                ),
            )
        }
    }
    val lastAttempt = remember { java.util.concurrent.atomic.AtomicLong(0L) }
    val busy = remember { AtomicBoolean(false) }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    var cameraRef by remember { mutableStateOf<Camera?>(null) }
    var pausedState by remember { mutableStateOf(paused) }
    pausedState = paused

    DisposableEffect(Unit) {
        onDispose {
            runCatching { cameraRef?.setPreviewCallback(null) }
            runCatching { cameraRef?.stopPreview() }
            runCatching { cameraRef?.release() }
            cameraRef = null
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            SurfaceView(ctx).apply {
                holder.addCallback(object : SurfaceHolder.Callback {
                    private var camera: Camera? = null
                    private var previewWidth = 0
                    private var previewHeight = 0

                    override fun surfaceCreated(holder: SurfaceHolder) {
                        try {
                            @Suppress("DEPRECATION")
                            val cam = Camera.open()
                            camera = cam
                            cameraRef = cam
                            val params = cam.parameters
                            val previewSize = params.supportedPreviewSizes
                                ?.filter { it.width <= 1920 && it.height <= 1080 }
                                ?.minByOrNull { kotlin.math.abs(it.width * it.height - 1280 * 720) }
                                ?: params.supportedPreviewSizes?.firstOrNull()
                            if (previewSize != null) {
                                previewWidth = previewSize.width
                                previewHeight = previewSize.height
                                params.setPreviewSize(previewWidth, previewHeight)
                            }
                            runCatching {
                                params.focusMode = if (params.supportedFocusModes?.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE) == true) {
                                    Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE
                                } else Camera.Parameters.FOCUS_MODE_AUTO
                            }
                            runCatching { cam.setDisplayOrientation(90) }
                            cam.parameters = params
                            cam.setPreviewDisplay(holder)
                            cam.setPreviewCallback { data, _ ->
                                if (pausedState || data == null || previewWidth == 0 || previewHeight == 0) return@setPreviewCallback
                                val now = System.currentTimeMillis()
                                if (now - lastAttempt.get() < 250L) return@setPreviewCallback
                                if (!lastAttempt.compareAndSet(lastAttempt.get(), now)) return@setPreviewCallback
                                if (!busy.compareAndSet(false, true)) return@setPreviewCallback
                                try {
                                    val ySize = previewWidth * previewHeight
                                    if (data.size < ySize) return@setPreviewCallback
                                    val source = PlanarYUVLuminanceSource(data, previewWidth, previewHeight, 0, 0, previewWidth, previewHeight, false)
                                    val decoded = runCatching { reader.decode(BinaryBitmap(HybridBinarizer(source))) }
                                        .recoverCatching { reader.decode(BinaryBitmap(HybridBinarizer(source.rotateCounterClockwise()))) }
                                        .getOrNull()
                                    val text = decoded?.text?.trim()
                                    if (!text.isNullOrBlank()) mainHandler.post { onDecoded(text) }
                                } finally {
                                    busy.set(false)
                                }
                            }
                            cam.startPreview()
                            onTorchReady { on ->
                                runCatching {
                                    val p = cam.parameters
                                    p.flashMode = if (on) Camera.Parameters.FLASH_MODE_TORCH else Camera.Parameters.FLASH_MODE_OFF
                                    cam.parameters = p
                                }.isSuccess
                            }
                        } catch (t: Throwable) {
                            onError("打开相机失败：${t.message ?: "设备不支持或权限被拒绝"}")
                        }
                    }

                    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                        // 预览必须铺满整个取景区域：按控件宽高比挑最接近的预览尺寸，
                        // 再用 setFixedSize 让 SurfaceView 缓冲铺满，否则右侧会漏出白底，
                        // 白字提示与扫码框在白底上完全看不见。
                        val cam = camera
                        if (cam != null && width > 0 && height > 0) {
                            runCatching {
                                val params = cam.parameters
                                // 竖屏下 setDisplayOrientation(90)，缓冲的高宽对应屏幕的宽高
                                val target = height.toFloat() / width
                                val best = params.supportedPreviewSizes
                                    ?.filter { it.width > 0 }
                                    ?.minByOrNull { kotlin.math.abs(it.height.toFloat() / it.width - target) }
                                if (best != null) {
                                    previewWidth = best.width
                                    previewHeight = best.height
                                    params.setPreviewSize(best.width, best.height)
                                    cam.parameters = params
                                    holder.setFixedSize(best.width, best.height)
                                }
                            }
                        }
                        runCatching { cam?.startPreview() }
                    }

                    override fun surfaceDestroyed(holder: SurfaceHolder) {
                        runCatching { camera?.setPreviewCallback(null) }
                        runCatching { camera?.stopPreview() }
                        runCatching { camera?.release() }
                        if (cameraRef === camera) cameraRef = null
                        camera = null
                    }
                })
            }
        },
    )
}