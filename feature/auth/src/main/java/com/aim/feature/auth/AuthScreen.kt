package com.aim.feature.auth

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.aim.core.design.components.AimInfoBanner
import com.aim.core.design.components.AimLoading
import com.aim.core.design.components.AimPrimaryButton
import com.aim.core.design.components.AimTextField
import com.aim.core.design.theme.AimColor
import com.aim.core.design.theme.AimShapes
import com.aim.core.sdk.SessionState
import java.io.File

/**
 * 登录页：一张全屏背景图 + 应用图标和名称 + 隐私勾选 + 一个主题色登录按钮。
 *
 * - 名称取自 `@string/app_name`，由构建环境决定（测试环境「AIM测试版」/ 生产环境「AIM」）；
 * - 背景图替换方式（运维不需要重新编译）：
 *   1. 首选 `Android/data/com.alsoapp.aim/files/login/login_bg.jpg`（或 .png / .webp），
 *      adb push 或文件管理器放进去即可，重新进入登录页就生效；
 *   2. 其次 `data/data` 内部目录同名文件（系统级运维可写入）；
 *   3. 都没有时使用随包内置的 `login_bg_default.jpg`；
 * - 必须勾选《用户协议》《隐私政策》才能登录；
 * - 右上角「设置」只出现在测试（debug）包：访问令牌登录 + 服务端地址配置。
 */
@Composable
fun AuthScreen(
    appName: String = "AIM",
    allowEndpointEdit: Boolean = false,
    onOpenTerms: (() -> Unit)? = null,
    onOpenPrivacy: (() -> Unit)? = null,
    viewModel: AuthViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    val form = state.form
    val context = LocalContext.current
    val background = remember { loadLoginBackground(context) }
    val appIcon = remember { loadAppIcon(context) }
    // 全屏背景需要系统栏跟着变深色 + 亮色图标，否则顶部/底部会留白条
    DarkSystemBars()

    Box(Modifier.fillMaxSize().background(AimColor.AuthBackground)) {
        // 背景图 + 压暗渐变：保证文字/按钮在任何底图上都清晰
        if (background != null) {
            Image(
                bitmap = background.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to AimColor.AuthScrim.copy(alpha = 0.55f),
                        0.38f to AimColor.AuthScrim.copy(alpha = 0.30f),
                        0.70f to AimColor.AuthScrim.copy(alpha = 0.70f),
                        1f to AimColor.AuthScrim.copy(alpha = 0.90f),
                    ),
                ),
        )

        // 仅测试（debug）包出现设置入口；生产包不暴露任何环境配置
        if (allowEndpointEdit) {
            IconButton(
                onClick = viewModel::toggleServerConfig,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(top = 4.dp, end = 8.dp),
            ) {
                Icon(
                    Icons.Rounded.Settings,
                    contentDescription = "设置",
                    tint = Color.White.copy(alpha = if (form.showServerConfig) 1f else 0.72f),
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(72.dp))

            // 品牌区：只放图标 + 名称，尽量简洁
            AppIconBadge(appIcon)
            Spacer(Modifier.height(16.dp))
            Text(
                appName,
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
            )

            Spacer(Modifier.height(44.dp))

            if (state.session is SessionState.Loading) {
                AimLoading("正在恢复登录状态…", modifier = Modifier.height(120.dp))
            } else {
                val sessionError = (state.session as? SessionState.SignedOut)?.error
                val fromForm = form.message != null
                val message = form.message ?: sessionError
                if (message != null) {
                    AimInfoBanner(
                        message,
                        tone = com.aim.core.design.components.AimBannerTone.ERROR,
                        actionLabel = "关闭",
                        onAction = viewModel::clearMessage,
                        // 表单的一次性提示按统一时长自动收起；但「为什么被退回登录页」（如登录已过期、
                        // 账号在其他设备登录）需要让用户看清，保持显示直到手动关闭或重新登录。
                        autoDismissMs = if (fromForm) com.aim.core.common.AimHints.durationMs else 0,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(12.dp))
                }
                if (form.info != null) {
                    AimInfoBanner(
                        form.info ?: "",
                        tone = com.aim.core.design.components.AimBannerTone.SUCCESS,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(12.dp))
                }

                // 主入口：只有「使用 Alsoapp 账户登录」，用主题色
                LoginButton(
                    text = if (form.busy) "正在登录…" else "使用 Alsoapp 账户登录",
                    loading = form.busy,
                    onClick = {
                        if (!form.privacyAccepted) {
                            viewModel.requirePrivacyConsent()
                            return@LoginButton
                        }
                        val activity = context.findActivity()
                        if (activity == null) viewModel.onLogtoUnavailable() else viewModel.loginWithLogto(activity)
                    },
                )

                Spacer(Modifier.height(14.dp))

                PrivacyConsentRow(
                    checked = form.privacyAccepted,
                    onCheckedChange = viewModel::setPrivacyAccepted,
                    onOpenTerms = onOpenTerms,
                    onOpenPrivacy = onOpenPrivacy,
                )
            }

            // 开发调试面板：令牌登录 + 服务端地址（仅 debug 包）
            if (allowEndpointEdit && form.showServerConfig) {
                Spacer(Modifier.height(18.dp))
                DebugPanel(
                    state = form,
                    onUserID = viewModel::setUserID,
                    onToken = viewModel::setToken,
                    onApiUrl = viewModel::setApiUrl,
                    onWsUrl = viewModel::setWsUrl,
                    onBrokerUrl = viewModel::setBrokerUrl,
                    onSaveServer = viewModel::saveServerConfig,
                    onTokenLogin = viewModel::login,
                    busy = form.busy,
                )
            }

            Spacer(Modifier.height(40.dp))
        }
    }
}

/** 应用图标：优先用桌面图标，取不到时退回内置聊天图标。 */
@Composable
private fun AppIconBadge(icon: Bitmap?) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = Color.White.copy(alpha = 0.14f),
        modifier = Modifier.size(84.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (icon != null) {
                Image(
                    bitmap = icon.asImageBitmap(),
                    contentDescription = null,
                    modifier = Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(16.dp)),
                    contentScale = ContentScale.Fit,
                )
            } else {
                Icon(
                    Icons.Rounded.ChatBubble,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(40.dp),
                )
            }
        }
    }
}

/** 主题色圆角登录按钮。 */
@Composable
private fun LoginButton(text: String, loading: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .clip(RoundedCornerShape(26.dp))
            .background(MaterialTheme.colorScheme.primary)
            .clickable(enabled = !loading, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.onPrimary,
            )
        } else {
            Text(
                text,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onPrimary,
                fontSize = 16.sp,
            )
        }
    }
}

/** 隐私勾选：不勾选不允许登录；协议名称可点开查看。 */
@Composable
private fun PrivacyConsentRow(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    onOpenTerms: (() -> Unit)?,
    onOpenPrivacy: (() -> Unit)?,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = CheckboxDefaults.colors(
                checkedColor = MaterialTheme.colorScheme.primary,
                uncheckedColor = Color.White.copy(alpha = 0.7f),
                checkmarkColor = MaterialTheme.colorScheme.onPrimary,
            ),
            modifier = Modifier.size(30.dp),
        )
        Spacer(Modifier.size(4.dp))
        Text(
            "我已阅读并同意",
            style = MaterialTheme.typography.labelMedium,
            color = Color.White.copy(alpha = 0.72f),
        )
        Text(
            "《用户协议》",
            style = MaterialTheme.typography.labelMedium,
            color = AimColor.AuthAccent,
            modifier = Modifier.clickable(enabled = onOpenTerms != null) { onOpenTerms?.invoke() },
            textAlign = TextAlign.Center,
        )
        Text(
            "与",
            style = MaterialTheme.typography.labelMedium,
            color = Color.White.copy(alpha = 0.72f),
        )
        Text(
            "《隐私政策》",
            style = MaterialTheme.typography.labelMedium,
            color = AimColor.AuthAccent,
            modifier = Modifier.clickable(enabled = onOpenPrivacy != null) { onOpenPrivacy?.invoke() },
        )
    }
}

/** 登录页期间把状态栏/导航栏染成深色并使用亮色图标；离开页面时恢复原样。 */
@Composable
private fun DarkSystemBars() {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    DisposableEffect(activity) {
        val window = activity?.window
        val prevStatus = window?.statusBarColor
        val prevNav = window?.navigationBarColor
        val controller = window?.let { androidx.core.view.WindowCompat.getInsetsController(it, it.decorView) }
        val prevLightStatus = controller?.isAppearanceLightStatusBars
        val prevLightNav = controller?.isAppearanceLightNavigationBars
        runCatching {
            window?.statusBarColor = 0xFF0B1220.toInt()
            window?.navigationBarColor = 0xFF0B1220.toInt()
            controller?.isAppearanceLightStatusBars = false
            controller?.isAppearanceLightNavigationBars = false
        }
        onDispose {
            runCatching {
                if (prevStatus != null) window?.statusBarColor = prevStatus
                if (prevNav != null) window?.navigationBarColor = prevNav
                if (prevLightStatus != null) controller?.isAppearanceLightStatusBars = prevLightStatus
                if (prevLightNav != null) controller?.isAppearanceLightNavigationBars = prevLightNav
            }
        }
    }
}

/** 开发调试面板：只在 debug 包出现，令牌登录 + 服务端地址。 */
@Composable
private fun DebugPanel(
    state: AuthFormState,
    onUserID: (String) -> Unit,
    onToken: (String) -> Unit,
    onApiUrl: (String) -> Unit,
    onWsUrl: (String) -> Unit,
    onBrokerUrl: (String) -> Unit,
    onSaveServer: () -> Unit,
    onTokenLogin: () -> Unit,
    busy: Boolean,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = AimShapes.lg,
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(Modifier.padding(16.dp)) {
            Text("开发调试", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text(
                "仅测试包可见：可用访问令牌直接登录，并临时切换服务器地址。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            AimTextField(state.userID, onUserID, label = "用户 ID（可选）", leadingIcon = Icons.Rounded.Person)
            Spacer(Modifier.height(8.dp))
            AimTextField(
                state.token, onToken,
                label = "访问令牌", placeholder = "粘贴访问令牌",
                leadingIcon = Icons.Rounded.VpnKey, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
            )
            Spacer(Modifier.height(8.dp))
            AimPrimaryButton("令牌登录", onTokenLogin, modifier = Modifier.fillMaxWidth(), loading = busy)
            Spacer(Modifier.height(16.dp))
            Text(
                "服务端地址",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            AimTextField(state.apiUrl, onApiUrl, label = "HTTP API 地址")
            Spacer(Modifier.height(8.dp))
            AimTextField(state.wsUrl, onWsUrl, label = "WebSocket 网关地址")
            Spacer(Modifier.height(8.dp))
            AimTextField(state.brokerUrl, onBrokerUrl, label = "Token Broker 地址")
            Spacer(Modifier.height(10.dp))
            AimPrimaryButton("保存服务地址", onSaveServer, modifier = Modifier.fillMaxWidth())
        }
    }
}

/**
 * 读取登录背景图：外部可替换文件优先，其次内置图片。
 * 每次进入登录页都会重新读取，运维替换后无需重装即可看到新图。
 */
private fun loadLoginBackground(context: android.content.Context): android.graphics.Bitmap? {
    val names = listOf("login_bg.jpg", "login_bg.jpeg", "login_bg.png", "login_bg.webp")
    val dirs = listOfNotNull(
        context.getExternalFilesDir(null)?.let { File(it, "login") },
        File(context.filesDir, "login"),
    )
    for (dir in dirs) {
        for (name in names) {
            val f = File(dir, name)
            if (f.isFile) {
                runCatching { BitmapFactory.decodeFile(f.absolutePath, null) }.getOrNull()?.let { return it }
            }
        }
    }
    return runCatching {
        BitmapFactory.decodeResource(context.resources, R.drawable.login_bg_default, null)
    }.getOrNull()
}

/** 取桌面图标（自适应图标也能画），用于登录页品牌区。 */
private fun loadAppIcon(context: android.content.Context, sizePx: Int = 192): Bitmap? = runCatching {
    val drawable: Drawable = context.packageManager.getApplicationIcon(context.packageName)
    val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    drawable.setBounds(0, 0, sizePx, sizePx)
    drawable.draw(canvas)
    bitmap
}.getOrNull()

/** 从 Compose 的 Context 里取出承载当前界面的 Activity（Logto SDK 需要 Activity）。 */
private fun android.content.Context.findActivity(): android.app.Activity? {
    var ctx = this
    while (ctx is android.content.ContextWrapper) {
        if (ctx is android.app.Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}
