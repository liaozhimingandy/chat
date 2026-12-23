package com.aim.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocationContentTest {
    private fun msg(content: String) = ChatMessage(
        clientMsgID = "c", serverMsgID = "", sendID = "u1", recvID = "u2",
        groupID = "", sessionType = 1, contentType = ContentTypes.LOCATION, content = content,
        sendTime = 0, status = MessageStatus.SENT,
    )

    @Test
    fun legacyLocationKeepsWorking() {
        // 旧协议只有三个字段，必须继续正确解析。
        val body = MessageContent.decode(msg("""{"latitude":22.5431,"longitude":114.0579,"description":"深圳"}"""))
            as MessageBody.Location
        assertEquals(22.5431, body.latitude, 0.000001)
        assertEquals(114.0579, body.longitude, 0.000001)
        assertEquals("深圳", body.description)
        assertEquals("深圳", body.title)
        assertEquals("WGS84", body.coordinateSystem)
        assertEquals("static", body.locationType)
        assertEquals(0.0, body.horizontalAccuracy, 0.0)
        // 精度未知不等于粗略，但 UI 会显示"精度未知"，不会伪装成精确。
        assertFalse(body.coarse)
        assertEquals("精度未知", body.accuracyText)
    }

    @Test
    fun structuredLocationParsesMetadata() {
        val raw = """{"latitude":22.5431,"longitude":114.0579,"description":"科技园","name":"科技园",
            "address":"深圳市南山区科技南路","coordinateSystem":"wgs84","horizontalAccuracy":15,"locationType":"static"}"""
        val body = MessageContent.decode(msg(raw)) as MessageBody.Location
        assertEquals("科技园", body.name)
        assertEquals("深圳市南山区科技南路", body.address)
        assertEquals("WGS84", body.coordinateSystem)
        assertEquals(15.0, body.horizontalAccuracy, 0.0)
        assertFalse(body.coarse)
        assertEquals("22.54310, 114.05790", body.coordinatesText)
        assertEquals("精度约 15 米", body.accuracyText)
    }

    @Test
    fun emptyNameAndAddressFallBackToCoordinates() {
        // 地理编码失败（名称/地址为空）时不能影响展示。
        val raw = """{"latitude":31.2304,"longitude":121.4737,"description":"","name":"","address":""}"""
        val body = MessageContent.decode(msg(raw)) as MessageBody.Location
        assertEquals("位置", body.title)
        assertEquals("31.23040, 121.47370", body.coordinatesText)
    }

    @Test
    fun stringCoordinatesAreAccepted() {
        val body = MessageContent.decode(msg("""{"latitude":"22.5431","longitude":"114.0579"}"""))
            as MessageBody.Location
        assertEquals(22.5431, body.latitude, 0.000001)
        assertEquals(114.0579, body.longitude, 0.000001)
    }

    @Test
    fun coarseAccuracyIsReported() {
        val raw = """{"latitude":22.5,"longitude":114.0,"description":"某地","horizontalAccuracy":800}"""
        val body = MessageContent.decode(msg(raw)) as MessageBody.Location
        assertTrue(body.coarse)
        assertTrue(body.accuracyText.contains("粗略定位"))
    }
}