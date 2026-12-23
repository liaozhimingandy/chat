package com.aim.feature.chat

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.aim.core.common.CoordinateTransform

/**
 * 地图跳转适配层。AIM 不自己做导航，只把坐标交给手机上的地图应用。
 * 坐标换算在这里一次性完成：系统地图/Google 用 WGS84，高德/腾讯用 GCJ-02，百度用 BD-09。
 */
data class MapOption(
    val id: String,
    val label: String,
    val uri: String,
    /** 该入口使用的坐标系，用于在选择面板上如实标注。 */
    val coordinateSystem: String,
    /** 需要校验是否安装的包名；null 表示按 Intent 解析结果判断。 */
    val packageName: String? = null,
    val isFallback: Boolean = false,
)

object MapLauncher {

    private const val REFERER = "aim.app"
    private const val APP_NAME = "AIM"

    /**
     * 生成候选地图入口（已按设备实际可处理能力过滤）。
     * @param title 地点名，可为空；空时用坐标作为标注文字。
     */
    fun availableOptions(
        context: Context,
        latitude: Double,
        longitude: Double,
        title: String,
        address: String = "",
    ): List<MapOption> {
        val label = title.ifBlank { "位置" }
        val (gcjLat, gcjLng) = CoordinateTransform.wgs84ToGcj02(latitude, longitude)
        val (bdLat, bdLng) = CoordinateTransform.wgs84ToBd09(latitude, longitude)

        val candidates = mutableListOf<MapOption>()

        // 1) 系统默认地图：标准 geo: URI，Android 会弹出所有可处理的地图应用。
        val geo = "geo:$latitude,$longitude?q=$latitude,$longitude(${Uri.encode(label)})"
        if (canHandle(context, Intent(Intent.ACTION_VIEW, Uri.parse(geo)))) {
            candidates += MapOption("geo", "系统地图", geo, CoordinateTransform.WGS84)
        }

        // 2) 高德地图（GCJ-02）
        if (isInstalled(context, "com.autonavi.minimap")) {
            val uri = "androidamap://viewMap?sourceApplication=$APP_NAME" +
                "&poiname=${Uri.encode(label)}&lat=$gcjLat&lon=$gcjLng&dev=0"
            candidates += MapOption("amap", "高德地图", uri, CoordinateTransform.GCJ02, "com.autonavi.minimap")
        }

        // 3) 百度地图（BD-09）
        if (isInstalled(context, "com.baidu.BaiduMap")) {
            val uri = "baidumap://map/marker?location=$bdLat,$bdLng" +
                "&title=${Uri.encode(label)}&content=${Uri.encode(address)}" +
                "&coord_type=bd09ll&src=$REFERER"
            candidates += MapOption("baidu", "百度地图", uri, CoordinateTransform.BD09, "com.baidu.BaiduMap")
        }

        // 4) 腾讯地图（GCJ-02）
        if (isInstalled(context, "com.tencent.map")) {
            val uri = "qqmap://map/marker?marker=coord:$gcjLat,$gcjLng;title:${Uri.encode(label)}" +
                ";addr:${Uri.encode(address)}&referer=$REFERER"
            candidates += MapOption("tencent", "腾讯地图", uri, CoordinateTransform.GCJ02, "com.tencent.map")
        }

        // 5) Google 地图：官方 Maps URLs 规范使用 WGS84。
        val googleWeb = "https://www.google.com/maps/search/?api=1&query=$latitude,$longitude"
        if (isInstalled(context, "com.google.android.apps.maps") ||
            canHandle(context, Intent(Intent.ACTION_VIEW, Uri.parse(googleWeb)))
        ) {
            candidates += MapOption("google", "Google 地图", googleWeb, CoordinateTransform.WGS84,
                "com.google.android.apps.maps")
        }

        // 6) 兜底：没有任何地图应用能处理时，用浏览器打开网页地图（用户主动点击，不做瓦片服务）。
        if (candidates.isEmpty() || !canHandle(context, Intent(Intent.ACTION_VIEW, Uri.parse(geo)))) {
            val web = "https://www.openstreetmap.org/?mlat=$latitude&mlon=$longitude#map=17/$latitude/$longitude"
            candidates += MapOption("web", "浏览器地图", web, CoordinateTransform.WGS84, isFallback = true)
        }
        return candidates
    }

    fun open(context: Context, option: MapOption): Boolean {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(option.uri)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        option.packageName?.let { pkg ->
            if (option.id != "google" && isInstalled(context, pkg)) intent.setPackage(pkg)
        }
        return runCatching { context.startActivity(intent); true }.getOrElse {
            // 指定包名失败（例如应用已卸载）时退回不限包名再试一次，仍失败则由调用方提示。
            runCatching {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse(option.uri)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
                true
            }.getOrDefault(false)
        }
    }

    fun copyCoordinates(context: Context, latitude: Double, longitude: Double): Boolean = runCatching {
        val text = String.format(java.util.Locale.US, "%.6f,%.6f", latitude, longitude)
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("AIM 位置坐标", text))
        true
    }.getOrDefault(false)

    private fun isInstalled(context: Context, packageName: String): Boolean = runCatching {
        // getPackageInfo(name, 0) 在 API 33+ 标记为 deprecated 但仍可用，且不需要版本分支。
        @Suppress("DEPRECATION")
        context.packageManager.getPackageInfo(packageName, 0)
        true
    }.getOrDefault(false)

    private fun canHandle(context: Context, intent: Intent): Boolean = runCatching {
        context.packageManager.queryIntentActivities(intent, 0).isNotEmpty()
    }.getOrDefault(false)
}