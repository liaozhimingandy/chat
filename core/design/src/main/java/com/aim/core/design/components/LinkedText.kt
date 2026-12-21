package com.aim.core.design.components

import androidx.compose.foundation.text.ClickableText
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.isUnspecified
import com.aim.core.common.link.LinkTextParser

private const val LINK_TAG = "aim_link"

/**
 * 带链接的文本：把 `http(s)://` 与 `www.` 开头的片段渲染成可点击的链接。
 *
 * 放在 core:design 是为了让聊天气泡、群公告、个人资料副信息共用同一套排版与点击逻辑；
 * 真正的「怎么打开」由调用方通过 [onOpenUrl] 决定（统一走 core:navigation 的 LinkRouter），
 * 这样 core:design 不需要反向依赖导航模块。
 *
 * @param onOpenUrl 传 null 时退化为普通文本（例如被折叠的预览态）。
 */
@Composable
fun AimLinkedText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
    color: Color = LocalContentColor.current,
    fontSize: TextUnit = TextUnit.Unspecified,
    lineHeight: TextUnit = TextUnit.Unspecified,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
    linkColor: Color = MaterialTheme.colorScheme.primary,
    onTextLayout: (TextLayoutResult) -> Unit = {},
    onOpenUrl: ((String) -> Unit)? = null,
) {
    val effectiveStyle = style.copy(
        color = color,
        fontSize = if (fontSize.isUnspecified) style.fontSize else fontSize,
        lineHeight = if (lineHeight.isUnspecified) style.lineHeight else lineHeight,
    )
    val annotated = remember(text, effectiveStyle, linkColor, onOpenUrl) {
        buildAnnotatedString {
            append(text)
            if (onOpenUrl != null) {
                // 链接只做颜色 + 下划线下划线标识，不改变字号，避免气泡内文字大小跳动
                LinkTextParser.findLinks(text).forEach { span ->
                    addStyle(
                        SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline),
                        span.start,
                        span.end,
                    )
                    addStringAnnotation(LINK_TAG, span.url, span.start, span.end)
                }
            }
        }
    }
    ClickableText(
        text = annotated,
        modifier = modifier,
        style = effectiveStyle,
        maxLines = maxLines,
        overflow = overflow,
        onTextLayout = onTextLayout,
        onClick = { offset ->
            if (onOpenUrl == null) return@ClickableText
            // 同一下标可能匹配多个注解，取第一个即可：链接之间不重叠
            annotated.getStringAnnotations(LINK_TAG, offset, offset)
                .firstOrNull()
                ?.let { onOpenUrl(it.item) }
        },
    )
}

/** 仅用于「当前文本里有没有链接」这类排版决策，不渲染。 */
fun hasLink(text: String): Boolean = LinkTextParser.findLinks(text).isNotEmpty()

/** 内部使用：把纯文本转成带链接注解的 AnnotatedString（需要自定义渲染时复用）。 */
fun buildLinkedAnnotatedString(
    text: String,
    linkColor: Color,
): AnnotatedString = buildAnnotatedString {
    append(text)
    LinkTextParser.findLinks(text).forEach { span ->
        addStyle(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline), span.start, span.end)
        addStringAnnotation(LINK_TAG, span.url, span.start, span.end)
    }
}
