package com.aim.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelsTest {
    @Test fun directConversationIdIsOrderIndependent() {
        assertEquals(ConversationIds.direct("b", "a"), ConversationIds.direct("a", "b"))
        val id = ConversationIds.direct("alice", "bob")
        assertEquals("si_alice_bob", id)
        assertEquals("bob", ConversationIds.peerOf(id, "alice"))
        assertEquals("alice", ConversationIds.peerOf(id, "bob"))
        assertFalse(ConversationIds.isGroup(id))
    }

    @Test fun groupConversationIdHelpers() {
        val id = ConversationIds.group("g1")
        assertEquals("sg_g1", id)
        assertTrue(ConversationIds.isGroup(id))
        assertEquals("g1", ConversationIds.groupIdOf(id))
        assertEquals("", ConversationIds.peerOf(id, "alice"))
    }

    @Test fun friendParsesTagsAndGroupFromEx() {
        val f = Friend(
            friendUserID = "u2",
            nickname = "Bob",
            remark = "客户A",
            isPinned = true,
            ex = """{"tags":["同事","重要"],"groupName":"工作"}""",
        )
        assertEquals("客户A", f.displayName)
        assertEquals(listOf("同事", "重要"), f.tags)
        assertEquals("工作", f.groupName)
        assertTrue(f.isPinned)
    }

    @Test fun friendHandlesInvalidExGracefully() {
        val f = Friend(friendUserID = "u3", ex = "not-json")
        assertEquals("u3", f.displayName)
        assertTrue(f.tags.isEmpty())
        assertEquals("", f.groupName)
    }

    @Test fun friendRequestPendingOnlyWhenUnhandled() {
        assertTrue(FriendRequest("a", "b", handleResult = 0).pending)
        assertFalse(FriendRequest("a", "b", handleResult = 1).pending)
        assertFalse(FriendRequest("a", "b", handleResult = 2).pending)
    }

    @Test fun singleChatPeerIdParsesUserIdsContainingUnderscore() {
        val conversationID = ConversationIds.direct("demo_probe_d", "probe_d_u_local_b")
        assertEquals("si_demo_probe_d_probe_d_u_local_b", conversationID)
        assertEquals("probe_d_u_local_b", ConversationIds.peerOf(conversationID, "demo_probe_d"))
        assertEquals("demo_probe_d", ConversationIds.peerOf(conversationID, "probe_d_u_local_b"))
    }

    @Test fun capabilityNotesDocumentRealSdkGaps() {
        assertTrue(CapabilityNotes.GROUP_SEND.contains("im.sendMessage"))
        assertTrue(CapabilityNotes.VIDEO_RENDER.contains("Renderer"))
        assertTrue(CapabilityNotes.SEARCH_LOCAL.contains("SearchLocalMessages"))
    }
}