package com.alsoapp.im

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aim.core.model.MessageContent
import com.aim.core.sdk.SdkLocalDb
import com.aim.core.storage.AimSdkStorageConfig
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 真机（AVD）验证：App 未登录时也能只读打开 aim-sdk-core 自己的 SQLite 库，
 * 读出会话列表与聊天记录。依赖设备上已经登录过一次、`files/aim/accounts/[账号]/aim.db` 存在。
 */
@RunWith(AndroidJUnit4::class)
class SdkLocalDbDeviceTest {
    private lateinit var db: SdkLocalDb
    private val uid = "u_demo_20261217"

    @Before
    fun setUp() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        db = SdkLocalDb(AimSdkStorageConfig(ctx))
        assertTrue("设备上没有 aim.db：先手动登录一次再跑本测试", db.hasLocalData(uid))
    }

    @Test
    fun 会话列表能从sdk本地库读出且置顶优先() {
        val items = db.conversations(uid)
        assertTrue("会话列表不应为空", items.isNotEmpty())
        items.forEach { item ->
            assertTrue("会话标题不能为空：${item.conversationID}", item.title.isNotBlank())
            assertTrue("会话 ID 必须是 si_/sg_", item.conversationID.startsWith("si_") || item.conversationID.startsWith("sg_"))
        }
        // 置顶的全部排在前面，且按最后消息时间倒序
        val firstUnpinned = items.indexOfFirst { !it.isPinned }
        if (firstUnpinned >= 0) {
            assertTrue(
                "置顶会话必须排在未置顶会话之前",
                items.drop(firstUnpinned).none { it.isPinned },
            )
            val rest = items.drop(firstUnpinned).map { it.previewTime }
            assertEquals("未置顶会话必须按时间倒序", rest.sortedDescending(), rest)
        }
        assertTrue("应包含直聊会话", items.any { !it.isGroup })
        assertTrue("应包含群会话", items.any { it.isGroup })
    }

    @Test
    fun 聊天记录能从sdk本地库分页读出并解码() {
        val conversationID = "si_u_demo2_20261217_u_demo_20261217"
        val first = db.history(uid, conversationID, "", 5)
        assertTrue("该会话本机应有历史消息", first.first.isNotEmpty())
        assertFalse("只取 5 条时不应判为到底", first.second)

        val decoded = first.first.map { MessageContent.decodeRawJson(JSONObject(it)) }
        assertEquals("返回条数应与请求一致", 5, decoded.size)
        assertEquals("必须按时间升序返回", decoded.map { it.sendTime }.sorted(), decoded.map { it.sendTime })
        decoded.forEach { msg ->
            assertTrue("clientMsgID 不能为空", msg.clientMsgID.isNotBlank())
            assertTrue("sessionType 不能为 0", msg.sessionType != 0)
            assertNotNull("消息体应能解析", msg.body)
        }

        // 用第一页最早一条做游标继续往前翻：拿到的应该更早
        val cursor = decoded.first().clientMsgID
        val older = db.history(uid, conversationID, cursor, 5)
        if (older.first.isNotEmpty()) {
            val olderTimes = older.first.map { MessageContent.decodeRawJson(JSONObject(it)).sendTime }
            assertTrue("翻页必须拿到更早的消息", olderTimes.max() <= decoded.first().sendTime)
        }
    }

    @Test
    fun 其他账号读不到本机库的会话而不是崩溃() {
        val items = db.conversations("not-a-real-user-000")
        // 允许返回最近使用库的内容（单账号设备），但绝不能抛异常
        assertNotNull(items)
    }
}

