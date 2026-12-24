package com.aim.feature.chat

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.text.ClickableText
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import com.aim.core.common.link.LinkTextParser
import com.aim.core.design.theme.AimColor
import com.aim.core.design.components.AimLinkedText
import com.aim.core.navigation.LinkRouter
import com.aim.core.model.MentionElem

private const val MENTION_TAG = "aim_mention"

/** 排版后超过该行数即视为“刷屏”长消息 */
private const val LONG_TEXT_LINES = 9

/** 折叠后展示的行数 */
private const val COLLAPSED_LINES = 2

/**
 * 气泡里的文本消息：
 * - 普通消息按原文完整显示；
 * - 排版后超过 9 行的长消息自动收到 2 行，并出现“更多”按钮，点击进入全文页。
 * 是否折叠由真实排版结果（onTextLayout 行数）决定，因此不同屏幕宽度、字号、换行都自适应。
 */
@Composable
fun TextMessageContent(
    text: String,
    onExpand: (String) -> Unit,
) {
    // -1 表示尚未测量；测量到的行数用于判断是否属于长消息
    var laidOutLines by remember(text) { mutableIntStateOf(-1) }
    val collapsed = laidOutLines > LONG_TEXT_LINES
    val context = LocalContext.current
    Column {
        AimLinkedText(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            // 气泡底色（自己的是主色、对方的是白底）由 LocalContentColor 跟随，链接同色加下划线
            color = androidx.compose.material3.LocalContentColor.current,
            linkColor = androidx.compose.material3.LocalContentColor.current,
            maxLines = if (collapsed) COLLAPSED_LINES else Int.MAX_VALUE,
            overflow = if (collapsed) TextOverflow.Ellipsis else TextOverflow.Clip,
            onTextLayout = { result ->
                if (laidOutLines < 0) laidOutLines = result.lineCount
            },
            // 消息里的普通链接统一交给 LinkRouter：默认在 AIM 内置浏览器打开
            onOpenUrl = { url -> LinkRouter.open(context, url) },
        )
        if (collapsed) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = "更多",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clickable { onExpand(text) },
            )
        }
    }
}

/** 群聊 @ 消息气泡：高亮 @ 片段，点击成员进入资料；同时保留普通链接识别。 */
@Composable
fun AtTextMessageContent(
    text: String,
    mentions: List<MentionElem>,
    quotedSender: String = "",
    quotedText: String = "",
    onMentionClick: ((MentionElem) -> Unit)? = null,
    onExpand: (String) -> Unit,
) {
    var laidOutLines by remember(text) { mutableIntStateOf(-1) }
    val collapsed = laidOutLines > LONG_TEXT_LINES
    val context = LocalContext.current
    val contentColor = LocalContentColor.current
    val mentionColor = if (contentColor.isLight()) AimColor.MentionHighlight else MaterialTheme.colorScheme.primary
    val validMentions = remember(text, mentions) {
        mentions.filter { it.start >= 0 && it.length > 0 && it.end <= text.length }
            .sortedBy { it.start }
    }
    val annotated = remember(text, validMentions, mentionColor) {
        buildAnnotatedString {
            append(text)
            LinkTextParser.findLinks(text).forEach { span ->
                addStyle(SpanStyle(color = contentColor, textDecoration = TextDecoration.Underline), span.start, span.end)
                addStringAnnotation("aim_link", span.url, span.start, span.end)
            }
            validMentions.forEach { m ->
                addStyle(SpanStyle(color = mentionColor, fontWeight = FontWeight.SemiBold), m.start, m.end)
                addStringAnnotation(MENTION_TAG, m.userID.ifBlank { if (m.isAll) "all" else "" }, m.start, m.end)
            }
        }
    }
    Column {
        if (quotedText.isNotBlank() || quotedSender.isNotBlank()) {
            Surface(color = contentColor.copy(alpha = 0.08f), shape = androidx.compose.foundation.shape.RoundedCornerShape(6.dp)) {
                Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                    if (quotedSender.isNotBlank()) Text(quotedSender, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                    Text(quotedText.ifBlank { "引用内容" }, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.height(6.dp))
        }
        ClickableText(
            text = annotated,
            style = MaterialTheme.typography.bodyLarge.copy(color = contentColor),
            maxLines = if (collapsed) COLLAPSED_LINES else Int.MAX_VALUE,
            overflow = if (collapsed) TextOverflow.Ellipsis else TextOverflow.Clip,
            onTextLayout = { result -> if (laidOutLines < 0) laidOutLines = result.lineCount },
            onClick = { offset ->
                val mention = annotated.getStringAnnotations(MENTION_TAG, offset, offset).firstOrNull()
                if (mention != null) {
                    val m = validMentions.firstOrNull { offset >= it.start && offset < it.end }
                    if (m != null) onMentionClick?.invoke(m)
                    return@ClickableText
                }
                annotated.getStringAnnotations("aim_link", offset, offset).firstOrNull()?.let {
                    LinkRouter.open(context, it.item)
                }
            },
        )
        if (collapsed) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = "更多",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clickable { onExpand(text) },
            )
        }
    }
}

private fun Color.isLight(): Boolean = (red * 0.299f + green * 0.587f + blue * 0.114f) > 0.7f

/** 全文页：与微信“全文”一致，整页展示消息内容，支持选中与复制。 */
@Composable
fun FullTextPageDialog(
    sender: String,
    text: String,
    onDismiss: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().statusBarsPadding()) {
                Row(
                    Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                    }
                    Text(
                        "全文",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(text))
                            Toast.makeText(context, "已复制全文", Toast.LENGTH_SHORT).show()
                        },
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = "复制全文")
                    }
                }
                if (sender.isNotBlank()) {
                    Text(
                        sender,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                    )
                }
                Column(
                    Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.surface)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    // 全文页同样支持点链接：普通链接在 AIM 内置浏览器打开
                    AimLinkedText(
                        text = text,
                        style = MaterialTheme.typography.bodyLarge,
                        onOpenUrl = { url -> LinkRouter.open(context, url) },
                    )
                }
            }
        }
    }
}
