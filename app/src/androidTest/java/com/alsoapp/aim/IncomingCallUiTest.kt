package com.alsoapp.aim

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.aim.core.design.theme.AimTheme
import com.aim.core.rtc.IncomingCallUi
import com.aim.feature.calls.IncomingCallOverlay
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Compose UI test for the redesigned incoming call overlay (no technical IDs/status text). */
class IncomingCallUiTest {
    @get:Rule val composeRule = createComposeRule()

    @Test fun incomingCallOverlayShowsSimplifiedContentAndActions() {
        var accepted = false
        var rejected = false
        composeRule.setContent {
            AimTheme {
                IncomingCallOverlay(
                    incoming = IncomingCallUi(
                        callID = "secret-call-id",
                        groupCall = false,
                        peerID = "internal-user-id",
                        peerName = "张三",
                        video = true,
                    ),
                    onAccept = { accepted = true },
                    onReject = { rejected = true },
                )
            }
        }
        composeRule.onNodeWithText("张三").assertIsDisplayed()
        composeRule.onNodeWithText("视频来电").assertIsDisplayed()
        composeRule.onNodeWithText("接听").performClick()
        composeRule.onNodeWithText("拒绝").performClick()
        assertTrue(accepted)
        assertTrue(rejected)
    }
}