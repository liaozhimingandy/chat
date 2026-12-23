package com.aim.feature.chat

import android.Manifest
import android.app.Activity
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.LocationOff
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aim.core.design.theme.AimShapes
import kotlinx.coroutines.launch

/**
 * 位置确认面板：打开即申请权限并定位，展示真实坐标与精度，用户确认后才发送。
 * 不再要求用户输入地址或经纬度，也没有任何手动填写纬度的降级路径。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocationPickerSheet(
    onDismiss: () -> Unit,
    onSend: (LocationFix) -> Unit,
) {
    val context = LocalContext.current
    val provider = remember(context) { LocationProvider(context) }
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var state by remember { mutableStateOf<LocationUiState>(LocationUiState.Idle) }
    var everRequested by remember { mutableStateOf(false) }
    var showMapChooser by remember { mutableStateOf(false) }

    fun locateNow() {
        scope.launch {
            state = LocationUiState.Locating
            val result = provider.locate()
            state = if (result is LocationUiState.Timeout && !hasNetwork(context) && !provider.hasFinePermission()) {
                LocationUiState.NetworkUnavailable
            } else {
                result
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        if (grants.values.any { it }) {
            locateNow()
        } else {
            val activity = context.findActivity()
            val canAskAgain = activity?.shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION) == true
            state = if (canAskAgain || !everRequested) {
                LocationUiState.PermissionDenied
            } else {
                LocationUiState.PermissionDeniedForever
            }
        }
    }

    fun requestOrLocate() {
        everRequested = true
        if (provider.hasPermission()) {
            locateNow()
        } else {
            permissionLauncher.launch(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
            )
        }
    }

    // 面板一出现就开始定位：已授权不重复弹权限框，未授权才申请。
    LaunchedEffect(Unit) {
        if (provider.hasPermission()) locateNow() else requestOrLocate()
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, shape = AimShapes.lg) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.LocationOn, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text("发送位置", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(14.dp))

            when (val s = state) {
                LocationUiState.Idle, LocationUiState.Locating -> LocatingBlock()

                is LocationUiState.Ready -> ReadyBlock(
                    fix = s.fix,
                    onRelocate = { locateNow() },
                    onPreviewMap = { showMapChooser = true },
                    onSend = onSend,
                )

                LocationUiState.PermissionDenied -> HintBlock(
                    icon = Icons.Rounded.LocationOff,
                    title = "未获得定位权限",
                    message = "AIM 需要定位权限才能发送当前位置。权限仅用于获取这一次的坐标，不会在后台持续定位。",
                    primary = "授权定位" to { requestOrLocate() },
                    secondary = "打开系统设置" to { provider.openAppSettings() },
                )

                LocationUiState.PermissionDeniedForever -> HintBlock(
                    icon = Icons.Rounded.LocationOff,
                    title = "定位权限已被拒绝",
                    message = "请在系统设置中打开「定位」权限（设置 → 应用 → AIM → 权限 → 位置），然后返回重试。",
                    primary = "打开系统设置" to { provider.openAppSettings() },
                    secondary = null,
                )

                LocationUiState.ServiceDisabled -> HintBlock(
                    icon = Icons.Rounded.LocationOff,
                    title = "系统定位服务已关闭",
                    message = "请先在系统设置中打开「位置信息」，再重试定位。",
                    primary = "打开定位设置" to { provider.openLocationSettings() },
                    secondary = "重试" to { locateNow() },
                )

                LocationUiState.Timeout -> HintBlock(
                    icon = Icons.Rounded.WarningAmber,
                    title = "定位超时",
                    message = "暂时没有拿到位置结果。可以到窗边或室外再试一次，或稍后在网络/定位信号更好的地方重试。",
                    primary = "重新定位" to { locateNow() },
                    secondary = null,
                )

                LocationUiState.NetworkUnavailable -> HintBlock(
                    icon = Icons.Rounded.WarningAmber,
                    title = "网络与信号不可用",
                    message = "当前只有粗略定位权限且网络不可用，无法获得可用坐标。请连接网络，或允许精确定位后重试。",
                    primary = "重新定位" to { locateNow() },
                    secondary = "打开系统设置" to { provider.openAppSettings() },
                )

                is LocationUiState.Failed -> HintBlock(
                    icon = Icons.Rounded.WarningAmber,
                    title = "定位暂时不可用",
                    message = s.message.ifBlank { "系统定位服务暂时不可用，请稍后重试。" },
                    primary = "重新定位" to { locateNow() },
                    secondary = null,
                )
            }

            Spacer(Modifier.height(12.dp))
            TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) { Text("取消") }
        }
    }

    val ready = state as? LocationUiState.Ready
    if (showMapChooser && ready != null) {
        LocationMapChooserDialog(
            latitude = ready.fix.latitude,
            longitude = ready.fix.longitude,
            title = ready.fix.displayDescription,
            address = ready.fix.address,
            onDismiss = { showMapChooser = false },
        )
    }

    DisposableEffect(Unit) { onDispose { } }
}

@Composable
private fun LocatingBlock() {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 28.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        Spacer(Modifier.width(12.dp))
        Text("正在获取当前位置…", style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun ReadyBlock(
    fix: LocationFix,
    onRelocate: () -> Unit,
    onPreviewMap: () -> Unit,
    onSend: (LocationFix) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        LocationPreviewCard(fix)
        Spacer(Modifier.height(12.dp))
        if (fix.coarse) {
            Row(
                Modifier.fillMaxWidth()
                    .clip(AimShapes.sm)
                    .background(MaterialTheme.colorScheme.tertiaryContainer)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Rounded.WarningAmber, contentDescription = null, modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onTertiaryContainer,
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    "当前为粗略定位（${fix.accruacyLabel}），位置可能不准确，可以重新定位后再发送。",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                )
            }
            Spacer(Modifier.height(10.dp))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = onRelocate, modifier = Modifier.weight(1f)) {
                Icon(Icons.Rounded.MyLocation, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("重新定位")
            }
            Button(onClick = { onSend(fix) }, modifier = Modifier.weight(1f)) {
                Text("发送当前位置")
            }
        }
        TextButton(onClick = onPreviewMap) {
            Icon(Icons.Rounded.Map, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("用地图 App 预览")
        }
    }
}

/** 轻量位置预览：不使用任何地图瓦片或收费地图服务，只示意定位点在中心。 */
@Composable
fun LocationPreviewCard(fix: LocationFix, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = AimShapes.md,
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Column(Modifier.padding(14.dp)) {
            Box(
                Modifier.fillMaxWidth().height(96.dp).clip(AimShapes.sm)
                    .background(MaterialTheme.colorScheme.surface),
                contentAlignment = Alignment.Center,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Box(
                        Modifier.size(if (fix.coarse) 54.dp else 34.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)),
                    )
                    Icon(
                        Icons.Rounded.LocationOn, contentDescription = "位置标记",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp),
                    )
                }
                Text(
                    "定位示意（非地图瓦片）",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp),
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                fix.displayDescription,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (fix.address.isNotBlank() && fix.address != fix.displayDescription) {
                Text(
                    fix.address,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "${fix.coordinatesText} · ${fix.accruacyLabel} · WGS84",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun HintBlock(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    message: String,
    primary: Pair<String, () -> Unit>,
    secondary: Pair<String, () -> Unit>?,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.error)
            Spacer(Modifier.width(8.dp))
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(8.dp))
        Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = primary.second) { Text(primary.first) }
            secondary?.let { OutlinedButton(onClick = it.second) { Text(it.first) } }
        }
    }
}

/** 地图 App 选择面板：只列出设备上真实可用的入口，并标注各自使用的坐标系。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocationMapChooserDialog(
    latitude: Double,
    longitude: Double,
    title: String,
    address: String,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val options = remember(latitude, longitude, title, address) {
        MapLauncher.availableOptions(context, latitude, longitude, title, address)
    }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, shape = AimShapes.lg) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
            Text("选择地图", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text(
                String.format(java.util.Locale.US, "%.5f, %.5f", latitude, longitude),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            options.forEach { option ->
                Row(
                    Modifier.fillMaxWidth()
                        .clip(AimShapes.sm)
                        .clickable {
                            MapLauncher.open(context, option)
                            onDismiss()
                        }
                        .padding(vertical = 12.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Map, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(option.label, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            if (option.isFallback) "浏览器打开 · WGS84" else "坐标系 ${option.coordinateSystem}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth()
                    .clip(AimShapes.sm)
                    .clickable {
                        MapLauncher.copyCoordinates(context, latitude, longitude)
                        onDismiss()
                    }
                    .padding(vertical = 12.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(10.dp))
                Text("复制坐标", style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

/** 精度文案：不把粗略定位说成精确定位。 */
val LocationFix.accruacyLabel: String
    get() = when {
        accuracyMeters <= 0.0 -> "精度未知"
        accuracyMeters <= 20.0 -> "精度约 ${accuracyMeters.toInt()} 米"
        accuracyMeters <= 100.0 -> "精度约 ${accuracyMeters.toInt()} 米"
        else -> "粗略定位，约 ${accuracyMeters.toInt()} 米"
    }

private fun Context.findActivity(): Activity? {
    var ctx: Context? = this
    while (ctx is android.content.ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return ctx as? Activity
}

private fun hasNetwork(context: Context): Boolean = runCatching {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    val network = cm.activeNetwork ?: return false
    val caps = cm.getNetworkCapabilities(network) ?: return false
    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
}.getOrDefault(false)