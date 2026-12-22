package com.alsoapp.aim

import com.google.zxing.BarcodeFormat
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 扫一扫回归测试：
 * 1) 预览尺寸选择：旧实现按反了的宽高比挑到 1728x1728 方形，竖屏被拉伸 2 倍多，二维码识别不出来；
 * 2) 解码管线：横屏相机缓冲里的竖屏二维码（旋转 90°）能被正确识别出登录票据。
 */
class QrScanPipelineTest {

    /** Redmi 2312DRA50C (243c1fe6) 实际返回的预览尺寸列表（dumpsys media.camera）。 */
    private val devicePreviewSizes = listOf(
        2304 to 1296, 1728 to 1728, 1920 to 1440, 2304 to 1040, 1920 to 1080, 1440 to 1080,
        1280 to 960, 1280 to 720, 960 to 720, 800 to 600, 864 to 480, 720 to 480,
        640 to 480, 352 to 288, 320 to 240, 176 to 144,
    )

    @Test
    fun portraitPhone_picksWidescreenPreview_notSquareOrHuge() {
        val picked = pickPreviewDimensions(devicePreviewSizes, 1220, 2400)
        assertEquals(1280 to 720, picked)
    }

    @Test
    fun commonPortraitViews_pickReasonablePreview() {
        for ((w, h) in listOf(1080 to 2160, 1080 to 2400, 1440 to 3200, 720 to 1600)) {
            val picked = pickPreviewDimensions(devicePreviewSizes, w, h)
            assertNotNull(picked)
            val (pw, ph) = picked!!
            assertTrue("preview $pw x $ph 不应是方图或超大帧", pw != ph && pw * ph <= 1920 * 1080)
            assertTrue("preview 比例应与竖屏接近", (maxOf(pw, ph).toFloat() / minOf(pw, ph)) >= 1.5f)
        }
    }

    @Test
    fun emptyOrUnusableSizes_doNotCrash() {
        assertEquals(null, pickPreviewDimensions(emptyList(), 1080, 2400))
        assertEquals(640 to 480, pickPreviewDimensions(listOf(640 to 480), 1080, 2400))
        assertEquals(640 to 480, pickPreviewDimensions(listOf(640 to 480), 0, 0))
    }

    @Test
    fun rotatedQrInLandscapePreviewFrame_isDecoded() {
        val payload = "aim://login?ticket=" + "AbCdEfGhIjKlMnOpQrStUvWxYz0123456789-_AbCd"
        val qr = QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, 360, 360)
        val frameW = 1280
        val frameH = 720
        val plane = ByteArray(frameW * frameH) { 230.toByte() } // 白底（Y=230）
        val qrSize = qr.width
        // 模拟相机传感器旋转 90°：竖屏里正立的二维码，在横屏缓冲中是旋转 90° 的。
        // 把二维码画在缓冲中部：缓冲坐标 (x, y) 对应二维码矩阵 (y - oy, qrSize - 1 - (x - ox))。
        val ox = (frameW - qrSize) / 2
        val oy = (frameH - qrSize) / 2
        for (bx in 0 until qrSize) {
            for (by in 0 until qrSize) {
                val mx = by
                val my = qrSize - 1 - bx
                if (qr[mx, my]) {
                    plane[(oy + by) * frameW + (ox + bx)] = 20
                }
            }
        }
        val source = PlanarYUVLuminanceSource(plane, frameW, frameH, 0, 0, frameW, frameH, false)
        val reader = MultiFormatReader().apply {
            setHints(
                mapOf(
                    DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                    DecodeHintType.TRY_HARDER to true,
                ),
            )
        }
        assertEquals(payload, decodeQrFrame(reader, source))
    }
}