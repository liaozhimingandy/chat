package com.aim.core.design.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * 底栏与业务自定义图标。
 *
 * 消息 tab 的图标来自设计提供的 SVG（1024×1024 视口，单条闭合路径），
 * 这里用 [ImageVector] 直接内联路径数据：不引入额外依赖、不生成 png，
 * 颜色交给 `Icon(tint = …)` 决定，因此选中（主题主色）与未选中（次要文字色）都能自动适配。
 */
object AimTabIcons {

    /** 消息 tab：聊天气泡（用户提供 message.svg）。 */
    val Message: ImageVector by lazy {
        ImageVector.Builder(
            name = "AimTabMessage",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 1024f,
            viewportHeight = 1024f,
        ).apply {
            addPath(
                pathData = addPathNodes(MESSAGE_PATH),
                fill = SolidColor(Color.Black),
            )
        }.build()
    }

    private const val MESSAGE_PATH =
        "M56.676 537.107c0-16.777 0-33.554 0-50.331 0.747-3.294 1.523-6.58 2.234-9.884 " +
            "5.118-23.76 7.978-48.286 15.713-71.165 34.797-102.941 105.445-175.199 " +
            "200.009-224.819 103.803-54.466 214.61-69.172 329.606-50.044 102.802 17.1 " +
            "193.422 60.274 265.457 136.784 85.645 90.962 120.649 198.186 92.421 321.79 " +
            "-21.237 93.012-75.05 165.936-152.865 218.986-157.075 107.083-325.159 118.659 " +
            "-500.763 50.828-6.475-2.502-14.905-3.269-21.536-1.508-48.559 12.868-96.915 " +
            "26.49-145.273 40.103-11.565 3.26-22.634 5.007-31.601-5.283-8.518-9.775-6.025 " +
            "-20.314-1.745-31.109 13.18-33.26 25.775-66.758 39.328-99.865 3.7-9.041 2.363 " +
            "-14.817-4.013-22.17-37.007-42.704-63.145-91.396-76.66-146.385-4.525-18.375 " +
            "-6.937-37.275-10.315-55.927z"
}