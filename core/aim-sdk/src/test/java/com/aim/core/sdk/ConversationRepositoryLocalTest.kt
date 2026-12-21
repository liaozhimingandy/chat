package com.aim.core.sdk

import com.aim.core.common.AimError
import com.aim.core.model.AppSession
import com.aim.core.model.ConversationItem
import com.aim.core.sdk.event.AimSdkEvent
import com.aim.core.storage.SessionVault
import com.aim.core.storage.SettingsStore
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 离线 / 退出登录场景的会话列表行为：
 * 1. SDK 还没登录（冷启动断网）时，用 SDK 自己的 aim.db（经 [SdkLocalDb]）填列表；
 * 2. 退出登录、被踢下线、Token 失效都不清空本机列表，只有换账号才重置界面。
 */
class ConversationRepositoryLocalTest {

    private val uid = "u_demo_20261217"
    private val conn = MutableStateFlow(SdkConnectionState.CLOSED)
    private val events = MutableSharedFlow<AimSdkEvent>(extraBufferCapacity = 8)
    private val sdk = mockk<AimSdkManager>()
    private val settings = mockk<SettingsStore>(relaxed = true)
    private val dissolved = mockk<GroupDissolvedRegistry>(relaxed = true)
    private val localDb = mockk<SdkLocalDb>()
    private val vault = mockk<SessionVault>()

    private fun item(id: String, pinned: Boolean, time: Long) = ConversationItem(
        conversationID = id,
        isGroup = false,
        peerID = id.removePrefix("si_").substringBefore('_', id),
        title = id,
        unreadCount = 0,
        isPinned = pinned,
        preview = "hi",
        previewTime = time,
    )

    private fun repository(
        session: AppSession? = AppSession(userID = uid, token = "t", nickname = "测试好友"),
        conversations: List<ConversationItem> = listOf(
            item("si_a", pinned = false, time = 300),
            item("si_b", pinned = true, time = 100),
            item("si_c", pinned = false, time = 200),
        ),
    ): ConversationRepository {
        every { sdk.currentUserID() } returns ""
        every { sdk.connectionState } returns conn
        every { sdk.events } returns events
        coEvery { sdk.ensureClient() } throws IllegalStateException("offline")
        every { sdk.mapError(any(), any()) } returns AimError(AimError.NETWORK, "无网络")
        every { vault.defaultSession() } returns session
        every { localDb.conversations(any()) } returns conversations
        return ConversationRepository(sdk, dissolved, settings, localDb, vault)
    }

    @Test
    fun 未登录断网时会话列表从sdk本地库读出并置顶优先() = runBlocking {
        val repo = repository()
        // 构造时会先 restoreFromLocalDb，再走一次 refresh，两次都不该抛异常
        repo.refresh()
        delay(200)
        val items = repo.state.value.items
        assertEquals(3, items.size)
        assertEquals("置顶会话必须排第一", "si_b", items.first().conversationID)
        assertEquals("其余按最后消息时间倒序", listOf("si_a", "si_c"), items.drop(1).map { it.conversationID })
        assertTrue("离线不应该报错整页", repo.state.value.loading.not())
    }

    @Test
    fun 被踢下线不会清空本机会话列表() = runBlocking {
        val repo = repository()
        repo.refresh()
        delay(200)
        assertTrue(repo.state.value.items.isNotEmpty())

        conn.value = SdkConnectionState.KICKED
        delay(200)
        assertEquals("被踢下线必须保留本机列表", 3, repo.state.value.items.size)

        conn.value = SdkConnectionState.LOGGED_OUT
        delay(200)
        assertEquals("主动退出也必须保留本机列表", 3, repo.state.value.items.size)
    }

    @Test
    fun 没有可用账号时不会崩溃也不会伪造数据() = runBlocking {
        val repo = repository(session = null, conversations = emptyList())
        repo.refresh()
        delay(100)
        assertTrue(repo.state.value.items.isEmpty())
        assertFalse(repo.state.value.loading)
    }
}
