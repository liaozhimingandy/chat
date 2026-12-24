package com.aim.core.design.components

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/**
 * 消息气泡：大圆角矩形 + 上沿一个 iMessage 式的小尾巴。
 *
 * - 尾巴位置：自己消息在右上角，对方消息镜像到左上角（沿用「尖角在上面」的约定）。
 * - 尾巴形状：两段三次贝塞尔收成一个小尖，外侧微微外凸、内侧内凹，整体像 iMessage 那样
 *   是一条从气泡边沿顺出去的柔和弧线，而不是硬三角或长条旗子。
 * - 尾巴与气泡是同一条连续轮廓，没有拼接缝；纯几何 [Shape]，不涉及颜色，
 *   文字/图片/语音/文件/引用等所有消息类型复用同一外形，深浅色都能用。
 */
class LineBubbleShape(
    val isMine: Boolean,
    /** 除尾巴侧外的圆角。 */
    val cornerRadius: Dp = 16.dp,
    /** 尾巴伸出气泡主体的长度（同时作为该侧留白）。 */
    val tailWidth: Dp = 10.dp,
    /** 尾巴根部沿侧边的高度。 */
    val tailHeight: Dp = 14.dp,
) : Shape {

    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        with(density) {
            val tailW = tailWidth.toPx()
            val bodyW = (size.width - tailW).coerceAtLeast(1f)
            val corner = cornerRadius.toPx().coerceAtMost(minOf(bodyW, size.height) / 2f)
            val bottom = size.height

            // iMessage 的做法：顶部圆角完整保留，圆角转完、正好落在侧边时，
            // 轮廓不停在侧边上，而是再向外下方甩出一个很小的尖，紧接着内凹收回侧边。
            // 这样圆角是圆的、尖角是从圆角末端「长出来」的一小截，整体是一条连续轮廓。
            val tipDepth = (tailHeight.toPx() * 0.28f).coerceAtLeast(1.5.dp.toPx())
            val joinDepth = (tipDepth * 2.9f).coerceAtMost(size.height * 0.5f)

            // 统一按「尾巴在左上」的坐标系描点，自己发的消息再水平镜像到右侧，
            // 保证两侧曲线完全对称。
            fun x(logical: Float): Float = if (isMine) size.width - logical else logical

            val path = Path().apply {
                // 上边
                moveTo(x(tailW + corner), 0f)
                lineTo(x(tailW + bodyW - corner), 0f)
                // 右上角（保留完整圆角）
                quadraticBezierTo(x(tailW + bodyW), 0f, x(tailW + bodyW), corner)
                // 右侧下行
                lineTo(x(tailW + bodyW), bottom - corner)
                // 右下角
                quadraticBezierTo(x(tailW + bodyW), bottom, x(tailW + bodyW - corner), bottom)
                // 下边
                lineTo(x(tailW + corner), bottom)
                // 左下角
                quadraticBezierTo(x(tailW), bottom, x(tailW), bottom - corner)
                // 左侧上行到顶端圆角
                lineTo(x(tailW), corner + joinDepth)
                // 尾巴内侧：从侧边长而缓地内凹着收到尖端
                cubicTo(
                    x(tailW * 0.74f), corner + joinDepth * 0.62f,
                    x(tailW * 0.30f), corner + tipDepth + 2.2.dp.toPx(),
                    x(tailW * 0.06f), corner + tipDepth + 0.9.dp.toPx(),
                )
                // 尖端：留 1dp 的小圆角，避免像针尖
                quadraticBezierTo(
                    x(0f), corner + tipDepth,
                    x(tailW * 0.06f), corner + tipDepth - 0.5.dp.toPx(),
                )
                // 尾巴外侧：从尖端顺势收进顶端圆角（与圆角相切，不留折角）
                cubicTo(
                    x(tailW * 0.44f), corner + tipDepth - 0.9.dp.toPx(),
                    x(tailW * 0.86f), corner + 1.0.dp.toPx(),
                    x(tailW), corner,
                )
                // 左上角
                quadraticBezierTo(x(tailW), 0f, x(tailW + corner), 0f)
                close()
            }
            return Outline.Generic(path)
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is LineBubbleShape) return false
        return isMine == other.isMine &&
            cornerRadius == other.cornerRadius &&
            tailWidth == other.tailWidth &&
            tailHeight == other.tailHeight
    }

    override fun hashCode(): Int {
        var result = isMine.hashCode()
        result = 31 * result + cornerRadius.hashCode()
        result = 31 * result + tailWidth.hashCode()
        result = 31 * result + tailHeight.hashCode()
        return result
    }
}