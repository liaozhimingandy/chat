package com.alsoapp.aim

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.aim.core.design.components.AimPullToRefresh
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 消息页下拉刷新的真机（AVD）手势回归：验证「拉过阈值松手才刷新」，
 * 以及「列表不在顶部时不接管下拉」这两条关键语义。
 */
@RunWith(AndroidJUnit4::class)
class PullToRefreshDeviceTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun 下拉超过阈值松手会触发刷新() {
        var refreshCount = 0
        rule.setContent {
            var refreshing by remember { mutableStateOf(false) }
            MaterialTheme {
                AimPullToRefresh(
                    refreshing = refreshing,
                    onRefresh = { refreshCount++; refreshing = true },
                    modifier = Modifier.fillMaxSize(),
                ) {
                    LazyColumn(Modifier.fillMaxSize().testTag("会话列表")) {
                        items(30) { index -> Text("会话 $index", modifier = Modifier.height(64.dp)) }
                    }
                }
            }
        }
        rule.onNodeWithTag("会话列表").performTouchInput {
            swipeDown(startY = top + 20f, endY = top + 760f, durationMillis = 450)
        }
        rule.waitUntil(timeoutMillis = 3_000) { refreshCount > 0 }
        assertEquals("下拉过阈值必须触发一次刷新", 1, refreshCount)
    }

    @Test
    fun 下拉不足阈值松手不触发刷新() {
        var refreshCount = 0
        rule.setContent {
            MaterialTheme {
                AimPullToRefresh(
                    refreshing = false,
                    onRefresh = { refreshCount++ },
                    modifier = Modifier.fillMaxSize(),
                ) {
                    LazyColumn(Modifier.fillMaxSize().testTag("会话列表")) {
                        items(30) { index -> Text("会话 $index", modifier = Modifier.height(64.dp)) }
                    }
                }
            }
        }
        rule.onNodeWithTag("会话列表").performTouchInput {
            swipeDown(startY = top + 20f, endY = top + 60f, durationMillis = 300)
        }
        rule.waitForIdle()
        Thread.sleep(300)
        assertEquals("轻微下拉不应该触发刷新", 0, refreshCount)
    }

    @Test
    fun 列表不在顶部时不接管下拉() {
        var refreshCount = 0
        rule.setContent {
            MaterialTheme {
                AimPullToRefresh(
                    refreshing = false,
                    onRefresh = { refreshCount++ },
                    modifier = Modifier.fillMaxSize(),
                    canPullDown = { false },
                ) {
                    LazyColumn(Modifier.fillMaxSize().testTag("会话列表")) {
                        items(30) { index -> Text("会话 $index", modifier = Modifier.height(64.dp)) }
                    }
                }
            }
        }
        rule.onNodeWithTag("会话列表").performTouchInput {
            swipeDown(startY = top + 20f, endY = top + 760f, durationMillis = 450)
        }
        rule.waitForIdle()
        Thread.sleep(300)
        assertEquals("非顶部下拉应该交给列表自己滚，不触发刷新", 0, refreshCount)
    }

    /**
     * 回归：消息列表为空时（空状态挂在 verticalScroll 里）下拉同样能触发刷新。
     * 旧实现空列表不在 AimPullToRefresh 内部，没有任何子滚动容器，下拉手势收不到、没反应。
     */
    @Test
    fun 空列表下拉也能触发刷新() {
        var refreshCount = 0
        rule.setContent {
            var refreshing by remember { mutableStateOf(false) }
            MaterialTheme {
                AimPullToRefresh(
                    refreshing = refreshing,
                    onRefresh = { refreshCount++; refreshing = true },
                    modifier = Modifier.fillMaxSize(),
                    canPullDown = { true },
                ) {
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag("会话列表"),
                    ) {
                        com.aim.core.design.components.AimEmptyState(
                            title = "还没有会话",
                            message = "从通讯录选择好友发起聊天，或选择一个好友创建群聊",
                        )
                    }
                }
            }
        }
        rule.onNodeWithTag("会话列表").performTouchInput {
            swipeDown(startY = top + 20f, endY = top + 760f, durationMillis = 450)
        }
        rule.waitUntil(timeoutMillis = 3_000) { refreshCount > 0 }
        assertEquals("空列表下拉过阈值必须触发一次刷新", 1, refreshCount)
    }

    /** 下拉过程中截图，用来核对指示器与列表位移的观感（导出到应用私有目录） */
    @Test
    fun 下拉过程中截图() {
        var refreshCount = 0
        rule.setContent {
            MaterialTheme {
                AimPullToRefresh(
                    refreshing = false,
                    onRefresh = { refreshCount++ },
                    modifier = Modifier.fillMaxSize(),
                ) {
                    LazyColumn(Modifier.fillMaxSize().testTag("会话列表")) {
                        items(30) { index -> Text("会话 $index", modifier = Modifier.height(64.dp)) }
                    }
                }
            }
        }
        rule.onNodeWithTag("会话列表").performTouchInput {
            down(androidx.compose.ui.geometry.Offset(center.x, top + 20f))
            moveBy(androidx.compose.ui.geometry.Offset(0f, 420f))
            moveBy(androidx.compose.ui.geometry.Offset(0f, 120f))
        }
        rule.waitForIdle()
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        val ctx = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        java.io.File(ctx.filesDir, "pull-refresh.png").outputStream().use {
            bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }
        rule.onNodeWithTag("会话列表").performTouchInput { up() }
        rule.waitForIdle()
    }
}
