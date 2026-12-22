package com.alsoapp.aim

import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.aim.core.common.AimSoundPlayer
import com.aim.core.common.QrParseResult
import com.aim.core.common.QrProtocol
import com.aim.core.notification.NotificationHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AimNotificationResourcesTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Test fun rawAudioAssetsExistAndAreReadable() {
        val messageId = context.resources.getIdentifier("message", "raw", context.packageName)
        val liveId = context.resources.getIdentifier("live", "raw", context.packageName)
        assertTrue("message.wav missing", messageId != 0)
        assertTrue("live.wav missing", liveId != 0)
        AimSoundPlayer.init(context)
        assertTrue(AimSoundPlayer.hasMessageSound(context))
        assertTrue(AimSoundPlayer.hasLiveSound(context))

        val messageBytes = context.resources.openRawResource(messageId).use { it.readBytes() }
        val liveBytes = context.resources.openRawResource(liveId).use { it.readBytes() }
        assertEquals("RIFF", String(messageBytes, 0, 4))
        assertEquals("WAVE", String(messageBytes, 8, 4))
        assertEquals(80_044, messageBytes.size)
        assertEquals("RIFF", String(liveBytes, 0, 4))
        assertEquals("WAVE", String(liveBytes, 8, 4))
        assertEquals(190_044, liveBytes.size)
    }

    @Test fun notificationChannelsAreCreated() {
        val helper = NotificationHelper(context)
        helper.ensureChannels()
        val nm = context.getSystemService(NotificationManager::class.java)
        assertNotNull(nm.getNotificationChannel("aim_messages_sound"))
        assertNotNull(nm.getNotificationChannel("aim_messages_silent"))
        assertNotNull(nm.getNotificationChannel("aim_calls"))
        assertNotNull(nm.getNotificationChannel("aim_active_call"))
        val callChannel = nm.getNotificationChannel("aim_calls")
        assertTrue(callChannel.importance >= NotificationManager.IMPORTANCE_HIGH)
        assertTrue(callChannel.sound == null)
    }

    @Test fun qrProtocolRejectsLegacyPayloadOnDevice() {
        val r = QrProtocol.parse("aim://user/probe_a")
        assertTrue(r is QrParseResult.Invalid)
    }
}