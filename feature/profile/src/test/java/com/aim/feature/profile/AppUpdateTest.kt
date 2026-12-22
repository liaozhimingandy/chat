package com.aim.feature.profile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateTest {

    private val manifest = """
        {
          "schema_version": 1,
          "channel": "stable",
          "platforms": {
            "android": {
              "enabled": true,
              "version": "26.12.2-beta",
              "build": 2701011000,
              "min_build": 2601200,
              "force_update": false,
              "published_at": "2026-12-22T10:00:00Z",
              "url": "https://download.alsoapp.com/aim/android/26.12.1/aim.apk",
              "size": 125829120,
              "sha256": "",
              "release_notes": "优化消息体验，修复已知问题"
            },
            "ios": {
              "enabled": false,
              "version": "",
              "build": 0,
              "min_build": 0,
              "force_update": false,
              "published_at": null,
              "url": "",
              "size": 0,
              "sha256": "",
              "release_notes": ""
            }
          }
        }
    """.trimIndent()

    @Test
    fun `解析 android 平台更新字段`() {
        val info = parseAndroidUpdateInfo(manifest)!!
        assertEquals("26.12.2-beta", info.version)
        assertEquals(2701011000L, info.build)
        assertEquals(2601200L, info.minBuild)
        assertFalse(info.forceUpdate)
        assertEquals("2026-12-22T10:00:00Z", info.publishedAt)
        assertEquals("https://download.alsoapp.com/aim/android/26.12.1/aim.apk", info.url)
        assertEquals(125829120L, info.size)
        assertEquals("", info.sha256)
        assertEquals("优化消息体验，修复已知问题", info.releaseNotes)
    }

    @Test
    fun `android 未启用或字段无效时视为无更新`() {
        assertNull(parseAndroidUpdateInfo("""{"platforms":{"android":{"enabled":false,"build":2701011000,"url":"https://a/b.apk"}}}"""))
        assertNull(parseAndroidUpdateInfo("""{"platforms":{"android":{"enabled":true,"build":0,"url":"https://a/b.apk"}}}"""))
        assertNull(parseAndroidUpdateInfo("""{"platforms":{"android":{"enabled":true,"build":2701011000,"url":""}}}"""))
        assertNull(parseAndroidUpdateInfo("not json"))
    }

    @Test
    fun `构建号小于远端 build 才提示更新`() {
        val info = parseAndroidUpdateInfo(manifest)!!
        val old = evaluateUpdate(currentBuild = 2612221000L, info = info)
        assertTrue(old.available)
        assertFalse(old.mandatory)
        assertFalse(old.skipped)

        val same = evaluateUpdate(currentBuild = 2701011000L, info = info)
        assertFalse(same.available)

        val newer = evaluateUpdate(currentBuild = 2701011001L, info = info)
        assertFalse(newer.available)
    }

    @Test
    fun `force_update 或低于 min_build 时强制更新且不可跳过`() {
        val info = parseAndroidUpdateInfo(manifest)!!
        val forcedByField = info.copy(forceUpdate = true)
        val forced = evaluateUpdate(currentBuild = 2612221000L, info = forcedByField, skippedBuild = forcedByField.build)
        assertTrue(forced.available)
        assertTrue(forced.mandatory)
        assertFalse(forced.skipped)

        val forcedByMinBuild = info.copy(forceUpdate = false, minBuild = 2612221001L)
        val belowMin = evaluateUpdate(currentBuild = 2612221000L, info = forcedByMinBuild, skippedBuild = forcedByMinBuild.build)
        assertTrue(belowMin.mandatory)
        assertFalse(belowMin.skipped)

        val aboveMin = evaluateUpdate(currentBuild = 2612221001L, info = forcedByMinBuild)
        assertFalse(aboveMin.mandatory)
    }

    @Test
    fun `可选更新支持跳过同一版本而新版本仍提示`() {
        val info = parseAndroidUpdateInfo(manifest)!!
        val skipped = evaluateUpdate(currentBuild = 2612221000L, info = info, skippedBuild = info.build)
        assertTrue(skipped.available)
        assertFalse(skipped.mandatory)
        assertTrue(skipped.skipped)

        val newer = info.copy(build = info.build + 1)
        val notSkipped = evaluateUpdate(currentBuild = 2612221000L, info = newer, skippedBuild = info.build)
        assertTrue(notSkipped.available)
        assertFalse(notSkipped.skipped)
    }

    @Test
    fun `下载大小与发布时间格式化`() {
        assertEquals("120.0 MB", formatUpdateSize(125829120L))
        assertEquals("1.5 KB", formatUpdateSize(1536L))
        assertEquals("512 B", formatUpdateSize(512L))
        assertEquals("", formatUpdateSize(0L))
        assertEquals("未识别时间", formatPublishedAt("未识别时间"))
        assertEquals("", formatPublishedAt(null))
        assertTrue(formatPublishedAt("2026-12-22T10:00:00Z").matches(Regex("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}")))
    }
}