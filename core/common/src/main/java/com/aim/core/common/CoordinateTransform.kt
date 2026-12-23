package com.aim.core.common

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 坐标系适配层。
 *
 * AIM 位置消息的权威坐标系是 WGS84（Android LocationManager / iOS Core Location 的原始输出）。
 * 消息里始终保存 WGS84 原始值，**不做任何预转换**；只有在把坐标交给某家地图 App 导航时，
 * 才在这里临时换算成该地图要求的坐标系，换算结果不会回写消息、不会二次转换。
 *
 * - WGS84：GPS 原始坐标，Google Maps 与 geo: 系统 Intent 使用。
 * - GCJ-02（火星坐标）：高德、腾讯地图使用。
 * - BD-09：百度地图使用（BD-09 = GCJ-02 再次偏移）。
 */
object CoordinateTransform {

    const val WGS84 = "WGS84"
    const val GCJ02 = "GCJ02"
    const val BD09 = "BD09"

    private const val A = 6378245.0
    private const val EE = 0.00669342162296594323
    private const val X_PI = Math.PI * 3000.0 / 180.0

    /** 中国大陆粗略范围判定：范围外不做 GCJ-02 偏移。 */
    fun outOfChina(latitude: Double, longitude: Double): Boolean {
        if (longitude < 72.004 || longitude > 137.8347) return true
        if (latitude < 0.8293 || latitude > 55.8271) return true
        return false
    }

    /** WGS84 -> GCJ-02。范围外原样返回。 */
    fun wgs84ToGcj02(latitude: Double, longitude: Double): Pair<Double, Double> {
        if (outOfChina(latitude, longitude)) return latitude to longitude
        val dLat = transformLat(longitude - 105.0, latitude - 35.0)
        val dLng = transformLng(longitude - 105.0, latitude - 35.0)
        val radLat = latitude / 180.0 * Math.PI
        var magic = sin(radLat)
        magic = 1 - EE * magic * magic
        val sqrtMagic = sqrt(magic)
        val deltaLat = (dLat * 180.0) / ((A * (1 - EE)) / (magic * sqrtMagic) * Math.PI)
        val deltaLng = (dLng * 180.0) / (A / sqrtMagic * cos(radLat) * Math.PI)
        return (latitude + deltaLat) to (longitude + deltaLng)
    }

    /** GCJ-02 -> BD-09。 */
    fun gcj02ToBd09(latitude: Double, longitude: Double): Pair<Double, Double> {
        val z = sqrt(longitude * longitude + latitude * latitude) + 0.00002 * sin(latitude * X_PI)
        val theta = Math.atan2(latitude, longitude) + 0.000003 * cos(longitude * X_PI)
        val bdLng = z * cos(theta) + 0.0065
        val bdLat = z * sin(theta) + 0.006
        return bdLat to bdLng
    }

    /** WGS84 -> BD-09（经 GCJ-02 一次中转，只在此处发生，属于一次完整换算）。 */
    fun wgs84ToBd09(latitude: Double, longitude: Double): Pair<Double, Double> {
        val (gcjLat, gcjLng) = wgs84ToGcj02(latitude, longitude)
        return gcj02ToBd09(gcjLat, gcjLng)
    }

    /**
     * 按目标坐标系返回展示/跳转用坐标。
     * 消息里的坐标系标签只用于说明来源，不做反算，避免同一坐标被反复转换。
     */
    fun convert(latitude: Double, longitude: Double, target: String): Pair<Double, Double> =
        when (target.uppercase()) {
            GCJ02 -> wgs84ToGcj02(latitude, longitude)
            BD09 -> wgs84ToBd09(latitude, longitude)
            else -> latitude to longitude
        }

    private fun transformLat(x: Double, y: Double): Double {
        var ret = -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * sqrt(abs(x))
        ret += (20.0 * sin(6.0 * x * Math.PI) + 20.0 * sin(2.0 * x * Math.PI)) * 2.0 / 3.0
        ret += (20.0 * sin(y * Math.PI) + 40.0 * sin(y / 3.0 * Math.PI)) * 2.0 / 3.0
        ret += (160.0 * sin(y / 12.0 * Math.PI) + 320 * sin(y * Math.PI / 30.0)) * 2.0 / 3.0
        return ret
    }

    private fun transformLng(x: Double, y: Double): Double {
        var ret = 300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * sqrt(abs(x))
        ret += (20.0 * sin(6.0 * x * Math.PI) + 20.0 * sin(2.0 * x * Math.PI)) * 2.0 / 3.0
        ret += (20.0 * sin(x * Math.PI) + 40.0 * sin(x / 3.0 * Math.PI)) * 2.0 / 3.0
        ret += (150.0 * sin(x / 12.0 * Math.PI) + 300.0 * sin(x / 30.0 * Math.PI)) * 2.0 / 3.0
        return ret
    }
}