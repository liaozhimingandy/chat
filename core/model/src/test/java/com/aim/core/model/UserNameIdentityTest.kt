package com.aim.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * 用户名（user_name）与昵称、用户 ID 的关系：
 * - 昵称可以重复，可以为空；
 * - 用户名可空、全局唯一（由服务端保证），大小写不敏感；
 * - 用户 ID 是内部 UUIDv7，永久稳定，不因用户名变化而改变。
 */
class UserNameIdentityTest {

    @Test
    fun `未设置用户名时身份标识回退到用户 ID`() {
        val user = AimUser(userID = "0190f0aa-1111-7000-8000-000000000001", nickname = "小明")
        assertEquals("", user.userName)
        assertEquals(user.userID, user.identityLabel)
        assertEquals("小明", user.displayName)
    }

    @Test
    fun `设置用户名后身份标识展示用户名而不是昵称`() {
        val user = AimUser(
            userID = "0190f0aa-1111-7000-8000-000000000001",
            nickname = "小明",
            userName = "zhangsan",
        )
        assertEquals("@zhangsan", user.identityLabel)
        // 昵称仍然是「小明」，用户名不替代昵称
        assertEquals("小明", user.displayName)
    }

    @Test
    fun `昵称可以重复但用户 ID 与用户名不同`() {
        val a = AimUser(userID = "id-a", nickname = "同名", userName = "user_a")
        val b = AimUser(userID = "id-b", nickname = "同名", userName = "user_b")
        assertEquals(a.nickname, b.nickname)
        assertNotEquals(a.userID, b.userID)
        assertNotEquals(a.userName, b.userName)
    }

    @Test
    fun `修改用户名不改变用户 ID`() {
        val before = AimUser(userID = "id-a", nickname = "小明", userName = "zhangsan")
        val after = before.copy(userName = "zhangsan88")
        assertEquals(before.userID, after.userID)
        assertEquals("zhangsan88", after.userName)
    }
}