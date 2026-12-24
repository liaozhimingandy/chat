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
     * 单次定位。为了「点了就出结果」，策略分三层（这也是微信/系统地图快的原因）：
     * 1) 系统缓存位置可用就直接返回：5 分钟内不看精度；30 分钟内且精度 ≤200 米也接受；
     * 2) 监听期间首个结果先接受（≤60 米立即返回，否则再观察 [REFINE_GRACE_MS] 毫秒取更优的）；
     * 3) 到达 [timeoutMs] 时返回当前最优结果，只有一次结果都没有才算超时。
     */
    suspend fun locate(timeoutMs: Long = 9_000L): LocationUiState {
        val m = manager ?: return LocationUiState.Failed("当前设备不支持定位")
        if (!hasPermission()) return LocationUiState.PermissionDenied
        if (!isLocationEnabled()) return LocationUiState.ServiceDisabled

        lastKnownUsable(m)?.let { return LocationUiState.Ready(enrich(it)) }

        val location = withTimeoutOrNull(timeoutMs) { awaitBestFix(m, timeoutMs) }
            ?: return LocationUiState.Timeout

        val fix = toFix(location)
        return LocationUiState.Ready(enrich(fix))
    }

    /** 用系统 Geocoder 补地点名/地址；失败或超时都不影响发送。 */
    suspend fun enrich(fix: LocationFix): LocationFix {
        if (fix.name.isNotBlank() || fix.address.isNotBlank()) return fix
        if (!Geocoder.isPresent()) return fix
        val resolved = withTimeoutOrNull(GEOCODE_TIMEOUT_MS) {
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

    /**
     * 系统缓存的「上一次位置」。比每秒都重新等 GPS 快得多，是微信/地图点开即出坐标的关键。
     * 规则：5 分钟内不看精度；30 分钟内要求精度 ≤200 米（过期的粗定位会把用户指到几公里外）。
     */
    private fun lastKnownUsable(m: LocationManager): LocationFix? {
        val elapsedNow = SystemClock.elapsedRealtimeNanos()
        val wallNow = System.currentTimeMillis()
        val candidates = runCatching {
            m.getProviders(true).mapNotNull { provider ->
                runCatching { m.getLastKnownLocation(provider) }.getOrNull()
            }
        }.getOrDefault(emptyList())
        val best = candidates
            .filter { it.latitude != 0.0 || it.longitude != 0.0 }
            .filter { loc ->
                val ageNanos = if (loc.elapsedRealtimeNanos > 0) elapsedNow - loc.elapsedRealtimeNanos else Long.MAX_VALUE
                val ageMs = if (ageNanos != Long.MAX_VALUE) ageNanos / 1_000_000 else wallNow - loc.time
                val accuracy = if (loc.hasAccuracy()) loc.accuracy.toDouble() else 0.0
                ageMs >= 0 && (ageMs <= CACHE_ANY_ACCURACY_MS || (ageMs <= CACHE_MAX_AGE_MS && accuracy in 0.0..200.0))
            }
            .minByOrNull { if (it.hasAccuracy()) it.accuracy else Float.MAX_VALUE }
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
            var graceScheduled = false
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
                    // 精度更好就替换；已经足够好（≤60m）时立刻返回，不再空等。
                    if (current == null || location.accuracy < current.accuracy) best = location
                    val chosen = best ?: return
                    if (chosen.accuracy <= ACCEPT_ACCURACY_M && cont.isActive) {
                        stop()
                        cont.resume(chosen)
                        return
                    }
                    // 已经有可用结果（室内常见 80~1000m 的网络定位）：再给一小段观察期取更优的，
                    // 观察期一到就返回，不让用户干等满超时。
                    if (!graceScheduled && cont.isActive) {
                        graceScheduled = true
                        handler.postDelayed({
                            if (cont.isActive) {
                                val snapshot = best
                                stop()
                                cont.resume(snapshot)
                            }
                        }, REFINE_GRACE_MS)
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

    private companion object {
        /** 精度好于这个值就直接返回（室外 GPS 常见 5~20 米）。 */
        const val ACCEPT_ACCURACY_M = 60f

        /** 拿到第一个不够精确的结果后，再观察这么久取更优的，避免干等满超时。 */
        const val REFINE_GRACE_MS = 1_200L

        /** 5 分钟内的缓存位置不看精度直接用。 */
        const val CACHE_ANY_ACCURACY_MS = 5 * 60_000L

        /** 超过 5 分钟但不超过 30 分钟的缓存位置，只有精度 ≤200 米才用。 */
        const val CACHE_MAX_AGE_MS = 30 * 60_000L

        /** 反地理编码不能拖慢发送：给 1.8 秒，超时就只发坐标。 */
        const val GEOCODE_TIMEOUT_MS = 1_800L
    }
}