package com.aim.core.design.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/**
 * AIM 全局色板。
 *
 * 设计基线：**浅灰页面背景 + 白色内容区域 + 品牌蓝强调色**（Material 3 Surface 分层思想）。
 * 业务代码只应使用下面的语义名（或 MaterialTheme.colorScheme 中映射好的槽位），
 * 不要再出现 `Color(0xFF…)` 之类的硬编码。
 *
 * 语义 → M3 槽位映射见 [LightScheme] / [DarkScheme]：
 * - pageBackground   → background
 * - contentSurface   → surface
 * - secondarySurface → surfaceVariant / surfaceContainer
 * - inputSurface     → surfaceContainerHigh
 * - brandPrimary     → primary
 * - textPrimary      → onBackground / onSurface
 * - textSecondary    → onSurfaceVariant
 * - divider          → outlineVariant
 */
object AimColor {

    // ---------------- 浅色语义色 ----------------
    /** 页面默认背景（所有一级、二级页面） */
    val PageBackground = Color(0xFFE9EBEE)
    /** 内容区域、列表分组、卡片 */
    val ContentSurface = Color(0xFFFFFFFF)
    /** 次级内容区域（分组标题条、次级面板） */
    val SecondarySurface = Color(0xFFF5F6F7)
    /** 输入框底色 */
    val InputSurface = Color(0xFFF3F4F6)
    /** 品牌蓝、选中状态 */
    val BrandPrimary = Color(0xFF027AFF)
    /** 一级文字 */
    val TextPrimary = Color(0xFF202124)
    /** 次级文字 */
    val TextSecondary = Color(0xFF858585)
    /** 分割线 */
    val Divider = Color(0xFFE5E7EB)
    /** 禁用状态 */
    val Disabled = Color(0xFFBFC3C9)

    // ---------------- 深色语义色（独立配色，不复用浅色值） ----------------
    val DarkPageBackground = Color(0xFF0F1114)
    val DarkContentSurface = Color(0xFF17191D)
    val DarkSecondarySurface = Color(0xFF1E2126)
    val DarkInputSurface = Color(0xFF23262C)
    val DarkBrandPrimary = Color(0xFF3D9BFF)
    val DarkTextPrimary = Color(0xFFE6E8EB)
    val DarkTextSecondary = Color(0xFF9AA0A6)
    val DarkDivider = Color(0xFF2A2E34)
    val DarkDisabled = Color(0xFF5F6368)

    // ---------------- 特殊固定场景（通话页 / 登录页 / 扫码页，固定深色，不随主题切换） ----------------
    /** 通话页主背景 */
    val CallBackground = Color(0xFF0B0F13)
    /** 通话页次级背景（语音波形页、通话中弹层） */
    val CallBackgroundAlt = Color(0xFF0E1318)
    /** 通话页控件/头像容器底色 */
    val CallSurface = Color(0xFF1B2228)
    /** 通话页浮层遮罩 */
    val CallOverlay = Color(0xF213191F)
    /** 通话页激活态（静音/免提按钮上的图标色） */
    val CallIconOnActive = Color(0xFF101418)
    /** 通话页“正在发言/在线”指示（绿） */
    val CallSuccess = Color(0xFF34D399)
    /** 通话页挂断按钮（红） */
    val CallDanger = Color(0xFFE53935)

    /** 登录页底色（深蓝黑） */
    val AuthBackground = Color(0xFF0B1220)
    /** 登录页底部渐变遮罩基色，使用前请配合 alpha */
    val AuthScrim = Color(0xFF060B16)
    /** 登录页链接/次要强调文字（浅蓝） */
    val AuthAccent = Color(0xFF8AB4FF)

    // ---------------- 提示横幅（Banner）语义色调 ----------------
    val BannerWarningBg = Color(0xFFFFF4E5)
    val BannerWarningFg = Color(0xFF8A4B00)
    val BannerWarningBgDark = Color(0xFF3A2A14)
    val BannerWarningFgDark = Color(0xFFFFD79A)
    val BannerSuccessBg = Color(0xFFE7F8EF)
    val BannerSuccessFg = Color(0xFF07633A)
    val BannerSuccessBgDark = Color(0xFF12321F)
    val BannerSuccessFgDark = Color(0xFF86E7B8)
    /** 二维码/名片生成中的中性图标与文字 */
    val NeutralIcon = Color(0xFF444444)
    /** 深色气泡内的 @ 提及高亮（暖黄） */
    val MentionHighlight = Color(0xFFFFD54F)
    /** 介于一级与二级之间的辅助文字（如长文本展开按钮） */
    val TextTertiary = Color(0xFF4C4C4C)

    // ---------------- 兼容别名（旧代码引用这些名字，统一指向新语义色） ----------------
    val Brand = BrandPrimary
    val BrandDark = Color(0xFF0068DB)
    val BrandSoft = Color(0xFFE6F2FF)
    val BrandSoftDark = Color(0xFF12365C)
    val Ink = TextPrimary
    val InkSecondary = TextSecondary
    val Line = Divider
    val Background = PageBackground
    val Surface = ContentSurface
    val SurfaceVariant = SecondarySurface
    val Success = Color(0xFF12B76A)
    val Warning = Color(0xFFF79009)
    val Danger = Color(0xFFF04438)
    /** 自己发送的气泡：品牌蓝 */
    val ChatMine = BrandPrimary
    /** 对方发送的气泡：白色（深色模式下为内容面） */
    val ChatOther = ContentSurface
    val DarkBackground = DarkPageBackground
    val DarkSurface = DarkContentSurface
    val DarkSurfaceVariant = DarkSecondarySurface
    val DarkLine = DarkDivider
    val DarkInk = DarkTextPrimary
    val DarkInkSecondary = DarkTextSecondary

    val LightScheme = lightColorScheme(
        primary = BrandPrimary,
        onPrimary = Color.White,
        primaryContainer = BrandSoft,
        onPrimaryContainer = Color(0xFF00478F),
        secondary = Color(0xFF0E7490),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFE0F4FA),
        onSecondaryContainer = Color(0xFF074B5E),
        tertiary = Color(0xFF7A5AF8),
        onTertiary = Color.White,
        background = PageBackground,
        onBackground = TextPrimary,
        surface = ContentSurface,
        onSurface = TextPrimary,
        surfaceVariant = SecondarySurface,
        onSurfaceVariant = TextSecondary,
        outline = Color(0xFFD7DBE0),
        outlineVariant = Divider,
        error = Danger,
        onError = Color.White,
        errorContainer = Color(0xFFFEE4E2),
        onErrorContainer = Color(0xFF7A1B14),
        // Surface 层级：白 → 浅灰，供 BottomSheet / 弹窗 / 输入框取用
        surfaceDim = Color(0xFFDFE2E6),
        surfaceBright = ContentSurface,
        surfaceContainerLowest = ContentSurface,
        surfaceContainerLow = ContentSurface,
        surfaceContainer = SecondarySurface,
        surfaceContainerHigh = InputSurface,
        surfaceContainerHighest = PageBackground,
    )

    val DarkScheme = darkColorScheme(
        primary = DarkBrandPrimary,
        onPrimary = Color(0xFF002A52),
        primaryContainer = BrandSoftDark,
        onPrimaryContainer = Color(0xFFCFE6FF),
        secondary = Color(0xFF4BC3DD),
        onSecondary = Color(0xFF003441),
        secondaryContainer = Color(0xFF0B3F4E),
        onSecondaryContainer = Color(0xFFC4EEF8),
        tertiary = Color(0xFFA99BFF),
        onTertiary = Color(0xFF261A62),
        background = DarkPageBackground,
        onBackground = DarkTextPrimary,
        surface = DarkContentSurface,
        onSurface = DarkTextPrimary,
        surfaceVariant = DarkSecondarySurface,
        onSurfaceVariant = DarkTextSecondary,
        outline = Color(0xFF3A3F46),
        outlineVariant = DarkDivider,
        error = Color(0xFFFF7B72),
        onError = Color(0xFF4A0D08),
        errorContainer = Color(0xFF4D1A16),
        onErrorContainer = Color(0xFFFFD7D3),
        surfaceDim = Color(0xFF0B0D10),
        surfaceBright = Color(0xFF23262C),
        surfaceContainerLowest = Color(0xFF121417),
        surfaceContainerLow = DarkContentSurface,
        surfaceContainer = DarkSecondarySurface,
        surfaceContainerHigh = DarkInputSurface,
        surfaceContainerHighest = Color(0xFF2A2E34),
    )
}