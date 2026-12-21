package com.aim.core.design.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.aim.core.design.theme.AimShapes

/**
 * 资料页（好友 / 非好友 / 群聊）的统一头部卡片，参考微信资料页：
 * 居中的头像或群头像 → 名称 → 若干行副信息 →（可选）标签胶囊 → 底部操作区。
 *
 * 各业务页面只负责传入头像与操作，不再各自拼一套排版，保证三处资料页观感一致。
 */
@Composable
fun AimProfileHeaderCard(
    title: String,
    avatar: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    titleMuted: Boolean = false,
    subtitles: List<String> = emptyList(),
    tags: List<String> = emptyList(),
    /** 副信息里的 http(s) 链接点击出口（签名、简介中常带主页地址）；为 null 时按普通文本渲染。 */
    onOpenUrl: ((String) -> Unit)? = null,
    actions: (@Composable ColumnScope.() -> Unit)? = null,
) {
    AimSectionCard(modifier = modifier) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            avatar()
            Spacer(Modifier.height(12.dp))
            Text(
                title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                color = if (titleMuted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            )
            subtitles.filter { it.isNotBlank() }.forEach { line ->
                Spacer(Modifier.height(3.dp))
                if (onOpenUrl == null) {
                    Text(
                        line,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                } else {
                    // 签名里的主页 / 链接可点击，走统一 LinkRouter（内置浏览器）
                    AimLinkedText(
                        text = line,
                        modifier = Modifier.fillMaxWidth(),
                        style = MaterialTheme.typography.bodyMedium.copy(textAlign = TextAlign.Center),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        onOpenUrl = onOpenUrl,
                    )
                }
            }
            if (tags.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                AimProfileTags(tags)
            }
            if (actions != null) {
                Spacer(Modifier.height(18.dp))
                actions()
            }
        }
    }
}

/** 资料页副信息里的标签胶囊，例如好友标签、「仅自己可见」等。 */
@Composable
fun AimProfileTags(tags: List<String>, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        tags.filter { it.isNotBlank() }.forEach { tag ->
            Box(
                Modifier
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.10f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            ) {
                Text(
                    if (tag.startsWith("#")) tag else "#$tag",
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
    }
}

/** 用户资料页头像：未设置头像时回退到名称首两字，与通讯录保持一致。 */
@Composable
fun AimUserProfileAvatar(
    name: String,
    faceURL: String?,
    size: Dp = 86.dp,
) {
    AimAvatar(name = name, url = faceURL?.takeIf { it.isNotBlank() }, size = size)
}

/**
 * 资料页底部的危险操作块（删除好友、退出群聊等）：
 * 微信里这些操作单独成一块、红字居中，不和普通设置项混在一起。
 */
@Composable
fun AimProfileDangerAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Surface(
        modifier = modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick),
        shape = AimShapes.lg,
        color = MaterialTheme.colorScheme.surface,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.bodyLarge,
            color = if (enabled) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(vertical = 15.dp),
        )
    }
}
