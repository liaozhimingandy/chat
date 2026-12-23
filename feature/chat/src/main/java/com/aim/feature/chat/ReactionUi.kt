package com.aim.feature.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aim.core.design.components.AimAvatar
import com.aim.core.model.ReactionProtocol
import com.aim.core.model.ReactionSummary
import com.aim.core.model.ReactorUser

/**
 * 长按快捷栏：SDK 定义的六种标准回应，点一下立即提交（已回应则取消）。
 * 只占用一行 38dp 高，放在消息操作菜单顶部，不遮挡消息主体。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ReactionQuickBar(
    onReact: (String) -> Unit,
    modifier: Modifier = Modifier,
    busyEmojis: Set<String> = emptySet(),
) {
    Row(
        modifier = modifier.padding(start = 4.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ReactionProtocol.ALLOWED.forEach { emoji ->
            val busy = emoji in busyEmojis
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .combinedClickable(enabled = !busy, onClick = { onReact(emoji) }),
                contentAlignment = Alignment.Center,
            ) {
                Text(emoji, fontSize = 20.sp)
            }
        }
    }
}

/**
 * 气泡下方的回应汇总。
 *
 * 交互：点击 = 添加/取消自己的回应；长按 = 查看「谁回应了」。
 * 这样单击语义与 WhatsApp / Telegram 一致（单击即表态），人员列表通过长按进入，
 * 避免「单击既表态又弹层」的歧义。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReactionChipRow(
    summaries: List<ReactionSummary>,
    myID: String,
    mineMessage: Boolean,
    busyEmojis: Set<String>,
    onToggle: (String) -> Unit,
    onShowReactors: (String) -> Unit,
) {
    val visible = ReactionProtocol.order(summaries)
    if (visible.isEmpty()) return
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = if (mineMessage) 44.dp else 52.dp,
                end = if (mineMessage) 52.dp else 44.dp,
                top = 2.dp,
            ),
        horizontalArrangement = if (mineMessage) Arrangement.End else Arrangement.Start,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        visible.forEach { summary ->
            ReactionChip(
                summary = summary,
                selected = summary.mine(myID),
                busy = summary.emoji in busyEmojis,
                onClick = { onToggle(summary.emoji) },
                onLongClick = { onShowReactors(summary.emoji) },
            )
            Spacer(Modifier.width(4.dp))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ReactionChip(
    summary: ReactionSummary,
    selected: Boolean,
    busy: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(11.dp),
        color = if (selected) colors.primary.copy(alpha = 0.14f) else colors.surfaceVariant.copy(alpha = 0.75f),
        border = BorderStroke(
            1.dp,
            if (selected) colors.primary.copy(alpha = 0.55f) else colors.outlineVariant.copy(alpha = 0.6f),
        ),
        modifier = Modifier.height(22.dp),
    ) {
        Row(
            modifier = Modifier
                .combinedClickable(enabled = !busy, onClick = onClick, onLongClick = onLongClick)
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(summary.emoji, fontSize = 11.sp)
            Spacer(Modifier.width(3.dp))
            Text(
                summary.count.toString(),
                fontSize = 11.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) colors.primary else colors.onSurfaceVariant,
            )
        }
    }
}

/**
 * 「谁回应了」弹层内容：头像 + 昵称 + Emoji 全部来自服务端真实数据。
 * 资料缺失时退回 userID 展示，头像加载失败由 AimAvatar 自身降级，不阻塞列表。
 */
@Composable
fun ReactorSheetContent(
    sheet: ReactorSheet,
    onRetry: () -> Unit,
    onOpenUser: (String) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(sheet.emoji, fontSize = 20.sp)
            Spacer(Modifier.width(8.dp))
            val title = when {
                sheet.loading -> "正在加载回应…"
                sheet.users.isEmpty() -> "回应"
                else -> "${sheet.users.size} 人回应"
            }
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(10.dp))
        when {
            sheet.loading -> Box(
                Modifier.fillMaxWidth().height(120.dp),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
            }

            sheet.error != null -> Column(Modifier.fillMaxWidth()) {
                Text(
                    "加载回应失败：${sheet.error}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                TextButton(onClick = onRetry) { Text("重试") }
            }

            sheet.users.isEmpty() -> Text(
                "还没有人回应",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 12.dp),
            )

            else -> LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                items(sheet.users, key = { it.userID }) { user -> ReactorRow(user, onOpenUser) }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ReactorRow(user: ReactorUser, onOpenUser: (String) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .combinedClickable(onClick = { if (user.userID.isNotBlank()) onOpenUser(user.userID) })
            .padding(vertical = 7.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AimAvatar(name = user.displayName, url = user.faceURL, size = 36.dp)
        Spacer(Modifier.width(10.dp))
        Text(
            user.displayName,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(user.emoji, fontSize = 16.sp)
    }
}