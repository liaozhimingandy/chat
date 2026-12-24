package com.aim.feature.chat

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.SurfaceTexture
import android.hardware.Camera
import android.media.CamcorderProfile
import android.media.MediaRecorder
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import com.aim.core.design.theme.AimColor

/**
 * 微信式拍摄页：打开后直接进入取景，轻点底部快门拍照，长按同一快门录像，松开发送视频。
 *
 * 不依赖系统相机 App（系统相机无法做到「同一个快门轻点拍照 + 长按录像」），
 * 使用项目已有的平台 Camera API + MediaRecorder，避免引入额外 CameraX 依赖。
 */
@Composable
fun CaptureScreen(
    onDismiss: () -> Unit,
    onCaptured: (uri: Uri, kind: String) -> Unit,
) {
    val context = LocalContext.current
    val controller = remember { CaptureCameraController(context) }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    var surfaceTexture by remember { mutableStateOf<SurfaceTexture?>(null) }
    var previewing by remember { mutableStateOf(false) }
    var previewAspect by remember { mutableStateOf(9f / 16f) }
    var frontPreview by remember { mutableStateOf(false) }
    var isBack by remember { mutableStateOf(true) }
    val isBackState = rememberUpdatedState(isBack)
    var torch by remember { mutableStateOf(false) }

    var cameraGranted by remember {
        mutableStateOf(context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var audioGranted by remember {
        mutableStateOf(context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val cam = result[Manifest.permission.CAMERA]
            ?: (context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
        val aud = result[Manifest.permission.RECORD_AUDIO]
            ?: (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
        cameraGranted = cam
        audioGranted = aud
    }

    var recording by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var seconds by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    var captured by remember { mutableStateOf<CapturedMedia?>(null) }

    LaunchedEffect(Unit) {
        if (!cameraGranted || !audioGranted) {
            permissionLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
        }
    }
    DisposableEffect(Unit) {
        onDispose { controller.release() }
    }
    LaunchedEffect(recording) {
        if (recording) {
            seconds = 0
            while (isActive) {
                delay(1000)
                seconds += 1
            }
        }
    }
    BackHandler {
        if (captured != null) {
            // 预览页返回：回到拍摄页重拍，不直接丢弃整个拍摄流程
            captured = null
        } else if (!recording && !busy) {
            if (torch) controller.setTorch(false) { }
            onDismiss()
        }
    }

    fun openCamera(back: Boolean) {
        val texture = surfaceTexture ?: return
        error = null
        previewing = false
        controller.open(
            texture = texture,
            back = back,
            onReady = { w, h, facing ->
                mainHandler.post {
                    val shortSide = minOf(w, h).toFloat()
                    val longSide = maxOf(w, h).toFloat()
                    if (shortSide > 0f && longSide > 0f) previewAspect = shortSide / longSide
                    frontPreview = facing == Camera.CameraInfo.CAMERA_FACING_FRONT
                    previewing = true
                    torch = controller.torchOn
                }
            },
            onError = { msg -> mainHandler.post { previewing = false; error = msg } },
        )
    }

    // 等 TextureView 的 SurfaceTexture 真正可用后再打开相机并启动预览。
    // 预览改用 TextureView：它参与正常的视图/Compose 合成，位于页面背景之上、按钮控件之下，
    // 不会像 SurfaceView 那样被全屏窗口/Compose 背景盖住导致取景黑屏。
    LaunchedEffect(cameraGranted, surfaceTexture, isBack) {
        if (cameraGranted && surfaceTexture != null) openCamera(isBack)
    }

    fun shootPhoto() {
        if (busy || recording || !cameraGranted) return
        if (surfaceTexture == null) return
        busy = true
        error = null
        controller.takePhoto(
            onPhoto = { file ->
                busy = false
                error = null
                torch = false
                previewing = false
                captured = CapturedMedia(Uri.fromFile(file), "image")
            },
            onError = { msg ->
                busy = false
                error = msg
            },
        )
    }

    fun startVideo() {
        if (busy || recording || !cameraGranted) return
        busy = true
        error = null
        val withAudio = audioGranted || context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        controller.startRecording(
            withAudio = withAudio,
            onStarted = {
                busy = false
                recording = true
            },
            onError = { msg ->
                busy = false
                recording = false
                error = msg
            },
        )
    }

    fun stopVideo() {
        // 可能仍在 startRecording 的异步准备阶段：不要按 recording 状态提前 return，
        // 控制器内部的 handler 队列会保证 start 先执行、stop 后执行。
        if (!recording && !busy) return
        busy = true
        controller.stopRecording(
            onVideo = { file ->
                recording = false
                busy = false
                error = null
                torch = false
                previewing = false
                captured = CapturedMedia(Uri.fromFile(file), "video")
            },
            onError = { msg ->
                recording = false
                busy = false
                error = msg
            },
        )
    }

    val previewingRef = rememberUpdatedState(previewing)
    val shootRef = rememberUpdatedState<() -> Unit> { shootPhoto() }
    val startRef = rememberUpdatedState<() -> Unit> { startVideo() }
    val stopRef = rememberUpdatedState<() -> Unit> { stopVideo() }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        val media = captured
        if (media != null) {
            CapturedMediaPreview(
                media = media,
                onCancel = { onDismiss() },
                onRetake = {
                    error = null
                    previewing = false
                    captured = null
                },
                onSend = { onCaptured(media.uri, media.kind) },
            )
        } else {
            BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
                // 预览按中心裁切铺满屏幕（类似微信取景），而不是把 16:9 画面直接拉伸变形。
                val previewModifier = if (maxWidth / maxHeight < previewAspect) {
            Modifier.height(maxHeight).width((maxHeight.value * previewAspect).dp)
        } else {
            Modifier.width(maxWidth).height((maxWidth.value / previewAspect).dp)
        }
        AndroidView(
            modifier = previewModifier.align(Alignment.Center),
            factory = { ctx ->
                TextureView(ctx).apply {
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                            surfaceTexture = st
                        }

                        override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) = Unit

                        override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                            surfaceTexture = null
                            previewing = false
                            controller.closeCamera()
                            return true
                        }

                        override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
                    }
                }
            },
            update = { view ->
                // 前置摄像头按镜像显示，符合用户照镜子取景的习惯。
                view.scaleX = if (frontPreview) -1f else 1f
            },
        )

        if (!cameraGranted) {
            Column(
                modifier = Modifier.align(Alignment.Center).padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("需要相机权限才能拍摄", color = Color.White, textAlign = TextAlign.Center)
                Spacer(Modifier.height(12.dp))
                TextButton(onClick = {
                    permissionLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
                }) { Text("授予权限", color = Color.White) }
            }
        }

        // 顶部工具条
        Row(
            modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = {
                    if (!recording && !busy) {
                        if (torch) controller.setTorch(false) { }
                        onDismiss()
                    }
                },
                enabled = !recording && !busy,
            ) {
                Icon(Icons.Rounded.Close, contentDescription = "关闭拍摄", tint = Color.White)
            }
            Spacer(Modifier.weight(1f))
            if (cameraGranted) {
                IconButton(
                    onClick = {
                        val next = !torch
                        controller.setTorch(next) { ok ->
                            mainHandler.post {
                                if (ok) torch = next else error = "当前设备不支持闪光灯"
                            }
                        }
                    },
                    enabled = !recording && !busy,
                ) {
                    Icon(if (torch) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff, contentDescription = "闪光灯", tint = Color.White)
                }
                IconButton(
                    onClick = {
                        if (!recording && !busy) {
                            val next = !isBack
                            isBack = next
                            torch = false
                            // isBack 变化会触发 LaunchedEffect 重新打开对应摄像头
                        }
                    },
                    enabled = !recording && !busy,
                ) {
                    Icon(Icons.Rounded.Cameraswitch, contentDescription = "切换摄像头", tint = Color.White)
                }
            }
        }

        // 相机尚未就绪时明确提示，避免用户只看到一片黑不知道发生了什么
        if (cameraGranted && !previewing && error == null) {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp, modifier = Modifier.size(32.dp))
                Spacer(Modifier.height(12.dp))
                Text("正在打开相机…", color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodyMedium)
            }
        }

        Column(
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(bottom = 26.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            if (recording) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(AimColorDanger))
                    Spacer(Modifier.size(8.dp))
                    Text(
                        "正在录像 %02d:%02d".format(seconds / 60, seconds % 60),
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Spacer(Modifier.height(12.dp))
            }
            error?.let { msg ->
                Text(
                    msg,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp),
                )
            }
            Box(
                modifier = Modifier
                    .size(82.dp)
                    .pointerInput(cameraGranted) {
                        if (!cameraGranted) return@pointerInput
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            val pressedAt = SystemClock.elapsedRealtime()
                            val up = withTimeoutOrNull(LONG_PRESS_MS) { waitForUpOrCancellation() }
                            val isLongPress = up == null && SystemClock.elapsedRealtime() - pressedAt >= LONG_PRESS_MS - 30
                            if (!previewingRef.value) {
                                error = "相机正在启动，请稍候"
                                return@awaitEachGesture
                            }
                            if (isLongPress) {
                                startRef.value()
                                // 等用户松手（或手势被取消）后停止录像并发送
                                waitForUpOrCancellation()
                                stopRef.value()
                            } else if (up != null) {
                                shootRef.value()
                            }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.size(72.dp).clip(CircleShape).border(4.dp, Color.White, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (busy && !recording) {
                        CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp, modifier = Modifier.size(30.dp))
                    } else {
                        Box(
                            Modifier
                                .size(if (recording) 30.dp else 56.dp)
                                .clip(if (recording) androidx.compose.foundation.shape.RoundedCornerShape(8.dp) else CircleShape)
                                .background(if (recording) AimColor.Danger else Color.White),
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                when {
                    recording -> "松开发送视频"
                    busy -> "正在处理…"
                    else -> "轻点拍照 · 长按录像"
                },
                color = Color.White.copy(alpha = 0.9f),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
            }
        }
    }
}

/** 拍摄完成后的微信式预览页：确认无误后点「发送」才真正发送，失败可选择「重拍」。 */
@Composable
private fun CapturedMediaPreview(
    media: CapturedMedia,
    onCancel: () -> Unit,
    onRetake: () -> Unit,
    onSend: () -> Unit,
) {
    val context = LocalContext.current
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (media.kind == "video") {
            val player = remember(media.uri) {
                ExoPlayer.Builder(context).build().apply {
                    setMediaItem(MediaItem.fromUri(media.uri))
                    repeatMode = androidx.media3.common.Player.REPEAT_MODE_ONE
                    playWhenReady = true
                    prepare()
                }
            }
            DisposableEffect(player) { onDispose { player.release() } }
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        this.player = player
                        useController = false
                        resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
                        setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            AsyncImage(
                model = ImageRequest.Builder(context).data(media.uri).crossfade(false).build(),
                contentDescription = "拍摄预览",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        }

        IconButton(
            onClick = onCancel,
            modifier = Modifier.align(Alignment.TopStart).statusBarsPadding().padding(8.dp),
        ) {
            Icon(Icons.Rounded.Close, contentDescription = "关闭拍摄", tint = Color.White)
        }

        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 32.dp, vertical = 24.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedButton(
                onClick = onRetake,
                shape = RoundedCornerShape(24.dp),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.85f)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                modifier = Modifier.height(46.dp),
            ) {
                Text("重拍", fontWeight = FontWeight.Medium)
            }
            Button(
                onClick = onSend,
                shape = RoundedCornerShape(24.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
                modifier = Modifier.height(46.dp),
            ) {
                Text("发送", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

private data class CapturedMedia(val uri: Uri, val kind: String)

private val AimColorDanger = AimColor.Danger
private const val LONG_PRESS_MS = 420L

/** 平台 Camera + MediaRecorder 控制器：所有相机操作串行在同一后台线程。 */
private class CaptureCameraController(private val context: Context) {
    private val thread = HandlerThread("aim-capture-camera").apply { start() }
    private val handler = Handler(thread.looper)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var camera: Camera? = null
    private var cameraId = 0
    private var facing = Camera.CameraInfo.CAMERA_FACING_BACK
    private var sensorOrientation = 90
    private var previewWidth = 0
    private var previewHeight = 0
    private var recording = false
    private var recordingStartedAt = 0L
    private var recorder: MediaRecorder? = null
    private var videoFile: File? = null
    private var torch = false
    val torchOn: Boolean get() = torch

    fun open(texture: SurfaceTexture, back: Boolean, onReady: (Int, Int, Int) -> Unit, onError: (String) -> Unit) {
        handler.post {
            releaseCameraOnly()
            val desiredFacing = if (back) Camera.CameraInfo.CAMERA_FACING_BACK else Camera.CameraInfo.CAMERA_FACING_FRONT
            val candidates = cameraCandidates(desiredFacing)
            if (candidates.isEmpty()) {
                mainHandler.post { onError("打开相机失败：未检测到摄像头") }
                return@post
            }
            var lastError: Throwable? = null
            // 依次尝试摄像头：部分机型主摄 id 不是 0，或某个 id 被系统/其他应用占用，逐个回退。
            for (id in candidates) {
                var cam: Camera? = null
                try {
                    val info = Camera.CameraInfo()
                    Camera.getCameraInfo(id, info)
                    cam = Camera.open(id)
                    val params = cam.parameters
                    val dm = context.resources.displayMetrics
                    val size = choosePreviewSize(params.supportedPreviewSizes.orEmpty(), dm.widthPixels, dm.heightPixels)
                    var chosenWidth = previewWidth
                    var chosenHeight = previewHeight
                    if (size != null) {
                        chosenWidth = size.width
                        chosenHeight = size.height
                        params.setPreviewSize(size.width, size.height)
                    }
                    val focusModes = params.supportedFocusModes.orEmpty()
                    val focusMode = when {
                        Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE in focusModes -> Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE
                        Camera.Parameters.FOCUS_MODE_CONTINUOUS_VIDEO in focusModes -> Camera.Parameters.FOCUS_MODE_CONTINUOUS_VIDEO
                        Camera.Parameters.FOCUS_MODE_AUTO in focusModes -> Camera.Parameters.FOCUS_MODE_AUTO
                        Camera.Parameters.FOCUS_MODE_FIXED in focusModes -> Camera.Parameters.FOCUS_MODE_FIXED
                        else -> null
                    }
                    if (focusMode != null) runCatching { params.focusMode = focusMode }
                    val display = if (info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT) {
                        (360 - info.orientation) % 360
                    } else info.orientation
                    runCatching { cam.setDisplayOrientation(display) }
                    // JPEG 不镜像，方向必须使用传感器原始 orientation；前置取景是镜像显示，
                    // display 角度与 JPEG/录像需要的角度相差 180°，否则前摄预览页会倒立。
                    runCatching { params.setRotation(info.orientation) }
                    if (torch) runCatching {
                        params.flashMode = Camera.Parameters.FLASH_MODE_TORCH
                    }
                    cam.parameters = params
                    cam.setPreviewTexture(texture)
                    cam.startPreview()
                    camera = cam
                    cameraId = id
                    facing = info.facing
                    sensorOrientation = info.orientation
                    previewWidth = chosenWidth
                    previewHeight = chosenHeight
                    mainHandler.post { onReady(chosenWidth, chosenHeight, info.facing) }
                    return@post
                } catch (t: Throwable) {
                    lastError = t
                    if (cam != null) {
                        runCatching { cam.setPreviewCallback(null) }
                        runCatching { cam.stopPreview() }
                        runCatching { cam.release() }
                    }
                    camera = null
                }
            }
            mainHandler.post { onError("打开相机失败：${lastError?.message ?: "设备不支持或权限被拒绝"}") }
        }
    }

    fun closeCamera() {
        handler.post { releaseCameraOnly() }
    }

    fun setTorch(on: Boolean, onResult: (Boolean) -> Unit) {
        handler.post {
            val cam = camera
            if (cam == null) {
                mainHandler.post { onResult(false) }
                return@post
            }
            val ok = runCatching {
                val p = cam.parameters
                if (on && p.flashMode == Camera.Parameters.FLASH_MODE_TORCH) {
                    true
                } else {
                    p.flashMode = if (on) Camera.Parameters.FLASH_MODE_TORCH else Camera.Parameters.FLASH_MODE_OFF
                    cam.parameters = p
                    true
                }
            }.getOrDefault(false)
            if (ok) torch = on
            mainHandler.post { onResult(ok) }
        }
    }

    fun takePhoto(onPhoto: (File) -> Unit, onError: (String) -> Unit) {
        handler.post {
            val cam = camera
            if (cam == null || recording) {
                mainHandler.post { onError("相机未准备好，请稍后重试") }
                return@post
            }
            try {
                val file = newCameraFile("photo_", ".jpg")
                cam.takePicture(null, null, Camera.PictureCallback { data, _ ->
                    if (data == null || data.isEmpty()) {
                        mainHandler.post { onError("拍照失败，请重试") }
                        return@PictureCallback
                    }
                    val saved = runCatching {
                        FileOutputStream(file).use { it.write(data) }
                        file.length() > 0
                    }.getOrDefault(false)
                    handler.post {
                        if (!recording) runCatching { cam.startPreview() }
                        mainHandler.post {
                            if (saved) onPhoto(file) else {
                                file.delete()
                                onError("保存照片失败，请检查存储空间")
                            }
                        }
                    }
                })
            } catch (t: Throwable) {
                mainHandler.post { onError("拍照失败：${t.message ?: "未知错误"}") }
            }
        }
    }

    fun startRecording(withAudio: Boolean, onStarted: () -> Unit, onError: (String) -> Unit) {
        handler.post {
            val cam = camera
            if (cam == null) {
                mainHandler.post { onError("相机未准备好，请稍后重试") }
                return@post
            }
            if (recording) {
                mainHandler.post { onError("正在录像中") }
                return@post
            }
            var rec: MediaRecorder? = null
            try {
                cam.unlock()
                val file = newCameraFile("video_", ".mp4")
                rec = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) MediaRecorder(context) else @Suppress("DEPRECATION") MediaRecorder()
                rec.setCamera(cam)
                if (withAudio) rec.setAudioSource(MediaRecorder.AudioSource.MIC)
                rec.setVideoSource(MediaRecorder.VideoSource.CAMERA)
                rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                val profile: CamcorderProfile? = try {
                    if (CamcorderProfile.hasProfile(cameraId, CamcorderProfile.QUALITY_480P)) {
                        CamcorderProfile.get(cameraId, CamcorderProfile.QUALITY_480P)
                    } else if (CamcorderProfile.hasProfile(cameraId, CamcorderProfile.QUALITY_LOW)) {
                        CamcorderProfile.get(cameraId, CamcorderProfile.QUALITY_LOW)
                    } else null
                } catch (_: Throwable) {
                    null
                }
                val videoSize: Pair<Int, Int> = profile?.let { p: CamcorderProfile -> Pair(p.videoFrameWidth, p.videoFrameHeight) }
                    ?: chooseVideoSize(cam.parameters.supportedVideoSizes.orEmpty()) ?: Pair(640, 480)
                val frameRate = profile?.videoFrameRate?.takeIf { it > 0 } ?: 30
                rec.setVideoSize(videoSize.first, videoSize.second)
                runCatching { rec.setVideoFrameRate(frameRate) }
                rec.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
                rec.setVideoEncodingBitRate(profile?.videoBitRate?.takeIf { it > 0 } ?: 2_000_000)
                if (withAudio) {
                    rec.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                    rec.setAudioSamplingRate(profile?.audioSampleRate?.takeIf { it > 0 } ?: 44_100)
                    rec.setAudioEncodingBitRate(profile?.audioBitRate?.takeIf { it > 0 } ?: 96_000)
                    rec.setAudioChannels(1)
                }
                // 录像与 JPEG 一样不镜像，方向提示直接使用传感器原始 orientation。
                rec.setOrientationHint(sensorOrientation)
                rec.setOutputFile(file.absolutePath)
                rec.prepare()
                rec.start()
                recorder = rec
                videoFile = file
                recording = true
                recordingStartedAt = SystemClock.elapsedRealtime()
                mainHandler.post { onStarted() }
            } catch (t: Throwable) {
                runCatching { rec?.reset() }
                runCatching { rec?.release() }
                recorder = null
                runCatching { cam.lock() }
                runCatching { cam.startPreview() }
                mainHandler.post { onError("录像失败：${t.javaClass.simpleName}${t.message?.let { "：$it" } ?: ""}") }
            }
        }
    }

    fun stopRecording(onVideo: (File) -> Unit, onError: (String) -> Unit) {
        handler.post {
            if (!recording) {
                mainHandler.post { onError("录像时间太短，请长按录像") }
                return@post
            }
            val rec = recorder
            val file = videoFile
            recorder = null
            videoFile = null
            recording = false
            // 保证至少录制约 0.9 秒，避免松手太快 MediaRecorder.stop() 抛异常
            val elapsed = SystemClock.elapsedRealtime() - recordingStartedAt
            if (elapsed < 900L) SystemClock.sleep(900L - elapsed)
            val stopped = runCatching { rec?.stop() }.isSuccess
            runCatching { rec?.reset() }
            runCatching { rec?.release() }
            val cam = camera
            if (cam != null) {
                runCatching { cam.lock() }
                runCatching { cam.startPreview() }
            }
            if (stopped && file != null && file.exists() && file.length() > 0) {
                mainHandler.post { onVideo(file) }
            } else {
                runCatching { file?.delete() }
                mainHandler.post { onError("录像时间太短，请长按录像") }
            }
        }
    }

    fun release() {
        handler.post {
            if (recording) {
                runCatching { recorder?.stop() }
                recording = false
            }
            runCatching { recorder?.reset() }
            runCatching { recorder?.release() }
            recorder = null
            runCatching { videoFile?.delete() }
            videoFile = null
            releaseCameraOnly()
            thread.quitSafely()
        }
    }

    private fun releaseCameraOnly() {
        val cam = camera
        camera = null
        if (cam != null) {
            runCatching { cam.setPreviewCallback(null) }
            runCatching { cam.stopPreview() }
            runCatching { cam.release() }
        }
    }

    private fun newCameraFile(prefix: String, suffix: String): File {
        val dir = File(context.cacheDir, "camera").apply { mkdirs() }
        return File(dir, "${prefix}${System.currentTimeMillis()}$suffix")
    }

    private fun cameraCandidates(desiredFacing: Int): List<Int> {
        val count = runCatching { Camera.getNumberOfCameras() }.getOrDefault(0)
        if (count <= 0) return listOf(0)
        val preferred = mutableListOf<Int>()
        val fallback = mutableListOf<Int>()
        for (i in 0 until count) {
            val info = Camera.CameraInfo()
            val ok = runCatching { Camera.getCameraInfo(i, info) }.isSuccess
            if (ok && info.facing == desiredFacing) preferred += i else fallback += i
        }
        // 明确要前置/后置时，只使用对应朝向的摄像头；不能让前置打开失败后静默回退到后置，
        // 否则用户点「切换摄像头」看起来像完全没反应。
        return if (preferred.isNotEmpty()) preferred else fallback
    }

    private fun choosePreviewSize(sizes: List<Camera.Size>, viewWidth: Int, viewHeight: Int): Camera.Size? {
        if (sizes.isEmpty()) return null
        val target = if (viewWidth > 0) viewHeight.toFloat() / viewWidth.toFloat() else 16f / 9f
        val capped = sizes.filter { maxOf(it.width, it.height) <= 1920 && minOf(it.width, it.height) <= 1080 }.ifEmpty { sizes }
        val bestDiff = capped.minOf { s ->
            val aspect = maxOf(s.width, s.height).toFloat() / minOf(s.width, s.height).toFloat()
            abs(aspect - target)
        }
        val near = capped.filter { s ->
            val aspect = maxOf(s.width, s.height).toFloat() / minOf(s.width, s.height).toFloat()
            abs(aspect - target) <= bestDiff + 0.05f
        }
        return near.filter { it.width * it.height <= 1280 * 720 }.maxByOrNull { it.width * it.height }
            ?: near.minByOrNull { it.width * it.height }
            ?: capped.first()
    }

    private fun chooseVideoSize(sizes: List<Camera.Size>): Pair<Int, Int>? {
        if (sizes.isEmpty()) return null
        // Camera1 的 supportedVideoSizes 是横向（width >= height）尺寸，按横向传给 MediaRecorder，
        // 竖屏方向通过 setOrientationHint 写入；不要把宽高对调，否则部分机型 prepare 直接失败。
        val cap = sizes.filter { it.width * it.height <= 1280 * 720 }.ifEmpty { sizes }
        val chosen = cap.filter { it.width >= it.height }.maxByOrNull { it.width * it.height }
            ?: cap.maxByOrNull { it.width * it.height }
            ?: return null
        return maxOf(chosen.width, chosen.height) to minOf(chosen.width, chosen.height)
    }
}