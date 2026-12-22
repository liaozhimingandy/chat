package com.alsoapp.aim

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aim.core.storage.SessionVault
import im.aim.sdk.AIMClient
import im.aim.sdk.AIMConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 断网冷启动回归：用 App 自己保存的 AIM Token 走 SDK 公开接口登录，读本地会话与历史消息。
 *
 * 这条路径就是 App 冷启动的实际路径（本地已登录 → SDK login 本地优先 → 读 aim.db），
 * 不走网络，所以无网络时消息页也必须有内容。
 */
@RunWith(AndroidJUnit4::class)
class SdkOfflineRestoreDeviceTest {

    @Test
    fun 断网冷启动可用已保存Token登录并读出本地会话() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val vault = SessionVault(ctx)
        val session = vault.defaultSession() ?: vault.sessions().firstOrNull()
            ?: throw AssertionError("本地没有已保存的登录会话，无法验证断网冷启动")
        Log.i("SdkProbe", "session uid=${session.userID} exp=${session.expiresAt} now=${System.currentTimeMillis()} tokenLen=${session.token.length}")

        val cfg = AIMConfig(
            apiUrl = "http://192.168.0.105:10002",
            wsUrl = "ws://192.168.0.105:10001",
            // Android 平台号固定 2，必须与服务端 token claims 一致，否则网关拒绝 ws 握手。
            platformID = 2,
            systemType = "Android",
            deviceID = "offline-restore",
            dataDir = ctx.filesDir.absolutePath,
            logLevel = 2,
            logToStdout = false,
            engine = "remote",
        )
        val client = withContext(Dispatchers.Main) { AIMClient.create(cfg) }
        try {
            val identity = withTimeout(20_000) { client.login(session.userID, session.token) }
            Log.i("SdkProbe", "login ok uid=${identity.userID} state=${identity.state}")

            val conversations = withTimeout(20_000) { client.im.conversations() }
            Log.i("SdkProbe", "conversations=${conversations.size} ids=${conversations.take(5).map { it.conversationID }}")
            assertTrue("断网时 SDK 必须能用本地 token 登录并读出本地会话", conversations.isNotEmpty())

            val target = conversations.firstOrNull { it.latestMsgSendTime > 0 } ?: conversations.first()
            val page = withTimeout(20_000) { client.im.history(target.conversationID, "", 20) }
            Log.i("SdkProbe", "history conv=${target.conversationID} size=${page.messageList.size} end=${page.isEnd}")
            assertTrue("断网时 SDK 必须能读出本地历史消息", page.messageList.isNotEmpty())
        } finally {
            runCatching { withTimeout(10_000) { client.logout() } }
            runCatching { withTimeout(10_000) { client.close() } }
        }
        Unit
    }
}
