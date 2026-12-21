package com.aim.feature.profile

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.aim.core.design.components.AimSectionCard
import com.aim.core.design.components.AimTopBar

private data class LegalSection(val heading: String, val body: String)

@Composable
fun UserAgreementScreen(onBack: () -> Unit) {
    AimLegalScreen(title = "用户协议", sections = USER_AGREEMENT, onBack = onBack)
}

@Composable
fun PrivacyPolicyScreen(onBack: () -> Unit) {
    AimLegalScreen(title = "隐私政策", sections = PRIVACY_POLICY, onBack = onBack)
}

/** 文本质类页面：设置内用户协议 / 隐私政策共用，避免两套排版。 */
@Composable
private fun AimLegalScreen(title: String, sections: List<LegalSection>, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        AimTopBar(title = title, onBack = onBack)
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            AimSectionCard {
                Column(Modifier.padding(vertical = 4.dp)) {
                    Text(
                        "生效日期：2026 年 1 月 1 日",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    sections.forEach { section ->
                        Spacer(Modifier.height(14.dp))
                        Text(
                            section.heading,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            section.body,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            lineHeight = MaterialTheme.typography.bodyMedium.fontSize * 1.6f,
                        )
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

private val USER_AGREEMENT = listOf(
    LegalSection(
        "一、服务说明",
        "AIM 为你提供即时消息、语音与视频通话、群聊等通讯服务。使用本服务即表示你已阅读并同意本协议。",
    ),
    LegalSection(
        "二、帐号与使用",
        "你需要使用本人可用的帐号登录。请妥善保管帐号与访问凭据，因个人保管不当造成的损失由你自行承担。",
    ),
    LegalSection(
        "三、内容规范",
        "你不得发送法律禁止的内容，包括但不限于违法信息、侵害他人权益的内容、骚扰与垃圾信息。对违规内容我们有权限制发送或停止服务。",
    ),
    LegalSection(
        "四、服务变更与终止",
        "我们可能因版本升级、维护或安全原因调整服务。若你违反本协议，我们可暂停或终止向你提供服务。",
    ),
    LegalSection(
        "五、其他",
        "本协议未尽事宜，按照相关法律法规执行。如对协议有疑问，可通过「设置 - 帮助与反馈」联系我们。",
    ),
)

private val PRIVACY_POLICY = listOf(
    LegalSection(
        "一、我们收集的信息",
        "为提供通讯功能，我们会处理你的帐号标识、昵称与头像、好友关系、你发送和接收的消息、通话记录以及必要的设备与网络信息（用于连接与故障排查）。",
    ),
    LegalSection(
        "二、信息的使用",
        "上述信息仅用于消息投递、通话建立、会话展示、通知提醒与安全风控，不会用于与通讯无关的用途。",
    ),
    LegalSection(
        "三、本机存储",
        "聊天记录、草稿、聊天背景、字体大小等设置保存在你的设备本地。清除应用数据或卸载应用会一并删除本机记录。",
    ),
    LegalSection(
        "四、权限说明",
        "相机与麦克风用于拍照、语音消息和音视频通话；相册与存储用于发送和保存图片；通知权限用于新消息与来电提醒。相关权限仅在对应功能使用时申请，可在设置中随时关闭。",
    ),
    LegalSection(
        "五、信息共享",
        "除法律法规要求或你明确授权外，我们不会向第三方提供你的个人信息。",
    ),
    LegalSection(
        "六、你的权利",
        "你可以在应用内修改头像、昵称、群昵称，清理本机聊天记录，或删除好友与退出群聊。如需注销帐号或导出信息，可通过「设置 - 帮助与反馈」联系我们。",
    ),
)
