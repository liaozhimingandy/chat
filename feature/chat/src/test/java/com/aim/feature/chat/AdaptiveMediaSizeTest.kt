package com.aim.feature.chat

import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 图片 / 视频封面的微信式自适应尺寸回归测试：
 * 等比、不放大、不超上限、未知比例有稳定占位。
 */
class AdaptiveMediaSizeTest {

    private val density = 3f

    private fun assertRatio(expected: Float, size: Pair<androidx.compose.ui.unit.Dp, androidx.compose.ui.unit.Dp>) {
        val w = size.first.value
        val h = size.second.value
        assertTrue("尺寸必须为正：$w x $h", w > 0f && h > 0f)
        assertEquals("宽高比必须保持", expected, w / h, 0.01f)
    }

    @Test
    fun landscapeImage_keepsRatio_andCappedToMaxWidth() {
        val size = adaptiveMediaSize(ratio = 4f / 3f, naturalPx = IntSize(1200, 900), density = density)
        assertEquals(220f, size.first.value, 0.5f)
        assertEquals(165f, size.second.value, 0.5f)
        assertRatio(4f / 3f, size)
    }

    @Test
    fun portraitImage_keepsRatio_andCappedToMaxHeight() {
        val size = adaptiveMediaSize(ratio = 0.5f, naturalPx = IntSize(1000, 2000), density = density)
        assertTrue("高度不得超过 300dp", size.second.value <= 300.5f)
        assertRatio(0.5f, size)
    }

    @Test
    fun veryTallImage_isClampedToMaxHeight() {
        val size = adaptiveMediaSize(ratio = 0.1f, naturalPx = IntSize(200, 2000), density = density)
        assertEquals(300f, size.second.value, 0.5f)
        assertRatio(0.1f, size)
    }

    @Test
    fun smallImage_isNeverUpscaled() {
        // 90x60 像素的小图在 3x 屏幕上只有 30x20dp，不允许被放大成 220dp
        val size = adaptiveMediaSize(ratio = 1.5f, naturalPx = IntSize(90, 60), density = density)
        assertEquals(30f, size.first.value, 0.5f)
        assertEquals(20f, size.second.value, 0.5f)
    }

    @Test
    fun mediumImage_usesNativeSize_insteadOfMaxWidth() {
        // 480x360 像素 = 160x120dp，小于 220dp 上限，应按原始尺寸显示
        val size = adaptiveMediaSize(ratio = 4f / 3f, naturalPx = IntSize(480, 360), density = density)
        assertEquals(160f, size.first.value, 0.5f)
        assertEquals(120f, size.second.value, 0.5f)
    }

    @Test
    fun unknownRatio_fallsBackToFourThree() {
        val size = adaptiveMediaSize(ratio = null, naturalPx = null, density = density)
        assertEquals(220f, size.first.value, 0.5f)
        assertRatio(4f / 3f, size)
    }

    @Test
    fun invalidRatio_isSanitized() {
        val size = adaptiveMediaSize(ratio = 0f, naturalPx = null, density = density)
        assertTrue(size.first.value > 0f && size.second.value > 0f)
        assertRatio(4f / 3f, size)
    }

    @Test
    fun ratioDerivedFromNatural_whenRatioMissing() {
        val size = adaptiveMediaSize(ratio = null, naturalPx = IntSize(1600, 900), density = density)
        assertRatio(16f / 9f, size)
        assertEquals(220f, size.first.value, 0.5f)
    }

    @Test
    fun videoCover_defaultsToFourThree_underVideoLimits() {
        val size = adaptiveMediaSize(ratio = null, naturalPx = null, density = density, maxWidth = 220f, maxHeight = 276f)
        assertTrue(size.second.value <= 276f)
        assertRatio(4f / 3f, size)
    }

    @Test
    fun zeroDensity_doesNotCrash() {
        val size = adaptiveMediaSize(ratio = 1f, naturalPx = IntSize(300, 300), density = 0f)
        assertTrue(size.first.value > 0f && size.second.value > 0f)
    }
}