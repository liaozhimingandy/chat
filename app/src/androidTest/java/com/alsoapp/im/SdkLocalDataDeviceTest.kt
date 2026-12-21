package com.alsoapp.im

import android.util.Base64
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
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
 * 探针：验证 aim-sdk-core 的公开数据接口在「完全连不上服务器」时能否工作。
 *
 * 关键点：Go Core 的 Login 是本地优先的（先开 aim.db，再异步起长连接），
 * 所以只要本地有该账号的库，SDK 就能在断网情况下登录并直接读出会话/历史消息，
 * 不需要 App 自己去 open 那个 .db 文件。
 */
@RunWith(AndroidJUnit4::class)
class SdkLocalDataDeviceTest {

    private fun syntheticToken(userID: String): String {
        fun b64(s: String) = Base64.encodeToString(
            s.toByteArray(),
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING,
        )
        val header = b64("""{"alg":"none","typ":"JWT"}""")
        val payload = b64("""{"UserID":"$userID","PlatformID":5,"exp":4102444800}""")
        return "$header.$payload.offline"
    }

    @Test
    fun 断网时可通过SDK公开接口读出本地会话与历史消息() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val cfg = AIMConfig(
            apiUrl = "http://127.0.0.1:1",
            wsUrl = "ws://127.0.0.1:1",
            platformID = 5,
            systemType = "Android",
            deviceID = "offline-probe",
            dataDir = ctx.filesDir.absolutePath,
            logLevel = 2,
            logToStdout = false,
            engine = "remote",
        )
        val client = withContext(Dispatchers.Main) { AIMClient.create(cfg) }
        try {
            val userID = "u_demo_20261217"
            val identity = withTimeout(20_000) { client.login(userID, syntheticToken(userID)) }
            Log.i("SdkProbe", "login ok uid=${identity.userID} state=${identity.state}")

            val conversations = withTimeout(20_000) { client.im.conversations() }
            Log.i("SdkProbe", "conversations=${conversations.size} first=${conversations.firstOrNull()?.conversationID}")
            assertTrue("SDK 必须能返回本地会话列表", conversations.isNotEmpty())

            val target = conversations.firstOrNull { it.latestMsgSendTime > 0 } ?: conversations.first()
            val page = withTimeout(20_000) { client.im.history(target.conversationID, "", 20) }
            Log.i("SdkProbe", "history conv=${target.conversationID} size=${page.messageList.size} end=${page.isEnd}")
            assertTrue("SDK 必须能返回本地历史消息", page.messageList.isNotEmpty())

            val raw = withTimeout(20_000) { client.im.historyRaw(target.conversationID, "", 20) }
            Log.i("SdkProbe", "historyRaw keys=${raw.keys().asSequence().toList()}")
        } finally {
            runCatching { withTimeout(10_000) { client.logout() } }
            runCatching { withTimeout(10_000) { client.close() } }
        }
        Unit
    }
}

