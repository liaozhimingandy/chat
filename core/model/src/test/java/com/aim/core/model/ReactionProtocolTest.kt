package com.aim.core.model

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Reaction 协议层单测（纯逻辑 + JSON 解析）。
 * 覆盖：添加/取消、幂等、多人同 emoji、多 emoji 排序、Mine、异常数据、空列表、不可回应消息。
 */
class ReactionProtocolTest {

    private val me = "u_me"

    private fun summary(emoji: String, vararg users: String) =
        ReactionSummary(emoji, users.size, users.toList())

    @Test
    fun `添加回应后人数为一且自己选中`() {
        val next = ReactionProtocol.apply(emptyList(), "👍", me, ReactionProtocol.ACTION_ADD)
        assertEquals(1, next.size)
        assertEquals("👍", next[0].emoji)
        assertEquals(1, next[0].count)
        assertTrue(next[0].mine(me))
    }

    @Test
    fun `取消回应后该 emoji 不再展示`() {
        val start = listOf(summary("👍", me))
        val next = ReactionProtocol.apply(start, "👍", me, ReactionProtocol.ACTION_REMOVE)
        assertTrue("取消后 count 为 0 的 emoji 必须被隐藏", next.isEmpty())
    }

    @Test
    fun `重复添加是幂等的`() {
        var list = ReactionProtocol.apply(emptyList(), "❤️", me, ReactionProtocol.ACTION_ADD)
        list = ReactionProtocol.apply(list, "❤️", me, ReactionProtocol.ACTION_ADD)
        assertEquals(1, list.size)
        assertEquals(1, list[0].count)
        assertEquals(listOf(me), list[0].userIDs)
    }

    @Test
    fun `重复取消是幂等的`() {
        var list = ReactionProtocol.apply(emptyList(), "😂", me, ReactionProtocol.ACTION_REMOVE)
        assertTrue(list.isEmpty())
        list = ReactionProtocol.apply(list, "😂", me, ReactionProtocol.ACTION_REMOVE)
        assertTrue(list.isEmpty())
    }

    @Test
    fun `多人同一 emoji 人数正确累加`() {
        var list = ReactionProtocol.apply(emptyList(), "👍", "u1", ReactionProtocol.ACTION_ADD)
        list = ReactionProtocol.apply(list, "👍", "u2", ReactionProtocol.ACTION_ADD)
        list = ReactionProtocol.apply(list, "👍", me, ReactionProtocol.ACTION_ADD)
        assertEquals(1, list.size)
        assertEquals(3, list[0].count)
        assertTrue(list[0].mine(me))
    }

    @Test
    fun `多种 emoji 按白名单顺序排列`() {
        var list = ReactionProtocol.apply(emptyList(), "🙏", "u1", ReactionProtocol.ACTION_ADD)
        list = ReactionProtocol.apply(list, "👍", "u2", ReactionProtocol.ACTION_ADD)
        list = ReactionProtocol.apply(list, "😂", "u3", ReactionProtocol.ACTION_ADD)
        assertEquals(listOf("👍", "😂", "🙏"), list.map { it.emoji })
    }

    @Test
    fun `Mine 只在 userIDs 命中时成立`() {
        val s = ReactionSummary("👍", 2, listOf("u1", "u2"))
        assertFalse(s.mine(me))
        assertFalse(s.mine(""))
        assertTrue(s.mine("u1"))
    }

    @Test
    fun `点击已回应的 emoji 得到 remove 动作`() {
        val list = listOf(summary("👍", me))
        assertEquals(ReactionProtocol.ACTION_REMOVE, ReactionProtocol.nextAction(list, "👍", me))
        assertEquals(ReactionProtocol.ACTION_ADD, ReactionProtocol.nextAction(list, "❤️", me))
        assertEquals(ReactionProtocol.ACTION_ADD, ReactionProtocol.nextAction(list, "👍", "u_other"))
    }

    @Test
    fun `异常 JSON 不会崩溃且被丢弃`() {
        assertNull(ReactionProtocol.parseSummary(null))
        assertNull(ReactionProtocol.parseSummary(JSONObject().put("count", 3))) // 缺 emoji
        assertNull(ReactionProtocol.parseSummary(JSONObject().put("emoji", "👍").put("count", 0)))
        val ok = ReactionProtocol.parseSummary(
            JSONObject().put("emoji", "👍").put("count", 2).put("userIDs", JSONArray(listOf("u1", "u2"))),
        )
        assertEquals(2, ok?.count)
        // count 与 userIDs 不一致时取较大值，避免人数显示少于实际头像数
        val mismatch = ReactionProtocol.parseSummary(
            JSONObject().put("emoji", "👍").put("count", 1).put("userIDs", JSONArray(listOf("u1", "u2"))),
        )
        assertEquals(2, mismatch?.count)
    }

    @Test
    fun `空回应列表解析为空`() {
        assertTrue(ReactionProtocol.parseMessageReactions(null).isEmpty())
        assertTrue(ReactionProtocol.parseMessageReactions(JSONObject()).isEmpty())
        assertTrue(ReactionProtocol.parseMessageReactions(JSONObject().put("reactions", JSONArray())).isEmpty())
        assertTrue(ReactionProtocol.parseList(null).isEmpty())
        assertTrue(ReactionProtocol.order(emptyList()).isEmpty())
    }

    @Test
    fun `不支持回应的消息类型被拒绝`() {
        assertFalse(ReactionProtocol.canReact("", false))       // 本地未同步消息
        assertFalse(ReactionProtocol.canReact("srv-1", true))    // 已撤回
        assertTrue(ReactionProtocol.canReact("srv-1", false))
    }

    @Test
    fun `解析 list 接口的 items`() {
        val data = JSONObject().put(
            "items",
            JSONArray().put(
                JSONObject().put("messageID", "srv-1").put(
                    "reactions",
                    JSONArray().put(
                        JSONObject().put("emoji", "👍").put("count", 1).put("userIDs", JSONArray(listOf(me))),
                    ),
                ),
            ),
        )
        val parsed = ReactionProtocol.parseList(data)
        assertEquals(1, parsed.size)
        assertTrue(parsed.getValue("srv-1").first().mine(me))
    }

    @Test
    fun `失败回滚沿用旧列表`() {
        // ViewModel 失败时把 reactions 覆盖回 prev；这里验证 prev 与乐观值可区分，确保回滚可见
        val prev = listOf(summary("👍", "u1"))
        val optimistic = ReactionProtocol.apply(prev, "👍", me, ReactionProtocol.ACTION_ADD)
        assertEquals(1, prev[0].count)
        assertEquals(2, optimistic[0].count)
        assertFalse(prev[0].mine(me))
    }
}