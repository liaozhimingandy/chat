package com.aim.feature.contacts

import com.aim.core.model.AimUser
import com.aim.core.model.Friend
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 资料页头部副信息：用户名为公开身份，排在身份/昵称之前；
 * 未设置用户名时不应出现任何「@」占位。
 */
class ContactProfileUserNameTest {

    @Test
    fun `非好友带用户名时展示用户名与身份`() {
        val user = AimUser(userID = "id-a", nickname = "小明", userName = "zhangsan")
        val profile = ContactProfile.of(null, user)
        assertEquals("@zhangsan", profile.subtitles.first())
        assertEquals(listOf("@zhangsan", ContactProfile.IDENTITY_STRANGER), profile.subtitles)
        assertFalse(profile.showsPrivateInfo)
    }

    @Test
    fun `好友带备注与用户名时展示用户名与昵称回显`() {
        val friend = Friend(
            friendUserID = "id-a",
            nickname = "小明",
            faceURL = "",
            remark = "同事",
            createTime = 0L,
        )
        val user = AimUser(userID = "id-a", nickname = "小明", userName = "zhangsan")
        val profile = ContactProfile.of(friend, user)
        assertEquals(listOf("@zhangsan", "昵称：小明"), profile.subtitles)
        assertEquals("同事", profile.displayName)
        assertTrue(profile.showsPrivateInfo)
    }

    @Test
    fun `未设置用户名时不展示用户名行`() {
        val user = AimUser(userID = "id-a", nickname = "小明")
        val profile = ContactProfile.of(null, user)
        assertEquals(listOf(ContactProfile.IDENTITY_STRANGER), profile.subtitles)
    }
}