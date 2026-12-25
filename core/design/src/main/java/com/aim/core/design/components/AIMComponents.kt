package com.aim.core.design.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.withTimeoutOrNull
import coil.compose.AsyncImage
import com.aim.core.design.theme.AimColor
import com.aim.core.design.theme.AimShapes
import com.aim.core.design.theme.AimSpacing
import androidx.compose.foundation.ExperimentalFoundationApi

private val avatarPalette = listOf(
    Color(0xFF027AFF), Color(0xFF7A5AF8), Color(0xFF0E9384), Color(0xFFDD2590),
    Color(0xFFE04F16), Color(0xFF2E90FA), Color(0xFF12B76A), Color(0xFF444CE7),
)

private fun avatarColor(name: String): Color {
    if (name.isBlank()) return avatarPalette.first()
    return avatarPalette[(name.hashCode() and 0x7fffffff) % avatarPalette.size]
}

/**
 * 未上传头像时的默认头像文字：昵称前两个字（微信同款）。
 * 英文名取前两个单词的首字母，例如 "John Smith" -> "JS"。
 */
private fun initials(name: String): String {
    val trimmed = name.trim()
    if (trimmed.isEmpty()) return "?"
    val words = trimmed.split(Regex("\\s+")).filter { it.isNotBlank() }
    if (words.size >= 2) {
        return (words[0].take(1) + words[1].take(1)).uppercase()
    }
    return trimmed.take(2).uppercase()
}

@Composable
fun AimAvatar(
    name: String,
    url: String? = null,
    size: Dp = 48.dp,
    modifier: Modifier = Modifier,
    shape: androidx.compose.ui.graphics.Shape = CircleShape,
    badge: (@Composable BoxScope.() -> Unit)? = null,
) {
    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        val rawUrl = url?.trim().orEmpty()
        val imageModel = if (rawUrl.isBlank()) "" else {
            com.aim.core.common.MediaUrl.resolve(rawUrl, com.aim.core.common.AimRuntimeConfig.mediaBaseUrl)
        }
        val avatarText = initials(name)
        Surface(
            modifier = Modifier.fillMaxSize().clip(shape),
            shape = shape,
            color = avatarColor(name),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = avatarText,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = (size.value * if (avatarText.length > 1) 0.30f else 0.38f).sp,
                    maxLines = 1,
                )
                if (imageModel.isNotBlank()) {
                    AsyncImage(
                        model = imageModel,
                        contentDescription = name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
        badge?.invoke(this)
    }
}

@Composable
fun AimGroupAvatar(names: List<String>, size: Dp = 48.dp, modifier: Modifier = Modifier) {
    if (names.size >= 2) {
        val mini = size * 0.56f
        Box(modifier = modifier.size(size)) {
            AimAvatar(names.getOrElse(0) { "群" }, size = mini, modifier = Modifier.align(Alignment.TopStart))
            AimAvatar(names.getOrElse(1) { "聊" }, size = mini, modifier = Modifier.align(Alignment.TopEnd))
            AimAvatar(names.getOrElse(2) { names.getOrElse(0) { "群" } }, size = mini, modifier = Modifier.align(Alignment.BottomCenter))
        }
    } else {
        Surface(
            modifier = modifier.size(size),
            shape = AimShapes.md,
            color = MaterialTheme.colorScheme.primaryContainer,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Groups, contentDescription = "群聊", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(size * 0.52f))
            }
        }
    }
}

/**
 * 微信式群头像：用群成员前 4 人的头像拼图。
 * 1 人单图、2 人左右、3 人左一右二、4 人 2×2；成员为空时退回「群聊」图标。
 */
@Composable
fun AimGroupAvatarGrid(
    members: List<Pair<String, String>>,
    size: Dp = 48.dp,
    modifier: Modifier = Modifier,
) {
    val people = members.take(4)
    if (people.isEmpty()) {
        AimGroupAvatar(listOf("群聊"), size = size, modifier = modifier)
        return
    }
    val gap = 1.5.dp
    val divider = MaterialTheme.colorScheme.surface
    val font = size.value * 0.22f
    Box(modifier = modifier.size(size).clip(RoundedCornerShape(size * 0.16f))) {
        when (people.size) {
            1 -> GroupAvatarCell(people[0].first, people[0].second, Modifier.fillMaxSize(), font)
            2 -> Row(Modifier.fillMaxSize()) {
                GroupAvatarCell(people[0].first, people[0].second, Modifier.weight(1f).fillMaxHeight(), font)
                Spacer(Modifier.width(gap).fillMaxHeight().background(divider))
                GroupAvatarCell(people[1].first, people[1].second, Modifier.weight(1f).fillMaxHeight(), font)
            }
            3 -> Row(Modifier.fillMaxSize()) {
                GroupAvatarCell(people[0].first, people[0].second, Modifier.weight(1f).fillMaxHeight(), font)
                Spacer(Modifier.width(gap).fillMaxHeight().background(divider))
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    GroupAvatarCell(people[1].first, people[1].second, Modifier.weight(1f).fillMaxWidth(), font)
                    Spacer(Modifier.height(gap).fillMaxWidth().background(divider))
                    GroupAvatarCell(people[2].first, people[2].second, Modifier.weight(1f).fillMaxWidth(), font)
                }
            }
            else -> Column(Modifier.fillMaxSize()) {
                Row(Modifier.weight(1f).fillMaxWidth()) {
                    GroupAvatarCell(people[0].first, people[0].second, Modifier.weight(1f).fillMaxHeight(), font)
                    Spacer(Modifier.width(gap).fillMaxHeight().background(divider))
                    GroupAvatarCell(people[1].first, people[1].second, Modifier.weight(1f).fillMaxHeight(), font)
                }
                Spacer(Modifier.height(gap).fillMaxWidth().background(divider))
                Row(Modifier.weight(1f).fillMaxWidth()) {
                    GroupAvatarCell(people[2].first, people[2].second, Modifier.weight(1f).fillMaxHeight(), font)
                    Spacer(Modifier.width(gap).fillMaxHeight().background(divider))
                    GroupAvatarCell(people[3].first, people[3].second, Modifier.weight(1f).fillMaxHeight(), font)
                }
            }
        }
    }
}

/** 群头像里的单个小头像：铺满所在格子，裁成直角。 */
@Composable
private fun GroupAvatarCell(name: String, url: String?, modifier: Modifier, fontSize: Float) {
    val rawUrl = url?.trim().orEmpty()
    val imageModel = if (rawUrl.isBlank()) "" else {
        com.aim.core.common.MediaUrl.resolve(rawUrl, com.aim.core.common.AimRuntimeConfig.mediaBaseUrl)
    }
    val display = name.trim().ifBlank { "群" }
    Surface(modifier = modifier, color = avatarColor(display)) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = initials(display),
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
                fontSize = fontSize.sp,
            )
            if (imageModel.isNotBlank()) {
                AsyncImage(
                    model = imageModel,
                    contentDescription = display,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

@Composable
fun AimPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    icon: ImageVector? = null,
) {
    Button(
        onClick = onClick,
        enabled = enabled && !loading,
        modifier = modifier.height(50.dp),
        shape = AimShapes.md,
        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 18.dp),
    ) {
        if (loading) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
        } else if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        }
        if (loading || icon != null) Spacer(Modifier.width(8.dp))
        Text(text, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun AimSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(46.dp),
        shape = AimShapes.md,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}

@Composable
fun AimTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String? = null,
    placeholder: String? = null,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    enabled: Boolean = true,
    leadingIcon: ImageVector? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else 6,
    supportingText: String? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        singleLine = singleLine,
        minLines = if (singleLine) 1 else minLines,
        maxLines = maxLines,
        label = label?.let { { Text(it) } },
        placeholder = placeholder?.let { { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)) } },
        leadingIcon = leadingIcon?.let { { Icon(it, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant) } },
        trailingIcon = trailingIcon,
        visualTransformation = visualTransformation,
        supportingText = supportingText?.let { { Text(it) } },
        shape = AimShapes.md,
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = MaterialTheme.colorScheme.primary,
            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
            focusedContainerColor = MaterialTheme.colorScheme.surface,
            unfocusedContainerColor = MaterialTheme.colorScheme.surface,
            disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
            focusedLabelColor = MaterialTheme.colorScheme.primary,
            cursorColor = MaterialTheme.colorScheme.primary,
        ),
    )
}

@Composable
fun AimSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String = "搜索",
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        singleLine = true,
        placeholder = { Text(placeholder, color = MaterialTheme.colorScheme.onSurfaceVariant) },
        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
        shape = AimShapes.xl,
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surface,
            unfocusedContainerColor = MaterialTheme.colorScheme.surface,
            focusedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
            unfocusedBorderColor = Color.Transparent,
            cursorColor = MaterialTheme.colorScheme.primary,
        ),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AimTopBar(
    title: String,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    titleSuffix: String? = null,
    actions: @Composable () -> Unit = {},
) {
    TopAppBar(
        title = {
            Column {
                if (titleSuffix.isNullOrBlank()) {
                    Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                } else {
                    // 尾巴（如群人数）单独排版，标题被省略号截断时也不会把它吞掉
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text(
                            title,
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Text(titleSuffix, style = MaterialTheme.typography.titleLarge, maxLines = 1)
                    }
                }
                if (!subtitle.isNullOrBlank()) {
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        },
        navigationIcon = {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                }
            }
        },
        actions = { actions() },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.background,
            titleContentColor = MaterialTheme.colorScheme.onBackground,
            actionIconContentColor = MaterialTheme.colorScheme.onBackground,
            navigationIconContentColor = MaterialTheme.colorScheme.onBackground,
        ),
    )
}

/**
 * Centered header used by the three home tabs (消息 / 通讯录 / 发现), matching WeChat:
 * the title sits in the exact horizontal center of the screen, actions live on the right,
 * and an optional back button on the left for sub pages.
 */
@Composable
fun AimCenteredTopBar(
    title: String,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Box(modifier = Modifier.fillMaxWidth().height(52.dp)) {
        Column(
            modifier = Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (onBack != null) {
            IconButton(onClick = onBack, modifier = Modifier.align(Alignment.CenterStart)) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
            }
        }
        Row(
            modifier = Modifier.align(Alignment.CenterEnd).padding(end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = actions,
        )
    }
}

/** Circular unread badge: counts above 99 collapse to "99+".
 *  免打扰会话与微信一致：只显示一个小红点，不显示数字。
 *  胶囊式自适应宽度（最小 18dp，随字数加宽），大字号下数字也不会被圆形裁掉。 */
@Composable
fun AimBadge(count: Int, muted: Boolean = false, modifier: Modifier = Modifier) {
    if (count <= 0) return
    if (muted) {
        Box(
            modifier = modifier
                .size(9.dp)
                .clip(CircleShape)
                .background(AimColor.Danger),
        )
        return
    }
    val label = if (count > 99) "99+" else count.toString()
    Box(
        modifier = modifier
            .heightIn(min = 18.dp)
            .widthIn(min = 18.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(AimColor.Danger)
            .padding(horizontal = 5.dp, vertical = 1.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = Color.White,
            fontSize = 10.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/**
 * 头像 + 右上角未读角标（微信式）：角标压在头像右上角，略微外溢。
 * - [badgeCount] <= 0 不显示角标；
 * - [badgeDotOnly] 为 true 时（免打扰会话、手动标为未读）只显示小红点，不显示数字。
 */
@Composable
fun AimAvatarBadge(
    badgeCount: Int,
    modifier: Modifier = Modifier,
    badgeDotOnly: Boolean = false,
    avatar: @Composable () -> Unit,
) {
    Box(modifier = modifier) {
        avatar()
        if (badgeCount > 0) {
            AimBadge(
                count = badgeCount,
                muted = badgeDotOnly,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    // 小红点比数字角标小，偏移收一点才能贴住头像边缘
                    .offset(
                        x = if (badgeDotOnly) 2.dp else 4.dp,
                        y = if (badgeDotOnly) (-2).dp else (-3).dp,
                    )
                    // 红点压在头像上，加一圈白色描边保证在深色头像上也看得清
                    .then(if (badgeDotOnly) Modifier.border(1.5.dp, Color.White, CircleShape) else Modifier),
            )
        }
    }
}

@Composable
fun AimLoading(message: String = "加载中…", modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        CircularProgressIndicator(modifier = Modifier.size(30.dp), strokeWidth = 3.dp)
        Spacer(Modifier.height(12.dp))
        Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun AimEmptyState(
    title: String,
    message: String = "",
    icon: ImageVector = Icons.Rounded.Inbox,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier.size(64.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(30.dp))
        }
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (message.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(16.dp))
            AimSecondaryButton(actionLabel, onAction)
        }
    }
}

@Composable
fun AimErrorState(message: String, onRetry: (() -> Unit)? = null, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(42.dp))
        Spacer(Modifier.height(12.dp))
        Text("出现错误", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (onRetry != null) {
            Spacer(Modifier.height(14.dp))
            AimSecondaryButton("重试", onRetry)
        }
    }
}

enum class AimBannerTone { INFO, WARNING, ERROR, SUCCESS }

/** 只用于「看完就收起」的按钮文案；带这个文案的提示条会自动消失。 */
private const val AUTO_DISMISS_LABEL = "关闭"

/**
 * 提示条（成功 / 警告 / 错误）。
 *
 * 「关闭」这类一次性提示默认在 [com.aim.core.common.AimHints.durationMs]（默认 2s）后自动消失，
 * 不需要用户手动点关闭；带其它动作按钮（例如「去开启」「重试」）的可长期停留。
 * 自动消失时长可在构建时统一配置，见 `gradle.properties` 的 `aimHintDurationMs`。
 */
@Composable
fun AimInfoBanner(
    text: String,
    modifier: Modifier = Modifier,
    tone: AimBannerTone = AimBannerTone.INFO,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    autoDismissMs: Int = if (actionLabel == AUTO_DISMISS_LABEL) com.aim.core.common.AimHints.durationMs else 0,
) {
    // 一次性提示：到时间自己收起来，用户不用手动关
    if (autoDismissMs > 0 && onAction != null) {
        LaunchedEffect(text, autoDismissMs) {
            kotlinx.coroutines.delay(autoDismissMs.toLong())
            onAction.invoke()
        }
    }
    // 横幅底色跟随深浅主题：深色下用低明度底 + 高亮文字，避免浅色 tint 直接套到深色界面
    val bannerDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val (bg, fg) = when (tone) {
        AimBannerTone.INFO -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        AimBannerTone.WARNING -> if (bannerDark) AimColor.BannerWarningBgDark to AimColor.BannerWarningFgDark
            else AimColor.BannerWarningBg to AimColor.BannerWarningFg
        AimBannerTone.ERROR -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
        AimBannerTone.SUCCESS -> if (bannerDark) AimColor.BannerSuccessBgDark to AimColor.BannerSuccessFgDark
            else AimColor.BannerSuccessBg to AimColor.BannerSuccessFg
    }
    Surface(modifier = modifier.fillMaxWidth(), shape = AimShapes.md, color = bg) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, color = fg, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            if (actionLabel != null && onAction != null) {
                TextButton(onClick = onAction) { Text(actionLabel, color = fg, fontWeight = FontWeight.SemiBold) }
            }
        }
    }
}

/**
 * 微信风格的网络状态横幅：通栏浅红色细条，位于标题下方、列表上方。
 * 高度随内容自适应，不遮挡列表；网络恢复后由调用方收起。
 */
@Composable
fun AimNetworkBanner(text: String, modifier: Modifier = Modifier) {
    // 浅红底 + 深红字（微信断网提示），跟随深浅色主题
    val bg = MaterialTheme.colorScheme.errorContainer
    val fg = MaterialTheme.colorScheme.onErrorContainer
    Surface(modifier = modifier.fillMaxWidth(), color = bg) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Rounded.ErrorOutline,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = fg,
            )
            Spacer(Modifier.width(6.dp))
            Text(text, style = MaterialTheme.typography.bodySmall, color = fg)
        }
    }
}

@Composable
fun AimSectionCard(
    modifier: Modifier = Modifier,
    title: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = AimShapes.lg,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(0.7.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(14.dp)) {
            if (!title.isNullOrBlank()) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(10.dp))
            }
            content()
        }
    }
}

/** 设置分组中的一个条目：图标 + 标题 +（可选）右侧值，点击进入下一级。 */
data class AimSettingItem(
    val icon: ImageVector,
    val title: String,
    val value: String? = null,
    val valueColor: Color? = null,
    val onClick: (() -> Unit)? = null,
    val trailing: (@Composable () -> Unit)? = null,
)

/**
 * iOS / 微信风格的分组设置列表：分组标题在卡片外部，卡片内条目之间使用内缩分割线，
 * 条目只保留图标与标题，右侧为可选值或箭头，不再堆叠说明性副标题。
 */
@Composable
fun AimSettingsGroup(
    items: List<AimSettingItem>,
    modifier: Modifier = Modifier,
    title: String? = null,
    footer: String? = null,
) {
    Column(modifier.fillMaxWidth()) {
        if (!title.isNullOrBlank()) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.9f),
                modifier = Modifier.padding(start = 16.dp, bottom = 6.dp),
            )
        }
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = AimShapes.lg,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(0.7.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column {
                items.forEachIndexed { index, item ->
                    AimSettingRowContent(item)
                    if (index != items.lastIndex) {
                        Box(
                            Modifier
                                .padding(start = 58.dp, end = 16.dp)
                                .fillMaxWidth()
                                .height(0.7.dp)
                                .background(MaterialTheme.colorScheme.outlineVariant),
                        )
                    }
                }
            }
        }
        if (!footer.isNullOrBlank()) {
            Text(
                text = footer,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp),
            )
        }
    }
}

@Composable
private fun AimSettingRowContent(item: AimSettingItem) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (item.onClick != null) {
                    Modifier.clickable(onClick = item.onClick)
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(30.dp).clip(AimShapes.sm).background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(item.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(17.dp))
        }
        Spacer(Modifier.width(12.dp))
        Text(
            item.title,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            // 标题吃掉剩余空间：右侧的箭头 / 开关 / 勾 / 值一律贴最右（微信设置页效果）
            modifier = Modifier.weight(1f),
        )
        if (item.value != null) {
            Spacer(Modifier.width(8.dp))
            Text(
                item.value,
                style = MaterialTheme.typography.bodyMedium,
                color = item.valueColor ?: MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 150.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.End,
            )
        }
        if (item.trailing != null) {
            item.trailing.invoke()
        } else if (item.onClick != null) {
            Icon(
                Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
fun AimSettingsRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(38.dp).clip(AimShapes.sm).background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        trailing?.invoke()
    }
}

/** LINE 风格气泡的尾巴宽度；气泡内边距与群聊昵称都按它留白。 */
private val LINE_BUBBLE_TAIL_PADDING = 10.dp

private val LINE_BUBBLE_MINE: Shape = LineBubbleShape(isMine = true, tailWidth = LINE_BUBBLE_TAIL_PADDING)
private val LINE_BUBBLE_OTHER: Shape = LineBubbleShape(isMine = false, tailWidth = LINE_BUBBLE_TAIL_PADDING)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AimMessageBubble(
    isMine: Boolean,
    avatarName: String,
    avatarUrl: String? = null,
    senderName: String? = null,
    showAvatar: Boolean = true,
    footer: String = "",
    footerContent: (@Composable () -> Unit)? = null,
    /**
     * 气泡左侧的状态位（微信式）：自己发出的消息在「发送中」显示圆形进度、失败显示可点重发的感叹号，
     * 发送成功后不再渲染任何内容。放在气泡左侧而不是气泡下方，避免底部文字把列表撑高。
     */
    leadingStatus: (@Composable () -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    onAvatarClick: (() -> Unit)? = null,
    /** 图片/视频等自带圆角的内容使用裸内容模式：不加气泡底色与内边距，避免图片四周出现气泡色空隙。 */
    bareContent: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val longPress = onLongClick
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = if (isMine) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Top,
    ) {
        if (!isMine && showAvatar) {
            Box(if (onAvatarClick != null) Modifier.clip(androidx.compose.foundation.shape.CircleShape).clickable(onClick = onAvatarClick) else Modifier) {
                AimAvatar(avatarName, avatarUrl, size = 36.dp)
            }
        }
        if (!isMine && showAvatar) Spacer(Modifier.width(8.dp))
        val bubbleShape: androidx.compose.ui.graphics.Shape =
            if (bareContent) AimShapes.sm else if (isMine) LINE_BUBBLE_MINE else LINE_BUBBLE_OTHER
        Column(horizontalAlignment = if (isMine) Alignment.End else Alignment.Start, modifier = Modifier.widthIn(max = 292.dp)) {
            if (!isMine && !senderName.isNullOrBlank()) {
                // 群聊昵称贴着气泡左上角（与气泡内文字左边缘对齐），像微信那样紧邻头像
                Text(
                    senderName,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = LINE_BUBBLE_TAIL_PADDING + 3.dp, end = 4.dp, bottom = 3.dp),
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
            // 自己的消息：发送中/失败的状态位贴着气泡左侧并只与气泡垂直居中（微信效果）
            if (isMine && leadingStatus != null) {
                Box(Modifier.padding(end = 6.dp)) { leadingStatus() }
            }
            Surface(
                shape = bubbleShape,
                color = when {
                    bareContent -> Color.Transparent
                    // 自己：固定的微信/LINE 蓝底，浅色深色都用同一个蓝，文字纯白；
                    // 对方：浅色模式纯白气泡 + 深色文字，深色模式深灰气泡 + 浅色文字。
                    isMine -> AimColor.ChatMine
                    else -> MaterialTheme.colorScheme.surface
                },
                contentColor = when {
                    bareContent -> LocalContentColor.current
                    isMine -> Color.White
                    else -> MaterialTheme.colorScheme.onSurface
                },
                border = if (isMine || bareContent) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                modifier = Modifier
                    // 微信式长按：在 Initial 阶段先接管按下事件。
                    // 气泡内的文本用 ClickableText、图片/视频自带 clickable，都会在 Main 阶段
                    // 消费掉手势，父级 combinedClickable 的长按就再也收不到 —— 这正是
                    // 「文字消息长按没反应、只有表情能弹菜单」的根因。
                    .pointerInput(longPress) {
                        if (longPress == null) return@pointerInput
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            // 超时前松手或移动超过阈值，说明不是长按，交还给子级当点击处理
                            val aborted = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    val change = event.changes.firstOrNull { it.id == down.id }
                                        ?: return@withTimeoutOrNull true
                                    if (!change.pressed) return@withTimeoutOrNull true
                                    if ((change.position - down.position).getDistance() >
                                        viewConfiguration.touchSlop * 2
                                    ) {
                                        return@withTimeoutOrNull true
                                    }
                                }
                            }
                            if (aborted != null) return@awaitEachGesture
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            longPress.invoke()
                            // 长按已触发：吞掉后续事件，避免松手时子级再触发一次点击/取消
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                var stillPressed = false
                                event.changes.forEach { change ->
                                    if (change.pressed) {
                                        change.consume()
                                        stillPressed = true
                                    }
                                }
                                if (!stillPressed) break
                            }
                        }
                    }
                    .combinedClickable(onClick = {}),
            ) {
                Column(
                    Modifier.padding(
                        if (bareContent) PaddingValues(0.dp)
                        else PaddingValues(
                            // 尾巴占据的那一侧多留出尖角宽度，文字/图标不会压到尾巴上
                            start = 13.dp + if (isMine) 0.dp else LINE_BUBBLE_TAIL_PADDING,
                            end = 13.dp + if (isMine) LINE_BUBBLE_TAIL_PADDING else 0.dp,
                            top = 12.dp,
                            bottom = 10.dp,
                        ),
                    ),
                    content = content,
                )
            }
            }
            if (footer.isNotBlank()) {
                Text(footer, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 3.dp))
            }
            footerContent?.invoke()
        }
        if (isMine && showAvatar) Spacer(Modifier.width(8.dp))
        if (isMine && showAvatar) {
            Box(if (onAvatarClick != null) Modifier.clip(androidx.compose.foundation.shape.CircleShape).clickable(onClick = onAvatarClick) else Modifier) {
                AimAvatar(avatarName, avatarUrl, size = 36.dp)
            }
        }
    }
}

@Composable
fun AimConfirmDialog(
    title: String,
    message: String,
    confirmText: String = "确定",
    dismissText: String = "取消",
    danger: Boolean = false,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(confirmText, color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(dismissText) } },
        shape = AimShapes.lg,
    )
}

@Composable
fun AimDivider(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)))
}