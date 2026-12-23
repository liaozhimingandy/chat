package com.aim.feature.chat

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

/**
 * 一次真实定位结果。坐标始终是系统定位原始值（WGS84），
 * 这里不做任何坐标系换算，换算只发生在打开地图 App 的适配层。
 */
data class LocationFix(
    val latitude: Double,
    val longitude: Double,
    /** 水平精度（米）；0 表示系统未上报。 */
    val accuracyMeters: Double,
    val name: String = "",
    val address: String = "",
    val timestampMs: Long = 0L,
) {
    /** 卡片标题：名称 > 地址 > 通用描述，绝不因为地理编码失败而无法展示。 */
    val displayDescription: String
        get() = name.ifBlank { address.ifBlank { "当前位置" } }

    /** 水平精度差于 100 米视为粗略定位，必须明确标注而不是当作精确定位。 */
    val coarse: Boolean get() = accuracyMeters <= 0.0 || accuracyMeters > 100.0

    val coordinatesText: String get() = String.format(Locale.US, "%.5f, %.5f", latitude, longitude)
}

/** 定位面板的完整状态机，覆盖任务要求的全部失败分支。 */
sealed interface LocationUiState {
    data object Idle : LocationUiState
    data object Locating : LocationUiState
    data class Ready(val fix: LocationFix) : LocationUiState
    data object PermissionDenied : LocationUiState
    data object PermissionDeniedForever : LocationUiState
    data object ServiceDisabled : LocationUiState
    data object Timeout : LocationUiState
    data object NetworkUnavailable : LocationUiState
    data class Failed(val message: String) : LocationUiState
}

/**
 * 原生定位实现：只使用 Android 平台 LocationManager，不依赖 Google Play Services，
 * 保证没有 GMS 的设备也能定位。前台单次定位，拿到一个满足精度的结果就立刻停止监听。
 */
class LocationProvider(private val context: Context) {

    private val manager: LocationManager? =
        context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager

    fun hasPermission(): Boolean =
        context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun hasFinePermission(): Boolean =
        context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun isLocationEnabled(): Boolean {
        val m = manager ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            m.isLocationEnabled
        } else {
            @Suppress("DEPRECATION")
            m.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                @Suppress("DEPRECATION")
                m.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        }
    }

    fun openLocationSettings() {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    fun openAppSettings() {
        runCatching {
            val intent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }

    /**
     * 单次定位：最多等待 [timeoutMs] 毫秒，优先取精度最好的一次结果。
     * 已有 60 秒内的新鲜缓存位置时先用缓存，避免无意义的等待。
     */
    suspend fun locate(timeoutMs: Long = 15_000L): LocationUiState {
        val m = manager ?: return LocationUiState.Failed("当前设备不支持定位")
        if (!hasPermission()) return LocationUiState.PermissionDenied
        if (!isLocationEnabled()) return LocationUiState.ServiceDisabled

        lastKnownFresh(m)?.let { return LocationUiState.Ready(it) }

        val location = withTimeoutOrNull(timeoutMs) { awaitBestFix(m, timeoutMs) }
            ?: return LocationUiState.Timeout

        val fix = toFix(location)
        return LocationUiState.Ready(enrich(fix))
    }

    /** 用系统 Geocoder 补地点名/地址；失败或超时都不影响发送。 */
    suspend fun enrich(fix: LocationFix): LocationFix {
        if (fix.name.isNotBlank() || fix.address.isNotBlank()) return fix
        if (!Geocoder.isPresent()) return fix
        val resolved = withTimeoutOrNull(3_500L) {
            withContext(Dispatchers.IO) {
                runCatching {
                    @Suppress("DEPRECATION")
                    Geocoder(context, Locale.getDefault()).getFromLocation(fix.latitude, fix.longitude, 1)
                        ?.firstOrNull()
                }.getOrNull()
            }
        } ?: return fix
        val name = resolved.featureName // 可能是街道名/门牌号，非空即用
            ?: resolved.thoroughfare
            ?: ""
        val address = (0..resolved.maxAddressLineIndex)
            .mapNotNull { runCatching { resolved.getAddressLine(it) }.getOrNull() }
            .filter { it.isNotBlank() }
            .joinToString(" ")
        return fix.copy(
            name = name.ifBlank { address.take(24) },
            address = address.ifBlank { fix.address },
        )
    }

    private fun lastKnownFresh(m: LocationManager): LocationFix? {
        val now = SystemClock.elapsedRealtimeNanos()
        val candidates = runCatching {
            m.getProviders(true).mapNotNull { provider ->
                runCatching { m.getLastKnownLocation(provider) }.getOrNull()
            }
        }.getOrDefault(emptyList())
        val best = candidates
            .filter { it.latitude != 0.0 || it.longitude != 0.0 }
            .filter { now - it.elapsedRealtimeNanos <= 60_000_000_000L }
            .minByOrNull { it.accuracy }
            ?: return null
        return toFix(best)
    }

    private fun toFix(location: Location): LocationFix = LocationFix(
        latitude = location.latitude,
        longitude = location.longitude,
        accuracyMeters = if (location.hasAccuracy()) location.accuracy.toDouble() else 0.0,
        timestampMs = location.time,
    )

    private suspend fun awaitBestFix(m: LocationManager, timeoutMs: Long): Location? =
        suspendCancellableCoroutine { cont ->
            val handler = Handler(Looper.getMainLooper())
            var best: Location? = null
            var finished = false
            lateinit var listener: android.location.LocationListener

            fun stop() {
                if (finished) return
                finished = true
                runCatching { m.removeUpdates(listener) }
                handler.removeCallbacksAndMessages(null)
            }

            listener = object : android.location.LocationListener {
                override fun onLocationChanged(location: Location) {
                    val current = best
                    // 精度更好就替换；已经足够好（≤35m）时不必继续等。
                    if (current == null || location.accuracy < current.accuracy) best = location
                    val chosen = best
                    if (chosen != null && chosen.accuracy <= 35f && cont.isActive) {
                        stop()
                        cont.resume(chosen)
                    }
                }

                @Deprecated("Deprecated in Java")
                override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) = Unit
                override fun onProviderEnabled(provider: String) = Unit
                override fun onProviderDisabled(provider: String) = Unit
            }

            val providers = buildList {
                if (hasFinePermission()) add(LocationManager.GPS_PROVIDER)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    runCatching { m.hasProvider(LocationManager.FUSED_PROVIDER) }.getOrDefault(false)
                ) {
                    add(LocationManager.FUSED_PROVIDER)
                }
                add(LocationManager.NETWORK_PROVIDER)
            }.distinct()

            var requested = false
            providers.forEach { provider ->
                val enabled = runCatching { m.isProviderEnabled(provider) }.getOrDefault(false)
                if (!enabled) return@forEach
                runCatching {
                    m.requestLocationUpdates(provider, 0L, 0f, listener, Looper.getMainLooper())
                    requested = true
                }
            }

            if (!requested) {
                // 有权限但所有 provider 都不可用（例如仅网络定位且网络关闭）。
                stop()
                if (cont.isActive) cont.resume(null)
                return@suspendCancellableCoroutine
            }

            handler.postDelayed({
                if (cont.isActive) {
                    val chosen = best
                    stop()
                    cont.resume(chosen)
                }
            }, timeoutMs)

            cont.invokeOnCancellation { stop() }
        }
}