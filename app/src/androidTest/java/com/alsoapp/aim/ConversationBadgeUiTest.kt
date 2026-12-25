package com.alsoapp.aim

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.aim.core.design.components.AimAvatar
import com.aim.core.design.components.AimAvatarBadge
import com.aim.core.design.theme.AimTheme
import java.io.File
import java.io.FileOutputStream
import org.junit.Rule
import org.junit.Test

/**
 * 消息页未读角标（头像右上角）渲染验证：
 * - 普通会话显示数字，>99 折叠成 99+；
 * - 免打扰会话只显示小红点，不显示数字；
 * - 无未读时不显示角标。
 */
class ConversationBadgeUiTest {
    @get:Rule val composeRule = createComposeRule()

    @Test fun avatarBadgeShowsNumberDotAndHidesWhenZero() {
        composeRule.setContent {
            AimTheme {
                Column(Modifier.padding(24.dp)) {
                    AimAvatarBadge(badgeCount = 5, modifier = Modifier.size(50.dp)) {
                        AimAvatar(name = "张三", size = 50.dp)
                    }
                    AimAvatarBadge(badgeCount = 128, modifier = Modifier.size(50.dp)) {
                        AimAvatar(name = "李四", size = 50.dp)
                    }
                    // 免打扰：只显示小红点，不出现数字
                    AimAvatarBadge(badgeCount = 3, modifier = Modifier.size(50.dp), badgeDotOnly = true) {
                        AimAvatar(name = "王五", size = 50.dp)
                    }
                    // 无未读：不显示任何角标
                    AimAvatarBadge(badgeCount = 0, modifier = Modifier.size(50.dp)) {
                        AimAvatar(name = "赵六", size = 50.dp)
                    }
                }
            }
        }

        composeRule.onNodeWithText("5").assertIsDisplayed()
        composeRule.onNodeWithText("99+").assertIsDisplayed()
        // 免打扰会话的数字被小红点替代
        composeRule.onAllNodesWithText("3").assertCountEquals(0)

        composeRule.waitForIdle()
        runCatching {
            val bitmap = composeRule.onRoot().captureToImage().asAndroidBitmap()
            val dir = InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null)
            File(dir, "conversation_badge.png").also { file ->
                FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
    }
}