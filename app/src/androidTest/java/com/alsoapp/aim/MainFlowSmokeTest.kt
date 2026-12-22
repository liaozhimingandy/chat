package com.alsoapp.aim

import android.util.Log
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.printToString
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MainFlowSmokeTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private fun exists(text: String, exact: Boolean = false): Boolean =
        rule.onAllNodesWithText(text, substring = !exact, useUnmergedTree = true)
            .fetchSemanticsNodes().isNotEmpty()

    private fun waitText(text: String, timeoutMs: Long = 20_000, exact: Boolean = false) {
        rule.waitUntil(timeoutMs) { exists(text, exact) }
    }

    private fun clickTab(label: String) {
        rule.onAllNodesWithContentDescription(label, useUnmergedTree = true)[0].performClick()
        rule.waitForIdle()
    }

    private fun pressBack() {
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
    }

    private fun waitInput(timeoutMs: Long = 15_000) {
        rule.waitUntil(timeoutMs) {
            rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun inputText(): String =
        rule.onAllNodes(hasSetTextAction())[0].fetchSemanticsNode()
            .config.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()

    private fun clickText(text: String) {
        rule.onAllNodesWithText(text, substring = false, useUnmergedTree = true)[0].performClick()
        rule.waitForIdle()
    }

    @Test
    fun loginAndCoreScreensSmokeTest() {
        val token = InstrumentationRegistry.getArguments().getString("token").orEmpty()
        assertTrue("token instrumentation arg is required", token.isNotBlank())

        rule.waitUntil(20_000) { exists("登录", exact = true) || exists("通讯录") }

        if (exists("登录", exact = true)) {
            val fields = rule.onAllNodes(hasSetTextAction())
            Log.i("SMOKE", "STEP login fields=${fields.fetchSemanticsNodes().size}")
            fields[1].performTextInput(token)
            rule.waitForIdle()
            Log.i("SMOKE", "STEP login input done")
            rule.onAllNodesWithText("登录", substring = false)[0].performClick()
            Log.i("SMOKE", "STEP login clicked")
            rule.waitForIdle()
            Thread.sleep(3_000)
            rule.waitForIdle()
            Log.i("SMOKE", "STEP login-ui-ready")
        }

        // 登录后应进入主界面四个 Tab
        waitText("通讯录", 30_000)
        Log.i("SMOKE", "STEP logged-in")
        assertTrue("消息 Tab 应存在", exists("消息"))
        assertTrue("发现 Tab 应存在", exists("发现"))
        assertTrue("我的 Tab 应存在", exists("我的"))

        // 发现页当前无可用社交扩展入口，保持真实空状态，不应出现占位/开发中文案
        clickTab("发现")
        waitText("暂无新内容")
        assertTrue("发现页不应以通话记录充当内容入口", !exists("通话记录"))
        assertTrue("发现页不应出现开发中文案", !exists("开发中"))
        assertTrue("发现页不应出现敬请期待文案", !exists("敬请期待"))

        // 通讯录：自己与好友融合，主界面不出现黑名单入口
        clickTab("通讯录")
        Log.i("SMOKE", "STEP contacts")
        waitText("新的朋友")
        rule.waitUntil(20_000) { !exists("正在加载通讯录") }
        waitText("探针B", 20_000)
        assertTrue("通讯录应显示自己入口/标识", exists("自己"))
        assertTrue("通讯录主界面不应显示黑名单入口", !exists("黑名单"))

        // 好友资料 → 聊天发送闭环：输入框立即清空、乐观消息出现、最终不显示失败
        Log.i("SMOKE", "STEP open-friend")
        clickText("探针B")
        waitText("消息", exact = true)
        clickText("消息")
        waitInput()
        Log.i("SMOKE", "STEP chat-input")
        val msg = "uismoke" + System.currentTimeMillis().toString().takeLast(6)
        val input = rule.onAllNodes(hasSetTextAction())[0]
        input.performTextClearance()
        input.performTextInput(msg)
        rule.waitForIdle()
        rule.onAllNodesWithContentDescription("发送", useUnmergedTree = true)[0].performClick()
        rule.waitForIdle()
        Log.i("SMOKE", "STEP send-clicked")
        waitText(msg, 5_000)
        assertTrue("发送后输入框应立即清空，当前仍为 ${inputText()}", inputText().isEmpty())
        rule.waitUntil(20_000) { !exists("发送中") }
        Log.i("SMOKE", "STEP send-finished failed=${exists("发送失败")}")
        if (exists("发送失败")) {
            Log.e("SMOKE", "SEND_FAILED_TREE\n" + rule.onRoot(useUnmergedTree = true).printToString(maxDepth = 20))
        }
        assertTrue("消息应发送成功而不是失败", !exists("发送失败"))
        pressBack()
        waitText("消息", exact = true)
        pressBack()
        waitText("新的朋友")

        // 群资料：去除技术文案，发消息跳转使用完整群会话 ID 并显示成员数
        Log.i("SMOKE", "STEP group-start")
        clickText("群聊")
        waitText("local-ui-group-2")
        clickText("local-ui-group-2")
        waitText("群成员")
        assertTrue("群资料不应出现 HTTP API 技术文案", !exists("HTTP API"))
        assertTrue("群资料不应出现群 ID 技术字段", !exists("群 ID"))
        assertTrue("群资料不应出现 roleName 字段", !exists("roleName"))
        clickText("发消息")
        Log.i("SMOKE", "STEP group-open-chat")
        waitText("群聊 · 3 名成员", 15_000)
        assertTrue("群聊顶部不应显示裸群 ID", !exists("906307130"))
        waitInput()
        Log.i("SMOKE", "STEP group-chat-ok")
        pressBack()
        waitText("群成员")
        pressBack()
        waitText("local-ui-group-2")
        pressBack()
        waitText("新的朋友")
        Log.i("SMOKE", "STEP group-back-ok")

        // 我的：个人信息、个人功能（通话记录）与系统设置入口；服务地址只在调试设置中
        clickTab("我的")
        waitText("设置", exact = true)
        waitText("通话记录", exact = true)
        assertTrue("我的页不应将开发服务地址暴露在一级菜单", !exists("服务地址"))
        assertTrue("我的页不应出现常用卡片", !exists("常用"))

        // 通话记录：从我的进入，真实本地记录页
        clickText("通话记录")
        waitText("条本机通话记录")
        pressBack()
        waitText("设置", exact = true)

        // 设置首页与独立二级页面
        rule.onAllNodesWithText("设置", substring = false, useUnmergedTree = true)[0].performClick()
        waitText("账号与安全", exact = true)
        assertTrue("设置页应显示通知入口", exists("通知", exact = true))
        assertTrue("设置页应显示聊天入口", exists("聊天", exact = true))
        assertTrue("设置页应显示隐私入口", exists("隐私", exact = true))
        assertTrue("设置页应显示通用入口", exists("通用", exact = true))
        assertTrue("设置页应显示存储空间入口", exists("存储空间", exact = true))
        assertTrue("设置页应显示帮助与反馈入口", exists("帮助与反馈", exact = true))
        assertTrue("设置页应显示关于 AIM 入口", exists("关于 AIM", exact = true))

        rule.onAllNodesWithText("账号与安全", substring = false, useUnmergedTree = true)[0].performClick()
        waitText("退出登录", exact = true)
        pressBack()

        rule.onAllNodesWithText("通用", substring = false, useUnmergedTree = true)[0].performClick()
        waitText("主题模式", exact = true)
        pressBack()

        rule.onAllNodesWithText("通知", substring = false, useUnmergedTree = true)[0].performClick()
        waitText("新消息通知", exact = true)
        pressBack()

        rule.onAllNodesWithText("聊天", substring = false, useUnmergedTree = true)[0].performClick()
        waitText("聊天记录", exact = true)
        pressBack()

        rule.onAllNodesWithText("存储空间", substring = false, useUnmergedTree = true)[0].performClick()
        waitText("本机可清理缓存", exact = true)
        pressBack()

        rule.onAllNodesWithText("帮助与反馈", substring = false, useUnmergedTree = true)[0].performClick()
        waitText("常见问题", exact = true)
        pressBack()

        rule.onAllNodesWithText("隐私", substring = false, useUnmergedTree = true)[0].performClick()
        waitText("通讯录黑名单", exact = true)
        waitText("权限管理", exact = true)
        rule.onAllNodesWithText("通讯录黑名单", substring = false, useUnmergedTree = true)[0].performClick()
        waitText("黑名单", exact = true)
        pressBack()
        pressBack()

        rule.onAllNodesWithText("关于 AIM", substring = false, useUnmergedTree = true)[0].performClick()
        waitText("应用版本")
        waitText("Build 版本")
        pressBack()

        waitText("账号与安全", exact = true)
    }
}
