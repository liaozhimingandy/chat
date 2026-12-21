package com.alsoapp.im

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.aim.feature.profile.AboutScreen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 关于页真机（AVD）回归：应用名取构建配置字符串，展示软件版本与 SDK Core 版本，
 * 不再把 versionCode 作为 "(1)" 拼在软件版本后面。
 */
@RunWith(AndroidJUnit4::class)
class AboutScreenDeviceTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun 关于页展示配置名称_软件版本与SDKCore版本() {
        rule.setContent {
            MaterialTheme {
                AboutScreen(
                    appName = "AIM测试版",
                    appVersion = "26.12.1-beta",
                    sdkCoreVersion = "v26.12.1-beta",
                    envLabel = "测试环境",
                    onBack = {},
                )
            }
        }
        rule.onNodeWithText("关于 AIM测试版").assertIsDisplayed()
        rule.onAllNodesWithText("AIM测试版").assertCountEquals(2) // 图标 + 名称
        rule.onNodeWithText("软件版本").assertIsDisplayed()
        rule.onNodeWithText("26.12.1-beta").assertIsDisplayed()
        rule.onNodeWithText("SDK Core 版本").assertIsDisplayed()
        rule.onNodeWithText("v26.12.1-beta").assertIsDisplayed()
        rule.onNodeWithText("测试环境").assertIsDisplayed()
        rule.onAllNodesWithText("26.12.1-beta (1)").assertCountEquals(0)
        rule.onAllNodesWithText("© AIM测试版").assertCountEquals(1)
    }
}