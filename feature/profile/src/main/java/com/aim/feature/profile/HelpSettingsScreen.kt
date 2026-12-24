package com.aim.feature.profile

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Mail
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.aim.core.design.components.AimSectionCard
import com.aim.core.design.components.AimTopBar

/** 意见反馈邮箱：纯邮件反馈，不依赖服务端反馈接口。 */
private const val FEEDBACK_EMAIL = "liaozhimingandy@qq.com"

@Composable
fun HelpSettingsScreen(onBack: () -> Unit) {
    val faqs = listOf(
        "如何添加好友？" to "在通讯录页面点击右上角 +，选择「添加朋友」并输入对方的用户名或用户 ID 发送好友申请。好友申请会显示在通讯录 → 新的朋友中。",
        "消息可以撤回多久？" to "自己发送的消息在 2 分钟内可以在消息菜单中撤回；超过 2 分钟后撤回选项将不再显示。撤回成功后会话中会显示撤回提示。",
        "如何发起语音或视频通话？" to "在单聊顶部、群聊顶部或联系人/群资料页点击语音或视频按钮即可发起通话。通话页面支持最小化为悬浮窗，并可继续切换底部页面。",
        "收不到新消息通知怎么办？" to "请依次检查「我的 → 设置 → 通知」中的新消息通知、免打扰、消息提示音和振动开关，并在「隐私 → 权限管理」中确认系统通知权限已开启。",
        "清理缓存会删除聊天记录吗？" to "不会。清理缓存仅删除本机可再生成的临时文件（如语音播放缓存），不会删除服务端聊天记录、云端文件或正在发送/待重试的消息文件。清空聊天记录需要在聊天页菜单或「设置 → 聊天」中单独操作。",
    )
    val context = LocalContext.current

    Column(Modifier.fillMaxSize()) {
        AimTopBar(title = "帮助与反馈", onBack = onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            AimSectionCard(modifier = Modifier.padding(bottom = 12.dp)) {
                Text("意见反馈", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                Text(
                    "遇到问题或有改进建议，欢迎发邮件告诉我们，我们会尽快回复。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(FEEDBACK_EMAIL, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { copyEmail(context) }) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text("复制", modifier = Modifier.padding(start = 4.dp))
                        }
                        TextButton(onClick = { sendEmail(context) }) {
                            Icon(Icons.Rounded.Mail, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text("发邮件", modifier = Modifier.padding(start = 4.dp))
                        }
                    }
                }
            }
            faqs.forEach { (question, answer) ->
                AimSectionCard(modifier = Modifier.padding(bottom = 12.dp)) {
                    Text(question, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    Text(answer, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

private fun copyEmail(context: Context) {
    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    manager?.setPrimaryClip(ClipData.newPlainText("意见反馈邮箱", FEEDBACK_EMAIL))
    Toast.makeText(context, "邮箱已复制", Toast.LENGTH_SHORT).show()
}

private fun sendEmail(context: Context) {
    val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$FEEDBACK_EMAIL")).apply {
        putExtra(Intent.EXTRA_SUBJECT, "AIM 意见反馈")
    }
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "未找到可用的邮箱应用，请复制邮箱后手动发送", Toast.LENGTH_SHORT).show()
    }
}
