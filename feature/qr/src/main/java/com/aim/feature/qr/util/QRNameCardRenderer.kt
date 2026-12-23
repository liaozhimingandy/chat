package com.aim.feature.qr.util

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface

/**
 * 把「头像 + 昵称 + 编号 + 二维码 + 说明文字」绘制成一张完整的二维码名片（微信同款结构）。
 *
 * 之所以在 Canvas 上直接绘制而不是截屏 Compose：保存/分享的图片必须和页面里看到的完全一致，
 * 且不受滚动位置、主题色、字体缩放影响。
 */
object QRNameCardRenderer {

    private const val CARD_WIDTH = 720
    private const val PADDING = 56f
    private const val AVATAR = 128f
    private const val QR_SIZE = 440f
    private const val RADIUS = 40f

    private const val INK = 0xFF111114.toInt()
    private const val SUB = 0xFF8A8A8E.toInt()
    private const val BRAND = 0xFFB4B4B8.toInt()
    private const val AVATAR_BG = 0xFFE9EEF6.toInt()
    private const val AVATAR_FG = 0xFF3B6EA5.toInt()

    fun render(
        qr: Bitmap,
        title: String,
        subtitle: String,
        footer: String,
        avatar: Bitmap? = null,
        brand: String = "AIM",
        showAvatar: Boolean = true,
    ): Bitmap {
        val headerHeight = if (showAvatar) AVATAR else 0f
        val qrTop = PADDING + headerHeight + if (showAvatar) 48f else 8f
        val footerTop = qrTop + QR_SIZE + 48f
        val height = (footerTop + 40f + 44f).toInt()

        val out = Bitmap.createBitmap(CARD_WIDTH, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val cardRect = RectF(0f, 0f, CARD_WIDTH.toFloat(), height.toFloat())

        // 白色圆角卡片
        val cardPath = Path().apply { addRoundRect(cardRect, RADIUS, RADIUS, Path.Direction.CW) }
        canvas.clipPath(cardPath)
        canvas.drawColor(Color.WHITE)

        if (showAvatar) {
            drawAvatar(canvas, avatar, title)
            val titleLeft = PADDING + AVATAR + 28f
            drawText(canvas, title, titleLeft, PADDING + 58f, 44f, INK, bold = true, maxWidth = CARD_WIDTH - PADDING - titleLeft)
            if (subtitle.isNotBlank()) {
                drawText(canvas, subtitle, titleLeft, PADDING + 104f, 26f, SUB, bold = false, maxWidth = CARD_WIDTH - PADDING - titleLeft)
            }
        } else {
            drawText(canvas, title, PADDING, PADDING + 40f, 40f, INK, bold = true, maxWidth = CARD_WIDTH - PADDING * 2)
            if (subtitle.isNotBlank()) {
                drawText(canvas, subtitle, PADDING, PADDING + 84f, 26f, SUB, bold = false, maxWidth = CARD_WIDTH - PADDING * 2)
            }
        }

        // 二维码本体：白底 + 居中，保证任何主题下都能扫
        val qrLeft = (CARD_WIDTH - QR_SIZE) / 2f
        val qrRect = RectF(qrLeft, qrTop, qrLeft + QR_SIZE, qrTop + QR_SIZE)
        canvas.drawBitmap(qr, null, qrRect, Paint(Paint.FILTER_BITMAP_FLAG))

        // 底部说明
        val footerPaint = textPaint(26f, SUB, bold = false)
        footerPaint.textAlign = Paint.Align.CENTER
        canvas.drawText(footer, CARD_WIDTH / 2f, footerTop + 18f, footerPaint)

        // 右下角品牌
        val brandPaint = textPaint(22f, BRAND, bold = true)
        brandPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText(brand, CARD_WIDTH - PADDING, height - 26f, brandPaint)

        return out
    }

    private fun drawAvatar(canvas: Canvas, avatar: Bitmap?, title: String) {
        val rect = RectF(PADDING, PADDING, PADDING + AVATAR, PADDING + AVATAR)
        val circle = Path().apply { addOval(rect, Path.Direction.CW) }
        canvas.save()
        canvas.clipPath(circle)
        if (avatar != null) {
            // centerCrop：保证头像不变形
            val srcRatio = avatar.width.toFloat() / avatar.height.toFloat()
            val dst = RectF(rect)
            if (srcRatio > 1f) {
                val w = avatar.height.toFloat()
                val left = (avatar.width - w) / 2f
                canvas.drawBitmap(avatar, Rect(left.toInt(), 0, (left + w).toInt(), avatar.height), dst, Paint(Paint.FILTER_BITMAP_FLAG))
            } else {
                val h = avatar.width.toFloat()
                val top = (avatar.height - h) / 2f
                canvas.drawBitmap(avatar, Rect(0, top.toInt(), avatar.width, (top + h).toInt()), dst, Paint(Paint.FILTER_BITMAP_FLAG))
            }
        } else {
            canvas.drawColor(AVATAR_BG)
            val paint = textPaint(52f, AVATAR_FG, bold = true)
            paint.textAlign = Paint.Align.CENTER
            val ch = title.trim().take(1).ifBlank { "A" }
            val metrics = paint.fontMetrics
            val centerY = rect.centerY() - (metrics.ascent + metrics.descent) / 2f
            canvas.drawText(ch, rect.centerX(), centerY, paint)
        }
        canvas.restore()
    }

    private fun textPaint(size: Float, color: Int, bold: Boolean) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size
        this.color = color
        typeface = if (bold) Typeface.create(Typeface.DEFAULT, Typeface.BOLD) else Typeface.DEFAULT
    }

    private fun drawText(
        canvas: Canvas,
        text: String,
        x: Float,
        baseline: Float,
        size: Float,
        color: Int,
        bold: Boolean,
        maxWidth: Float,
    ) {
        if (text.isBlank()) return
        val paint = textPaint(size, color, bold)
        var shown = text
        if (paint.measureText(shown) > maxWidth) {
            // 逐字裁剪 + 省略号，避免文字压到卡片边缘
            val ellipsis = "…"
            var end = shown.length
            while (end > 1 && paint.measureText(shown.substring(0, end) + ellipsis) > maxWidth) end--
            shown = shown.substring(0, end) + ellipsis
        }
        canvas.drawText(shown, x, baseline, paint)
    }
}