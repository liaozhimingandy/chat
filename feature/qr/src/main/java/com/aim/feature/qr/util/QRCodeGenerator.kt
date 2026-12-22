package com.aim.feature.qr.util

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/**
 * 使用 ZXing 在本地生成高容错二维码。二维码内容始终是 SDK 返回的完整邀请链接，
 * 不编码用户 ID，也不在二维码中心叠加遮挡模块的 Logo，保证保存/分享后的图片可稳定识别。
 */
object QRCodeGenerator {
    const val DEFAULT_SIZE_PX = 720
    private const val MARGIN_MODULES = 4

    fun generateMatrix(content: String, sizePx: Int = DEFAULT_SIZE_PX): BitMatrix {
        require(content.isNotBlank()) { "二维码内容不能为空" }
        val size = sizePx.coerceIn(320, 1440)
        val hints = mapOf(
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.H,
            EncodeHintType.CHARACTER_SET to "UTF-8",
            EncodeHintType.MARGIN to MARGIN_MODULES,
        )
        return QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, size, size, hints)
    }

    fun generate(content: String, sizePx: Int = DEFAULT_SIZE_PX): Bitmap {
        val matrix = generateMatrix(content, sizePx)
        val width = matrix.width
        val height = matrix.height
        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            val offset = y * width
            for (x in 0 until width) {
                pixels[offset + x] = if (matrix[x, y]) Color.BLACK else Color.WHITE
            }
        }
        @Suppress("DEPRECATION")
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }
}