package com.aim.android

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.aim.core.design.components.AimConfirmDialog
import com.aim.core.design.components.AimEmptyState
import com.aim.core.design.theme.AimTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class UiComponentsTest {
    @get:Rule val composeRule = createComposeRule()

    @Test fun emptyStateRendersTitleAndMessage() {
        composeRule.setContent {
            AimTheme {
                AimEmptyState(title = "还没有会话", message = "点击右下角发起新聊天")
            }
        }
        composeRule.onNodeWithText("还没有会话").assertIsDisplayed()
        composeRule.onNodeWithText("点击右下角发起新聊天").assertIsDisplayed()
    }

    @Test fun confirmDialogInvokesConfirmCallback() {
        var confirmed = false
        composeRule.setContent {
            AimTheme {
                AimConfirmDialog(
                    title = "转让群主",
                    message = "确认转让？",
                    confirmText = "确认转让",
                    danger = true,
                    onConfirm = { confirmed = true },
                    onDismiss = {},
                )
            }
        }
        composeRule.onNodeWithText("转让群主").assertIsDisplayed()
        composeRule.onNodeWithText("确认转让").performClick()
        assertTrue(confirmed)
    }
}