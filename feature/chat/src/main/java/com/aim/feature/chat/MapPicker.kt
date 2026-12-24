package com.aim.feature.chat

import android.content.Context
import android.location.Geocoder
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import android.util.LruCache
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aim.core.design.theme.AimShapes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sinh
import kotlin.math.sqrt
import kotlin.math.tan

/** 一个可发送的地点：来自搜索结果或地图拖拽选点。坐标一律是 WGS84。 */
data class PlaceHit(
    val name: String,
    val address: String,
    val lat: Double,
    val lon: Double,
) {
    val title: String get() = name.ifBlank { address.ifBlank { "地图选点" } }
}

/**
 * 地点检索与底图，全部走设备自带能力，不需要任何 Key、SDK 授权或商业地图服务：
 * - 检索/反查：系统 [Geocoder]（国产 ROM 上由厂商内置的高德/百度定位服务提供数据）
 * - 底图瓦片：高德栅格瓦片公开地址（无需 Key），坐标系为 GCJ-02，展示前做 WGS84→GCJ-02 纠偏
 */
object PlaceSource {

    private const val TILE_HOST = "https://webrd0%d.is.autonavi.com/appmaptile" +
        "?lang=zh_cn&size=1&scale=1&style=8&x=%d&y=%d&z=%d"

    /**
     * 瓦片单独用一个「系统信任链」的 OkHttp 下载，不走全局 Coil：
     * 全局 Coil 绑的是 App 内置私有根证书，只信任自家 file 域，拉公网瓦片会握手失败。
     */
    private val tileClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .build()
    }

    private val tileCache = object : LruCache<String, ImageBitmap>(72) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = 1
    }

    suspend fun loadTile(zoom: Int, x: Int, y: Int): ImageBitmap? {
        val key = "$zoom/$x/$y"
        tileCache.get(key)?.let { return it }
        return withContext(Dispatchers.IO) {
            // 4 个瓦片子域逐个兜底：某一个子域 4xx/超时不至于让整行瓦片空着
            for (host in 1..4) {
                val url = String.format(Locale.US, TILE_HOST, host, x, y, zoom)
                val bitmap = runCatching {
                    val request = Request.Builder().url(url).header("User-Agent", "AIM-Android/1.0").build()
                    val bytes = tileClient.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) return@use null
                        response.body?.bytes()
                    } ?: return@runCatching null
                    android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                }.getOrNull()
                if (bitmap != null) {
                    tileCache.put(key, bitmap)
                    return@withContext bitmap
                }
            }
            null
        }
    }

    /** 关键词搜地点；系统没有 Geocoder 或查询失败时返回空列表，不抛异常。 */
    suspend fun search(context: Context, query: String, limit: Int = 15): List<PlaceHit> =
        withContext(Dispatchers.IO) {
            val q = query.trim()
            if (q.isEmpty() || !Geocoder.isPresent()) return@withContext emptyList()
            runCatching {
                @Suppress("DEPRECATION")
                val list = Geocoder(context, Locale.CHINA).getFromLocationName(q, limit)
                list.orEmpty().mapNotNull { address ->
                    val lat = address.latitude
                    val lon = address.longitude
                    if (lat == 0.0 && lon == 0.0) return@mapNotNull null
                    val name = address.featureName?.takeIf { it.isNotBlank() }
                        ?: address.thoroughfare?.takeIf { it.isNotBlank() }
                        ?: address.getAddressLine(0)?.takeIf { it.isNotBlank() }
                        ?: q
                    PlaceHit(name = name, address = addressText(address, name), lat = lat, lon = lon)
                }
            }.getOrDefault(emptyList())
        }

    /** 坐标反查地址；拿不到就返回 null，调用方保留坐标继续可用。 */
    suspend fun reverse(context: Context, lat: Double, lon: Double): PlaceHit? =
        withContext(Dispatchers.IO) {
            if (!Geocoder.isPresent()) return@withContext null
            runCatching {
                @Suppress("DEPRECATION")
                val address = Geocoder(context, Locale.CHINA)
                    .getFromLocation(lat, lon, 1)
                    ?.firstOrNull()
                    ?: return@runCatching null
                val name = address.featureName?.takeIf { it.isNotBlank() }
                    ?: address.thoroughfare?.takeIf { it.isNotBlank() }
                    ?: address.locality?.takeIf { it.isNotBlank() }
                    ?: "地图选点"
                PlaceHit(name = name, address = addressText(address, name), lat = lat, lon = lon)
            }.getOrNull()
        }

    private fun addressText(address: android.location.Address, name: String): String {
        val lines = (0..address.maxAddressLineIndex)
            .mapNotNull { index -> runCatching { address.getAddressLine(index) }.getOrNull() }
            .filter { it.isNotBlank() && it != name }
        if (lines.isNotEmpty()) return lines.joinToString(" ")
        val parts = listOfNotNull(
            address.subLocality, address.locality, address.subAdminArea, address.adminArea,
        ).filter { it.isNotBlank() }
        return parts.joinToString("")
    }
}

/** WGS84（GPS/消息体坐标系）与 GCJ-02（国内底图坐标系）互换。 */
object CoordShift {
    private const val A = 6378245.0
    private const val EE = 0.00669342162296594323

    fun wgsToGcj(lat: Double, lon: Double): Pair<Double, Double> {
        if (outOfChina(lat, lon)) return lat to lon
        val dLat = transformLat(lon - 105.0, lat - 35.0)
        val dLon = transformLon(lon - 105.0, lat - 35.0)
        val radLat = lat / 180.0 * PI
        var magic = sin(radLat)
        magic = 1 - EE * magic * magic
        val sqrtMagic = sqrt(magic)
        val y = (dLat * 180.0) / ((A * (1 - EE)) / (magic * sqrtMagic) * PI)
        val x = (dLon * 180.0) / (A / sqrtMagic * cos(radLat) * PI)
        return (lat + y) to (lon + x)
    }

    fun gcjToWgs(lat: Double, lon: Double): Pair<Double, Double> {
        if (outOfChina(lat, lon)) return lat to lon
        val (gLat, gLon) = wgsToGcj(lat, lon)
        return (lat * 2 - gLat) to (lon * 2 - gLon)
    }

    private fun outOfChina(lat: Double, lon: Double): Boolean =
        lon < 72.004 || lon > 137.8347 || lat < 0.8293 || lat > 55.8271

    private fun transformLat(x: Double, y: Double): Double {
        var ret = -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * sqrt(abs(x))
        ret += (20.0 * sin(6.0 * x * PI) + 20.0 * sin(2.0 * x * PI)) * 2.0 / 3.0
        ret += (20.0 * sin(y * PI) + 40.0 * sin(y / 3.0 * PI)) * 2.0 / 3.0
        ret += (160.0 * sin(y / 12.0 * PI) + 320.0 * sin(y * PI / 30.0)) * 2.0 / 3.0
        return ret
    }

    private fun transformLon(x: Double, y: Double): Double {
        var ret = 300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * sqrt(abs(x))
        ret += (20.0 * sin(6.0 * x * PI) + 20.0 * sin(2.0 * x * PI)) * 2.0 / 3.0
        ret += (20.0 * sin(x * PI) + 40.0 * sin(x / 3.0 * PI)) * 2.0 / 3.0
        ret += (150.0 * sin(x / 12.0 * PI) + 300.0 * sin(x / 30.0 * PI)) * 2.0 / 3.0
        return ret
    }
}

private fun lonToWorldX(lon: Double, zoom: Int): Double =
    (lon + 180.0) / 360.0 * (256.0 * (1 shl zoom))

private fun latToWorldY(lat: Double, zoom: Int): Double {
    val rad = Math.toRadians(lat.coerceIn(-85.05, 85.05))
    return (1.0 - ln(tan(rad) + 1.0 / cos(rad)) / PI) / 2.0 * (256.0 * (1 shl zoom))
}

private fun worldXToLon(x: Double, zoom: Int): Double =
    x / (256.0 * (1 shl zoom)) * 360.0 - 180.0

private fun worldYToLat(y: Double, zoom: Int): Double {
    val n = PI - 2.0 * PI * y / (256.0 * (1 shl zoom))
    return Math.toDegrees(atan(sinh(n)))
}

/**
 * 可拖拽的地图：地图动、中心准星不动，松手后由调用方取中心坐标反查地址（微信同款交互）。
 * 传入/回调的坐标都是 **GCJ-02**（底图坐标系），由调用方负责与 WGS84 换算。
 */
@Composable
fun PickerMapView(
    latitude: Double,
    longitude: Double,
    modifier: Modifier = Modifier,
    onCenterChanged: (lat: Double, lon: Double) -> Unit,
    onDraggingChange: (Boolean) -> Unit = {},
) {
    var zoom by remember { mutableIntStateOf(16) }
    var centerX by remember { mutableFloatStateOf(lonToWorldX(longitude, 16).toFloat()) }
    var centerY by remember { mutableFloatStateOf(latToWorldY(latitude, 16).toFloat()) }
    val density = LocalDensity.current

    // 外部（搜索选中 / 重新定位）改变坐标时把地图拉过去；用户拖动不经过这里，不会回弹。
    LaunchedEffect(latitude, longitude, zoom) {
        centerX = lonToWorldX(longitude, zoom).toFloat()
        centerY = latToWorldY(latitude, zoom).toFloat()
    }

    BoxWithConstraints(
        modifier
            .clip(AimShapes.md)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .pointerInput(zoom) {
                detectDragGestures(
                    onDragStart = { onDraggingChange(true) },
                    onDragEnd = {
                        onDraggingChange(false)
                        onCenterChanged(
                            worldYToLat(centerY.toDouble(), zoom),
                            worldXToLon(centerX.toDouble(), zoom),
                        )
                    },
                    onDragCancel = { onDraggingChange(false) },
                ) { change, dragAmount ->
                    change.consume()
                    val step = density.density
                    centerX -= dragAmount.x / step
                    centerY -= dragAmount.y / step
                }
            },
    ) {
        val wDp = maxWidth.value
        val hDp = maxHeight.value
        val left = centerX - wDp / 2f
        val top = centerY - hDp / 2f
        val tileCount = 1 shl zoom
        val firstX = floor(left / 256f).toInt()
        val lastX = floor((left + wDp) / 256f).toInt()
        val firstY = floor(top / 256f).toInt().coerceIn(0, tileCount - 1)
        val lastY = floor((top + hDp) / 256f).toInt().coerceIn(0, tileCount - 1)

        for (ty in firstY..lastY) {
            for (tx in firstX..lastX) {
                val wrappedX = ((tx % tileCount) + tileCount) % tileCount
                val tileKey = "$zoom/$wrappedX/$ty"
                val bitmap by produceState<ImageBitmap?>(initialValue = null, tileKey) {
                    value = PlaceSource.loadTile(zoom, wrappedX, ty)
                }
                Box(
                    Modifier
                        .size(256.dp)
                        .offset(x = (tx * 256f - left).dp, y = (ty * 256f - top).dp)
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    bitmap?.let {
                        Image(
                            bitmap = it,
                            contentDescription = null,
                            contentScale = ContentScale.FillBounds,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }

        // 中心准星：针尖落在中心点
        Icon(
            Icons.Rounded.LocationOn,
            contentDescription = "选点标记",
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .align(Alignment.Center)
                .offset(y = (-18).dp)
                .size(36.dp),
        )
        Box(
            Modifier.align(Alignment.Center).size(6.dp).clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
        )

        Column(
            Modifier.align(Alignment.TopEnd).padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            MapZoomButton(Icons.Rounded.Add, "放大") { zoom = (zoom + 1).coerceAtMost(18) }
            MapZoomButton(Icons.Rounded.Remove, "缩小") { zoom = (zoom - 1).coerceAtLeast(3) }
        }
    }
}

@Composable
private fun MapZoomButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    onClick: () -> Unit,
) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
        modifier = Modifier.size(32.dp).clickable(onClick = onClick),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = description, modifier = Modifier.size(18.dp))
        }
    }
}

/** 搜索结果列表：点一条就把地图移过去并把该点当作待发送位置。 */
@Composable
fun PlaceSearchList(
    results: List<PlaceHit>,
    searching: Boolean,
    onPick: (PlaceHit) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (results.isEmpty() && !searching) return
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = AimShapes.md,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 3.dp,
    ) {
        Box(if (results.isEmpty()) Modifier.height(52.dp) else Modifier.heightIn(max = 190.dp)) {
            if (results.isEmpty()) {
                Row(
                    Modifier.fillMaxSize().padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Rounded.Search, contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("正在搜索…", style = MaterialTheme.typography.bodySmall)
                }
            } else {
                LazyColumn {
                    items(results.size) { index ->
                        val hit = results[index]
                        Column(
                            Modifier.fillMaxWidth()
                                .clickable { onPick(hit) }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                        ) {
                            Text(
                                hit.title,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (hit.address.isNotBlank()) {
                                Text(
                                    hit.address,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 把选中的地点转成待发送的 LocationFix（精度未知记为 0，界面标注「地图选点」而不是伪造精度）。 */
fun PlaceHit.toFix(): LocationFix = LocationFix(
    latitude = lat,
    longitude = lon,
    accuracyMeters = 0.0,
    name = name,
    address = address,
    timestampMs = System.currentTimeMillis(),
)