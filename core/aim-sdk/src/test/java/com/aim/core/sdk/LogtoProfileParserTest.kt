package com.aim.core.sdk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LogtoProfileParserTest {

    @Test
    fun standardUserinfo_prefersNameAndPicture() {
        val p = LogtoProfileParser.parse(
            """{"sub":"u1","name":"张三","username":"zhangsan","picture":"https://cdn.example.com/a.png","email":"zs@example.com"}""",
        )!!
        assertEquals("张三", p.nickname)
        assertEquals("https://cdn.example.com/a.png", p.avatarUrl)
        assertEquals("zhangsan", p.username)
    }

    @Test
    fun nameMissing_fallsBackToUsername_thenEmailPrefix() {
        assertEquals("zhangsan", LogtoProfileParser.parse("""{"sub":"u1","name":null,"username":"zhangsan"}""")!!.nickname)
        assertEquals("zs", LogtoProfileParser.parse("""{"sub":"u1","email":"zs@example.com"}""")!!.nickname)
        assertEquals("昵称字段", LogtoProfileParser.parse("""{"sub":"u1","nickname":"昵称字段"}""")!!.nickname)
    }

    @Test
    fun avatarAliases_areAccepted() {
        assertEquals("https://x/a.jpg", LogtoProfileParser.parse("""{"sub":"u1","avatar":"https://x/a.jpg"}""")!!.avatarUrl)
        assertEquals("https://x/b.jpg", LogtoProfileParser.parse("""{"sub":"u1","picture":"","avatar_url":"https://x/b.jpg"}""")!!.avatarUrl)
    }

    @Test
    fun blankOrInvalidPayload_returnsEmptyProfileOrNull() {
        val empty = LogtoProfileParser.parse("""{"sub":"u1"}""")!!
        assertEquals("", empty.nickname)
        assertEquals("", empty.avatarUrl)
        assertNull(LogtoProfileParser.parse("<html>502</html>"))
    }
}