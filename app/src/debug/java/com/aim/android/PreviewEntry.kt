package com.aim.android

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.People
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.aim.core.design.theme.AimTheme

/**
 * DEBUG-ONLY entry. Default launches the local Preview Mode directly into the main UI.
 * The real server test mode is the unchanged production AimApp pointed at 192.168.0.105:10002/10001.
 * This whole source file is compiled only into the debug source set; release has its own AimEntry.
 */
@Composable
fun AimEntry(openCallFromNotification: Boolean = false) {
    var screen by rememberSaveable { mutableStateOf("preview") }
    when (screen) {
        "preview" -> PreviewApp(
            onExit = { screen = "landing" },
            onSwitchToServer = { screen = "server" },
        )
        "landing" -> PreviewLanding(
            onPreview = { screen = "preview" },
            onServer = { screen = "server" },
        )
        else -> {
            val vm: AppViewModel = hiltViewModel()
            Box(Modifier.fillMaxSize()) {
                AimApp(openCallFromNotification = openCallFromNotification)
                TextButton(
                    onClick = { vm.logoutCurrentSession(); screen = "landing" },
                    modifier = Modifier.align(Alignment.TopEnd),
                ) { Text("退出服务器测试") }
            }
        }
    }
}

/** Isolated in-memory demo repository: never touches aim.db, SDK, network, RTC or push. */
internal object PreviewRepository {
    data class Conversation(val id: String, val title: String, val lastMessage: String, val time: String, val unread: Int)
    data class Contact(val id: String, val name: String, val role: String)
    data class Message(val id: String, val fromMe: Boolean, val text: String)

    private var seq = 0

    fun conversations(): List<Conversation> = listOf(
        Conversation("preview-1", "林夏（演示）", "周末一起去爬山吗？", "10:24", 2),
        Conversation("preview-2", "AIM 产品群（演示）", "新版预览模式已就绪", "昨天", 0),
        Conversation("preview-3", "陈默（演示）", "视频通话测试通过了吗？", "周二", 1),
    )

    fun contacts(): List<Contact> = listOf(
        Contact("preview-u1", "林夏", "演示好友"),
        Contact("preview-u2", "陈默", "演示同事"),
        Contact("preview-u3", "白露", "演示群聊成员"),
    )

    fun messages(conversationID: String): List<Message> = when (conversationID) {
        "preview-1" -> listOf(
            Message("m1", false, "最近怎么样？"),
            Message("m2", true, "挺好的，在本地体验模式里逛了逛。"),
            Message("m3", false, "周末一起去爬山吗？"),
        )
        "preview-2" -> listOf(
            Message("m4", false, "AIM 新版预览数据已准备好。"),
            Message("m5", true, "收到，不会影响正式账号数据。"),
        )
        else -> listOf(Message("m6", false, "视频通话测试通过了吗？"))
    }

    /** Demo-only reply; stays in memory and is explicitly labelled as preview data. */
    fun reply(conversationID: String, input: String): List<Message> = listOf(
        Message("p-${seq++}-${System.nanoTime()}", false, "[演示自动回复] 已记录：$input"),
    )
}

@Composable
private fun PreviewLanding(onPreview: () -> Unit, onServer: () -> Unit) {
    AimTheme(darkTheme = isSystemInDarkTheme()) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(
                Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("AIM 调试入口", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(12.dp))
                Text("预览模式使用本地演示数据；服务器测试模式连接 192.168.0.105 真实服务。", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(28.dp))
                Button(onClick = onPreview, modifier = Modifier.fillMaxWidth()) { Text("进入体验模式（本地演示）") }
                Spacer(Modifier.height(12.dp))
                OutlinedButton(onClick = onServer, modifier = Modifier.fillMaxWidth()) { Text("进入服务器测试模式（192.168.0.105）") }
            }
        }
    }
}

private enum class PreviewTab(val label: String) { CHATS("消息"), CONTACTS("通讯录"), DISCOVERY("发现"), PROFILE("我的") }

@Composable
private fun PreviewApp(onExit: () -> Unit, onSwitchToServer: () -> Unit) {
    AimTheme(darkTheme = isSystemInDarkTheme()) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            var tabName by rememberSaveable { mutableStateOf(PreviewTab.CHATS.name) }
            val tab = runCatching { PreviewTab.valueOf(tabName) }.getOrDefault(PreviewTab.CHATS)
            var openChat by rememberSaveable { mutableStateOf<String?>(null) }
            var conversations by remember { mutableStateOf(PreviewRepository.conversations()) }

            if (openChat != null) {
                PreviewChat(
                    conversationID = openChat!!,
                    title = conversations.firstOrNull { it.id == openChat }?.title ?: "演示会话",
                    onBack = { openChat = null },
                )
            } else {
                Column(Modifier.fillMaxSize()) {
                    Surface(color = MaterialTheme.colorScheme.primaryContainer) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Preview Mode · 本地演示数据，不连接服务器", modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                            TextButton(onClick = onSwitchToServer) { Text("服务器测试") }
                            TextButton(onClick = onExit) { Text("退出体验") }
                        }
                    }
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        when (tab) {
                            PreviewTab.CHATS -> LazyColumn(Modifier.fillMaxSize()) {
                                items(conversations) { conv ->
                                    Row(
                                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(conv.title, fontWeight = FontWeight.SemiBold)
                                            Text(conv.lastMessage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        Column(horizontalAlignment = Alignment.End) {
                                            Text(conv.time, style = MaterialTheme.typography.labelSmall)
                                            if (conv.unread > 0) Text("${conv.unread} 条未读", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                        }
                                        TextButton(onClick = { openChat = conv.id }) { Text("打开") }
                                    }
                                }
                            }
                            PreviewTab.CONTACTS -> LazyColumn(Modifier.fillMaxSize()) {
                                items(PreviewRepository.contacts()) { c ->
                                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
                                        Text(c.name, fontWeight = FontWeight.SemiBold)
                                        Text(c.role, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                            PreviewTab.DISCOVERY -> Column(Modifier.fillMaxSize().padding(20.dp)) {
                                Text("发现（演示）", style = MaterialTheme.typography.titleLarge)
                                Spacer(Modifier.height(12.dp))
                                Text("这里是本地预览内容，不会发起网络请求或触发真实推送、RTC 通话。")
                            }
                            PreviewTab.PROFILE -> Column(Modifier.fillMaxSize().padding(20.dp)) {
                                Text("体验用户（演示）", style = MaterialTheme.typography.titleLarge)
                                Spacer(Modifier.height(12.dp))
                                Text("当前为 Debug Preview Mode，数据仅保存在内存中，退出即清空。")
                                Spacer(Modifier.height(24.dp))
                                OutlinedButton(onClick = onSwitchToServer, modifier = Modifier.fillMaxWidth()) { Text("切换到服务器测试模式") }
                                Spacer(Modifier.height(10.dp))
                                OutlinedButton(onClick = onExit, modifier = Modifier.fillMaxWidth()) { Text("退出体验并返回登录入口") }
                            }
                        }
                    }
                    NavigationBar {
                        PreviewTab.entries.forEach { item ->
                            NavigationBarItem(
                                selected = tab == item,
                                onClick = { tabName = item.name },
                                icon = {
                                    Icon(
                                        when (item) {
                                            PreviewTab.CHATS -> Icons.Rounded.ChatBubble
                                            PreviewTab.CONTACTS -> Icons.Rounded.People
                                            PreviewTab.DISCOVERY -> Icons.Rounded.Explore
                                            PreviewTab.PROFILE -> Icons.Rounded.Person
                                        },
                                        contentDescription = item.label,
                                    )
                                },
                                label = { Text(item.label) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviewChat(conversationID: String, title: String, onBack: () -> Unit) {
    var messages by remember { mutableStateOf(PreviewRepository.messages(conversationID)) }
    var input by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("返回") }
            Text(title, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text("演示", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        }
        Surface(color = MaterialTheme.colorScheme.secondaryContainer) {
            Text("本地演示会话：消息不会发送到服务器，也不会写入正式数据库。", modifier = Modifier.fillMaxWidth().padding(8.dp), style = MaterialTheme.typography.labelSmall)
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(messages) { m ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = if (m.fromMe) Arrangement.End else Arrangement.Start) {
                    Surface(color = if (m.fromMe) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant) {
                        Text(m.text, modifier = Modifier.padding(10.dp))
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("输入演示消息…") },
                singleLine = true,
            )
            Spacer(Modifier.height(1.dp))
            TextButton(
                enabled = input.isNotBlank(),
                onClick = {
                    val text = input.trim()
                    messages = messages + PreviewRepository.Message("p-${System.nanoTime()}", true, text) + PreviewRepository.reply(conversationID, text)
                    input = ""
                },
            ) { Text("发送") }
        }
    }
}