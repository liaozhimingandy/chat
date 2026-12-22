package com.alsoapp.aim

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.aim.feature.profile.AboutScreen
import com.aim.feature.profile.AndroidUpdateInfo
import com.aim.feature.profile.AppUpdateState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 关于页真机（AVD）回归：应用名取构建配置字符串，展示软件版本、构建号与 SDK Core 版本，
 * 不再把 versionCode 作为 "(1)" 拼在软件版本后面；支持展示版本更新弹窗。
 */
@RunWith(AndroidJUnit4::class)
class AboutScreenDeviceTest {

    @get:Rule
    val rule = createComposeRule()

    private val sampleUpdate = AndroidUpdateInfo(
        version = "26.12.2-beta",
        build = 2701011000L,
        minBuild = 2601200L,
        forceUpdate = false,
        publishedAt = "2026-12-22T10:00:00Z",
        url = "https://download.alsoapp.com/aim/android/26.12.1/aim.apk",
        size = 125829120L,
        sha256 = "",
        releaseNotes = "优化消息体验，修复已知问题",
    )

    @Test
    fun 关于页展示配置名称_软件版本_构建号与SDKCore版本() {
        rule.setContent {
            MaterialTheme {
                AboutScreen(
                    appName = "AIM测试版",
                    appVersion = "26.12.1-beta",
                    sdkCoreVersion = "v26.12.1-beta",
                    envLabel = "测试环境",
                    onBack = {},
                    buildNumber = "2612221000",
                )
            }
        }
        rule.onNodeWithText("关于 AIM测试版").assertIsDisplayed()
        rule.onAllNodesWithText("AIM测试版").assertCountEquals(2) // 图标 + 名称
        rule.onNodeWithText("软件版本").assertIsDisplayed()
        rule.onNodeWithText("26.12.1-beta").assertIsDisplayed()
        rule.onNodeWithText("构建号").assertIsDisplayed()
        rule.onNodeWithText("2612221000").assertIsDisplayed()
        rule.onNodeWithText("SDK Core 版本").assertIsDisplayed()
        rule.onNodeWithText("v26.12.1-beta").assertIsDisplayed()
        rule.onNodeWithText("测试环境").assertIsDisplayed()
        rule.onNodeWithText("检测版本更新").assertIsDisplayed()
        rule.onAllNodesWithText("26.12.1-beta (1)").assertCountEquals(0)
        rule.onAllNodesWithText("© AIM测试版").assertCountEquals(1)
    }

    @Test
    fun 可选更新弹窗提供稍后_跳过与立即更新() {
        rule.setContent {
            MaterialTheme {
                AboutScreen(
                    appName = "AIM测试版",
                    appVersion = "26.12.1-beta",
                    sdkCoreVersion = "v26.12.1-beta",
                    envLabel = "测试环境",
                    onBack = {},
                    buildNumber = "2612221000",
                    updateState = AppUpdateState(
                        dialogVisible = true,
                        info = sampleUpdate,
                        mandatory = false,
                    ),
                )
            }
        }
        rule.onNodeWithText("发现新版本").assertIsDisplayed()
        rule.onNodeWithText("v26.12.2-beta（构建号 2701011000）").assertIsDisplayed()
        rule.onNodeWithText("优化消息体验，修复已知问题").assertIsDisplayed()
        rule.onNodeWithText("立即更新").assertIsDisplayed()
        rule.onNodeWithText("跳过此版本").assertIsDisplayed()
        rule.onNodeWithText("稍后").assertIsDisplayed()
    }

    @Test
    fun 强制更新弹窗不允许跳过或稍后() {
        rule.setContent {
            MaterialTheme {
                AboutScreen(
                    appName = "AIM",
                    appVersion = "26.12.1-beta",
                    sdkCoreVersion = "v26.12.1-beta",
                    envLabel = "正式环境",
                    onBack = {},
                    buildNumber = "2612221000",
                    updateState = AppUpdateState(
                        dialogVisible = true,
                        info = sampleUpdate.copy(forceUpdate = true),
                        mandatory = true,
                    ),
                )
            }
        }
        rule.onNodeWithText("发现重要更新").assertIsDisplayed()
        rule.onNodeWithText("立即更新").assertIsDisplayed()
        rule.onAllNodesWithText("跳过此版本").assertCountEquals(0)
        rule.onAllNodesWithText("稍后").assertCountEquals(0)
    }
}