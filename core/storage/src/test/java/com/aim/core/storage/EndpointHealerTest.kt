package com.aim.core.storage

import com.aim.core.model.ServerConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EndpointHealerTest {

    private val official = ServerConfig(
        apiUrl = "https://api.aim.alsoapp.com",
        wsUrl = "wss://ws.aim.alsoapp.com",
        brokerUrl = "https://api.aim.alsoapp.com",
    )

    private val lan = ServerConfig(
        apiUrl = "http://192.168.0.105:10002",
        wsUrl = "ws://192.168.0.105:10001",
        brokerUrl = "http://192.168.0.105:10002",
    )

    @Test
    fun officialHost_isRecognised() {
        assertTrue(EndpointHealer.isOfficialHost("https://api.aim.alsoapp.com"))
        assertTrue(EndpointHealer.isOfficialHost("wss://ws.aim.alsoapp.com"))
        assertFalse(EndpointHealer.isOfficialHost("http://192.168.0.105:10002"))
        assertFalse(EndpointHealer.isOfficialHost("http://alsoapp.com.evil.cn"))
        assertFalse(EndpointHealer.isOfficialHost(""))
    }

    @Test
    fun privateHosts_areDetected() {
        assertTrue(EndpointHealer.isPrivateHost("http://192.168.0.105:10002"))
        assertTrue(EndpointHealer.isPrivateHost("https://10.1.2.3"))
        assertTrue(EndpointHealer.isPrivateHost("http://172.20.0.9:8080"))
        assertTrue(EndpointHealer.isPrivateHost("http://127.0.0.1:10001"))
        assertTrue(EndpointHealer.isPrivateHost("http://localhost:8080"))
        assertFalse(EndpointHealer.isPrivateHost("https://api.aim.alsoapp.com"))
        assertFalse(EndpointHealer.isPrivateHost("http://8.134.58.183:6432"))
    }

    @Test
    fun officialConfig_isNeverRewritten() {
        assertNull(EndpointHealer.decide(official) { true })
        assertNull(EndpointHealer.decide(official) { false })
    }

    @Test
    fun lanAddressStillReachable_isKept() {
        // 还在局域网联调：内网地址可达，保持用户手里的配置。
        val lanNginx = ServerConfig(
            apiUrl = "http://192.168.0.105:8843",
            wsUrl = "ws://192.168.0.105:8843",
            brokerUrl = "http://192.168.0.105:8843",
        )
        assertNull(EndpointHealer.decide(lanNginx) { it == lanNginx.apiUrl })
    }

    @Test
    fun directBackendPort_isAlwaysRejected() {
        // 直连后端 10002 会绕过 nginx：即使端口当前可达也要回落官方域名。
        assertEquals(official, EndpointHealer.decide(lan) { true })
        assertTrue(EndpointHealer.isDirectBackendPort("http://192.168.0.105:10002"))
        assertTrue(EndpointHealer.isDirectBackendPort("ws://192.168.0.105:10001"))
        assertTrue(EndpointHealer.isDirectBackendPort("http://192.168.0.105:10005"))
        assertFalse(EndpointHealer.isDirectBackendPort("https://api.aim.alsoapp.com"))
        assertFalse(EndpointHealer.isDirectBackendPort("https://api.aim.alsoapp.com:8443"))
    }

    @Test
    fun lanAddressUnreachable_fallsBackToOfficial() {
        // 离开局域网：内网地址 no route to host，官方域名可达 → 回落。
        val lanNginx = ServerConfig(
            apiUrl = "http://192.168.0.105:8843",
            wsUrl = "ws://192.168.0.105:8843",
            brokerUrl = "http://192.168.0.105:8843",
        )
        val fallback = EndpointHealer.decide(lanNginx) { it == official.apiUrl }
        assertEquals(official, fallback)
    }

    @Test
    fun bothUnreachable_keepsCurrentConfig() {
        // 整体离线：非直连端口的自定义地址在官方也连不上时保持原样，不偷偷改。
        val lanNginx = ServerConfig(
            apiUrl = "http://192.168.0.105:8843",
            wsUrl = "ws://192.168.0.105:8843",
            brokerUrl = "http://192.168.0.105:8843",
        )
        assertNull(EndpointHealer.decide(lanNginx) { false })
    }

    @Test
    fun portParsing_coversSchemeDefaults() {
        // 通过可达性函数间接覆盖：默认端口不抛异常即可（这里只校验不会因解析问题误判官方域名）。
        assertTrue(EndpointHealer.isOfficialHost("https://file.aim.alsoapp.com/object/"))
        assertFalse(EndpointHealer.reachable("not a url", timeoutMs = 10))
    }
}