package com.alsoapp.aim

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.aim.core.design.theme.AimTheme
import com.aim.core.model.ChatMessage
import com.aim.core.model.ContentTypes
import com.aim.core.model.MessageBody
import com.aim.core.model.MessageStatus
import com.aim.core.rtc.ActiveCallUi
import com.aim.core.rtc.CallPhase
import com.aim.feature.calls.FloatingCallWindow
import com.aim.feature.chat.ChatMessageRow
import com.aim.feature.chat.ImagePreviewDialog
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ChatMediaCallUiTest {
    @get:Rule val composeRule = createComposeRule()

    @Test fun imagePreviewShowsOriginalToggleAndCloseEntry() {
        composeRule.setContent {
            AimTheme {
                ImagePreviewDialog(
                    body = MessageBody.Image(
                        url = "http://192.168.0.105:10002/object/original.jpg",
                        thumbUrl = "http://192.168.0.105:10002/object/thumb.jpg",
                        width = 800,
                        height = 600,
                        name = "图片",
                    ),
                    mediaBaseUrl = "http://192.168.0.105:10002",
                    onDismiss = {},
                )
            }
        }
        composeRule.onNodeWithText("查看原图").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("关闭预览").assertIsDisplayed()
    }

    @Test fun voiceBubbleShowsDurationAndHidesUrl() {
        val msg = ChatMessage(
            clientMsgID = "c1", serverMsgID = "s1", sendID = "peer", recvID = "me", groupID = "",
            sessionType = 1, contentType = ContentTypes.VOICE,
            content = """{"sourceUrl":"http://192.168.0.105:10002/object/secret-voice.m4a","duration":6}""",
            sendTime = 1700000000000, status = MessageStatus.SENT,
        )
        composeRule.setContent {
            AimTheme {
                ChatMessageRow(
                    message = msg, me = "me", isGroup = false,
                    onLongClick = {}, onDownloadFile = { _, _, _ -> },
                )
            }
        }
        composeRule.onNodeWithText("6″").assertIsDisplayed()
        composeRule.onNodeWithText("secret-voice.m4a", substring = true).assertDoesNotExist()
    }

    @Test fun floatingCallWindowRestoresAndHangsUp() {
        var restored = false
        var hungUp = false
        composeRule.setContent {
            AimTheme {
                Box(Modifier.fillMaxSize()) {
                    FloatingCallWindow(
                        active = ActiveCallUi(
                            callID = "call-1", groupCall = false, video = false, peerID = "u1",
                            peerName = "张小明", phase = CallPhase.CONNECTED, connected = true,
                            connectedMonoBase = 1L,
                        ),
                        onRestore = { restored = true },
                        onHangup = { hungUp = true },
                    )
                }
            }
        }
        composeRule.onNodeWithText("张小明").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("挂断").performClick()
        assertTrue(hungUp)
        composeRule.onNodeWithText("张小明").performClick()
        assertTrue(restored)
    }
}