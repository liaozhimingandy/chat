package com.aim.feature.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 浏览器状态机纯逻辑测试：不依赖 WebView / AgentWeb，可在 JVM 上直接跑。
 */
class BrowserViewModelTest {

    @Test
    fun `reset 解析域名与安全状态`() {
        val vm = BrowserViewModel()
        vm.reset("https://www.example.com/a?b=1")
        val state = vm.state.value
        assertEquals("www.example.com", state.host)
        assertTrue(state.secure)
        assertTrue(state.loading)
    }

    @Test
    fun `hostOf 保留非标准端口并去掉路径`() {
        assertEquals("example.com:8080", BrowserViewModel.hostOf("http://example.com:8080/path?q=1"))
        assertEquals("example.com", BrowserViewModel.hostOf("https://example.com"))
        assertEquals("", BrowserViewModel.hostOf(""))
    }

    @Test
    fun `空标题不影响已有标题`() {
        val vm = BrowserViewModel()
        vm.reset("https://example.com")
        vm.onTitle("Example Domain")
        vm.onTitle("   ")
        assertEquals("Example Domain", vm.state.value.title)
    }

    @Test
    fun `WebView 错误页标题被忽略并回退显示域名`() {
        val vm = BrowserViewModel()
        vm.reset("https://example.invalid")
        vm.onTitle("Webpage not available")
        assertEquals("", vm.state.value.title)
        // 顶栏展示：标题为空时用域名兜底
        assertEquals("example.invalid", vm.state.value.displayTitle)
    }

    @Test
    fun `错误页标题判定覆盖中英文与 about blank`() {
        assertTrue(BrowserViewModel.isErrorPageTitle("Webpage not available"))
        assertTrue(BrowserViewModel.isErrorPageTitle("webpage is not available"))
        assertTrue(BrowserViewModel.isErrorPageTitle("网页无法打开"))
        assertTrue(BrowserViewModel.isErrorPageTitle("about:blank"))
        assertFalse(BrowserViewModel.isErrorPageTitle("Example Domain"))
        assertFalse(BrowserViewModel.isErrorPageTitle("百度一下"))
    }

    @Test
    fun `错误态清空标题并保留失败地址`() {
        val vm = BrowserViewModel()
        vm.reset("https://example.invalid")
        vm.onTitle("Example Domain")
        vm.onError("https://example.invalid", "找不到服务器，请检查网络或网址", ssl = false)
        val state = vm.state.value
        assertEquals("", state.title)
        assertEquals("example.invalid", state.displayTitle)
        assertEquals("https://example.invalid", state.error?.url)
        assertFalse(state.loading)
    }

    @Test
    fun `页面开始加载时进度回落到 10 以内且清掉错误`() {
        val vm = BrowserViewModel()
        vm.reset("https://example.com")
        vm.onProgress(80)
        vm.onError("https://example.com", "失败", ssl = false)
        vm.onPageStarted("https://example.com/next")
        val state = vm.state.value
        assertNull(state.error)
        assertTrue(state.progress <= 10)
        assertTrue(state.loading)
        assertEquals("example.com", state.host)
    }

    @Test
    fun `进度收敛在 0 到 100 之间`() {
        val vm = BrowserViewModel()
        vm.onProgress(150)
        assertEquals(100, vm.state.value.progress)
        assertFalse(vm.state.value.loading)
        vm.onProgress(-5)
        assertEquals(0, vm.state.value.progress)
        assertTrue(vm.state.value.loading)
    }

    @Test
    fun `明文地址判定只认 http`() {
        assertTrue(BrowserConfig.isCleartext("http://example.com/a"))
        assertTrue(BrowserConfig.isCleartext("  HTTP://Example.com  "))
        assertFalse(BrowserConfig.isCleartext("https://example.com"))
        assertFalse(BrowserConfig.isCleartext("tel:10086"))
        assertFalse(BrowserConfig.isCleartext(""))
    }

    @Test
    fun `明文闸门挂起时展示待确认站点并停止进度`() {
        val vm = BrowserViewModel()
        vm.reset("http://example.com/a")
        vm.onProgress(40)
        vm.askCleartext("http://example.com/a", allowedBySetting = true)
        val state = vm.state.value
        assertEquals("example.com", state.host)
        assertEquals("http://example.com/a", state.cleartext?.url)
        assertEquals("example.com", state.cleartext?.host)
        assertTrue(state.cleartext!!.allowedBySetting)
        assertFalse(state.loading)
        assertEquals(0, state.progress)
        assertFalse(state.secure)
    }

    @Test
    fun `设置关闭时闸门只给提示不给继续`() {
        val vm = BrowserViewModel()
        vm.reset("http://example.com")
        vm.askCleartext("http://example.com", allowedBySetting = false)
        assertFalse(vm.state.value.cleartext!!.allowedBySetting)
        vm.dismissCleartext()
        assertNull(vm.state.value.cleartext)
    }

    @Test
    fun `取消明文确认后顶栏回到实际停留页面`() {
        val vm = BrowserViewModel()
        vm.reset("https://example.com")
        vm.askCleartext("http://evil.example/a", allowedBySetting = true)
        vm.restorePage("https://example.com/page")
        val state = vm.state.value
        assertNull(state.cleartext)
        assertEquals("example.com", state.host)
        assertEquals("https://example.com/page", state.url)
        assertTrue(state.secure)
        assertFalse(state.loading)
    }
}
