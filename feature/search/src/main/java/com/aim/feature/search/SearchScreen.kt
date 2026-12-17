package com.aim.feature.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.aim.core.design.components.AimAvatar
import com.aim.core.design.components.AimBannerTone
import com.aim.core.design.components.AimEmptyState
import com.aim.core.design.components.AimGroupAvatar
import com.aim.core.design.components.AimInfoBanner
import com.aim.core.design.components.AimSearchField
import com.aim.core.design.components.AimTopBar

@Composable
fun SearchScreen(
    onBack: () -> Unit,
    onOpenConversation: (String) -> Unit,
    onOpenContact: (String) -> Unit,
    onOpenGroup: (String) -> Unit,
    viewModel: SearchViewModel = hiltViewModel(),
) {
    val s by viewModel.state.collectAsState()
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        AimTopBar(
            title = "搜索",
            onBack = onBack,
            actions = { IconButton(onClick = viewModel::refresh) { Icon(Icons.Rounded.Refresh, contentDescription = "刷新") } },
        )
        AimSearchField(
            value = s.query,
            onValueChange = viewModel::setQuery,
            placeholder = "搜索好友、群组、会话标题或最新消息预览",
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        Spacer(Modifier.height(8.dp))
        AimInfoBanner(s.limitation, tone = AimBannerTone.INFO, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        when {
            !s.hasQuery -> AimEmptyState("输入关键词开始搜索", "支持好友备注/昵称/ID/标签、群名称/群 ID/简介、会话标题与最新预览", Icons.Rounded.Groups)
            s.total == 0 && s.refreshing -> com.aim.core.design.components.AimLoading("正在刷新本地索引…")
            s.total == 0 -> AimEmptyState("没有匹配结果", "未在好友、群组和已加载会话中找到「${s.query.trim()}」", Icons.Rounded.Groups)
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                if (s.friends.isNotEmpty()) {
                    item { SectionHeader("好友", s.friends.size) }
                    items(s.friends.size) { i ->
                        val f = s.friends[i]
                        Row(Modifier.fillMaxWidth().clickable { onOpenContact(f.friendUserID) }.padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                            AimAvatar(f.displayName, f.faceURL, size = 44.dp)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(f.displayName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "用户 ID：${f.friendUserID}" + (if (f.tags.isNotEmpty()) " · " + f.tags.joinToString(" ") { "#$it" } else ""),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
                if (s.groups.isNotEmpty()) {
                    item { SectionHeader("群组", s.groups.size) }
                    items(s.groups.size) { i ->
                        val g = s.groups[i]
                        Row(Modifier.fillMaxWidth().clickable { onOpenGroup(g.groupID) }.padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                            AimGroupAvatar(listOf(g.groupName.ifBlank { "群" }), size = 44.dp)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(g.groupName.ifBlank { g.groupID }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text("${g.memberCount} 人 · 群 ID ${g.groupID}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                if (s.conversations.isNotEmpty()) {
                    item { SectionHeader("会话（标题/最新预览）", s.conversations.size) }
                    items(s.conversations.size) { i ->
                        val c = s.conversations[i]
                        Row(Modifier.fillMaxWidth().clickable { onOpenConversation(c.conversationID) }.padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (c.isGroup) AimGroupAvatar(if (c.memberNames.isNotEmpty()) c.memberNames else listOf(c.title.ifBlank { "群" }), size = 44.dp)
                            else AimAvatar(c.title, c.faceURL, size = 44.dp)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(c.title.ifBlank { c.conversationID }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text(c.preview.ifBlank { "（暂无文本预览）" }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String, count: Int) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.width(6.dp))
        Text("$count", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}