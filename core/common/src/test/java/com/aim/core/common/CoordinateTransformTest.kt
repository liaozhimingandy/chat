package com.aim.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CoordinateTransformTest {

    /** 深圳科技园一带：GCJ-02 相对 WGS84 的偏移量级在百米级，且方向随经纬度变化。 */
    @Test
    fun shenzhenGcjOffsetMatchesKnownReference() {
        val (lat, lng) = CoordinateTransform.wgs84ToGcj02(22.5431, 114.0579)
        // 参考值由同一算法独立实现（Python）算出：22.5403828 / 114.0630140
        assertEquals(22.540383, lat, 1e-5)
        assertEquals(114.063014, lng, 1e-5)
        // 偏移必须是百米量级，不能出现几十度的错误换算。
        assertTrue(kotlin.math.abs(lat - 22.5431) < 0.02)
        assertTrue(kotlin.math.abs(lng - 114.0579) < 0.02)
    }

    @Test
    fun gcjOffsetIsIdempotentFree() {
        // 同一输入两次换算结果必须完全一致（无隐式状态、无二次偏移）。
        val first = CoordinateTransform.wgs84ToGcj02(31.2304, 121.4737)
        val second = CoordinateTransform.wgs84ToGcj02(31.2304, 121.4737)
        assertEquals(first.first, second.first, 0.0)
        assertEquals(first.second, second.second, 0.0)
    }

    @Test
    fun outsideChinaKeepsWgs84() {
        // 旧金山：不在国内偏移范围内，必须原样返回，避免把海外坐标算偏。
        val (lat, lng) = CoordinateTransform.wgs84ToGcj02(37.7749, -122.4194)
        assertEquals(37.7749, lat, 0.0)
        assertEquals(-122.4194, lng, 0.0)
        assertTrue(CoordinateTransform.outOfChina(37.7749, -122.4194))
        assertFalse(CoordinateTransform.outOfChina(22.5431, 114.0579))
    }

    @Test
    fun bd09AccumulatesBothOffsets() {
        val (gcjLat, gcjLng) = CoordinateTransform.wgs84ToGcj02(22.5431, 114.0579)
        val (bdLat, bdLng) = CoordinateTransform.wgs84ToBd09(22.5431, 114.0579)
        // BD-09 在 GCJ-02 基础上再偏移，因此必然不同于 GCJ-02。
        assertTrue(bdLat != gcjLat || bdLng != gcjLng)
        assertTrue(kotlin.math.abs(bdLat - gcjLat) < 0.01)
        assertTrue(kotlin.math.abs(bdLng - gcjLng) < 0.01)
    }

    @Test
    fun convertDispatchesByTargetSystem() {
        val wgs = 22.5431 to 114.0579
        assertEquals(wgs, CoordinateTransform.convert(22.5431, 114.0579, CoordinateTransform.WGS84))
        assertEquals(wgs, CoordinateTransform.convert(22.5431, 114.0579, "unknown"))
        assertEquals(CoordinateTransform.wgs84ToGcj02(22.5431, 114.0579),
            CoordinateTransform.convert(22.5431, 114.0579, CoordinateTransform.GCJ02))
        assertEquals(CoordinateTransform.wgs84ToBd09(22.5431, 114.0579),
            CoordinateTransform.convert(22.5431, 114.0579, CoordinateTransform.BD09))
    }
}